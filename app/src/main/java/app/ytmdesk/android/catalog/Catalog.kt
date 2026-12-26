package app.ytmdesk.android.catalog

import kotlinx.serialization.json.*
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

data class Track(val id: String, val title: String, val artist: String, val artwork: String = "")
internal data class AccountProfile(val name: String = "", val avatar: String = "", val handle: String = "")
internal data class TrackComment(val id: String, val author: String, val avatar: String, val text: String,
    val published: String, val likes: String)
internal data class CommentsPage(val total: String, val comments: List<TrackComment>)
internal data class MusicCollection(val id: String, val title: String, val subtitle: String, val artwork: String = "",
    val artist: String = "", val browseParams: String? = null) {
    val isAlbum get() = id.startsWith("MPREb_")
    val isPlaylist get() = id.startsWith("VL")
    val isArtist get() = id.startsWith("UC")
    val category get() = when {
        isAlbum -> "专辑"
        isPlaylist -> "歌单"
        id.startsWith("UC") -> "艺人"
        id.startsWith("MPSP") -> "播客"
        else -> "分类"
    }
    val key get() = if (browseParams == null) id else "$id:$browseParams"
}
internal data class SearchTopResult(
    val title: String,
    val subtitle: String = "",
    val artwork: String = "",
    val track: Track? = null,
    val collection: MusicCollection? = null,
)
internal data class RichSearchSuggestion(
    val title: String,
    val subtitle: String = "",
    val artwork: String = "",
    val track: Track? = null,
    val collection: MusicCollection? = null,
)
internal data class CatalogShelf(val title: String, val tracks: List<Track>, val collections: List<MusicCollection>)
internal data class ArtistSongsEndpoint(val browseId: String, val params: String? = null)
internal data class CatalogPage(val tracks: List<Track>, val collections: List<MusicCollection>, val continuation: String?,
    val shelves: List<CatalogShelf> = emptyList(), val editable: Boolean = false,
    val playlistEntryIds: Map<String, String> = emptyMap(), val guestFallback: Boolean = false,
    val homeFromExplore: Boolean = false,
    val topResult: SearchTopResult? = null,
    val didYouMean: String? = null) {
    fun recapPlaylists(): List<MusicCollection> = (
        shelves.filter { recapLabel.containsMatchIn(it.title) }.flatMap { it.collections } +
            collections.filter { recapLabel.containsMatchIn(it.title) || recapLabel.containsMatchIn(it.subtitle) }
        ).filter { it.isPlaylist }.distinctBy { it.id }
}

private val recapLabel = Regex(
    "\\brecaps?\\b|年度(?:回[顾顧]|总结|總結|[盘盤][点點])|(?:音乐|音樂)回[顾顧]|年間(?:まとめ|ランキング)|リキャップ|리캡|연간 결산|\\bimbasan\\b",
    RegexOption.IGNORE_CASE,
)

/** Only music item renderers are parsed; navigation/menu endpoints must never become tracks. */
object CatalogParser {
    fun tracks(json: String): List<Track> = page(json).tracks

    internal fun albumPlaylist(json: String): String? {
        val root = Json.parseToJsonElement(json).jsonObject
        val microformat = root["microformat"] as? JsonObject
        val renderer = microformat?.get("microformatDataRenderer") as? JsonObject
        val url = (renderer?.get("urlCanonical") as? JsonPrimitive)?.contentOrNull?.toHttpUrlOrNull()
        if (url == null || !url.isHttps || url.host !in setOf("music.youtube.com", "www.youtube.com", "youtube.com")) return null
        return url.queryParameter("list")?.takeIf { it.matches(Regex("OLAK5uy_[A-Za-z0-9_-]{1,160}")) }
    }

    private val artistSongsBrowseId = Regex("(?:VL|MPAD)[A-Za-z0-9_-]{1,160}")

