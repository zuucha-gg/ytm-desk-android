package app.ytmdesk.android.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.widget.RemoteViews
import app.ytmdesk.android.MainActivity
import app.ytmdesk.android.R
import app.ytmdesk.android.playback.PlaybackService
import coil3.ImageLoader
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.toBitmap
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class DeskMediaWidgetProvider : AppWidgetProvider() {
    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        updateAll(context, currentTitle, currentArtist, currentArtwork, currentPlaying)
    }

    companion object {
        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        @Volatile private var currentTitle: String = "YTM Desk Next"
        @Volatile private var currentArtist: String = "点击打开播放器"
        @Volatile private var currentArtwork: String = ""
        @Volatile private var currentPlaying: Boolean = false
        @Volatile private var cachedArtUrl: String = ""
        @Volatile private var cachedArtBmp: Bitmap? = null

        fun updateAll(
            context: Context,
            title: String,
            artist: String,
            artworkUrl: String,
            playing: Boolean,
        ) {
            currentTitle = title.ifBlank { "YTM Desk Next" }
            currentArtist = artist.ifBlank { "点击打开播放器" }
            currentArtwork = artworkUrl
            currentPlaying = playing

            val mgr = AppWidgetManager.getInstance(context)
            val ids = mgr.getAppWidgetIds(ComponentName(context, DeskMediaWidgetProvider::class.java))
            if (ids.isEmpty()) return

            applyViews(context, mgr, ids, cachedArtBmp.takeIf { cachedArtUrl == artworkUrl })

            if (artworkUrl.isNotBlank() && artworkUrl != cachedArtUrl) {
                scope.launch {
                    val bmp = runCatching {
                        val res = ImageLoader(context).execute(
                            ImageRequest.Builder(context).data(artworkUrl).size(192).allowHardware(false).build()
                        ) as? SuccessResult
                        res?.image?.toBitmap()
                    }.getOrNull()
                    if (bmp != null) {
                        cachedArtUrl = artworkUrl
                        cachedArtBmp = bmp
                        if (currentArtwork == artworkUrl) {
                            applyViews(context, mgr, ids, bmp)
                        }
                    }
                }
            }
        }

        private fun applyViews(
            context: Context,
            mgr: AppWidgetManager,
            ids: IntArray,
            artwork: Bitmap?,
        ) {
            val views = RemoteViews(context.packageName, R.layout.desk_media_widget)
            views.setTextViewText(R.id.widget_title, currentTitle)
            views.setTextViewText(R.id.widget_artist, currentArtist)
            views.setTextViewText(R.id.widget_play_pause, if (currentPlaying) "⏸" else "▶")
            if (artwork != null) {
                views.setImageViewBitmap(R.id.widget_cover, artwork)
            } else {
                views.setImageViewResource(R.id.widget_cover, R.mipmap.desk_launcher)
            }

            val openIntent = Intent(context, MainActivity::class.java).apply {
                action = "app.ytmdesk.android.rewrite.OPEN_PLAYER"
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
            }
            views.setOnClickPendingIntent(
                R.id.widget_root,
                PendingIntent.getActivity(context, 10, openIntent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE),
            )

            fun serviceAction(code: Int, action: String): PendingIntent {
                val i = Intent(context, PlaybackService::class.java).setAction(action)
                return PendingIntent.getService(context, code, i, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
            }
            views.setOnClickPendingIntent(R.id.widget_prev, serviceAction(11, PlaybackService.ACTION_WIDGET_PREV))
            views.setOnClickPendingIntent(R.id.widget_play_pause, serviceAction(12, PlaybackService.ACTION_WIDGET_PLAY_PAUSE))
            views.setOnClickPendingIntent(R.id.widget_next, serviceAction(13, PlaybackService.ACTION_WIDGET_NEXT))

            mgr.updateAppWidget(ids, views)
        }
    }
}
