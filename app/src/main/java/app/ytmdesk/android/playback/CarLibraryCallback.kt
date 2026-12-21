package app.ytmdesk.android.playback

import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.LibraryResult
import androidx.media3.session.MediaLibraryService.LibraryParams
import androidx.media3.session.MediaLibraryService.MediaLibrarySession
import androidx.media3.session.MediaSession
import androidx.media3.session.SessionError
import app.ytmdesk.android.DeskApplication
import app.ytmdesk.android.catalog.Track
import com.google.common.collect.ImmutableList
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.MoreExecutors
import com.google.common.util.concurrent.SettableFuture
import kotlinx.coroutines.*

@UnstableApi
internal open class CarLibraryCallback(private val desk: DeskApplication, private val scope: CoroutineScope) : MediaLibrarySession.Callback {
    private val recent = desk.recents
    private val folders = listOf(folder("car:recent", "最近播放"), folder("car:offline", "离线音乐"), folder("car:home", "推荐歌曲"))
    private val searches = linkedMapOf<String, List<Track>>()
    private var recommendationTracks = emptyList<Track>()

    override fun onGetLibraryRoot(session: MediaLibrarySession, browser: MediaSession.ControllerInfo, params: LibraryParams?) =
        Futures.immediateFuture(LibraryResult.ofItem(folder("car:root", "YTM Desk"), params))

    override fun onGetChildren(session: MediaLibrarySession, browser: MediaSession.ControllerInfo, parentId: String,
        page: Int, pageSize: Int, params: LibraryParams?): ListenableFuture<LibraryResult<ImmutableList<MediaItem>>> = result {
        val rows = when (parentId) {
            "car:root" -> folders
            "car:recent" -> recent.read().map(::playable)
            "car:offline" -> desk.offline.tracks().map(::playable)
            "car:home" -> withTimeout(15_000) { desk.gateway.home() }.also { recommendationTracks = it }.map(::playable)
            else -> return@result LibraryResult.ofError(SessionError.ERROR_BAD_VALUE)
        }
        LibraryResult.ofItemList(mediaPage(rows, page, pageSize), params)
    }

    override fun onGetItem(session: MediaLibrarySession, browser: MediaSession.ControllerInfo, mediaId: String):
        ListenableFuture<LibraryResult<MediaItem>> = result {
        val item = folders.firstOrNull { it.mediaId == mediaId } ?: knownTrack(mediaId)?.let(::playable)
        if (item == null) LibraryResult.ofError(SessionError.ERROR_BAD_VALUE) else LibraryResult.ofItem(item, null)
    }

    override fun onSearch(session: MediaLibrarySession, browser: MediaSession.ControllerInfo, query: String, params: LibraryParams?):
        ListenableFuture<LibraryResult<Void>> = result {
        val term = query.trim().take(200)
        if (term.isEmpty()) return@result LibraryResult.ofError(SessionError.ERROR_BAD_VALUE)
        val rows = withTimeout(15_000) { desk.gateway.search(term) }
        searches[term] = rows
        if (searches.size > 8) searches.remove(searches.keys.first())
        session.notifySearchResultChanged(browser, query, rows.size, params)
        LibraryResult.ofVoid(params)
    }

    override fun onGetSearchResult(session: MediaLibrarySession, browser: MediaSession.ControllerInfo, query: String, page: Int,
        pageSize: Int, params: LibraryParams?): ListenableFuture<LibraryResult<ImmutableList<MediaItem>>> = result {
        val rows = searches[query.trim().take(200)].orEmpty()
        LibraryResult.ofItemList(mediaPage(rows, page, pageSize).map(::playable), params)
    }

    private suspend fun knownTrack(id: String): Track? =
        recent.read().firstOrNull { it.id == id } ?: desk.offline.tracks().firstOrNull { it.id == id }
            ?: recommendationTracks.firstOrNull { it.id == id }
            ?: searches.values.firstNotNullOfOrNull { rows -> rows.firstOrNull { it.id == id } }

    protected fun resolvePlaybackItems(items: List<MediaItem>): ListenableFuture<List<MediaItem>> = future {
        val resolved = if (items.isNotEmpty() && items.all { it.mediaId.matches(videoId) }) items else {
            val query = items.singleOrNull()?.requestMetadata?.searchQuery?.trim()?.take(200)
            require(!query.isNullOrBlank())
            val songs = searches[query] ?: withTimeout(15_000) { desk.gateway.search(query) }
            check(songs.isNotEmpty())
            songs.take(80).map(::playable)
        }
        resolved.map { item ->
            val source = if (desk.offline.audio(item.mediaId) == null) "track" else "offline"
            val localCover = desk.offline.coverFile(item.mediaId)
            val builder = item.buildUpon().setUri("ytmdesk://$source/${item.mediaId}")
            if (localCover != null) {
                builder.setMediaMetadata(
                    item.mediaMetadata.buildUpon()
                        .setArtworkUri(android.net.Uri.fromFile(localCover))
                        .build(),
                )
            }
            builder.build()
        }
    }

    private val videoId = Regex("[A-Za-z0-9_-]{11}")
    private fun <T : Any> result(block: suspend () -> LibraryResult<T>): ListenableFuture<LibraryResult<T>> = future {
        try { block() }
        catch (_: TimeoutCancellationException) { LibraryResult.ofError<T>(SessionError.ERROR_IO) }
        catch (e: CancellationException) { throw e }
        catch (_: Exception) { LibraryResult.ofError<T>(SessionError.ERROR_IO) }
    }

    protected fun <T : Any> future(block: suspend () -> T): ListenableFuture<T> {
        val future = SettableFuture.create<T>()
        val job = scope.launch {
            try { future.set(block()) }
            catch (e: CancellationException) { future.cancel(false); throw e }
            catch (e: Exception) { future.setException(e) }
        }
        future.addListener({ if (future.isCancelled) job.cancel() }, MoreExecutors.directExecutor())
        job.invokeOnCompletion { if (job.isCancelled) future.cancel(false) }
        return future
    }

    private fun folder(id: String, title: String) = MediaItem.Builder().setMediaId(id)
        .setMediaMetadata(MediaMetadata.Builder().setTitle(title).setIsBrowsable(true).setIsPlayable(false)
            .setMediaType(MediaMetadata.MEDIA_TYPE_FOLDER_MIXED).build()).build()

    private fun playable(track: Track) = track.mediaItem()
}

internal fun <T> mediaPage(rows: List<T>, page: Int, pageSize: Int): List<T> {
    if (page < 0 || pageSize <= 0) return emptyList()
    val start = page.toLong() * pageSize
    val end = (start + pageSize).coerceAtMost(rows.size.toLong())
    return if (start >= end) emptyList() else rows.subList(start.toInt(), end.toInt())
}