    /**
     * Extracts the "All Songs" browse/playlist endpoint from an InnerTube Artist browse response
     * (`musicShelfRenderer.bottomEndpoint`, `moreContentButton`, `title.runs[].navigationEndpoint`,
     * or `watchPlaylistEndpoint` fallback).
     */
    internal fun artistSongsEndpoint(json: String): ArtistSongsEndpoint? = runCatching {
        val root = Json.parseToJsonElement(json)
        val shelves = mutableListOf<JsonObject>()
        fun collectShelves(node: JsonElement) {
            when (node) {
                is JsonObject -> {
                    (node["musicShelfRenderer"] as? JsonObject)?.let(shelves::add)
                    node.values.forEach(::collectShelves)
                }
                is JsonArray -> node.forEach(::collectShelves)
                else -> Unit
            }
        }
        collectShelves(root)

        fun extractFromShelf(shelf: JsonObject): ArtistSongsEndpoint? {
            val candidates = listOf(
                shelf["bottomEndpoint"],
                shelf["moreContentButton"],
                shelf["title"],
                shelf["header"],
            )
            for (candidate in candidates) {
                val browse = firstObject(candidate, "browseEndpoint")
                val browseId = first(browse, "browseId")?.takeIf(artistSongsBrowseId::matches)
                if (browseId != null) {
                    return ArtistSongsEndpoint(browseId, first(browse, "params"))
                }
            }
            for (candidate in candidates) {
                val watch = firstObject(candidate, "watchPlaylistEndpoint")
                val playlistId = first(watch, "playlistId")?.takeIf { it.isNotBlank() && it.length <= 160 }
                if (playlistId != null) {
                    val prefixed = if (playlistId.startsWith("VL")) playlistId else "VL$playlistId"
                    if (artistSongsBrowseId.matches(prefixed)) {
                        return ArtistSongsEndpoint(prefixed, first(watch, "params"))
                    }
                }
            }
            return null
        }

        // Prefer a musicShelfRenderer that actually contains playable song items
        shelves.firstOrNull { shelf ->
            first(shelf["contents"], "videoId") != null && extractFromShelf(shelf) != null
        }?.let(::extractFromShelf)
            ?: shelves.firstNotNullOfOrNull(::extractFromShelf)
    }.getOrNull()

    internal fun mergeArtistSongs(
        primary: List<Track>,
        fallback: List<Track> = emptyList(),
        maxTracks: Int = 1_000,
    ): List<Track> {
        val cap = maxTracks.coerceAtLeast(1)
        val out = linkedMapOf<String, Track>()
        val source = if (primary.isNotEmpty()) primary + fallback else fallback
        for (track in source) {
            if (out.size >= cap) break
            if (track.id.isNotBlank()) out.putIfAbsent(track.id, track)
        }
        return out.values.toList()
    }

    internal fun page(json: String, albumTracksOnly: Boolean = false, album: MusicCollection? = null,
        preserveShelves: Boolean = false): CatalogPage =
        parsePage(Json.parseToJsonElement(json), albumTracksOnly, album, preserveShelves)

