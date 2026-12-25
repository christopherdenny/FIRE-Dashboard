package org.applebush.lidarr.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.unit.dp

// Same palette as the other Applebush apps.
val Bg = Color(0xFF10141C)
val CardBg = Color(0xFF1C2330)
val TextMain = Color(0xFFEBF0F5)
val Muted = Color(0xFF8C98AA)
val Good = Color(0xFF2ECC71)
val Bad = Color(0xFFE74C3C)
val Warn = Color(0xFFF1C40F)

@Composable
fun LidarrTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = Good,
            onPrimary = Bg,
            background = Bg,
            onBackground = TextMain,
            surface = Bg,
            onSurface = TextMain,
            surfaceVariant = CardBg,
            onSurfaceVariant = Muted,
            secondaryContainer = Color(0xFF2B364A),
            onSecondaryContainer = TextMain,
            surfaceContainer = CardBg,
            surfaceContainerLow = CardBg,
            surfaceContainerHigh = CardBg,
            surfaceContainerHighest = Color(0xFF2B364A),
            error = Bad,
        ),
        content = content,
    )
}

// Icons the small material-icons-core set doesn't have (paths from Material Icons, Apache 2.0).
private fun icon(name: String, path: String): ImageVector =
    ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f)
        .addPath(addPathNodes(path), fill = SolidColor(Color.Black)).build()

val DiscIcon = icon("Disc", "M12,2C6.48,2 2,6.48 2,12s4.48,10 10,10 10,-4.48 10,-10S17.52,2 12,2zM12,16.5c-2.49,0 -4.5,-2.01 -4.5,-4.5S9.51,7.5 12,7.5s4.5,2.01 4.5,4.5 -2.01,4.5 -4.5,4.5zM12,11c-0.55,0 -1,0.45 -1,1s0.45,1 1,1 1,-0.45 1,-1 -0.45,-1 -1,-1z")
val DownloadIcon = icon("Download", "M19,9h-4V3H9v6H5l7,7 7,-7zM5,18v2h14v-2H5z")
val MonitoredIcon = icon("Monitored", "M17,3H7c-1.1,0 -1.99,0.9 -1.99,2L5,21l7,-3 7,3V5c0,-1.1 -0.9,-2 -2,-2z")
val UnmonitoredIcon = icon("Unmonitored", "M17,3H7c-1.1,0 -1.99,0.9 -1.99,2L5,21l7,-3 7,3V5c0,-1.1 -0.9,-2 -2,-2zM17,18l-5,-2.18L7,18V5h10v13z")
