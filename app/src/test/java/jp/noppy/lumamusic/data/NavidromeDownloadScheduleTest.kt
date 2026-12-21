package jp.noppy.lumamusic.data

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.Instant
import java.time.ZonedDateTime

class NavidromeDownloadScheduleTest {
    @Test fun schedulesTheNextLocalOccurrenceAcrossMidnight() {
        val before = ZonedDateTime.parse("2026-12-18T01:59+09:00[Asia/Tokyo]")
        assertEquals(before.plusMinutes(1), nextNavidromeDownload(before, 120))
        assertEquals(before.plusMinutes(1).plusDays(1), nextNavidromeDownload(before.plusMinutes(1), 120))
    }

    @Test fun springClockChangeDoesNotShiftTheScheduleOnLaterDays() {
        val before = ZonedDateTime.parse("2026-03-08T01:00-05:00[America/New_York]")
        val shifted = nextNavidromeDownload(before, 150)
        assertEquals(ZonedDateTime.parse("2026-03-08T03:30-04:00[America/New_York]"), shifted)
        assertEquals(ZonedDateTime.parse("2026-03-09T02:30-04:00[America/New_York]"), nextNavidromeDownload(shifted, 150))
    }

    @Test fun restoresMissedTimeInsteadOfSkippingToTomorrow() {
        val now = ZonedDateTime.parse("2026-12-18T07:00+09:00[Asia/Tokyo]")
        val lastNight = ZonedDateTime.parse("2026-12-18T02:00+09:00[Asia/Tokyo]").toInstant()
        assertEquals(lastNight, pendingNavidromeDownload(now, 120, 0))
        val interrupted = Instant.parse("2026-12-16T17:00:00Z")
        assertEquals(interrupted, pendingNavidromeDownload(now, 120, interrupted.toEpochMilli()))
    }
}