    private fun parsePage(root: JsonElement, albumTracksOnly: Boolean = false, album: MusicCollection? = null,
        preserveShelves: Boolean = false): CatalogPage {
        val albumHeader = if (albumTracksOnly && root is JsonObject) {
            findAlbumHeader(root["header"]) ?: findAlbumHeader(root["contents"])
        } else null
        val albumArtist = albumHeader?.let {
            listOf(it["straplineTextOne"], it["subtitle"]).firstNotNullOfOrNull(::artistByline)
                ?: text(it["straplineTextOne"]).trim().takeIf(String::isNotBlank)
                ?: albumArtistCaption(text(it["subtitle"]))
        } ?: album?.let { it.artist.ifBlank { albumArtistCaption(it.subtitle).orEmpty() } }.orEmpty()
        val albumArtwork = galleryArtwork(albumHeader?.get("thumbnail") ?: albumHeader?.get("thumbnailRenderer"))
            ?: album?.artwork.orEmpty()
        val result = linkedMapOf<String, Track>()
        val collections = linkedMapOf<String, MusicCollection>()
        val shelves = mutableListOf<CatalogShelf>()
        val entryIds = linkedMapOf<String, String>()
        var editable = false
        var continuation: String? = null
        var topResult: SearchTopResult? = null
        var didYouMean: String? = null
        fun visit(node: JsonElement, inTrackShelf: Boolean = false) {
            when (node) {
                is JsonArray -> node.forEach { visit(it, inTrackShelf) }
                is JsonObject -> {
                    if (node["musicEditablePlaylistDetailHeaderRenderer"] is JsonObject) editable = true
                    if (topResult == null && !albumTracksOnly) {
                        val card = node["musicCardShelfRenderer"] as? JsonObject
                        if (card != null) {
                            val col = parseCollection(card)
                            val trk = if (col == null) parseItem(card, false, "", "") else null
                            if (trk != null) {
                                val art = trk.artwork.ifBlank { galleryArtwork(card["thumbnail"]).orEmpty() }
                                topResult = SearchTopResult(trk.title, trk.artist.ifBlank { "歌曲" }, art, track = trk)
                            } else if (col != null) {
                                val art = col.artwork.ifBlank { galleryArtwork(card["thumbnail"]).orEmpty() }
                                topResult = SearchTopResult(col.title, col.subtitle.ifBlank { col.category }, art, collection = col)
                            }
                        }
                    }
                    if (didYouMean == null) {
                        val dym = (node["didYouMeanRenderer"] as? JsonObject)
                            ?: (node["showingResultsForRenderer"] as? JsonObject)
                        if (dym != null) {
                            val q = first(dym["correctedQueryEndpoint"], "query")
                                ?: text(dym["correctedQuery"]).trim().takeIf { it.isNotBlank() }
                            if (!q.isNullOrBlank()) didYouMean = q.trim()
                        }
                    }
                    for (name in itemRenderers) {
                        val item = node[name] as? JsonObject ?: continue
                        val collection = if (!albumTracksOnly) parseCollection(item) else null
                        val track = if (collection == null && (!albumTracksOnly || inTrackShelf)) {
                            parseItem(item, albumTracksOnly, albumArtist, albumArtwork)
                        } else null
                        if (track != null) {
                            result.putIfAbsent(track.id, track)
                            val entryId = first(item["playlistItemData"], "playlistSetVideoId")
                                ?: first(item["overlay"], "playlistSetVideoId")
                                ?: first(item["menu"], "setVideoId")
                            if (entryId != null) entryIds.putIfAbsent(track.id, entryId)
                        } else collection?.let { collections.putIfAbsent(it.key, it) }
                    }
                    if (continuation == null && (!albumTracksOnly || inTrackShelf)) {
                        val renderer = node["continuationItemRenderer"] as? JsonObject
                        val endpoint = renderer?.get("continuationEndpoint") as? JsonObject
                        val command = endpoint?.get("continuationCommand") as? JsonObject
                        val next = node["nextContinuationData"] as? JsonObject
                        continuation = ((command?.get("token") ?: next?.get("continuation")) as? JsonPrimitive)
                            ?.contentOrNull?.takeIf { it.isNotBlank() && it.length <= 8192 }
                    }
                    node.forEach { (key, value) ->
                        if (preserveShelves && key in homeShelfRenderers && value is JsonObject) {
                            val parsed = parsePage(value)
                            val header = value["header"]
                            val title = text(firstObject(header, "title") ?: value["title"]).trim()
                            if (title.isNotBlank() && (parsed.tracks.isNotEmpty() || parsed.collections.isNotEmpty())) {
                                shelves += CatalogShelf(title, parsed.tracks, parsed.collections)
                            }
                        }
                        if (!albumTracksOnly || key != "musicCarouselShelfRenderer") {
                            visit(value, inTrackShelf || key in albumTrackShelves)
                        }
                    }
                }
                else -> Unit
            }
        }
        visit(root)
        return CatalogPage(
            result.values.toList(),
            collections.values.toList(),
            continuation,
            shelves,
            editable,
            entryIds,
            topResult = topResult,
            didYouMean = didYouMean,
        )
    }

    internal fun suggestions(json: String): List<String> = richSuggestions(json).first

