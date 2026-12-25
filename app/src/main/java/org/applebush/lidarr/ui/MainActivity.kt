@file:OptIn(ExperimentalMaterial3Api::class)

package org.applebush.lidarr.ui

import android.graphics.Color.TRANSPARENT
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.sp

class MainActivity : ComponentActivity() {
    private val vm: AppViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(SystemBarStyle.dark(TRANSPARENT), SystemBarStyle.dark(TRANSPARENT))
        super.onCreate(savedInstanceState)
        setContent { LidarrTheme { App(vm) } }
    }
}

private fun Tab.icon(): ImageVector = when (this) {
    Tab.LIBRARY -> DiscIcon
    Tab.ADD -> Icons.Filled.Add
    Tab.CALENDAR -> Icons.Filled.DateRange
    Tab.WANTED -> Icons.Filled.Search
    Tab.ACTIVITY -> DownloadIcon
}

@Composable
fun App(vm: AppViewModel) {
    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(Unit) { for (m in vm.messages) snackbar.showSnackbar(m) }

    if (vm.client == null) {
        Scaffold(containerColor = Bg) { pad ->
            Box(Modifier.padding(pad).consumeWindowInsets(pad).imePadding()) { SettingsScreen(vm) }
        }
        return
    }

    val screen = vm.stack.lastOrNull()
    BackHandler(enabled = screen != null || vm.tab != Tab.LIBRARY) {
        if (screen != null) vm.back() else vm.select(Tab.LIBRARY)
    }
    // Keeps each tab's and page's scroll position while another is on top.
    val holder = rememberSaveableStateHolder()
    // Watched on every tab, for the badge.
    val queue = vm.rememberLoad("queue", pollMs = if (screen == null && vm.tab == Tab.ACTIVITY) 5_000 else 60_000) { it.queue() }

    Scaffold(
        containerColor = Bg,
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Bg),
                title = {
                    Text(
                        when (screen) {
                            null -> vm.tab.label
                            is Screen.ArtistPage -> screen.name
                            is Screen.AlbumPage -> screen.title
                            is Screen.ReleasesPage -> "Releases"
                            Screen.Settings -> "Settings"
                        },
                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                },
                navigationIcon = {
                    if (screen != null) IconButton(onClick = vm::back) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    if (screen == null) IconButton(onClick = { vm.open(Screen.Settings) }) {
                        Icon(Icons.Filled.Settings, contentDescription = "Settings")
                    }
                },
            )
        },
        bottomBar = {
            NavigationBar(containerColor = CardBg) {
                Tab.entries.forEach { t ->
                    val count = if (t == Tab.ACTIVITY) queue.value?.totalRecords ?: 0 else 0
                    NavigationBarItem(
                        selected = vm.tab == t,
                        onClick = { vm.stack.clear(); vm.select(t) },
                        icon = {
                            BadgedBox(badge = { if (count > 0) Badge { Text("$count") } }) {
                                Icon(t.icon(), contentDescription = null)
                            }
                        },
                        label = { Text(t.label, fontSize = 11.sp, maxLines = 1) },
                    )
                }
            }
        },
    ) { pad ->
        Box(Modifier.padding(pad).consumeWindowInsets(pad).imePadding().fillMaxSize()) {
            holder.SaveableStateProvider(screen?.toString() ?: vm.tab.name) {
                when (screen) {
                    is Screen.ArtistPage -> ArtistScreen(vm, screen.id)
                    is Screen.AlbumPage -> AlbumScreen(vm, screen.id)
                    is Screen.ReleasesPage -> ReleasesScreen(vm, screen)
                    Screen.Settings -> SettingsScreen(vm)
                    null -> when (vm.tab) {
                        Tab.LIBRARY -> LibraryTab(vm)
                        Tab.ADD -> AddTab(vm)
                        Tab.CALENDAR -> CalendarTab(vm)
                        Tab.WANTED -> WantedTab(vm)
                        Tab.ACTIVITY -> ActivityTab(vm, queue)
                    }
                }
            }
        }
    }
}
