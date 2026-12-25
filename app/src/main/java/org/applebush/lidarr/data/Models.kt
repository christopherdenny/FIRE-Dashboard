package org.applebush.lidarr.data

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement

// Only the fields the app shows. Unknown fields are ignored and nulls fall back to the defaults,
// so a newer Lidarr that adds or drops something doesn't break parsing.

@Serializable
data class Cover(val url: String? = null, val coverType: String = "", val remoteUrl: String? = null)

@Serializable
data class Ratings(val votes: Int = 0, val value: Double = 0.0)

@Serializable
data class Stats(
    val albumCount: Int = 0,
    val trackFileCount: Int = 0,
    val trackCount: Int = 0,          // tracks that are wanted or on disk
    val totalTrackCount: Int = 0,
    val sizeOnDisk: Long = 0,
    val percentOfTracks: Double = 0.0,
)

@Serializable
data class Artist(
    val id: Int = 0,
    val artistName: String = "",
    val sortName: String = "",
    val foreignArtistId: String = "",
    val disambiguation: String? = null,
    val artistType: String? = null,
    val status: String = "",
    val overview: String? = null,
    val images: List<Cover> = emptyList(),
    val remotePoster: String? = null,
    val path: String? = null,
    val qualityProfileId: Int = 0,
    val metadataProfileId: Int = 0,
    val monitored: Boolean = false,
    val genres: List<String> = emptyList(),
    val added: String? = null,
    val statistics: Stats? = null,
)

@Serializable
data class Album(
    val id: Int = 0,
    val title: String = "",
    val disambiguation: String? = null,
    val overview: String? = null,
    val artistId: Int = 0,
    val foreignAlbumId: String = "",
    val monitored: Boolean = false,
    val albumType: String? = null,
    val secondaryTypes: List<String> = emptyList(),
    val releaseDate: String? = null,
    val images: List<Cover> = emptyList(),
    val remoteCover: String? = null,
    val artist: Artist? = null,
    val statistics: Stats? = null,
    val duration: Long = 0,
) {
    val complete: Boolean get() = statistics.let { it != null && it.totalTrackCount > 0 && it.trackFileCount >= it.totalTrackCount }
}

@Serializable
data class NamedQuality(val name: String = "")

@Serializable
data class QualityModel(val quality: NamedQuality = NamedQuality())

@Serializable
data class TrackFile(val id: Int = 0, val albumId: Int = 0, val size: Long = 0, val quality: QualityModel = QualityModel())

@Serializable
data class Track(
    val id: Int = 0,
    val title: String = "",
    val trackNumber: String = "",
    val absoluteTrackNumber: Int = 0,
    val mediumNumber: Int = 1,
    val duration: Long = 0,
    val hasFile: Boolean = false,
    val trackFileId: Int = 0,
)

@Serializable
data class StatusMessage(val title: String? = null, val messages: List<String> = emptyList())

@Serializable
data class QueueItem(
    val id: Int = 0,
    val artistId: Int = 0,
    val albumId: Int = 0,
    val artist: Artist? = null,
    val album: Album? = null,
    val quality: QualityModel = QualityModel(),
    val title: String = "",
    val size: Double = 0.0,
    val sizeleft: Double = 0.0,
    val timeleft: String? = null,
    val status: String = "",
    val trackedDownloadStatus: String = "",
    val trackedDownloadState: String = "",
    val statusMessages: List<StatusMessage> = emptyList(),
    val errorMessage: String? = null,
    val protocol: String = "",
    val downloadClient: String? = null,
    val indexer: String? = null,
) {
    val progress: Float get() = if (size > 0) (1 - sizeleft / size).toFloat().coerceIn(0f, 1f) else 0f
}

@Serializable
data class HistoryItem(
    val id: Int = 0,
    val albumId: Int = 0,
    val artistId: Int = 0,
    val sourceTitle: String = "",
    val quality: QualityModel = QualityModel(),
    val date: String = "",
    val eventType: String = "",
    val artist: Artist? = null,
    val album: Album? = null,
)

@Serializable
data class Page<T>(val page: Int = 1, val totalRecords: Int = 0, val records: List<T> = emptyList())

@Serializable
data class Release(
    val guid: String = "",
    val indexerId: Int = 0,
    val indexer: String? = null,
    val title: String = "",
    val quality: QualityModel = QualityModel(),
    val size: Long = 0,
    val age: Int = 0,
    val seeders: Int? = null,
    val leechers: Int? = null,
    val protocol: String = "",
    val rejected: Boolean = false,
    val rejections: List<String> = emptyList(),
    val downloadAllowed: Boolean = false,
    val customFormatScore: Int = 0,
)

@Serializable
data class Profile(val id: Int = 0, val name: String = "")

@Serializable
data class RootFolder(
    val id: Int = 0,
    val name: String? = null,
    val path: String = "",
    val defaultQualityProfileId: Int = 0,
    val defaultMetadataProfileId: Int = 0,
    val accessible: Boolean = true,
    val freeSpace: Long? = null,
)

@Serializable
data class Command(val id: Int = 0, val name: String = "", val status: String = "", val message: String? = null) {
    val finished: Boolean get() = status !in setOf("", "queued", "started")
    val succeeded: Boolean get() = status == "completed"
}

@Serializable
data class SystemStatus(val appName: String = "", val version: String = "", val branch: String? = null)

@Serializable
data class Health(val source: String = "", val type: String = "", val message: String = "")

@Serializable
data class DiskSpace(val path: String = "", val label: String? = null, val freeSpace: Long = 0, val totalSpace: Long = 0)

/** A search result: exactly one of artist or album. [raw] is what Lidarr sent, which it wants back when adding. */
data class SearchHit(val artist: Artist?, val album: Album?, val raw: JsonElement)
