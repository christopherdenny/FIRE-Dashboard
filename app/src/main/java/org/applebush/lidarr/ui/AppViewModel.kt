package org.applebush.lidarr.ui

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.applebush.lidarr.data.Command
import org.applebush.lidarr.data.Config
import org.applebush.lidarr.data.Images
import org.applebush.lidarr.data.LidarrClient
import org.applebush.lidarr.data.Store

/** Screens that open on top of the tabs. */
sealed interface Screen {
    data class ArtistPage(val id: Int, val name: String) : Screen
    data class AlbumPage(val id: Int, val title: String) : Screen
    data class ReleasesPage(val albumId: Int, val title: String) : Screen
    data object Settings : Screen
}

enum class Tab(val label: String) { LIBRARY("Library"), ADD("Add"), CALENDAR("Calendar"), WANTED("Wanted"), ACTIVITY("Activity") }

/** One piece of server data: the last good value stays on screen while it reloads or if a reload fails. */
class Load<T> {
    var value by mutableStateOf<T?>(null)
    var error by mutableStateOf<String?>(null)
    var busy by mutableStateOf(false)
    var tick by mutableIntStateOf(0)
    var doneTick = 0   // for loads that must not repeat just because the screen was reopened
    fun reload() { tick++ }

    suspend fun run(fetch: suspend () -> T) {
        busy = true
        try {
            value = fetch()
            error = null
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            error = e.message ?: e.javaClass.simpleName
        } finally {
            busy = false
        }
    }
}

class AppViewModel(app: Application) : AndroidViewModel(app) {
    val store = Store(app)

    var client by mutableStateOf<LidarrClient?>(null)
        private set
    var tab by mutableStateOf(Tab.LIBRARY)
        private set
    val stack = mutableStateListOf<Screen>()

    /** Goes up after every change made here, so whatever is on screen reloads. */
    var changes by mutableIntStateOf(0)
        private set

    private val loads = mutableMapOf<String, Load<*>>()
    val messages = Channel<String>(Channel.BUFFERED)

    init {
        store.config()?.let(::use)
    }

    /** Points the app at a server, forgetting anything loaded from the previous one. */
    fun use(cfg: Config) {
        Images.config = cfg
        client = LidarrClient(cfg)
        loads.clear()
        stack.clear()
        changes++
    }

    fun signOut() {
        store.clearAll()
        Images.config = null
        client = null
        loads.clear()
        stack.clear()
        tab = Tab.LIBRARY
    }

    @Suppress("UNCHECKED_CAST")
    fun <T> load(key: String): Load<T> = loads.getOrPut(key) { Load<T>() } as Load<T>

    fun open(s: Screen) { if (stack.lastOrNull() != s) stack.add(s) }
    fun back() { stack.removeLastOrNull() }
    fun select(t: Tab) { tab = t }

    fun say(text: String) { messages.trySend(text) }
    fun changed() { changes++ }

    /** Runs a change that should finish even if the user leaves the screen, and reports how it went. */
    fun act(done: String? = null, block: suspend (LidarrClient) -> Unit) {
        val c = client ?: return
        viewModelScope.launch {
            try {
                block(c)
                done?.let(::say)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                say(e.message ?: e.javaClass.simpleName)
            }
            changed()   // after a failure too, so the screen goes back to what the server has
        }
    }

    /** Starts a Lidarr task and follows it, since searches and refreshes finish long after the request does. */
    fun runCommand(started: String, finished: String, start: suspend (LidarrClient) -> Command) = act { c ->
        var cmd = start(c)
        say(started)
        repeat(MAX_POLLS) {
            if (cmd.finished) return@repeat
            delay(POLL_MS)
            cmd = c.commandStatus(cmd.id)
        }
        when {
            cmd.succeeded -> say(finished)
            cmd.finished -> say("Lidarr reports the task ${cmd.status}" + (cmd.message?.let { ": $it" } ?: "."))
        }
    }

    private companion object {
        const val POLL_MS = 3000L
        const val MAX_POLLS = 200   // ten minutes, then leave Lidarr to it
    }
}
