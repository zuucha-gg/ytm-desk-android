package app.ytmdesk.android.connect

import android.content.Context
import android.os.SystemClock
import android.util.Base64
import androidx.media3.common.Player
import app.ytmdesk.android.account.SessionStore
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONObject

internal class DesktopPresence(context: Context) {
    private val appContext = context.applicationContext
    private val store = SessionStore(context)
    private val currentStatus = MutableStateFlow("等待手机播放")
    val status = currentStatus.asStateFlow()
    private data class Peer(val host: DesktopHost, val binding: DesktopBinding)
    private var peer: Peer? = null
    private var loaded = false
    var remote = false
    private var lastTrack: String? = null
    private var lastSent = 0L
    private var lastPlaying: Boolean? = null
    private var pending: Job? = null

    suspend fun associate(host: DesktopHost, binding: DesktopBinding) {
        val value = JSONObject().put("id", host.id).put("name", host.name).put("address", host.address)
            .put("peer", binding.peer).put("key", Base64.encodeToString(binding.secret, Base64.NO_WRAP))
        peer = Peer(host, binding)
        loaded = true
        withContext(Dispatchers.IO) { store.putPrivate("presenceDesktop", value) }
    }

    private suspend fun restore() {
        if (loaded) return
        val saved = withContext(Dispatchers.IO) { store.getPrivate("presenceDesktop") }
        if (loaded) return
        loaded = true
        peer = saved?.let {
            val id = it.getString("id")
            Peer(DesktopHost(id, it.getString("name"), it.getString("address"), false),
                DesktopBinding(id, it.getString("peer"), Base64.decode(it.getString("key"), Base64.NO_WRAP)))
        }
    }

    fun update(scope: CoroutineScope, player: Player) {
        val item = player.currentMediaItem
        if (remote) currentStatus.value = "遥控时由电脑发布状态"
        if (remote || item == null || player.playbackState == Player.STATE_IDLE || player.playbackState == Player.STATE_ENDED || player.duration <= 0) {
            if (lastTrack != null && pending?.isActive != true) pending = scope.launch { clear() }
            return
        }
        val opts = (appContext as? app.ytmdesk.android.DeskApplication)?.preferences?.state?.value
        val title = item.mediaMetadata.title?.toString().orEmpty().take(180)
        if (title.isBlank() || pending?.isActive == true) return
        val now = SystemClock.elapsedRealtime()
        if (now - lastSent < 12_000 && lastTrack == item.mediaId && lastPlaying == player.isPlaying) return
        if (now - lastSent < 2500) return
        val artist = item.mediaMetadata.artist?.toString().orEmpty().take(180)
        val album = item.mediaMetadata.albumTitle?.toString().orEmpty().take(180)
        fun formatDiscordTemplate(tpl: String): String = tpl
            .replace("{title}", title)
            .replace("{artist}", artist)
            .replace("{album}", album.ifBlank { artist })
            .trim()
            .take(180)
        val hideDetails = opts?.discordHideDetails == true
        val showCover = opts?.discordShowCover != false
        val showProgress = opts?.discordShowProgress != false
        val line1 = if (hideDetails) "正在听歌" else formatDiscordTemplate(opts?.discordLine1 ?: "{title}").ifBlank { title }
        val line2 = if (hideDetails) "YTM Desk Next" else formatDiscordTemplate(opts?.discordLine2 ?: "{artist}").ifBlank { artist }
        val line3 = if (hideDetails) "" else formatDiscordTemplate(opts?.discordLine3 ?: "{album}")
        val payload = JSONObject()
            .put("title", line1)
            .put("artist", line2)
            .put("details", line1)
            .put("state", line2)
            .put("largeText", line3)
            .put("artwork", if (!hideDetails && showCover) item.mediaMetadata.artworkUri?.toString().orEmpty() else "")
            .put("showCover", !hideDetails && showCover)
            .put("showProgress", !hideDetails && showProgress)
            .put("hideDetails", hideDetails)
            .put("duration", if (!hideDetails && showProgress) player.duration / 1000.0 else 0.0)
            .put("playing", player.isPlaying)
            .put("rate", player.playbackParameters.speed.toDouble())
        val position = if (!hideDetails && showProgress) player.currentPosition.coerceAtLeast(0) else 0L
        lastSent = now
        lastTrack = item.mediaId
        lastPlaying = player.isPlaying
        pending = scope.launch {
            try {
                restore()
                val target = peer
                if (target == null) { currentStatus.value = "请先配对一台电脑"; return@launch }
                val response = send(target, item.mediaId, position, payload.toString())
                currentStatus.value = when {
                    !response.optBoolean("enabled") -> "电脑的 Discord 状态已关闭"
                    !response.optBoolean("ready") -> "等待电脑上的 Discord 客户端"
                    response.has("selected") && !response.optBoolean("selected") -> "电脑正在播放，Discord 优先显示电脑曲目"
                    response.optBoolean("rejected") -> "Discord 拒绝了活动，请查看电脑端的 Discord 状态"
                    response.has("confirmed") && !response.optBoolean("confirmed") -> "已发给电脑，等待 Discord 确认"
                    player.isPlaying -> "正在通过电脑发布播放状态"
                    else -> "正在通过电脑发布暂停状态"
                }
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { currentStatus.value = "暂时无法连接电脑" }
        }
    }

    private suspend fun send(target: Peer, id: String, value: Long, context: String?): JSONObject {
        return try {
            ConnectClient.command(target.host, target.binding, "discord-phone", id, value, context)
        } catch (e: CancellationException) { throw e }
        catch (_: Exception) {
            val discovered = ConnectClient.discover().firstOrNull { it.id == target.host.id && it.address != target.host.address } ?: throw java.io.IOException("Desktop unavailable")
            check(peer === target)
            associate(discovered, target.binding)
            ConnectClient.command(discovered, target.binding, "discord-phone", id, value, context)
        }
    }

    suspend fun stop() {
        pending?.cancelAndJoin()
        clear()
        currentStatus.value = "等待手机播放"
    }

    private suspend fun clear() {
        val id = lastTrack ?: return
        lastTrack = null
        val target = peer ?: return
        try { ConnectClient.command(target.host, target.binding, "discord-phone", id, -1) }
        catch (e: CancellationException) { throw e }
        catch (_: Exception) { /* Desktop clears expired activity automatically. */ }
    }
}
