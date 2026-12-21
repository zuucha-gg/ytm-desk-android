package app.ytmdesk.android.connect

import android.os.SystemClock
import app.ytmdesk.android.core.readLimited
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.*
import okio.ByteString
import okio.ByteString.Companion.toByteString
import java.io.ByteArrayOutputStream
import java.net.URI
import java.util.Base64
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong
import java.util.zip.GZIPInputStream

data class LtTrackInfo(
    val id: String,
    val title: String,
    val artist: String = "",
    val album: String = "",
    val durationMs: Long = 0L,
    val thumbnail: String = "",
    val suggestedBy: String = "",
)

data class LtUserInfo(
    val userId: String,
    val username: String,
    val isHost: Boolean = false,
    val isConnected: Boolean = true,
)

data class LtPendingJoin(val userId: String, val username: String)

data class LtPendingSuggestion(
    val suggestionId: String,
    val fromUserId: String,
    val fromUsername: String,
    val track: LtTrackInfo,
)

enum class LtRole { NONE, HOST, GUEST }

data class ListenTogetherState(
    val connecting: Boolean = false,
    val connected: Boolean = false,
    val role: LtRole = LtRole.NONE,
    val roomCode: String = "",
    val inviteCode: String = "",
    val serverUrl: String = ListenTogetherProtocol.DEFAULT_RELAY_URL,
    val userId: String = "",
    val hostId: String = "",
    val users: List<LtUserInfo> = emptyList(),
    val pendingJoins: List<LtPendingJoin> = emptyList(),
    val pendingSuggestions: List<LtPendingSuggestion> = emptyList(),
    val currentTrack: LtTrackInfo? = null,
    val queue: List<LtTrackInfo> = emptyList(),
    val isPlaying: Boolean = false,
    val positionMs: Long = 0L,
    val volume: Float = 1f,
    val revision: Long = 0L,
    val autoApprove: Boolean = true,
    val syncVolume: Boolean = false,
    val waitingApproval: Boolean = false,
    val error: String = "",
    val statusMessage: String = "",
)

data class LtSyncCommand(
    val action: String,
    val trackId: String,
    val trackInfo: LtTrackInfo?,
    val isPlaying: Boolean,
    val positionMs: Long,
    val volume: Float,
)

/**
 * Pure JVM Proto3 encoder/decoder + self-contained invite-code codec matching `listentogether.proto`.
 */
object ListenTogetherProtocol {
    const val DEFAULT_RELAY_URL = "wss://metroserverx.meowery.eu/ws"

    class Writer {
        private val out = ByteArrayOutputStream()
        private fun writeVarint(v: Long) {
            var u = v
            while (true) {
                if ((u and 0x7FL.inv()) == 0L) {
                    out.write(u.toInt())
                    return
                }
                out.write(((u and 0x7FL) or 0x80L).toInt())
                u = u ushr 7
            }
        }
        private fun writeTag(field: Int, wireType: Int) = writeVarint(((field.toLong() shl 3) or wireType.toLong()))
        fun string(field: Int, value: String?) {
            if (value.isNullOrEmpty()) return
            val bytes = value.toByteArray(Charsets.UTF_8)
            bytes(field, bytes)
        }
        fun bytes(field: Int, value: ByteArray?) {
            if (value == null || value.isEmpty()) return
            writeTag(field, 2)
            writeVarint(value.size.toLong())
            out.write(value)
        }
        fun bool(field: Int, value: Boolean) {
            if (!value) return
            writeTag(field, 0)
            writeVarint(1L)
        }
        fun int64(field: Int, value: Long) {
            if (value == 0L) return
            writeTag(field, 0)
            writeVarint(value)
        }
        fun float(field: Int, value: Float) {
            if (value == 0f) return
            writeTag(field, 5)
            val bits = java.lang.Float.floatToIntBits(value)
            out.write(bits and 0xFF)
            out.write((bits ushr 8) and 0xFF)
            out.write((bits ushr 16) and 0xFF)
            out.write((bits ushr 24) and 0xFF)
        }
        fun message(field: Int, value: ByteArray?) = bytes(field, value)
        fun toByteArray(): ByteArray = out.toByteArray()
    }

    class Reader(private val data: ByteArray) {
        private var pos = 0
        private fun readVarint(): Long {
            var res = 0L
            var shift = 0
            while (pos < data.size) {
                val b = data[pos++].toInt() and 0xFF
                res = res or ((b and 0x7F).toLong() shl shift)
                if ((b and 0x80) == 0) return res
                shift += 7
            }
            error("Truncated varint")
        }
        fun readFields(onField: (field: Int, wireType: Int, varint: Long, bytes: ByteArray?, floatVal: Float) -> Unit) {
            while (pos < data.size) {
                val tag = readVarint().toInt()
                val field = tag ushr 3
                val wireType = tag and 7
                when (wireType) {
                    0 -> onField(field, wireType, readVarint(), null, 0f)
                    1 -> { pos += 8 }
                    2 -> {
                        val len = readVarint().toInt().coerceAtLeast(0)
                        val slice = data.copyOfRange(pos, (pos + len).coerceAtMost(data.size))
                        pos += len
                        onField(field, wireType, 0L, slice, 0f)
                    }
                    5 -> {
                        if (pos + 4 > data.size) break
                        val bits = (data[pos].toInt() and 0xFF) or
                            ((data[pos + 1].toInt() and 0xFF) shl 8) or
                            ((data[pos + 2].toInt() and 0xFF) shl 16) or
                            ((data[pos + 3].toInt() and 0xFF) shl 24)
                        pos += 4
                        onField(field, wireType, 0L, null, java.lang.Float.intBitsToFloat(bits))
                    }
                    else -> error("Unsupported wireType $wireType")
                }
            }
        }
    }

