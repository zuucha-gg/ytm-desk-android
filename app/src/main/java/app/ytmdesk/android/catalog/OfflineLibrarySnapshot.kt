package app.ytmdesk.android.catalog

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.*
import java.io.File
import java.io.IOException

internal data class OfflineLibrarySnapshotData(
    val updatedAtMs: Long = 0L,
    val playlists: List<MusicCollection> = emptyList(),
    val likedTracks: List<Track> = emptyList(),
    val collectionTracks: Map<String, List<Track>> = emptyMap(),
) {
    fun clearedForLogout(): OfflineLibrarySnapshotData =
        OfflineLibrarySnapshotData(updatedAtMs = 0L, playlists = emptyList(), likedTracks = emptyList(), collectionTracks = emptyMap())

    fun encode(): String = buildJsonObject {
        put("version", 1)
        put("updatedAtMs", updatedAtMs)
        putJsonArray("playlists") {
            playlists.take(MAX_PLAYLISTS).forEach { col ->
                addJsonObject {
                    put("id", col.id)
                    put("title", col.title)
                    put("subtitle", col.subtitle)
                    put("artwork", col.artwork)
                    put("artist", col.artist)
                    col.browseParams?.let { put("browseParams", it) }
                }
            }
        }
        putJsonArray("likedTracks") {
            likedTracks.take(MAX_TRACKS_PER_LIST).forEach { track ->
                addJsonObject {
                    put("id", track.id)
                    put("title", track.title)
                    put("artist", track.artist)
                    put("artwork", track.artwork)
                }
            }
        }
        putJsonObject("collectionTracks") {
            collectionTracks.entries.take(MAX_COLLECTIONS).forEach { (key, tracks) ->
                putJsonArray(key) {
                    tracks.take(MAX_TRACKS_PER_LIST).forEach { track ->
                        addJsonObject {
                            put("id", track.id)
                            put("title", track.title)
                            put("artist", track.artist)
                            put("artwork", track.artwork)
                        }
                    }
                }
            }
        }
    }.toString()

    companion object {
        private const val MAX_PLAYLISTS = 200
        private const val MAX_COLLECTIONS = 120
        private const val MAX_TRACKS_PER_LIST = 1_000
        private const val MAX_FILE_BYTES = 12_000_000L

        fun decode(text: String): OfflineLibrarySnapshotData? = runCatching {
            val root = Json.parseToJsonElement(text).jsonObject
            val updatedAt = root["updatedAtMs"]?.jsonPrimitive?.longOrNull ?: 0L
            val playlists = root["playlists"]?.jsonArray.orEmpty().take(MAX_PLAYLISTS).mapNotNull { el ->
                val obj = el as? JsonObject ?: return@mapNotNull null
                val id = obj["id"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
                val title = obj["title"]?.jsonPrimitive?.contentOrNull.orEmpty()
                val subtitle = obj["subtitle"]?.jsonPrimitive?.contentOrNull.orEmpty()
                val artwork = obj["artwork"]?.jsonPrimitive?.contentOrNull.orEmpty()
                val artist = obj["artist"]?.jsonPrimitive?.contentOrNull.orEmpty()
                val params = obj["browseParams"]?.jsonPrimitive?.contentOrNull
                MusicCollection(id, title, subtitle, artwork, artist, params)
            }
            fun parseTrackList(arr: JsonArray?): List<Track> = arr.orEmpty().take(MAX_TRACKS_PER_LIST).mapNotNull { el ->
                val obj = el as? JsonObject ?: return@mapNotNull null
                val id = obj["id"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
                Track(
                    id = id,
                    title = obj["title"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                    artist = obj["artist"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                    artwork = obj["artwork"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                )
            }
            val liked = parseTrackList(root["likedTracks"] as? JsonArray)
            val cols = linkedMapOf<String, List<Track>>()
            (root["collectionTracks"] as? JsonObject)?.entries?.take(MAX_COLLECTIONS)?.forEach { (key, value) ->
                if (key.isNotBlank() && value is JsonArray) {
                    cols[key] = parseTrackList(value)
                }
            }
            OfflineLibrarySnapshotData(updatedAt, playlists, liked, cols)
        }.getOrNull()

        internal fun readFromFile(file: File): OfflineLibrarySnapshotData {
            if (!file.isFile || file.length() !in 1..MAX_FILE_BYTES) return OfflineLibrarySnapshotData()
            return runCatching { decode(file.readText(Charsets.UTF_8)) }.getOrNull() ?: OfflineLibrarySnapshotData()
        }

        internal fun writeAtomically(file: File, data: OfflineLibrarySnapshotData) {
            val parent = file.parentFile
            if (parent != null && !parent.exists()) parent.mkdirs()
            val temp = File(parent, "${file.name}.tmp")
            val bytes = data.encode().toByteArray(Charsets.UTF_8)
            try {
                temp.outputStream().use { out ->
                    out.write(bytes)
                    out.fd.sync()
                }
                if (file.exists() && !temp.renameTo(file)) {
                    // Fallback on Windows/filesystems where renameTo does not overwrite existing targets
                    file.writeBytes(bytes)
                    temp.delete()
                } else if (!file.exists()) {
                    if (!temp.renameTo(file)) {
                        throw IOException("Failed to move snapshot into place: ${file.absolutePath}")
                    }
                }
            } catch (e: Exception) {
                temp.delete()
                throw e
            }
        }
    }
}

internal class OfflineLibrarySnapshotStore(private val file: File) {
    private val lock = Mutex()
    @Volatile
    private var cached: OfflineLibrarySnapshotData? = null

    suspend fun read(): OfflineLibrarySnapshotData = withContext(Dispatchers.IO) {
        cached?.let { return@withContext it }
        lock.withLock {
            cached ?: OfflineLibrarySnapshotData.readFromFile(file).also { cached = it }
        }
    }

    suspend fun savePlaylists(playlists: List<MusicCollection>) = update { current ->
        current.copy(
            updatedAtMs = System.currentTimeMillis(),
            playlists = playlists.distinctBy { it.key },
        )
    }

    suspend fun saveLikedTracks(tracks: List<Track>) = update { current ->
        current.copy(
            updatedAtMs = System.currentTimeMillis(),
            likedTracks = tracks.distinctBy { it.id },
            collectionTracks = current.collectionTracks + ("VLLM" to tracks.distinctBy { it.id }),
        )
    }

    suspend fun saveCollectionTracks(collectionKey: String, tracks: List<Track>) = update { current ->
        val deduped = tracks.distinctBy { it.id }
        val nextLiked = if (collectionKey == "VLLM") deduped else current.likedTracks
        current.copy(
            updatedAtMs = System.currentTimeMillis(),
            likedTracks = nextLiked,
            collectionTracks = current.collectionTracks + (collectionKey to deduped),
        )
    }

    suspend fun clearAccountData() = withContext(Dispatchers.IO) {
        lock.withLock {
            val empty = OfflineLibrarySnapshotData()
            cached = empty
            runCatching {
                if (file.exists()) file.delete()
                val tmp = File(file.parentFile, "${file.name}.tmp")
                if (tmp.exists()) tmp.delete()
            }
        }
    }

    private suspend fun update(transform: (OfflineLibrarySnapshotData) -> OfflineLibrarySnapshotData) =
        withContext(Dispatchers.IO) {
            lock.withLock {
                val base = cached ?: OfflineLibrarySnapshotData.readFromFile(file)
                val next = transform(base)
                cached = next
                runCatching { OfflineLibrarySnapshotData.writeAtomically(file, next) }
            }
        }
}