    internal fun richSuggestions(json: String): Pair<List<String>, List<RichSearchSuggestion>> {
        val phrases = linkedSetOf<String>()
        val entities = linkedMapOf<String, RichSearchSuggestion>()
        fun visit(node: JsonElement) {
            when (node) {
                is JsonObject -> {
                    val renderer = node["searchSuggestionRenderer"] as? JsonObject
                    if (renderer != null) {
                        val phrase = first(renderer["navigationEndpoint"], "query") ?: text(renderer["suggestion"])
                        phrase.trim().takeIf { it.isNotBlank() && it.length <= 160 }?.let(phrases::add)
                    }
                    val item = node["musicResponsiveListItemRenderer"] as? JsonObject
                    if (item != null && entities.size < 4) {
                        val col = parseCollection(item)
                        val trk = if (col == null) parseItem(item, false, "", "") else null
                        if (trk != null) {
                            entities.putIfAbsent("t:${trk.id}", RichSearchSuggestion(trk.title, trk.artist.ifBlank { "歌曲" }, trk.artwork, track = trk))
                        } else if (col != null) {
                            entities.putIfAbsent("c:${col.key}", RichSearchSuggestion(col.title, col.subtitle.ifBlank { col.category }, col.artwork, collection = col))
                        }
                    }
                    node.values.forEach(::visit)
                }
                is JsonArray -> node.forEach(::visit)
                else -> Unit
            }
        }
        visit(Json.parseToJsonElement(json))
        return phrases.take(8) to entities.values.take(4)
    }

    private val homeShelfRenderers = setOf("musicCarouselShelfRenderer", "musicImmersiveCarouselShelfRenderer",
        "musicShelfRenderer", "gridRenderer", "musicCardShelfRenderer")
    private val itemRenderers = listOf("musicResponsiveListItemRenderer", "musicTwoRowItemRenderer",
        "musicMultiRowListItemRenderer", "playlistPanelVideoRenderer", "musicCardShelfRenderer", "musicNavigationButtonRenderer")

    private fun firstObject(node: JsonElement?, key: String): JsonObject? = when (node) {
        is JsonObject -> (node[key] as? JsonObject) ?: node.values.firstNotNullOfOrNull { firstObject(it, key) }
        is JsonArray -> node.firstNotNullOfOrNull { firstObject(it, key) }
        else -> null
    }

    private val albumTrackShelves = setOf("musicShelfRenderer", "musicPlaylistShelfRenderer", "musicShelfContinuation",
        "musicPlaylistShelfContinuation", "appendContinuationItemsAction")

    private fun parseCollection(item: JsonObject): MusicCollection? {
        val columns = item["flexColumns"] as? JsonArray
        // Rows for playlist tracks may link their byline to an artist.
        if (first(item["playlistItemData"], "videoId") != null) return null
        val endpoints = listOf(item["navigationEndpoint"], columns?.firstOrNull(), item["thumbnailOverlay"],
            item["overlay"], item["onTap"], item["clickCommand"])
        val browse = endpoints.firstNotNullOfOrNull {
            firstObject(it, "browseEndpoint")?.takeIf { endpoint -> first(endpoint, "browseId")?.matches(collectionId) == true }
        }
        val id = first(browse, "browseId")
            ?: endpoints.firstNotNullOfOrNull { endpoint ->
                val playlist = firstObject(endpoint, "watchPlaylistEndpoint") ?: firstObject(endpoint, "watchEndpoint")
                    ?.takeIf { first(it, "videoId").isNullOrBlank() }
                first(playlist, "playlistId")?.let { if (it.startsWith("VL")) it else "VL$it" }?.takeIf(collectionId::matches)
            } ?: return null
        val title = text(item["title"] ?: item["buttonText"] ?: columns?.firstOrNull()).trim().takeIf(String::isNotBlank) ?: return null
        val thumbnail = item["thumbnailRenderer"] ?: item["thumbnail"]
        val artwork = galleryArtwork(thumbnail) ?: first(thumbnail, "url").orEmpty()
        val byline = item["subtitle"] ?: columns?.getOrNull(1)
        return MusicCollection(id, title, text(byline).trim(), artwork, artistByline(byline).orEmpty(), first(browse, "params"))
    }
    private val collectionId = Regex("(?:VL|MPREb_|UC|MPSP)[A-Za-z0-9_-]{1,160}|FEmusic_moods_and_genres(?:_category)?")

