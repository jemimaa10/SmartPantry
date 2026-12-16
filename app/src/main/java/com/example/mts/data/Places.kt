package com.example.mts.data

import android.annotation.SuppressLint
import android.content.Context
import android.location.Location
import android.location.LocationManager
import android.os.SystemClock
import androidx.core.content.ContextCompat
import androidx.core.location.LocationManagerCompat
import androidx.core.os.CancellationSignal
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.supervisorScope
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.SerializationException
import kotlinx.serialization.Serializable
import okhttp3.Call
import okhttp3.Callback
import okhttp3.FormBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response

/** What the nearby screen looks for: somewhere to eat, or somewhere to buy ingredients. */
enum class PlaceKind { FOOD, SHOP }

data class LatLng(val lat: Double, val lon: Double)

data class Place(
    val id: String,
    val name: String,
    val position: LatLng,
    /** The OpenStreetMap tag value, e.g. restaurant or supermarket. */
    val category: String,
    val cuisine: String?,
    val openingHours: String?,
    val distanceMeters: Double,
    /** Its name holds every word of the dish being looked for. */
    val matchesDish: Boolean,
)

@Serializable
internal data class OverpassResponse(
    val elements: List<OverpassElement> = emptyList(),
    /** Set when the query timed out or failed on the server. */
    val remark: String? = null,
)

@Serializable
internal data class OverpassElement(
    val type: String,
    val id: Long,
    val lat: Double? = null,
    val lon: Double? = null,
    /** Ways and relations (a building drawn as an outline) carry their centre here. */
    val center: OverpassCenter? = null,
    val tags: Map<String, String> = emptyMap(),
)

@Serializable
internal data class OverpassCenter(val lat: Double, val lon: Double)

/** The Overpass QL query for places of [kind] within [radiusMeters] of [here]. */
internal fun overpassQuery(kind: PlaceKind, here: LatLng, radiusMeters: Int): String {
    val around = "(around:$radiusMeters,${here.lat},${here.lon})"
    val filters = when (kind) {
        PlaceKind.FOOD -> listOf("""nwr["amenity"~"^(restaurant|fast_food|cafe|food_court)$"]$around;""")
        PlaceKind.SHOP -> listOf(
            """nwr["shop"~"^(supermarket|convenience|greengrocer|butcher|grocery)$"]$around;""",
            """nwr["amenity"="marketplace"]$around;""",
        )
    }
    return "[out:json][timeout:25];(${filters.joinToString("")});out center 400;"
}

/** Great-circle distance in metres. */
internal fun distanceMeters(a: LatLng, b: LatLng): Double {
    val earth = 6_371_000.0
    val dLat = Math.toRadians(b.lat - a.lat)
    val dLon = Math.toRadians(b.lon - a.lon)
    val h = sin(dLat / 2).pow(2) + cos(Math.toRadians(a.lat)) * cos(Math.toRadians(b.lat)) * sin(dLon / 2).pow(2)
    return 2 * earth * asin(sqrt(h))
}

// Words too common in recipe titles to say anything about a place's name.
private val fillerWords = setOf(
    "dan", "with", "and", "the", "ala", "resep", "recipe", "style", "khas", "spesial", "special", "homemade", "easy",
)

/** The words of a dish title worth looking for in a place's name. */
internal fun dishWords(dish: String): List<String> =
    dish.lowercase().split(Regex("[^\\p{L}]+")).filter { it.length >= 3 && it !in fillerWords }.distinct()

/** Named places only, those matching the dish first, then the nearest. */
internal fun rankPlaces(response: OverpassResponse, here: LatLng, dish: String?): List<Place> {
    val words = dish?.let(::dishWords).orEmpty()
    return response.elements.mapNotNull { element ->
        val name = (element.tags["name"] ?: element.tags["name:id"] ?: element.tags["name:en"])?.trim()
        val lat = element.lat ?: element.center?.lat
        val lon = element.lon ?: element.center?.lon
        if (name.isNullOrEmpty() || lat == null || lon == null) return@mapNotNull null
        val position = LatLng(lat, lon)
        val lowerName = name.lowercase()
        Place(
            id = "${element.type}/${element.id}",
            name = name,
            position = position,
            category = element.tags["amenity"] ?: element.tags["shop"] ?: "",
            cuisine = element.tags["cuisine"]?.replace('_', ' ')?.replace(";", ", "),
            openingHours = element.tags["opening_hours"],
            distanceMeters = distanceMeters(here, position),
            matchesDish = words.isNotEmpty() && words.all { it in lowerName },
        )
    }
        .distinctBy { it.id }
        .sortedWith(compareByDescending<Place> { it.matchesDish }.thenBy { it.distanceMeters })
}

