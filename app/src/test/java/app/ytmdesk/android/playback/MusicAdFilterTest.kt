package app.ytmdesk.android.playback

import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class MusicAdFilterTest {
    @Test fun matchesOnlyKnownAdHostsAndPaths() {
        val blocked = listOf(
            "https://googleads.g.doubleclick.net/pagead/id",
            "https://pagead2.googlesyndication.com/pagead/js/adsbygoogle.js",
            "https://www.googleadservices.com/pagead/conversion",
            "https://music.youtube.com/pagead/adview",
            "https://www.youtube.com/api/stats/ads",
            "https://r1.example.googlevideo.com/videoplayback?itag=140&adformat=1",
        )
        val allowed = listOf(
            "https://music.youtube.com/youtubei/v1/player",
            "https://music.youtube.com/youtubei/v1/browse",
            "https://www.youtube.com/api/stats/adsorption",
            "https://accounts.google.com/signin",
            "https://www.youtube.com.evil.example/pagead/adview",
            "https://notdoubleclick.net/pagead/adview",
            "https://r1.example.googlevideo.com/videoplayback?itag=140&range=0-1023",
            "https://r1.example.googlevideo.com/videoplayback?adformat=",
            "https://r1.example.googlevideo.com/videoplayback?label=adformat",
        )
        blocked.forEach { assertTrue(it, isMusicAdRequest(it.toHttpUrl())) }
        allowed.forEach { assertFalse(it, isMusicAdRequest(it.toHttpUrl())) }
    }

    @Test fun toggleTakesEffectOnExistingClientAndPreservesMusicRequests() {
        var enabled = false
        var sent = 0
        val client = OkHttpClient.Builder().filterMusicAds(MusicAdFilter { enabled }).addInterceptor { chain ->
            sent++
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                .code(200).message("OK").body("fixture".toResponseBody()).build()
        }.build()
        val ad = Request.Builder().url("https://www.youtube.com/pagead/adview").build()
        client.newCall(ad).execute().use { assertEquals(200, it.code) }
        enabled = true
        assertThrows(MusicAdBlocked::class.java) { client.newCall(ad).execute().close() }
        val song = Request.Builder().url("https://r1.googlevideo.com/videoplayback?itag=140").build()
        client.newCall(song).execute().use { assertEquals(200, it.code) }
        assertEquals(2, sent)
    }
}
