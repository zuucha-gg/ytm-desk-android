package app.ytmdesk.android.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.os.Bundle
import android.view.View
import android.widget.RemoteViews
import app.ytmdesk.android.MainActivity
import app.ytmdesk.android.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class DeskMediaWidgetProvider : AppWidgetProvider() {
    override fun onReceive(context: Context, intent: Intent) {
        if (WidgetCommandRelay.handleBroadcast(context, intent.action)) return
        super.onReceive(context, intent)
    }

    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        val snap = WidgetStateStore.loadTrack(context)
        val cached = WidgetStateStore.getCachedCover(context, snap.artworkUrl)
        renderForIds(context, appWidgetManager, appWidgetIds, snap, cached)
        if (cached == null && snap.artworkUrl.isNotBlank()) {
            fetchAndApply(context, snap)
        }
    }

    override fun onAppWidgetOptionsChanged(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetId: Int,
        newOptions: Bundle,
    ) {
        val snap = WidgetStateStore.loadTrack(context)
        val cached = WidgetStateStore.getCachedCover(context, snap.artworkUrl)
        renderForIds(context, appWidgetManager, intArrayOf(appWidgetId), snap, cached)
    }

    companion object {
        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        @Volatile private var lastLoadedUrl: String = ""

        fun updateAll(
            context: Context,
            title: String,
            artist: String,
            artworkUrl: String,
            playing: Boolean,
            trackId: String = "",
            positionMs: Long = -1L,
            durationMs: Long = -1L,
            lyricLine: String? = null,
        ) {
            val prev = WidgetStateStore.loadTrack(context)
            val resolvedTrackId = trackId.ifBlank { if (title == prev.title) prev.trackId else "" }
            val snap = WidgetTrackSnapshot(
                trackId = resolvedTrackId,
                title = title.ifBlank { prev.title.ifBlank { "YTM Desk Next" } },
                artist = artist.ifBlank { prev.artist.ifBlank { "点击打开播放器" } },
                artworkUrl = artworkUrl.ifBlank { if (title == prev.title) prev.artworkUrl else "" },
                playing = playing,
                positionMs = if (positionMs >= 0L) positionMs else prev.positionMs,
                durationMs = if (durationMs >= 0L) durationMs else prev.durationMs,
                lyricLine = lyricLine ?: if (title == prev.title) prev.lyricLine else "",
                favorited = WidgetStateStore.isTrackFavorited(context, resolvedTrackId),
            )
            updateSnapshot(context, snap)
        }

        internal fun updateProgressAndLyric(
            context: Context,
            trackId: String,
            title: String,
            artist: String,
            artworkUrl: String,
            playing: Boolean,
            positionMs: Long,
            durationMs: Long,
            lyricLine: String,
        ) {
            val prev = WidgetStateStore.loadTrack(context)
            if (prev.trackId != trackId || prev.playing != playing || (artworkUrl.isNotBlank() && prev.artworkUrl != artworkUrl)) {
                updateAll(
                    context = context,
                    title = title,
                    artist = artist,
                    artworkUrl = artworkUrl,
                    playing = playing,
                    trackId = trackId,
                    positionMs = positionMs,
                    durationMs = durationMs,
                    lyricLine = lyricLine,
                )
                return
            }
            val next = prev.copy(
                positionMs = positionMs.coerceAtLeast(0L),
                durationMs = durationMs.coerceAtLeast(0L),
                lyricLine = lyricLine,
            )
            WidgetStateStore.saveTrack(context, next)
            val appCtx = context.applicationContext
            val mgr = AppWidgetManager.getInstance(appCtx)
            val ids = mgr.getAppWidgetIds(ComponentName(appCtx, DeskMediaWidgetProvider::class.java))
            if (ids.isEmpty()) return
            val progress = if (next.durationMs > 0L) {
                ((next.positionMs * 1000L) / next.durationMs).toInt().coerceIn(0, 1000)
            } else 0
            val trimmedLyric = lyricLine.trim()
            for (id in ids) {
                val minH = mgr.getAppWidgetOptions(id).getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 68)
                if (minH < 118) continue
                val delta = RemoteViews(appCtx.packageName, R.layout.desk_media_widget_tall)
                delta.setProgressBar(R.id.widget_progress, 1000, progress, false)
                if (trimmedLyric.isNotEmpty()) {
                    delta.setViewVisibility(R.id.widget_lyric, View.VISIBLE)
                    delta.setTextViewText(R.id.widget_lyric, trimmedLyric)
                } else {
                    delta.setViewVisibility(R.id.widget_lyric, View.GONE)
                }
                mgr.partiallyUpdateAppWidget(id, delta)
            }
        }

        internal fun updateSnapshot(context: Context, snap: WidgetTrackSnapshot) {
            WidgetStateStore.saveTrack(context, snap)
            val appCtx = context.applicationContext
            val mgr = AppWidgetManager.getInstance(appCtx)
            val mediaIds = mgr.getAppWidgetIds(ComponentName(appCtx, DeskMediaWidgetProvider::class.java))
            val cached = WidgetStateStore.getCachedCover(appCtx, snap.artworkUrl)
            if (mediaIds.isNotEmpty()) {
                renderForIds(appCtx, mgr, mediaIds, snap, cached)
            }
            TurntableWidgetProvider.renderWithBitmap(appCtx, snap, cached)

            if (snap.artworkUrl.isNotBlank() && cached == null && lastLoadedUrl != snap.artworkUrl) {
                fetchAndApply(appCtx, snap)
            }
        }

        private fun fetchAndApply(context: Context, snap: WidgetTrackSnapshot) {
            val targetUrl = snap.artworkUrl
            lastLoadedUrl = targetUrl
            scope.launch {
                val bmp = WidgetArtworkRenderer.fetchBitmap(context, targetUrl, 240)
                if (bmp != null) {
                    WidgetStateStore.saveCachedCover(context, targetUrl, bmp)
                    val latest = WidgetStateStore.loadTrack(context)
                    if (latest.artworkUrl == targetUrl) {
                        val mgr = AppWidgetManager.getInstance(context)
                        val ids = mgr.getAppWidgetIds(ComponentName(context, DeskMediaWidgetProvider::class.java))
                        if (ids.isNotEmpty()) {
                            renderForIds(context, mgr, ids, latest, bmp)
                        }
                        TurntableWidgetProvider.renderWithBitmap(context, latest, bmp)
                    }
                } else if (lastLoadedUrl == targetUrl) {
                    lastLoadedUrl = ""
                }
            }
        }

        private fun renderForIds(
            context: Context,
            mgr: AppWidgetManager,
            ids: IntArray,
            snap: WidgetTrackSnapshot,
            rawCover: Bitmap?,
        ) {
            val (topColor, bottomColor) = WidgetArtworkRenderer.extractRichPalette(rawCover)
            val roundedCover = rawCover?.let { WidgetArtworkRenderer.renderRoundedCover(it, 180, 26f) }

            val openIntent = Intent(context, MainActivity::class.java).apply {
                action = MainActivity.ACTION_OPEN_PLAYER
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
            }
            val openPending = PendingIntent.getActivity(
                context, 10, openIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )

            val theaterIntent = Intent(context, MainActivity::class.java).apply {
                action = MainActivity.ACTION_OPEN_THEATER
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
            }
            val theaterPending = PendingIntent.getActivity(
                context, 14, theaterIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )

            val prevPi = WidgetCommandRelay.broadcastPendingIntent(context, DeskMediaWidgetProvider::class.java, 11, WidgetCommandRelay.BROADCAST_PREV)
            val playPi = WidgetCommandRelay.broadcastPendingIntent(context, DeskMediaWidgetProvider::class.java, 12, WidgetCommandRelay.BROADCAST_PLAY_PAUSE)
            val nextPi = WidgetCommandRelay.broadcastPendingIntent(context, DeskMediaWidgetProvider::class.java, 13, WidgetCommandRelay.BROADCAST_NEXT)
            val favPi = WidgetCommandRelay.broadcastPendingIntent(context, DeskMediaWidgetProvider::class.java, 15, WidgetCommandRelay.BROADCAST_FAVORITE)

            for (id in ids) {
                val opts = mgr.getAppWidgetOptions(id)
                val minH = opts.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 68)
                val isTall = minH >= 118
                val layoutId = if (isTall) R.layout.desk_media_widget_tall else R.layout.desk_media_widget
                val views = RemoteViews(context.packageName, layoutId)

                val bgBmp = WidgetArtworkRenderer.renderGradientCard(
                    widthPx = 560,
                    heightPx = if (isTall) 320 else 150,
                    radiusPx = 42f,
                    topColor = topColor,
                    bottomColor = bottomColor,
                )
                views.setImageViewBitmap(R.id.widget_bg, bgBmp)

                views.setTextViewText(R.id.widget_title, snap.title)
                views.setTextViewText(R.id.widget_artist, snap.artist)
                views.setImageViewResource(
                    R.id.widget_play_pause,
                    if (snap.playing) R.drawable.ic_widget_pause else R.drawable.ic_widget_play,
                )
                if (roundedCover != null) {
                    views.setImageViewBitmap(R.id.widget_cover, roundedCover)
                } else {
                    views.setImageViewResource(R.id.widget_cover, R.mipmap.desk_launcher)
                }

                views.setOnClickPendingIntent(R.id.widget_root, openPending)
                views.setOnClickPendingIntent(R.id.widget_prev, prevPi)
                views.setOnClickPendingIntent(R.id.widget_play_pause, playPi)
                views.setOnClickPendingIntent(R.id.widget_next, nextPi)

                if (isTall) {
                    val lyric = snap.lyricLine.trim()
                    if (lyric.isNotEmpty()) {
                        views.setViewVisibility(R.id.widget_lyric, View.VISIBLE)
                        views.setTextViewText(R.id.widget_lyric, lyric)
                    } else {
                        views.setViewVisibility(R.id.widget_lyric, View.GONE)
                    }
                    val progress = if (snap.durationMs > 0L) {
                        ((snap.positionMs * 1000L) / snap.durationMs).toInt().coerceIn(0, 1000)
                    } else 0
                    views.setProgressBar(R.id.widget_progress, 1000, progress, false)
                    views.setImageViewResource(
                        R.id.widget_fav,
                        if (snap.favorited) R.drawable.ic_widget_heart_filled else R.drawable.ic_widget_heart,
                    )
                    views.setOnClickPendingIntent(R.id.widget_fav, favPi)
                    views.setOnClickPendingIntent(R.id.widget_theater, theaterPending)
                }

                mgr.updateAppWidget(id, views)
            }
        }
    }
}
