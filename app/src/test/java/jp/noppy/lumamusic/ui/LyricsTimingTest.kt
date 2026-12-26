package jp.noppy.lumamusic.ui

import jp.noppy.lumamusic.core.LyricLine
import jp.noppy.lumamusic.core.parseLrc
import org.junit.Assert.*
import org.junit.Test

class LyricsTimingTest {
    private val lyrics = parseLrc("[offset:15]\n[00:00.050]a\n[00:01.125]b")

    @Test fun offsetsComposeWithLrcWithoutChangingSource() {
        assertEquals(listOf(188L, 1263L), shiftLyrics(lyrics, 123).map { it.timeMs })
        assertEquals(listOf(-135L, 940L), shiftLyrics(lyrics, -200).map { it.timeMs })
        assertSame(lyrics, shiftLyrics(lyrics, 0))
        assertEquals(listOf(65L, 1140L), lyrics.map { it.timeMs })
    }

    @Test fun untimedLyricsAreNeverRetimed() {
        val plain = parseLrc("a\nb")
        assertEquals(plain, shiftLyrics(plain, -123))
    }

    @Test fun largeTimestampsDoNotWrap() {
        assertEquals(Long.MAX_VALUE, shiftLyrics(listOf(LyricLine(Long.MAX_VALUE, "")), 20).single().timeMs)
    }
}
