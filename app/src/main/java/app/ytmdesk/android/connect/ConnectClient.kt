package app.ytmdesk.android.connect

import android.os.Build
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.*
import java.security.*
import java.security.spec.ECGenParameterSpec
import java.security.spec.X509EncodedKeySpec
import javax.crypto.*
import javax.crypto.spec.*
import app.ytmdesk.android.core.readLimited

data class DesktopHost(
    val id: String,
    val name: String,
    val address: String,
    val pairing: Boolean,
    val kind: String = "desktop",
)
data class DesktopBinding(val hostId: String, val peer: String, val secret: ByteArray)
class DesktopHttpException(val status: Int) : java.io.IOException("Desktop HTTP $status")

/** Implements the desktop's existing v2 pairing and authenticated v1 command protocol. */
object ConnectClient {
    private val random = SecureRandom()
    private fun bytes(size: Int) = ByteArray(size).also(random::nextBytes)
    private fun ByteArray.hex() = joinToString("") { "%02x".format(it.toInt() and 255) }
    private fun String.unhex(): ByteArray {
        require(length % 2 == 0 && matches(Regex("[0-9a-f]+")))
        return chunked(2).map { it.toInt(16).toByte() }.toByteArray()
    }
    private fun digest(data: ByteArray) = MessageDigest.getInstance("SHA-256").digest(data)
    private fun derive(secret: ByteArray, transcript: ByteArray, purpose: String): ByteArray = Mac.getInstance("HmacSHA256").run {
        init(SecretKeySpec(secret, "HmacSHA256")); update(purpose.toByteArray()); doFinal(transcript)
    }

    fun localLanIp(): String? = runCatching {
        NetworkInterface.getNetworkInterfaces().toList()
            .filter { it.isUp && !it.isLoopback }
            .flatMap { it.inetAddresses.toList() }
            .firstOrNull { it.isSiteLocalAddress && it.address.size == 4 }
            ?.hostAddress
    }.getOrNull()

    suspend fun discover(excludeHostId: String? = null, extraTargets: List<String> = emptyList()): List<DesktopHost> = withContext(Dispatchers.IO) {
        val nonce = bytes(16).hex()
        val payload = "ytm-connect:$nonce".toByteArray()
        val result = linkedMapOf<String, DesktopHost>()
        DatagramSocket().use { socket ->
            socket.broadcast = true
            val targets = mutableSetOf(InetAddress.getByName("255.255.255.255"))
            NetworkInterface.getNetworkInterfaces()?.toList().orEmpty().filter { it.isUp && !it.isLoopback }.forEach { network ->
                network.interfaceAddresses.mapNotNullTo(targets) { it.broadcast }
            }
            extraTargets.forEach { ip ->
                runCatching {
                    val addr = InetAddress.getByName(ip.trim())
                    if (addr.isSiteLocalAddress && addr.address.size == 4) targets.add(addr)
                }
            }
            fun sendBurst() {
                targets.forEach { address ->
                    runCatching { socket.send(DatagramPacket(payload, payload.size, address, 39648)) }
                }
            }
            val startNs = System.nanoTime()
            val deadline = startNs + 1_500_000_000L
            val burstScheduleMs = longArrayOf(0L, 350L, 750L)
            var nextBurst = 0
            while (result.size < 16 && System.nanoTime() < deadline) {
                val elapsedMs = (System.nanoTime() - startNs) / 1_000_000L
                while (nextBurst < burstScheduleMs.size && elapsedMs >= burstScheduleMs[nextBurst]) {
                    sendBurst()
                    nextBurst++
                }
                val remMs = ((deadline - System.nanoTime()) / 1_000_000L).coerceAtLeast(1L)
                val waitMs = if (nextBurst < burstScheduleMs.size) {
                    minOf(remMs, (burstScheduleMs[nextBurst] - elapsedMs).coerceAtLeast(1L))
                } else remMs
                socket.soTimeout = waitMs.toInt().coerceAtLeast(1)
                val packet = DatagramPacket(ByteArray(1024), 1024)
                try { socket.receive(packet) } catch (_: SocketTimeoutException) { continue }
                if (!packet.address.isSiteLocalAddress || packet.address.address.size != 4) continue
                val item = runCatching { JSONObject(String(packet.data, 0, packet.length, Charsets.UTF_8)) }.getOrNull() ?: continue
                val port = item.optInt("port"); val id = item.optString("id")
                if (item.optString("nonce") != nonce || port !in 1..65535 || !id.matches(Regex("[0-9a-f]{32}"))) continue
                if (excludeHostId != null && id == excludeHostId) continue
                val kind = item.optString("kind", "desktop").takeIf { it == "phone" || it == "desktop" } ?: "desktop"
                result[id] = DesktopHost(id, item.optString("name").take(80), "${packet.address.hostAddress}:$port", item.optBoolean("pairing"), kind)
            }
        }
        result.values.toList()
    }

