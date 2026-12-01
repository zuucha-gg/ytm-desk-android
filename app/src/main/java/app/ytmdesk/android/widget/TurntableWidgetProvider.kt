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

class TurntableWidgetProvider : AppWidgetProvider() {
    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        updateAll(context, currentTitle, currentArtist, currentArtworkBmp, currentPlaying)
    }

    companion object {
        @Volatile private var currentTitle: String = "黑胶唱机 · YTM Desk"
        @Volatile private var currentArtist: String = "点击播放音乐"
        @Volatile private var currentPlaying: Boolean = false
        @Volatile private var currentArtworkBmp: Bitmap? = null

        fun updateAll(
            context: Context,
            title: String,
            artist: String,
            artwork: Bitmap?,
            playing: Boolean,
        ) {
            currentTitle = title.ifBlank { "黑胶唱机 · YTM Desk" }
            currentArtist = artist.ifBlank { "点击播放音乐" }
            currentPlaying = playing
            if (artwork != null) currentArtworkBmp = artwork

            val mgr = AppWidgetManager.getInstance(context)
            val ids = mgr.getAppWidgetIds(ComponentName(context, TurntableWidgetProvider::class.java))
            if (ids.isEmpty()) return

            val views = RemoteViews(context.packageName, R.layout.desk_turntable_widget)
            views.setTextViewText(R.id.turntable_title, currentTitle)
            views.setTextViewText(R.id.turntable_artist, currentArtist)
            views.setTextViewText(R.id.turntable_play_pause, if (currentPlaying) "⏸ 暂停" else "▶ 播放")
            if (currentArtworkBmp != null) {
                views.setImageViewBitmap(R.id.turntable_cover, currentArtworkBmp)
            } else {
                views.setImageViewResource(R.id.turntable_cover, R.mipmap.desk_launcher)
            }

            val openIntent = PendingIntent.getActivity(
                context,
                201,
                Intent(context, MainActivity::class.java).apply { flags = Intent.FLAG_ACTIVITY_SINGLE_TOP },
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            val toggleIntent = PendingIntent.getService(
                context,
                202,
                Intent(context, PlaybackService::class.java).apply { action = "app.ytmdesk.WIDGET_TOGGLE" },
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            views.setOnClickPendingIntent(R.id.turntable_root, openIntent)
            views.setOnClickPendingIntent(R.id.turntable_play_pause, toggleIntent)
            mgr.updateAppWidget(ids, views)
        }
    }
}
