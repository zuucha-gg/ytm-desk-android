package app.ytmdesk.android.playback

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.provider.DocumentsContract
import android.provider.MediaStore
import androidx.core.content.ContextCompat
import app.ytmdesk.android.DeskPreferences
import app.ytmdesk.android.catalog.Track
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap

internal class LocalMusicLibrary(
    private val context: Context,
    private val preferences: DeskPreferences,
) {
    private val uris = ConcurrentHashMap<String, Uri>()
    private val tracksState = MutableStateFlow<List<Track>>(emptyList())
    val tracks = tracksState.asStateFlow()
    private val scanLock = Mutex()

    fun hasAudioPermission(): Boolean {
        val permission = if (Build.VERSION.SDK_INT >= 33) {
            Manifest.permission.READ_MEDIA_AUDIO
        } else {
            Manifest.permission.READ_EXTERNAL_STORAGE
        }
        return ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED
    }

    fun uriFor(trackId: String): Uri? {
        if (!trackId.startsWith("local:")) return null
        uris[trackId]?.let { return it }
        val suffix = trackId.removePrefix("local:")
        val mediaId = suffix.toLongOrNull()
        if (mediaId != null) {
            return ContentUris.withAppendedId(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, mediaId)
                .also { uris[trackId] = it }
        }
        return null
    }

    suspend fun scan(): List<Track> = withContext(Dispatchers.IO) {
        scanLock.withLock {
            val found = linkedMapOf<String, Track>()
            val resolvedUris = hashMapOf<String, Uri>()

            if (hasAudioPermission()) {
                queryMediaStore(found, resolvedUris)
            }
            for (folderStr in preferences.state.value.localMusicFolders) {
                val treeUri = runCatching { Uri.parse(folderStr) }.getOrNull() ?: continue
                runCatching { querySafTree(treeUri, found, resolvedUris, depth = 0) }
            }

            uris.clear()
            uris.putAll(resolvedUris)
            val sorted = found.values.sortedBy { it.title.lowercase() }
            tracksState.value = sorted
            sorted
        }
    }

    private fun queryMediaStore(out: MutableMap<String, Track>, uriOut: MutableMap<String, Uri>) {
        val projection = arrayOf(
            MediaStore.Audio.Media._ID,
            MediaStore.Audio.Media.TITLE,
            MediaStore.Audio.Media.ARTIST,
            MediaStore.Audio.Media.ALBUM,
            MediaStore.Audio.Media.ALBUM_ID,
            MediaStore.Audio.Media.DURATION,
            MediaStore.Audio.Media.IS_MUSIC,
            MediaStore.Audio.Media.DISPLAY_NAME,
        )
        val sortOrder = "${MediaStore.Audio.Media.TITLE} COLLATE NOCASE ASC"
        context.contentResolver.query(
            MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
            projection,
            null,
            null,
            sortOrder,
        )?.use { cursor ->
            val idIdx = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media._ID)
            val titleIdx = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.TITLE)
            val artistIdx = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ARTIST)
            val albumIdx = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM)
            val albumIdIdx = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM_ID)
            val durIdx = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DURATION)
            val musicIdx = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.IS_MUSIC)
            val nameIdx = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DISPLAY_NAME)

            while (cursor.moveToNext()) {
                val durMs = cursor.getLong(durIdx)
                val isMusic = cursor.getInt(musicIdx) != 0
                if (!isMusic && durMs < 15_000L) continue
                val mediaId = cursor.getLong(idIdx)
                val id = "local:$mediaId"
                val contentUri = ContentUris.withAppendedId(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, mediaId)
                val rawTitle = cursor.getString(titleIdx).orEmpty().trim()
                val displayName = cursor.getString(nameIdx).orEmpty().substringBeforeLast('.').trim()
                val title = rawTitle.ifBlank { displayName.ifBlank { "未知曲目" } }
                val rawArtist = cursor.getString(artistIdx).orEmpty().trim()
                val baseArtist = if (rawArtist == "<unknown>" || rawArtist.isBlank()) "本地音乐" else rawArtist
                val album = cursor.getString(albumIdx).orEmpty().trim().takeUnless { it == "<unknown>" }.orEmpty()
                val albumId = cursor.getLong(albumIdIdx)
                val artwork = if (albumId > 0L) "content://media/external/audio/albumart/$albumId" else ""
                val durSec = (durMs / 1000L).coerceAtLeast(0L)
                val duration = if (durSec > 0L) "%d:%02d".format(durSec / 60, durSec % 60) else ""
                val artistLabel = listOfNotNull(baseArtist, album.takeIf { it.isNotBlank() }, duration.takeIf { it.isNotBlank() }).joinToString(" · ")
                uriOut[id] = contentUri
                out[id] = Track(id = id, title = title, artist = artistLabel, artwork = artwork)
            }
        }
    }

    private fun querySafTree(
        treeUri: Uri,
        out: MutableMap<String, Track>,
        uriOut: MutableMap<String, Uri>,
        parentDocId: String = DocumentsContract.getTreeDocumentId(treeUri),
        depth: Int,
    ) {
        if (depth > 3 || out.size >= 2000) return
        val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, parentDocId)
        val projection = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE,
        )
        context.contentResolver.query(childrenUri, projection, null, null, null)?.use { cursor ->
            val idCol = cursor.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
            val nameCol = cursor.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
            val mimeCol = cursor.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_MIME_TYPE)
            while (cursor.moveToNext() && out.size < 2000) {
                val docId = cursor.getString(idCol) ?: continue
                val name = cursor.getString(nameCol).orEmpty()
                val mime = cursor.getString(mimeCol).orEmpty()
                if (mime == DocumentsContract.Document.MIME_TYPE_DIR) {
                    querySafTree(treeUri, out, uriOut, docId, depth + 1)
                    continue
                }
                val isAudio = mime.startsWith("audio/") || AUDIO_EXTS.any { name.lowercase().endsWith(it) }
                if (!isAudio) continue
                val docUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId)
                val key = "local:saf_${shortHash(docUri.toString())}"
                val meta = extractMetadata(docUri, name)
                uriOut[key] = docUri
                out[key] = meta.copy(id = key)
            }
        }
    }

    private fun extractMetadata(uri: Uri, fallbackName: String): Track {
        val stem = fallbackName.substringBeforeLast('.').trim()
        val parts = stem.split(" - ", limit = 2)
        val fallbackArtist = if (parts.size == 2) parts[0].trim() else "本地文件"
        val fallbackTitle = if (parts.size == 2) parts[1].trim() else stem.ifBlank { "未知音频" }
        return runCatching {
            val retriever = MediaMetadataRetriever()
            try {
                retriever.setDataSource(context, uri)
                val title = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE)?.trim().orEmpty().ifBlank { fallbackTitle }
                val artist = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST)?.trim().orEmpty().ifBlank { fallbackArtist }
                val album = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUM)?.trim().orEmpty()
                val durMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
                val durSec = (durMs / 1000L).coerceAtLeast(0L)
                val duration = if (durSec > 0L) "%d:%02d".format(durSec / 60, durSec % 60) else ""
                val artistLabel = listOfNotNull(artist, album.takeIf { it.isNotBlank() }, duration.takeIf { it.isNotBlank() }).joinToString(" · ")
                Track(id = "", title = title, artist = artistLabel, artwork = "")
            } finally {
                retriever.release()
            }
        }.getOrElse {
            Track(id = "", title = fallbackTitle, artist = fallbackArtist)
        }
    }

    private fun shortHash(input: String): String {
        val digest = MessageDigest.getInstance("SHA-1").digest(input.toByteArray(Charsets.UTF_8))
        return digest.take(8).joinToString("") { "%02x".format(it) }
    }

    companion object {
        private val AUDIO_EXTS = listOf(".mp3", ".flac", ".m4a", ".aac", ".ogg", ".opus", ".wav", ".wma")
    }
}
