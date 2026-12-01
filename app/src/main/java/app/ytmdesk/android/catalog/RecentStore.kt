package app.ytmdesk.android.catalog

import android.content.Context
import android.util.AtomicFile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.*
import java.io.File

class RecentStore(context: Context) {
    private val target = AtomicFile(File(context.filesDir, "recent.json"))
    private val lock = Mutex()
    suspend fun read(): List<Track> = withContext(Dispatchers.IO) { lock.withLock { readInternal() } }
    private fun readInternal(): List<Track> = runCatching {
        Json.parseToJsonElement(target.openRead().use { it.readBytes().toString(Charsets.UTF_8) }).jsonArray.take(500).map { item ->
            val row = item.jsonObject
            Track(row.getValue("id").jsonPrimitive.content, row.getValue("title").jsonPrimitive.content,
                row.getValue("artist").jsonPrimitive.content, row["artwork"]?.jsonPrimitive?.content.orEmpty())
        }
    }.getOrDefault(emptyList())
    suspend fun record(track: Track): List<Track> = withContext(Dispatchers.IO) {
        lock.withLock {
            val rows = (listOf(track) + readInternal().filterNot { it.id == track.id }).take(500)
            val data = buildJsonArray { rows.forEach { row -> add(buildJsonObject { put("id", row.id); put("title", row.title); put("artist", row.artist); put("artwork", row.artwork) }) } }
            val stream = target.startWrite()
            try { stream.write(data.toString().toByteArray()); target.finishWrite(stream) }
            catch (e: Exception) { target.failWrite(stream); throw e }
            rows
        }
    }
}
