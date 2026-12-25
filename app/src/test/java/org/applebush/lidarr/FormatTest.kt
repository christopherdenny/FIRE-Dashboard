package org.applebush.lidarr

import org.applebush.lidarr.data.Artist
import org.applebush.lidarr.data.Stats
import org.applebush.lidarr.ui.LibraryFilter
import org.applebush.lidarr.ui.LibrarySort
import org.applebush.lidarr.ui.ago
import org.applebush.lidarr.ui.arrange
import org.applebush.lidarr.ui.bytes
import org.applebush.lidarr.ui.length
import org.applebush.lidarr.ui.releaseDay
import org.applebush.lidarr.ui.timeLeft
import org.applebush.lidarr.ui.words
import org.applebush.lidarr.ui.year
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.Instant
import java.time.LocalDate

class FormatTest {
    @Test fun formats() {
        assertEquals("12 min left", timeLeft("00:12:34"))
        assertEquals("1 d 2 h left", timeLeft("1.02:03:04"))
        assertEquals("under a minute left", timeLeft("00:00:09"))
        assertNull(timeLeft("00:00:00"))
        assertNull(timeLeft(null))
        assertEquals("512 B", bytes(512))
        assertEquals("1.5 GB", bytes(1_610_612_736))
        assertEquals("3:05", length(185_000))
        assertEquals("1:00:01", length(3_601_000))
        assertEquals("Track file imported", words("trackFileImported"))
        assertEquals(LocalDate.of(2024, 5, 3), releaseDay("2024-05-03T00:00:00Z"))
        assertNull(year("0001-01-01T00:00:00Z"))
        assertEquals("2 h ago", ago("2024-05-03T10:00:00Z", Instant.parse("2024-05-03T12:30:00Z")))
    }

    @Test fun `library filter and sort`() {
        fun a(id: Int, name: String, sort: String, mon: Boolean, have: Int, want: Int) =
            Artist(id = id, artistName = name, sortName = sort, monitored = mon, statistics = Stats(trackFileCount = have, trackCount = want))
        val all = listOf(a(1, "The Zed", "zed, the", true, 1, 12), a(2, "Abba", "abba", true, 5, 5), a(3, "Mid", "mid", false, 0, 9))
        fun ids(q: String, f: LibraryFilter, s: LibrarySort) = arrange(all, q, f, s).map { it.id }
        assertEquals(listOf(2, 3, 1), ids("", LibraryFilter.ALL, LibrarySort.NAME))
        assertEquals(listOf(1), ids("", LibraryFilter.MISSING, LibrarySort.NAME))
        assertEquals(listOf(3), ids("", LibraryFilter.UNMONITORED, LibrarySort.NAME))
        assertEquals(listOf(1), ids(" the z ", LibraryFilter.ALL, LibrarySort.NAME))
        assertEquals(1, ids("", LibraryFilter.ALL, LibrarySort.MISSING).first())
    }
}
