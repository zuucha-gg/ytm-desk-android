package app.ytmdesk.android.lyrics

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.*
import org.junit.Test

class RomanizationTest {
    private val pinyinToneRegex = Regex("[áǎàéěèíǐìóǒòúǔùǖǘǚǜÁǍÀÉĚÈÍǏÌÓǑÒÚǓÙǕǗǙǛ]")

    @Test
    fun kangxiRadicalJapaneseLinesNormalizeAndRomanizeAsJapanese() {
        val line1 = "⼆⼈だけの空が広がる夜に"
        val line2 = "僕の⼿を掴んでほら"

        assertEquals("二人だけの空が広がる夜に", LrcParser.normalizeText(line1))
        assertEquals("僕の手を掴んでほら", LrcParser.normalizeText(line2))

        val rom1 = romanizeJapaneseLine(line1)
        val rom2 = romanizeJapaneseLine(line2)
        assertNotNull("Expected romaji for Kangxi line1", rom1)
        assertNotNull("Expected romaji for Kangxi line2", rom2)
        assertTrue("Expected futari in '$rom1'", rom1!!.lowercase().contains("futari"))
        assertTrue("Expected te in '$rom2'", rom2!!.lowercase().contains("te"))
        assertFalse("Must not contain Pinyin tone marks: $rom1", pinyinToneRegex.containsMatchIn(rom1))
        assertFalse("Must not contain Pinyin tone marks: $rom2", pinyinToneRegex.containsMatchIn(rom2))
    }

    @Test
    fun pureKanjiLinesInJapaneseSongLockToJapaneseRomaji() {
        val lines = listOf(
            LyricLine(1_000L, "夜に駆ける"),
            LyricLine(2_000L, "犬"),
            LyricLine(3_000L, "約束"),
        )
        val readings = romanizeJapaneseSong(lines)
        assertEquals(3, readings.size)

        val dogRom = readings[1]!!
        val promiseRom = readings[2]!!
        assertEquals("inu", dogRom.lowercase())
        assertEquals("yakusoku", promiseRom.lowercase())
        assertFalse(pinyinToneRegex.containsMatchIn(dogRom))
        assertFalse(pinyinToneRegex.containsMatchIn(promiseRom))
    }

    @Test
    fun dirtyPinyinRomanizationOnJapaneseSongIsSanitizedAndReRomanized() {
        val raw = """{"schema":1,"track":{"id":"abcdefghijk"},"enriched":{"source":"Unison","lines":[
            {"text":"⼆⼈だけの空が広がる夜に","start":1.0,"romanization":"èr rén dake no"},
            {"text":"約束","start":2.0,"romanization":"yuē shù"}
        ]}}"""
        val decoded = DesktopLyrics.decode(Json.parseToJsonElement(raw).jsonObject, "abcdefghijk")!!
        assertEquals("二人だけの空が広がる夜に", decoded.lines[0].text)
        // Dirty Pinyin romanizations must be stripped so local Kuromoji auto-heals them
        assertNull(decoded.lines[0].romanization)
        assertNull(decoded.lines[1].romanization)

        val healed = romanizeJapaneseSong(decoded.lines)
        assertTrue(healed[0]!!.lowercase().contains("futari"))
        assertEquals("yakusoku", healed[1]!!.lowercase())
        assertFalse(pinyinToneRegex.containsMatchIn(healed[0]!!))
        assertFalse(pinyinToneRegex.containsMatchIn(healed[1]!!))
    }
}
