package app.ytmdesk.android.core

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.concurrent.TimeUnit

internal data class ReleaseUpdateInfo(
    val versionTag: String,
    val changelog: String,
    val htmlUrl: String,
    val apkDownloadUrl: String?,
    val isPrerelease: Boolean,
)

internal class AppUpdateChecker(private val context: Context) {
    private val http = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .build()

    private val downloadHttp = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(180, TimeUnit.SECONDS)
        .callTimeout(300, TimeUnit.SECONDS)
        .build()

    private val prefs by lazy {
        context.getSharedPreferences("ytm_update_prefs", Context.MODE_PRIVATE)
    }

    fun isSkipped(versionTag: String): Boolean =
        prefs.getString("skipped_version", null) == versionTag.trim()

    fun skipVersion(versionTag: String) {
        prefs.edit().putString("skipped_version", versionTag.trim()).apply()
    }

    fun currentVersion(): String = runCatching {
        context.packageManager.getPackageInfo(context.packageName, 0).versionName.orEmpty()
    }.getOrDefault("1.1.1")

    suspend fun checkForUpdates(includeBeta: Boolean): ReleaseUpdateInfo? = withContext(Dispatchers.IO) {
        val req = Request.Builder()
            .url("https://api.github.com/repos/zuucha-gg/ytm-desk-android/releases")
            .header("Accept", "application/vnd.github+json")
            .header("User-Agent", "YTM-Desk-Next-Android")
            .build()
        http.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) error("检查更新失败 (HTTP ${resp.code})")
            val body = resp.body.string()
            val arr = JSONArray(body)
            val cur = parseSemVer(currentVersion())
            val curTagClean = currentVersion().trim().removePrefix("v").removePrefix("V")
            fun toInfo(obj: JSONObject, pre: Boolean): ReleaseUpdateInfo {
                val assets = obj.optJSONArray("assets")
                var apkUrl: String? = null
                if (assets != null) {
                    for (a in 0 until assets.length()) {
                        val asset = assets.getJSONObject(a)
                        val name = asset.optString("name")
                        if (name.endsWith(".apk", ignoreCase = true)) {
                            apkUrl = asset.optString("browser_download_url")
                            break
                        }
                    }
                }
                return ReleaseUpdateInfo(
                    versionTag = obj.optString("tag_name").trim(),
                    changelog = obj.optString("body").take(800),
                    htmlUrl = obj.optString("html_url"),
                    apkDownloadUrl = apkUrl,
                    isPrerelease = pre,
                )
            }
            // Pass 1: strictly newer SemVer release
            for (i in 0 until arr.length()) {
                val obj = arr.getJSONObject(i)
                if (obj.optBoolean("draft", false)) continue
                val pre = obj.optBoolean("prerelease", false)
                if (pre && !includeBeta) continue
                val tag = obj.optString("tag_name").trim()
                val remote = parseSemVer(tag)
                if (compareSemVer(remote, cur) > 0) {
                    return@withContext toInfo(obj, pre)
                }
            }
            // Pass 2: fallback to /releases/latest in case GitHub /releases list index lags behind
            runCatching {
                val latestReq = Request.Builder()
                    .url("https://api.github.com/repos/zuucha-gg/ytm-desk-android/releases/latest")
                    .header("Accept", "application/vnd.github+json")
                    .header("User-Agent", "YTM-Desk-Next-Android")
                    .build()
                http.newCall(latestReq).execute().use { lr ->
                    if (lr.isSuccessful) {
                        val obj = JSONObject(lr.body.string())
                        if (!obj.optBoolean("draft", false)) {
                            val tag = obj.optString("tag_name").trim()
                            if (compareSemVer(parseSemVer(tag), cur) > 0) {
                                return@withContext toInfo(obj, obj.optBoolean("prerelease", false))
                            }
                        }
                    }
                }
            }
            // Pass 3: if Preview channel enabled, surface latest non-draft pre-release even if SemVer <= current
            if (includeBeta) {
                for (i in 0 until arr.length()) {
                    val obj = arr.getJSONObject(i)
                    if (obj.optBoolean("draft", false)) continue
                    if (!obj.optBoolean("prerelease", false)) continue
                    val tag = obj.optString("tag_name").trim()
                    val cleanTag = tag.removePrefix("v").removePrefix("V")
                    if (tag.isNotEmpty() && !cleanTag.equals(curTagClean, ignoreCase = true)) {
                        return@withContext toInfo(obj, true)
                    }
                }
            }
            null
        }
    }

    suspend fun downloadAndInstall(apkUrl: String): Boolean = withContext(Dispatchers.IO) {
        val req = Request.Builder().url(apkUrl).build()
        val file = File(context.cacheDir, "ytm-desk-update.apk")
        downloadHttp.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) error("下载安装包失败 (HTTP ${resp.code})")
            resp.body.byteStream().use { input ->
                file.outputStream().use { out -> input.copyTo(out) }
            }
        }
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        withContext(Dispatchers.Main) {
            context.startActivity(intent)
        }
        true
    }

    internal companion object {
        fun parseSemVer(raw: String): List<Int> {
            val cleaned = raw.trim().removePrefix("v").removePrefix("V").substringBefore('-')
            return cleaned.split('.').mapNotNull { it.toIntOrNull() }
        }

        fun compareSemVer(a: List<Int>, b: List<Int>): Int {
            val max = maxOf(a.size, b.size)
            for (i in 0 until max) {
                val av = a.getOrElse(i) { 0 }
                val bv = b.getOrElse(i) { 0 }
                if (av != bv) return av.compareTo(bv)
            }
            return 0
        }
    }
}