    fun encodeEnvelope(type: String, payload: ByteArray = ByteArray(0)): ByteArray =
        Writer().apply {
            string(1, type)
            bytes(2, payload)
        }.toByteArray()

    fun decodeEnvelope(raw: ByteArray): Pair<String, ByteArray> {
        var type = ""
        var payload = ByteArray(0)
        var compressed = false
        Reader(raw).readFields { f, _, v, b, _ ->
            when (f) {
                1 -> type = b?.toString(Charsets.UTF_8).orEmpty()
                2 -> payload = b ?: ByteArray(0)
                3 -> compressed = v != 0L
            }
        }
        if (compressed && payload.isNotEmpty()) {
            payload = GZIPInputStream(payload.inputStream()).use { it.readLimited(4 * 1024 * 1024) }
        }
        return type to payload
    }

    fun encodeTrack(track: LtTrackInfo): ByteArray =
        Writer().apply {
            string(1, track.id)
            string(2, track.title)
            string(3, track.artist)
            string(4, track.album)
            int64(5, track.durationMs)
            string(6, track.thumbnail)
            string(7, track.suggestedBy)
        }.toByteArray()

    fun decodeTrack(bytes: ByteArray): LtTrackInfo {
        var id = ""; var title = ""; var artist = ""; var album = ""
        var dur = 0L; var thumb = ""; var sug = ""
        Reader(bytes).readFields { f, _, v, b, _ ->
            when (f) {
                1 -> id = b?.toString(Charsets.UTF_8).orEmpty()
                2 -> title = b?.toString(Charsets.UTF_8).orEmpty()
                3 -> artist = b?.toString(Charsets.UTF_8).orEmpty()
                4 -> album = b?.toString(Charsets.UTF_8).orEmpty()
                5 -> dur = v
                6 -> thumb = b?.toString(Charsets.UTF_8).orEmpty()
                7 -> sug = b?.toString(Charsets.UTF_8).orEmpty()
            }
        }
        return LtTrackInfo(id, title, artist, album, dur, thumb, sug)
    }

    fun decodeUser(bytes: ByteArray): LtUserInfo {
        var uid = ""; var name = ""; var isHost = false; var connected = true
        Reader(bytes).readFields { f, _, v, b, _ ->
            when (f) {
                1 -> uid = b?.toString(Charsets.UTF_8).orEmpty()
                2 -> name = b?.toString(Charsets.UTF_8).orEmpty()
                3 -> isHost = v != 0L
                4 -> connected = v != 0L
            }
        }
        return LtUserInfo(uid, name, isHost, connected)
    }

    data class DecodedRoomState(
        val roomCode: String = "",
        val hostId: String = "",
        val users: List<LtUserInfo> = emptyList(),
        val currentTrack: LtTrackInfo? = null,
        val isPlaying: Boolean = false,
        val positionMs: Long = 0L,
        val lastUpdateMs: Long = 0L,
        val volume: Float = 1f,
        val queue: List<LtTrackInfo> = emptyList(),
        val revision: Long = 0L,
    )

    fun decodeRoomState(bytes: ByteArray): DecodedRoomState {
        var roomCode = ""; var hostId = ""; val users = ArrayList<LtUserInfo>()
        var track: LtTrackInfo? = null; var playing = false; var pos = 0L
        var lastUpd = 0L; var vol = 1f; val q = ArrayList<LtTrackInfo>(); var rev = 0L
        Reader(bytes).readFields { f, wt, v, b, fv ->
            when (f) {
                1 -> roomCode = b?.toString(Charsets.UTF_8).orEmpty()
                2 -> hostId = b?.toString(Charsets.UTF_8).orEmpty()
                3 -> if (b != null) users.add(decodeUser(b))
                4 -> if (b != null) track = decodeTrack(b)
                5 -> playing = v != 0L
                6 -> pos = v
                7 -> lastUpd = v
                8 -> if (wt == 5) vol = fv
                9 -> if (b != null) q.add(decodeTrack(b))
                10 -> rev = v
            }
        }
        return DecodedRoomState(roomCode, hostId, users, track, playing, pos, lastUpd, vol, q, rev)
    }

    fun normalizeRelayUrl(url: String?): String {
        val raw = url?.trim().takeUnless { it.isNullOrEmpty() } ?: DEFAULT_RELAY_URL
        val uri = URI(raw)
        require(uri.scheme == "wss" || uri.scheme == "ws") { "仅支持 ws:// 或 wss:// 同步服务器" }
        return uri.toString()
    }

