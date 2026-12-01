package app.ytmdesk.android.lyrics

import android.util.AtomicFile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.json.JSONObject
import java.io.File
import java.time.Instant

internal fun cacheRevisionAtLeast(candidate: String?, reference: String): Boolean {
    if (candidate.isNullOrBlank() || reference.isBlank()) return false
    return candidate == reference || runCatching {
        Instant.parse(candidate) >= Instant.parse(reference)
    }.getOrDefault(false)
}

internal class DesktopCacheSync(filesDir: File) {
    private val folder = File(filesDir, "pc-lyrics")
    data class Report(val saved: Int = 0, val checked: Int = 0, val skipped: Int = 0)

    suspend fun sync(request: suspend (String, String?) -> JSONObject,
        savedTrack: (String) -> Unit, progress: (Report) -> Unit): Report {
        var cursor: String? = null
        var report = Report()
        repeat(51) {
            val page = request("lyrics-cache-page", cursor)
            val entries = page.getJSONArray("entries")
            for (index in 0 until entries.length()) {
                currentCoroutineContext().ensureActive()
                val entry = entries.getJSONObject(index)
                val key = entry.getString("id")
                val id = entry.getString("videoId")
                val updated = entry.getString("updatedAt")
                require(key.matches(Regex("[a-f0-9]{64}")) && id.matches(Regex("[A-Za-z0-9_-]{11}")))
                val file = File(File(folder, id), "$key.json")
                val existing = withContext(Dispatchers.IO) {
                    if (file.length() !in 1..6_000_000) null else
                        runCatching { JSONObject(file.readText()).optString("updatedAt") }.getOrNull()
                }
                report = report.copy(checked = report.checked + 1)
                val needsUpdate = !cacheRevisionAtLeast(existing, updated)
                if (needsUpdate) {
                    delay(40)
                    val document = request("lyrics-cache-record", key).optJSONObject("document")
                    val saved = document != null && document.optString("id") == key &&
                        cacheRevisionAtLeast(document.optString("updatedAt"), updated) && withContext(Dispatchers.IO) {
                            val raw = document.toString()
                            val bytes = raw.toByteArray(Charsets.UTF_8)
                            if (bytes.size > 6_000_000) return@withContext false
                            val decoded = runCatching { DesktopLyrics.decode(Json.parseToJsonElement(raw).jsonObject, id) }.getOrNull()
                            if (decoded == null) return@withContext false
                            currentCoroutineContext().ensureActive()
                            file.parentFile?.mkdirs()
                            val atomic = AtomicFile(file)
                            val output = atomic.startWrite()
                            try {
                                output.write(bytes)
                                atomic.finishWrite(output)
                            } catch (e: Exception) {
                                atomic.failWrite(output)
                                throw e
                            }
                            true
                        }
                    if (saved) {
                        report = report.copy(saved = report.saved + 1)
                        savedTrack(id)
                    } else report = report.copy(skipped = report.skipped + 1)
                }
                if (needsUpdate || report.checked % 25 == 0) progress(report)
            }
            val next = page.optString("next").takeIf { it.matches(Regex("[a-f0-9]{64}")) } ?: return report
            check(cursor == null || next > cursor)
            cursor = next
        }
        return report
    }
}
