package app.ytmdesk.android.connect

import android.content.Context
import android.os.Build
import app.ytmdesk.android.account.SessionStore
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.EOFException
import java.io.InputStream
import java.net.*
import java.security.*
import java.security.interfaces.ECPublicKey
import java.security.spec.ECGenParameterSpec
import java.security.spec.X509EncodedKeySpec
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong
import javax.crypto.Cipher
import javax.crypto.KeyAgreement
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

data class PendingPairConfirm(
    val requestId: Long,
    val peerName: String,
    val code: String,
)

data class ConnectHostState(
    val running: Boolean = false,
    val hostId: String = "",
    val pairingOpen: Boolean = false,
    val pairingRemainingSec: Int = 0,
    val pairedPeers: List<String> = emptyList(),
    val pendingConfirm: PendingPairConfirm? = null,
    val notice: String = "",
    val error: String = "",
)

interface ConnectServerHandler {
    suspend fun execute(action: String, id: String?, value: Long?, context: String?): JSONObject
}

/**
 * Pure JVM protocol core for the Connect v2 pairing & v1 AES-GCM command protocol so Android
 * devices can act as a discoverable, controllable Connect host for both phones and PCs.
 */
internal object ConnectServerProtocol {
    private val random = SecureRandom()
    fun bytes(size: Int) = ByteArray(size).also(random::nextBytes)
    fun ByteArray.hex() = joinToString("") { "%02x".format(it.toInt() and 255) }
    fun String.unhex(): ByteArray {
        require(length % 2 == 0 && matches(Regex("[0-9a-f]+")))
        return chunked(2).map { it.toInt(16).toByte() }.toByteArray()
    }
    fun sha256(data: ByteArray): ByteArray = MessageDigest.getInstance("SHA-256").digest(data)
    fun derive(secret: ByteArray, transcript: ByteArray, purpose: String): ByteArray =
        Mac.getInstance("HmacSHA256").run {
            init(SecretKeySpec(secret, "HmacSHA256"))
            update(purpose.toByteArray())
            doFinal(transcript)
        }

    fun isPrivateIpv4(address: InetAddress?): Boolean {
        if (address !is Inet4Address) return false
        val b = address.address
        val b0 = b[0].toInt() and 255
        val b1 = b[1].toInt() and 255
        return b0 == 10 || (b0 == 192 && b1 == 168) || (b0 == 172 && b1 in 16..31)
    }

    fun formatCode(derived: ByteArray): String {
        val raw = ((derived[0].toLong() and 255) shl 24) or
            ((derived[1].toLong() and 255) shl 16) or
            ((derived[2].toLong() and 255) shl 8) or
            (derived[3].toLong() and 255)
        return (raw % 1_000_000L).toString().padStart(6, '0')
    }

    fun encryptV1(keyBytes: ByteArray, payload: JSONObject, reqNonce: ByteArray): ByteArray {
        val nonce = bytes(12)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding").apply {
            init(Cipher.ENCRYPT_MODE, SecretKeySpec(keyBytes, "AES"), GCMParameterSpec(128, nonce))
            updateAAD(reqNonce)
        }
        return nonce + cipher.doFinal(payload.toString().toByteArray(Charsets.UTF_8))
    }

    fun decryptV1(keyBytes: ByteArray, packet: ByteArray): Pair<ByteArray, JSONObject> {
        require(packet.size >= 29)
        val nonce = packet.copyOfRange(0, 12)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding").apply {
            init(Cipher.DECRYPT_MODE, SecretKeySpec(keyBytes, "AES"), GCMParameterSpec(128, nonce))
            updateAAD("ytm-connect-v1".toByteArray())
        }
        val plain = cipher.doFinal(packet.copyOfRange(12, packet.size))
        return nonce to JSONObject(String(plain, Charsets.UTF_8))
    }
}