    fun encodeInvite(serverUrl: String, roomCode: String): String {
        val cleanRoom = roomCode.trim().uppercase()
        if (cleanRoom.isEmpty()) return ""
        val normalized = normalizeRelayUrl(serverUrl)
        if (normalized == DEFAULT_RELAY_URL) return cleanRoom
        val payload = buildJsonObject {
            put("v", 1)
            put("s", normalized)
            put("r", cleanRoom)
        }.toString().toByteArray(Charsets.UTF_8)
        val encoded = Base64.getUrlEncoder().withoutPadding().encodeToString(payload)
        return "YTM1:$encoded"
    }

    fun decodeInvite(input: String): Pair<String, String> {
        val raw = input.trim()
        require(raw.isNotEmpty()) { "请输入邀请码" }
        if (raw.startsWith("YTM1:")) {
            val jsonBytes = Base64.getUrlDecoder().decode(raw.removePrefix("YTM1:"))
            val obj = Json.parseToJsonElement(String(jsonBytes, Charsets.UTF_8)).jsonObject
            val server = normalizeRelayUrl(obj["s"]?.jsonPrimitive?.content.orEmpty())
            val room = obj["r"]?.jsonPrimitive?.content.orEmpty().trim().uppercase()
            require(room.matches(Regex("[A-Z0-9_-]{4,24}"))) { "邀请码内的房间代码无效" }
            return server to room
        }
        if (raw.startsWith("ws://", true) || raw.startsWith("wss://", true) ||
            raw.startsWith("http://", true) || raw.startsWith("https://", true)
        ) {
            val uri = URI(raw)
            val room = uri.query.orEmpty().split('&')
                .firstOrNull { it.startsWith("room=") }?.substringAfter("room=")?.trim()?.uppercase().orEmpty()
            require(room.matches(Regex("[A-Z0-9_-]{4,24}"))) { "链接中缺少有效的房间代码" }
            val wsProto = when (uri.scheme.lowercase()) {
                "https" -> "wss"
                "http" -> "ws"
                else -> uri.scheme.lowercase()
            }
            val portPart = if (uri.port > 0) ":${uri.port}" else ""
            val server = normalizeRelayUrl("$wsProto://${uri.host}$portPart${uri.rawPath ?: ""}")
            return server to room
        }
        val clean = raw.uppercase()
        require(clean.matches(Regex("[A-Z0-9_-]{4,24}"))) { "无法识别该邀请码，请确认完整复制" }
        return DEFAULT_RELAY_URL to clean
    }
}

class ListenTogetherController(private val scope: CoroutineScope) {
    private val mutable = MutableStateFlow(ListenTogetherState())
    val state = mutable.asStateFlow()

    private val syncMutable = MutableSharedFlow<LtSyncCommand>(extraBufferCapacity = 32)
    val syncCommands = syncMutable.asSharedFlow()

    private val hostSyncNeededMutable = MutableSharedFlow<Unit>(extraBufferCapacity = 8)
    val hostSyncNeeded = hostSyncNeededMutable.asSharedFlow()

    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(0, TimeUnit.SECONDS)
        .writeTimeout(15, TimeUnit.SECONDS)
        .pingInterval(20, TimeUnit.SECONDS)
        .build()

    @Volatile private var socket: WebSocket? = null
    private val connectionGeneration = AtomicLong(0L)
    private var pingJob: Job? = null
    private var reconnectJob: Job? = null
    private val pingSeq = AtomicLong(0L)
    @Volatile private var clockOffsetMs = 0L
    @Volatile private var pingSamples = 0
    @Volatile private var localUsername = ""
    @Volatile private var targetServerUrl = ListenTogetherProtocol.DEFAULT_RELAY_URL
    @Volatile private var sessionToken = ""
    @Volatile private var manualClose = false
    @Volatile private var reconnectAttempts = 0
    @Volatile private var lastServerActivityAt = 0L
    @Volatile private var pendingCreate: Boolean = false
    @Volatile private var pendingJoinRoom: String? = null
    @Volatile private var pendingReconnectToken: String? = null
    private val reconnectDelaysMs = longArrayOf(1000L, 2000L, 3000L, 5000L, 7000L, 10000L, 12000L, 15000L, 15000L, 15000L)

    fun createRoom(username: String, customServer: String? = null) {
        val name = username.trim().take(32)
        if (name.isEmpty()) {
            mutable.update { it.copy(error = "请输入您的昵称") }
            return
        }
        val server = try { ListenTogetherProtocol.normalizeRelayUrl(customServer) } catch (e: Exception) {
            mutable.update { it.copy(error = e.message ?: "服务器地址无效") }
            return
        }
        localUsername = name
        targetServerUrl = server
        sessionToken = ""
        reconnectAttempts = 0
        manualClose = false
        pendingCreate = true
        pendingJoinRoom = null
        pendingReconnectToken = null
        connectSocket(server, "正在创建共同收听房间…", waiting = false, isReconnect = false)
    }

    fun joinRoom(inviteCode: String, username: String) {
        val name = username.trim().take(32)
        if (name.isEmpty()) {
            mutable.update { it.copy(error = "请输入您的昵称") }
            return
        }
        val decoded = try { ListenTogetherProtocol.decodeInvite(inviteCode) } catch (e: Exception) {
            mutable.update { it.copy(error = e.message ?: "邀请码无效") }
            return
        }
        localUsername = name
        targetServerUrl = decoded.first
        sessionToken = ""
        reconnectAttempts = 0
        manualClose = false
        pendingCreate = false
        pendingJoinRoom = decoded.second
        pendingReconnectToken = null
        connectSocket(decoded.first, "正在连接并等待加入房间…", waiting = true, isReconnect = false)
    }

