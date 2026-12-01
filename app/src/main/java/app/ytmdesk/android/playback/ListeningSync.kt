package app.ytmdesk.android.playback

import android.content.Context
import android.os.SystemClock
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import app.ytmdesk.android.account.SessionStore
import app.ytmdesk.android.core.readLimited
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.security.MessageDigest

internal class ListeningSync(context: Context) {
    private val store = SessionStore(context)
    enum class Provider(val label: String) { ListenBrainz("ListenBrainz"), LastFm("Last.fm") }
    data class Status(val connected: Set<Provider> = emptySet(), val pending: Int = 0, val result: String = "")
    private data class Credentials(val key: String, val secret: String = "", val session: String = "")
    private data class Play(val id: String, val started: Long, var heard: Long = 0, var submitted: Boolean = false)
    private data class Sample(val position: Long, val time: Long)
    private data class Listen(val provider: Provider, val credentials: Credentials, val item: MediaItem, val started: Long, var retryAt: Long = 0)
    private var credentials = loadCredentials()
    private val mutable = MutableStateFlow(Status(credentials.keys.toSet()))
    val status = mutable.asStateFlow()
    private var authorization: Pair<Credentials, String>? = null
    private val queue = mutableListOf<Listen>()
    private var play: Play? = null
    private var sample: Sample? = null
    private var sender: Job? = null

    private fun loadCredentials(): Map<Provider, Credentials> {
        val json = store.getPrivate("listening") ?: return emptyMap()
        return Provider.entries.mapNotNull { provider ->
            val entry = json.optJSONObject(provider.name) ?: return@mapNotNull null
            provider to Credentials(entry.getString("key"), entry.optString("secret"), entry.optString("session"))
        }.toMap()
    }

    private suspend fun save(provider: Provider, value: Credentials?) {
        val next = credentials.toMutableMap()
        if (value == null) next.remove(provider) else next[provider] = value
        val payload = JSONObject()
        for ((id, fields) in next) payload.put(id.name, JSONObject().put("key", fields.key).put("secret", fields.secret).put("session", fields.session))
        withContext(Dispatchers.IO) { store.putPrivate("listening", payload) }
        credentials = next
        queue.removeAll { it.provider == provider }
        publish()
    }

    suspend fun connectListenBrainz(token: String) {
        val key = token.trim()
        require(key.matches(Regex("[A-Za-z0-9-]{10,128}")))
        val identity = withContext(Dispatchers.IO) { request("https://api.listenbrainz.org/1/validate-token", token = key) }
        check(identity.optBoolean("valid"))
        save(Provider.ListenBrainz, Credentials(key))
    }

    suspend fun authorizeLastFm(key: String, secret: String): String {
        val fields = Credentials(key.trim(), secret.trim())
        require(listOf(fields.key, fields.secret).all { it.matches(Regex("[a-fA-F0-9]{32}")) })
        val token = withContext(Dispatchers.IO) { lastFm(fields, "auth.getToken", emptyMap()).getString("token") }
        authorization = fields to token
        return "https://www.last.fm/api/auth/?api_key=${encode(fields.key)}&token=${encode(token)}"
    }

    suspend fun finishLastFm() {
        val pending = checkNotNull(authorization)
        val (fields, token) = pending
        val key = withContext(Dispatchers.IO) { lastFm(fields, "auth.getSession", mapOf("token" to token)).getJSONObject("session").getString("key") }
        check(authorization === pending && key.isNotBlank())
        save(Provider.LastFm, fields.copy(session = key))
        authorization = null
    }

    suspend fun disconnect(provider: Provider) {
        if (provider == Provider.LastFm) authorization = null
        save(provider, null)
    }

    fun newPlay() { play = null; sample = null }
    fun pause() { sample = null }

