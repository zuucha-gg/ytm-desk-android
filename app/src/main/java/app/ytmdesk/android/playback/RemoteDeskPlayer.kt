package app.ytmdesk.android.playback

import android.net.Uri
import android.os.Looper
import android.os.SystemClock
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.SimpleBasePlayer
import androidx.media3.common.util.UnstableApi
import app.ytmdesk.android.catalog.Track
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import kotlin.math.roundToLong

internal data class RemotePlaybackSnapshot(
    val hostName: String,
    val track: Track,
    val playing: Boolean,
    val positionMs: Long,
    val durationMs: Long,
    val sampledAtMs: Long,
    val playbackRate: Double = 1.0,
    val shuffle: Boolean = false,
    val repeat: Int = Player.REPEAT_MODE_OFF,
) {
    fun currentPositionMs(): Long {
        if (!playing || sampledAtMs <= 0L) return positionMs.coerceAtLeast(0L)
        val elapsed = ((SystemClock.elapsedRealtime() - sampledAtMs).coerceAtLeast(0L) * playbackRate).roundToLong()
        val raw = positionMs + elapsed
        return if (durationMs > 0L) raw.coerceIn(0L, durationMs) else raw.coerceAtLeast(0L)
    }
}

@UnstableApi
internal class RemoteDeskPlayer(
    private val dispatch: (command: String, value: Long?) -> Unit,
) : SimpleBasePlayer(Looper.getMainLooper()) {
    private var current: RemotePlaybackSnapshot? = null

    fun updateSnapshot(snapshot: RemotePlaybackSnapshot?) {
        current = snapshot
        invalidateState()
    }

    override fun getState(): State {
        val snap = current
        val commands = Player.Commands.Builder()
            .addAll(
                Player.COMMAND_PLAY_PAUSE,
                Player.COMMAND_PREPARE,
                Player.COMMAND_GET_CURRENT_MEDIA_ITEM,
                Player.COMMAND_GET_TIMELINE,
                Player.COMMAND_GET_METADATA,
                Player.COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM,
                Player.COMMAND_SEEK_TO_NEXT,
                Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM,
                Player.COMMAND_SEEK_TO_PREVIOUS,
                Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM,
                Player.COMMAND_SET_SHUFFLE_MODE,
                Player.COMMAND_SET_REPEAT_MODE,
            )
            .build()

        if (snap == null) {
            return State.Builder()
                .setAvailableCommands(commands)
                .setPlaybackState(Player.STATE_IDLE)
                .setPlayWhenReady(false, Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST)
                .build()
        }

        val subtitle = listOfNotNull(
            snap.track.artist.takeIf { it.isNotBlank() },
            snap.hostName.takeIf { it.isNotBlank() }?.let { "PC · $it" },
        ).joinToString(" · ")

        val metadata = MediaMetadata.Builder()
            .setTitle(snap.track.title)
            .setArtist(subtitle)
            .setSubtitle("PC · ${snap.hostName}")
            .apply {
                if (snap.track.artwork.isNotBlank()) {
                    setArtworkUri(Uri.parse(snap.track.artwork))
                }
            }
            .build()

        val item = MediaItem.Builder()
            .setMediaId("remote:${snap.track.id}")
            .setMediaMetadata(metadata)
            .build()

        val durationUs = if (snap.durationMs > 0L) snap.durationMs * 1000L else C.TIME_UNSET
        val mediaItemData = MediaItemData.Builder("remote:${snap.track.id}")
            .setMediaItem(item)
            .setMediaMetadata(metadata)
            .setDurationUs(durationUs)
            .setIsSeekable(snap.durationMs > 0L)
            .build()

        return State.Builder()
            .setAvailableCommands(commands)
            .setPlaylist(listOf(mediaItemData))
            .setCurrentMediaItemIndex(0)
            .setPlaybackState(Player.STATE_READY)
            .setPlayWhenReady(snap.playing, Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST)
            .setContentPositionMs { snap.currentPositionMs() }
            .setPlaybackParameters(PlaybackParameters(snap.playbackRate.toFloat().coerceIn(0.25f, 4.0f)))
            .setShuffleModeEnabled(snap.shuffle)
            .setRepeatMode(snap.repeat)
            .build()
    }

    override fun handleSetPlayWhenReady(playWhenReady: Boolean): ListenableFuture<*> {
        dispatch(if (playWhenReady) "resume" else "pause", null)
        return Futures.immediateVoidFuture()
    }

    override fun handleSeek(mediaItemIndex: Int, positionMs: Long, seekCommand: Int): ListenableFuture<*> {
        when (seekCommand) {
            Player.COMMAND_SEEK_TO_NEXT,
            Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM -> dispatch("next", null)
            Player.COMMAND_SEEK_TO_PREVIOUS,
            Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM -> dispatch("previous", null)
            Player.COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM -> if (positionMs != C.TIME_UNSET) dispatch("seek", positionMs)
        }
        return Futures.immediateVoidFuture()
    }

    override fun handleSetShuffleModeEnabled(shuffleModeEnabled: Boolean): ListenableFuture<*> {
        dispatch("queue-shuffle", null)
        return Futures.immediateVoidFuture()
    }

    override fun handleSetRepeatMode(repeatMode: Int): ListenableFuture<*> {
        dispatch("queue-repeat", null)
        return Futures.immediateVoidFuture()
    }
}