    fun leaveRoom() {
        manualClose = true
        sendRaw("leave_room", ByteArray(0))
        closeInternal(clearError = true)
    }

    fun setAutoApprove(enabled: Boolean) {
        mutable.update { it.copy(autoApprove = enabled) }
    }

    fun setSyncVolume(enabled: Boolean) {
        mutable.update { it.copy(syncVolume = enabled) }
    }

    fun approveJoin(userId: String) {
        sendRaw("approve_join", ListenTogetherProtocol.Writer().apply { string(1, userId) }.toByteArray())
        mutable.update { st -> st.copy(pendingJoins = st.pendingJoins.filterNot { it.userId == userId }) }
    }

    fun rejectJoin(userId: String, reason: String = "主持人未批准加入") {
        sendRaw("reject_join", ListenTogetherProtocol.Writer().apply { string(1, userId); string(2, reason) }.toByteArray())
        mutable.update { st -> st.copy(pendingJoins = st.pendingJoins.filterNot { it.userId == userId }) }
    }

    fun kickUser(userId: String) {
        sendRaw("kick_user", ListenTogetherProtocol.Writer().apply { string(1, userId); string(2, "已被主持人移出房间") }.toByteArray())
    }

    fun transferHost(newHostId: String) {
        sendRaw("transfer_host", ListenTogetherProtocol.Writer().apply { string(1, newHostId) }.toByteArray())
    }

    fun suggestTrack(track: LtTrackInfo) {
        if (mutable.value.role != LtRole.GUEST) return
        val w = ListenTogetherProtocol.Writer().apply { message(1, ListenTogetherProtocol.encodeTrack(track)) }
        sendRaw("suggest_track", w.toByteArray())
        mutable.update { it.copy(statusMessage = "已向主持人推荐「${track.title}」") }
    }

    fun approveSuggestion(suggestionId: String): LtTrackInfo? {
        val found = mutable.value.pendingSuggestions.firstOrNull { it.suggestionId == suggestionId }?.track
        sendRaw("approve_suggestion", ListenTogetherProtocol.Writer().apply { string(1, suggestionId) }.toByteArray())
        mutable.update { st -> st.copy(pendingSuggestions = st.pendingSuggestions.filterNot { it.suggestionId == suggestionId }) }
        return found
    }

    fun rejectSuggestion(suggestionId: String) {
        sendRaw("reject_suggestion", ListenTogetherProtocol.Writer().apply { string(1, suggestionId); string(2, "已忽略") }.toByteArray())
        mutable.update { st -> st.copy(pendingSuggestions = st.pendingSuggestions.filterNot { it.suggestionId == suggestionId }) }
    }

    fun requestSync() {
        if (mutable.value.role == LtRole.HOST) {
            hostSyncNeededMutable.tryEmit(Unit)
        } else if (mutable.value.role == LtRole.GUEST) {
            sendRaw("request_sync", ByteArray(0))
        }
    }

    fun sendBufferReady(trackId: String) {
        if (mutable.value.role == LtRole.GUEST && trackId.isNotBlank()) {
            sendRaw("buffer_ready", ListenTogetherProtocol.Writer().apply { string(1, trackId) }.toByteArray())
        }
    }

    fun sendPlaybackAction(
        action: String,
        trackId: String? = null,
        positionMs: Long? = null,
        trackInfo: LtTrackInfo? = null,
        queue: List<LtTrackInfo>? = null,
        volume: Float? = null,
    ) {
        if (mutable.value.role != LtRole.HOST) return
        val w = ListenTogetherProtocol.Writer().apply {
            string(1, action)
            string(2, trackId)
            if (positionMs != null) int64(3, positionMs)
            if (trackInfo != null) message(4, ListenTogetherProtocol.encodeTrack(trackInfo))
            queue?.take(50)?.forEach { item -> message(6, ListenTogetherProtocol.encodeTrack(item)) }
            if (volume != null) float(8, volume)
            if (action in setOf("play", "pause", "seek", "change_track")) int64(11, serverNow())
        }
        sendRaw("playback_action", w.toByteArray())
        mutable.update {
            it.copy(
                currentTrack = trackInfo ?: it.currentTrack,
                isPlaying = when (action) {
                    "play", "change_track" -> true
                    "pause" -> false
                    else -> it.isPlaying
                },
                positionMs = positionMs ?: it.positionMs,
                volume = volume ?: it.volume,
            )
        }
    }

    private fun serverNow() = System.currentTimeMillis() + clockOffsetMs

    private fun estimatePos(pos: Long, effectiveAtServerTime: Long, playing: Boolean): Long {
        if (!playing || effectiveAtServerTime <= 0L) return pos.coerceAtLeast(0L)
        val delta = (serverNow() - effectiveAtServerTime).coerceAtLeast(0L)
        return (pos + delta).coerceAtLeast(0L)
    }

    private fun closeSocketOnly() {
        connectionGeneration.incrementAndGet()
        pingJob?.cancel()
        pingJob = null
        val prev = socket
        socket = null
        prev?.close(1000, "Reconnect")
    }

