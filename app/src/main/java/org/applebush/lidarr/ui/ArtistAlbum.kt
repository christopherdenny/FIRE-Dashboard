package org.applebush.lidarr.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import org.applebush.lidarr.data.Album
import org.applebush.lidarr.data.Artist
import org.applebush.lidarr.data.Images
import org.applebush.lidarr.data.Profile
import org.applebush.lidarr.data.Release
import org.applebush.lidarr.data.Track
import org.applebush.lidarr.data.TrackFile

private data class ArtistData(val artist: Artist, val albums: List<Album>, val profiles: List<Profile>)
private data class AlbumData(val album: Album, val tracks: List<Track>, val files: Map<Int, TrackFile>)

private val TYPE_ORDER = listOf("Album", "EP", "Single", "Broadcast", "Other")

@Composable
private fun Overview(text: String?) {
    if (text.isNullOrBlank()) return
    var open by remember { mutableStateOf(false) }
    Text(
        text, color = Muted, fontSize = 14.sp, maxLines = if (open) Int.MAX_VALUE else 3, overflow = TextOverflow.Ellipsis,
        modifier = Modifier.fillMaxWidth().clickable { open = !open }.padding(horizontal = 16.dp, vertical = 8.dp),
    )
}

@Composable
fun ArtistScreen(vm: AppViewModel, id: Int) {
    val load = vm.rememberLoad("artist/$id") { c ->
        coroutineScope {
            val a = async { c.artist(id) }
            val al = async { c.albums(id) }
            val p = async { c.qualityProfiles() }
            ArtistData(a.await(), al.await(), p.await())
        }
    }
    var deleting by remember { mutableStateOf(false) }
    var pickingQuality by remember { mutableStateOf(false) }

    Loaded(load) { (artist, albums, profiles) ->
        val groups = remember(albums) {
            albums.sortedByDescending { it.releaseDate ?: "" }
                .groupBy { it.albumType?.ifBlank { null } ?: "Other" }
                .toSortedMap(compareBy({ TYPE_ORDER.indexOf(it).let { i -> if (i < 0) 99 else i } }, { it }))
        }
        LazyColumn(Modifier.fillMaxSize()) {
            item {
                Row(Modifier.fillMaxWidth().padding(16.dp, 8.dp, 8.dp, 8.dp)) {
                    Art(Images.artist(artist, 500), Modifier.size(120.dp), corner = 12.dp)
                    Column(Modifier.weight(1f).padding(start = 16.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text(artist.artistName, color = TextMain, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                        artist.disambiguation?.ifBlank { null }?.let { Text(it, color = Muted, fontSize = 13.sp) }
                        Text(
                            listOfNotNull(trackCount(artist.statistics), artist.statistics?.sizeOnDisk?.takeIf { it > 0 }?.let(::bytes))
                                .joinToString(" · "),
                            color = Muted, fontSize = 13.sp,
                        )
                        artist.genres.take(3).joinToString(", ").ifBlank { null }?.let { Text(it, color = Muted, fontSize = 13.sp) }
                    }
                    MonitorButton(artist.monitored) { on ->
                        vm.act(if (on) "Monitoring ${artist.artistName}" else "Stopped monitoring ${artist.artistName}") { it.monitorArtist(id, on) }
                    }
                }
            }
            if (!artist.monitored) item {
                Text(
                    "This artist isn't monitored, so Lidarr won't look for its albums on its own, even monitored ones.",
                    color = Warn, fontSize = 13.sp, modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                )
            }
            item { Overview(artist.overview) }
            item {
                Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = {
                            vm.runCommand("Searching for ${artist.artistName}'s monitored albums…", "Search finished for ${artist.artistName}") { it.searchArtist(id) }
                        }) { Text("Search monitored") }
                        OutlinedButton(onClick = {
                            vm.runCommand("Refreshing ${artist.artistName}…", "${artist.artistName} is up to date") { it.refreshArtist(id) }
                        }) { Text("Refresh") }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        TextButton(onClick = { pickingQuality = true }) {
                            Text("Quality: ${profiles.firstOrNull { it.id == artist.qualityProfileId }?.name ?: "unknown"}")
                        }
                        TextButton(onClick = { deleting = true }) { Text("Remove artist", color = Bad) }
                    }
                }
            }
            if (albums.isEmpty()) item {
                EmptyNote("No albums yet", "If you just added this artist, Lidarr may still be fetching them. Pull down to check again.")
            }
            groups.forEach { (type, list) ->
                item(key = "type-$type") { SectionTitle("${if (type.endsWith("s") || type == "Other") type else "${type}s"} (${list.size})") }
                items(list, key = { it.id }) { a -> AlbumRow(vm, a, showArtist = false) }
            }
            item { androidx.compose.foundation.layout.Spacer(Modifier.padding(12.dp)) }
        }

        if (pickingQuality) {
            var choice by remember { mutableStateOf(profiles.firstOrNull { it.id == artist.qualityProfileId }) }
            ConfirmDialog("Quality profile", "Save", onDismiss = { pickingQuality = false }, onConfirm = {
                choice?.let { p -> vm.act("Quality set to ${p.name}") { it.setQualityProfile(id, p.id) } }
            }) { Picker("Profile", profiles, choice, { it.name }) { choice = it } }
        }
        if (deleting) {
            var files by remember { mutableStateOf(false) }
            var exclude by remember { mutableStateOf(false) }
            ConfirmDialog("Remove ${artist.artistName}?", "Remove", destructive = true, onDismiss = { deleting = false }, onConfirm = {
                vm.act { c ->
                    c.deleteArtist(id, files, exclude)
                    vm.say("Removed ${artist.artistName}")
                    vm.stack.removeAll { it is Screen.ArtistPage && it.id == id }
                }
            }) {
                ToggleRow("Delete the music files too", if (files) "Deletes everything in ${artist.path ?: "the artist folder"}" else "Files stay on disk", files) { files = it }
                ToggleRow("Block import lists from re-adding", null, exclude) { exclude = it }
            }
        }
    }
}

