package org.applebush.lidarr.data

import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import okhttp3.Call
import okhttp3.Callback
import okhttp3.HttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import java.io.IOException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

open class LidarrException(message: String) : IOException(message)

/** The server answered with a redirect, which is never followed. [to] is where it pointed. */
class RedirectException(val to: HttpUrl?, message: String) : LidarrException(message)

/** What to do with a new artist. [monitor] is one of Lidarr's MonitorTypes, e.g. all, future, latest, none. */
data class AddChoices(
    val rootFolder: String,
    val qualityProfileId: Int,
    val metadataProfileId: Int,
    val monitor: String,
    val search: Boolean,
)

/** Talks to one Lidarr server over its v1 API. */
class LidarrClient(private val cfg: Config) {

    private val base: HttpUrl = Address.parse(cfg.baseUrl)

    // ---------------------------------------------------------------- reads
    suspend fun status(): SystemStatus = get("system/status")
    suspend fun health(): List<Health> = get("health")
    suspend fun diskSpace(): List<DiskSpace> = get("diskspace")
    suspend fun rootFolders(): List<RootFolder> = get("rootfolder")
    suspend fun qualityProfiles(): List<Profile> = get("qualityprofile")
    suspend fun metadataProfiles(): List<Profile> = get("metadataprofile")

    suspend fun artists(): List<Artist> = get("artist")
    suspend fun artist(id: Int): Artist = get("artist/$id")
    suspend fun albums(artistId: Int): List<Album> = get("album", "artistId" to artistId)
    suspend fun album(id: Int): Album = get("album/$id")
    suspend fun tracks(albumId: Int): List<Track> = get("track", "albumId" to albumId)
    suspend fun trackFiles(albumId: Int): List<TrackFile> = get("trackfile", "albumId" to albumId)

    suspend fun queue(): Page<QueueItem> = get(
        "queue", "page" to 1, "pageSize" to 200,
        "includeUnknownArtistItems" to true, "includeArtist" to true, "includeAlbum" to true,
    )

    suspend fun history(page: Int): Page<HistoryItem> = get(
        "history", "page" to page, "pageSize" to PAGE, "sortKey" to "date", "sortDirection" to "descending",
        "includeArtist" to true, "includeAlbum" to true,
    )

    suspend fun missing(page: Int): Page<Album> = get(
        "wanted/missing", "page" to page, "pageSize" to PAGE, "sortKey" to "releaseDate",
        "sortDirection" to "descending", "includeArtist" to true, "monitored" to true,
    )

    suspend fun calendar(start: String, end: String): List<Album> =
        get("calendar", "start" to start, "end" to end, "includeArtist" to true, "unmonitored" to false)

    /** Artists and albums matching [term]. Lidarr asks its metadata service, so this can take several seconds. */
    suspend fun search(term: String): List<SearchHit> =
        call("GET", "search", listOf("term" to term), slow = true).jsonArray.mapNotNull { hit ->
            val o = hit.jsonObject
            val artist = o["artist"] as? JsonObject
            val album = o["album"] as? JsonObject
            when {
                album != null -> SearchHit(null, JSON.decodeFromJsonElement(album), album)
                artist != null -> SearchHit(JSON.decodeFromJsonElement(artist), null, artist)
                else -> null
            }
        }

    /** Live search of every indexer. Slow: Lidarr answers only when all of them have. */
    suspend fun releases(albumId: Int): List<Release> =
        JSON.decodeFromJsonElement(call("GET", "release", listOf("albumId" to albumId), slow = true))

    // ---------------------------------------------------------------- changes
    suspend fun grab(r: Release) {
        call("POST", "release", body = buildJsonObject {
            put("guid", r.guid)
            put("indexerId", r.indexerId)
        }, slow = true)
    }

    suspend fun monitorAlbums(ids: List<Int>, monitored: Boolean) {
        call("PUT", "album/monitor", body = buildJsonObject {
            putJsonArray("albumIds") { ids.forEach { add(it) } }
            put("monitored", monitored)
        })
    }

    /** The bulk editor changes only the fields it is given, so nothing else on the artist can be overwritten. */
    private suspend fun editArtist(id: Int, change: JsonObjectBuilder.() -> Unit) {
        call("PUT", "artist/editor", body = buildJsonObject {
            putJsonArray("artistIds") { add(id) }
            change()
        })
    }

    suspend fun monitorArtist(id: Int, monitored: Boolean) = editArtist(id) { put("monitored", monitored) }

    suspend fun setQualityProfile(id: Int, profileId: Int) = editArtist(id) { put("qualityProfileId", profileId) }

    suspend fun deleteArtist(id: Int, deleteFiles: Boolean, exclude: Boolean) {
        call("DELETE", "artist/$id", listOf("deleteFiles" to deleteFiles, "addImportListExclusion" to exclude), slow = true)
    }

