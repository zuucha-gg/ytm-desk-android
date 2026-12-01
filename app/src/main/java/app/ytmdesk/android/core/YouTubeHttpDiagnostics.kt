package app.ytmdesk.android.core

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import okhttp3.Interceptor
import okhttp3.Response

internal data class DiagnosticHttpDetails(val code: Int, val kind: String, val status: String?, val reason: String?)

internal object YouTubeHttpDiagnostics : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val response = chain.proceed(chain.request())
        if (response.code !in 400..599) return response
        val url = response.request.url
        val endpoint = url.encodedPath
        if (url.isHttps && url.host == "music.youtube.com" && endpoint in paths) {
            val details = summarize(response)
            Diagnostics.record("catalog.http.rejected", operation = endpoint.substringAfterLast('/'), http = details)
        }
        return response
    }

    internal fun summarize(response: Response): DiagnosticHttpDetails {
        val media = response.body?.contentType()
        val kind = when {
            media == null -> "unknown"
            media.subtype == "json" || media.subtype.endsWith("+json") -> "json"
            media.subtype == "html" -> "html"
            else -> "other"
        }
        val error = if (kind == "json") runCatching {
            (Json.parseToJsonElement(response.peekBody(8192).string()) as? JsonObject)?.get("error") as? JsonObject
        }.getOrNull() else null
        val status = error.code("status")?.takeIf { it in statuses }
        val entries = listOf("errors", "details").flatMap { (error?.get(it) as? JsonArray).orEmpty() }
        val reason = entries.firstNotNullOfOrNull { (it as? JsonObject).code("reason")?.takeIf { value -> value in reasons } }
        return DiagnosticHttpDetails(response.code, kind, status, reason)
    }

    private fun JsonObject?.code(key: String): String? = (this?.get(key) as? JsonPrimitive)?.contentOrNull
    private val paths = setOf("/youtubei/v1/browse", "/youtubei/v1/search", "/youtubei/v1/music/get_search_suggestions")
    private val statuses = setOf("INVALID_ARGUMENT", "FAILED_PRECONDITION", "OUT_OF_RANGE", "UNAUTHENTICATED",
        "PERMISSION_DENIED", "NOT_FOUND", "RESOURCE_EXHAUSTED", "UNAVAILABLE", "INTERNAL", "DEADLINE_EXCEEDED")
    private val reasons = setOf("badRequest", "invalidArgument", "invalidParameter", "required", "failedPrecondition",
        "forbidden", "authError", "accessNotConfigured", "quotaExceeded", "rateLimitExceeded", "backendError",
        "API_KEY_INVALID", "API_KEY_SERVICE_BLOCKED", "SERVICE_DISABLED", "CONSUMER_INVALID", "RATE_LIMIT_EXCEEDED",
        "ACCESS_TOKEN_EXPIRED", "ACCESS_TOKEN_SCOPE_INSUFFICIENT", "CREDENTIALS_MISSING")
}
