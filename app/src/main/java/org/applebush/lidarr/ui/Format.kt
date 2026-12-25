package org.applebush.lidarr.ui

import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

private val DAY = DateTimeFormatter.ofPattern("EEE, MMM d", Locale.US)
private val DAY_YEAR = DateTimeFormatter.ofPattern("MMM d, yyyy", Locale.US)

/** Release dates are calendar days sent as midnight UTC, so they must not be shifted into local time. */
fun releaseDay(iso: String?): LocalDate? = iso?.take(10)?.let { runCatching { LocalDate.parse(it) }.getOrNull() }

fun year(iso: String?): String? = releaseDay(iso)?.year?.takeIf { it > 1 }?.toString()

fun longDay(d: LocalDate?): String = d?.takeIf { it.year > 1 }?.format(DAY_YEAR) ?: "No release date"

fun dayHeading(d: LocalDate, today: LocalDate = LocalDate.now()): String = when (d) {
    today -> "Today"
    today.plusDays(1) -> "Tomorrow"
    today.minusDays(1) -> "Yesterday"
    else -> d.format(if (d.year == today.year) DAY else DAY_YEAR)
}

fun ago(iso: String, now: Instant = Instant.now()): String {
    val t = runCatching { Instant.parse(iso) }.getOrNull() ?: return ""
    val d = Duration.between(t, now)
    return when {
        d.toMinutes() < 1 -> "just now"
        d.toHours() < 1 -> "${d.toMinutes()} min ago"
        d.toDays() < 1 -> "${d.toHours()} h ago"
        d.toDays() < 7 -> "${d.toDays()} d ago"
        else -> t.atZone(ZoneId.systemDefault()).toLocalDate().format(DAY_YEAR)
    }
}

fun bytes(n: Long): String {
    if (n < 1024) return "$n B"
    var v = n.toDouble()
    var i = -1
    while (v >= 1024 && i < 4) { v /= 1024; i++ }
    return String.format(Locale.US, if (v < 10) "%.1f %s" else "%.0f %s", v, listOf("KB", "MB", "GB", "TB", "PB")[i])
}

/** Track length from milliseconds. */
fun length(ms: Long): String {
    val s = ms / 1000
    return if (s >= 3600) String.format(Locale.US, "%d:%02d:%02d", s / 3600, s / 60 % 60, s % 60)
    else String.format(Locale.US, "%d:%02d", s / 60, s % 60)
}

/** Lidarr's timeleft is a .NET TimeSpan: "00:12:34", or "1.02:03:04" with days. */
fun timeLeft(span: String?): String? {
    val m = Regex("""(?:(\d+)\.)?(\d+):(\d+):(\d+)""").find(span ?: return null) ?: return null
    val (d, h, min, s) = m.destructured
    val hours = h.toInt()
    val mins = min.toInt()
    return when {
        d.isNotEmpty() && d.toInt() > 0 -> "${d.toInt()} d $hours h left"
        hours > 0 -> "$hours h $mins min left"
        mins > 0 -> "$mins min left"
        s.toInt() > 0 -> "under a minute left"
        else -> null
    }
}

/** "trackFileImported" -> "Track file imported" */
fun words(camel: String): String =
    camel.replace(Regex("([a-z])([A-Z])"), "$1 $2").lowercase(Locale.US).replaceFirstChar { it.uppercase() }

fun albumKind(type: String?, secondary: List<String>): String =
    (listOf(type?.ifBlank { null } ?: "Album") + secondary).joinToString(" · ")
