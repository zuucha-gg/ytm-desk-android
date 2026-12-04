package app.ytmdesk.android.connect

import app.ytmdesk.android.catalog.Track
import kotlinx.serialization.json.*

data class RemoteQueueEntry(val track: Track, val index: Int, val selected: Boolean)
data class RemoteQueue(val entries: List<RemoteQueueEntry>, val shuffle: Boolean?, val repeat: Int?) {
    companion object {
        fun parse(raw: String): RemoteQueue {
            val root = Json.parseToJsonElement(raw).jsonObject
            val entries = (root["items"] as? JsonArray).orEmpty().take(1000).mapNotNull { element ->
                val row = element as? JsonObject ?: return@mapNotNull null
                val id = row["id"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
                val index = row["index"]?.jsonPrimitive?.intOrNull ?: return@mapNotNull null
                if (!id.matches(Regex("[A-Za-z0-9_-]{11}")) || index !in 0..5000) return@mapNotNull null
                RemoteQueueEntry(Track(id, row["title"]?.jsonPrimitive?.contentOrNull.orEmpty(), row["artist"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                    "https://i.ytimg.com/vi/$id/hqdefault.jpg"), index, row["selected"]?.jsonPrimitive?.booleanOrNull == true)
            }.distinctBy { it.index }
            val options = root["options"] as? JsonObject
            val shuffle = (options?.get("shuffle") as? JsonObject)?.get("pressed")?.jsonPrimitive?.booleanOrNull
            val repeat = options?.get("repeat") as? JsonObject
            val mode = repeat?.get("mode")?.jsonPrimitive?.contentOrNull
            val repeatMode = when {
                mode == "one" -> 1
                repeat?.get("pressed")?.jsonPrimitive?.booleanOrNull == true -> 2
                repeat?.get("pressed")?.jsonPrimitive?.booleanOrNull == false -> 0
                else -> null
            }
            return RemoteQueue(entries, shuffle, repeatMode)
        }
    }
}