    suspend fun removeFromQueue(id: Int, removeFromClient: Boolean, blocklist: Boolean, searchAgain: Boolean) {
        call("DELETE", "queue/$id", listOf(
            "removeFromClient" to removeFromClient, "blocklist" to blocklist, "skipRedownload" to !searchAgain,
        ))
    }

    suspend fun addArtist(hit: SearchHit, c: AddChoices): Artist {
        val body = withArtistChoices(hit.raw.jsonObject, c, onlyAlbum = null)
        return JSON.decodeFromJsonElement(call("POST", "artist", body = body, slow = true))
    }

    /**
     * Adds one album. If its artist is new, the artist is added too, with only this album monitored:
     * without albumsToMonitor, Lidarr's first refresh would un-monitor the album just asked for.
     */
    suspend fun addAlbum(hit: SearchHit, c: AddChoices): Album {
        val raw = hit.raw.jsonObject
        val artist = raw["artist"]?.jsonObject ?: throw LidarrException("Lidarr didn't say who this album is by.")
        val isNew = (artist["id"] as? JsonPrimitive)?.contentOrNull.let { it == null || it == "0" }
        val body = buildJsonObject {
            raw.forEach { (k, v) -> put(k, v) }
            put("monitored", true)
            putJsonObject("addOptions") { put("searchForNewAlbum", c.search) }
            put("artist", if (isNew) withArtistChoices(artist, c, onlyAlbum = hit.album!!.foreignAlbumId) else artist)
        }
        return JSON.decodeFromJsonElement(call("POST", "album", body = body, slow = true))
    }

    private fun withArtistChoices(artist: JsonObject, c: AddChoices, onlyAlbum: String?) = buildJsonObject {
        artist.forEach { (k, v) -> put(k, v) }
        put("monitored", true)
        put("monitorNewItems", if (onlyAlbum == null && c.monitor in setOf("all", "future", "missing")) "all" else "none")
        put("qualityProfileId", c.qualityProfileId)
        put("metadataProfileId", c.metadataProfileId)
        put("rootFolderPath", c.rootFolder)
        putJsonObject("addOptions") {
            put("monitor", if (onlyAlbum == null) c.monitor else "none")
            if (onlyAlbum != null) put("albumsToMonitor", buildJsonArray { add(onlyAlbum) })
            // For a single album, the album's own search option does the searching.
            put("searchForMissingAlbums", onlyAlbum == null && c.search)
        }
    }

    // ---------------------------------------------------------------- commands
    suspend fun searchAlbums(ids: List<Int>) = command("AlbumSearch") { putJsonArray("albumIds") { ids.forEach { add(it) } } }
    suspend fun searchArtist(id: Int) = command("ArtistSearch") { put("artistId", id) }
    suspend fun searchAllMissing() = command("MissingAlbumSearch")
    suspend fun refreshArtist(id: Int) = command("RefreshArtist") { put("artistId", id) }
    suspend fun commandStatus(id: Int): Command = get("command/$id")

    private suspend fun command(name: String, args: JsonObjectBuilder.() -> Unit = {}): Command =
        JSON.decodeFromJsonElement(call("POST", "command", body = buildJsonObject { put("name", name); args() }))

    // ---------------------------------------------------------------- plumbing
    private suspend inline fun <reified T> get(path: String, vararg query: Pair<String, Any>): T {
        val body = call("GET", path, query.toList())
        return withContext(Dispatchers.Default) {
            try {
                JSON.decodeFromJsonElement<T>(body)
            } catch (e: IllegalArgumentException) {   // includes SerializationException
                throw LidarrException("Lidarr's answer for ${path.substringBefore('/')} wasn't in the expected format.")
            }
        }
    }

    private suspend fun call(
        method: String,
        path: String,
        query: List<Pair<String, Any>> = emptyList(),
        body: JsonElement? = null,
        slow: Boolean = false,
    ): JsonElement {
        val url = base.newBuilder().addPathSegments("api/v1/$path")
            .apply { query.forEach { (k, v) -> addQueryParameter(k, v.toString()) } }
            .build()
        val req = Request.Builder().url(url).header("Accept", "application/json")
            .apply { cfg.headers().forEach { (k, v) -> header(k, v) } }
            .method(method, body?.toString()?.toRequestBody(JSON_TYPE))
            .build()
        return withContext(Dispatchers.IO) {
            val (code, text) = try {
                (if (slow) SLOW else HTTP).newCall(req).await().use { resp ->
                    if (resp.isRedirect) throw redirected(resp)
                    resp.code to (resp.body?.string() ?: "")
                }
            } catch (e: LidarrException) {
                throw e
            } catch (e: IOException) {
                throw LidarrException(networkMessage(e))
            }
            parse(code, text)
        }
    }