    private fun scheduleReconnect(reason: String) {
        val token = sessionToken
        if (manualClose || token.isBlank() || mutable.value.role == LtRole.NONE) {
            closeInternal(clearError = false, errorMsg = reason.ifBlank { "与共同收听服务器的连接已断开" })
            return
        }
        if (reconnectAttempts >= reconnectDelaysMs.size) {
            closeInternal(clearError = false, errorMsg = reason.ifBlank { "多次自动重连失败，已离开房间" })
            return
        }
        val delayMs = reconnectDelaysMs[reconnectAttempts]
        reconnectAttempts++
        val attempt = reconnectAttempts
        mutable.update {
            it.copy(
                connecting = true,
                connected = false,
                error = "",
                statusMessage = "连接波动，正在自动重连 ($attempt/${reconnectDelaysMs.size})…",
            )
        }
        reconnectJob?.cancel()
        reconnectJob = scope.launch(Dispatchers.IO) {
            delay(delayMs)
            if (manualClose || sessionToken.isBlank()) return@launch
            pendingCreate = false
            pendingJoinRoom = null
            pendingReconnectToken = sessionToken
            connectSocket(
                targetServerUrl,
                "连接波动，正在自动重连 ($attempt/${reconnectDelaysMs.size})…",
                waiting = false,
                isReconnect = true,
            )
        }
    }

