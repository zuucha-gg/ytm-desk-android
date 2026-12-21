package app.ytmdesk.android.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.os.Bundle
import android.widget.RemoteViews
import app.ytmdesk.android.MainActivity
import app.ytmdesk.android.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class TurntableWidgetProvider : AppWidgetProvider() {
    override fun onReceive(context: Context, intent: Intent) {
        if (WidgetCommandRelay.handleBroadcast(context, intent.action)) return
        super.onReceive(context, intent)
    }

    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        val snap = WidgetStateStore.loadTrack(context)
        val cached = WidgetStateStore.getCachedCover(context, snap.artworkUrl)
        renderForIds(context, appWidgetManager, appWidgetIds, snap, cached)
        if (cached == null && snap.artworkUrl.isNotBlank()) {
            scope.launch {
                val bmp = WidgetArtworkRenderer.fetchBitmap(context, snap.artworkUrl, 240)
                if (bmp != null) {
                    WidgetStateStore.saveCachedCover(context, snap.artworkUrl, bmp)
                    renderForIds(context, appWidgetManager, appWidgetIds, WidgetStateStore.loadTrack(context), bmp)
                }
            }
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

        fun updateAll(
            context: Context,
            title: String,
            artist: String,
            artwork: Bitmap?,
            playing: Boolean,
        ) {
            val prev = WidgetStateStore.loadTrack(context)
            val strings = app.ytmdesk.android.ui.DeskStrings.load(context, app.ytmdesk.android.ui.DeskLanguage.load(context))
            val snap = prev.copy(
                title = title.ifBlank { prev.title.ifBlank { strings("黑胶唱机 · YTM Desk") } },
                artist = artist.ifBlank { prev.artist.ifBlank { strings("点击播放音乐") } },
                playing = playing,
            )
            val bmp = artwork ?: WidgetStateStore.getCachedCover(context, snap.artworkUrl)
            renderWithBitmap(context, snap, bmp)
        }

        internal fun renderWithBitmap(context: Context, snap: WidgetTrackSnapshot, rawCover: Bitmap?) {
            val appCtx = context.applicationContext
            val mgr = AppWidgetManager.getInstance(appCtx)
            val ids = mgr.getAppWidgetIds(ComponentName(appCtx, TurntableWidgetProvider::class.java))
            if (ids.isEmpty()) return
            renderForIds(appCtx, mgr, ids, snap, rawCover)
        }

        private fun renderForIds(
            context: Context,
            mgr: AppWidgetManager,
            ids: IntArray,
            snap: WidgetTrackSnapshot,
            rawCover: Bitmap?,
        ) {
            val (topColor, bottomColor) = WidgetArtworkRenderer.extractRichPalette(rawCover)
            val bgBmp = WidgetArtworkRenderer.renderGradientCard(320, 340, 44f, topColor, bottomColor)
            val vinylBmp = WidgetArtworkRenderer.renderVinylDisc(rawCover, 240, snap.playing)

            val openIntent = PendingIntent.getActivity(
                context,
                201,
                Intent(context, MainActivity::class.java).apply {
                    action = MainActivity.ACTION_OPEN_PLAYER
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
                },
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            val prevPi = WidgetCommandRelay.broadcastPendingIntent(context, TurntableWidgetProvider::class.java, 202, WidgetCommandRelay.BROADCAST_PREV)
            val togglePi = WidgetCommandRelay.broadcastPendingIntent(context, TurntableWidgetProvider::class.java, 203, WidgetCommandRelay.BROADCAST_PLAY_PAUSE)
            val nextPi = WidgetCommandRelay.broadcastPendingIntent(context, TurntableWidgetProvider::class.java, 204, WidgetCommandRelay.BROADCAST_NEXT)

            for (id in ids) {
                val views = RemoteViews(context.packageName, R.layout.desk_turntable_widget)
                views.setImageViewBitmap(R.id.turntable_bg, bgBmp)
                views.setImageViewBitmap(R.id.turntable_cover, vinylBmp)
                views.setTextViewText(R.id.turntable_title, snap.title)
                views.setTextViewText(R.id.turntable_artist, snap.artist)
                views.setImageViewResource(
                    R.id.turntable_play_pause,
                    if (snap.playing) R.drawable.ic_widget_pause else R.drawable.ic_widget_play,
                )
                views.setOnClickPendingIntent(R.id.turntable_root, openIntent)
                views.setOnClickPendingIntent(R.id.turntable_prev, prevPi)
                views.setOnClickPendingIntent(R.id.turntable_play_pause, togglePi)
                views.setOnClickPendingIntent(R.id.turntable_next, nextPi)
                mgr.updateAppWidget(id, views)
            }
        }
    }
}
