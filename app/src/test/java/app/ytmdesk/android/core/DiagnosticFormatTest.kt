package app.ytmdesk.android.core

import app.ytmdesk.android.connect.DesktopHttpException
import app.ytmdesk.android.lyrics.LyricSourceHttpException
import com.metrolist.innertubex.InnerTubeHttpException
import io.ktor.http.HttpStatusCode
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.UnknownHostException

class DiagnosticFormatTest {
    @Test fun includesNestedHttpStatusAndCodeLocationWithoutMessagesOrFiles() {
        val failure = IllegalStateException("authorization=secret-value", InnerTubeHttpException("private-path", HttpStatusCode.Forbidden))
        failure.stackTrace = arrayOf(
            StackTraceElement("app.ytmdesk.android.catalog.YouTubeGateway", "homePage", "private.kt", 41),
            StackTraceElement("private_payload", "method", "private.kt", 20),
        )
        val line = eventLine("catalog.request.failed", failure, "home.guest.initial", 125L, network = "wifi")
        assertTrue(line.contains("operation=home.guest.initial elapsed_ms=125 network=wifi"))
        assertTrue(line.contains("errors=IllegalStateException>InnerTubeHttpException http=403"))
        assertTrue(line.contains("YouTubeGateway.homePage:41"))
        for (value in listOf("secret-value", "private-path", "private_payload", "private.kt")) {
            assertFalse(line.contains(value))
        }
    }

    @Test fun keepsNumericStatusFromLyricsAndRemoteCommands() {
        assertTrue(eventLine("lyrics.source.failed", LyricSourceHttpException(429)).contains("http=429"))
        assertTrue(eventLine("connect.command.failed", DesktopHttpException(503)).contains("http=503"))
        assertFalse(eventLine("connect.command.failed", DesktopHttpException(999)).contains("http="))
    }

    @Test fun distinguishesDnsAndParsingFailuresFromHttpRejections() {
        assertTrue(eventLine("catalog.request.failed", UnknownHostException("private.host")).contains("failure_source=dns"))
        assertTrue(eventLine("catalog.request.failed", CatalogResponseParseException(IllegalStateException())).contains("failure_source=response_parse"))
    }

    @Test fun logsOnlyRecognizedStructuredServerCodesWithoutConsumingTheBody() {
        val raw = """{"error":{"status":"INVALID_ARGUMENT","message":"secret-message","errors":[
            {"reason":"private-visitor-token"},{"reason":"badRequest"}]}}"""
        response(raw, "application/json").use { result ->
            val details = YouTubeHttpDiagnostics.summarize(result)
            val line = eventLine("catalog.http.rejected", null, "browse", http = details)
            assertTrue(line.contains("failure_source=http http=400 response=json server_status=INVALID_ARGUMENT server_reason=badRequest"))
            assertFalse(line.contains("private-visitor-token"))
            assertFalse(line.contains("secret-message"))
            assertEquals(raw, result.body!!.string())
        }
    }

    @Test fun nonJsonResponsesRecordOnlyTheirTypeAndStatus() {
        response("<html>sensitive text</html>", "text/html").use { result ->
            val line = eventLine("catalog.http.rejected", null, "browse", http = YouTubeHttpDiagnostics.summarize(result))
            assertTrue(line.contains("http=400 response=html"))
            assertFalse(line.contains("sensitive text"))
        }
    }

    private fun response(body: String, type: String) = Response.Builder()
        .request(Request.Builder().url("https://music.youtube.com/youtubei/v1/browse").build())
        .protocol(Protocol.HTTP_1_1).code(400).message("Bad Request")
        .body(body.toResponseBody(type.toMediaType())).build()
}
