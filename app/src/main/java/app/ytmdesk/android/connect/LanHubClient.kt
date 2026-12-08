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

internal data class SyncTrackInfo(
    val id: String,
    val title: String,
    val artist: String,
    val artwork: String,
)

internal data class LastPlaybackSync(
    val songId: String,
    val title: String,
    val artist: String,
    val artwork: String,
    val positionMs: Long,
    val durationMs: Long,
    val updatedAt: Long,
    val deviceName: String,
    val queue: List<SyncTrackInfo> = emptyList(),
)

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
    val queue: List<SyncTrackInfo> = emptyList(),
)

internal data class LanSyncVaultPayload(
    val pinnedIds: List<String>,
    val blockedArtists: List<String>,
    val lyricOffsets: Map<String, Double>,
    val lastPlayback: LastPlaybackSync? = null,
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
                val queue = parseSyncQueue(json.optJSONArray("queue"))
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
                    queue = queue,
                )
            }
        }.getOrNull()
    }

    private fun parseSyncQueue(arr: JSONArray?): List<SyncTrackInfo> = buildList {
        if (arr == null) return@buildList
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val id = o.optString("id")
            if (id.length == 11) {
                add(
                    SyncTrackInfo(
                        id = id,
                        title = o.optString("title"),
                        artist = o.optString("artist"),
                        artwork = o.optString("artwork"),
                    ),
                )
            }
        }
    }

    private fun parseLastPlayback(obj: JSONObject?): LastPlaybackSync? {
        if (obj == null) return null
        val songId = obj.optString("songId")
        if (songId.length != 11) return null
        return LastPlaybackSync(
            songId = songId,
            title = obj.optString("title"),
            artist = obj.optString("artist"),
            artwork = obj.optString("artwork"),
            positionMs = obj.optLong("positionMs", 0L).coerceAtLeast(0L),
            durationMs = obj.optLong("durationMs", 0L).coerceAtLeast(0L),
            updatedAt = obj.optLong("updatedAt", 0L),
            deviceName = obj.optString("deviceName"),
            queue = parseSyncQueue(obj.optJSONArray("queue")),
        )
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
                local.lastPlayback?.let { lp ->
                    val qArr = JSONArray()
                    lp.queue.take(100).forEach { t ->
                        qArr.put(
                            JSONObject()
                                .put("id", t.id)
                                .put("title", t.title)
                                .put("artist", t.artist)
                                .put("artwork", t.artwork),
                        )
                    }
                    payload.put(
                        "lastPlayback",
                        JSONObject()
                            .put("songId", lp.songId)
                            .put("title", lp.title)
                            .put("artist", lp.artist)
                            .put("artwork", lp.artwork)
                            .put("positionMs", lp.positionMs)
                            .put("durationMs", lp.durationMs)
                            .put("updatedAt", lp.updatedAt)
                            .put("deviceName", lp.deviceName)
                            .put("queue", qArr),
                    )
                }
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
                    val lp = parseLastPlayback(merged.optJSONObject("lastPlayback"))
                    LanSyncVaultPayload(pins, blocked, offsets, lp)
                }
            }.getOrNull()
        }
}
