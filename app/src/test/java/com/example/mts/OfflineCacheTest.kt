package com.example.mts

import com.example.mts.data.Connectivity
import com.example.mts.data.offlineCache
import java.io.IOException
import java.nio.file.Files
import okhttp3.Cache
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class OfflineCacheTest {
    private val server = MockWebServer()
    private val connectivity = Connectivity()
    private lateinit var client: OkHttpClient

    @Before
    fun setUp() {
        server.start()
        val cache = Cache(Files.createTempDirectory("api-cache").toFile(), 1024 * 1024)
        client = OkHttpClient.Builder().offlineCache(cache, connectivity).build()
    }

    @After
    fun tearDown() {
        runCatching { server.shutdown() }
    }

    private fun get(path: String) = client.newCall(Request.Builder().url(server.url(path)).build()).execute().use { it.body!!.string() }

    @Test
    fun onlineReadsAlwaysReachTheServer() {
        server.enqueue(MockResponse().setBody("first"))
        server.enqueue(MockResponse().setBody("second"))
        assertEquals("first", get("/api/pantry"))
        assertEquals("second", get("/api/pantry"))
        assertEquals(2, server.requestCount)
        assertFalse(connectivity.isOffline.value)
    }

    @Test
    fun offlineReadsServeTheLastSavedCopy() {
        server.enqueue(MockResponse().setBody("saved pantry"))
        assertEquals("saved pantry", get("/api/pantry"))
        server.shutdown()

        assertEquals("saved pantry", get("/api/pantry"))
        assertTrue(connectivity.isOffline.value)
    }

    @Test(expected = IOException::class)
    fun offlineReadsWithoutACopyStillFail() {
        server.shutdown()
        get("/api/never-fetched")
    }

    @Test(expected = IOException::class)
    fun offlineWritesFail() {
        server.enqueue(MockResponse().setBody("ok"))
        get("/api/pantry")
        server.shutdown()
        val post = Request.Builder().url(server.url("/api/pantry")).post("{}".toRequestBody("application/json".toMediaType())).build()
        client.newCall(post).execute()
    }

    @Test
    fun reconnectingClearsTheOfflineFlag() {
        server.enqueue(MockResponse().setBody("a"))
        get("/api/pantry")
        val port = server.port
        server.shutdown()
        get("/api/pantry")
        assertTrue(connectivity.isOffline.value)

        val revived = MockWebServer().apply { start(port) }
        try {
            revived.enqueue(MockResponse().setBody("fresh"))
            assertEquals("fresh", get("/api/pantry"))
            assertFalse(connectivity.isOffline.value)
        } finally {
            revived.shutdown()
        }
    }
}
