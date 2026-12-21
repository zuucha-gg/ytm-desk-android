package app.ytmdesk.android.ui

import android.annotation.SuppressLint
import android.app.Service
import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.IBinder
import android.os.SystemClock
import android.provider.Settings
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import app.ytmdesk.android.DeskApplication
import app.ytmdesk.android.DeskOptions
import app.ytmdesk.android.lyrics.LrcParser
import app.ytmdesk.android.lyrics.Lyrics
import app.ytmdesk.android.lyrics.TimedWord
import coil3.ImageLoader
import coil3.asDrawable
import coil3.request.ImageRequest
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.roundToInt

internal data class FloatingSnapshot(
    val trackId: String? = null,
    val title: String = "",
    val artist: String = "",
    val artwork: String = "",
    val playing: Boolean = false,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val sampledAtMs: Long = 0L,
    val playbackRate: Double = 1.0,
    val lyrics: Lyrics? = null,
    val translations: Map<Int, String> = emptyMap(),
    val romanizations: Map<Int, String> = emptyMap(),
    val offsetMs: Int = 0,
    val offsetSource: String = "",
) {
    fun currentPositionMs(): Long {
        if (!playing || sampledAtMs <= 0L) return positionMs.coerceAtLeast(0L)
        val elapsed = ((SystemClock.elapsedRealtime() - sampledAtMs).coerceAtLeast(0L) * playbackRate).roundToInt()
        val raw = positionMs + elapsed
        return if (durationMs > 0L) raw.coerceIn(0L, durationMs) else raw.coerceAtLeast(0L)
    }
}

