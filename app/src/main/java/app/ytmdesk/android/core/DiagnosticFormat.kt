package app.ytmdesk.android.core

import androidx.media3.common.PlaybackException
import androidx.media3.datasource.HttpDataSource
import app.ytmdesk.android.connect.DesktopHttpException
import app.ytmdesk.android.lyrics.LyricSourceHttpException
import com.metrolist.innertubex.InnerTubeHttpException
import com.metrolist.innertubex.extraction.StreamResolveException
import io.ktor.client.plugins.ResponseException
import io.ktor.client.plugins.HttpRequestTimeoutException
import kotlinx.serialization.SerializationException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import javax.net.ssl.SSLException

private val unsafeToken = Regex("[^a-zA-Z0-9_.\u4e00-\u9fff-]")
private val ownedFrames = listOf("app.ytmdesk.android.", "com.metrolist.innertubex.", "androidx.media3.")

internal fun diagnosticToken(value: String): String =
    value.take(96).replace(unsafeToken, "_").ifEmpty { "unknown" }

internal fun eventLine(
    event: String, error: Throwable?, operation: String? = null, elapsedMs: Long? = null,
    count: Int? = null, network: String? = null, http: DiagnosticHttpDetails? = null,
): String = buildString {
    append("${System.currentTimeMillis()} $event")
    operation?.let { append(" operation=${diagnosticToken(it)}") }
    elapsedMs?.let { append(" elapsed_ms=${it.coerceAtLeast(0)}") }
    count?.let { append(" count=${it.coerceAtLeast(0)}") }
    network?.let { append(" network=${diagnosticToken(it)}") }
    if (http != null) {
        append(" failure_source=http http=${http.code} response=${http.kind}")
        http.status?.let { append(" server_status=$it") }
        http.reason?.let { append(" server_reason=$it") }
    }
    if (error != null) {
        // Exception messages and filenames may contain URLs, credentials or song names.
        val causes = generateSequence(error) { it.cause }.take(6).toList()
        append(" errors=")
        append(causes.joinToString(">") { diagnosticToken(it.javaClass.simpleName) })
        val httpStatus = causes.firstNotNullOfOrNull { root ->
            val code = when (root) {
                is InnerTubeHttpException -> root.status.value
                is DesktopHttpException -> root.status
                is LyricSourceHttpException -> root.code
                is ResponseException -> root.response.status.value
                is HttpDataSource.InvalidResponseCodeException -> root.responseCode
                else -> null
            }
            code?.takeIf { it in 100..599 }
        }
        httpStatus?.let { append(" http=$it") }
        val source = when {
            httpStatus != null -> "http"
            causes.any { it is UnknownHostException } -> "dns"
            causes.any { it is SSLException } -> "tls"
            causes.any { it is SocketTimeoutException || it is HttpRequestTimeoutException } -> "timeout"
            causes.any { it is ConnectException } -> "connection"
            causes.any { it is SerializationException || it is CatalogResponseParseException } -> "response_parse"
            else -> null
        }
        source?.let { append(" failure_source=$it") }
        causes.filterIsInstance<PlaybackException>().firstOrNull()?.let {
            append(" playback_code=${diagnosticToken(it.errorCodeName)}")
        }
        causes.filterIsInstance<StreamResolveException>().firstOrNull()?.let {
            append(" resolve_reason=${diagnosticToken(it.reason.name)}")
        }
        val frames = causes.asSequence().flatMap { it.stackTrace.asSequence() }
            .filter { frame -> ownedFrames.any(frame.className::startsWith) }
            .map { "${diagnosticToken(it.className)}.${diagnosticToken(it.methodName)}:${it.lineNumber}" }
            .distinct().take(6).toList()
        if (frames.isNotEmpty()) append(" frames=${frames.joinToString(",")}")
    }
    append('\n')
}

internal class CatalogResponseParseException(cause: Throwable) : IllegalStateException("Catalog response could not be parsed", cause)
