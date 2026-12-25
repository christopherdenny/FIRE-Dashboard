@file:OptIn(ExperimentalMaterial3Api::class)

package org.applebush.lidarr.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.applebush.lidarr.data.AddChoices
import org.applebush.lidarr.data.Images
import org.applebush.lidarr.data.Profile
import org.applebush.lidarr.data.RootFolder
import org.applebush.lidarr.data.SearchHit

private data class AddOptions(val folders: List<RootFolder>, val quality: List<Profile>, val metadata: List<Profile>)

private enum class Monitor(val api: String, val label: String) {
    ALL("all", "All albums"),
    FUTURE("future", "Future albums only"),
    MISSING("missing", "Missing albums"),
    LATEST("latest", "Latest album"),
    FIRST("first", "First album"),
    NONE("none", "None"),
}

@Composable
fun AddTab(vm: AppViewModel) {
    val client = vm.client ?: return
    var term by rememberSaveable { mutableStateOf("") }
    val load = remember(client) { vm.load<Pair<String, List<SearchHit>>>("search") }
    var adding by remember { mutableStateOf<SearchHit?>(null) }

    val q = term.trim()
    // vm.changes: after an add, search again so the result shows as in the library.
    LaunchedEffect(q, load.tick, vm.changes) {
        if (q.length < 2) return@LaunchedEffect
        if (load.value?.first != q) delay(600)   // wait for a pause in typing
        load.run { q to client.search(q) }
    }

    Column(Modifier.fillMaxSize()) {
        SearchField(term, "Search for an artist or album", { term = it }, Modifier.padding(horizontal = 16.dp))
        val e = load.error
        val hits = load.value?.takeIf { it.first == q }?.second
        when {
            q.length < 2 -> EmptyNote("Find new music", "Search by artist or album name, then tap a result to add it.")
            hits == null && e != null && !load.busy -> ErrorCard(e, Modifier.padding(16.dp), onRetry = load::reload)
            hits == null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            hits.isEmpty() -> EmptyNote("No results for “$q”")
            else -> LazyColumn(Modifier.fillMaxSize().padding(top = 8.dp)) {
                items(hits) { h -> HitRow(vm, h) { adding = h } }
            }
        }
    }
    adding?.let { h -> AddSheet(vm, h) { adding = null } }
}

@Composable
private fun HitRow(vm: AppViewModel, h: SearchHit, onAdd: () -> Unit) {
    val artist = h.artist
    val album = h.album
    val owned = (artist?.id ?: album?.id ?: 0) > 0
    MediaRow(
        art = if (album != null) Images.album(album) else Images.artist(artist),
        title = album?.title ?: artist?.artistName ?: "",
        line2 = if (album != null) listOfNotNull(album.artist?.artistName, year(album.releaseDate)).joinToString(" · ")
                else listOfNotNull(artist?.artistType?.ifBlank { null } ?: "Artist", artist?.disambiguation?.ifBlank { null }).joinToString(" · "),
        line3 = listOfNotNull(
            if (album != null) albumKind(album.albumType, album.secondaryTypes) else null,
            if (owned) "In your library" else null,
        ).joinToString(" · "),
        line3Color = if (owned) Good else Muted,
        onClick = {
            when {
                !owned -> onAdd()
                album != null -> vm.open(Screen.AlbumPage(album.id, album.title))
                artist != null -> vm.open(Screen.ArtistPage(artist.id, artist.artistName))
            }
        },
    )
}

@Composable
private fun AddSheet(vm: AppViewModel, hit: SearchHit, onClose: () -> Unit) {
    val scope = rememberCoroutineScope()
    val album = hit.album
    val name = album?.title ?: hit.artist?.artistName ?: ""
    val artistKnown = album != null && (album.artist?.id ?: 0) > 0   // then its existing settings apply
    val options = vm.rememberLoad("addOptions") { c ->
        coroutineScope {
            val f = async { c.rootFolders() }
            val q = async { c.qualityProfiles() }
            val m = async { c.metadataProfiles() }
            AddOptions(f.await(), q.await(), m.await())
        }
    }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    ModalBottomSheet(
        onDismissRequest = onClose,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = CardBg,
    ) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).navigationBarsPadding().padding(bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text("Add $name", color = TextMain, fontSize = 20.sp, fontWeight = FontWeight.Bold)
            if (album != null) Text(
                if (artistKnown) "By ${album.artist?.artistName}, already in your library."
                else "By ${album.artist?.artistName}. The artist will be added too, with only this album monitored.",
                color = Muted, fontSize = 14.sp,
            )
            val o = options.value
            if (o == null) {
                options.error?.let { ErrorCard(it, onRetry = options::reload) } ?: CircularProgressIndicator()
                return@Column
            }
            if (o.folders.isEmpty()) {
                ErrorCard("Lidarr has no root folder yet. Add one in its web page under Settings → Media Management.")
                return@Column
            }
            var folder by remember { mutableStateOf(o.folders.first()) }
            fun List<Profile>.pick(id: Int) = firstOrNull { it.id == id } ?: firstOrNull { it.name != "None" } ?: firstOrNull()
            var quality by remember(folder) { mutableStateOf(o.quality.pick(folder.defaultQualityProfileId)) }
            var metadata by remember(folder) { mutableStateOf(o.metadata.pick(folder.defaultMetadataProfileId)) }
            var monitor by remember { mutableStateOf(Monitor.ALL) }
            var search by remember { mutableStateOf(true) }

            if (!artistKnown) {
                if (o.folders.size > 1) Picker("Folder", o.folders, folder, { f ->
                    f.path + (f.freeSpace?.let { " (${bytes(it)} free)" } ?: "")
                }) { folder = it }
                if (album == null) Picker("Monitor", Monitor.entries, monitor, { it.label }) { monitor = it }
                Picker("Quality", o.quality, quality, { it.name }) { quality = it }
                Picker("Release types to include (metadata profile)", o.metadata, metadata, { it.name }) { metadata = it }
            }
            ToggleRow("Search right away", if (album != null) "Look for this album as soon as it's added" else "Look for the monitored albums as soon as they're added", search) { search = it }
            error?.let { ErrorCard(it) }
            Button(
                enabled = !busy && quality != null && metadata != null,
                modifier = Modifier.fillMaxWidth(),
                onClick = {
                    val client = vm.client ?: return@Button
                    busy = true
                    error = null
                    scope.launch {
                        try {
                            val choices = AddChoices(folder.path, quality!!.id, metadata!!.id, monitor.api, search)
                            if (album != null) {
                                val added = client.addAlbum(hit, choices)
                                vm.open(Screen.AlbumPage(added.id, name))
                            } else {
                                val added = client.addArtist(hit, choices)
                                vm.open(Screen.ArtistPage(added.id, name))
                            }
                            vm.say("Added $name")
                            vm.changed()
                            onClose()
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            error = e.message ?: e.javaClass.simpleName
                        } finally {
                            busy = false
                        }
                    }
                },
            ) { Text(if (busy) "Adding…" else "Add") }
        }
    }
}
