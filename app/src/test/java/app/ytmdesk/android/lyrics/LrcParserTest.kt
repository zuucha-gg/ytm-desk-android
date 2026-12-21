package app.ytmdesk.android.lyrics

import org.junit.Assert.*
import org.junit.Test

class LrcParserTest {
    @Test fun beforeFirstLineNeverSelectsLastLine() {
        val lyrics = LrcParser.parse("[00:05.00]One\n[00:10.00]Last", "test")
        assertEquals(-1, LrcParser.activeIndex(lyrics.lines, 0))
        assertEquals(0, LrcParser.activeIndex(lyrics.lines, 5_000))
        assertEquals(1, LrcParser.activeIndex(lyrics.lines, 10_000))
    }
    @Test fun timeUnitsAndOffsetsAreNotGuessed() {
        val lyrics = LrcParser.parse("[offset:-200]\n[00:01.5]A\n[00:02.05]B\n[00:03.125]C", "test")
        assertEquals(listOf(1300L, 1850L, 2925L), lyrics.lines.map { it.start })
    }
    @Test fun repeatedTimestampsAndInstrumentalMarkersSurvive() {
        val lyrics = LrcParser.parse("[00:01][00:05]Again\n[00:03]", "test")
        assertEquals(listOf("Again", "♪ ♪ ♪", "Again"), lyrics.lines.map { it.text })
    }
    @Test fun synthesizesIntroInterludeWhenFirstLineStartsLate() {
        val late = LrcParser.parse("[00:10.00]First\n[00:15.00]Second", "test")
        assertEquals(listOf("♪ ♪ ♪", "First", "Second"), late.lines.map { it.text })
        assertEquals(listOf(0L, 10_000L, 15_000L), late.lines.map { it.start })
        assertEquals(0, LrcParser.activeIndex(late.lines, 0))
        assertEquals(1, LrcParser.activeIndex(late.lines, 10_000))

        val early = LrcParser.parse("[00:07.50]First\n[00:12.00]Second", "test")
        assertEquals(listOf("First", "Second"), early.lines.map { it.text })
    }
    @Test fun synthesizesMidSongInterludeForLongLineGap() {
        val longGap = LrcParser.parse("[00:02.00]Verse 1\n[00:22.00]Verse 2", "test")
        // gap = 20_000ms >= 14_000ms -> interlude at 2_000 + min(6_500, 7_000) = 8_500
        assertEquals(listOf("Verse 1", "♪ ♪ ♪", "Verse 2"), longGap.lines.map { it.text })
        assertEquals(listOf(2_000L, 8_500L, 22_000L), longGap.lines.map { it.start })

        val shortGap = LrcParser.parse("[00:02.00]Verse 1\n[00:15.00]Verse 2", "test")
        // gap = 13_000ms < 14_000ms -> no interlude
        assertEquals(listOf("Verse 1", "Verse 2"), shortGap.lines.map { it.text })
    }
    @Test fun synthesizesMidSongInterludeForWordTimedGap() {
        val wordTimed = LrcParser.parse("[00:01.00]<00:01.00>Hi<00:03.00>\n[00:11.00]<00:11.00>Back<00:13.00>", "test")
        // explicitEnd = 3_000ms, next.start = 11_000ms -> gap = 8_000ms >= 7_000ms -> interlude at 3_800ms
        assertEquals(listOf("Hi", "♪ ♪ ♪", "Back"), wordTimed.lines.map { it.text })
        assertEquals(listOf(1_000L, 3_800L, 11_000L), wordTimed.lines.map { it.start })
    }
    @Test fun deduplicatesConsecutiveInterludesAndStripsTrailing() {
        val lyrics = LrcParser.parse(
            "[00:01.00]One\n[00:04.00]\n[00:06.00]间奏\n[00:09.00]Instrumental\n[00:30.00]Two\n[00:35.00]",
            "test",
        )
        assertEquals(listOf("One", "♪ ♪ ♪", "Two"), lyrics.lines.map { it.text })
        assertEquals(listOf(1_000L, 4_000L, 30_000L), lyrics.lines.map { it.start })
    }
    @Test fun plainUnsyncedLyricsAreUntouched() {
        val plain = LrcParser.parse("Line 1\nLine 2\n", "test")
        assertFalse(plain.synced)
        assertEquals(listOf("Line 1", "Line 2"), plain.lines.map { it.text })
    }
    @Test fun sweepRequiresWordTiming() {
        val timed = LrcParser.parse("[00:01]<00:01>ab<00:03>cd<00:05>", "test").lines.single()
        assertEquals(.25f, LrcParser.sweep(timed, 2000, 5000), .001f)
        assertEquals(0f, LrcParser.sweep(LyricLine(0, "plain"), 2000, 5000), .001f)
    }
}
