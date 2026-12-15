package app.ytmdesk.android.lyrics

import org.junit.Assert.*
import org.junit.Test

class LrcParserTest {
    @Test fun beforeFirstLineNeverSelectsLastLine() {
        val lyrics = LrcParser.parse("[00:10.00]One\n[01:00.00]Last", "test")
        assertEquals(-1, LrcParser.activeIndex(lyrics.lines, 0))
        assertEquals(0, LrcParser.activeIndex(lyrics.lines, 10_000))
        assertEquals(1, LrcParser.activeIndex(lyrics.lines, 60_000))
    }
    @Test fun timeUnitsAndOffsetsAreNotGuessed() {
        val lyrics = LrcParser.parse("[offset:-200]\n[00:01.5]A\n[00:02.05]B\n[00:03.125]C", "test")
        assertEquals(listOf(1300L, 1850L, 2925L), lyrics.lines.map { it.start })
    }
    @Test fun repeatedTimestampsAndInstrumentalMarkersSurvive() {
        val lyrics = LrcParser.parse("[00:01][00:05]Again\n[00:03]", "test")
        assertEquals(listOf("Again", "♪ ♪ ♪", "Again"), lyrics.lines.map { it.text })
    }
    @Test fun sweepRequiresWordTiming() {
        val timed = LrcParser.parse("[00:01]<00:01>ab<00:03>cd<00:05>", "test").lines.single()
        assertEquals(.25f, LrcParser.sweep(timed, 2000, 5000), .001f)
        assertEquals(0f, LrcParser.sweep(LyricLine(0, "plain"), 2000, 5000), .001f)
    }
}
