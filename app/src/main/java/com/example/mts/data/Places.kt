package com.example.mts.data

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import android.os.SystemClock
import androidx.core.content.ContextCompat
import androidx.core.location.LocationManagerCompat
import androidx.core.os.CancellationSignal
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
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
    /** Its name or cuisine says it likely sells the dish being looked for (see [dishMatcher]). */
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

/**
 * Many recipes have English titles ("Shrimp Fried Rice") while places in Indonesia go by
 * local names ("Nasi Goreng Pak Kumis"). A dish named on the left is also looked for under
 * the names on the right; an entry starting with "cuisine:" matches OpenStreetMap's cuisine
 * tag instead, for places whose name does not say what they sell.
 */
private val dishAliases: List<Pair<String, List<String>>> = listOf(
    "fried rice" to listOf("nasi goreng"),
    "fried noodle" to listOf("mie goreng", "mi goreng", "bakmi"),
    "mee goreng" to listOf("mie goreng", "mi goreng"),
    "chow mein" to listOf("mie goreng", "bakmi"),
    "chicken noodle" to listOf("mie ayam", "mi ayam", "bakmi ayam"),
    "noodle" to listOf("cuisine:noodle"),
    "meatball" to listOf("bakso"),
    "satay" to listOf("sate"),
    "fried chicken" to listOf("ayam goreng", "fried chicken", "cuisine:chicken"),
    "grilled chicken" to listOf("ayam bakar"),
    "chicken soup" to listOf("soto ayam", "sop ayam"),
    "oxtail" to listOf("sop buntut", "buntut"),
    "porridge" to listOf("bubur"),
    "congee" to listOf("bubur"),
    "rendang" to listOf("rendang", "padang"),
    "curry" to listOf("kari", "gulai", "curry"),
    "gado gado" to listOf("gado gado"),
    "spring roll" to listOf("lumpia"),
    "dumpling" to listOf("dimsum", "dim sum", "pangsit", "cuisine:dim_sum"),
    "tofu" to listOf("tahu"),
    "tempeh" to listOf("tempe"),
    "seafood" to listOf("seafood", "cuisine:seafood"),
    "pizza" to listOf("cuisine:pizza"),
    "burger" to listOf("cuisine:burger"),
    "sushi" to listOf("cuisine:sushi"),
    "ramen" to listOf("cuisine:ramen"),
    "steak" to listOf("cuisine:steak_house"),
    "kebab" to listOf("cuisine:kebab"),
    "donut" to listOf("cuisine:donut"),
    "doughnut" to listOf("cuisine:donut"),
    "pancake" to listOf("cuisine:pancake"),
)

/** How to tell, from a place's name or cuisine tag, that it likely sells a dish. */
internal class DishMatcher(
    /** Each entry: words that must all appear in the place's name. */
    val namePhrases: List<List<String>>,
    /** OpenStreetMap cuisine values. */
    val cuisines: Set<String>,
) {
    fun matches(name: String, cuisineTag: String?): Boolean {
        val lowerName = name.lowercase().replace('-', ' ')
        val placeCuisines = cuisineTag.orEmpty().lowercase().split(';').map { it.trim() }.toSet()
        return namePhrases.any { words -> words.all { it in lowerName } } || cuisines.any { it in placeCuisines }
    }

    val isEmpty get() = namePhrases.isEmpty() && cuisines.isEmpty()
}

internal fun dishMatcher(dish: String): DishMatcher {
    val title = dish.lowercase().replace('-', ' ')
    val phrases = mutableListOf<List<String>>()
    val cuisines = mutableSetOf<String>()
    dishWords(dish).takeIf { it.isNotEmpty() }?.let(phrases::add)
    dishAliases.filter { (english, _) -> english in title }.forEach { (_, names) ->
        names.forEach { name ->
            if (name.startsWith("cuisine:")) cuisines += name.removePrefix("cuisine:") else phrases += name.split(' ')
        }
    }
    return DishMatcher(phrases.distinct(), cuisines)
}

