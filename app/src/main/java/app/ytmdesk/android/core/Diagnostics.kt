package app.ytmdesk.android.core

import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.Build
import androidx.core.content.FileProvider
import app.ytmdesk.android.ui.DeskLanguage
import app.ytmdesk.android.ui.DeskStrings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.CountDownLatch
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit

object Diagnostics {
    private const val MAX_LOG_BYTES = 256 * 1024
    private val lock = Any()
    @Volatile private var target: File? = null
    private var appContext: Context? = null
    private var deviceDetails = ""
    private val writer = ThreadPoolExecutor(1, 1, 10, TimeUnit.SECONDS, ArrayBlockingQueue(32), ThreadPoolExecutor.DiscardOldestPolicy()).apply { allowCoreThreadTimeOut(true) }
    fun initialize(context: Context) {
        if (target != null) return
        appContext = context.applicationContext
        val version = runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull()
        deviceDetails = "schema=2 app=${diagnosticToken(version.orEmpty())} " +
            "manufacturer=${diagnosticToken(Build.MANUFACTURER)} model=${diagnosticToken(Build.MODEL)} " +
            "android=${diagnosticToken(Build.VERSION.RELEASE)} sdk=${Build.VERSION.SDK_INT}"
        target = File(context.filesDir, "diagnostics.log")
        val previousHandler = Thread.getDefaultUncaughtExceptionHandler()
        if (previousHandler != null) Thread.setDefaultUncaughtExceptionHandler { thread, failure ->
            try {
                runCatching { append(eventLine("app.crash", failure)) }
            } finally {
                previousHandler.uncaughtException(thread, failure)
            }
        }
        record("app.start", includeNetwork = true)
    }

    internal fun record(event: String, error: Throwable? = null, operation: String? = null, elapsedMs: Long? = null,
        count: Int? = null, includeNetwork: Boolean = false, http: DiagnosticHttpDetails? = null) {
        require(event.matches(Regex("[a-zA-Z0-9_.]{1,80}")))
        val line = eventLine(event, error, operation, elapsedMs, count,
            if (includeNetwork) network() else null, http)
        writer.execute {
            runCatching { append(line) }
        }
    }

    private fun append(line: String) = synchronized(lock) {
        val file = target ?: return@synchronized
        if (file.length() + line.toByteArray(Charsets.UTF_8).size > MAX_LOG_BYTES) {
            val previous = File(file.parentFile, "diagnostics.previous.log")
            previous.delete()
            if (!file.renameTo(previous)) file.writeText("")
        }
        file.appendText(line)
    }

    private fun network(): String = runCatching {
        val manager = appContext?.getSystemService(ConnectivityManager::class.java) ?: return@runCatching "unknown"
        val caps = manager.getNetworkCapabilities(manager.activeNetwork) ?: return@runCatching "offline"
        val transport = when {
            caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN) -> "vpn"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "wifi"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "mobile"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> "ethernet"
            else -> "other"
        }
        if (caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)) transport else "${transport}_unvalidated"
    }.getOrDefault("unknown")

    private fun readSnapshot(): String {
        val file = checkNotNull(target)
        return buildString {
            appendLine("YTM Desk Android diagnostics")
            appendLine(deviceDetails)
            appendLine("exported_at=${java.time.Instant.now()} network=${network()} event_time=unix_ms")
            synchronized(lock) {
                val previous = File(file.parentFile, "diagnostics.previous.log")
                if (previous.isFile) append(previous.readText())
                if (file.isFile) append(file.readText()) else appendLine("No diagnostic events.")
            }
        }
    }

    fun snapshot(): String = runCatching { readSnapshot() }.getOrElse { "No diagnostic events." }

    suspend fun export(context: Context, destination: Uri) = withContext(Dispatchers.IO) {
        val pending = CountDownLatch(1)
        writer.execute { pending.countDown() }
        pending.await(750, TimeUnit.MILLISECONDS)
        val bytes = readSnapshot().toByteArray(Charsets.UTF_8)
        checkNotNull(context.contentResolver.openOutputStream(destination, "wt")).use { it.write(bytes) }
    }

    fun share(context: Context) {
        val text = snapshot()
        val strings = DeskStrings.load(context, DeskLanguage.load(context))
        val timestamp = LocalDateTime.now().format(DateTimeFormatter.ofPattern("uuuu-MM-dd_HH-mm-ss"))
        val filename = "YTM-Desk-diagnostics-$timestamp.txt"
        try {
            val cacheFile = File(context.cacheDir, filename).apply { writeText(text) }
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", cacheFile)
            val intent = Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_STREAM, uri)
                putExtra(Intent.EXTRA_SUBJECT, strings("YTM Desk 诊断日志"))
                putExtra(Intent.EXTRA_TEXT, text)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(Intent.createChooser(intent, strings("分享诊断日志")).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            })
        } catch (error: Exception) {
            val intent = Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_SUBJECT, strings("YTM Desk 诊断日志"))
                putExtra(Intent.EXTRA_TEXT, text)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(Intent.createChooser(intent, strings("分享诊断日志")).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            })
        }
    }

    suspend fun upload(context: Context): String = withContext(Dispatchers.IO) {
        val text = snapshot()
        val url = URL("https://api.pastes.dev/post")
        val conn = (url.openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            doOutput = true
            connectTimeout = 15000
            readTimeout = 15000
            setRequestProperty("Content-Type", "text/plain; charset=utf-8")
            setRequestProperty("User-Agent", "YTMDesk/1.1")
        }
        conn.outputStream.use { it.write(text.toByteArray(Charsets.UTF_8)) }
        val code = conn.responseCode
        if (code !in 200..299) throw java.io.IOException("服务器返回 HTTP $code")
        val response = conn.inputStream.bufferedReader().readText()
        val key = Regex(""""key"\s*:\s*"([^"]+)"""").find(response)?.groupValues?.get(1)
            ?: throw java.io.IOException("未解析到链接标识: $response")
        val pasteUrl = "https://pastes.dev/$key"

        withContext(Dispatchers.Main) {
            val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
            clipboard.setPrimaryClip(android.content.ClipData.newPlainText("YTM Desk diagnostics URL", pasteUrl))
        }
        pasteUrl
    }
}
