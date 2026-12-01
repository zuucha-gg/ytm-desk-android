package app.ytmdesk.android.playback

import android.content.Context
import app.ytmdesk.android.core.awaitResponse
import app.ytmdesk.android.core.readLimited
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.util.concurrent.TimeUnit
import kotlin.math.abs
import kotlin.math.pow
import kotlin.math.roundToInt

internal data class AutoEqIndexEntry(
    val path: String,
    val name: String,
    val source: String,
    val rig: String?,
)

internal class AutoEqRepository(private val context: Context) {
    private val http = OkHttpClient.Builder()
        .proxySelector(app.ytmdesk.android.core.ProxyConfig.selector)
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .build()

    private val cacheFile = File(context.filesDir, "autoeq-index.md")
    private val prefs = context.getSharedPreferences("autoeq", Context.MODE_PRIVATE)
    @Volatile private var cachedEntries: List<AutoEqIndexEntry> = emptyList()

    suspend fun search(query: String, forceRefresh: Boolean = false): Result<List<AutoEqIndexEntry>> = withContext(Dispatchers.IO) {
        runCatching {
            val entries = loadIndex(forceRefresh)
            val terms = query.trim().lowercase().split(Regex("\\s+")).filter { it.isNotEmpty() }
            if (terms.isEmpty()) entries.take(60)
            else entries.filter { entry ->
                val hay = "${entry.name} ${entry.source} ${entry.rig.orEmpty()}".lowercase()
                terms.all { hay.contains(it) }
            }.take(80)
        }
    }

    suspend fun fetchCurve(entry: AutoEqIndexEntry): Result<EqualizerCurve> = withContext(Dispatchers.IO) {
        runCatching {
            val folder = entry.path.substringAfterLast('/')
            val url = "$RESULTS_BASE/${entry.path}/$folder%20FixedBandEQ.txt"
            val text = http.newCall(Request.Builder().url(url).build()).awaitResponse().use { reply ->
                check(reply.isSuccessful) { "AutoEQ HTTP ${reply.code}" }
                checkNotNull(reply.body).byteStream().readLimited(32 * 1024).toString(Charsets.UTF_8)
            }
            parseFixedBandEq(text) ?: error("无法解析耳机校准曲线")
        }
    }

    private suspend fun loadIndex(forceRefresh: Boolean): List<AutoEqIndexEntry> {
        if (!forceRefresh && cachedEntries.isNotEmpty()) return cachedEntries
        if (!forceRefresh && cacheFile.isFile && System.currentTimeMillis() - cacheFile.lastModified() < 7 * 86_400_000L) {
            val parsed = parseIndex(cacheFile.readText())
            if (parsed.isNotEmpty()) {
                cachedEntries = parsed
                return parsed
            }
        }
        val etag = if (forceRefresh) null else prefs.getString("etag", null)
        val req = Request.Builder().url("$RESULTS_BASE/INDEX.md").apply {
            if (!etag.isNullOrBlank() && cacheFile.isFile) header("If-None-Match", etag)
        }.build()
        http.newCall(req).awaitResponse().use { reply ->
            if (reply.code == 304 && cacheFile.isFile) {
                val parsed = parseIndex(cacheFile.readText())
                if (parsed.isNotEmpty()) {
                    cachedEntries = parsed
                    return parsed
                }
            }
            check(reply.isSuccessful) { "AutoEQ 索引下载失败 (HTTP ${reply.code})" }
            val text = checkNotNull(reply.body).byteStream().readLimited(4 * 1024 * 1024).toString(Charsets.UTF_8)
            val parsed = parseIndex(text)
            check(parsed.isNotEmpty()) { "AutoEQ 索引格式异常" }
            cacheFile.writeText(text)
            reply.header("ETag")?.let { prefs.edit().putString("etag", it).apply() }
            cachedEntries = parsed
            return parsed
        }
    }

    companion object {
        private const val RESULTS_BASE = "https://raw.githubusercontent.com/jaakkopasanen/AutoEq/master/results"
        private val BANDS_HZ = List(10) { 31.25 * 2.0.pow(it) }
        private val INDEX_LINE = Regex("""^-\s+\[(.+)]\((\S+)\)\s+by\s+(.+?)(?:\s+on\s+(.+))?$""")
        private val PREAMP_LINE = Regex("""^Preamp:\s*(-?[0-9.]+)\s*dB""", RegexOption.IGNORE_CASE)
        private val FILTER_LINE = Regex("""^Filter\s+\d+:\s*ON\s+PK\s+Fc\s+([0-9.]+)\s*Hz\s+Gain\s+(-?[0-9.]+)\s*dB\s+Q\s+([0-9.]+)""", RegexOption.IGNORE_CASE)

        internal fun parseIndex(markdown: String): List<AutoEqIndexEntry> = markdown.lineSequence().mapNotNull { line ->
            val match = INDEX_LINE.matchEntire(line.trim()) ?: return@mapNotNull null
            val name = match.groupValues[1].trim()
            val path = match.groupValues[2].removePrefix("./").trim()
            if (name.isEmpty() || path.isEmpty()) return@mapNotNull null
            AutoEqIndexEntry(path, name, match.groupValues[3].trim(), match.groupValues[4].trim().takeIf { it.isNotEmpty() })
        }.toList()

        internal fun parseFixedBandEq(text: String): EqualizerCurve? {
            var preampDb = 0f
            val parsed = mutableListOf<Pair<Double, Float>>()
            text.lineSequence().forEach { raw ->
                val line = raw.trim()
                PREAMP_LINE.find(line)?.let {
                    preampDb = it.groupValues[1].toFloatOrNull() ?: 0f
                    return@forEach
                }
                FILTER_LINE.find(line)?.let {
                    val hz = it.groupValues[1].toDoubleOrNull() ?: return@forEach
                    val gain = it.groupValues[2].toFloatOrNull() ?: return@forEach
                    parsed += hz to gain
                }
            }
            if (parsed.size < BANDS_HZ.size) return null
            val bands = BANDS_HZ.map { centre ->
                val db = parsed.firstOrNull { (hz, _) -> abs(hz - centre) <= centre * 0.05 }?.second ?: 0f
                (db * 100f).roundToInt().coerceIn(EQ_GAIN_RANGE)
            }
            return EqualizerCurve(
                bands = bands,
                preamp = (preampDb * 100f).roundToInt().coerceIn(EQ_PREAMP_RANGE),
                autoHeadroom = true,
                balance = 0,
            )
        }
    }
}
