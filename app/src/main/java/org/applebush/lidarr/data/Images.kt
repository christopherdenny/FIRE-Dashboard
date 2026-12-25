package org.applebush.lidarr.data

import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

/** Cover art addresses, and the HTTP client that fetches them. */
object Images {
    @Volatile var config: Config? = null

    /**
     * Search results use artwork from public hosts, so credentials are added per network hop and only
     * when that hop is the Lidarr server itself. A redirect elsewhere never carries them.
     */
    val http: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .addNetworkInterceptor { chain ->
                val req = chain.request()
                val cfg = config
                val ours = cfg != null && Address.sameServer(req.url, Address.parse(cfg.baseUrl))
                val b = req.newBuilder()
                if (ours) cfg!!.headers().forEach { (k, v) -> b.header(k, v) }
                chain.proceed(b.build())
            }
            .build()
    }

    fun artist(a: Artist?, size: Int = 250): String? =
        a?.let { (if (it.id > 0) local(it.images, "poster", "artist", it.id, size) else null) ?: remote(it.remotePoster, it.images, "poster") }

    fun album(a: Album?, size: Int = 250): String? =
        a?.let { (if (it.id > 0) local(it.images, "cover", "album", it.id, size) else null) ?: remote(it.remoteCover, it.images, "cover") }

    /**
     * Lidarr reports covers as /MediaCover/..., which needs a browser login. The same files are served
     * with the API key under /api/v1/mediacover. A missing resized copy falls back to the original there.
     */
    private fun local(images: List<Cover>, type: String, kind: String, id: Int, size: Int): String? {
        val base = config?.baseUrl ?: return null
        val url = images.firstOrNull { it.coverType == type }?.url ?: return null
        val file = url.substringBefore('?').substringAfterLast('/')
        val ext = file.substringAfterLast('.', "").lowercase()
        if (ext !in setOf("jpg", "png", "gif")) return null   // the only types that route accepts
        val version = url.substringAfter('?', "").let { if (it.isEmpty()) "" else "?$it" }
        return "$base/api/v1/mediacover/$kind/$id/${file.substringBeforeLast('.')}-$size.$ext$version"
    }

    private fun remote(direct: String?, images: List<Cover>, type: String): String? {
        val url = direct?.ifBlank { null } ?: images.firstOrNull { it.coverType == type }?.remoteUrl
        return url?.replaceFirst("http://", "https://")
    }
}
