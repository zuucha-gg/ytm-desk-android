package app.ytmdesk.android.connect

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

internal data class PcHandoffInfo(
    val hostIp: String,
    val hostName: String,
    val playing: Boolean,
    val songId: String,
    val title: String,
    val artist: String,
    val artwork: String,
    val positionMs: Long,
    val durationMs: Long,
    val karaokeReady: Boolean,
)

internal data class LanSyncVaultPayload(
    val pinnedIds: List<String>,
    val blockedArtists: List<String>,
    val lyricOffsets: Map<String, Double>,
)

internal object LanHubClient {
    const val PORT = 27188

    private val client = OkHttpClient.Builder()
        .connectTimeout(2500, TimeUnit.MILLISECONDS)
        .readTimeout(4500, TimeUnit.MILLISECONDS)
        .writeTimeout(4500, TimeUnit.MILLISECONDS)
        .build()

    fun extractHostIp(address: String): String {
        val cleaned = address.trim()
            .removePrefix("http://")
            .removePrefix("https://")
            .substringBefore('/')
        return cleaned.substringBefore(':')
    }

    fun karaokeStreamUrl(hostIp: String, songId: String, vocalMix: Float): String {
        val ratio = vocalMix.coerceIn(0f, 1f)
        return "http://$hostIp:$PORT/api/v1/karaoke?id=$songId&vocalMix=${"%.2f".format(java.util.Locale.US, ratio)}"
    }

    fun wirelessAudioUrl(hostIp: String, songId: String): String =
        "http://$hostIp:$PORT/api/v1/audio-stream?id=$songId"

    suspend fun fetchHandoff(hostIp: String): PcHandoffInfo? = withContext(Dispatchers.IO) {
        if (hostIp.isBlank()) return@withContext null
        runCatching {
            val req = Request.Builder()
                .url("http://$hostIp:$PORT/api/v1/handoff")
                .get()
                .build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use null
                val body = resp.body?.string().orEmpty()
                if (body.isBlank()) return@use null
                val json = JSONObject(body)
                val songId = json.optString("songId")
                PcHandoffInfo(
                    hostIp = hostIp,
                    hostName = json.optString("hostName").ifBlank { "YTM Desk PC" },
                    playing = json.optBoolean("playing", false),
                    songId = songId,
                    title = json.optString("title"),
                    artist = json.optString("artist"),
                    artwork = json.optString("artwork"),
                    positionMs = (json.optDouble("position", 0.0) * 1000.0).toLong().coerceAtLeast(0L),
                    durationMs = (json.optDouble("duration", 0.0) * 1000.0).toLong().coerceAtLeast(0L),
                    karaokeReady = json.optBoolean("karaokeReady", false),
                )
            }
        }.getOrNull()
    }

    suspend fun syncVault(hostIp: String, local: LanSyncVaultPayload): LanSyncVaultPayload? =
        withContext(Dispatchers.IO) {
            if (hostIp.isBlank()) return@withContext null
            runCatching {
                val payload = JSONObject()
                    .put("updatedAt", System.currentTimeMillis() / 1000L)
                    .put("pinnedIds", JSONArray(local.pinnedIds))
                    .put("blockedArtists", JSONArray(local.blockedArtists))
                    .put("lyricOffsets", JSONObject().apply {
                        local.lyricOffsets.forEach { (k, v) -> put(k, v) }
                    })
                    .put("customEqPresets", JSONObject())
                    .put("recapPlayCounts", JSONObject())
                val req = Request.Builder()
                    .url("http://$hostIp:$PORT/api/v1/sync")
                    .post(payload.toString().toRequestBody("application/json; charset=utf-8".toMediaType()))
                    .build()
                client.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) return@use null
                    val body = resp.body?.string().orEmpty()
                    if (body.isBlank()) return@use null
                    val merged = JSONObject(body)
                    val pins = buildList {
                        val arr = merged.optJSONArray("pinnedIds")
                        if (arr != null) for (i in 0 until arr.length()) {
                            val s = arr.optString(i)
                            if (s.isNotBlank()) add(s)
                        }
                    }
                    val blocked = buildList {
                        val arr = merged.optJSONArray("blockedArtists")
                        if (arr != null) for (i in 0 until arr.length()) {
                            val s = arr.optString(i)
                            if (s.isNotBlank()) add(s)
                        }
                    }
                    val offsets = buildMap<String, Double> {
                        val obj = merged.optJSONObject("lyricOffsets")
                        if (obj != null) {
                            val keys = obj.keys()
                            while (keys.hasNext()) {
                                val k = keys.next()
                                val v = obj.optDouble(k, Double.NaN)
                                if (v.isFinite()) put(k, v)
                            }
                        }
                    }
                    LanSyncVaultPayload(pins, blocked, offsets)
                }
            }.getOrNull()
        }
}
