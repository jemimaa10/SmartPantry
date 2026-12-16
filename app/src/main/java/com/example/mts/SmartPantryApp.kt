package com.example.mts

import android.app.Application
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import com.example.mts.data.Api
import com.example.mts.data.Connectivity
import com.example.mts.data.PlacesClient
import com.example.mts.data.TokenStore
import com.example.mts.data.createApi
import com.example.mts.data.createHttpClient
import com.example.mts.data.failureText
import com.example.mts.ui.common.applySavedTheme
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import okhttp3.Cache

private const val API_CACHE_BYTES = 20L * 1024 * 1024

class SmartPantryApp : Application(), SingletonImageLoader.Factory {
    private val httpClient by lazy { createHttpClient() }
    private val apiCache by lazy { Cache(File(cacheDir, "api"), API_CACHE_BYTES) }
    /** Outlives every screen: work started here (like a delete after its undo window) is not cancelled on navigation. */
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    val tokens by lazy { TokenStore(this) }
    val connectivity = Connectivity()
    val api: Api by lazy { createApi(tokens, httpClient, apiCache, connectivity) }

    /** Nearby places from OpenStreetMap, shared so every screen uses one cache. */
    val places by lazy { PlacesClient(cacheDir = File(cacheDir, "places")) }

    override fun onCreate() {
        super.onCreate()
        applySavedTheme(this)
        failureText = { offline -> getString(if (offline) R.string.error_offline else R.string.error_generic) }
        // Saved responses belong to one account; drop them whenever the account changes.
        scope.launch {
            tokens.isSignedIn.distinctUntilChanged().drop(1).collect { apiCache.evictAll() }
        }
    }

    override fun newImageLoader(context: PlatformContext): ImageLoader =
        ImageLoader.Builder(context)
            .components { add(OkHttpNetworkFetcherFactory(callFactory = { httpClient })) }
            .build()
}
