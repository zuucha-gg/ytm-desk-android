package app.ytmdesk.android.widget

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import androidx.core.content.ContextCompat
import app.ytmdesk.android.DeskApplication
import app.ytmdesk.android.playback.PlaybackService
import coil3.SingletonImageLoader
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.toBitmap
import java.io.File
import java.io.FileOutputStream
import kotlin.math.min

internal data class WidgetTrackSnapshot(
    val trackId: String = "",
    val title: String = "YTM Desk Next",
    val artist: String = "点击打开播放器",
    val artworkUrl: String = "",
    val playing: Boolean = false,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val lyricLine: String = "",
    val favorited: Boolean = false,
)

internal data class WidgetPlaylistEntry(
    val id: String,
    val title: String,
    val subtitle: String,
    val artworkUrl: String,
)

internal object WidgetStateStore {
    private const val PREFS = "ytm_widget_state_v2"
    private const val COVER_FILE = "widget_last_cover.png"

    @Volatile private var cachedCoverUrl: String = ""
    @Volatile private var cachedCoverBmp: Bitmap? = null

    fun loadTrack(context: Context): WidgetTrackSnapshot {
        val p = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val trackId = p.getString("trackId", "").orEmpty()
        val fav = if (trackId.isNotBlank()) isTrackFavorited(context, trackId) else p.getBoolean("favorited", false)
        return WidgetTrackSnapshot(
            trackId = trackId,
            title = p.getString("title", "").orEmpty().ifBlank { "YTM Desk Next" },
            artist = p.getString("artist", "").orEmpty().ifBlank { "点击打开播放器" },
            artworkUrl = p.getString("artworkUrl", "").orEmpty(),
            playing = p.getBoolean("playing", false),
            positionMs = p.getLong("positionMs", 0L).coerceAtLeast(0L),
            durationMs = p.getLong("durationMs", 0L).coerceAtLeast(0L),
            lyricLine = p.getString("lyricLine", "").orEmpty(),
            favorited = fav,
        )
    }

