@file:OptIn(ExperimentalMaterial3Api::class)

package org.applebush.lidarr.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MenuAnchorType
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import coil.compose.AsyncImage
import kotlinx.coroutines.delay
import org.applebush.lidarr.data.Album
import org.applebush.lidarr.data.LidarrClient
import org.applebush.lidarr.data.Stats

/**
 * Loads [key] from the server when the screen appears, when the app comes back to the front, after any
 * change made in the app, and every [pollMs] if given. Nothing runs while the app is in the background.
 */
@Composable
fun <T> AppViewModel.rememberLoad(key: String, pollMs: Long? = null, fetch: suspend (LidarrClient) -> T): Load<T> {
    val load = remember(key, client) { load<T>(key) }
    val latest by rememberUpdatedState(fetch)
    val owner = LocalLifecycleOwner.current
    LaunchedEffect(load, load.tick, changes, pollMs) {
        val c = client ?: return@LaunchedEffect
        owner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            load.run { latest(c) }
            while (pollMs != null) {
                delay(pollMs)
                load.run { latest(c) }
            }
        }
    }
    return load
}

/** Pull-to-refresh around [content], with a spinner before the first answer and an error card if it fails. */
@Composable
fun <T> Loaded(load: Load<T>, modifier: Modifier = Modifier, content: @Composable ColumnScope.(T) -> Unit) {
    var pulled by remember { mutableStateOf(false) }
    LaunchedEffect(load.busy) { if (!load.busy) pulled = false }
    PullToRefreshBox(
        isRefreshing = pulled && load.busy,
        onRefresh = { pulled = true; load.reload() },
        modifier = modifier.fillMaxSize(),
    ) {
        val v = load.value
        val e = load.error
        when {
            v != null -> Column(Modifier.fillMaxSize()) {
                if (e != null) ErrorCard(e, Modifier.padding(12.dp), onRetry = load::reload)
                content(v)
            }
            e != null -> LazyColumn(Modifier.fillMaxSize()) {
                item { ErrorCard(e, Modifier.padding(16.dp), onRetry = load::reload) }
            }
            else -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        }
    }
}

@Composable
fun ErrorCard(text: String, modifier: Modifier = Modifier, onRetry: (() -> Unit)? = null) {
    Row(
        modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Bad.copy(alpha = 0.18f)).padding(14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(text, color = TextMain, fontSize = 14.sp, modifier = Modifier.weight(1f))
        if (onRetry != null) TextButton(onClick = onRetry) { Text("Retry") }
    }
}

@Composable
fun EmptyNote(title: String, detail: String? = null) {
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 32.dp, vertical = 48.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(title, color = TextMain, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
        if (detail != null) Text(detail, color = Muted, fontSize = 14.sp, textAlign = TextAlign.Center)
    }
}

/** Square artwork. The disc behind it shows when there is no cover, or it can't be loaded. */
@Composable
fun Art(url: String?, modifier: Modifier = Modifier, corner: Dp = 8.dp) {
    Box(
        modifier.aspectRatio(1f).clip(RoundedCornerShape(corner)).background(CardBg),
        contentAlignment = Alignment.Center,
    ) {
        Icon(DiscIcon, contentDescription = null, tint = Muted.copy(alpha = 0.35f), modifier = Modifier.fillMaxSize(0.5f))
        if (url != null) AsyncImage(url, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
    }
}

/** Artwork, two or three lines of text, and optional controls at the end. */
@Composable
fun MediaRow(
    art: String?,
    title: String,
    line2: String?,
    line3: String? = null,
    line3Color: Color = Muted,
    onClick: (() -> Unit)?,
    trailing: @Composable RowScope.() -> Unit = {},
) {
    Row(
        Modifier.fillMaxWidth()
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Art(art, Modifier.size(56.dp))
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(title, color = TextMain, fontSize = 15.sp, fontWeight = FontWeight.Medium, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (!line2.isNullOrBlank()) Text(line2, color = Muted, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (!line3.isNullOrBlank()) Text(line3, color = line3Color, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        trailing()
    }
}

@Composable
fun MonitorButton(monitored: Boolean, onChange: (Boolean) -> Unit) {
    IconButton(onClick = { onChange(!monitored) }) {
        Icon(
            if (monitored) MonitoredIcon else UnmonitoredIcon,
            contentDescription = if (monitored) "Monitored. Tap to stop monitoring" else "Not monitored. Tap to monitor",
            tint = if (monitored) Good else Muted,
        )
    }
}

@Composable
fun SectionTitle(text: String, modifier: Modifier = Modifier) {
    Text(
        text, color = Muted, fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
        modifier = modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 4.dp),
    )
}

@Composable
fun ToggleRow(title: String, detail: String?, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable { onChange(!checked) }.padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Text(title, color = TextMain, fontSize = 15.sp)
            if (detail != null) Text(detail, color = Muted, fontSize = 12.sp)
        }
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

@Composable
fun <T> Picker(label: String, options: List<T>, selected: T?, name: (T) -> String, onPick: (T) -> Unit) {
    var open by remember { mutableStateOf(false) }
    ExposedDropdownMenuBox(expanded = open, onExpandedChange = { open = it }) {
        OutlinedTextField(
            value = selected?.let(name) ?: "", onValueChange = {}, readOnly = true, singleLine = true,
            label = { Text(label) },
            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(open) },
            modifier = Modifier.fillMaxWidth().menuAnchor(MenuAnchorType.PrimaryNotEditable),
        )
        ExposedDropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            options.forEach { o ->
                DropdownMenuItem(text = { Text(name(o)) }, onClick = { onPick(o); open = false })
            }
        }
    }
}

@Composable
fun ConfirmDialog(
    title: String,
    confirm: String,
    destructive: Boolean = false,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    content: @Composable ColumnScope.() -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = CardBg,
        title = { Text(title, fontSize = 20.sp) },
        text = { Column(verticalArrangement = Arrangement.spacedBy(8.dp), content = content) },
        confirmButton = {
            TextButton(onClick = { onDismiss(); onConfirm() }) { Text(confirm, color = if (destructive) Bad else Good) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

/** Shows "Load more" while the server has more pages than are on screen. */
@Composable
fun MoreButton(shown: Int, total: Int, busy: Boolean, onMore: () -> Unit) {
    if (shown >= total) Spacer(Modifier.height(24.dp))
    else Box(Modifier.fillMaxWidth().padding(16.dp), contentAlignment = Alignment.Center) {
        Button(onClick = onMore, enabled = !busy) { Text(if (busy) "Loading…" else "Load more ($shown of $total)") }
    }
}

fun trackCount(s: Stats?): String? = s?.takeIf { it.totalTrackCount > 0 }?.let { "${it.trackFileCount} of ${it.totalTrackCount} tracks" }

fun albumProgressColor(a: Album): Color = when {
    a.complete -> Good
    a.monitored && (releaseDay(a.releaseDate)?.isAfter(java.time.LocalDate.now()) != true) -> Warn
    else -> Muted
}
