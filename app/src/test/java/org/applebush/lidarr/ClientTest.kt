package org.applebush.lidarr

import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.Request
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.applebush.lidarr.data.AddChoices
import org.applebush.lidarr.data.Address
import org.applebush.lidarr.data.Album
import org.applebush.lidarr.data.Artist
import org.applebush.lidarr.data.Config
import org.applebush.lidarr.data.Cover
import org.applebush.lidarr.data.Images
import org.applebush.lidarr.data.LidarrClient
import org.applebush.lidarr.data.LidarrException
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class ClientTest {
    private val server = MockWebServer()
    private lateinit var cfg: Config
    private lateinit var client: LidarrClient
    private val choices = AddChoices("/music", 2, 3, "future", search = true)

    @Before fun start() {
        server.start()
        cfg = Config("http://127.0.0.1:${server.port}/lidarr", "KEY", "cf-id", "cf-secret")
        client = LidarrClient(cfg)
    }

    @After fun stop() {
        Images.config = null
        server.shutdown()
    }

    private fun answer(body: String, code: Int = 200) = server.enqueue(MockResponse().setResponseCode(code).setBody(body))
    private fun sent(): JsonObject = Json.parseToJsonElement(server.takeRequest().body.readUtf8()).jsonObject
    private fun failure(block: suspend () -> Unit): String =
        assertThrows(LidarrException::class.java) { runBlocking { block() } }.message!!

    @Test fun `keeps the url base and sends every credential`() = runBlocking {
        answer("""[{"id":1,"artistName":"A","overview":null,"images":null,"futureField":{"x":1}}]""")
        assertEquals("A", client.artists().single().artistName)
        val r = server.takeRequest()
        assertEquals("/lidarr/api/v1/artist", r.path)
        assertEquals("KEY", r.getHeader("X-Api-Key"))
        assertEquals("cf-id", r.getHeader("CF-Access-Client-Id"))
        assertEquals("cf-secret", r.getHeader("CF-Access-Client-Secret"))
    }

    @Test fun `adding an artist sends back what lidarr sent, plus the choices`() = runBlocking {
        answer("""[{"id":1,"foreignId":"m","artist":{"artistName":"A","foreignArtistId":"m","folder":"A","links":[{"url":"u"}]}}]""")
        answer("""{"id":9,"artistName":"A"}""", 201)
        val hit = client.search("a & b").single()
        assertEquals("/lidarr/api/v1/search?term=a%20%26%20b", server.takeRequest().path)
        assertEquals(9, client.addArtist(hit, choices).id)
        val b = sent()
        assertEquals("A", b["folder"]!!.jsonPrimitive.content)
        assertEquals(1, b["links"]!!.jsonArray.size)
        assertEquals("2", b["qualityProfileId"]!!.jsonPrimitive.content)
        assertEquals("3", b["metadataProfileId"]!!.jsonPrimitive.content)
        assertEquals("/music", b["rootFolderPath"]!!.jsonPrimitive.content)
        assertEquals("future", b["addOptions"]!!.jsonObject["monitor"]!!.jsonPrimitive.content)
        assertEquals("true", b["addOptions"]!!.jsonObject["searchForMissingAlbums"]!!.jsonPrimitive.content)
    }

    @Test fun `adding an album by a new artist monitors just that album`() = runBlocking {
        answer("""[{"id":1,"album":{"title":"T","foreignAlbumId":"alb","artist":{"id":0,"artistName":"A","foreignArtistId":"m"}}}]""")
        answer("""{"id":5,"title":"T"}""", 201)
        client.addAlbum(client.search("t").single(), choices)
        server.takeRequest()
        val b = sent()
        assertEquals("true", b["monitored"]!!.jsonPrimitive.content)
        assertEquals("true", b["addOptions"]!!.jsonObject["searchForNewAlbum"]!!.jsonPrimitive.content)
        val opts = b["artist"]!!.jsonObject["addOptions"]!!.jsonObject
        assertEquals("none", opts["monitor"]!!.jsonPrimitive.content)
        assertEquals("alb", opts["albumsToMonitor"]!!.jsonArray.single().jsonPrimitive.content)
        assertEquals("false", opts["searchForMissingAlbums"]!!.jsonPrimitive.content)
        assertEquals("none", b["artist"]!!.jsonObject["monitorNewItems"]!!.jsonPrimitive.content)
    }

    @Test fun `adding an album by a known artist leaves the artist alone`() = runBlocking {
        answer("""[{"id":1,"album":{"title":"T","foreignAlbumId":"alb","artist":{"id":4,"artistName":"A","qualityProfileId":7}}}]""")
        answer("""{"id":5}""", 201)
        client.addAlbum(client.search("t").single(), choices)
        server.takeRequest()
        val artist = sent()["artist"]!!.jsonObject
        assertEquals("7", artist["qualityProfileId"]!!.jsonPrimitive.content)
        assertFalse("addOptions" in artist)
    }

    @Test fun `monitoring an artist sends only that field`() = runBlocking {
        answer("[]", 202)
        client.monitorArtist(4, false)
        val r = server.takeRequest()
        assertEquals("PUT", r.method)
        assertEquals("""{"artistIds":[4],"monitored":false}""", r.body.readUtf8())
    }

    @Test fun `removing from the queue accepts an empty answer`() = runBlocking {
        answer("")
        client.removeFromQueue(3, removeFromClient = true, blocklist = true, searchAgain = true)
        val r = server.takeRequest()
        assertEquals("DELETE", r.method)
        assertEquals("/lidarr/api/v1/queue/3?removeFromClient=true&blocklist=true&skipRedownload=false", r.path)
    }

    @Test fun `errors are explained`() {
        answer("", 401)
        assertEquals("Lidarr rejected the API key.", failure { client.artists() })
        answer("""[{"propertyName":"Path","errorMessage":"Already added"}]""", 400)
        assertEquals("Already added", failure { client.artists() })
        answer("""{"message":"Search failed"}""", 503)
        assertEquals("Search failed", failure { client.artists() })
        answer("<!doctype html><html></html>")
        assertTrue(failure { client.artists() }.contains("web page"))
    }

    @Test fun `redirects are not followed`() {
        val other = MockWebServer().apply { start() }
        server.enqueue(MockResponse().setResponseCode(302).setHeader("Location", other.url("/")))
        assertTrue(failure { client.artists() }.contains("redirected"))
        assertEquals(0, other.requestCount)
        other.shutdown()
    }

    private fun redirect(to: String) = server.enqueue(MockResponse().setResponseCode(307).setHeader("Location", to))

    @Test fun `a missing url base is found from lidarr's redirect`() = runBlocking {
        redirect("/lidarr/api/v1/system/status")
        answer("""{"appName":"Lidarr","version":"3"}""")
        val root = "http://127.0.0.1:${server.port}"
        val (used, status) = LidarrClient.connect(cfg.copy(baseUrl = root))
        assertEquals("$root/lidarr", used.baseUrl)
        assertEquals("3", status.version)
        assertEquals("/api/v1/system/status", server.takeRequest().path)
        assertEquals("/lidarr/api/v1/system/status", server.takeRequest().path)
    }

    @Test fun `connecting does not follow other redirects`() {
        val root = cfg.copy(baseUrl = "http://127.0.0.1:${server.port}")
        redirect("/login?returnUrl=x")
        assertTrue(failure { LidarrClient.connect(root) }.contains("/login."))
        redirect("https://elsewhere.example/lidarr/api/v1/system/status")
        assertTrue(failure { LidarrClient.connect(root) }.contains("elsewhere.example"))
        redirect("/api/v1/system/status")   // to itself
        failure { LidarrClient.connect(root) }
        answer("""{"appName":"Sonarr"}""")
        assertEquals("That address is Sonarr, not Lidarr.", failure { LidarrClient.connect(root) })
        assertEquals(4, server.requestCount)
    }

    @Test fun `covers carry credentials to lidarr only`() {
        Images.config = cfg
        val other = MockWebServer().apply { start(); enqueue(MockResponse()) }
        // Lidarr redirects to another host: the key must stop at the first hop.
        server.enqueue(MockResponse().setResponseCode(302).setHeader("Location", other.url("/x.jpg")))
        Images.http.newCall(Request.Builder().url("${cfg.baseUrl}/a.jpg").build()).execute().close()
        assertEquals("KEY", server.takeRequest().getHeader("X-Api-Key"))
        val hop = other.takeRequest()
        assertNull(hop.getHeader("X-Api-Key"))
        assertNull(hop.getHeader("CF-Access-Client-Secret"))
        other.shutdown()
    }

    @Test fun `cover addresses`() {
        Images.config = cfg
        val poster = Cover("/lidarr/MediaCover/7/poster.jpg?lastWrite=63", "poster", "http://img.example/p.jpg")
        assertEquals("${cfg.baseUrl}/api/v1/mediacover/artist/7/poster-250.jpg?lastWrite=63", Images.artist(Artist(id = 7, images = listOf(poster))))
        val cover = Cover("/lidarr/MediaCover/Albums/8/cover.png", "cover")
        assertEquals("${cfg.baseUrl}/api/v1/mediacover/album/8/cover-500.png", Images.album(Album(id = 8, images = listOf(cover)), 500))
        assertEquals("https://img.example/p.jpg", Images.artist(Artist(id = 0, images = listOf(poster))))
        assertNull(Images.album(Album(id = 8)))
    }

    @Test fun `plain http is only for private addresses`() {
        listOf("http://192.168.5.1:8686", "http://100.64.1.2:8686", "http://box.tail1.ts.net:8686", "https://lidarr.example.com/base")
            .forEach { Address.parse(it) }
        listOf("http://lidarr.example.com", "http://8.8.8.8", "http://100.128.0.1", "192.168.1.1:8686", "ftp://10.0.0.1", "http://10.0.0.1.example.com")
            .forEach { bad -> assertThrows(bad, LidarrException::class.java) { Address.parse(bad) } }
    }
}