    fun saveTrack(context: Context, snap: WidgetTrackSnapshot) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString("trackId", snap.trackId)
            .putString("title", snap.title)
            .putString("artist", snap.artist)
            .putString("artworkUrl", snap.artworkUrl)
            .putBoolean("playing", snap.playing)
            .putLong("positionMs", snap.positionMs)
            .putLong("durationMs", snap.durationMs)
            .putString("lyricLine", snap.lyricLine)
            .putBoolean("favorited", snap.favorited)
            .apply()
    }

    fun isTrackFavorited(context: Context, trackId: String): Boolean {
        if (trackId.isBlank()) return false
        val app = context.applicationContext as? DeskApplication ?: return false
        val key = "track:$trackId|"
        return app.preferences.state.value.pinnedShortcuts.any { it.startsWith(key) }
    }

    fun toggleTrackFavorite(context: Context): Boolean {
        val snap = loadTrack(context)
        if (snap.trackId.isBlank()) return false
        val app = context.applicationContext as? DeskApplication ?: return false
        val pinId = "track:${snap.trackId}"
        val cleanTitle = snap.title.replace("|", " ").replace("\n", " ").trim().take(64)
        val cleanArtist = snap.artist.replace("|", " ").replace("\n", " ").trim().take(64)
        val cleanArt = snap.artworkUrl.replace("|", "").replace("\n", "").trim()
        var nowFav = false
        app.preferences.update { opts ->
            val exists = opts.pinnedShortcuts.any { it.startsWith("$pinId|") }
            nowFav = !exists
            val next = if (exists) {
                opts.pinnedShortcuts.filterNot { it.startsWith("$pinId|") }
            } else {
                listOf("$pinId|$cleanTitle|$cleanArtist|$cleanArt") + opts.pinnedShortcuts.take(15)
            }
            opts.copy(pinnedShortcuts = next)
        }
        saveTrack(context, snap.copy(favorited = nowFav))
        return nowFav
    }

    fun getCachedCover(context: Context, expectedUrl: String): Bitmap? {
        if (expectedUrl.isBlank()) return null
        cachedCoverBmp?.takeIf { !it.isRecycled && cachedCoverUrl == expectedUrl }?.let { return it }
        val p = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        if (p.getString("cachedCoverUrl", "") != expectedUrl) return null
        val file = File(context.filesDir, COVER_FILE)
        if (!file.isFile) return null
        val bmp = runCatching { BitmapFactory.decodeFile(file.absolutePath) }.getOrNull() ?: return null
        cachedCoverUrl = expectedUrl
        cachedCoverBmp = bmp
        return bmp
    }

    fun saveCachedCover(context: Context, url: String, bmp: Bitmap) {
        cachedCoverUrl = url
        cachedCoverBmp = bmp
        runCatching {
            val file = File(context.filesDir, COVER_FILE)
            FileOutputStream(file).use { out -> bmp.compress(Bitmap.CompressFormat.PNG, 92, out) }
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                .putString("cachedCoverUrl", url)
                .apply()
        }
    }

    fun savePlaylists(context: Context, items: List<WidgetPlaylistEntry>) {
        val raw = items.take(4).joinToString("\n") { entry ->
            listOf(
                entry.id.replace("|", "").replace("\n", ""),
                entry.title.replace("|", " ").replace("\n", " ").take(48),
                entry.subtitle.replace("|", " ").replace("\n", " ").take(48),
                entry.artworkUrl.replace("|", "").replace("\n", ""),
            ).joinToString("|")
        }
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString("playlists_v2", raw)
            .apply()
    }

    fun loadPlaylists(context: Context): List<WidgetPlaylistEntry> {
        val p = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val raw = p.getString("playlists_v2", "").orEmpty()
        val parsed = raw.split('\n').filter { it.isNotBlank() }.mapNotNull { line ->
            val parts = line.split('|')
            val id = parts.getOrNull(0)?.trim().orEmpty()
            if (id.isBlank()) return@mapNotNull null
            WidgetPlaylistEntry(
                id = id,
                title = parts.getOrNull(1)?.trim().orEmpty().ifBlank { id },
                subtitle = parts.getOrNull(2)?.trim().orEmpty(),
                artworkUrl = parts.getOrNull(3)?.trim().orEmpty(),
            )
        }
        if (parsed.isNotEmpty()) return parsed.take(4)

        // Fallback to pinnedShortcuts in DeskPreferences if not synced yet
        val app = context.applicationContext as? DeskApplication
        val pins = app?.preferences?.state?.value?.pinnedShortcuts.orEmpty()
        return pins.mapNotNull { line ->
            val parts = line.split('|')
            val id = parts.getOrNull(0)?.trim().orEmpty()
            if (id.isBlank() || id.startsWith("track:")) return@mapNotNull null
            WidgetPlaylistEntry(
                id = id,
                title = parts.getOrNull(1)?.trim().orEmpty().ifBlank { id },
                subtitle = parts.getOrNull(2)?.trim().orEmpty(),
                artworkUrl = parts.getOrNull(3)?.trim().orEmpty(),
            )
        }.take(4)
    }

    fun getPlaylistCover(context: Context, index: Int, expectedUrl: String): Bitmap? {
        if (expectedUrl.isBlank()) return null
        val p = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        if (p.getString("pl_cover_url_$index", "") != expectedUrl) return null
        val file = File(context.filesDir, "widget_pl_$index.png")
        if (!file.isFile) return null
        return runCatching { BitmapFactory.decodeFile(file.absolutePath) }.getOrNull()
    }

    fun savePlaylistCover(context: Context, index: Int, url: String, bmp: Bitmap) {
        runCatching {
            val file = File(context.filesDir, "widget_pl_$index.png")
            FileOutputStream(file).use { out -> bmp.compress(Bitmap.CompressFormat.PNG, 90, out) }
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                .putString("pl_cover_url_$index", url)
                .apply()
        }
    }
}

internal object WidgetArtworkRenderer {
    suspend fun fetchBitmap(context: Context, url: String, sizePx: Int = 240): Bitmap? {
        if (url.isBlank()) return null
        return runCatching {
            val loader = SingletonImageLoader.get(context.applicationContext)
            val res = loader.execute(
                ImageRequest.Builder(context.applicationContext)
                    .data(url)
                    .size(sizePx)
                    .allowHardware(false)
                    .build(),
            ) as? SuccessResult
            res?.image?.toBitmap()
        }.getOrNull()
    }

    fun extractRichPalette(bmp: Bitmap?): Pair<Int, Int> {
        if (bmp == null || bmp.isRecycled) {
            return Color.parseColor("#F01F2433") to Color.parseColor("#F4101218")
        }
        val small = Bitmap.createScaledBitmap(bmp, 16, 16, true)
        var bestScore = -1f
        var bestColor = Color.parseColor("#2A3548")
        val hsv = FloatArray(3)
        for (y in 0 until small.height) {
            for (x in 0 until small.width) {
                val px = small.getPixel(x, y)
                if (Color.alpha(px) < 180) continue
                Color.colorToHSV(px, hsv)
                val sat = hsv[1]
                val v = hsv[2]
                // Prefer rich, mid-bright colors without neon clipping
                val score = sat * 2.0f + (1f - kotlin.math.abs(v - 0.55f))
                if (score > bestScore && v > 0.14f) {
                    bestScore = score
                    bestColor = px
                }
            }
        }
        if (small != bmp) small.recycle()
        Color.colorToHSV(bestColor, hsv)
        val topHsv = floatArrayOf(hsv[0], (hsv[1] * 0.72f).coerceIn(0.18f, 0.68f), (hsv[2] * 0.44f).coerceIn(0.18f, 0.34f))
        val botHsv = floatArrayOf((hsv[0] + 14f) % 360f, (hsv[1] * 0.58f).coerceIn(0.14f, 0.52f), 0.11f)
        val top = Color.HSVToColor(242, topHsv)
        val bot = Color.HSVToColor(246, botHsv)
        return top to bot
    }

