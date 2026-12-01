package app.ytmdesk.android.catalog

import kotlinx.coroutines.runBlocking
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.junit.Assert.assertTrue
import org.junit.Assert.assertEquals
import org.junit.Test

class YouTubeGatewayRequestTest {
    @Test fun rejectedAccountHomeUsesSeparateGuestSession() = runBlocking {
        val authentication = mutableListOf<Boolean>()
        createYouTubeHttpClient {
            config {
                addInterceptor { chain ->
                    val request = chain.request()
                    val hasCredentials = request.header("Authorization") != null ||
                        request.header("Cookie")?.contains("SAPISID=") == true
                    authentication.add(hasCredentials)
                    Response.Builder().request(request).protocol(Protocol.HTTP_1_1)
                        .code(if (hasCredentials) 403 else 200)
                        .message(if (hasCredentials) "Forbidden" else "OK")
                        .body("""{"contents":{}}""".toResponseBody("application/json".toMediaType()))
                        .build()
                }
            }
        }.use { client ->
            val gateway = YouTubeGateway(client)
            gateway.api.replaceSession(cookie = "SAPISID=test", visitorData = "test-visitor",
                dataSyncId = "", authUser = "0", useLoginForBrowse = true)
            assertTrue(gateway.homePage().guestFallback)
        }
        assertTrue(authentication.first())
        assertEquals(false, authentication.last())
    }

    @Test fun albumFallsBackToItsCanonicalTrackPlaylist() = runBlocking {
        val calls = mutableListOf<String>()
        createYouTubeHttpClient {
            config {
                addInterceptor { chain ->
                    val req = chain.request()
                    val content = Buffer().also { req.body?.writeTo(it) }.readUtf8()
                    calls += content
                    val body = if (content.contains("MPREb_test")) """{
                        "microformat":{"microformatDataRenderer":{"urlCanonical":"https://music.youtube.com/playlist?foo=1&list=OLAK5uy_album"}},
                        "contents":{"musicCarouselShelfRenderer":{"contents":[{"musicTwoRowItemRenderer":{
                            "title":{"simpleText":"Other version"},"navigationEndpoint":{"watchEndpoint":{"videoId":"12345678901"}}}}]}}
                    }""" else """{"contents":{"musicPlaylistShelfRenderer":{"contents":[{
                        "musicResponsiveListItemRenderer":{"flexColumns":[{"text":{"runs":[{"text":"First song"}]}}],
                          "overlay":{"musicItemThumbnailOverlayRenderer":{"content":{"musicPlayButtonRenderer":{
                            "playNavigationEndpoint":{"watchEndpoint":{"videoId":"abcdefghijk"}}}}}}}
                    }]}}}"""
                    Response.Builder().request(req).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                        .body(body.toResponseBody("application/json".toMediaType())).build()
                }
            }
        }.use { client ->
            val page = YouTubeGateway(client).collection(MusicCollection("MPREb_test", "Album", "Artist"))
            assertEquals(listOf("abcdefghijk"), page.tracks.map { it.id })
        }
        assertEquals(2, calls.size)
        assertTrue(calls[1].contains("VLOLAK5uy_album"))
    }

    @Test fun homeAndSearchEncodeJsonBeforeSending() = runBlocking {
        val requests = mutableMapOf<String, String>()
        createYouTubeHttpClient {
            config {
                addInterceptor { chain ->
                    val request = chain.request()
                    val body = Buffer()
                    request.body?.writeTo(body)
                    requests[request.url.encodedPath.substringAfterLast('/')] = body.readUtf8()
                    Response.Builder()
                        .request(request)
                        .protocol(Protocol.HTTP_1_1)
                        .code(200)
                        .message("OK")
                        .body("""{"contents":{}}""".toResponseBody("application/json".toMediaType()))
                        .build()
                }
            }
        }.use { client ->
            val gateway = YouTubeGateway(client)
            gateway.home()
            gateway.search("test song")
        }
        assertTrue(requests.getValue("browse").contains("FEmusic_home"))
        assertTrue(requests.getValue("search").contains("test song"))
    }
}