internal class FloatingOverlayService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private lateinit var wm: WindowManager
    private lateinit var desk: DeskApplication
    private lateinit var imageLoader: ImageLoader

    private var lyricsView: LinearLayout? = null
    private var lyricsParams: WindowManager.LayoutParams? = null
    private var lyricsTextBox: LinearLayout? = null
    private var lyricsPrimaryView: SweepOverlayView? = null
    private var lyricsRomView: SweepOverlayView? = null
    private var lyricsSubTv: TextView? = null
    private var lyricsControlsWrapper: LinearLayout? = null
    private var lyricsDrawer: LinearLayout? = null
    private var lyricsSettingsToggle: TextView? = null
    private var lyricsSettingsOpen = false
    private var lyricsDrawerBelow = false
    private var lyricsMetaLabel: TextView? = null
    private var lyricsOffsetLabel: TextView? = null
    private var lyricsTransBtn: TextView? = null
    private var lyricsRomBtn: TextView? = null
    private var cachedFontKey: Pair<String, String>? = null
    private var cachedBaseTf: Typeface = Typeface.DEFAULT
    private var cachedBoldTf: Typeface = Typeface.DEFAULT_BOLD
    private var lastLyricsStyleKey: String? = null
    private var activeLineHasSweep = false

    private var widgetView: LinearLayout? = null
    private var widgetParams: WindowManager.LayoutParams? = null
    private var widgetCoverIv: ImageView? = null
    private var widgetTitleTv: TextView? = null
    private var widgetArtistTv: TextView? = null
    private var widgetStatusTv: TextView? = null
    private var widgetTimeTv: TextView? = null
    private var widgetProgress: ProgressBar? = null
    private var widgetToolbar: LinearLayout? = null
    private var widgetToolsDrawer: LinearLayout? = null
    private var widgetToolsOpen = false
    private var widgetToolsBtn: TextView? = null
    private var widgetWidthLabel: TextView? = null
    private var widgetFontLabel: TextView? = null
    private var widgetOpacityLabel: TextView? = null
    private var widgetBgLabel: TextView? = null
    private var widgetCoverToggle: TextView? = null
    private var widgetProgressToggle: TextView? = null
    private var cachedLang: DeskLanguage? = null
    private var cachedStrings: DeskStrings? = null
    private val localizedViews = mutableListOf<Pair<TextView, String>>()

    private fun tr(key: String): String {
        val lang = DeskLanguage.load(this)
        val loaded = cachedStrings
        val strings = if (loaded != null && cachedLang == lang) {
            loaded
        } else {
            val fresh = DeskStrings.load(this, lang)
            cachedLang = lang
            cachedStrings = fresh
            val it = localizedViews.iterator()
            while (it.hasNext()) {
                val (tv, k) = it.next()
                if (!tv.isAttachedToWindow) {
                    it.remove()
                } else {
                    tv.text = fresh(k)
                }
            }
            fresh
        }
        return strings(key)
    }
    private var loadedArtworkUrl = ""

    private var tickerJob: Job? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        desk = application as DeskApplication
        wm = getSystemService(WINDOW_SERVICE) as WindowManager
        imageLoader = ImageLoader(this)

        scope.launch {
            kotlinx.coroutines.flow.combine(desk.preferences.state, desk.appForeground) { opts, fg -> opts to fg }
                .collectLatest { (opts, fg) ->
                    if (!Settings.canDrawOverlays(this@FloatingOverlayService) || (!opts.overlayEnabled && !opts.nowWidgetEnabled)) {
                        removeLyricsView()
                        removeWidgetView()
                        stopSelf()
                        return@collectLatest
                    }
                    val showLyrics = opts.overlayEnabled && !(opts.overlayAutoHideInApp && fg)
                    if (showLyrics) ensureLyricsView(opts) else removeLyricsView()
                    if (opts.nowWidgetEnabled) ensureWidgetView(opts) else removeWidgetView()
                    updateOverlays(opts, desk.floatingState.value)
                }
        }
        scope.launch {
            desk.floatingState.collect { snap ->
                updateOverlays(desk.preferences.state.value, snap)
            }
        }
        tickerJob = scope.launch {
            while (isActive) {
                val snap = desk.floatingState.value
                val opts = desk.preferences.state.value
                val showLyrics = opts.overlayEnabled && !(opts.overlayAutoHideInApp && desk.appForeground.value)
                if ((showLyrics || opts.nowWidgetEnabled) && (snap.playing || snap.lyrics != null)) {
                    updateOverlays(opts, snap)
                }
                delay(when {
                    snap.playing && showLyrics && activeLineHasSweep -> if (opts.performanceMode) 33L else 16L
                    snap.playing && showLyrics -> 120L
                    snap.playing -> 250L
                    else -> 400L
                })
            }
        }
    }

    private fun dp(v: Int): Int = TypedValue.applyDimension(
        TypedValue.COMPLEX_UNIT_DIP, v.toFloat(), resources.displayMetrics
    ).roundToInt()

    private fun screenMetrics() = resources.displayMetrics

    /** Border-adaptive clamping: keeps at least minVisible dp inside screen horizontally & vertically. */
    private fun clampCenteredX(x: Int, widthPx: Int): Int {
        val screenW = screenMetrics().widthPixels
        val minVis = dp(60).coerceAtMost(widthPx / 2)
        val minX = minVis - (screenW + widthPx) / 2
        val maxX = (screenW + widthPx) / 2 - minVis
        return x.coerceIn(minX, maxX.coerceAtLeast(minX))
    }

    private fun clampStartX(x: Int, widthPx: Int): Int {
        val screenW = screenMetrics().widthPixels
        val minVis = dp(60).coerceAtMost(widthPx / 2)
        val minX = -(widthPx - minVis).coerceAtLeast(0)
        val maxX = (screenW - minVis).coerceAtLeast(0)
        return x.coerceIn(minX, maxX)
    }

    private fun clampYPartial(y: Int, heightEstimate: Int): Int {
        val screenH = screenMetrics().heightPixels
        val minVis = dp(36)
        val minY = -(heightEstimate - minVis).coerceAtLeast(0)
        val maxY = (screenH - minVis).coerceAtLeast(40)
        return y.coerceIn(minY, maxY)
    }

    private fun alignGravity(align: String): Int = when (align) {
        "left" -> Gravity.START
        "right" -> Gravity.END
        else -> Gravity.CENTER_HORIZONTAL
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun ensureLyricsView(opts: DeskOptions) {
        val maxWidthPx = (screenMetrics().widthPixels * (opts.overlayWidthPct.coerceIn(55, 100) / 100f)).roundToInt()
        val flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
            WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
            (if (opts.overlayLocked) WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE else 0)

        if (lyricsView == null) {
            val container = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
                setPadding(dp(8), dp(6), dp(8), dp(6))
            }

            val controls = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
            }
            val bar = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(8), dp(5), dp(8), dp(5))
                background = GradientDrawable().apply {
                    setColor(Color.argb(215, 16, 18, 24))
                    cornerRadius = dp(999).toFloat()
                    setStroke(dp(1), Color.argb(60, 255, 255, 255))
                }
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { setMargins(0, dp(4), 0, dp(4)) }
            }
            bar.addView(chipButton("锁定穿透", accent = true) {
                lyricsSettingsOpen = false
                desk.preferences.update { it.copy(overlayLocked = true) }
            })
            val toggleBtn = chipButton("▸ 外观", accent = false) {
                lyricsSettingsOpen = !lyricsSettingsOpen
                syncLyricsToolbarState(desk.preferences.state.value, desk.floatingState.value)
            }
            lyricsSettingsToggle = toggleBtn
            bar.addView(toggleBtn)
            bar.addView(chipButton("关闭", accent = false) {
                desk.preferences.update { it.copy(overlayEnabled = false) }
            })

            val drawer = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
                setPadding(dp(10), dp(8), dp(10), dp(10))
                background = GradientDrawable().apply {
                    setColor(Color.argb(230, 16, 18, 25))
                    cornerRadius = dp(16).toFloat()
                    setStroke(dp(1), Color.argb(70, 255, 255, 255))
                }
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { setMargins(0, dp(2), 0, dp(4)) }
            }

            val row1 = rowLayout()
            row1.addView(miniBtn("A−") { desk.preferences.update { it.copy(overlayFontSize = (it.overlayFontSize - 2).coerceIn(14, 48)) } })
            val metaTv = labelChip("")
            lyricsMetaLabel = metaTv
            row1.addView(metaTv)
            row1.addView(miniBtn("A+") { desk.preferences.update { it.copy(overlayFontSize = (it.overlayFontSize + 2).coerceIn(14, 48)) } })
            row1.addView(miniBtn("宽−") { desk.preferences.update { it.copy(overlayWidthPct = (it.overlayWidthPct - 5).coerceIn(55, 100)) } })
            row1.addView(miniBtn("宽+") { desk.preferences.update { it.copy(overlayWidthPct = (it.overlayWidthPct + 5).coerceIn(55, 100)) } })

            val row2 = rowLayout()
            row2.addView(miniBtn("左") { desk.preferences.update { it.copy(overlayAlign = "left") } })
            row2.addView(miniBtn("中") { desk.preferences.update { it.copy(overlayAlign = "center") } })
            row2.addView(miniBtn("右") { desk.preferences.update { it.copy(overlayAlign = "right") } })
            row2.addView(miniBtn("字−") { desk.preferences.update { it.copy(overlayOpacity = (it.overlayOpacity - 10).coerceIn(30, 100)) } })
            row2.addView(miniBtn("字+") { desk.preferences.update { it.copy(overlayOpacity = (it.overlayOpacity + 10).coerceIn(30, 100)) } })
            row2.addView(miniBtn("底−") { desk.preferences.update { it.copy(overlayBgOpacity = (it.overlayBgOpacity - 12).coerceIn(0, 95)) } })
            row2.addView(miniBtn("底+") { desk.preferences.update { it.copy(overlayBgOpacity = (it.overlayBgOpacity + 12).coerceIn(0, 95)) } })

            val row3 = rowLayout()
            listOf("#FFFFFF", "#1ED760", "#7DD3FC", "#F9A8D4", "#FDE047").forEach { hex ->
                row3.addView(swatchButton(hex) {
                    desk.preferences.update { it.copy(overlayColorHex = hex) }
                })
            }
            val romBtn = miniBtn("音") {
                desk.preferences.update { it.copy(overlayShowRomanization = !it.overlayShowRomanization) }
            }
            val trBtn = miniBtn("译") {
                desk.preferences.update { it.copy(overlayShowTranslation = !it.overlayShowTranslation) }
            }
            lyricsRomBtn = romBtn
            lyricsTransBtn = trBtn
            row3.addView(romBtn)
            row3.addView(trBtn)

            val row4 = rowLayout()
            row4.addView(miniBtn("−0.5s") { shiftActiveOffset(-500) })
            val offBtn = miniBtn("0.0s") { shiftActiveOffset(0) }
            lyricsOffsetLabel = offBtn
            row4.addView(offBtn)
            row4.addView(miniBtn("+0.5s") { shiftActiveOffset(500) })

            drawer.addView(row1)
            drawer.addView(row2)
            drawer.addView(row3)
            drawer.addView(row4)

            controls.addView(bar)
            controls.addView(drawer)
            lyricsControlsWrapper = controls
            lyricsDrawer = drawer

            val textBox = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(16), dp(9), dp(16), dp(9))
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                )
            }
            val mainView = SweepOverlayView(this).apply {
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                )
            }
            val romView = SweepOverlayView(this).apply {
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                ).apply { topMargin = dp(2) }
            }
            val subTv = TextView(this).apply {
                maxLines = 2
                ellipsize = TextUtils.TruncateAt.END
                setShadowLayer(3.5f, 0f, 1f, Color.argb(225, 0, 0, 0))
                setLineSpacing(dp(2).toFloat(), 1.06f)
                setPadding(0, dp(3), 0, 0)
            }
            textBox.addView(mainView)
            textBox.addView(romView)
            textBox.addView(subTv)
            lyricsTextBox = textBox

            container.addView(controls)
            container.addView(textBox)

            val lp = WindowManager.LayoutParams(
                maxWidthPx,
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                flags,
                PixelFormat.TRANSLUCENT,
            ).apply {
                gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
                x = clampCenteredX(opts.overlayX, maxWidthPx)
                y = clampYPartial(opts.overlayY, dp(100))
            }
            attachDrag(
                view = container,
                lp = lp,
                clampX = { rawX -> clampCenteredX(rawX, container.width.takeIf { it > 0 } ?: lp.width) },
                clampY = { rawY, h -> clampYPartial(rawY, h) },
                onMoved = { nx, ny ->
                    flipLyricsToolbarIfNeeded(ny)
                    desk.preferences.update { it.copy(overlayX = nx, overlayY = ny) }
                },
            )
            if (runCatching { wm.addView(container, lp) }.isFailure) {
                return
            }
            lyricsView = container
            lyricsParams = lp
            lyricsPrimaryView = mainView
            lyricsRomView = romView
            lyricsSubTv = subTv
        } else {
            val lp = lyricsParams!!
            lp.width = maxWidthPx
            lp.flags = flags
            lp.x = clampCenteredX(opts.overlayX, maxWidthPx)
            lp.y = clampYPartial(opts.overlayY, lyricsView?.height?.takeIf { it > 0 } ?: dp(100))
            runCatching { wm.updateViewLayout(lyricsView, lp) }
        }

        val maxTextW = (maxWidthPx - dp(36)).coerceAtLeast(dp(120))
        lyricsPrimaryView?.setMaxWidth(maxTextW)
        lyricsRomView?.setMaxWidth(maxTextW)
        lyricsSubTv?.maxWidth = maxTextW

        val hGrav = alignGravity(opts.overlayAlign)
        lyricsView?.gravity = hGrav
        lyricsTextBox?.gravity = hGrav
        val sweepAlign = when (opts.overlayAlign) {
            "left" -> Layout.Alignment.ALIGN_NORMAL
            "right" -> Layout.Alignment.ALIGN_OPPOSITE
            else -> Layout.Alignment.ALIGN_CENTER
        }
        lyricsPrimaryView?.setAlignment(sweepAlign)
        lyricsRomView?.setAlignment(sweepAlign)
        lyricsSubTv?.gravity = hGrav

        val bgAlpha = ((opts.overlayBgOpacity.coerceIn(0, 95) / 100f) * 230).roundToInt()
        if (opts.overlayLocked) {
            lyricsView?.background = null
            lyricsTextBox?.background = if (bgAlpha <= 2) null else GradientDrawable().apply {
                setColor(Color.argb(bgAlpha, 12, 14, 20))
                cornerRadius = dp(18).toFloat()
                setStroke(dp(1), Color.argb(38, 255, 255, 255))
            }
        } else {
            lyricsTextBox?.background = if (bgAlpha <= 2) null else GradientDrawable().apply {
                setColor(Color.argb(bgAlpha, 12, 14, 20))
                cornerRadius = dp(16).toFloat()
                setStroke(dp(1), Color.argb(42, 255, 255, 255))
            }
            lyricsView?.background = GradientDrawable().apply {
                setColor(Color.argb(64, 18, 20, 28))
                cornerRadius = dp(18).toFloat()
                setStroke(dp(1), Color.argb(85, 255, 255, 255))
            }
        }

        flipLyricsToolbarIfNeeded(lyricsParams?.y ?: opts.overlayY)
        syncLyricsToolbarState(opts, desk.floatingState.value)
    }

    private fun flipLyricsToolbarIfNeeded(yPx: Int) {
        val root = lyricsView ?: return
        val controls = lyricsControlsWrapper ?: return
        val box = lyricsTextBox ?: return
        val screenH = screenMetrics().heightPixels
        // Keep lyrics box anchored at the top of the overlay window so locking/unlocking never shifts lyrics vertically;
        // only place controls above when near the very bottom of the screen.
        val wantBelow = yPx < screenH - dp(220)
        if (wantBelow == lyricsDrawerBelow && root.childCount == 2) return
        lyricsDrawerBelow = wantBelow
        root.removeAllViews()
        if (wantBelow) {
            root.addView(box)
            root.addView(controls)
        } else {
            root.addView(controls)
            root.addView(box)
        }
    }

    private fun syncLyricsToolbarState(opts: DeskOptions, snap: FloatingSnapshot) {
        lyricsControlsWrapper?.visibility = if (opts.overlayLocked) View.GONE else View.VISIBLE
        lyricsSettingsToggle?.text = if (lyricsSettingsOpen) "▾ ${tr("外观")}" else "▸ ${tr("外观")}"
        lyricsDrawer?.visibility = if (!opts.overlayLocked && lyricsSettingsOpen) View.VISIBLE else View.GONE
        lyricsMetaLabel?.text = "${opts.overlayFontSize}sp · ${tr("宽")}${opts.overlayWidthPct}% · ${tr("底")}${opts.overlayBgOpacity}%"
        val sec = snap.offsetMs / 1000.0
        lyricsOffsetLabel?.text = if (snap.offsetMs == 0) "0.0s" else String.format("%+.1fs", sec)
        styleToggleChip(lyricsRomBtn, opts.overlayShowRomanization)
        styleToggleChip(lyricsTransBtn, opts.overlayShowTranslation)
    }

    private fun shiftActiveOffset(deltaMs: Int) {
        val snap = desk.floatingState.value
        val id = snap.trackId ?: return
        val next = if (deltaMs == 0) 0 else (snap.offsetMs + deltaMs).coerceIn(-30_000, 30_000)
        desk.preferences.setLyricOffset(id, snap.offsetSource, next)
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun ensureWidgetView(opts: DeskOptions) {
        val widthPx = dp(opts.nowWidgetWidthDp.coerceIn(210, 420))
        val flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
            WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
            (if (opts.nowWidgetLocked) WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE else 0)

        if (widgetView == null) {
            val root = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(12), dp(10), dp(12), dp(10))
            }
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            val coverIv = ImageView(this).apply {
                scaleType = ImageView.ScaleType.CENTER_CROP
                layoutParams = LinearLayout.LayoutParams(dp(44), dp(44)).apply { marginEnd = dp(10) }
                background = GradientDrawable().apply {
                    setColor(Color.argb(70, 255, 255, 255))
                    cornerRadius = dp(8).toFloat()
                }
                clipToOutline = true
            }
            val meta = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            }
            val titleTv = TextView(this).apply {
                setTypeface(typeface, Typeface.BOLD)
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
            }
            val artistTv = TextView(this).apply {
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
            }
            meta.addView(titleTv)
            meta.addView(artistTv)
            val rightMeta = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.END or Gravity.CENTER_VERTICAL
                setPadding(dp(8), 0, 0, 0)
            }
            val statusTv = TextView(this).apply {
                setTextColor(Color.rgb(30, 215, 96))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
                gravity = Gravity.END
            }
            val timeTv = TextView(this).apply {
                setTextColor(Color.argb(190, 255, 255, 255))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f)
                gravity = Gravity.END
                maxLines = 1
            }
            rightMeta.addView(statusTv)
            rightMeta.addView(timeTv)
            row.addView(coverIv)
            row.addView(meta)
            row.addView(rightMeta)

            val progress = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
                max = 1000
                progressTintList = android.content.res.ColorStateList.valueOf(Color.rgb(30, 215, 96))
                progressBackgroundTintList = android.content.res.ColorStateList.valueOf(Color.argb(55, 255, 255, 255))
                layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(3)).apply {
                    topMargin = dp(8)
                }
            }
            val bar = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.END
                setPadding(0, dp(6), 0, 0)
            }
            val toolsBtn = chipButton("⚙ 工具", accent = false) {
                widgetToolsOpen = !widgetToolsOpen
                syncWidgetTools(desk.preferences.state.value)
            }
            widgetToolsBtn = toolsBtn
            bar.addView(toolsBtn)
            bar.addView(chipButton("锁定穿透", accent = true) {
                widgetToolsOpen = false
                desk.preferences.update { it.copy(nowWidgetLocked = true) }
            })
            bar.addView(chipButton("关闭", accent = false) {
                desk.preferences.update { it.copy(nowWidgetEnabled = false) }
            })

            val toolsDrawer = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(8), dp(6), dp(8), dp(4))
                background = GradientDrawable().apply {
                    setColor(Color.argb(180, 14, 16, 22))
                    cornerRadius = dp(10).toFloat()
                }
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = dp(6) }
            }

            val wr1 = rowLayout()
            wr1.addView(miniBtn("宽−") { desk.preferences.update { it.copy(nowWidgetWidthDp = (it.nowWidgetWidthDp - 16).coerceIn(210, 420)) } })
            val wLabel = labelChip("").also { widgetWidthLabel = it }
            wr1.addView(wLabel)
            wr1.addView(miniBtn("宽+") { desk.preferences.update { it.copy(nowWidgetWidthDp = (it.nowWidgetWidthDp + 16).coerceIn(210, 420)) } })

            val wr1b = rowLayout()
            wr1b.addView(miniBtn("字−") { desk.preferences.update { it.copy(nowWidgetFontScale = (it.nowWidgetFontScale - 10).coerceIn(80, 140)) } })
            val fLabel = labelChip("").also { widgetFontLabel = it }
            wr1b.addView(fLabel)
            wr1b.addView(miniBtn("字+") { desk.preferences.update { it.copy(nowWidgetFontScale = (it.nowWidgetFontScale + 10).coerceIn(80, 140)) } })

            val wr2 = rowLayout()
            wr2.addView(miniBtn("透−") { desk.preferences.update { it.copy(nowWidgetOpacity = (it.nowWidgetOpacity - 10).coerceIn(30, 100)) } })
            val oLabel = labelChip("").also { widgetOpacityLabel = it }
            wr2.addView(oLabel)
            wr2.addView(miniBtn("透+") { desk.preferences.update { it.copy(nowWidgetOpacity = (it.nowWidgetOpacity + 10).coerceIn(30, 100)) } })

            val wr2b = rowLayout()
            wr2b.addView(miniBtn("底−") { desk.preferences.update { it.copy(nowWidgetBgOpacity = (it.nowWidgetBgOpacity - 12).coerceIn(0, 100)) } })
            val bLabel = labelChip("").also { widgetBgLabel = it }
            wr2b.addView(bLabel)
            wr2b.addView(miniBtn("底+") { desk.preferences.update { it.copy(nowWidgetBgOpacity = (it.nowWidgetBgOpacity + 12).coerceIn(0, 100)) } })

            val wr3 = rowLayout()
            listOf("#FFFFFF", "#1ED760", "#7DD3FC", "#FDE047").forEach { hex ->
                wr3.addView(swatchButton(hex) {
                    desk.preferences.update { it.copy(nowWidgetColorHex = hex) }
                })
            }
            val covBtn = miniBtn("封面") { desk.preferences.update { it.copy(nowWidgetShowCover = !it.nowWidgetShowCover) } }
            val progBtn = miniBtn("进度") { desk.preferences.update { it.copy(nowWidgetShowProgress = !it.nowWidgetShowProgress) } }
            widgetCoverToggle = covBtn
            widgetProgressToggle = progBtn
            wr3.addView(covBtn)
            wr3.addView(progBtn)

            toolsDrawer.addView(wr1)
            toolsDrawer.addView(wr1b)
            toolsDrawer.addView(wr2)
            toolsDrawer.addView(wr2b)
            toolsDrawer.addView(wr3)

            root.addView(row)
            root.addView(progress)
            root.addView(bar)
            root.addView(toolsDrawer)

            val lp = WindowManager.LayoutParams(
                widthPx,
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                flags,
                PixelFormat.TRANSLUCENT,
            ).apply {
                gravity = Gravity.TOP or Gravity.START
                x = clampStartX(opts.nowWidgetX, widthPx)
                y = clampYPartial(opts.nowWidgetY, dp(120))
            }
            attachDrag(
                view = root,
                lp = lp,
                clampX = { rawX -> clampStartX(rawX, lp.width) },
                clampY = { rawY, h -> clampYPartial(rawY, h) },
                onMoved = { nx, ny ->
                    desk.preferences.update { it.copy(nowWidgetX = nx, nowWidgetY = ny) }
                },
            )
            if (runCatching { wm.addView(root, lp) }.isFailure) {
                return
            }
            widgetView = root
            widgetParams = lp
            widgetCoverIv = coverIv
            widgetTitleTv = titleTv
            widgetArtistTv = artistTv
            widgetStatusTv = statusTv
            widgetTimeTv = timeTv
            widgetProgress = progress
            widgetToolbar = bar
            widgetToolsDrawer = toolsDrawer
        } else {
            val lp = widgetParams!!
            lp.width = widthPx
            lp.flags = flags
            lp.x = clampStartX(opts.nowWidgetX, widthPx)
            lp.y = clampYPartial(opts.nowWidgetY, widgetView?.height?.takeIf { it > 0 } ?: dp(120))
            runCatching { wm.updateViewLayout(widgetView, lp) }
        }

        val scale = opts.nowWidgetFontScale.coerceIn(80, 140) / 100f
        val textColor = runCatching { Color.parseColor(opts.nowWidgetColorHex) }.getOrDefault(Color.WHITE)
        val widgetOpacityAlpha = ((opts.nowWidgetOpacity.coerceIn(30, 100) / 100f) * 255).roundToInt()
        val bgAlpha = ((opts.nowWidgetBgOpacity.coerceIn(0, 100) / 100f) * 235).roundToInt()
        widgetView?.alpha = opts.nowWidgetOpacity.coerceIn(30, 100) / 100f
        widgetView?.background = GradientDrawable().apply {
            setColor(Color.argb(bgAlpha, 20, 20, 26))
            cornerRadius = dp(16).toFloat()
            if (bgAlpha > 15 || !opts.nowWidgetLocked) {
                setStroke(dp(1), Color.argb(if (opts.nowWidgetLocked) 45 else 85, 255, 255, 255))
            }
        }
        widgetTitleTv?.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f * scale)
        widgetTitleTv?.setTextColor(Color.argb(widgetOpacityAlpha, Color.red(textColor), Color.green(textColor), Color.blue(textColor)))
        widgetArtistTv?.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f * scale)
        widgetArtistTv?.setTextColor(Color.argb((widgetOpacityAlpha * 0.78f).roundToInt(), Color.red(textColor), Color.green(textColor), Color.blue(textColor)))

        widgetCoverIv?.visibility = if (opts.nowWidgetShowCover) View.VISIBLE else View.GONE
        widgetProgress?.visibility = if (opts.nowWidgetShowProgress) View.VISIBLE else View.GONE
        widgetToolbar?.visibility = if (opts.nowWidgetLocked) View.GONE else View.VISIBLE
        syncWidgetTools(opts)
    }

    private fun syncWidgetTools(opts: DeskOptions) {
        widgetToolsBtn?.text = if (widgetToolsOpen) "▴ ${tr("收起")}" else "⚙ ${tr("工具")}"
        widgetToolsDrawer?.visibility = if (!opts.nowWidgetLocked && widgetToolsOpen) View.VISIBLE else View.GONE
        widgetWidthLabel?.text = "${opts.nowWidgetWidthDp}dp"
        widgetFontLabel?.text = "${opts.nowWidgetFontScale}%"
        widgetOpacityLabel?.text = "${tr("整")}${opts.nowWidgetOpacity}%"
        widgetBgLabel?.text = "${tr("底")}${opts.nowWidgetBgOpacity}%"
        styleToggleChip(widgetCoverToggle, opts.nowWidgetShowCover)
        styleToggleChip(widgetProgressToggle, opts.nowWidgetShowProgress)
    }

    private fun resolveOverlayTypefaces(opts: DeskOptions): Pair<Typeface, Typeface> {
        val key = opts.customBodyFontPath to opts.presetFont
        if (cachedFontKey != key) {
            cachedFontKey = key
            val custom = opts.customBodyFontPath.takeIf { it.isNotBlank() }?.let { path ->
                val f = File(path)
                if (f.exists() && f.length() > 0L) runCatching { Typeface.createFromFile(f) }.getOrNull() else null
            }
            val base = custom ?: resolvePresetTypeface(opts.presetFont) ?: Typeface.DEFAULT
            cachedBaseTf = base
            cachedBoldTf = Typeface.create(base, Typeface.BOLD)
        }
        return cachedBaseTf to cachedBoldTf
    }

    private fun updateOverlays(opts: DeskOptions, snap: FloatingSnapshot) {
        val (baseTf, boldTf) = resolveOverlayTypefaces(opts)
        if (lyricsView != null) {
            val styleKey = "${opts.overlayFontSize}|${opts.overlayColorHex}|${opts.overlayOpacity}|${opts.customBodyFontPath}|${opts.presetFont}"
            if (lastLyricsStyleKey != styleKey) {
                lastLyricsStyleKey = styleKey
                val color = runCatching { Color.parseColor(opts.overlayColorHex) }.getOrDefault(Color.WHITE)
                val alphaColor = Color.argb(
                    ((opts.overlayOpacity.coerceIn(30, 100) / 100f) * 255).roundToInt(),
                    Color.red(color), Color.green(color), Color.blue(color)
                )
                lyricsPrimaryView?.setTextAppearance(opts.overlayFontSize.toFloat(), alphaColor, boldTf)
                val subSizeSp = (opts.overlayFontSize * 0.64f).coerceAtLeast(11f)
                val subColor = Color.argb(
                    ((opts.overlayOpacity.coerceIn(30, 100) / 100f) * 220).roundToInt(), 225, 228, 240
                )
                lyricsRomView?.setTextAppearance(subSizeSp, subColor, baseTf)
                lyricsSubTv?.typeface = baseTf
                lyricsSubTv?.setTextSize(TypedValue.COMPLEX_UNIT_SP, subSizeSp)
                lyricsSubTv?.setTextColor(subColor)
            }

            val lyrics = snap.lyrics
            val lines = lyrics?.lines.orEmpty()
            val pos = (snap.currentPositionMs() + snap.offsetMs).coerceAtLeast(0L)
            val activeLine = when {
                lines.isEmpty() -> null
                lyrics?.synced == true -> {
                    val idx = LrcParser.activeIndex(lines, pos)
                    if (idx >= 0) idx to lines[idx] else 0 to lines.first()
                }
                else -> 0 to lines.first()
            }
            if (activeLine != null) {
                val (idx, line) = activeLine
                val display = line.text.ifBlank { snap.title.ifBlank { "YTM Desk Next" } }
                val endMs = line.end ?: lines.getOrNull(idx + 1)?.start ?: snap.durationMs.takeIf { it > line.start } ?: (line.start + 5000L)
                val sweepWords = if (lyrics?.synced == true && line.words.size >= 2 && line.text.isNotBlank()) line.words else emptyList()
                lyricsPrimaryView?.bind(display, sweepWords, endMs, pos)
                val isInterlude = LrcParser.isInterlude(line.text)
                val rom = if (opts.overlayShowRomanization && !isInterlude) {
                    line.romanization?.takeIf(String::isNotBlank) ?: snap.romanizations[idx]
                } else null
                val romSweep = if (!rom.isNullOrBlank() && lyrics?.synced == true && line.romanizationWords.size >= 2) line.romanizationWords else emptyList()
                activeLineHasSweep = sweepWords.size >= 2 || romSweep.size >= 2
                if (!rom.isNullOrBlank()) {
                    lyricsRomView?.bind(rom, romSweep, endMs, pos)
                    lyricsRomView?.visibility = View.VISIBLE
                } else {
                    lyricsRomView?.visibility = View.GONE
                }
                val tr = if (opts.overlayShowTranslation && !isInterlude) {
                    line.translation?.takeIf(String::isNotBlank) ?: snap.translations[idx]
                } else null
                lyricsSubTv?.text = tr.orEmpty()
                lyricsSubTv?.visibility = if (tr.isNullOrBlank()) View.GONE else View.VISIBLE
            } else {
                activeLineHasSweep = false
                lyricsPrimaryView?.bind(snap.title.ifBlank { tr("YTM Desk · 等待歌词") }, emptyList(), 0L, 0L)
                lyricsRomView?.visibility = View.GONE
                lyricsSubTv?.text = snap.artist
                lyricsSubTv?.visibility = if (snap.artist.isBlank()) View.GONE else View.VISIBLE
            }
            syncLyricsToolbarState(opts, snap)
        }

        if (widgetView != null) {
            widgetTitleTv?.text = snap.title.ifBlank { tr("等待播放") }
            widgetArtistTv?.text = snap.artist
            widgetArtistTv?.visibility = if (snap.artist.isBlank()) View.GONE else View.VISIBLE
            widgetStatusTv?.text = if (snap.playing) "♪" else ""
            val posMs = snap.currentPositionMs()
            widgetTimeTv?.text = if (snap.durationMs > 0) {
                "${formatOverlayTime(posMs)} / ${formatOverlayTime(snap.durationMs)}"
            } else if (posMs > 0) {
                formatOverlayTime(posMs)
            } else {
                ""
            }
            widgetTimeTv?.visibility = if (widgetTimeTv?.text.isNullOrEmpty()) View.GONE else View.VISIBLE
            val ratio = if (snap.durationMs > 0) ((posMs.toDouble() / snap.durationMs) * 1000).roundToInt().coerceIn(0, 1000) else 0
            widgetProgress?.progress = ratio
            if (opts.nowWidgetShowCover && snap.artwork != loadedArtworkUrl) {
                loadedArtworkUrl = snap.artwork
                if (snap.artwork.startsWith("https://") || snap.artwork.startsWith("content://") || snap.artwork.startsWith("file://")) {
                    imageLoader.enqueue(
                        ImageRequest.Builder(this)
                            .data(snap.artwork)
                            .size(160)
                            .target(
                                onSuccess = { img -> widgetCoverIv?.setImageDrawable(img.asDrawable(resources)) },
                                onError = { widgetCoverIv?.setImageDrawable(null) },
                            )
                            .build()
                    )
                } else {
                    widgetCoverIv?.setImageDrawable(null)
                }
            }
        }
    }

    private fun rowLayout() = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER
        layoutParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = dp(6) }
    }

    private fun labelChip(text: String) = TextView(this).apply {
        this.text = text
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f)
        setTextColor(Color.argb(220, 220, 226, 236))
        setPadding(dp(5), dp(2), dp(5), dp(2))
    }

    private fun miniBtn(text: String, onClick: () -> Unit) = TextView(this).apply {
        this.text = tr(text)
        if (text.any { it.code > 127 }) localizedViews += this to text
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
        setTextColor(Color.WHITE)
        setPadding(dp(9), dp(4), dp(9), dp(4))
        background = GradientDrawable().apply {
            setColor(Color.argb(58, 255, 255, 255))
            cornerRadius = dp(999).toFloat()
        }
        layoutParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { marginStart = dp(4) }
        setOnClickListener { onClick() }
    }

    private fun swatchButton(hex: String, onClick: () -> Unit) = View(this).apply {
        val color = runCatching { Color.parseColor(hex) }.getOrDefault(Color.WHITE)
        background = GradientDrawable().apply {
            setColor(color)
            cornerRadius = dp(8).toFloat()
            setStroke(dp(1), Color.argb(140, 255, 255, 255))
        }
        layoutParams = LinearLayout.LayoutParams(dp(16), dp(16)).apply {
            marginStart = dp(4)
            gravity = Gravity.CENTER_VERTICAL
        }
        setOnClickListener { onClick() }
    }

    private fun styleToggleChip(btn: TextView?, active: Boolean) {
        btn ?: return
        btn.setTextColor(if (active) Color.rgb(16, 20, 26) else Color.WHITE)
        btn.background = GradientDrawable().apply {
            setColor(if (active) Color.rgb(30, 215, 96) else Color.argb(55, 255, 255, 255))
            cornerRadius = dp(7).toFloat()
        }
    }

    private fun chipButton(text: String, accent: Boolean, onClick: () -> Unit): TextView = TextView(this).apply {
        this.text = tr(text)
        if (text.any { it.code > 127 } && !text.startsWith("▸") && !text.startsWith("▾") && !text.startsWith("⚙")) {
            localizedViews += this to text
        }
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
        setTextColor(if (accent) Color.rgb(16, 20, 26) else Color.WHITE)
        setTypeface(typeface, if (accent) Typeface.BOLD else Typeface.NORMAL)
        setPadding(dp(9), dp(3), dp(9), dp(3))
        background = GradientDrawable().apply {
            setColor(if (accent) Color.rgb(30, 215, 96) else Color.argb(90, 255, 255, 255))
            cornerRadius = dp(10).toFloat()
        }
        layoutParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { marginStart = dp(6) }
        setOnClickListener { onClick() }
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun attachDrag(
        view: View,
        lp: WindowManager.LayoutParams,
        clampX: (Int) -> Int,
        clampY: (Int, Int) -> Int,
        onMoved: (Int, Int) -> Unit,
    ) {
        var downRawX = 0f
        var downRawY = 0f
        var startX = 0
        var startY = 0
        var moved = false
        view.setOnTouchListener { _, ev ->
            if ((lp.flags and WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE) != 0) return@setOnTouchListener false
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downRawX = ev.rawX
                    downRawY = ev.rawY
                    startX = lp.x
                    startY = lp.y
                    moved = false
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (ev.rawX - downRawX).roundToInt()
                    val dy = (ev.rawY - downRawY).roundToInt()
                    if (abs(dx) > 4 || abs(dy) > 4) moved = true
                    if (moved) {
                        val h = view.height.coerceAtLeast(dp(56))
                        lp.x = clampX(startX + dx)
                        lp.y = clampY(startY + dy, h)
                        runCatching { wm.updateViewLayout(view, lp) }
                    }
                    true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    if (moved) onMoved(lp.x, lp.y)
                    moved
                }
                else -> false
            }
        }
    }

    private fun removeLyricsView() {
        lyricsView?.let { runCatching { wm.removeView(it) } }
        lyricsView = null
        lyricsParams = null
        lyricsTextBox = null
        lyricsPrimaryView = null
        lyricsRomView = null
        lyricsSubTv = null
        lastLyricsStyleKey = null
        activeLineHasSweep = false
        lyricsControlsWrapper = null
        lyricsDrawer = null
        lyricsSettingsToggle = null
        lyricsMetaLabel = null
        lyricsOffsetLabel = null
        lyricsTransBtn = null
        lyricsRomBtn = null
    }

    private fun formatOverlayTime(ms: Long): String {
        val total = (ms.coerceAtLeast(0L) / 1000L)
        val h = total / 3600L
        val m = (total % 3600L) / 60L
        val s = total % 60L
        return if (h > 0L) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
    }

    private fun removeWidgetView() {
        widgetView?.let { runCatching { wm.removeView(it) } }
        widgetView = null
        widgetParams = null
        widgetCoverIv = null
        widgetTitleTv = null
        widgetArtistTv = null
        widgetStatusTv = null
        widgetTimeTv = null
        widgetProgress = null
        widgetToolbar = null
        widgetToolsDrawer = null
        widgetToolsBtn = null
        widgetWidthLabel = null
        widgetFontLabel = null
        widgetOpacityLabel = null
        widgetBgLabel = null
        widgetCoverToggle = null
        widgetProgressToggle = null
    }

    override fun onDestroy() {
        tickerJob?.cancel()
        scope.cancel()
        removeLyricsView()
        removeWidgetView()
        super.onDestroy()
    }

        companion object {
            fun sync(context: Context, options: DeskOptions) {
                val needService = (options.overlayEnabled || options.nowWidgetEnabled) && Settings.canDrawOverlays(context)
                val intent = Intent(context, FloatingOverlayService::class.java)
                if (needService) runCatching { context.startService(intent) }
                else runCatching { context.stopService(intent) }
            }
        }
    }