    fun update(scope: CoroutineScope, player: Player, item: MediaItem) {
        if (credentials.isEmpty()) return
        val duration = player.duration
        val title = item.mediaMetadata.title?.toString().orEmpty()
        val artist = item.mediaMetadata.artist?.toString().orEmpty()
        if (duration <= 30_000 || title.isBlank() || artist.isBlank()) {
            newPlay()
            return
        }
        val now = SystemClock.elapsedRealtime()
        val position = player.currentPosition
        val previous = sample
        sample = Sample(position, now)
        val current = play?.takeIf { it.id == item.mediaId } ?: Play(item.mediaId, System.currentTimeMillis() / 1000).also { play = it }
        if (previous != null) {
            val elapsed = now - previous.time
            val advance = position - previous.position
            if (elapsed in 1..2000 && advance in 1..(elapsed * 4 + 250)) current.heard += minOf(advance, elapsed)
        }
        if (!current.submitted && current.heard >= minOf(duration / 2, 240_000)) {
            current.submitted = true
            for ((provider, account) in credentials) {
                if (queue.size < 100) queue += Listen(provider, account, item, current.started)
            }
            publish()
        }
        flush(scope, now)
    }

    fun flush(scope: CoroutineScope, now: Long = SystemClock.elapsedRealtime()) {
        if (sender?.isActive == true) return
        val listen = queue.firstOrNull { it.retryAt <= now } ?: return
        sender = scope.launch {
            val done = withContext(Dispatchers.IO) { runCatching { submit(listen) }.isSuccess }
            if (done) queue.remove(listen) else listen.retryAt = SystemClock.elapsedRealtime() + 300_000
            if (credentials[listen.provider] == listen.credentials)
                publish(if (done) "${listen.provider.label} 已同步" else "${listen.provider.label} 提交失败，稍后重试")
        }
    }

    private fun publish(result: String = "") {
        mutable.value = Status(credentials.keys.toSet(), queue.size, result)
    }

    private fun submit(listen: Listen) {
        val title = listen.item.mediaMetadata.title.toString()
        val artist = listen.item.mediaMetadata.artist.toString()
        if (listen.provider == Provider.ListenBrainz) {
            val metadata = JSONObject().put("artist_name", artist).put("track_name", title)
                .put("additional_info", JSONObject().put("submission_client", "YTM Desk Next"))
            val entry = JSONObject().put("listened_at", listen.started).put("track_metadata", metadata)
            request("https://api.listenbrainz.org/1/submit-listens", JSONObject().put("listen_type", "single")
                .put("payload", JSONArray().put(entry)).toString(), "application/json", listen.credentials.key)
        } else {
            val response = lastFm(listen.credentials, "track.scrobble", mapOf("artist" to artist,
                "track" to title, "timestamp" to listen.started.toString(), "sk" to listen.credentials.session))
            check(response.getJSONObject("scrobbles").getJSONObject("@attr").optInt("accepted") == 1)
        }
    }

    private fun encode(value: String) = URLEncoder.encode(value, "UTF-8")

    private fun lastFm(account: Credentials, method: String, fields: Map<String, String>): JSONObject {
        val params = (fields + mapOf("method" to method, "api_key" to account.key)).toSortedMap()
        val unsigned = params.entries.joinToString("") { it.key + it.value } + account.secret
        val signature = MessageDigest.getInstance("MD5").digest(unsigned.toByteArray()).joinToString("") { "%02x".format(it.toInt() and 255) }
        val body = (params + mapOf("api_sig" to signature, "format" to "json")).entries.joinToString("&") { "${it.key}=${encode(it.value)}" }
        val endpoint = "https://ws.audioscrobbler.com/2.0/"
        val json = if (method.startsWith("auth.")) request("$endpoint?$body")
            else request(endpoint, body, "application/x-www-form-urlencoded")
        check(!json.has("error"))
        return json
    }

    private fun request(url: String, body: String? = null, mime: String? = null, token: String? = null): JSONObject {
        val connection = URL(url).openConnection() as HttpURLConnection
        try {
            connection.connectTimeout = 10_000
            connection.readTimeout = 12_000
            connection.instanceFollowRedirects = false
            token?.let { connection.setRequestProperty("Authorization", "Token $it") }
            if (body != null) {
                connection.requestMethod = "POST"
                connection.doOutput = true
                connection.setRequestProperty("Content-Type", "$mime; charset=utf-8")
                connection.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            }
            require(connection.responseCode in 200..299)
            return JSONObject(connection.inputStream.use { it.readLimited(65536).toString(Charsets.UTF_8) })
        } finally { connection.disconnect() }
    }
}
