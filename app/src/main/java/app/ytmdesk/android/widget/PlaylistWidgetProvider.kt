package app.ytmdesk.android.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.view.View
import android.widget.RemoteViews
import app.ytmdesk.android.MainActivity
import app.ytmdesk.android.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class PlaylistWidgetProvider : AppWidgetProvider() {
    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        val entries = WidgetStateStore.loadPlaylists(context)
        renderForIds(context, appWidgetManager, appWidgetIds, entries)
        fetchMissingCovers(context.applicationContext, entries)
    }

    companion object {
        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

        internal fun updateCollections(context: Context, entries: List<WidgetPlaylistEntry>) {
            val appCtx = context.applicationContext
            val top4 = entries.distinctBy { it.id }.take(4)
            WidgetStateStore.savePlaylists(appCtx, top4)
            val mgr = AppWidgetManager.getInstance(appCtx)
            val ids = mgr.getAppWidgetIds(ComponentName(appCtx, PlaylistWidgetProvider::class.java))
            if (ids.isEmpty()) return
            renderForIds(appCtx, mgr, ids, top4)
            fetchMissingCovers(appCtx, top4)
        }

        private fun fetchMissingCovers(context: Context, entries: List<WidgetPlaylistEntry>) {
            if (entries.isEmpty()) return
            scope.launch {
                var changed = false
                entries.take(4).forEachIndexed { idx, entry ->
                    if (entry.artworkUrl.isNotBlank() && WidgetStateStore.getPlaylistCover(context, idx, entry.artworkUrl) == null) {
                        val bmp = WidgetArtworkRenderer.fetchBitmap(context, entry.artworkUrl, 160)
                        if (bmp != null) {
                            WidgetStateStore.savePlaylistCover(context, idx, entry.artworkUrl, bmp)
                            changed = true
                        }
                    }
                }
                if (changed) {
                    val mgr = AppWidgetManager.getInstance(context)
                    val ids = mgr.getAppWidgetIds(ComponentName(context, PlaylistWidgetProvider::class.java))
                    if (ids.isNotEmpty()) {
                        renderForIds(context, mgr, ids, WidgetStateStore.loadPlaylists(context))
                    }
                }
            }
        }

        private fun renderForIds(
            context: Context,
            mgr: AppWidgetManager,
            ids: IntArray,
            entries: List<WidgetPlaylistEntry>,
        ) {
            val slotIds = intArrayOf(R.id.playlist_slot_0, R.id.playlist_slot_1, R.id.playlist_slot_2, R.id.playlist_slot_3)
            val artIds = intArrayOf(R.id.playlist_art_0, R.id.playlist_art_1, R.id.playlist_art_2, R.id.playlist_art_3)
            val titleIds = intArrayOf(R.id.playlist_title_0, R.id.playlist_title_1, R.id.playlist_title_2, R.id.playlist_title_3)

            val openLibrary = PendingIntent.getActivity(
                context,
                301,
                Intent(context, MainActivity::class.java).apply {
                    action = MainActivity.ACTION_OPEN_TAB
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
                    putExtra(MainActivity.EXTRA_DESK_TAB, "library")
                },
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )

            for (widgetId in ids) {
                val views = RemoteViews(context.packageName, R.layout.desk_playlist_widget)
                views.setOnClickPendingIntent(R.id.playlist_widget_root, openLibrary)
                views.setOnClickPendingIntent(R.id.playlist_open_library, openLibrary)

                if (entries.isEmpty()) {
                    views.setViewVisibility(R.id.playlist_grid, View.GONE)
                    views.setViewVisibility(R.id.playlist_empty, View.VISIBLE)
                } else {
                    views.setViewVisibility(R.id.playlist_grid, View.VISIBLE)
                    views.setViewVisibility(R.id.playlist_empty, View.GONE)
                    for (i in 0 until 4) {
                        val item = entries.getOrNull(i)
                        if (item == null) {
                            views.setViewVisibility(slotIds[i], View.INVISIBLE)
                            continue
                        }
                        views.setViewVisibility(slotIds[i], View.VISIBLE)
                        views.setTextViewText(titleIds[i], item.title)
                        val cached = WidgetStateStore.getPlaylistCover(context, i, item.artworkUrl)
                        if (cached != null) {
                            views.setImageViewBitmap(artIds[i], WidgetArtworkRenderer.renderRoundedCover(cached, 144, 22f))
                        } else {
                            views.setImageViewResource(artIds[i], R.mipmap.desk_launcher)
                        }
                        val clickIntent = Intent(context, MainActivity::class.java).apply {
                            action = MainActivity.ACTION_OPEN_COLLECTION
                            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
                            putExtra(MainActivity.EXTRA_COLLECTION_ID, item.id)
                            putExtra(MainActivity.EXTRA_COLLECTION_TITLE, item.title)
                            putExtra(MainActivity.EXTRA_COLLECTION_SUBTITLE, item.subtitle)
                            putExtra(MainActivity.EXTRA_COLLECTION_ARTWORK, item.artworkUrl)
                        }
                        val pi = PendingIntent.getActivity(
                            context,
                            310 + i,
                            clickIntent,
                            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                        )
                        views.setOnClickPendingIntent(slotIds[i], pi)
                    }
                }
                mgr.updateAppWidget(widgetId, views)
            }
        }
    }
}