/** Named places only, those matching the dish first, then the nearest. */
internal fun rankPlaces(response: OverpassResponse, here: LatLng, dish: String?): List<Place> {
    val matcher = dish?.let(::dishMatcher)?.takeUnless { it.isEmpty }
    return response.elements.mapNotNull { element ->
        val name = (element.tags["name"] ?: element.tags["name:id"] ?: element.tags["name:en"])?.trim()
        val lat = element.lat ?: element.center?.lat
        val lon = element.lon ?: element.center?.lon
        if (name.isNullOrEmpty() || lat == null || lon == null) return@mapNotNull null
        val position = LatLng(lat, lon)
        Place(
            id = "${element.type}/${element.id}",
            name = name,
            position = position,
            category = element.tags["amenity"] ?: element.tags["shop"] ?: "",
            cuisine = element.tags["cuisine"]?.replace('_', ' ')?.replace(";", ", "),
            openingHours = element.tags["opening_hours"],
            distanceMeters = distanceMeters(here, position),
            matchesDish = matcher?.matches(name, element.tags["cuisine"]) == true,
        )
    }
        .distinctBy { it.id }
        .sortedWith(compareByDescending<Place> { it.matchesDish }.thenBy { it.distanceMeters })
}

/** Looks places up in OpenStreetMap through the public Overpass API: free and without a key. */
@OptIn(ExperimentalCoroutinesApi::class)
class PlacesClient(
    // Public servers can queue a query for 40 seconds or more when busy.
    private val http: OkHttpClient = OkHttpClient.Builder()
        .callTimeout(90, TimeUnit.SECONDS)
        .readTimeout(90, TimeUnit.SECONDS)
        .build(),
    /** Public servers of uneven health: a slow or broken one is backed up by the next. */
    private val endpoints: List<String> = listOf(
        "https://overpass-api.de/api/interpreter",
        "https://lz4.overpass-api.de/api/interpreter",
        "https://overpass.kumi.systems/api/interpreter",
        "https://overpass.private.coffee/api/interpreter",
    ),
    private val hedgeMillis: Long = 8_000,
    /** Where answers are kept for [maxAgeMillis]; null keeps nothing. */
    private val cacheDir: File? = null,
    private val maxAgeMillis: Long = TimeUnit.HOURS.toMillis(24),
    private val clock: () -> Long = System::currentTimeMillis,
) {
    // Shared searches outlive the screen that started them, so a result still lands in the cache.
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val inFlight = mutableMapOf<String, Deferred<OverpassResponse>>()

    /** Nearby places; widens the circle once when the first one finds almost nothing. */
    suspend fun nearby(kind: PlaceKind, here: LatLng, dish: String?): List<Place> {
        // Queries start from a point rounded to about 100 m, so moving a little still hits the cache.
        val anchor = LatLng(round3(here.lat), round3(here.lon))
        val close = rankPlaces(cached(overpassQuery(kind, anchor, NEAR_METERS)), here, dish)
        if (close.size >= ENOUGH_PLACES) return close
        return rankPlaces(cached(overpassQuery(kind, anchor, WIDE_METERS)), here, dish)
    }

    /**
     * A recent saved answer, or else one search per query however many screens ask for it
     * at once: the recipe screen's background check and the map then share one request.
     */
    internal suspend fun cached(query: String): OverpassResponse {
        readCache(query)?.let { return it }
        val search = synchronized(inFlight) {
            inFlight.getOrPut(query) {
                scope.async { fetch(query).also { writeCache(query, it) } }.also { started ->
                    started.invokeOnCompletion { synchronized(inFlight) { inFlight.remove(query) } }
                }
            }
        }
        return search.await()
    }

    private fun cacheFile(query: String): File? {
        val dir = cacheDir ?: return null
        val digest = MessageDigest.getInstance("SHA-256").digest(query.toByteArray())
        return File(dir, digest.joinToString("") { "%02x".format(it) } + ".json")
    }

    private fun readCache(query: String): OverpassResponse? {
        val file = cacheFile(query)?.takeIf { it.isFile && clock() - it.lastModified() < maxAgeMillis } ?: return null
        return runCatching { AppJson.decodeFromString<OverpassResponse>(file.readText()) }.getOrNull()
    }

    private fun writeCache(query: String, response: OverpassResponse) {
        val file = cacheFile(query) ?: return
        runCatching {
            file.parentFile?.mkdirs()
            file.writeText(AppJson.encodeToString(OverpassResponse.serializer(), response))
            file.setLastModified(clock())
        }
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
        private fun round3(value: Double) = Math.round(value * 1_000) / 1_000.0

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

fun hasLocationPermission(context: Context) =
    ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
        ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED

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