    fun renderGradientCard(
        widthPx: Int,
        heightPx: Int,
        radiusPx: Float,
        topColor: Int,
        bottomColor: Int,
    ): Bitmap {
        val out = Bitmap.createBitmap(widthPx, heightPx, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        val rect = RectF(0f, 0f, widthPx.toFloat(), heightPx.toFloat())
        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(
                0f, 0f, widthPx.toFloat(), heightPx.toFloat(),
                topColor, bottomColor, Shader.TileMode.CLAMP,
            )
        }
        canvas.drawRoundRect(rect, radiusPx, radiusPx, bgPaint)

        // Soft top-left ambient highlight glow
        val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = RadialGradient(
                widthPx * 0.18f, heightPx * 0.22f, widthPx * 0.62f,
                Color.argb(46, 255, 255, 255), Color.TRANSPARENT,
                Shader.TileMode.CLAMP,
            )
        }
        canvas.drawRoundRect(rect, radiusPx, radiusPx, glowPaint)

        // Hairline translucent glass border
        val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 2f
            color = Color.argb(42, 255, 255, 255)
        }
        val inset = RectF(1f, 1f, widthPx - 1f, heightPx - 1f)
        canvas.drawRoundRect(inset, radiusPx, radiusPx, strokePaint)
        return out
    }

    fun renderRoundedCover(src: Bitmap, sizePx: Int = 200, radiusPx: Float = 28f): Bitmap {
        val out = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        val scale = maxOf(sizePx.toFloat() / src.width, sizePx.toFloat() / src.height)
        val dx = (sizePx - src.width * scale) * 0.5f
        val dy = (sizePx - src.height * scale) * 0.5f
        val matrix = Matrix().apply {
            setScale(scale, scale)
            postTranslate(dx, dy)
        }
        val shader = BitmapShader(src, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply {
            setLocalMatrix(matrix)
        }
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.shader = shader }
        val rect = RectF(0f, 0f, sizePx.toFloat(), sizePx.toFloat())
        canvas.drawRoundRect(rect, radiusPx, radiusPx, paint)

        val border = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 2f
            color = Color.argb(40, 255, 255, 255)
        }
        canvas.drawRoundRect(RectF(1f, 1f, sizePx - 1f, sizePx - 1f), radiusPx, radiusPx, border)
        return out
    }

    fun renderVinylDisc(src: Bitmap?, sizePx: Int = 240, playing: Boolean = false): Bitmap {
        val out = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        val cx = sizePx * 0.46f
        val cy = sizePx * 0.52f
        val radius = min(sizePx * 0.43f, sizePx * 0.43f)

        // Outer drop shadow
        val shadow = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(110, 0, 0, 0)
        }
        canvas.drawCircle(cx, cy + 4f, radius + 3f, shadow)

        // Dark vinyl disc body
        val discPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = RadialGradient(
                cx, cy, radius,
                intArrayOf(Color.parseColor("#FF20222A"), Color.parseColor("#FF101116"), Color.parseColor("#FF1B1D24")),
                floatArrayOf(0.45f, 0.82f, 1f),
                Shader.TileMode.CLAMP,
            )
        }
        canvas.drawCircle(cx, cy, radius, discPaint)

        // Subtle concentric record grooves
        val groovePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 1.1f
            color = Color.argb(26, 255, 255, 255)
        }
        for (i in 1..6) {
            val r = radius * (0.58f + i * 0.062f)
            canvas.drawCircle(cx, cy, r, groovePaint)
        }

        // Diagonal glossy vinyl sheen
        val sheenPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(
                cx - radius, cy - radius, cx + radius, cy + radius,
                intArrayOf(Color.TRANSPARENT, Color.argb(30, 255, 255, 255), Color.TRANSPARENT),
                floatArrayOf(0.28f, 0.50f, 0.72f),
                Shader.TileMode.CLAMP,
            )
        }
        canvas.drawCircle(cx, cy, radius, sheenPaint)

        // Center circular album label
        val labelR = radius * 0.56f
        if (src != null && !src.isRecycled) {
            val diameter = labelR * 2f
            val scale = maxOf(diameter / src.width, diameter / src.height)
            val dx = (cx - labelR) + (diameter - src.width * scale) * 0.5f
            val dy = (cy - labelR) + (diameter - src.height * scale) * 0.5f
            val matrix = Matrix().apply {
                setScale(scale, scale)
                postTranslate(dx, dy)
            }
            val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = BitmapShader(src, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply {
                    setLocalMatrix(matrix)
                }
            }
            canvas.drawCircle(cx, cy, labelR, labelPaint)
        } else {
            val fallback = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#FF2A3142") }
            canvas.drawCircle(cx, cy, labelR, fallback)
        }

        // Inner ring & metallic spindle hole
        val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 2.5f
            color = Color.argb(120, 255, 255, 255)
        }
        canvas.drawCircle(cx, cy, labelR, ring)
        val holeBg = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#FF101218") }
        canvas.drawCircle(cx, cy, radius * 0.11f, holeBg)
        val holeRim = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 2f
            color = Color.argb(150, 220, 226, 238)
        }
        canvas.drawCircle(cx, cy, radius * 0.11f, holeRim)

        // Sleek chrome tonearm (swings onto the vinyl when playing, parks outside when paused)
        val pivotX = sizePx * 0.87f
        val pivotY = sizePx * 0.15f
        val angleDeg = if (playing) 23f else -4f
        canvas.save()
        canvas.rotate(angleDeg, pivotX, pivotY)

        val armShadow = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(90, 0, 0, 0)
            strokeWidth = 6f
            strokeCap = Paint.Cap.ROUND
        }
        val armPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#FFE4E8F0")
            strokeWidth = 4.5f
            strokeCap = Paint.Cap.ROUND
        }
        val tipX = pivotX - sizePx * 0.03f
        val tipY = pivotY + sizePx * 0.44f
        canvas.drawLine(pivotX + 2f, pivotY + 3f, tipX + 2f, tipY + 3f, armShadow)
        canvas.drawLine(pivotX, pivotY, tipX, tipY, armPaint)

        // Cartridge head
        val headPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = if (playing) Color.parseColor("#FF1ED760") else Color.parseColor("#FFB5BDCB")
        }
        canvas.drawRoundRect(
            RectF(tipX - 5.5f, tipY - 3f, tipX + 5.5f, tipY + 12f),
            3f, 3f, headPaint,
        )
        canvas.restore()

        // Tonearm pivot base
        val pivotOuter = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#FF303543") }
        val pivotInner = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#FFD8DEE9") }
        canvas.drawCircle(pivotX, pivotY, sizePx * 0.068f, pivotOuter)
        canvas.drawCircle(pivotX, pivotY, sizePx * 0.034f, pivotInner)

        return out
    }
}

