package app.ytmdesk.android.ui

import app.ytmdesk.android.ui.DeskText as Text
import androidx.compose.material3.Text as RawText

import android.net.Uri
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.mediarouter.app.MediaRouteButton
import app.ytmdesk.android.DeskState
import app.ytmdesk.android.DeskViewModel
import com.google.android.gms.cast.MediaInfo
import com.google.android.gms.cast.MediaLoadRequestData
import com.google.android.gms.cast.MediaMetadata
import com.google.android.gms.cast.framework.CastButtonFactory
import com.google.android.gms.cast.framework.CastContext
import com.google.android.gms.cast.framework.CastSession
import com.google.android.gms.cast.framework.SessionManagerListener
import com.google.android.gms.cast.framework.media.RemoteMediaClient
import com.google.android.gms.common.images.WebImage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

@Composable
internal fun CastPanel(vm: DeskViewModel, state: DeskState) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val cast = remember(context) { runCatching { CastContext.getSharedInstance(context) }.getOrNull() }
    val sessions = cast?.sessionManager
    var session by remember(sessions) { mutableStateOf(sessions?.currentCastSession?.takeIf { it.isConnected }) }
    var busy by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf<String?>(null) }
    val client = session?.remoteMediaClient
    var remotePlaying by remember(client) { mutableStateOf(client?.isPlaying == true) }
    var remoteTitle by remember(client) { mutableStateOf<String?>(null) }
    DisposableEffect(sessions) {
        val listener = object : SessionManagerListener<CastSession> {
            override fun onSessionStarting(value: CastSession) = Unit
            override fun onSessionStarted(value: CastSession, id: String) { session = value; status = null }
            override fun onSessionStartFailed(value: CastSession, error: Int) { status = "无法连接投放设备（$error）。" }
            override fun onSessionEnding(value: CastSession) = Unit
            override fun onSessionEnded(value: CastSession, error: Int) { session = null }
            override fun onSessionResuming(value: CastSession, id: String) = Unit
            override fun onSessionResumed(value: CastSession, suspended: Boolean) { session = value; status = null }
            override fun onSessionResumeFailed(value: CastSession, error: Int) { session = null }
            override fun onSessionSuspended(value: CastSession, reason: Int) { session = null }
        }
        sessions?.addSessionManagerListener(listener, CastSession::class.java)
        onDispose { sessions?.removeSessionManagerListener(listener, CastSession::class.java) }
    }
    DisposableEffect(client) {
        fun update() {
            remotePlaying = client?.isPlaying == true
            remoteTitle = client?.mediaInfo?.metadata?.getString(MediaMetadata.KEY_TITLE)
        }
        val callback = object : RemoteMediaClient.Callback() {
            override fun onStatusUpdated() = update()
            override fun onMetadataUpdated() = update()
        }
        client?.registerCallback(callback)
        update()
        onDispose { client?.unregisterCallback(callback) }
    }
    Column {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(LocalDeskStrings.current("Chromecast / 支援 Google Cast 的電視"), style = MaterialTheme.typography.titleSmall)
                session?.castDevice?.friendlyName?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
            }
            if (cast != null) AndroidView(factory = {
                MediaRouteButton(it).apply { CastButtonFactory.setUpMediaRouteButton(it, this) }
            }, modifier = Modifier.size(48.dp))
        }
        if (cast == null) Text(LocalDeskStrings.current("此设备无法启动 Google Cast 服务。"))
        val track = state.current
        if (client != null && session?.isConnected == true) {
            TextButton(enabled = track != null && !busy && !state.remotePlayback, onClick = {
                if (track == null) return@TextButton
                busy = true
                status = null
                scope.launch {
                    try {
                        val url = withTimeoutOrNull(25_000) { vm.castAudio(track.id) }
                            ?: error("Cast stream timeout")
                        if (sessions?.currentCastSession?.remoteMediaClient != client ||
                            vm.state.value.current?.id != track.id || vm.state.value.remotePlayback) {
                            busy = false
                            return@launch
                        }
                        val metadata = MediaMetadata(MediaMetadata.MEDIA_TYPE_MUSIC_TRACK).apply {
                            putString(MediaMetadata.KEY_TITLE, track.title)
                            putString(MediaMetadata.KEY_ARTIST, track.artist)
                            if (track.artwork.startsWith("https://")) addImage(WebImage(Uri.parse(track.artwork)))
                        }
                        val media = MediaInfo.Builder(url).setContentType("audio/mp4")
                            .setStreamType(MediaInfo.STREAM_TYPE_BUFFERED).setMetadata(metadata).build()
                        val request = MediaLoadRequestData.Builder().setMediaInfo(media)
                            .setCurrentTime(vm.state.value.position).setAutoplay(false).build()
                        client.load(request).setResultCallback { result ->
                            busy = false
                            if (result.status.isSuccess) {
                                if (vm.pauseForCast(track.id)) client.play()
                            } else status = "电视无法播放这个音源。"
                        }
                        return@launch
                    } catch (cancelled: CancellationException) {
                        busy = false
                        throw cancelled
                    } catch (_: Exception) {
                        status = "这首歌暂时没有可投放到电视的音轨。"
                    }
                    busy = false
                }
            }) { Text(if (busy) "正在准备投放…" else "投放当前歌曲") }
            if (remoteTitle != null) {
                RawText(remoteTitle.orEmpty())
                TextButton(onClick = { if (remotePlaying) client.pause() else client.play() }) {
                    Text(if (remotePlaying) "暂停电视" else "继续电视播放")
                }
            }
        }
        status?.let { Text(it, color = MaterialTheme.colorScheme.onSurfaceVariant) }
    }
}
