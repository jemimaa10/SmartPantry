package com.example.mts.data

import com.example.mts.BuildConfig
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import okhttp3.Authenticator
import okhttp3.Cache
import okhttp3.CacheControl
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okhttp3.Route
import retrofit2.HttpException
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory

val AppJson = Json {
    ignoreUnknownKeys = true
    explicitNulls = false
    coerceInputValues = true
}

private val jsonType = "application/json".toMediaType()

/** A failure with a message that is safe to show to the user. */
class AppFailure(message: String, val code: String = "") : Exception(message)

/**
 * Text for failures that have no server message. The Application points this at
 * string resources so it follows the app language; the defaults serve unit tests.
 */
var failureText: (offline: Boolean) -> String = { offline ->
    if (offline) "Tidak dapat terhubung ke server. Periksa koneksi kamu." else "Terjadi kesalahan. Coba lagi."
}

fun Throwable.toAppFailure(): AppFailure = when (this) {
    is AppFailure -> this
    is HttpException -> {
        val body = response()?.errorBody()?.string().orEmpty()
        val detail = runCatching { AppJson.decodeFromString<ApiErrorBody>(body).error }.getOrNull()
        AppFailure(detail?.message?.ifBlank { null } ?: failureText(false), detail?.code.orEmpty())
    }
    is IOException -> AppFailure(failureText(true), "OFFLINE")
    else -> AppFailure(failureText(false))
}

/** True while the app is showing saved data because the server cannot be reached. */
class Connectivity {
    private val offline = MutableStateFlow(false)
    val isOffline: StateFlow<Boolean> = offline.asStateFlow()

    internal fun report(reachable: Boolean) {
        offline.value = !reachable
    }
}

/**
 * Serves the last saved copy of a GET when the server cannot be reached, so lists
 * stay readable offline. Changes still need a connection and fail as usual.
 */
private class OfflineFallback(private val connectivity: Connectivity) : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        return try {
            chain.proceed(request).also { connectivity.report(reachable = true) }
        } catch (e: IOException) {
            if (request.method != "GET") throw e
            val cached = chain.proceed(request.newBuilder().cacheControl(CacheControl.FORCE_CACHE).build())
            if (!cached.isSuccessful) {
                cached.close()
                throw e
            }
            connectivity.report(reachable = false)
            cached
        }
    }
}

/**
 * The API sends no caching headers. max-age=0 stores each response but makes it
 * stale at once, so online reads still go to the server while the offline
 * fallback (which accepts stale copies) can use it. no-cache would not do: OkHttp
 * refuses to serve a no-cache copy even when told to use only the cache.
 */
private object StoreButRevalidate : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val response = chain.proceed(chain.request())
        if (chain.request().method != "GET" || !response.isSuccessful) return response
        return response.newBuilder().header("Cache-Control", "max-age=0").removeHeader("Pragma").build()
    }
}

private class AuthHeader(private val tokens: TokenStore) : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val token = runBlocking { tokens.accessToken() }
        val request = chain.request().newBuilder()
            .apply { if (token != null) header("Authorization", "Bearer $token") }
            .build()
        return chain.proceed(request)
    }
}

/** Refreshes an expired access token once, then replays the failed request. */
private class TokenRefresher(
    private val tokens: TokenStore,
    private val refreshClient: OkHttpClient,
) : Authenticator {
    private val lock = Any()

    override fun authenticate(route: Route?, response: Response): Request? {
        if (response.request.header("X-Auth-Retry") != null) return null
        val sent = response.request.header("Authorization")?.removePrefix("Bearer ")

        return synchronized(lock) {
            val current = runBlocking { tokens.accessToken() }
            // Another request may have refreshed while this one waited for the lock.
            val accessToken = if (current != null && current != sent) current else refresh()
            accessToken?.let {
                response.request.newBuilder()
                    .header("Authorization", "Bearer $it")
                    .header("X-Auth-Retry", "1")
                    .build()
            }
        }
    }

    private fun refresh(): String? {
        val refreshToken = runBlocking { tokens.refreshToken() } ?: return null
        val body = AppJson.encodeToString(RefreshRequest.serializer(), RefreshRequest(refreshToken))
        val request = Request.Builder()
            .url(BuildConfig.API_BASE_URL + "api/auth/refresh")
            .post(body.toRequestBody(jsonType))
            .build()
        return try {
            refreshClient.newCall(request).execute().use { result ->
                when {
                    result.isSuccessful -> {
                        val session = AppJson.decodeFromString<Session>(result.body!!.string())
                        runBlocking { tokens.save(session) }
                        session.accessToken
                    }
                    // Only a rejected token ends the session; a server error should not sign the user out.
                    result.code == 401 -> {
                        runBlocking { tokens.clear() }
                        null
                    }
                    else -> null
                }
            }
        } catch (_: IOException) {
            null
        }
    }
}

fun createHttpClient(): OkHttpClient = OkHttpClient.Builder()
    .connectTimeout(15, TimeUnit.SECONDS)
    .readTimeout(90, TimeUnit.SECONDS)
    .writeTimeout(60, TimeUnit.SECONDS)
    .build()

/** Saves GET responses in [cache] and serves them when the server is unreachable. */
internal fun OkHttpClient.Builder.offlineCache(cache: Cache, connectivity: Connectivity): OkHttpClient.Builder =
    cache(cache)
        .addInterceptor(OfflineFallback(connectivity))
        .addNetworkInterceptor(StoreButRevalidate)

fun createApi(tokens: TokenStore, base: OkHttpClient, cache: Cache, connectivity: Connectivity): Api {
    val client = base.newBuilder()
        .offlineCache(cache, connectivity)
        .addInterceptor(AuthHeader(tokens))
        .authenticator(TokenRefresher(tokens, base))
        .build()
    return Retrofit.Builder()
        .baseUrl(BuildConfig.API_BASE_URL)
        .client(client)
        .addConverterFactory(AppJson.asConverterFactory(jsonType))
        .build()
        .create(Api::class.java)
}

/** Uploaded media comes back as a server path; other URLs (e.g. Google photos) are absolute already. */
fun mediaUrl(url: String?): String? =
    if (url != null && url.startsWith("/")) BuildConfig.API_BASE_URL.trimEnd('/') + url else url