@Composable
fun AlbumRow(vm: AppViewModel, a: Album, showArtist: Boolean) {
    val kind = albumKind(a.albumType, a.secondaryTypes)
    MediaRow(
        art = Images.album(a),
        title = a.title,
        line2 = if (showArtist) a.artist?.artistName else listOfNotNull(year(a.releaseDate) ?: "No date", a.secondaryTypes.joinToString(" · ").ifBlank { null }).joinToString(" · "),
        line3 = if (showArtist) listOfNotNull(kind, trackCount(a.statistics)).joinToString(" · ") else trackCount(a.statistics),
        line3Color = albumProgressColor(a),
        onClick = { vm.open(Screen.AlbumPage(a.id, a.title)) },
    ) {
        MonitorButton(a.monitored) { on ->
            vm.act(if (on) "Monitoring ${a.title}" else "Stopped monitoring ${a.title}") { it.monitorAlbums(listOf(a.id), on) }
        }
    }
}

@Composable
fun AlbumScreen(vm: AppViewModel, id: Int) {
    val load = vm.rememberLoad("album/$id") { c ->
        coroutineScope {
            val a = async { c.album(id) }
            val t = async { c.tracks(id) }
            val f = async { c.trackFiles(id) }
            AlbumData(a.await(), t.await(), f.await().associateBy { it.id })
        }
    }
    Loaded(load) { (album, tracks, files) ->
        val discs = remember(tracks) { tracks.sortedWith(compareBy({ it.mediumNumber }, { it.absoluteTrackNumber })).groupBy { it.mediumNumber } }
        LazyColumn(Modifier.fillMaxSize()) {
            item {
                Row(Modifier.fillMaxWidth().padding(16.dp, 8.dp, 8.dp, 8.dp)) {
                    Art(Images.album(album, 500), Modifier.size(120.dp), corner = 12.dp)
                    Column(Modifier.weight(1f).padding(start = 16.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text(album.title, color = TextMain, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                        album.artist?.let { ar ->
                            Text(ar.artistName, color = Good, fontSize = 15.sp, modifier = Modifier.clickable { vm.open(Screen.ArtistPage(ar.id, ar.artistName)) })
                        }
                        Text(albumKind(album.albumType, album.secondaryTypes), color = Muted, fontSize = 13.sp)
                        Text(longDay(releaseDay(album.releaseDate)), color = Muted, fontSize = 13.sp)
                        Text(
                            listOfNotNull(trackCount(album.statistics), album.statistics?.sizeOnDisk?.takeIf { it > 0 }?.let(::bytes)).joinToString(" · "),
                            color = albumProgressColor(album), fontSize = 13.sp,
                        )
                    }
                    MonitorButton(album.monitored) { on ->
                        vm.act(if (on) "Monitoring ${album.title}" else "Stopped monitoring ${album.title}") { it.monitorAlbums(listOf(id), on) }
                    }
                }
            }
            item {
                Row(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = {
                        vm.runCommand("Searching for ${album.title}…", "Search finished for ${album.title}") { it.searchAlbums(listOf(id)) }
                    }) { Text("Search") }
                    OutlinedButton(onClick = { vm.open(Screen.ReleasesPage(id, album.title)) }) { Text("Choose a release") }
                }
            }
            item { Overview(album.overview) }
            if (tracks.isEmpty()) item { EmptyNote("No track list", "Lidarr hasn't loaded the tracks for this album yet.") }
            discs.forEach { (disc, list) ->
                if (discs.size > 1) item(key = "disc-$disc") { SectionTitle("Disc $disc") }
                items(list, key = { it.id }) { t -> TrackRow(t, files[t.trackFileId]) }
            }
            item { androidx.compose.foundation.layout.Spacer(Modifier.padding(12.dp)) }
        }
    }
}

@Composable
private fun TrackRow(t: Track, file: TrackFile?) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 9.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(t.trackNumber, color = Muted, fontSize = 13.sp, modifier = Modifier.width(32.dp))
        Column(Modifier.weight(1f)) {
            Text(t.title, color = if (t.hasFile) TextMain else Muted, fontSize = 15.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
            file?.quality?.quality?.name?.ifBlank { null }?.let { Text(it, color = Muted, fontSize = 12.sp) }
        }
        if (t.duration > 0) Text(length(t.duration), color = Muted, fontSize = 13.sp, modifier = Modifier.padding(horizontal = 12.dp))
        if (t.hasFile) Icon(Icons.Filled.Check, contentDescription = "On disk", tint = Good, modifier = Modifier.size(18.dp))
        else Text("Missing", color = Warn, fontSize = 12.sp)
    }
}