    private fun findAlbumHeader(node: JsonElement?): JsonObject? = when (node) {
        is JsonObject -> (node["musicResponsiveHeaderRenderer"] as? JsonObject)
            ?: (node["musicDetailHeaderRenderer"] as? JsonObject)
            ?: node.values.firstNotNullOfOrNull(::findAlbumHeader)
        is JsonArray -> node.firstNotNullOfOrNull(::findAlbumHeader)
        else -> null
    }

    private fun artistByline(node: JsonElement?): String? {
        val artists = linkedSetOf<String>()
        fun visit(element: JsonElement?) {
            when (element) {
                is JsonObject -> {
                    val endpoint = element["navigationEndpoint"]
                    if (first(endpoint, "pageType") == "MUSIC_PAGE_TYPE_ARTIST" ||
                        first(endpoint, "browseId")?.startsWith("UC") == true) {
                        (element["text"] as? JsonPrimitive)?.contentOrNull?.trim()
                            ?.takeIf(String::isNotBlank)?.let(artists::add)
                    }
                    element.values.forEach(::visit)
                }
                is JsonArray -> element.forEach(::visit)
                else -> Unit
            }
        }
        visit(node)
        return artists.joinToString(", ").takeIf(String::isNotBlank)
    }

    private fun albumArtistCaption(value: String): String? {
        val parts = value.split('•', '·').map(String::trim)
        val labels = setOf("album", "single", "ep", "专辑", "專輯", "单曲", "單曲", "アルバム", "シングル", "앨범", "싱글")
        return parts.filter { it.isNotBlank() && it.lowercase() !in labels &&
            !it.matches(Regex("(?:19|20)\\d{2}(?:年|년)?")) && !it.first().isDigit()
        }.singleOrNull()
    }

    private fun galleryArtwork(node: JsonElement?): String? = when (node) {
        is JsonObject -> {
            val thumbnails = node["thumbnails"] as? JsonArray
            thumbnails?.mapNotNull { it as? JsonObject }?.mapNotNull {
                val url = (it["url"] as? JsonPrimitive)?.contentOrNull?.takeIf(String::isNotBlank)
                val width = (it["width"] as? JsonPrimitive)?.intOrNull ?: 0
                url?.let { value -> upgradeArtworkUrl(value) to width }
            }?.maxByOrNull { it.second.coerceAtMost(1200) }?.first
                ?: node.values.firstNotNullOfOrNull(::galleryArtwork)
        }
        is JsonArray -> node.firstNotNullOfOrNull(::galleryArtwork)
        else -> null
    }

    private fun first(node: JsonElement?, key: String): String? = when (node) {
            is JsonObject -> (node[key] as? JsonPrimitive)?.contentOrNull
                ?: node.values.firstNotNullOfOrNull { first(it, key) }
            is JsonArray -> node.firstNotNullOfOrNull { first(it, key) }
            else -> null
        }
    private fun text(node: JsonElement?): String = when (node) {
            is JsonObject -> (node["text"] as? JsonPrimitive)?.contentOrNull
                ?: (node["simpleText"] as? JsonPrimitive)?.contentOrNull
                ?: node.values.joinToString("") { text(it) }
            is JsonArray -> node.joinToString("") { text(it) }
            else -> ""
        }
    private fun parseItem(item: JsonObject, albumTrack: Boolean, albumArtist: String, albumArtwork: String): Track? {
        val columns = item["flexColumns"] as? JsonArray
        val id = (item["videoId"] as? JsonPrimitive)?.contentOrNull ?: first(item["playlistItemData"], "videoId")
            ?: first(item["navigationEndpoint"], "videoId")
            ?: first(item["onTap"], "videoId")
            ?: first(item["thumbnailOverlay"], "videoId")
            ?: first(item["overlay"], "videoId")
            ?: first(columns?.firstOrNull(), "videoId") ?: return null
        if (!id.matches(Regex("[A-Za-z0-9_-]{11}"))) return null
        val title = text(item["title"] ?: columns?.firstOrNull()).trim()
        if (title.isBlank()) return null
        val durationPattern = Regex("^(?:\\d+:)?\\d{1,2}:\\d{2}$")
        val bylineCandidates = listOfNotNull(
            item["shortBylineText"],
            item["longBylineText"],
            item["subtitle"],
            item["secondTitle"],
            columns?.getOrNull(1),
            columns?.getOrNull(2),
        )
        fun cleanBylineText(node: JsonElement?): String? = text(node)
            .split('•', '·')
            .map(String::trim)
            .filter { it.isNotBlank() && !durationPattern.matches(it) && !it.matches(Regex("[0-9.,\\s]+")) }
            .joinToString(" • ")
            .takeIf(String::isNotBlank)
        val extracted = bylineCandidates.firstNotNullOfOrNull { node ->
            artistByline(node) ?: cleanBylineText(node)
        }
        val artist = extracted.orEmpty().ifBlank { if (albumTrack) albumArtist else "" }
        val thumbnail = item["thumbnailRenderer"] ?: item["thumbnail"]
        val artwork = galleryArtwork(thumbnail) ?: first(thumbnail, "url")?.let(::upgradeArtworkUrl)
            ?: albumArtwork.takeIf(String::isNotBlank)?.let(::upgradeArtworkUrl)
            ?: if (albumTrack) "https://i.ytimg.com/vi/$id/hqdefault.jpg" else ""
        return Track(id, title, artist, artwork)
    }

