package org.applebush.lidarr.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.applebush.lidarr.data.Artist
import org.applebush.lidarr.data.Images

enum class LibrarySort(val label: String) { NAME("Name"), ADDED("Recently added"), SIZE("Size"), MISSING("Most missing") }
enum class LibraryFilter(val label: String) { ALL("All"), MONITORED("Monitored"), MISSING("Missing tracks"), UNMONITORED("Not monitored") }

/** Wanted tracks that aren't on disk. */
fun missing(a: Artist): Int = a.statistics?.let { (it.trackCount - it.trackFileCount).coerceAtLeast(0) } ?: 0

fun arrange(all: List<Artist>, query: String, filter: LibraryFilter, sort: LibrarySort): List<Artist> {
    val q = query.trim()
    val shown = all.filter { a ->
        (q.isEmpty() || a.artistName.contains(q, ignoreCase = true) || a.sortName.contains(q, ignoreCase = true)) &&
            when (filter) {
                LibraryFilter.ALL -> true
                LibraryFilter.MONITORED -> a.monitored
                LibraryFilter.MISSING -> a.monitored && missing(a) > 0
                LibraryFilter.UNMONITORED -> !a.monitored
            }
    }
    val byName = shown.sortedBy { it.sortName.ifBlank { it.artistName }.lowercase() }
    return when (sort) {
        LibrarySort.NAME -> byName
        LibrarySort.ADDED -> byName.sortedByDescending { it.added ?: "" }
        LibrarySort.SIZE -> byName.sortedByDescending { it.statistics?.sizeOnDisk ?: 0 }
        LibrarySort.MISSING -> byName.sortedByDescending(::missing)
    }
}

@Composable
fun SearchField(value: String, hint: String, onChange: (String) -> Unit, modifier: Modifier = Modifier) {
    OutlinedTextField(
        value = value, onValueChange = onChange, singleLine = true,
        placeholder = { Text(hint) },
        leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
        trailingIcon = {
            if (value.isNotEmpty()) IconButton(onClick = { onChange("") }) { Icon(Icons.Filled.Close, contentDescription = "Clear") }
        },
        modifier = modifier.fillMaxWidth(),
    )
}

@Composable
fun LibraryTab(vm: AppViewModel) {
    val load = vm.rememberLoad("artists") { it.artists() }
    var query by rememberSaveable { mutableStateOf("") }
    var filter by rememberSaveable { mutableStateOf(LibraryFilter.ALL) }
    var sort by remember {
        mutableStateOf(LibrarySort.entries.firstOrNull { it.name == vm.store.librarySort } ?: LibrarySort.NAME)
    }
    var sortMenu by remember { mutableStateOf(false) }

    Loaded(load) { all ->
        SearchField(query, "Filter ${all.size} artists", { query = it }, Modifier.padding(horizontal = 16.dp))
        Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Row(Modifier.weight(1f).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                LibraryFilter.entries.forEach { f ->
                    FilterChip(selected = filter == f, onClick = { filter = f }, label = { Text(f.label) })
                }
            }
            Box {
                TextButton(onClick = { sortMenu = true }) { Text("Sort") }
                DropdownMenu(expanded = sortMenu, onDismissRequest = { sortMenu = false }) {
                    LibrarySort.entries.forEach { s ->
                        DropdownMenuItem(
                            text = { Text(s.label, color = if (s == sort) Good else TextMain) },
                            onClick = { sort = s; vm.store.librarySort = s.name; sortMenu = false },
                        )
                    }
                }
            }
        }
        val shown = remember(all, query, filter, sort) { arrange(all, query, filter, sort) }
        LazyVerticalGrid(
            columns = GridCells.Adaptive(108.dp),
            contentPadding = PaddingValues(16.dp, 8.dp, 16.dp, 24.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
            modifier = Modifier.fillMaxSize(),
        ) {
            if (shown.isEmpty()) item(span = { androidx.compose.foundation.lazy.grid.GridItemSpan(maxLineSpan) }) {
                if (all.isEmpty()) EmptyNote("No artists yet", "Use the Add tab to find your first one.")
                else EmptyNote("Nothing matches", "Try a different filter.")
            }
            items(shown, key = { it.id }) { a ->
                Column(Modifier.clickable { vm.open(Screen.ArtistPage(a.id, a.artistName)) }) {
                    Art(Images.artist(a), Modifier.fillMaxWidth())
                    val s = a.statistics
                    if (s != null && s.trackCount > 0) LinearProgressIndicator(
                        progress = { (s.trackFileCount.toFloat() / s.trackCount).coerceIn(0f, 1f) },
                        color = if (missing(a) == 0) Good else Warn,
                        trackColor = CardBg,
                        drawStopIndicator = {},
                        modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                    )
                    Text(
                        a.artistName, color = if (a.monitored) TextMain else Muted, fontSize = 13.sp,
                        fontWeight = FontWeight.Medium, maxLines = 2, overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                }
            }
        }
    }
}