    private fun connectSocket(url: String, statusMsg: String, waiting: Boolean, isReconnect: Boolean) {
        reconnectJob?.cancel()
        reconnectJob = null
        if (isReconnect) {
            closeSocketOnly()
        } else {
            closeInternal(clearError = true)
        }
        manualClose = false
        lastServerActivityAt = System.currentTimeMillis()
        mutable.update {
            it.copy(
                connecting = true,
                connected = false,
                serverUrl = url,
                waitingApproval = waiting,
                statusMessage = statusMsg,
                error = "",
            )
        }
        val gen = connectionGeneration.incrementAndGet()
        val req = Request.Builder().url(url).build()
        val ws = client.newWebSocket(req, object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                if (connectionGeneration.get() != gen) {
                    webSocket.close(1000, "Stale")
                    return
                }
                socket = webSocket
                lastServerActivityAt = System.currentTimeMillis()
                mutable.update { it.copy(connecting = false, connected = true) }
                startPing(webSocket)
                val reconnectToken = pendingReconnectToken
                val joinCode = pendingJoinRoom
                when {
                    reconnectToken != null -> {
                        pendingReconnectToken = null
                        sendRaw("reconnect", ListenTogetherProtocol.Writer().apply { string(1, reconnectToken) }.toByteArray())
                    }
                    pendingCreate -> {
                        pendingCreate = false
                        sendRaw("create_room", ListenTogetherProtocol.Writer().apply { string(1, localUsername) }.toByteArray())
                    }
                    joinCode != null -> {
                        pendingJoinRoom = null
                        sendRaw("join_room", ListenTogetherProtocol.Writer().apply { string(1, joinCode); string(2, localUsername) }.toByteArray())
                    }
                }
            }

            override fun onMessage(webSocket: WebSocket, bytes: ByteString) {
                if (connectionGeneration.get() != gen) return
                lastServerActivityAt = System.currentTimeMillis()
                handleMessage(bytes.toByteArray())
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                if (connectionGeneration.get() != gen) return
                pingJob?.cancel()
                pingJob = null
                if (socket === webSocket) socket = null
                if (!manualClose && sessionToken.isNotBlank() && mutable.value.role != LtRole.NONE) {
                    scheduleReconnect("与共同收听服务器的连接已断开")
                } else {
                    closeInternal(clearError = false, errorMsg = if (mutable.value.role != LtRole.NONE) "与共同收听服务器的连接已断开" else "")
                }
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                if (connectionGeneration.get() != gen) return
                pingJob?.cancel()
                pingJob = null
                if (socket === webSocket) socket = null
                if (!manualClose && sessionToken.isNotBlank() && mutable.value.role != LtRole.NONE) {
                    scheduleReconnect(t.message ?: "网络连接中断")
                } else {
                    closeInternal(clearError = false, errorMsg = t.message ?: "无法连接到同步服务器")
                }
            }
        })
        if (connectionGeneration.get() == gen) {
            socket = ws
        } else {
            ws.close(1000, "Stale")
        }
    }

    private fun startPing(boundSocket: WebSocket) {
        pingJob?.cancel()
        pingJob = scope.launch(Dispatchers.IO) {
            while (isActive && socket === boundSocket) {
                val now = System.currentTimeMillis()
                if (lastServerActivityAt > 0L && now - lastServerActivityAt > 45_000L) {
                    boundSocket.cancel()
                    return@launch
                }
                val w = ListenTogetherProtocol.Writer().apply {
                    int64(1, now)
                    int64(2, pingSeq.incrementAndGet())
                }
                sendRaw("ping", w.toByteArray())
                delay(15_000L)
            }
        }
    }

    private fun sendRaw(type: String, payload: ByteArray) {
        val bytes = ListenTogetherProtocol.encodeEnvelope(type, payload)
        socket?.send(bytes.toByteString())
    }

    private fun closeInternal(clearError: Boolean, errorMsg: String = "") {
        connectionGeneration.incrementAndGet()
        reconnectJob?.cancel()
        reconnectJob = null
        pingJob?.cancel()
        pingJob = null
        val prev = socket
        socket = null
        prev?.close(1000, "Leave")
        sessionToken = ""
        reconnectAttempts = 0
        clockOffsetMs = 0L
        pingSamples = 0
        mutable.update { prevState ->
            ListenTogetherState(
                autoApprove = prevState.autoApprove,
                syncVolume = prevState.syncVolume,
                error = if (clearError) "" else errorMsg,
            )
        }
    }

    private fun handleMessage(raw: ByteArray) {
        runCatching {
            handleMessageUnsafe(raw)
        }.onFailure { err ->
            android.util.Log.w("ListenTogether", "Ignoring malformed WS message: ${err.message}")
        }
    }

    private fun handleMessageUnsafe(raw: ByteArray) {
        val (type, payload) = runCatching { ListenTogetherProtocol.decodeEnvelope(raw) }.getOrNull() ?: return
        val r = ListenTogetherProtocol.Reader(payload)
        when (type) {
            "pong" -> {
                var c = 0L; var sr = 0L; var ss = 0L
                r.readFields { f, _, v, _, _ ->
                    when (f) { 1 -> c = v; 2 -> sr = v; 3 -> ss = v }
                }
                val now = System.currentTimeMillis()
                val rtt = now - c
                if (c > 0 && ss > 0 && rtt in 0..10_000) {
                    val sample = ((sr + ss) / 2L) - (c + rtt / 2L)
                    clockOffsetMs = if (pingSamples == 0) sample else ((clockOffsetMs * 0.65) + (sample * 0.35)).toLong()
                    pingSamples++
                }
            }
            "room_created" -> {
                var room = ""; var uid = ""; var token = ""
                r.readFields { f, _, _, b, _ ->
                    when (f) {
                        1 -> room = b?.toString(Charsets.UTF_8).orEmpty()
                        2 -> uid = b?.toString(Charsets.UTF_8).orEmpty()
                        3 -> token = b?.toString(Charsets.UTF_8).orEmpty()
                    }
                }
                if (token.isNotBlank()) sessionToken = token
                reconnectAttempts = 0
                val invite = ListenTogetherProtocol.encodeInvite(targetServerUrl, room)
                mutable.update {
                    it.copy(
                        connecting = false,
                        connected = true,
                        role = LtRole.HOST,
                        roomCode = room,
                        inviteCode = invite,
                        userId = uid,
                        hostId = uid,
                        users = listOf(LtUserInfo(uid, localUsername, isHost = true, isConnected = true)),
                        waitingApproval = false,
                        error = "",
                        statusMessage = "房间已创建，复制邀请码分享给好友即可",
                    )
                }
                hostSyncNeededMutable.tryEmit(Unit)
            }
            "join_request" -> {
                var uid = ""; var uname = ""
                r.readFields { f, _, _, b, _ ->
                    when (f) {
                        1 -> uid = b?.toString(Charsets.UTF_8).orEmpty()
                        2 -> uname = b?.toString(Charsets.UTF_8).orEmpty()
                    }
                }
                if (mutable.value.autoApprove && mutable.value.role == LtRole.HOST) {
                    approveJoin(uid)
                } else {
                    mutable.update { st ->
                        st.copy(pendingJoins = st.pendingJoins.filterNot { it.userId == uid } + LtPendingJoin(uid, uname))
                    }
                }
            }
            "join_approved" -> {
                var room = ""; var uid = ""; var token = ""; var roomSt: ListenTogetherProtocol.DecodedRoomState? = null
                r.readFields { f, _, _, b, _ ->
                    when (f) {
                        1 -> room = b?.toString(Charsets.UTF_8).orEmpty()
                        2 -> uid = b?.toString(Charsets.UTF_8).orEmpty()
                        3 -> token = b?.toString(Charsets.UTF_8).orEmpty()
                        4 -> if (b != null) roomSt = ListenTogetherProtocol.decodeRoomState(b)
                    }
                }
                if (token.isNotBlank()) sessionToken = token
                reconnectAttempts = 0
                val rs = roomSt
                val invite = ListenTogetherProtocol.encodeInvite(targetServerUrl, room)
                val posMs = if (rs != null) estimatePos(rs.positionMs, rs.lastUpdateMs, rs.isPlaying) else 0L
                mutable.update {
                    it.copy(
                        connecting = false,
                        connected = true,
                        role = LtRole.GUEST,
                        roomCode = room,
                        inviteCode = invite,
                        userId = uid,
                        hostId = rs?.hostId.orEmpty(),
                        users = rs?.users.orEmpty(),
                        currentTrack = rs?.currentTrack,
                        queue = rs?.queue.orEmpty(),
                        isPlaying = rs?.isPlaying == true,
                        positionMs = posMs,
                        volume = rs?.volume ?: 1f,
                        revision = rs?.revision ?: 0L,
                        waitingApproval = false,
                        error = "",
                        statusMessage = "已加入共同收听房间",
                    )
                }
                if (rs?.currentTrack != null) {
                    syncMutable.tryEmit(LtSyncCommand("state", rs.currentTrack.id, rs.currentTrack, rs.isPlaying, posMs, rs.volume))
                }
            }
            "reconnected" -> {
                var room = ""; var uid = ""; var roomSt: ListenTogetherProtocol.DecodedRoomState? = null; var isHost = false
                r.readFields { f, _, v, b, _ ->
                    when (f) {
                        1 -> room = b?.toString(Charsets.UTF_8).orEmpty()
                        2 -> uid = b?.toString(Charsets.UTF_8).orEmpty()
                        3 -> if (b != null) roomSt = ListenTogetherProtocol.decodeRoomState(b)
                        4 -> isHost = v != 0L
                    }
                }
                reconnectAttempts = 0
                val rs = roomSt
                val prev = mutable.value
                val finalRoom = room.ifBlank { prev.roomCode }
                val finalUid = uid.ifBlank { prev.userId }
                val nextRole = if (isHost || rs?.hostId == finalUid) LtRole.HOST else LtRole.GUEST
                val invite = ListenTogetherProtocol.encodeInvite(targetServerUrl, finalRoom)
                val posMs = if (rs != null) estimatePos(rs.positionMs, rs.lastUpdateMs, rs.isPlaying) else prev.positionMs
                mutable.update {
                    it.copy(
                        connecting = false,
                        connected = true,
                        role = nextRole,
                        roomCode = finalRoom,
                        inviteCode = invite,
                        userId = finalUid,
                        hostId = rs?.hostId ?: it.hostId,
                        users = rs?.users ?: it.users,
                        currentTrack = rs?.currentTrack ?: it.currentTrack,
                        queue = rs?.queue?.takeIf { q -> q.isNotEmpty() } ?: it.queue,
                        isPlaying = rs?.isPlaying ?: it.isPlaying,
                        positionMs = posMs,
                        volume = rs?.volume ?: it.volume,
                        revision = rs?.revision ?: it.revision,
                        waitingApproval = false,
                        error = "",
                        statusMessage = "网络恢复，已自动重连回房间",
                    )
                }
                if (nextRole == LtRole.HOST) {
                    hostSyncNeededMutable.tryEmit(Unit)
                } else if (rs?.currentTrack != null) {
                    syncMutable.tryEmit(LtSyncCommand("state", rs.currentTrack.id, rs.currentTrack, rs.isPlaying, posMs, rs.volume))
                }
            }
            "join_rejected" -> {
                var reason = ""
                r.readFields { f, _, _, b, _ -> if (f == 1) reason = b?.toString(Charsets.UTF_8).orEmpty() }
                manualClose = true
                closeInternal(clearError = false, errorMsg = reason.ifBlank { "主持人未批准您的加入申请" })
            }
            "user_joined" -> {
                var uid = ""; var uname = ""
                r.readFields { f, _, _, b, _ ->
                    when (f) {
                        1 -> uid = b?.toString(Charsets.UTF_8).orEmpty()
                        2 -> uname = b?.toString(Charsets.UTF_8).orEmpty()
                    }
                }
                mutable.update { st ->
                    val nextUsers = if (st.users.any { it.userId == uid }) st.users else st.users + LtUserInfo(uid, uname, uid == st.hostId, true)
                    st.copy(users = nextUsers, pendingJoins = st.pendingJoins.filterNot { it.userId == uid })
                }
                if (mutable.value.role == LtRole.HOST) hostSyncNeededMutable.tryEmit(Unit)
            }
            "user_left" -> {
                var uid = ""
                r.readFields { f, _, _, b, _ -> if (f == 1) uid = b?.toString(Charsets.UTF_8).orEmpty() }
                mutable.update { st ->
                    st.copy(
                        users = st.users.filterNot { it.userId == uid },
                        pendingJoins = st.pendingJoins.filterNot { it.userId == uid },
                    )
                }
            }
            "user_reconnected", "user_disconnected" -> {
                var uid = ""
                r.readFields { f, _, _, b, _ -> if (f == 1) uid = b?.toString(Charsets.UTF_8).orEmpty() }
                val online = type == "user_reconnected"
                mutable.update { st -> st.copy(users = st.users.map { if (it.userId == uid) it.copy(isConnected = online) else it }) }
            }
            "host_changed" -> {
                var newHost = ""
                r.readFields { f, _, _, b, _ -> if (f == 1) newHost = b?.toString(Charsets.UTF_8).orEmpty() }
                mutable.update { st ->
                    val nextRole = if (newHost == st.userId) LtRole.HOST else LtRole.GUEST
                    st.copy(
                        hostId = newHost,
                        role = nextRole,
                        users = st.users.map { it.copy(isHost = it.userId == newHost) },
                        statusMessage = if (nextRole == LtRole.HOST) "您已成为主持人" else "主持人已变更",
                    )
                }
            }
            "kicked" -> {
                var reason = ""
                r.readFields { f, _, _, b, _ -> if (f == 1) reason = b?.toString(Charsets.UTF_8).orEmpty() }
                manualClose = true
                closeInternal(clearError = false, errorMsg = reason.ifBlank { "您已被移出房间" })
            }
            "error" -> {
                var code = ""; var message = ""
                r.readFields { f, _, _, b, _ ->
                    when (f) {
                        1 -> code = b?.toString(Charsets.UTF_8).orEmpty()
                        2 -> message = b?.toString(Charsets.UTF_8).orEmpty()
                    }
                }
                val fatal = code.contains("SESSION", ignoreCase = true) || code.contains("ROOM_NOT_FOUND", ignoreCase = true) ||
                    message.contains("session", ignoreCase = true) || message.contains("expired", ignoreCase = true)
                if (fatal && reconnectAttempts > 0) {
                    manualClose = true
                    closeInternal(clearError = false, errorMsg = message.ifBlank { "原房间已过期或已关闭，请重新创建或加入" })
                    return
                }
                mutable.update { it.copy(error = message.ifBlank { "同步发生错误" }, waitingApproval = false) }
            }
            "sync_playback" -> {
                var action = ""; var tid = ""; var pos = 0L; var info: LtTrackInfo? = null
                val q = ArrayList<LtTrackInfo>()
                var vol = mutable.value.volume; var serverTime = 0L; var rev = 0L; var captured = 0L
                r.readFields { f, wt, v, b, fv ->
                    when (f) {
                        1 -> action = b?.toString(Charsets.UTF_8).orEmpty()
                        2 -> tid = b?.toString(Charsets.UTF_8).orEmpty()
                        3 -> pos = v
                        4 -> if (b != null) info = ListenTogetherProtocol.decodeTrack(b)
                        6 -> if (b != null) q.add(ListenTogetherProtocol.decodeTrack(b))
                        8 -> if (wt == 5) vol = fv
                        9 -> serverTime = v
                        10 -> rev = v
                        11 -> captured = v
                    }
                }
                val st = mutable.value
                if (rev > 0 && rev < st.revision) return
                val nextPlaying = when (action) {
                    "pause" -> false
                    "play", "change_track", "skip_next", "skip_prev" -> true
                    else -> st.isPlaying
                }
                val effTime = if (captured > 0) captured else serverTime
                val posMs = estimatePos(pos, effTime, nextPlaying)
                val effTrack = info?.takeIf { it.id.isNotBlank() } ?: st.currentTrack
                mutable.update {
                    it.copy(
                        revision = if (rev > 0) rev else it.revision,
                        currentTrack = effTrack,
                        queue = if (q.isNotEmpty()) q else it.queue,
                        isPlaying = nextPlaying,
                        positionMs = posMs,
                        volume = if (action == "set_volume") vol else it.volume,
                    )
                }
                if (mutable.value.role == LtRole.GUEST) {
                    val effectiveId = tid.ifBlank { effTrack?.id.orEmpty() }
                    syncMutable.tryEmit(LtSyncCommand(action, effectiveId, effTrack, nextPlaying, posMs, vol))
                }
            }
            "sync_state" -> {
                var info: LtTrackInfo? = null; var playing = false; var pos = 0L
                val q = ArrayList<LtTrackInfo>()
                var lastUpd = 0L; var vol = mutable.value.volume; var rev = 0L
                r.readFields { f, wt, v, b, fv ->
                    when (f) {
                        1 -> if (b != null) info = ListenTogetherProtocol.decodeTrack(b)
                        2 -> playing = v != 0L
                        3 -> pos = v
                        4 -> lastUpd = v
                        5 -> if (b != null) q.add(ListenTogetherProtocol.decodeTrack(b))
                        6 -> if (wt == 5) vol = fv
                        7 -> rev = v
                    }
                }
                val st = mutable.value
                if (rev > 0 && rev < st.revision) return
                val posMs = estimatePos(pos, lastUpd, playing)
                val effTrack = info?.takeIf { it.id.isNotBlank() } ?: st.currentTrack
                mutable.update {
                    it.copy(
                        revision = if (rev > 0) rev else it.revision,
                        currentTrack = effTrack,
                        queue = if (q.isNotEmpty()) q else it.queue,
                        isPlaying = playing,
                        positionMs = posMs,
                        volume = vol,
                    )
                }
                if (mutable.value.role == LtRole.GUEST && effTrack != null) {
                    syncMutable.tryEmit(LtSyncCommand("state", effTrack.id, effTrack, playing, posMs, vol))
                }
            }
            "buffer_wait" -> {
                var tid = ""
                r.readFields { f, _, _, b, _ -> if (f == 1) tid = b?.toString(Charsets.UTF_8).orEmpty() }
                if (tid.isNotBlank()) sendBufferReady(tid)
            }
            "suggestion_received" -> {
                var sid = ""; var uid = ""; var uname = ""; var track: LtTrackInfo? = null
                r.readFields { f, _, _, b, _ ->
                    when (f) {
                        1 -> sid = b?.toString(Charsets.UTF_8).orEmpty()
                        2 -> uid = b?.toString(Charsets.UTF_8).orEmpty()
                        3 -> uname = b?.toString(Charsets.UTF_8).orEmpty()
                        4 -> if (b != null) track = ListenTogetherProtocol.decodeTrack(b)
                    }
                }
                val t = track
                if (sid.isNotBlank() && t != null) {
                    mutable.update { st ->
                        st.copy(pendingSuggestions = st.pendingSuggestions.filterNot { it.suggestionId == sid } +
                            LtPendingSuggestion(sid, uid, uname, t))
                    }
                }
            }
            "suggestion_approved" -> {
                var sid = ""
                r.readFields { f, _, _, b, _ -> if (f == 1) sid = b?.toString(Charsets.UTF_8).orEmpty() }
                mutable.update { st -> st.copy(pendingSuggestions = st.pendingSuggestions.filterNot { it.suggestionId == sid }) }
            }
        }
    }
}