    internal fun findCommentsContinuation(json: String, newestFirst: Boolean): String? {
        val root = runCatching { Json.parseToJsonElement(json).jsonObject }.getOrNull() ?: return null
        val panels = root["engagementPanels"] as? JsonArray ?: return null
        var fallback: String? = null
        for (panel in panels) {
            val renderer = (panel as? JsonObject)?.get("engagementPanelSectionListRenderer") as? JsonObject ?: continue
            val id = (renderer["panelIdentifier"] as? JsonPrimitive)?.contentOrNull.orEmpty()
            if ("comment" !in id) continue
            if (newestFirst) {
                val menu = firstObject(renderer, "sortFilterSubMenuRenderer")
                val items = menu?.get("subMenuItems") as? JsonArray
                val second = items?.getOrNull(1) as? JsonObject
                val sortToken = first(second?.get("serviceEndpoint"), "token")
                if (!sortToken.isNullOrBlank()) return sortToken
            }
            if (fallback.isNullOrBlank()) fallback = first(renderer, "token")
        }
        return fallback
    }

    internal fun parseComments(json: String): CommentsPage {
        val root = runCatching { Json.parseToJsonElement(json) }.getOrNull() ?: return CommentsPage("", emptyList())
        var total = ""
        val likesByKey = hashMapOf<String, String>()
        fun scanMeta(node: JsonElement?) {
            when (node) {
                is JsonObject -> {
                    val header = node["commentsHeaderRenderer"] as? JsonObject
                    if (header != null && total.isEmpty()) {
                        total = text(header["countText"] ?: header["commentsCount"]).trim()
                    }
                    val toolbar = node["engagementToolbarStateEntityPayload"] as? JsonObject
                    val key = (toolbar?.get("key") as? JsonPrimitive)?.contentOrNull
                    if (!key.isNullOrBlank()) {
                        val likes = ((toolbar["likeCountNotliked"] ?: toolbar["likeCount"]) as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()
                        if (likes.isNotEmpty() && likes != "0") likesByKey[key] = likes
                    }
                    node.values.forEach(::scanMeta)
                }
                is JsonArray -> node.forEach(::scanMeta)
                else -> Unit
            }
        }
        scanMeta(root)

        val comments = mutableListOf<TrackComment>()
        val seen = hashSetOf<String>()
        fun scanPayloads(node: JsonElement?) {
            if (comments.size >= 40) return
            when (node) {
                is JsonObject -> {
                    val payload = node["commentEntityPayload"] as? JsonObject
                    if (payload != null) {
                        val props = payload["properties"] as? JsonObject
                        val id = (props?.get("commentId") as? JsonPrimitive)?.contentOrNull.orEmpty()
                        val body = ((props?.get("content") as? JsonObject)?.get("content") as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()
                        if (body.isNotEmpty() && (id.isEmpty() || seen.add(id))) {
                            val authorObj = payload["author"] as? JsonObject
                            val author = (authorObj?.get("displayName") as? JsonPrimitive)?.contentOrNull?.trim().orEmpty().ifEmpty { "听众" }
                            val avatar = (authorObj?.get("avatarThumbnailUrl") as? JsonPrimitive)?.contentOrNull.orEmpty().let {
                                if (it.isNotBlank()) upgradeArtworkUrl(it, 240) else ""
                            }
                            val published = (props?.get("publishedTime") as? JsonPrimitive)?.contentOrNull.orEmpty()
                            val tbKey = (props?.get("toolbarStateKey") as? JsonPrimitive)?.contentOrNull.orEmpty()
                            val likes = likesByKey[tbKey] ?: ((payload["toolbar"] as? JsonObject)?.get("likeCountNotliked") as? JsonPrimitive)
                                ?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() && it != "0" }.orEmpty()
                            comments += TrackComment(id.ifEmpty { "c-${comments.size}" }, author, avatar, body, published, likes)
                        }
                    }
                    node.values.forEach(::scanPayloads)
                }
                is JsonArray -> node.forEach(::scanPayloads)
                else -> Unit
            }
        }
        scanPayloads(root)

        if (comments.isEmpty()) {
            fun scanLegacy(node: JsonElement?) {
                if (comments.size >= 40) return
                when (node) {
                    is JsonObject -> {
                        val renderer = node["commentRenderer"] as? JsonObject
                        if (renderer != null) {
                            val id = (renderer["commentId"] as? JsonPrimitive)?.contentOrNull.orEmpty()
                            val body = text(renderer["contentText"]).trim()
                            if (body.isNotEmpty() && (id.isEmpty() || seen.add(id))) {
                                val author = text(renderer["authorText"]).trim().ifEmpty { "听众" }
                                val avatar = galleryArtwork(renderer["authorThumbnail"]).orEmpty()
                                val published = text(renderer["publishedTimeText"]).trim()
                                val likes = text(renderer["voteCount"]).trim().takeIf { it != "0" }.orEmpty()
                                comments += TrackComment(id.ifEmpty { "c-${comments.size}" }, author, avatar, body, published, likes)
                            }
                        }
                        node.values.forEach(::scanLegacy)
                    }
                    is JsonArray -> node.forEach(::scanLegacy)
                    else -> Unit
                }
            }
            scanLegacy(root)
        }
        return CommentsPage(total, comments)
    }

    internal fun parseAccountProfile(json: String): AccountProfile {
        val root = runCatching { Json.parseToJsonElement(json) }.getOrNull() ?: return AccountProfile()
        val header = firstObject(root, "activeAccountHeaderRenderer") ?: return AccountProfile()
        val rawName = text(header["accountName"]).trim()
        val name = if (rawName in GENERIC_AVATAR_PLACEHOLDERS) "" else rawName
        val handle = text(header["channelHandle"] ?: header["email"]).trim()
        val avatar = galleryArtwork(header["accountPhoto"]).orEmpty()
        return AccountProfile(name, avatar, handle)
    }

    private val GENERIC_AVATAR_PLACEHOLDERS = setOf(
        "打开头像菜单", "開啟頭像選單", "Open avatar menu", "Open account menu", "Account menu", "Open menu",
    )
}

internal fun upgradeArtworkUrl(raw: String, size: Int = 1200): String {
    val normalized = if (raw.startsWith("//")) "https:$raw" else raw
    val uri = normalized.toHttpUrlOrNull() ?: return normalized
    val host = uri.host.lowercase()
    return when {
        host.endsWith("googleusercontent.com") || host.endsWith("ggpht.com") -> {
            when {
                normalized.contains(Regex("=w\\d+-h\\d+", RegexOption.IGNORE_CASE)) ->
                    normalized.replace(Regex("=w\\d+-h\\d+[^/?#\\s]*", RegexOption.IGNORE_CASE), "=w$size-h$size-l90-rj")
                normalized.contains(Regex("=s\\d+", RegexOption.IGNORE_CASE)) ->
                    normalized.replace(Regex("=s\\d+[^/?#\\s]*", RegexOption.IGNORE_CASE), "=s$size-c-no")
                else -> normalized
            }
        }
        host == "i.ytimg.com" || host.endsWith(".ytimg.com") -> normalized
            .replace("/mqdefault.jpg", "/hqdefault.jpg")
            .replace("/default.jpg", "/hqdefault.jpg")
        else -> normalized
    }
}
