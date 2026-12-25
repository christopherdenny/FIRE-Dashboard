package org.applebush.lidarr.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import org.applebush.lidarr.BuildConfig
import org.applebush.lidarr.data.Address
import org.applebush.lidarr.data.Config
import org.applebush.lidarr.data.DiskSpace
import org.applebush.lidarr.data.Health
import org.applebush.lidarr.data.LidarrClient
import org.applebush.lidarr.data.LidarrException
import org.applebush.lidarr.data.SystemStatus

private data class ServerInfo(val status: SystemStatus, val health: List<Health>, val disks: List<DiskSpace>)

/** The first-run connection form, and the Settings page once connected. */
@Composable
fun SettingsScreen(vm: AppViewModel) {
    val connected = vm.client != null
    val scope = rememberCoroutineScope()
    val existing = remember { vm.store.config() }
    var url by remember { mutableStateOf(existing?.baseUrl ?: "") }
    var key by remember { mutableStateOf("") }
    var cfId by remember { mutableStateOf(existing?.cfClientId ?: "") }
    var cfSecret by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var signingOut by remember { mutableStateOf(false) }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (connected) {
            ServerCard(vm)
            Heading("Connection")
        } else {
            Text("Connect to Lidarr", color = TextMain, fontSize = 24.sp, fontWeight = FontWeight.Bold)
        }

        OutlinedTextField(
            value = url, onValueChange = { url = it },
            label = { Text("Lidarr address") },
            placeholder = { Text("http://192.168.1.10:8686") },
            supportingText = { Text("LAN or Tailscale: http://IP:8686 · Internet: https:// only") },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            value = key, onValueChange = { key = it },
            label = { Text("API key") },
            placeholder = { if (existing != null) Text("Saved. Leave blank to keep it") },
            supportingText = { Text("In Lidarr: Settings → General → Security → API Key") },
            singleLine = true,
            visualTransformation = PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
            modifier = Modifier.fillMaxWidth(),
        )
        Heading("Cloudflare Access (optional)")
        Text(
            "Only if you reach Lidarr through a Cloudflare tunnel with Access in front of it. " +
                "Leave both blank on the LAN or over Tailscale.",
            color = Muted, fontSize = 12.sp,
        )
        OutlinedTextField(
            value = cfId, onValueChange = { cfId = it }, singleLine = true,
            label = { Text("CF-Access-Client-Id") }, modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            value = cfSecret, onValueChange = { cfSecret = it }, singleLine = true,
            label = { Text("CF-Access-Client-Secret") },
            placeholder = { if (existing?.cfClientSecret?.isNotBlank() == true) Text("Saved. Leave blank to keep it") },
            visualTransformation = PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
            modifier = Modifier.fillMaxWidth(),
        )
        error?.let { ErrorCard(it) }
        Button(
            enabled = !busy && url.isNotBlank(),
            modifier = Modifier.fillMaxWidth(),
            onClick = {
                busy = true
                error = null
                scope.launch {
                    try {
                        val base = Address.parse(url)
                        // A saved credential is only reused for the server it was saved for.
                        val same = existing != null && Address.sameServer(base, Address.parse(existing.baseUrl))
                        val cfg = Config(
                            baseUrl = base.toString().trimEnd('/'),
                            apiKey = key.trim().ifBlank { if (same) existing!!.apiKey else "" },
                            cfClientId = cfId.trim(),
                            cfClientSecret = if (cfId.isBlank()) "" else cfSecret.trim().ifBlank { if (same) existing!!.cfClientSecret else "" },
                        )
                        if (cfg.apiKey.isBlank()) throw LidarrException("Enter the API key.")
                        if (cfg.cfClientId.isNotBlank() && cfg.cfClientSecret.isBlank()) throw LidarrException("Enter the Cloudflare client secret too.")
                        // Prove it works before saving anything.
                        val s = LidarrClient(cfg).status()
                        if (s.appName != "Lidarr") throw LidarrException("That address is ${s.appName.ifBlank { "something else" }}, not Lidarr.")
                        vm.store.saveConfig(cfg)
                        vm.use(cfg)
                        vm.say("Connected to Lidarr ${s.version}")
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        error = e.message ?: e.javaClass.simpleName
                    } finally {
                        busy = false
                    }
                }
            },
        ) { Text(if (busy) "Testing…" else "Test and save") }

        if (connected) OutlinedButton(onClick = { signingOut = true }, modifier = Modifier.fillMaxWidth()) {
            Text("Disconnect and erase saved settings", color = Bad)
        }
        Text("Lidarr Mobile ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})", color = Muted, fontSize = 12.sp)
    }
    if (signingOut) ConfirmDialog("Disconnect?", "Disconnect", destructive = true, onDismiss = { signingOut = false }, onConfirm = vm::signOut) {
        Text("This removes the address and keys from this phone. Nothing changes in Lidarr.", color = Muted)
    }
}

@Composable
private fun Heading(text: String) = Text(text, color = Muted, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)

@Composable
private fun ServerCard(vm: AppViewModel) {
    val load = vm.rememberLoad("server") { c ->
        coroutineScope {
            val s = async { c.status() }
            val h = async { c.health() }
            val d = async { c.diskSpace() }
            ServerInfo(s.await(), h.await(), d.await())
        }
    }
    Heading("Server")
    load.error?.let { ErrorCard(it, onRetry = load::reload) }
    val info = load.value ?: return
    Text("Lidarr ${info.status.version}", color = TextMain, fontSize = 15.sp)
    if (info.health.isEmpty()) Text("No health issues", color = Good, fontSize = 14.sp)
    info.health.forEach { Text("• ${it.message}", color = if (it.type == "error") Bad else Warn, fontSize = 14.sp) }
    info.disks.filter { it.totalSpace > 0 }.forEach { d ->
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("${d.path}: ${bytes(d.freeSpace)} free of ${bytes(d.totalSpace)}", color = Muted, fontSize = 13.sp)
            LinearProgressIndicator(
                progress = { 1f - d.freeSpace.toFloat() / d.totalSpace }, drawStopIndicator = {}, trackColor = CardBg,
                color = if (d.freeSpace < d.totalSpace / 20) Bad else Good, modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}
