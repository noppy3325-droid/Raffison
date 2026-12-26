package jp.noppy.lumamusic.ui

import java.time.LocalDate
import java.time.ZoneId
import jp.noppy.lumamusic.data.PlayHistory
import jp.noppy.lumamusic.data.Preferences
import jp.noppy.lumamusic.data.Track
import org.junit.Assert.*
import org.junit.Test

class IvoryTest {
    @Test fun existingInstallKeepsStandardTheme() {
        assertFalse(Preferences().ivory)
    }

    @Test fun arcMovesClockwiseOnScreenFromLeftViaBottomToRight() {
        val positions = (-100..100).map { ivorySeekFraction(it.toFloat(), 1f) }
        assertTrue(positions.zipWithNext().all { (a, b) -> a <= b })
        assertEquals(0f, positions.first(), .0001f)
        assertEquals(.5f, positions[100], .0001f)
        assertEquals(1f, positions.last(), .0001f)
    }

    @Test fun localWeekCountsRepeatsAndBreaksTiesByLastListen() {
        val zone = ZoneId.of("Asia/Tokyo")
        val day = LocalDate.of(2026, 1, 2)
        val a = Track("a", "A")
        val b = Track("b", "B")
        fun play(id: Long, daysAgo: Long, track: Track): Pair<PlayHistory, Track> {
            val ms = day.minusDays(daysAgo).atStartOfDay(zone).toInstant().toEpochMilli()
            return PlayHistory(id, track.uri, ms) to track
        }
        val week = ivoryWeek(listOf(play(1, 7, a), play(2, 6, a), play(3, 6, b),
            play(4, 0, b), play(5, 0, b), play(6, 0, a), play(7, -1, a)), zone, day)
        assertEquals(listOf(2, 0, 0, 0, 0, 0, 3), week.map { it.count })
        assertEquals(b, week.first().top)
        assertNull(week[1].top)
        assertEquals(b, week.last().top)
    }
}
