package app.ytmdesk.android.core

import android.content.Context
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

internal class DeskBackupManager(private val context: Context) {
    private val backupDir get() = File(context.filesDir, "backups").apply { mkdirs() }

    suspend fun exportJson(): String = withContext(Dispatchers.IO) {
        val root = JSONObject()
        root.put("format", "ytm-desk-backup-v1")
        root.put("exportedAt", System.currentTimeMillis())

        val prefsObj = JSONObject()
        val optsPrefs = context.getSharedPreferences("lyric-display", Context.MODE_PRIVATE)
        optsPrefs.all.forEach { (k, v) ->
            when (v) {
                is Set<*> -> prefsObj.put(k, JSONArray(v.filterIsInstance<String>()))
                else -> if (v != null) prefsObj.put(k, v)
            }
        }
        root.put("preferences", prefsObj)

        val appearance = JSONObject()
        val appPrefs = context.getSharedPreferences("appearance", Context.MODE_PRIVATE)
        appPrefs.all.forEach { (k, v) -> if (v != null) appearance.put(k, v) }
        root.put("appearance", appearance)

        val neteaseLinks = JSONObject()
        val nlPrefs = context.getSharedPreferences("netease-links", Context.MODE_PRIVATE)
        nlPrefs.all.forEach { (k, v) -> if (v != null) neteaseLinks.put(k, v) }
        root.put("neteaseLinks", neteaseLinks)

        val pinnedLyrics = JSONArray()
        File(context.filesDir, "lyrics").listFiles().orEmpty().forEach { file ->
            if (file.extension == "json" && file.length() in 1..1_500_000) {
                runCatching {
                    val obj = JSONObject(file.readText())
                    if (obj.optBoolean("pinned", false)) {
                        obj.put("fileName", file.name)
                        pinnedLyrics.put(obj)
                    }
                }
            }
        }
        root.put("pinnedLyrics", pinnedLyrics)
        root.toString(2)
    }

    suspend fun writeAutoBackup(): File = withContext(Dispatchers.IO) {
        val json = exportJson()
        val target = File(backupDir, "auto-backup.json")
        target.writeText(json, Charsets.UTF_8)
        target
    }

    suspend fun exportToUri(uri: Uri): Int = withContext(Dispatchers.IO) {
        val json = exportJson()
        context.contentResolver.openOutputStream(uri)?.use { out ->
            out.write(json.toByteArray(Charsets.UTF_8))
        } ?: error("无法打开备份写入流")
        json.length
    }

    suspend fun importFromUri(uri: Uri): String = withContext(Dispatchers.IO) {
        val raw = context.contentResolver.openInputStream(uri)?.use { input ->
            input.readBytes().toString(Charsets.UTF_8)
        } ?: error("无法读取备份文件")
        importJson(raw)
    }

    suspend fun importJson(raw: String): String = withContext(Dispatchers.IO) {
        val root = JSONObject(raw)
        require(root.optString("format").startsWith("ytm-desk-backup")) { "不支持的备份格式" }

        var restoredCount = 0
        root.optJSONObject("preferences")?.let { prefsObj ->
            val edit = context.getSharedPreferences("lyric-display", Context.MODE_PRIVATE).edit()
            prefsObj.keys().forEach { k ->
                when (val v = prefsObj.get(k)) {
                    is Boolean -> edit.putBoolean(k, v)
                    is Int -> edit.putInt(k, v)
                    is Long -> edit.putLong(k, v)
                    is Double -> edit.putFloat(k, v.toFloat())
                    is JSONArray -> {
                        val set = (0 until v.length()).mapNotNull { i -> v.optString(i, null) }.toSet()
                        edit.putStringSet(k, set)
                    }
                    is String -> edit.putString(k, v)
                }
                restoredCount++
            }
            edit.apply()
        }

        root.optJSONObject("appearance")?.let { appObj ->
            val edit = context.getSharedPreferences("appearance", Context.MODE_PRIVATE).edit()
            appObj.keys().forEach { k ->
                if (!appObj.isNull(k)) edit.putString(k, appObj.optString(k, ""))
            }
            edit.apply()
        }

        root.optJSONObject("neteaseLinks")?.let { nlObj ->
            val edit = context.getSharedPreferences("netease-links", Context.MODE_PRIVATE).edit()
            nlObj.keys().forEach { k ->
                if (!nlObj.isNull(k)) edit.putString(k, nlObj.optString(k, ""))
            }
            edit.apply()
        }

        var lyricCount = 0
        root.optJSONArray("pinnedLyrics")?.let { arr ->
            val dir = File(context.filesDir, "lyrics").apply { mkdirs() }
            for (i in 0 until arr.length()) {
                val item = arr.optJSONObject(i) ?: continue
                val fileName = item.optString("fileName")
                if (fileName.matches(Regex("[A-Za-z0-9_-]{1,64}\\.json"))) {
                    item.remove("fileName")
                    File(dir, fileName).writeText(item.toString(), Charsets.UTF_8)
                    lyricCount++
                }
            }
        }
        "已恢复 $restoredCount 项配置" + if (lyricCount > 0) " · $lyricCount 份固定歌词" else ""
    }
}
