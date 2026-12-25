@file:OptIn(ExperimentalMaterial3Api::class)

package org.applebush.lidarr.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.applebush.lidarr.data.HistoryItem
import org.applebush.lidarr.data.Images
import org.applebush.lidarr.data.LidarrClient
import org.applebush.lidarr.data.Page
import org.applebush.lidarr.data.QueueItem
import java.time.LocalDate

/** Fetches pages 1..[pages] afresh as one list, so a reload can't leave gaps or repeats between pages. */
private suspend fun <T> pages(pages: Int, id: (T) -> Int, fetch: suspend (Int) -> Page<T>): Page<T> {
    var out = fetch(1)
    for (p in 2..pages) {
        if (out.records.size >= out.totalRecords) break
        val next = fetch(p)
        out = Page(p, next.totalRecords, (out.records + next.records).distinctBy(id))
    }
    return out
}

@Composable
private fun <T> AppViewModel.rememberPages(key: String, id: (T) -> Int, fetch: suspend (LidarrClient, Int) -> Page<T>): Pair<Load<Page<T>>, () -> Unit> {
    var count by rememberSaveable { mutableIntStateOf(1) }
    val load = rememberLoad(key) { c -> pages(count, id) { fetch(c, it) } }
    return load to { count++; load.reload() }
}

// -------------------------------------------------------------------- calendar

@Composable
fun CalendarTab(vm: AppViewModel) {
    val load = vm.rememberLoad("calendar") { c ->
        val today = LocalDate.now()
        c.calendar("${today.minusDays(14)}T00:00:00Z", "${today.plusDays(90)}T00:00:00Z")
    }
    Loaded(load) { albums ->
        val days = remember(albums) {
            albums.mapNotNull { a -> releaseDay(a.releaseDate)?.let { it to a } }
                .groupBy({ it.first }, { it.second }).toSortedMap()
        }
        val today = LocalDate.now()
        val upcoming = days.filterKeys { !it.isBefore(today) }
        val recent = days.filterKeys { it.isBefore(today) }.toSortedMap(compareByDescending { it })
        LazyColumn(Modifier.fillMaxSize()) {
            if (upcoming.isEmpty()) item {
                EmptyNote("Nothing coming up", "No monitored albums are due in the next 90 days.")
            }
            upcoming.forEach { (day, list) ->
                item(key = "day-$day") { SectionTitle(dayHeading(day)) }
                items(list, key = { it.id }) { AlbumRow(vm, it, showArtist = true) }
            }
            if (recent.isNotEmpty()) {
                item(key = "recent") {
                    Text("Last two weeks", color = TextMain, fontSize = 18.sp, modifier = Modifier.padding(start = 16.dp, top = 28.dp))
                }
                recent.forEach { (day, list) ->
                    item(key = "day-$day") { SectionTitle(dayHeading(day)) }
                    items(list, key = { it.id }) { AlbumRow(vm, it, showArtist = true) }
                }
            }
        }
    }
}

// -------------------------------------------------------------------- wanted

@Composable
fun WantedTab(vm: AppViewModel) {
    val (load, more) = vm.rememberPages("missing", { it.id }) { c, p -> c.missing(p) }
    var searchingAll by remember { mutableStateOf(false) }
    Loaded(load) { page ->
        LazyColumn(Modifier.fillMaxSize()) {
            if (page.records.isEmpty()) item { EmptyNote("Nothing missing", "Every monitored album that has been released is on disk.") }
            else item {
                Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("${page.totalRecords} missing", color = Muted, fontSize = 14.sp, modifier = Modifier.weight(1f))
                    OutlinedButton(onClick = { searchingAll = true }) { Text("Search all") }
                }
            }
            items(page.records, key = { it.id }) { a ->
                MediaRow(
                    art = Images.album(a), title = a.title, line2 = a.artist?.artistName,
                    line3 = listOfNotNull(longDay(releaseDay(a.releaseDate)), trackCount(a.statistics)).joinToString(" · "),
                    onClick = { vm.open(Screen.AlbumPage(a.id, a.title)) },
                ) {
                    IconButton(onClick = {
                        vm.runCommand("Searching for ${a.title}…", "Search finished for ${a.title}") { it.searchAlbums(listOf(a.id)) }
                    }) { Icon(Icons.Filled.Search, contentDescription = "Search for ${a.title}", tint = Good) }
                }
            }
            item { MoreButton(page.records.size, page.totalRecords, load.busy, more) }
        }
        if (searchingAll) ConfirmDialog("Search for all ${page.totalRecords}?", "Search all", onDismiss = { searchingAll = false }, onConfirm = {
            vm.runCommand("Searching for every missing album…", "Search for missing albums finished") { it.searchAllMissing() }
        }) {
            Text("Lidarr will query your indexers once per album. A long list can hit an indexer's daily limit.", color = Muted, fontSize = 14.sp)
        }
    }
}

// -------------------------------------------------------------------- activity

@Composable
fun ActivityTab(vm: AppViewModel, queue: Load<Page<QueueItem>>) {
    var history by rememberSaveable { mutableStateOf(false) }
    Column(Modifier.fillMaxSize()) {
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)) {
            listOf("Queue", "History").forEachIndexed { i, label ->
                SegmentedButton(
                    selected = history == (i == 1), onClick = { history = i == 1 },
                    shape = SegmentedButtonDefaults.itemShape(i, 2), label = { Text(label) },
                )
            }
        }
        if (history) HistoryList(vm) else QueueList(vm, queue)
    }
}