    private fun post(host: DesktopHost, path: String, data: ByteArray, timeout: Int, peer: String? = null, maxBytes: Int = 65536): ByteArray {
        // Only discovered, literal LAN IPv4 addresses may receive credentials or commands.
        val parts = host.address.split(':')
        require(parts.size == 2 && parts[0].matches(Regex("[0-9.]+")) && InetAddress.getByName(parts[0]).isSiteLocalAddress)
        require(parts[1].toInt() in 1..65535)
        val connection = URL("http://${host.address}$path").openConnection(Proxy.NO_PROXY) as HttpURLConnection
        try {
            connection.connectTimeout = 4000; connection.readTimeout = timeout
            connection.requestMethod = "POST"; connection.instanceFollowRedirects = false; connection.doOutput = true
            connection.setFixedLengthStreamingMode(data.size)
            connection.setRequestProperty("Connection", "close")
            connection.setRequestProperty("Content-Type", if (peer == null) "application/json" else "application/octet-stream")
            peer?.let { connection.setRequestProperty("X-YTM-Peer", it) }
            connection.outputStream.use { it.write(data) }
            val status = connection.responseCode
            if (status != 200) throw DesktopHttpException(status)
            return connection.inputStream.use { it.readLimited(maxBytes) }
        } finally { connection.disconnect() }
    }

    suspend fun pair(host: DesktopHost, pin: String? = null, code: (String) -> Unit): DesktopBinding = withContext(Dispatchers.IO) {
        val pair = KeyPairGenerator.getInstance("EC").apply { initialize(ECGenParameterSpec("secp256r1")) }.generateKeyPair()
        val salt = bytes(16); val publicKey = pair.public.encoded
        val begin = JSONObject(String(post(host, "/connect/v2/begin", JSONObject().put("commitment", digest(publicKey + salt).hex()).toString().toByteArray(), 5000)))
        val id = begin.getString("id")
        require(id.matches(Regex("[0-9a-f]{32}")) && begin.getString("host") == host.id)
        val remoteHex = begin.getString("publicKey")
        require(remoteHex.matches(Regex("[0-9a-f]{182}")))
        val remote = remoteHex.unhex()
        val shared = KeyAgreement.getInstance("ECDH").run {
            init(pair.private); doPhase(KeyFactory.getInstance("EC").generatePublic(X509EncodedKeySpec(remote)), true); generateSecret()
        }
        val transcript = (id + host.id).unhex() + publicKey + salt + remote
        val secret = derive(shared, transcript, "ytm-connect-key-v2")
        val digits = derive(shared, transcript, "ytm-connect-code-v2").take(4).fold(0L) { a, b -> a * 256 + (b.toInt() and 255) } % 1_000_000
        withContext(Dispatchers.Main) { code(digits.toString().padStart(6, '0')) }
        val finish = JSONObject().put("id", id).put("publicKey", publicKey.hex()).put("salt", salt.hex()).put("name", Build.MODEL.take(80))
        if (!pin.isNullOrBlank()) finish.put("pin", pin.trim())
        val reply = JSONObject(String(post(host, "/connect/v2/finish", finish.toString().toByteArray(), 90_000)))
        val peer = digest(secret).copyOf(16).hex()
        check(reply.getString("id") == peer)
        DesktopBinding(host.id, peer, secret)
    }

    suspend fun command(host: DesktopHost, binding: DesktopBinding, action: String, id: String? = null, value: Long? = null, context: String? = null): JSONObject = withContext(Dispatchers.IO) {
        require(binding.hostId == host.id)
        val request = JSONObject().put("action", action).put("time", System.currentTimeMillis())
        id?.let { request.put("id", it) }; value?.let { request.put("value", it) }; context?.let { request.put("context", it) }
        val nonce = bytes(12)
        val key = SecretKeySpec(binding.secret, "AES")
        val encrypted = Cipher.getInstance("AES/GCM/NoPadding").run {
            init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(128, nonce)); updateAAD("ytm-connect-v1".toByteArray()); doFinal(request.toString().toByteArray())
        }
        val maxBytes = when (action) {
            "lyrics-current", "lyrics-cache-record" -> 6_100_000
            "queue", "favorites-sync" -> 2_097_152
            else -> 65536
        }
        val response = post(host, "/connect/v1", nonce + encrypted, if (action == "status") 8000 else 35_000, binding.peer, maxBytes)
        require(response.size >= 29)
        val json = Cipher.getInstance("AES/GCM/NoPadding").run {
            init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, response.copyOfRange(0, 12))); updateAAD(nonce)
            JSONObject(String(doFinal(response.copyOfRange(12, response.size)), Charsets.UTF_8))
        }
        check(json.optBoolean("ok")) { json.optString("error", "电脑操作失败") }
        json.optJSONObject("state") ?: JSONObject()
    }
}
