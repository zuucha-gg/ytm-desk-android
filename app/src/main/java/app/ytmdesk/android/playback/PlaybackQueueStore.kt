package app.ytmdesk.android.playback

import android.content.Context
import android.net.Uri
import android.os.Bundle
import android.util.AtomicFile
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import app.ytmdesk.android.catalog.Track
import app.ytmdesk.android.core.Diagnostics
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import kotlinx.serialization.json.*
import java.io.File

internal data class SavedQueue(val tracks: List<Track>, val index: Int, val position: Long, val shuffle: Boolean,
    val repeat: Int, val radio: String? = null) {
    fun encode(): String = buildJsonObject {
        put("index", index); put("position", position); put("shuffle", shuffle); put("repeat", repeat)
        radio?.let { put("radio", it) }
        putJsonArray("tracks") {
            tracks.forEach { track -> addJsonObject {
                put("id", track.id); put("title", track.title); put("artist", track.artist); put("artwork", track.artwork)
            } }
        }
    }.toString()

    companion object {
        fun decode(text: String): SavedQueue? = runCatching {
            val root = Json.parseToJsonElement(text).jsonObject
            val entries = root.getValue("tracks").jsonArray.take(500).map { entry ->
                val row = entry.jsonObject
                val id = row.getValue("id").jsonPrimitive.content
                require(id.matches(Regex("[A-Za-z0-9_-]{11}")) || id.startsWith("local:"))
                Track(id, row.getValue("title").jsonPrimitive.content, row.getValue("artist").jsonPrimitive.content,
                    row.getValue("artwork").jsonPrimitive.content)
            }
            val index = root.getValue("index").jsonPrimitive.int
            if (index !in entries.indices) return null
            SavedQueue(entries, index, root.getValue("position").jsonPrimitive.long.coerceAtLeast(0),
                root.getValue("shuffle").jsonPrimitive.boolean, root.getValue("repeat").jsonPrimitive.int.coerceIn(0, 2),
                root["radio"]?.jsonPrimitive?.contentOrNull?.takeIf { it.length == 36 })
        }.getOrNull()
    }
}

internal class PlaybackQueueStore(context: Context) {
    private val file = AtomicFile(File(context.filesDir, "playback-queue.json"))

    suspend fun read(): SavedQueue? = withContext(Dispatchers.IO) {
        runCatching {
            if (file.baseFile.length() > 2_000_000) return@runCatching null
            SavedQueue.decode(file.readFully().toString(Charsets.UTF_8))
        }.getOrNull()
    }

    fun write(queue: SavedQueue?) {
        if (queue == null) { file.delete(); return }
        val output = file.startWrite()
        try {
            output.write(queue.encode().toByteArray(Charsets.UTF_8))
            file.finishWrite(output)
        } catch (e: Exception) {
            file.failWrite(output)
            throw e
        }
    }
}

private const val radioKey = "app.ytmdesk.android.radio"
internal val MediaItem.radio get() = mediaMetadata.extras?.getString(radioKey)

internal fun Track.mediaItem(uri: String? = null, radio: String? = null): MediaItem = MediaItem.Builder().setMediaId(id)
    .setMediaMetadata(MediaMetadata.Builder().setTitle(title).setDisplayTitle(title).setArtist(artist).setSubtitle(artist)
        .setArtworkUri(artwork.takeIf { it.startsWith("https://") || it.startsWith("file://") }?.let(Uri::parse))
        .setIsBrowsable(false).setIsPlayable(true).setMediaType(MediaMetadata.MEDIA_TYPE_MUSIC)
        .apply { if (radio != null) setExtras(Bundle().apply { putString(radioKey, radio) }) }.build())
    .apply { if (uri != null) setUri(uri) }.build()

internal fun SavedQueue.restoredItems(): List<MediaItem> =
    tracks.map { it.mediaItem("ytmdesk://restore/${it.id}", radio) }

internal fun restoreQueue(player: Player, store: PlaybackQueueStore, scope: CoroutineScope) {
    val writes = Channel<SavedQueue?>(Channel.CONFLATED)
    scope.launch(Dispatchers.IO) {
        for (queue in writes) {
            try { store.write(queue) }
            catch (e: Exception) { Diagnostics.record("queue.save.failed", e) }
        }
    }

    var initialized = false
    var revision = 0
    fun snapshot() {
        if (!initialized || revision == 0) return
        val count = player.mediaItemCount
        val index = player.currentMediaItemIndex
        if (index !in 0 until count) { writes.trySend(null); return }
        val start = (index - 250).coerceAtLeast(0)
        val tracks = (start until minOf(start + 500, count)).map { position ->
            val item = player.getMediaItemAt(position)
            Track(item.mediaId, item.mediaMetadata.title?.toString().orEmpty(), item.mediaMetadata.artist?.toString().orEmpty(),
                item.mediaMetadata.artworkUri?.toString().orEmpty())
        }
        writes.trySend(SavedQueue(tracks, index - start, player.currentPosition.coerceAtLeast(0),
            player.shuffleModeEnabled, player.repeatMode, player.currentMediaItem?.radio))
    }

    player.addListener(object : Player.Listener {
        override fun onEvents(player: Player, events: Player.Events) {
            if (events.contains(Player.EVENT_TIMELINE_CHANGED)) revision++
            if (events.containsAny(Player.EVENT_TIMELINE_CHANGED, Player.EVENT_POSITION_DISCONTINUITY, Player.EVENT_MEDIA_ITEM_TRANSITION,
                    Player.EVENT_PLAY_WHEN_READY_CHANGED, Player.EVENT_SHUFFLE_MODE_ENABLED_CHANGED, Player.EVENT_REPEAT_MODE_CHANGED))
                snapshot()
        }
    })
    scope.launch {
        val saved = store.read()
        if (saved != null && revision == 0 && player.mediaItemCount == 0) {
            player.setMediaItems(saved.restoredItems(), saved.index, saved.position)
            player.shuffleModeEnabled = saved.shuffle
            player.repeatMode = saved.repeat
        }
        initialized = true
        snapshot()
        while (isActive) {
            delay(7_000)
            if (player.isPlaying) snapshot()
        }
    }
}
