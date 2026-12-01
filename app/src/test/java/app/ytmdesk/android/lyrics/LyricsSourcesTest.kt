package app.ytmdesk.android.lyrics

import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class LyricsSourcesTest {
    @Test fun publicBetterUsesTheSameSeparateSourceKeyAsDesktop() {
        val response = """{"ttml":"<tt><body><p begin='1.625'><span begin='1.625'>One</span></p></body></tt>"}"""
        val result = requireNotNull(LyricsSources.parsePublicBetter(response))
        assertEquals("better:public", result.key)
        assertEquals("Better Lyrics", result.service)
        assertEquals(1625L, result.lyrics.lines.single().start)
        assertEquals(0, result.quality)
        assertNull(LyricsSources.parsePublicBetter("""{"error":"not found"}"""))
    }
    @Test fun betterLyricsDecimalTtmlIsNotDropped() {
        val reply = """event: provider
data: {"provider":"golyrics","results":{"lyrics":{"ttml":"<tt><body><p begin=\"1.625\" end=\".05m\"><span begin=\"1.625\">One</span><span begin=\"2.125\"> two</span></p></body></tt>"}}}"""
        val candidate = LyricsSources.parseEvent(reply).single()
        assertEquals("Better Lyrics", candidate.lyrics.source)
        val line = candidate.lyrics.lines.single()
        assertEquals(1625L, line.start)
        assertEquals(3000L, line.end)
        assertEquals(listOf(1625L, 2125L), line.words.map { it.start })
    }
    @Test fun portatoResponsePreservesWordTiming() {
        val response = "event:provider\ndata: {\"provider\":\"qq\",\"results\":{\"lyrics\":\"[1000,2000]One(1000,1000) two(2000,1000)\"}}\n"
        val candidate = LyricsSources.parseEvent(response).single()
        assertEquals("Better Lyrics Portato", candidate.lyrics.source)
        assertEquals("One two", candidate.lyrics.lines.single().text)
        assertEquals(0, candidate.quality)
    }
    @Test fun ordinaryLineLyricsDoNotClaimWordTiming() {
        val response = "event: provider\ndata: {\"provider\":\"lrclib\",\"results\":{\"synced\":\"[00:01]One\",\"plain\":\"One\"}}"
        assertEquals(listOf(1, 2), LyricsSources.parseEvent(response).map { it.quality })
    }
    @Test fun unexpectedEventsCannotBecomeLyrics() {
        assertTrue(LyricsSources.parseEvent("event: metadata\ndata: {}\n").isEmpty())
        assertTrue(LyricsSources.parseEvent("event: provider\ndata: {broken").isEmpty())
    }

    @Test fun betterLyricsAutomaticallyRetriesWithTheResolvedDuration() = runBlocking {
        val requested = mutableListOf<Int>()
        fetchBetterWhenDurationReady(0, { wait -> if (wait == 2_000L) null else 183 }) { duration ->
            requested += duration
            if (duration == 0) throw LyricSourceHttpException(400)
            true
        }
        assertEquals(listOf(0, 183), requested)
    }

    @Test fun betterLyricsDoesNotRequireARefreshWhenDurationIsReady() = runBlocking {
        val requested = mutableListOf<Int>()
        fetchBetterWhenDurationReady(0, { 183 }) { duration ->
            requested += duration
            false
        }
        assertEquals(listOf(183), requested)
    }

    @Test fun alreadyFoundWordTimingAndAuthFailuresDoNotRetry() = runBlocking {
        val requested = mutableListOf<Int>()
        val neverWaitAgain: suspend (Long) -> Int? = { wait ->
            if (wait == 2_000L) null else error("Unexpected second duration wait")
        }
        fetchBetterWhenDurationReady(0, neverWaitAgain) { duration -> requested += duration; true }
        assertEquals(listOf(0), requested)
        val error = runCatching {
            fetchBetterWhenDurationReady(0, neverWaitAgain) { throw LyricSourceHttpException(401) }
        }.exceptionOrNull() as LyricSourceHttpException
        assertEquals(401, error.code)
    }

    @Test fun slowerSourcesCanUpgradeAutomaticLyricsWithoutDiscardingPreparedResults() {
        val early = requireNotNull(LyricsSources.candidate("youtube", "One", "YouTube Music"))
        val words = LyricsSources.parseEvent(
            """event: provider
data: {"provider":"qq","results":{"lyrics":"[1000,2000]One(1000,1000) two(2000,1000)"}}"""
        ).single()
        val degraded = requireNotNull(LyricsSources.candidate(words.key, "[00:01]One", words.lyrics.source))
        val upgraded = mergeDiscoveredLyrics(listOf(early), listOf(words), emptySet(), null)
        assertEquals(words, upgraded.minByOrNull { it.quality })
        assertEquals(listOf(words), mergeDiscoveredLyrics(listOf(words), listOf(degraded), emptySet(), null))
        assertEquals(listOf(early), mergeDiscoveredLyrics(upgraded, emptyList(), setOf("Better Lyrics"), null))
        val pinned = early.copy(pinned = true)
        assertEquals(listOf(pinned, words),
            mergeDiscoveredLyrics(listOf(pinned), listOf(words), setOf("YouTube Music"), pinned.key))
    }
}