/** Looks places up in OpenStreetMap through the public Overpass API: free and without a key. */
@OptIn(ExperimentalCoroutinesApi::class)
class PlacesClient(
    private val http: OkHttpClient = OkHttpClient.Builder()
        .callTimeout(45, TimeUnit.SECONDS)
        .readTimeout(45, TimeUnit.SECONDS)
        .build(),
    /** Public servers of uneven health: a slow or broken one is backed up by the next. */
    private val endpoints: List<String> = listOf(
        "https://overpass-api.de/api/interpreter",
        "https://lz4.overpass-api.de/api/interpreter",
        "https://overpass.kumi.systems/api/interpreter",
        "https://overpass.private.coffee/api/interpreter",
    ),
    private val hedgeMillis: Long = 8_000,
) {
    /** Nearby places; widens the circle once when the first one finds almost nothing. */
    suspend fun nearby(kind: PlaceKind, here: LatLng, dish: String?): List<Place> {
        val close = rankPlaces(fetch(overpassQuery(kind, here, NEAR_METERS)), here, dish)
        if (close.size >= ENOUGH_PLACES) return close
        return rankPlaces(fetch(overpassQuery(kind, here, WIDE_METERS)), here, dish)
    }

    /**
     * Asks the servers in turn, starting the next one as soon as the current one fails or
     * has been silent for [hedgeMillis]; the first good answer wins and the rest are cancelled.
     */
    internal suspend fun fetch(query: String): OverpassResponse = supervisorScope {
        val winner = CompletableDeferred<OverpassResponse>()
        val attempts = mutableListOf<Deferred<OverpassResponse>>()
        try {
            for (endpoint in endpoints) {
                val attempt = async { fetchFrom(endpoint, query) }
                attempt.invokeOnCompletion { error -> if (error == null) winner.complete(attempt.getCompleted()) }
                attempts += attempt
                withTimeoutOrNull(hedgeMillis) {
                    select<Unit> {
                        winner.onAwait {}
                        attempt.onJoin {}
                    }
                }
                if (winner.isCompleted) return@supervisorScope winner.await()
            }
            // Every server has been asked: wait for the first success, or for all to fail.
            select<OverpassResponse> {
                winner.onAwait { it }
                async { attempts.forEach { it.join() } }.onAwait {
                    if (winner.isCompleted) winner.getCompleted()
                    else throw attempts.firstNotNullOfOrNull { it.getCompletionExceptionOrNull() } ?: IOException("Overpass unavailable")
                }
            }
        } finally {
            attempts.forEach { it.cancel() }
        }
    }

    private suspend fun fetchFrom(endpoint: String, query: String): OverpassResponse {
        val request = Request.Builder()
            .url(endpoint)
            .header("User-Agent", "Tastie-Android")
            .post(FormBody.Builder().add("data", query).build())
            .build()
        val body = http.newCall(request).await()
        // A broken server can answer 200 with an HTML error page instead of JSON.
        if (!body.trimStart().startsWith("{")) throw IOException("Overpass answered without JSON")
        val response = try {
            AppJson.decodeFromString<OverpassResponse>(body)
        } catch (e: SerializationException) {
            throw IOException("Overpass answered with bad JSON", e)
        }
        if (response.elements.isEmpty() && response.remark?.contains("error", ignoreCase = true) == true) {
            throw IOException("Overpass: ${response.remark}")
        }
        return response
    }

    companion object {
        const val NEAR_METERS = 1_500
        const val WIDE_METERS = 5_000
        const val ENOUGH_PLACES = 5
    }
}

/** Runs the call without blocking a thread, and cancels it when the coroutine is cancelled. */
private suspend fun Call.await(): String = suspendCancellableCoroutine { continuation ->
    continuation.invokeOnCancellation { cancel() }
    enqueue(object : Callback {
        override fun onFailure(call: Call, e: IOException) {
            if (continuation.isActive) continuation.resumeWithException(e)
        }

        override fun onResponse(call: Call, response: Response) {
            val result = response.use {
                if (!it.isSuccessful) Result.failure(IOException("Overpass ${it.code}"))
                else runCatching { it.body?.string().orEmpty() }
            }
            if (continuation.isActive) continuation.resumeWith(result)
        }
    })
}

/** Why the phone's position could not be found. */
enum class LocationProblem { DISABLED, UNAVAILABLE }

class LocationResult private constructor(val position: LatLng?, val problem: LocationProblem?) {
    companion object {
        fun found(position: LatLng) = LocationResult(position, null)
        fun failed(problem: LocationProblem) = LocationResult(null, problem)
    }
}

/**
 * The phone's position from the platform location service (no Google Play services needed):
 * a fix under ten minutes old if there is one, otherwise a fresh one within 20 seconds.
 * The caller must already hold a location permission.
 */
@SuppressLint("MissingPermission")
suspend fun currentPosition(context: Context): LocationResult {
    val manager = ContextCompat.getSystemService(context, LocationManager::class.java)
        ?: return LocationResult.failed(LocationProblem.UNAVAILABLE)
    if (!LocationManagerCompat.isLocationEnabled(manager)) return LocationResult.failed(LocationProblem.DISABLED)

    val providers = listOf(LocationManager.NETWORK_PROVIDER, LocationManager.GPS_PROVIDER, LocationManager.PASSIVE_PROVIDER)
        .filter { runCatching { manager.isProviderEnabled(it) }.getOrDefault(false) }
    val recent = providers.mapNotNull { runCatching { manager.getLastKnownLocation(it) }.getOrNull() }
        .filter { SystemClock.elapsedRealtimeNanos() - it.elapsedRealtimeNanos < TimeUnit.MINUTES.toNanos(10) }
        .minByOrNull { it.accuracy }
    if (recent != null) return LocationResult.found(LatLng(recent.latitude, recent.longitude))

    val provider = providers.firstOrNull { it != LocationManager.PASSIVE_PROVIDER }
        ?: return LocationResult.failed(LocationProblem.DISABLED)
    val fresh = withTimeoutOrNull(20_000) {
        suspendCancellableCoroutine<Location?> { continuation ->
            val cancel = CancellationSignal()
            continuation.invokeOnCancellation { cancel.cancel() }
            LocationManagerCompat.getCurrentLocation(manager, provider, cancel, ContextCompat.getMainExecutor(context)) {
                if (continuation.isActive) continuation.resume(it)
            }
        }
    }
    return if (fresh != null) LocationResult.found(LatLng(fresh.latitude, fresh.longitude))
    else LocationResult.failed(LocationProblem.UNAVAILABLE)
}
