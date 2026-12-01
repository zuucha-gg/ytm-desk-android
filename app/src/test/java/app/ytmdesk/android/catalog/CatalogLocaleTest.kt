package app.ytmdesk.android.catalog

import com.metrolist.innertubex.models.YouTubeLocale
import com.metrolist.innertubex.InnerTube
import com.metrolist.innertubex.models.YouTubeClient
import io.ktor.client.statement.bodyAsText
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.http.ContentType
import io.ktor.http.content.TextContent
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test

class CatalogLocaleTest {
    @Test fun malaysiaEnglishKeepsItsCatalogRegion() {
        assertEquals(YouTubeLocale(gl = "MY", hl = "en-US"),
            catalogLocale(YouTubeLocale(gl = "MY", hl = "en-MY")))
    }

    @Test fun singaporeVariantsKeepTheirCatalogRegion() {
        assertEquals(YouTubeLocale(gl = "SG", hl = "en-US"),
            catalogLocale(YouTubeLocale(gl = "SG", hl = "en-SG")))
        for (language in listOf("zh-Hans-SG", "zh-SG")) {
            assertEquals(YouTubeLocale(gl = "SG", hl = "zh-CN"),
                catalogLocale(YouTubeLocale(gl = "SG", hl = language)))
        }
    }

    @Test fun otherLocalesRetainTheirLanguageAndRegion() {
        val traditional = YouTubeLocale(gl = "TW", hl = "zh-TW")
        assertEquals(traditional, catalogLocale(traditional))
        assertEquals(YouTubeLocale(gl = "HK", hl = "zh-TW"),
            catalogLocale(YouTubeLocale(gl = "HK", hl = "zh-Hant-HK")))
        assertEquals(YouTubeLocale(gl = "JP", hl = "ja"),
            catalogLocale(YouTubeLocale(gl = "JP", hl = "ja-JP")))
        assertEquals(YouTubeLocale(gl = "AU", hl = "en-US"),
            catalogLocale(YouTubeLocale(gl = "AU", hl = "en-AU")))
        assertEquals(YouTubeLocale(gl = "FR", hl = "en-US"),
            catalogLocale(YouTubeLocale(gl = "", hl = "fr-FR")))
        assertEquals(YouTubeLocale(gl = "US", hl = "en-US"),
            catalogLocale(YouTubeLocale(gl = "", hl = "und")))
    }

    @Test fun innerTubeCatalogReadsRetryInEnglishWithTheSameRegionAndPayload() = runBlocking {
        val requests = mutableListOf<Request>()
        createYouTubeHttpClient {
            config {
                addInterceptor { chain ->
                    val request = chain.request()
                    requests.add(request)
                    reply(request, if (requests.size % 2 == 1) 400 else 200)
                }
            }
        }.use { http ->
            val sdk = InnerTube(http).apply { locale = YouTubeLocale(gl = "SG", hl = "zh-CN") }
            val client = YouTubeClient.WEB_REMIX
            assertEquals("{}", sdk.browse(client, browseId = "FEmusic_home", setLogin = false).bodyAsText())
            assertEquals("{}", sdk.search(client, query = "music", setLogin = false).bodyAsText())
            assertEquals("{}", sdk.getSearchSuggestions(client, "music", setLogin = false).bodyAsText())
        }
        assertEquals(6, requests.size)
        for ((initial, retry) in requests.chunked(2)) {
            val before = payload(initial)
            val after = payload(retry)
            val initialContext = before.getValue("context").jsonObject
            val retryContext = after.getValue("context").jsonObject
            val initialClient = initialContext.getValue("client").jsonObject
            val retryClient = retryContext.getValue("client").jsonObject
            assertEquals("SG", retryClient.getValue("gl").jsonPrimitive.content)
            assertEquals("zh-CN", initialClient.getValue("hl").jsonPrimitive.content)
            assertEquals("en-US", retryClient.getValue("hl").jsonPrimitive.content)
            assertEquals("en-US", retry.header("Accept-Language"))
            assertEquals(initial.url, retry.url)
            assertEquals(initialClient - "hl", retryClient - "hl")
            assertEquals(initialContext - "client", retryContext - "client")
            assertEquals(before - "context", after - "context")
        }
    }

    @Test fun englishRequestsAndAccountMutationsAreNeverReplayed() = runBlocking {
        val requests = mutableListOf<Request>()
        createYouTubeHttpClient {
            config {
                addInterceptor { chain ->
                    val request = chain.request()
                    requests.add(request)
                    reply(request, 400)
                }
            }
        }.use { http ->
            val sdk = InnerTube(http).apply { locale = YouTubeLocale(gl = "SG", hl = "en-US") }
            assertNotNull(runCatching { sdk.search(YouTubeClient.WEB_REMIX, query = "music", setLogin = false) }.exceptionOrNull())
            assertEquals(1, requests.size)
            val response = http.post("https://music.youtube.com/youtubei/v1/playlist/create") {
                setBody(TextContent("""{"context":{"client":{"hl":"zh-CN","gl":"SG"}}}""", ContentType.Application.Json))
            }
            assertEquals(400, response.status.value)
            assertEquals(2, requests.size)
        }
    }

    private fun payload(request: Request) = Buffer().use { buffer ->
        requireNotNull(request.body).writeTo(buffer)
        Json.parseToJsonElement(buffer.readUtf8()).jsonObject
    }

    private fun reply(request: Request, code: Int): Response {
        val json = if (code == 200) "{}" else
            """{"error":{"status":"INVALID_ARGUMENT","errors":[{"reason":"badRequest"}]}}"""
        return Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(code).message("Test")
            .body(json.toResponseBody("application/json".toMediaType())).build()
    }
}
