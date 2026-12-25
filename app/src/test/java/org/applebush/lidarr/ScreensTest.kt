@file:OptIn(ExperimentalTestApi::class)

package org.applebush.lidarr

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import kotlinx.coroutines.test.StandardTestDispatcher
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.applebush.lidarr.data.Config
import org.applebush.lidarr.ui.App
import org.applebush.lidarr.ui.AppViewModel
import org.applebush.lidarr.ui.LidarrTheme
import org.applebush.lidarr.ui.Tab
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config as RoboConfig
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowDialog
import java.io.File
import java.time.LocalDate
import java.util.concurrent.CopyOnWriteArrayList

/** Walks the app against a pretend Lidarr, and saves a picture of each screen to app/build/screenshots. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@RoboConfig(sdk = [34], qualifiers = "w400dp-h850dp-xhdpi", application = Application::class)
class ScreensTest {
    // The default test dispatcher resumes on network threads, which loses updates now and then.
    // This one resumes on the main thread, as the app does on a phone.
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>(StandardTestDispatcher())
    private val server = MockWebServer()
    private val calls = CopyOnWriteArrayList<String>()
    private val day = LocalDate.now()

    private fun artist(id: Int, name: String, have: Int, want: Int, monitored: Boolean = true) =
        """{"id":$id,"artistName":"$name","sortName":"${name.lowercase()}","monitored":$monitored,"qualityProfileId":1,"overview":"A band formed in a garage, with a long and storied history of records, tours and line-up changes that goes on for a while and then some more so that it wraps.","genres":["Rock","Indie"],"path":"/music/$name","statistics":{"trackFileCount":$have,"trackCount":$want,"totalTrackCount":$want,"sizeOnDisk":5368709120}}"""

    private fun album(id: Int, title: String, have: Int, date: LocalDate, type: String = "Album") =
        """{"id":$id,"title":"$title","artistId":1,"monitored":true,"albumType":"$type","secondaryTypes":[],"releaseDate":"${date}T00:00:00Z","artist":${artist(1, "Paper Lanterns", 20, 30)},"statistics":{"trackFileCount":$have,"trackCount":10,"totalTrackCount":10,"sizeOnDisk":314572800}}"""

    private fun page(vararg records: String) = """{"page":1,"totalRecords":${records.size},"records":[${records.joinToString(",")}]}"""

    private fun reply(r: RecordedRequest): String? = when (r.requestUrl!!.encodedPath.removePrefix("/api/v1/")) {
        "artist" -> if (r.method == "POST") artist(1, "Paper Lanterns", 0, 0) else listOf(artist(1, "Paper Lanterns", 20, 30), artist(2, "Quiet Harbor", 12, 12), artist(3, "The Long Afternoon Orchestra", 0, 0, false), artist(4, "Zephyr", 3, 40)).joinToString(",", "[", "]")
        "artist/1" -> artist(1, "Paper Lanterns", 20, 30)
        "album" -> listOf(album(10, "First Light", 10, day.minusYears(3)), album(11, "Second Wind", 4, day.minusYears(1)), album(12, "Glow", 0, day.minusDays(3), "Single")).joinToString(",", "[", "]")
        "album/11" -> album(11, "Second Wind", 4, day.minusYears(1))
        "track" -> (1..10).joinToString(",", "[", "]") { """{"id":$it,"title":"Song number $it","trackNumber":"$it","absoluteTrackNumber":$it,"mediumNumber":${if (it > 6) 2 else 1},"duration":${180000 + it * 7000},"hasFile":${it <= 4},"trackFileId":${if (it <= 4) it else 0}}""" }
        "trackfile" -> (1..4).joinToString(",", "[", "]") { """{"id":$it,"quality":{"quality":{"name":"FLAC"}}}""" }
        "qualityprofile" -> """[{"id":1,"name":"Lossless"},{"id":2,"name":"Any"}]"""
        "metadataprofile" -> """[{"id":1,"name":"Standard"},{"id":2,"name":"None"}]"""
        "rootfolder" -> """[{"id":1,"path":"/music","freeSpace":99999999999}]"""
        "calendar" -> "[${album(20, "Tomorrow's Record", 0, day.plusDays(1))},${album(21, "Later On", 0, day.plusDays(30))},${album(22, "Just Out", 10, day.minusDays(4))}]"
        "wanted/missing" -> page(album(11, "Second Wind", 4, day.minusYears(1)), album(12, "Glow", 0, day.minusDays(3), "Single"))
        "queue" -> page(
            """{"id":1,"title":"x","album":${album(11, "Second Wind", 4, day)},"artist":${artist(1, "Paper Lanterns", 1, 2)},"quality":{"quality":{"name":"FLAC"}},"size":400000000,"sizeleft":100000000,"timeleft":"00:03:20","status":"downloading","trackedDownloadStatus":"ok","trackedDownloadState":"downloading"}""",
            """{"id":2,"title":"Unknown.Release-GRP","size":400000000,"sizeleft":0,"status":"completed","trackedDownloadStatus":"warning","trackedDownloadState":"importPending","statusMessages":[{"title":"x","messages":["Couldn't find similar album for Unknown.Release-GRP"]}]}""",
        )
        "history" -> page("""{"id":1,"eventType":"grabbed","date":"${java.time.Instant.now().minusSeconds(7200)}","album":${album(11, "Second Wind", 4, day)},"artist":${artist(1, "Paper Lanterns", 1, 2)},"quality":{"quality":{"name":"FLAC"}}}""")
        "release" -> """[{"guid":"a","indexerId":1,"indexer":"Indexer","title":"Paper Lanterns - Second Wind (WEB FLAC)","quality":{"quality":{"name":"FLAC"}},"size":314572800,"age":12,"protocol":"usenet","downloadAllowed":true},{"guid":"b","indexerId":1,"indexer":"Indexer","title":"Paper Lanterns - Second Wind (MP3)","quality":{"quality":{"name":"MP3-128"}},"size":52428800,"age":400,"protocol":"torrent","seeders":3,"rejected":true,"rejections":["MP3-128 is not wanted in profile"],"downloadAllowed":true}]"""
        "search" -> """[{"id":1,"artist":{"id":0,"artistName":"Paper Lanterns","artistType":"Group","disambiguation":"US indie band"}},{"id":2,"artist":${artist(2, "Quiet Harbor", 12, 12)}},{"id":3,"album":{"id":0,"title":"Paper","foreignAlbumId":"z","albumType":"EP","releaseDate":"2020-01-02T00:00:00Z","artist":{"id":0,"artistName":"Folds"}}}]"""
        "system/status" -> """{"appName":"Lidarr","version":"3.0.0.1"}"""
        "health" -> """[{"type":"warning","message":"Indexers unavailable due to failures: Indexer"}]"""
        "diskspace" -> """[{"path":"/music","freeSpace":900000000000,"totalSpace":4000000000000}]"""
        "album/monitor", "command" -> """{"id":1,"status":"completed"}"""
        else -> null
    }

    @Before fun start() {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                calls += "${request.method} ${request.path}"
                return reply(request)?.let { MockResponse().setBody(it) } ?: MockResponse().setResponseCode(404)
            }
        }
        server.start()
    }

    @After fun stop() = server.shutdown()

    private fun await(text: String) = rule.waitUntil(15_000) { rule.onAllNodesWithText(text, substring = true).fetchSemanticsNodes().isNotEmpty() }

    private fun shoot(name: String, v: View = rule.activity.window.decorView) {
        rule.waitForIdle()
        rule.runOnUiThread {
            val b = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888)
            v.draw(Canvas(b))
            File("build/screenshots").apply { mkdirs() }.resolve("$name.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
    }

    private fun launch(connected: Boolean): AppViewModel {
        val vm = AppViewModel(rule.activity.application)
        if (connected) vm.use(Config("http://127.0.0.1:${server.port}", "KEY"))
        rule.setContent { LidarrTheme { App(vm) } }
        return vm
    }

    @Test fun setup() {
        launch(connected = false)
        await("Connect to Lidarr")
        shoot("0-setup")
    }

    @Test fun browse() {
        val vm = launch(connected = true)
        await("Quiet Harbor"); shoot("1-library")
        rule.onNodeWithText("Paper Lanterns").performClick()
        await("Second Wind"); shoot("2-artist")
        rule.onNodeWithText("Second Wind").performClick()
        await("Song number 1"); shoot("3-album")
        rule.onNodeWithText("Choose a release").performClick()
        await("WEB FLAC"); shoot("4-releases")
        rule.onNodeWithContentDescription("Back").performClick()
        await("Song number 1")
        rule.onNodeWithText("Search").performClick()
        rule.waitUntil(15_000) { "POST /api/v1/command" in calls }
        rule.onNodeWithContentDescription("Monitored. Tap to stop monitoring").performClick()
        rule.waitUntil(15_000) { "PUT /api/v1/album/monitor" in calls }
        assertTrue(calls.count { it.startsWith("GET /api/v1/release") } == 1)
        rule.runOnUiThread { vm.stack.clear() }
        for ((tab, text) in listOf(Tab.CALENDAR to "Later On", Tab.WANTED to "2 missing", Tab.ACTIVITY to "Can't import")) {
            rule.runOnUiThread { vm.select(tab) }
            await(text); shoot("5-${tab.name.lowercase()}")
        }
        rule.onNodeWithText("History").performClick()
        await("Grabbed"); shoot("6-history")
        rule.runOnUiThread { vm.select(Tab.LIBRARY) }
        rule.onNodeWithContentDescription("Settings").performClick()
        await("Indexers unavailable"); shoot("7-settings")
    }

    @Test fun add() {
        val vm = launch(connected = true)
        rule.runOnUiThread { vm.select(Tab.ADD) }
        await("Find new music")
        rule.onNode(hasSetTextAction()).performTextInput("paper")
        await("US indie band"); shoot("8-search")
        rule.onNode(hasText("Paper Lanterns")).performClick()
        await("Add Paper Lanterns")
        await("Release types")
        shoot("9-add", ShadowDialog.getLatestDialog().window!!.decorView)
        rule.onNode(hasText("Add") and hasAnyAncestor(isDialog())).performClick()
        await("Second Wind")   // the new artist's page
        assertTrue("POST /api/v1/artist" in calls)
    }
}