internal object WidgetCommandRelay {
    const val BROADCAST_PLAY_PAUSE = "app.ytmdesk.android.widget.BROADCAST_PLAY_PAUSE"
    const val BROADCAST_NEXT = "app.ytmdesk.android.widget.BROADCAST_NEXT"
    const val BROADCAST_PREV = "app.ytmdesk.android.widget.BROADCAST_PREV"
    const val BROADCAST_FAVORITE = "app.ytmdesk.android.widget.BROADCAST_FAVORITE"

    fun broadcastPendingIntent(
        context: Context,
        receiverClass: Class<*>,
        requestCode: Int,
        action: String,
    ): PendingIntent {
        val intent = Intent(context, receiverClass).setAction(action)
        return PendingIntent.getBroadcast(
            context,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    fun handleBroadcast(context: Context, action: String?): Boolean {
        return when (action) {
            BROADCAST_PLAY_PAUSE -> {
                dispatchToService(context, PlaybackService.ACTION_WIDGET_PLAY_PAUSE)
                true
            }
            BROADCAST_NEXT -> {
                dispatchToService(context, PlaybackService.ACTION_WIDGET_NEXT)
                true
            }
            BROADCAST_PREV -> {
                dispatchToService(context, PlaybackService.ACTION_WIDGET_PREV)
                true
            }
            BROADCAST_FAVORITE -> {
                val nowFav = WidgetStateStore.toggleTrackFavorite(context)
                val snap = WidgetStateStore.loadTrack(context).copy(favorited = nowFav)
                DeskMediaWidgetProvider.updateSnapshot(context, snap)
                true
            }
            else -> false
        }
    }

    private fun dispatchToService(context: Context, serviceAction: String) {
        val intent = Intent(context, PlaybackService::class.java).setAction(serviceAction)
        runCatching {
            ContextCompat.startForegroundService(context, intent)
        }.onFailure {
            runCatching { context.startService(intent) }
        }
    }
}