private class SweepOverlayView(context: Context) : View(context) {
    private data class WordSpan(val startChar: Int, val endChar: Int, val startMs: Long, val endMs: Long)

    private val paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        setShadowLayer(4f, 0f, 1.5f, Color.argb(230, 0, 0, 0))
    }
    private var text: String = ""
    private var words: List<TimedWord> = emptyList()
    private var wordSpans: List<WordSpan> = emptyList()
    private var endMs: Long = 0L
    private var posMs: Long = 0L
    private var maxWidthPx: Int = 800
    private var fontSizeSp: Float = 20f
    private var activeColor: Int = Color.WHITE
    private var alignment: Layout.Alignment = Layout.Alignment.ALIGN_CENTER
    private var layout: StaticLayout? = null
    private var layoutWidth: Int = -1

    fun setMaxWidth(px: Int) {
        val clamped = px.coerceAtLeast(100)
        if (maxWidthPx != clamped) {
            maxWidthPx = clamped
            layout = null
            requestLayout()
            invalidate()
        }
    }

    fun setAlignment(align: Layout.Alignment) {
        if (alignment != align) {
            alignment = align
            layout = null
            invalidate()
        }
    }

    fun setTextAppearance(sizeSp: Float, color: Int, tf: Typeface) {
        var relayout = false
        if (fontSizeSp != sizeSp) {
            fontSizeSp = sizeSp
            paint.textSize = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, sizeSp, resources.displayMetrics)
            relayout = true
        }
        if (paint.typeface != tf) {
            paint.typeface = tf
            relayout = true
        }
        val colorChanged = activeColor != color
        activeColor = color
        if (relayout) {
            layout = null
            requestLayout()
        }
        if (relayout || colorChanged) invalidate()
    }

    fun bind(newText: String, newWords: List<TimedWord>, newEndMs: Long, newPosMs: Long) {
        val textChanged = text != newText
        val wordsChanged = words !== newWords && words != newWords || endMs != newEndMs
        text = newText
        words = newWords
        endMs = newEndMs
        posMs = newPosMs
        if (textChanged || wordsChanged) {
            wordSpans = buildSpans(newText, newWords, newEndMs)
        }
        if (textChanged) {
            layout = null
            requestLayout()
        }
        invalidate()
    }

    private fun buildSpans(src: String, tokens: List<TimedWord>, lineEnd: Long): List<WordSpan> {
        if (src.isEmpty() || tokens.size < 2) return emptyList()
        val out = ArrayList<WordSpan>(tokens.size)
        var cursor = 0
        val len = src.length
        tokens.forEachIndexed { idx, w ->
            val rawEnd = w.end ?: tokens.getOrNull(idx + 1)?.start ?: lineEnd
            val until = rawEnd.coerceAtLeast(w.start + 120L)
            var s = -1
            var e = -1
            if (w.text.isNotEmpty() && cursor < len) {
                val hit = src.indexOf(w.text, cursor)
                if (hit >= 0) {
                    s = hit
                    e = (hit + w.text.length).coerceAtMost(len)
                    cursor = e
                } else {
                    val trimmed = w.text.trim()
                    if (trimmed.isNotEmpty()) {
                        val tHit = src.indexOf(trimmed, cursor)
                        if (tHit >= 0) {
                            s = tHit
                            e = (tHit + trimmed.length).coerceAtMost(len)
                            cursor = e
                        }
                    }
                }
            }
            if (s < 0 || e <= s) {
                s = (idx * len) / tokens.size
                e = (((idx + 1) * len) / tokens.size).coerceIn(s + 1, len)
            }
            out += WordSpan(s, e, w.start, until)
        }
        return out
    }

    private fun ensureLayout(widthPx: Int): StaticLayout {
        val existing = layout
        if (existing != null && layoutWidth == widthPx) return existing
        if (paint.textSize <= 0f) {
            paint.textSize = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, fontSizeSp, resources.displayMetrics)
        }
        val built = StaticLayout.Builder
            .obtain(text, 0, text.length, paint, widthPx.coerceAtLeast(1))
            .setAlignment(alignment)
            .setIncludePad(true)
            .build()
        layout = built
        layoutWidth = widthPx
        return built
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val specMode = MeasureSpec.getMode(widthMeasureSpec)
        val specW = MeasureSpec.getSize(widthMeasureSpec)
        val availW = when (specMode) {
            MeasureSpec.EXACTLY, MeasureSpec.AT_MOST -> minOf(maxWidthPx, specW)
            else -> maxWidthPx
        }.coerceAtLeast(40)
        val contentAvail = (availW - paddingLeft - paddingRight).coerceAtLeast(40)
        val fullLayout = ensureLayout(contentAvail)
        val maxLineW = if (fullLayout.lineCount == 0) 0 else {
            (0 until fullLayout.lineCount).maxOf { ceil(fullLayout.getLineWidth(it)).toInt() }.coerceAtLeast(1)
        }
        val tightW = minOf(contentAvail, maxLineW.coerceAtLeast(1))
        val finalLayout = if (tightW != contentAvail) ensureLayout(tightW) else fullLayout
        val measuredW = resolveSize(tightW + paddingLeft + paddingRight, widthMeasureSpec)
        val measuredH = resolveSize(finalLayout.height + paddingTop + paddingBottom, heightMeasureSpec)
        setMeasuredDimension(measuredW, measuredH)
    }

    override fun onDraw(canvas: Canvas) {
        val contentW = (width - paddingLeft - paddingRight).coerceAtLeast(1)
        val l = ensureLayout(contentW)
        canvas.save()
        canvas.translate(paddingLeft.toFloat(), paddingTop.toFloat())
        paint.setShadowLayer(4f, 0f, 1.5f, Color.argb(230, 0, 0, 0))
        if (wordSpans.size < 2) {
            paint.color = activeColor
            l.draw(canvas)
            canvas.restore()
            return
        }
        val baseAlpha = (Color.alpha(activeColor) * 0.46f).roundToInt().coerceIn(0, 255)
        paint.color = Color.argb(baseAlpha, Color.red(activeColor), Color.green(activeColor), Color.blue(activeColor))
        l.draw(canvas)

        paint.setShadowLayer(2f, 0f, 0.5f, Color.argb(140, 0, 0, 0))
        paint.color = activeColor
        for (lineIdx in 0 until l.lineCount) {
            val lineStart = l.getLineStart(lineIdx)
            val lineEnd = l.getLineEnd(lineIdx)
            if (lineEnd <= lineStart) continue
            val top = l.getLineTop(lineIdx).toFloat()
            val bottom = l.getLineBottom(lineIdx).toFloat()
            for (span in wordSpans) {
                val segS = maxOf(span.startChar, lineStart)
                val segE = minOf(span.endChar, lineEnd)
                if (segE <= segS) continue
                val prog = ((posMs - span.startMs).toFloat() / (span.endMs - span.startMs).coerceAtLeast(1L)).coerceIn(0f, 1f)
                if (prog <= 0f) continue
                val segLen = (span.endChar - span.startChar).coerceAtLeast(1)
                val localStartFrac = (segS - span.startChar).toFloat() / segLen
                val localEndFrac = (segE - span.startChar).toFloat() / segLen
                val localProg = if (prog >= localEndFrac) 1f
                else if (prog <= localStartFrac) 0f
                else ((prog - localStartFrac) / (localEndFrac - localStartFrac).coerceAtLeast(1e-4f)).coerceIn(0f, 1f)
                if (localProg <= 0f) continue
                val left = if (segS <= lineStart) l.getLineLeft(lineIdx) else l.getPrimaryHorizontal(segS)
                val right = if (segE >= lineEnd) l.getLineRight(lineIdx) else maxOf(left, l.getPrimaryHorizontal(segE))
                val fillRight = left + (right - left) * localProg
                if (fillRight > left) {
                    canvas.save()
                    canvas.clipRect(left, top, fillRight, bottom)
                    l.draw(canvas)
                    canvas.restore()
                }
            }
        }
        canvas.restore()
    }
}