    private fun redirected(resp: Response): RedirectException {
        val to = resp.header("Location")?.let { resp.request.url.resolve(it) }
        return RedirectException(to, when {
            to == null -> "The server sent a redirect without saying where to."
            to.host.endsWith("cloudflareaccess.com") ->
                "Cloudflare Access blocked the request (sent to its login page). Check the service token and the Service Auth policy."
            else -> "The server redirected to ${to.newBuilder().query(null).build()}. Check the address: http vs https, " +
                "and the URL base (Settings → General in Lidarr) if you use one."
        })
    }

    private fun networkMessage(e: IOException): String = when (e) {
        is SocketTimeoutException -> "Lidarr took too long to answer."
        is UnknownHostException -> "Can't find ${base.host}. Check the address and your connection."
        is ConnectException -> "Can't reach ${base.host}:${base.port}. Is Lidarr running, and are you on the right network?"
        else -> "Connection failed: ${e.message ?: e.javaClass.simpleName}"
    }

    private fun parse(code: Int, body: String): JsonElement {
        val text = body.trimStart()
        if (code !in 200..299) {
            val detail = serverMessage(text)
            throw LidarrException(
                when {
                    code == 401 -> "Lidarr rejected the API key."
                    code == 403 -> "Access denied (403). If this address goes through Cloudflare Access, check the service token."
                    detail != null -> detail
                    code == 404 -> "Not found (404). Check the address, including the URL base if you use one."
                    code in setOf(502, 503, 504, 521, 522, 523) -> "Lidarr isn't answering ($code). Is it running?"
                    code == 524 -> "Cloudflare gave up waiting for Lidarr. Try again on the LAN or over Tailscale."
                    else -> "Lidarr returned an error (HTTP $code)."
                }
            )
        }
        if (text.isEmpty()) return JsonObject(emptyMap())   // deletes and some updates have no body
        if (text.startsWith("<")) {
            throw LidarrException("Got a web page instead of API data. Check the address, including the URL base if you use one.")
        }
        return try {
            Json.parseToJsonElement(text)
        } catch (e: IllegalArgumentException) {
            throw LidarrException("Lidarr sent an unreadable answer.")
        }
    }

    /** Lidarr explains errors as {"message": ...}, or as a list of failed validations. */
    private fun serverMessage(text: String): String? {
        fun str(o: JsonElement?, key: String) =
            ((o as? JsonObject)?.get(key) as? JsonPrimitive)?.contentOrNull?.ifBlank { null }
        return when (val j = runCatching { Json.parseToJsonElement(text) }.getOrNull()) {
            is JsonArray -> j.mapNotNull { str(it, "errorMessage") }.distinct().joinToString("\n").ifBlank { null }
            is JsonObject -> str(j, "message")
            else -> null
        }
    }

    companion object {
        const val PAGE = 50

        /**
         * Checks that [cfg] reaches a Lidarr, and returns the settings that worked. When Lidarr has a URL
         * base and the address lacks it, Lidarr redirects /api/... to /base/api/... on the same server,
         * which says what the base is.
         */
        suspend fun connect(cfg: Config): Pair<Config, SystemStatus> {
            val (used, status) = try {
                cfg to LidarrClient(cfg).status()
            } catch (e: RedirectException) {
                val fixed = withUrlBase(cfg, e.to) ?: throw e
                fixed to LidarrClient(fixed).status()
            }
            if (status.appName != "Lidarr") {
                throw LidarrException("That address is ${status.appName.ifBlank { "something else" }}, not Lidarr.")
            }
            return used to status
        }

        private fun withUrlBase(cfg: Config, to: HttpUrl?): Config? {
            val base = Address.parse(cfg.baseUrl)
            if (to == null || !Address.sameServer(base, to) || !to.encodedPath.endsWith(STATUS_PATH)) return null
            val path = to.encodedPath.removeSuffix(STATUS_PATH)
            if (path == base.encodedPath.trimEnd('/')) return null
            return cfg.copy(baseUrl = base.newBuilder().encodedPath(path.ifEmpty { "/" }).build().toString().trimEnd('/'))
        }

        private const val STATUS_PATH = "/api/v1/system/status"
        private val JSON_TYPE = "application/json".toMediaType()
        val JSON = Json { ignoreUnknownKeys = true; coerceInputValues = true; explicitNulls = false }

        // Redirects are never followed, so the API key can't be carried to another host.
        private val HTTP: OkHttpClient = OkHttpClient.Builder()
            .followRedirects(false)
            .followSslRedirects(false)
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(45, TimeUnit.SECONDS)
            .build()
        private val SLOW: OkHttpClient = HTTP.newBuilder().readTimeout(4, TimeUnit.MINUTES).build()
    }
}

/** Runs the call so that leaving a screen cancels its request. */
private suspend fun Call.await(): Response = suspendCancellableCoroutine { cont ->
    cont.invokeOnCancellation { cancel() }
    enqueue(object : Callback {
        override fun onFailure(call: Call, e: IOException) {
            if (cont.isActive) cont.resumeWithException(e)
        }

        override fun onResponse(call: Call, response: Response) {
            if (cont.isActive) cont.resume(response) else response.close()
        }
    })
}
