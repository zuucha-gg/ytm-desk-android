package app.ytmdesk.android.connect

import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.net.InetAddress
import java.util.zip.GZIPOutputStream
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

class ConnectAndListenTogetherTest {
    @Test
    fun `invite code encodes and decodes relay and room`() {
        assertEquals("AB12CD34", ListenTogetherProtocol.encodeInvite(ListenTogetherProtocol.DEFAULT_RELAY_URL, "ab12cd34"))
        val code = ListenTogetherProtocol.encodeInvite("wss://relay.example.org/ws", "ab12cd34")
        assertTrue(code.startsWith("YTM1:"))
        val (server, room) = ListenTogetherProtocol.decodeInvite(code)
        assertEquals("wss://relay.example.org/ws", server)
        assertEquals("AB12CD34", room)
    }

    @Test
    fun `bare room code defaults to public relay`() {
        val (server, room) = ListenTogetherProtocol.decodeInvite("6xzgvy9j")
        assertEquals(ListenTogetherProtocol.DEFAULT_RELAY_URL, server)
        assertEquals("6XZGVY9J", room)
    }

    @Test
    fun `http share url upgrades to ws or wss`() {
        val (server, room) = ListenTogetherProtocol.decodeInvite("http://192.168.1.25:8765/ws?room=lan99")
        assertEquals("ws://192.168.1.25:8765/ws", server)
        assertEquals("LAN99", room)
    }

    @Test(expected = IllegalArgumentException::class)
    fun `invalid invite code throws`() {
        ListenTogetherProtocol.decodeInvite("not a valid room!!")
    }

    @Test
    fun `proto3 envelope track and gzip room state roundtrip`() {
        val track = LtTrackInfo(
            id = "dQw4w9WgXcQ",
            title = "Never Gonna Give You Up",
            artist = "Rick Astley",
            durationMs = 213000L,
            thumbnail = "https://i.ytimg.com/vi/dQw4w9WgXcQ/hqdefault.jpg",
        )
        val decodedTrack = ListenTogetherProtocol.decodeTrack(ListenTogetherProtocol.encodeTrack(track))
        assertEquals(track.id, decodedTrack.id)
        assertEquals(track.title, decodedTrack.title)
        assertEquals(track.artist, decodedTrack.artist)
        assertEquals(track.durationMs, decodedTrack.durationMs)

        val userBytes = ListenTogetherProtocol.Writer().apply {
            string(1, "u1")
            string(2, "Alice")
            bool(3, true)
            bool(4, true)
        }.toByteArray()
        val roomBytes = ListenTogetherProtocol.Writer().apply {
            string(1, "ROOM42")
            string(2, "u1")
            message(3, userBytes)
            message(4, ListenTogetherProtocol.encodeTrack(track))
            bool(5, true)
            int64(6, 45000L)
            float(8, 0.75f)
        }.toByteArray()

        val gz = ByteArrayOutputStream().apply {
            GZIPOutputStream(this).use { it.write(roomBytes) }
        }.toByteArray()
        val env = ListenTogetherProtocol.Writer().apply {
            string(1, "sync_state")
            bytes(2, gz)
            bool(3, true)
        }.toByteArray()

        val (type, rawRoom) = ListenTogetherProtocol.decodeEnvelope(env)
        assertEquals("sync_state", type)
        val room = ListenTogetherProtocol.decodeRoomState(rawRoom)
        assertEquals("ROOM42", room.roomCode)
        assertEquals(1, room.users.size)
        assertTrue(room.users.first().isHost)
        assertEquals(45000L, room.positionMs)
        assertEquals(0.75f, room.volume, 0.001f)
    }

    @Test
    fun `connect v1 aes gcm roundtrip and private ipv4 guard`() {
        assertTrue(ConnectServerProtocol.isPrivateIpv4(InetAddress.getByName("192.168.31.10")))
        assertTrue(ConnectServerProtocol.isPrivateIpv4(InetAddress.getByName("10.0.0.5")))
        assertTrue(ConnectServerProtocol.isPrivateIpv4(InetAddress.getByName("172.16.0.1")))
        assertFalse(ConnectServerProtocol.isPrivateIpv4(InetAddress.getByName("8.8.8.8")))
        assertFalse(ConnectServerProtocol.isPrivateIpv4(InetAddress.getByName("127.0.0.1")))

        val key = ByteArray(32) { (it + 1).toByte() }
        val derived = ConnectServerProtocol.derive(key, "transcript".toByteArray(), "ytm-connect-key-v2")
        assertEquals(32, derived.size)
        assertEquals("000042", ConnectServerProtocol.formatCode(byteArrayOf(0, 0, 0, 42)))

        // Encrypt & decrypt using exact AAD matching ConnectClient/ConnectServer v1 protocol
        val nonce = ByteArray(12) { (it + 7).toByte() }
        val plain = """{"action":"status","time":123456}""".toByteArray()
        val encCipher = Cipher.getInstance("AES/GCM/NoPadding").apply {
            init(Cipher.ENCRYPT_MODE, SecretKeySpec(derived, "AES"), GCMParameterSpec(128, nonce))
            updateAAD("ytm-connect-v1".toByteArray())
        }
        val packet = nonce + encCipher.doFinal(plain)
        val decCipher = Cipher.getInstance("AES/GCM/NoPadding").apply {
            init(Cipher.DECRYPT_MODE, SecretKeySpec(derived, "AES"), GCMParameterSpec(128, packet.copyOfRange(0, 12)))
            updateAAD("ytm-connect-v1".toByteArray())
        }
        val roundtrip = String(decCipher.doFinal(packet.copyOfRange(12, packet.size)))
        assertEquals("""{"action":"status","time":123456}""", roundtrip)
    }

    @Test(expected = java.io.IOException::class)
    fun `gzip envelope rejects oversized decompressed payload`() {
        val oversized = ByteArray(4 * 1024 * 1024 + 64) { 0x41 }
        val gz = ByteArrayOutputStream().apply {
            GZIPOutputStream(this).use { it.write(oversized) }
        }.toByteArray()
        val env = ListenTogetherProtocol.Writer().apply {
            string(1, "sync_state")
            bytes(2, gz)
            bool(3, true)
        }.toByteArray()
        ListenTogetherProtocol.decodeEnvelope(env)
    }
}