internal class ConnectServer(
    context: Context,
    private val scope: CoroutineScope,
    private val handler: ConnectServerHandler,
) {
    private val store = SessionStore(context)
    private val stateMutable = MutableStateFlow(ConnectHostState())
    val state = stateMutable.asStateFlow()

    private var hostId: String = ""
    private val peers = ConcurrentHashMap<String, PeerEntry>() // peerId -> entry
    private val seenNonces = ConcurrentHashMap<String, Long>()

    @Volatile private var pairingUntil = 0L
    @Volatile private var pendingSession: PendingSession? = null
    private val requestCounter = AtomicLong(1L)
    private var confirmDeferred: CompletableDeferred<Boolean>? = null

    private var httpServer: ServerSocket? = null
    private var udpSocket: DatagramSocket? = null
    private var httpJob: Job? = null
    private var udpJob: Job? = null
    private var timerJob: Job? = null

    data class PeerEntry(val id: String, val key: ByteArray, val name: String)
    private class PendingSession(
        val id: String,
        val address: String,
        val commitment: String,
        val keyPair: KeyPair,
        val until: Long,
        @Volatile var confirming: Boolean = false,
    )

    init {
        loadRecord()
    }

    fun currentHostId(): String = hostId

    @Synchronized
    private fun loadRecord() {
        val saved = store.getPrivate("connect.server.record")
        if (saved != null && saved.optString("id").matches(Regex("[0-9a-f]{32}"))) {
            hostId = saved.getString("id")
            val arr = saved.optJSONArray("peers") ?: JSONArray()
            for (i in 0 until arr.length()) {
                val p = arr.optJSONObject(i) ?: continue
                val pid = p.optString("id")
                val keyHex = p.optString("key")
                val name = p.optString("name", "Device")
                if (pid.matches(Regex("[0-9a-f]{32}")) && keyHex.matches(Regex("[0-9a-f]{64}"))) {
                    peers[pid] = PeerEntry(pid, with(ConnectServerProtocol) { keyHex.unhex() }, name)
                }
            }
        } else {
            hostId = with(ConnectServerProtocol) { ConnectServerProtocol.bytes(16).hex() }
            saveRecord()
        }
        stateMutable.update {
            it.copy(hostId = hostId, pairedPeers = peers.values.map { p -> p.name })
        }
    }

    @Synchronized
    private fun saveRecord() {
        val arr = JSONArray()
        peers.values.forEach { p ->
            arr.put(JSONObject().put("id", p.id).put("key", with(ConnectServerProtocol) { p.key.hex() }).put("name", p.name))
        }
        store.putPrivate("connect.server.record", JSONObject().put("id", hostId).put("peers", arr))
        stateMutable.update { it.copy(pairedPeers = peers.values.map { p -> p.name }) }
    }

    fun start() {
        if (httpServer != null) return
        try {
            val server = ServerSocket()
            server.reuseAddress = true
            server.bind(InetSocketAddress("0.0.0.0", 0))
            val httpPort = server.localPort
            httpServer = server

            val udp = DatagramSocket(null).apply {
                reuseAddress = true
                bind(InetSocketAddress("0.0.0.0", 39648))
            }
            udpSocket = udp

            httpJob = scope.launch(Dispatchers.IO) {
                while (isActive && !server.isClosed) {
                    val sock = try {
                        server.accept()
                    } catch (_: Exception) {
                        if (!isActive || server.isClosed) break
                        delay(200)
                        continue
                    }
                    launch(Dispatchers.IO) {
                        runCatching { handleHttpClient(sock) }
                            .onFailure { runCatching { sock.close() } }
                    }
                }
            }

            udpJob = scope.launch(Dispatchers.IO) {
                val buf = ByteArray(512)
                while (isActive && !udp.isClosed) {
                    val packet = DatagramPacket(buf, buf.size)
                    try {
                        udp.receive(packet)
                    } catch (_: Exception) {
                        if (!isActive || udp.isClosed) break
                        delay(250)
                        continue
                    }
                    if (!ConnectServerProtocol.isPrivateIpv4(packet.address) || packet.length != 44) continue
                    val query = String(packet.data, 0, packet.length, Charsets.US_ASCII)
                    if (!query.matches(Regex("ytm-connect:[0-9a-f]{32}"))) continue
                    val reply = JSONObject()
                        .put("nonce", query.substring(12))
                        .put("id", hostId)
                        .put("name", (Build.MODEL ?: "Android").take(48))
                        .put("port", httpPort)
                        .put("pairing", System.currentTimeMillis() < pairingUntil)
                        .put("kind", "phone")
                        .toString()
                        .toByteArray(Charsets.UTF_8)
                    runCatching { udp.send(DatagramPacket(reply, reply.size, packet.address, packet.port)) }
                }
            }

            stateMutable.update {
                it.copy(running = true, error = "", notice = "已开启被控服务，其他手机或电脑可扫描连接本机")
            }
        } catch (e: Exception) {
            stop()
            stateMutable.update {
                it.copy(running = false, error = "无法启动被控服务: ${e.message ?: "端口被占用"}")
            }
        }
    }

    fun stop() {
        pairingUntil = 0L
        pendingSession = null
        confirmDeferred?.cancel()
        confirmDeferred = null
        timerJob?.cancel()
        timerJob = null
        httpJob?.cancel()
        httpJob = null
        udpJob?.cancel()
        udpJob = null
        runCatching { httpServer?.close() }
        runCatching { udpSocket?.close() }
        httpServer = null
        udpSocket = null
        stateMutable.update {
            it.copy(running = false, pairingOpen = false, pairingRemainingSec = 0, pendingConfirm = null, notice = "")
        }
    }

    fun openPairingWindow() {
        if (httpServer == null) start()
        if (httpServer == null) return
        pairingUntil = System.currentTimeMillis() + 90_000L
        pendingSession = null
        confirmDeferred?.cancel()
        confirmDeferred = null
        stateMutable.update {
            it.copy(pairingOpen = true, pairingRemainingSec = 90, pendingConfirm = null, notice = "90 秒内可在其他设备选择本机并配对")
        }
        timerJob?.cancel()
        timerJob = scope.launch {
            while (isActive) {
                val rem = ((pairingUntil - System.currentTimeMillis()) / 1000L).toInt()
                if (rem <= 0) {
                    pairingUntil = 0L
                    pendingSession = null
                    stateMutable.update { it.copy(pairingOpen = false, pairingRemainingSec = 0, pendingConfirm = null) }
                    break
                }
                stateMutable.update { it.copy(pairingOpen = true, pairingRemainingSec = rem) }
                delay(1000L)
            }
        }
    }

    fun decidePairing(requestId: Long, allow: Boolean) {
        val current = stateMutable.value.pendingConfirm
        if (current == null || current.requestId != requestId) return
        confirmDeferred?.complete(allow)
        stateMutable.update { it.copy(pendingConfirm = null) }
    }

    private suspend fun handleHttpClient(socket: Socket) {
        socket.use { sock ->
            sock.soTimeout = 12_000
            runCatching { sock.tcpNoDelay = true }
            val remoteAddr = (sock.remoteSocketAddress as? InetSocketAddress)?.address
            if (!ConnectServerProtocol.isPrivateIpv4(remoteAddr)) {
                sendHttpStatus(sock, 404)
                return
            }
            val remoteIp = remoteAddr?.hostAddress ?: return
            val input = BufferedInputStream(sock.getInputStream())
            val req = readHttpRequest(input) ?: run {
                sendHttpStatus(sock, 400)
                return
            }
            if (req.method != "POST" || req.headers["origin"] != null) {
                sendHttpStatus(sock, 404)
                return
            }
            when (req.path) {
                "/connect/v2/begin" -> {
                    val result = runCatching { handleBegin(req.body, remoteIp) }.getOrNull()
                    if (result == null) sendHttpStatus(sock, 403)
                    else sendHttpJson(sock, result)
                }
                "/connect/v2/finish" -> {
                    sock.soTimeout = 95_000
                    val result = runCatching { handleFinish(req.body, remoteIp) }.getOrNull()
                    if (result == null) sendHttpStatus(sock, 403)
                    else sendHttpJson(sock, result)
                }
                "/connect/v1" -> {
                    val peerId = req.headers["x-ytm-peer"].orEmpty()
                    val entry = peers[peerId]
                    if (entry == null) {
                        sendHttpStatus(sock, 401)
                        return
                    }
                    val decrypted = runCatching { ConnectServerProtocol.decryptV1(entry.key, req.body) }.getOrNull()
                        ?: run { sendHttpStatus(sock, 401); return }
                    val reqNonce = decrypted.first
                    val bodyJson = decrypted.second
                    val now = System.currentTimeMillis()
                    val ts = bodyJson.optLong("time", -1L)
                    val nonceHex = with(ConnectServerProtocol) { reqNonce.hex() }
                    seenNonces.entries.removeIf { it.value < now }
                    if (kotlin.math.abs(now - ts) > 60_000L || seenNonces.putIfAbsent(nonceHex, now + 120_000L) != null) {
                        sendHttpStatus(sock, 401)
                        return
                    }
                    val action = bodyJson.optString("action")
                    val id = bodyJson.optString("id").takeIf { bodyJson.has("id") && !bodyJson.isNull("id") }
                    val value = if (bodyJson.has("value") && !bodyJson.isNull("value")) bodyJson.optLong("value") else null
                    val ctx = bodyJson.optString("context").takeIf { bodyJson.has("context") && !bodyJson.isNull("context") }

                    val responseJson = try {
                        val st = handler.execute(action, id, value, ctx)
                        JSONObject().put("ok", true).put("state", st)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        JSONObject().put("ok", false).put("error", (e.message ?: "手机端执行失败").take(160))
                    }
                    val encrypted = ConnectServerProtocol.encryptV1(entry.key, responseJson, reqNonce)
                    sendHttpBytes(sock, encrypted)
                }
                else -> sendHttpStatus(sock, 404)
            }
        }
    }

    private fun handleBegin(body: ByteArray, remoteIp: String): JSONObject {
        val now = System.currentTimeMillis()
        val existing = pendingSession
        check(now < pairingUntil && (existing == null || existing.until <= now))
        val json = JSONObject(String(body, Charsets.UTF_8))
        val commitment = json.getString("commitment")
        require(commitment.matches(Regex("[0-9a-f]{64}")))
        val pair = KeyPairGenerator.getInstance("EC").apply { initialize(ECGenParameterSpec("secp256r1")) }.generateKeyPair()
        val sid = with(ConnectServerProtocol) { ConnectServerProtocol.bytes(16).hex() }
        val pubHex = with(ConnectServerProtocol) { pair.public.encoded.hex() }
        pendingSession = PendingSession(sid, remoteIp, commitment, pair, minOf(pairingUntil, now + 15_000L))
        return JSONObject().put("id", sid).put("host", hostId).put("publicKey", pubHex)
    }

    private suspend fun handleFinish(body: ByteArray, remoteIp: String): JSONObject {
        val current = pendingSession ?: error("No session")
        val now = System.currentTimeMillis()
        check(!current.confirming && current.address == remoteIp && current.until > now && now < pairingUntil)
        val json = JSONObject(String(body, Charsets.UTF_8))
        val sid = json.getString("id")
        val pubHex = json.getString("publicKey")
        val saltHex = json.getString("salt")
        val name = json.optString("name", "Remote").replace(Regex("[\\x00-\\x1f\\x7f]"), "").take(50).ifBlank { "Remote" }
        require(sid == current.id && pubHex.matches(Regex("[0-9a-f]{182}")) && saltHex.matches(Regex("[0-9a-f]{32}")))

        val clientDer = with(ConnectServerProtocol) { pubHex.unhex() }
        val saltBytes = with(ConnectServerProtocol) { saltHex.unhex() }
        val commitCheck = with(ConnectServerProtocol) { ConnectServerProtocol.sha256(clientDer + saltBytes).hex() }
        check(commitCheck == current.commitment)

        val remotePub = KeyFactory.getInstance("EC").generatePublic(X509EncodedKeySpec(clientDer)) as ECPublicKey
        val shared = KeyAgreement.getInstance("ECDH").run {
            init(current.keyPair.private)
            doPhase(remotePub, true)
            generateSecret()
        }
        val transcript = with(ConnectServerProtocol) { (sid + hostId).unhex() } + clientDer + saltBytes + current.keyPair.public.encoded
        val key = ConnectServerProtocol.derive(shared, transcript, "ytm-connect-key-v2")
        val code = ConnectServerProtocol.formatCode(ConnectServerProtocol.derive(shared, transcript, "ytm-connect-code-v2"))
        val peerId = with(ConnectServerProtocol) { ConnectServerProtocol.sha256(key).copyOf(16).hex() }

        current.confirming = true
        val reqId = requestCounter.getAndIncrement()
        val deferred = CompletableDeferred<Boolean>()
        confirmDeferred = deferred
        stateMutable.update {
            it.copy(pendingConfirm = PendingPairConfirm(reqId, name, code))
        }
        val accepted = try {
            withTimeoutOrNull(85_000L) { deferred.await() } == true
        } finally {
            stateMutable.update { it.copy(pendingConfirm = null) }
        }
        check(accepted && pendingSession === current && System.currentTimeMillis() < pairingUntil)
        peers[peerId] = PeerEntry(peerId, key, name)
        saveRecord()
        pairingUntil = 0L
        pendingSession = null
        stateMutable.update {
            it.copy(pairingOpen = false, pairingRemainingSec = 0, notice = "已与「$name」完成配对")
        }
        return JSONObject().put("id", peerId)
    }

    private class HttpReq(val method: String, val path: String, val headers: Map<String, String>, val body: ByteArray)

    private fun readHttpRequest(input: InputStream): HttpReq? {
        val headerBytes = ArrayList<Byte>(512)
        var matched = 0
        while (headerBytes.size < 8192) {
            val b = input.read()
            if (b == -1) return null
            headerBytes.add(b.toByte())
            matched = when {
                matched == 0 && b == '\r'.code -> 1
                matched == 1 && b == '\n'.code -> 2
                matched == 2 && b == '\r'.code -> 3
                matched == 3 && b == '\n'.code -> 4
                b == '\r'.code -> 1
                else -> 0
            }
            if (matched == 4) break
        }
        if (matched != 4) return null
        val headStr = String(headerBytes.toByteArray(), Charsets.ISO_8859_1)
        val lines = headStr.split("\r\n")
        val first = lines.firstOrNull()?.split(' ') ?: return null
        if (first.size < 2) return null
        val headers = HashMap<String, String>()
        for (i in 1 until lines.size) {
            val line = lines[i]
            val idx = line.indexOf(':')
            if (idx > 0) {
                headers[line.substring(0, idx).trim().lowercase()] = line.substring(idx + 1).trim()
            }
        }
        val len = headers["content-length"]?.toIntOrNull() ?: return null
        if (len !in 2..(if (first[1] == "/connect/v1") 786432 else 4096)) return null
        val body = ByteArray(len)
        var off = 0
        while (off < len) {
            val read = input.read(body, off, len - off)
            if (read <= 0) throw EOFException("Incomplete HTTP body")
            off += read
        }
        return HttpReq(first[0], first[1], headers, body)
    }

    private fun sendHttpStatus(socket: Socket, code: Int) {
        val out = socket.getOutputStream()
        out.write("HTTP/1.1 $code Error\r\nConnection: close\r\nContent-Length: 0\r\n\r\n".toByteArray(Charsets.US_ASCII))
        out.flush()
    }

    private fun sendHttpJson(socket: Socket, json: JSONObject) {
        val bytes = json.toString().toByteArray(Charsets.UTF_8)
        val out = socket.getOutputStream()
        out.write("HTTP/1.1 200 OK\r\nConnection: close\r\nContent-Type: application/json\r\nCache-Control: no-store\r\nContent-Length: ${bytes.size}\r\n\r\n".toByteArray(Charsets.US_ASCII))
        out.write(bytes)
        out.flush()
    }

    private fun sendHttpBytes(socket: Socket, bytes: ByteArray) {
        val out = socket.getOutputStream()
        out.write("HTTP/1.1 200 OK\r\nConnection: close\r\nContent-Type: application/octet-stream\r\nCache-Control: no-store\r\nContent-Length: ${bytes.size}\r\n\r\n".toByteArray(Charsets.US_ASCII))
        out.write(bytes)
        out.flush()
    }
}