/** What a queue item is doing, in words, and the color for it. */
fun queueState(q: QueueItem): Pair<String, Color> {
    val color = when (q.trackedDownloadStatus) {
        "error" -> Bad
        "warning" -> Warn
        else -> Muted
    }
    return when (q.trackedDownloadState) {
        "importPending" -> (if (color == Muted) "Waiting to import" else "Can't import automatically") to color
        "importBlocked" -> "Import blocked: needs attention in Lidarr" to (if (color == Muted) Warn else color)
        "importing" -> "Importing" to Good
        "importFailed" -> "Import failed" to Bad
        "downloadFailed", "downloadFailedPending" -> "Download failed" to Bad
        else -> (listOfNotNull(words(q.status), timeLeft(q.timeleft)).joinToString(" · ")) to color
    }
}

@Composable
private fun QueueList(vm: AppViewModel, load: Load<Page<QueueItem>>) {
    var removing by remember { mutableStateOf<QueueItem?>(null) }
    Loaded(load) { page ->
        LazyColumn(Modifier.fillMaxSize()) {
            if (page.records.isEmpty()) item { EmptyNote("Nothing downloading") }
            items(page.records, key = { it.id }) { q ->
                val (state, color) = queueState(q)
                val problems = remember(q) { (listOfNotNull(q.errorMessage?.ifBlank { null }) + q.statusMessages.flatMap { it.messages }).distinct() }
                var open by rememberSaveable { mutableStateOf(false) }
                Column(Modifier.fillMaxWidth().then(if (problems.isNotEmpty()) Modifier.clickable { open = !open } else Modifier)) {
                    MediaRow(
                        art = Images.album(q.album), title = q.album?.title ?: q.title,
                        line2 = listOfNotNull(q.artist?.artistName, q.quality.quality.name.ifBlank { null }, bytes(q.size.toLong())).joinToString(" · "),
                        line3 = state, line3Color = color,
                        onClick = q.album?.let { a -> { vm.open(Screen.AlbumPage(a.id, a.title)) } },
                    ) {
                        IconButton(onClick = { removing = q }) { Icon(Icons.Filled.Close, contentDescription = "Remove from queue", tint = Muted) }
                    }
                    LinearProgressIndicator(
                        progress = { q.progress }, color = if (color == Muted) Good else color, trackColor = CardBg, drawStopIndicator = {},
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                    )
                    if (problems.isNotEmpty()) Text(
                        problems.joinToString("\n"), color = Muted, fontSize = 12.sp,
                        maxLines = if (open) Int.MAX_VALUE else 2, overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                    )
                }
            }
            if (page.totalRecords > page.records.size) item {
                Text("Showing the first ${page.records.size} of ${page.totalRecords}", color = Muted, fontSize = 13.sp, modifier = Modifier.padding(16.dp))
            }
        }
    }
    removing?.let { q ->
        var client by remember { mutableStateOf(true) }
        var block by remember { mutableStateOf(false) }
        var again by remember { mutableStateOf(true) }
        ConfirmDialog("Remove from the queue?", "Remove", destructive = true, onDismiss = { removing = null }, onConfirm = {
            vm.act("Removed from the queue") { it.removeFromQueue(q.id, client, block, searchAgain = block && again) }
        }) {
            Text(q.title, color = Muted, fontSize = 13.sp)
            ToggleRow("Remove from the download client", "Also deletes what has been downloaded so far", client) { client = it }
            ToggleRow("Blocklist this release", "Lidarr won't pick it again", block) { block = it }
            if (block) ToggleRow("Look for a replacement", null, again) { again = it }
        }
    }
}

private fun historyText(h: HistoryItem): Pair<String, Color> = when (h.eventType) {
    "grabbed" -> "Grabbed" to TextMain
    "trackFileImported" -> "Track imported" to Good
    "downloadImported" -> "Download imported" to Good
    "downloadFailed" -> "Download failed" to Bad
    "albumImportIncomplete" -> "Import incomplete" to Warn
    "trackFileDeleted" -> "Track file deleted" to Warn
    "trackFileRenamed" -> "Track file renamed" to Muted
    "trackFileRetagged" -> "Track file retagged" to Muted
    else -> words(h.eventType) to Muted
}

@Composable
private fun HistoryList(vm: AppViewModel) {
    val (load, more) = vm.rememberPages("history", { it.id }) { c, p -> c.history(p) }
    Loaded(load) { page ->
        LazyColumn(Modifier.fillMaxSize()) {
            if (page.records.isEmpty()) item { EmptyNote("No history yet") }
            items(page.records, key = { it.id }) { h ->
                val (text, color) = historyText(h)
                MediaRow(
                    art = Images.album(h.album), title = h.album?.title ?: h.sourceTitle,
                    line2 = listOfNotNull(h.artist?.artistName, h.quality.quality.name.ifBlank { null }).joinToString(" · "),
                    line3 = "$text · ${ago(h.date)}", line3Color = color,
                    onClick = h.album?.let { a -> { vm.open(Screen.AlbumPage(a.id, a.title)) } },
                )
            }
            item { MoreButton(page.records.size, page.totalRecords, load.busy, more) }
        }
    }
}