// -------------------------------------------------------------------- interactive search

@Composable
fun ReleasesScreen(vm: AppViewModel, page: Screen.ReleasesPage) {
    // Not rememberLoad: that reloads on every change, and each search here queries every indexer.
    val client = vm.client ?: return
    val load = remember(page.albumId) { vm.load<List<Release>>("releases/${page.albumId}") }
    androidx.compose.runtime.LaunchedEffect(load, load.tick) {
        if (load.value == null || load.tick != load.doneTick) load.run { client.releases(page.albumId) }
        load.doneTick = load.tick
    }
    var confirming by remember { mutableStateOf<Release?>(null) }

    Column(Modifier.fillMaxSize()) {
        Text(
            if (load.value == null && load.busy) "Asking every indexer for ${page.title}. This can take a minute or more." else page.title,
            color = Muted, fontSize = 14.sp, modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
        )
        Loaded(load) { all ->
            val sorted = remember(all) { all.sortedBy { it.rejected } }   // stable: keeps Lidarr's own ranking within each half
            LazyColumn(Modifier.fillMaxSize()) {
                if (sorted.isEmpty()) item { EmptyNote("No releases found", "None of your indexers have this album right now.") }
                items(sorted, key = { "${it.indexerId}/${it.guid}" }) { r -> ReleaseRow(r) { confirming = r } }
            }
        }
    }
    confirming?.let { r ->
        ConfirmDialog("Download this release?", "Download", onDismiss = { confirming = null }, onConfirm = {
            vm.act("Sent to the download client") { it.grab(r) }
        }) {
            Text(r.title, color = TextMain, fontSize = 14.sp)
            if (r.rejected) {
                Text("Lidarr would normally skip this one:", color = Warn, fontSize = 13.sp)
                r.rejections.forEach { Text("• $it", color = Muted, fontSize = 13.sp) }
            }
        }
    }
}

@Composable
private fun ReleaseRow(r: Release, onGrab: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(r.title, color = if (r.rejected) Muted else TextMain, fontSize = 14.sp)
            Text(
                listOfNotNull(
                    r.quality.quality.name.ifBlank { null },
                    bytes(r.size),
                    if (r.age == 0) "today" else "${r.age} d old",
                    if (r.protocol == "torrent") "${r.seeders ?: 0} seeders" else null,
                    r.indexer,
                ).joinToString(" · "),
                color = Muted, fontSize = 12.sp,
            )
            if (r.rejected) Text(
                r.rejections.firstOrNull() ?: "Rejected", color = Warn, fontSize = 12.sp, maxLines = 2, overflow = TextOverflow.Ellipsis,
            )
        }
        IconButton(onClick = onGrab, enabled = r.downloadAllowed) {
            Icon(DownloadIcon, contentDescription = "Download", tint = if (!r.downloadAllowed) Muted.copy(alpha = 0.4f) else if (r.rejected) Warn else Good)
        }
    }
}
