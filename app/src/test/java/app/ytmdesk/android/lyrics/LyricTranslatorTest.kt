package app.ytmdesk.android.lyrics

import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import org.junit.Assert.*
import org.junit.Test

class LyricTranslatorTest {
    @Test fun neteaseOnlyAddsExplicitTranslationsToMatchedLines() {
        val text = "[00:02]Hello there\n[00:04]Quiet night\n[00:06]See you soon"
        val provider = buildJsonObject {
            putJsonObject("lrc") { put("lyric", text) }
            putJsonObject("tlyric") { put("lyric", "[00:02]你好\n[00:04]安静的夜晚\n[00:06]回头见") }
        }
        val source = LrcParser.parse(text, "Test")
        val withOne = source.copy(lines = source.lines.mapIndexed { index, row ->
            if (index == 1) row.copy(translation = "Existing translation") else row
        })
        assertEquals(mapOf(0 to "你好", 2 to "回头见"), alignExplicitTranslations(withOne, provider))
        assertEquals(emptyMap<Int, String>(), alignExplicitTranslations(source, buildJsonObject {
            put("lrc", provider.getValue("lrc"))
        }))
        val unrelated = LrcParser.parse("[00:02]Different words\n[00:04]Different song", "Test")
        assertEquals(emptyMap<Int, String>(), alignExplicitTranslations(unrelated, provider))
    }

    @Test fun googleJoinsAllTranslatedSegments() {
        assertEquals("你好，朋友。", parseGoogleTranslation("""[[["你好，","Hello,"],["朋友。","friend."]]]"""))
        assertNull(parseGoogleTranslation("[]"))
    }
    @Test fun keepsCloudCredentialsOnHttpsAndSupportsExplicitLocalOllama() {
        assertEquals("http://192.168.1.7:11434/v1/chat/completions",
            translationEndpoint("http://192.168.1.7:11434/v1", false).toString())
        assertNull(translationEndpoint("http://192.168.1.7:11434/v1", true))
        assertNull(translationEndpoint("http://example.com/v1", false))
        assertEquals("https://example.com/v1/chat/completions",
            translationEndpoint("https://example.com/v1/chat/completions", true).toString())
    }

    @Test fun rejectsUnknownAndRepeatedIdsWithoutMovingOtherLines() {
        val response = """{"rows":[{"id":2,"text":"line 2"},{"id":1,"text":"duplicate"},
            {"id":9,"text":"unexpected"},{"id":1,"text":"also duplicate"}]}"""
        assertEquals(mapOf(2 to "line 2"), parseTranslations(response, setOf(1, 2)))
    }

    @Test fun parsesNeteaseLinksAndGoogleRomanizationPayloads() {
        assertEquals("186016", parseNeteaseSongId("186016"))
        assertEquals("19541234", parseNeteaseSongId("https://music.163.com/#/song?id=19541234"))
        assertEquals("445566", parseNeteaseSongId("https://y.music.163.com/m/song?id=445566"))
        assertNull(parseNeteaseSongId("https://evil.example.com/?id=1"))

        assertEquals(
            "Konbanwa sekai",
            parseGoogleRomanization("""[[[null,null,null,"Konbanwa sekai"]]]""", "こんばんは世界")
        )
        assertNull(parseGoogleRomanization("""[[[null,null,null,"こんばんは世界"]]]""", "こんばんは世界"))
    }
}
