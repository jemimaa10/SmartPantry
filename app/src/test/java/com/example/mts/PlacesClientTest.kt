package com.example.mts

import com.example.mts.data.PlacesClient
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** The public Overpass servers misbehave in these ways; the client must get past each one. */
class PlacesClientTest {
    private val servers = List(3) { MockWebServer().apply { start() } }

    @get:Rule
    val folder = TemporaryFolder()

    @After
    // A cancelled slow answer can keep a server busy; that is not what these tests check.
    fun stop() = servers.forEach { runCatching { it.shutdown() } }

    private fun client(hedgeMillis: Long = 300) =
        PlacesClient(endpoints = servers.map { it.url("/api/interpreter").toString() }, hedgeMillis = hedgeMillis)

    private fun json(name: String) =
        MockResponse().setBody("""{"elements":[{"type":"node","id":1,"lat":-6.1,"lon":106.8,"tags":{"amenity":"cafe","name":"$name"}}]}""")

    // What overpass.kumi.systems sent back while broken: status 200, but an HTML error page.
    private val htmlError = MockResponse().setBody("<html><p><strong>Error</strong>: runtime error: open64</p></html>")

    private fun names(client: PlacesClient) = runBlocking { client.fetch("[out:json];") }
        .elements.map { it.tags.getValue("name") }

    @Test
    fun `skips a server that answers with an html error page`() {
        servers[0].enqueue(htmlError)
        servers[1].enqueue(json("Second"))
        servers[2].enqueue(json("Third").setBodyDelay(5, TimeUnit.SECONDS))
        assertEquals(listOf("Second"), names(client(hedgeMillis = 5_000)))
    }

    @Test
    fun `skips a server error and an error remark`() {
        servers[0].enqueue(MockResponse().setResponseCode(502))
        servers[1].enqueue(MockResponse().setBody("""{"elements":[],"remark":"runtime error: Query timed out"}"""))
        servers[2].enqueue(json("Third"))
        assertEquals(listOf("Third"), names(client(hedgeMillis = 5_000)))
    }

    @Test
    fun `asks the next server when the first is slow, and takes the first answer`() {
        servers[0].enqueue(json("Slow").setBodyDelay(10, TimeUnit.SECONDS))
        servers[1].enqueue(json("Quick"))
        servers[2].enqueue(json("Unused"))
        val started = System.nanoTime()
        assertEquals(listOf("Quick"), names(client(hedgeMillis = 300)))
        val elapsedMillis = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - started)
        assertTrue("took $elapsedMillis ms", elapsedMillis < 3_000)
        assertEquals("the third server is never needed", 0, servers[2].requestCount)
    }

    @Test
    fun `fails only once every server has failed`() {
        servers.forEach { it.enqueue(MockResponse().setResponseCode(504)) }
        try {
            names(client())
            fail("expected an IOException")
        } catch (e: IOException) {
            assertEquals(3, servers.sumOf { it.requestCount })
        }
    }

    private fun cachingClient(now: () -> Long) = PlacesClient(
        endpoints = listOf(servers[0].url("/api/interpreter").toString()),
        cacheDir = folder.newFolder("places"),
        maxAgeMillis = 60_000,
        clock = now,
    )

    @Test
    fun `a saved answer is reused until it is too old`() {
        var now = 1_000_000L
        val client = cachingClient { now }
        servers[0].enqueue(json("First"))
        servers[0].enqueue(json("Fresh"))

        assertEquals("First", runBlocking { client.cached("q") }.elements.single().tags["name"])
        now += 30_000
        assertEquals("from the cache", "First", runBlocking { client.cached("q") }.elements.single().tags["name"])
        assertEquals(1, servers[0].requestCount)

        now += 60_000
        assertEquals("Fresh", runBlocking { client.cached("q") }.elements.single().tags["name"])
        assertEquals(2, servers[0].requestCount)
    }

    @Test
    fun `screens asking at once share one search`() {
        val client = cachingClient { 0L }
        servers[0].enqueue(json("Shared").setBodyDelay(500, TimeUnit.MILLISECONDS))
        val answers = runBlocking { List(3) { async { client.cached("q") } }.awaitAll() }
        assertTrue(answers.all { it.elements.single().tags["name"] == "Shared" })
        assertEquals(1, servers[0].requestCount)
    }
}
