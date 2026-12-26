package app.ytmdesk.android.catalog

import app.ytmdesk.android.playback.isVideoVariantTitle
import app.ytmdesk.android.playback.radioSongKey

import com.metrolist.innertubex.InnerTube
import com.metrolist.innertubex.InnerTubeHttpException
import com.metrolist.innertubex.models.YouTubeClient
import com.metrolist.innertubex.cipher.YouTubeCipherService
import com.metrolist.innertubex.extraction.InnerTubeExtractor
import com.metrolist.innertubex.extraction.TokenProvider
import com.metrolist.innertubex.extraction.YtConfigParserImpl
import com.metrolist.innertubex.extraction.ContentHints
import com.metrolist.innertubex.extraction.AudioQuality
import com.metrolist.innertubex.extraction.strategy.ContentAwareFallbackStrategy
import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.timeout
import io.ktor.client.request.get
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.serialization.kotlinx.json.json
import io.ktor.client.statement.bodyAsText
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import java.security.MessageDigest
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.*
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import app.ytmdesk.android.core.awaitResponse
import app.ytmdesk.android.core.Diagnostics
import app.ytmdesk.android.core.CatalogResponseParseException
import app.ytmdesk.android.core.YouTubeHttpDiagnostics
import app.ytmdesk.android.core.readLimited
import java.security.SecureRandom

class YouTubeGateway internal constructor(
    private val http: HttpClient,
    private val tokenProvider: TokenProvider? = null,
) {
    constructor() : this(createYouTubeHttpClient(), null)
    val api = InnerTube(http).apply {
        val deviceLocale = locale
        locale = catalogLocale(deviceLocale)
        Diagnostics.record("catalog.client.locale", operation = "hl_${locale.hl}_gl_${locale.gl}")
        if (locale != deviceLocale) {
            Diagnostics.record("catalog.client.locale_normalized", operation = "hl_${deviceLocale.hl}_gl_${deviceLocale.gl}")
        }
    }
    // The SDK's browse flag combines with the account's default. Keep public requests on a separate SDK session.
    private val guestApi = InnerTube(http).apply { locale = api.locale }
    private val guestRefreshLock = Mutex()
    private var lastGuestRefresh: Long? = null
    private val cipher = YouTubeCipherService(http)
    private val extractor = InnerTubeExtractor(
        configParser = YtConfigParserImpl(http, api),
        cipherService = cipher,
        innerTube = api,
        fallbackStrategy = ContentAwareFallbackStrategy(),
        tokenProvider = tokenProvider,
    )
    private val extractionLock = Mutex()
    suspend fun home(): List<Track> = homePage().tracks

    internal suspend fun homePage(continuation: String? = null, asGuest: Boolean = false): CatalogPage =
        loadHomeWithGuestFallback(signedIn && !asGuest, continuation) { login ->
            val mode = if (login) "account" else "guest"
            val stage = if (continuation == null) "initial" else "more"
            suspend fun loadHome(retrying: Boolean = false) =
                catalogRequest("home.$mode.${if (retrying) "retry" else stage}") {
                    parseCatalog(browseBody("FEmusic_home", continuation, login), preserveShelves = true)
                }
            if (login || continuation != null) loadHome() else recoverGuestHome(
                home = ::loadHome,
                renew = ::renewGuestVisitor,
                explore = {
                    catalogRequest("home.guest.explore_fallback") {
                        parseCatalog(browseBody(ExploreSection.Discover.id, null, false), preserveShelves = true)
                    }
                },
            )
        }

    private suspend fun renewGuestVisitor(): Boolean = guestRefreshLock.withLock {
        val now = System.nanoTime()
        if (lastGuestRefresh?.let { now - it < 60_000_000_000L } == true) {
            Diagnostics.record("catalog.guest.visitor_refresh_skipped", operation = "cooldown")
            return@withLock false
        }
        lastGuestRefresh = now
        try {
            val visitor = withTimeoutOrNull(6_000) { guestApi.fetchFreshVisitorData().orEmpty() }
            if (visitor.isNullOrBlank()) {
                Diagnostics.record("catalog.guest.visitor_unavailable", operation = if (visitor == null) "timeout" else "empty")
                return@withLock false
            }
            guestApi.visitorData = visitor
            Diagnostics.record("catalog.guest.visitor_renewed")
            true
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            Diagnostics.record("catalog.guest.visitor_failed", error)
            false
        }
    }

    internal suspend fun newReleases(asGuest: Boolean = false): CatalogPage =
        browseCatalog("FEmusic_new_releases_albums", null, signedIn && !asGuest)
    internal suspend fun mixedForYou(): CatalogPage = browseCatalog("FEmusic_mixed_for_you", null, signedIn)

    internal suspend fun searchSuggestions(input: String): List<String> = searchSuggestionsRich(input).first

    internal suspend fun searchSuggestionsRich(input: String): Pair<List<String>, List<RichSearchSuggestion>> {
        if (signedIn) {
            val authed = runCatching {
                val reply = api.getSearchSuggestions(YouTubeClient.WEB_REMIX, input, setLogin = true)
                if (reply.status.value in 200..299) CatalogParser.richSuggestions(reply.bodyAsText()) else null
            }.getOrNull()
            if (authed != null) return authed
        }
        val reply = guestApi.getSearchSuggestions(YouTubeClient.WEB_REMIX, input, setLogin = false)
        check(reply.status.value in 200..299)
        return CatalogParser.richSuggestions(reply.bodyAsText())
    }

    internal suspend fun radio(videoId: String): List<Track> {
        for (playlist in listOf("RDAMVM$videoId", null)) {
            val reply = try {
                (if (signedIn) api else guestApi).next(YouTubeClient.WEB_REMIX,
                    videoId, playlist, null, null, null, null)
            } catch (error: InnerTubeHttpException) {
                if (playlist == null || error.status.value !in setOf(400, 404)) throw error
                continue
            }
            if (reply.status.value !in 200..299) continue
            val raw = parseCatalog(reply.bodyAsText()).tracks
            val seedKey = raw.firstOrNull { it.id == videoId }?.let { radioSongKey(it.title, it.artist) }
            val seen = mutableSetOf<String>()
            if (seedKey != null) seen += seedKey
            val deduped = raw
                .filterNot { it.id == videoId }
                .sortedBy { if (isVideoVariantTitle(it.title)) 1 else 0 }
                .filter { track ->
                    val key = radioSongKey(track.title, track.artist)
                    seen.add(key.ifEmpty { track.id })
                }
                .take(25)
            if (deduped.isNotEmpty()) return deduped
        }
        return emptyList()
    }
    suspend fun search(query: String): List<Track> = searchPage(query).tracks

    internal suspend fun searchPage(
        query: String,
        section: SearchSection = SearchSection.All,
        continuation: String? = null,
    ): CatalogPage =
        catalogRequest("search.${section.name.lowercase()}${if (continuation != null) ".more" else ""}") {
            val q = query.takeIf { continuation == null }
            val p = section.params.takeIf { continuation == null }
            if (signedIn) {
                try {
                    val response = api.search(YouTubeClient.WEB_REMIX, query = q, params = p, continuation = continuation, setLogin = true)
                    if (response.status.value in 200..299) {
                        return@catalogRequest parseCatalog(response.bodyAsText())
                    }
                } catch (cancelled: kotlinx.coroutines.CancellationException) {
                    throw cancelled
                } catch (error: InnerTubeHttpException) {
                    if (error.status.value !in setOf(400, 401, 403)) throw error
                }
            }
            val response = guestApi.search(YouTubeClient.WEB_REMIX, query = q, params = p, continuation = continuation, setLogin = false)
            if (response.status.value !in 200..299) throw InnerTubeHttpException("search", response.status)
            parseCatalog(response.bodyAsText())
        }

    internal suspend fun resolveArtistCollection(artistName: String, videoId: String? = null): MusicCollection? {
        val clean = artistName.split(Regex("\\s*[•·,、&]\\s*")).firstOrNull()?.trim().orEmpty()
        if (clean.isBlank()) return null
        if (!videoId.isNullOrBlank() && videoId.length == 11) {
            val found = runCatching {
                val reply = (if (signedIn) api else guestApi).next(YouTubeClient.WEB_REMIX, videoId, null, null, null, null, null)
                if (reply.status.value in 200..299) {
                    val m = Regex(""""browseId"\s*:\s*"(UC[A-Za-z0-9_-]{8,60})"""").find(reply.bodyAsText())
                    m?.groupValues?.getOrNull(1)?.let { cid ->
                        MusicCollection(id = cid, title = clean, subtitle = "歌手")
                    }
                } else null
            }.getOrNull()
            if (found != null) return found
        }
        val page = runCatching { searchPage(clean, SearchSection.Artists) }.getOrNull() ?: return null
        return page.collections.firstOrNull { it.isArtist }
    }

    private fun parseCatalog(body: String, preserveShelves: Boolean = false): CatalogPage = try {
        CatalogParser.page(body, preserveShelves = preserveShelves)
    } catch (error: RuntimeException) {
        throw CatalogResponseParseException(error)
    }

    private suspend fun catalogRequest(operation: String, fetch: suspend () -> CatalogPage): CatalogPage {
        val started = System.nanoTime()
        fun elapsed() = (System.nanoTime() - started) / 1_000_000
        return try {
            fetch().also { page ->
                Diagnostics.record("catalog.request.ok", operation = operation, elapsedMs = elapsed(),
                    count = page.tracks.size + page.collections.size, includeNetwork = true)
            }
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            Diagnostics.record("catalog.request.failed", error, operation, elapsed(), includeNetwork = true)
            throw error
        }
    }

    internal suspend fun explore(section: ExploreSection, continuation: String?): CatalogPage =
        CatalogParser.page(browseBody(section.id, continuation, signedIn), preserveShelves = true)

    internal val signedIn get() = !api.cookie.isNullOrBlank()

    internal suspend fun registerPlayback(id: String, enabled: () -> Boolean): Boolean {
        if (!signedIn || !enabled()) return false
        val session = api.sessionSnapshot()
        val client = YouTubeClient.WEB_REMIX
        val response = api.playerWithSessionBound(client = client, videoId = id, playlistId = null,
            signatureTimestamp = null, poToken = null, requestVisitorData = null, requestSession = session)
        check(response.status.value in 200..299)
        val root = Json.parseToJsonElement(response.bodyAsText()).jsonObject
        val url = root["playbackTracking"]?.jsonObject?.get("videostatsPlaybackUrl")?.jsonObject
            ?.get("baseUrl")?.jsonPrimitive?.contentOrNull?.toHttpUrlOrNull() ?: return false
        if (!url.isHttps || url.host !in setOf("s.youtube.com", "www.youtube.com", "music.youtube.com") ||
            url.encodedPath != "/api/stats/playback" || !enabled() || api.sessionSnapshot() != session) return false
        val nonce = ByteArray(12).apply { SecureRandom().nextBytes(this) }
        val cpn = android.util.Base64.encodeToString(nonce,
            android.util.Base64.URL_SAFE or android.util.Base64.NO_PADDING or android.util.Base64.NO_WRAP)
        val registered = api.registerPlaybackWithSession(client = client, url = url.toString(), cpn = cpn,
            playlistId = null, requestSession = session)
        return registered.status.value in 200..299
    }

    internal suspend fun library(category: LibraryCategory, continuation: String?): CatalogPage {
        check(signedIn)
        return browseCatalog(category.id, continuation, true)
    }

    internal suspend fun collection(item: MusicCollection, continuation: String? = null): CatalogPage {
        if (item.id.startsWith("VLRD")) {
            // Personalized mixes can have a playback queue without an ordinary playlist browse page.
            val playlist = item.id.removePrefix("VL")
            val seed = playlist.removePrefix("RDAMVM").takeIf { playlist.startsWith("RDAMVM") && it.length == 11 }
            val reply = api.next(YouTubeClient.WEB_REMIX, seed, playlist, null, null, null, continuation)
            check(reply.status.value in 200..299)
            return CatalogParser.page(reply.bodyAsText())
        }
        if (item.isArtist) {
            if (continuation != null) {
                val body = browseBody(item.id, continuation, signedIn)
                return CatalogParser.page(body)
            }
            val overviewBody = browseBody(item.id, null, signedIn, item.browseParams)
            val overview = CatalogParser.page(overviewBody, preserveShelves = true)
            val songsEndpoint = CatalogParser.artistSongsEndpoint(overviewBody)
            if (songsEndpoint != null) {
                val fetchedSongs = mutableListOf<Track>()
                var nextToken: String? = null
                val seenTokens = hashSetOf<String>()
                try {
                    val firstBody = browseBody(songsEndpoint.browseId, null, signedIn, songsEndpoint.params)
                    val firstPage = CatalogParser.page(firstBody)
                    fetchedSongs += firstPage.tracks
                    nextToken = firstPage.continuation
                    var extraPages = 0
                    while (nextToken != null && extraPages < 5 && fetchedSongs.size < 500 && seenTokens.add(nextToken)) {
                        val moreBody = browseBody(songsEndpoint.browseId, nextToken, signedIn)
                        val morePage = CatalogParser.page(moreBody)
                        if (morePage.tracks.isEmpty()) {
                            nextToken = null
                            break
                        }
                        fetchedSongs += morePage.tracks
                        nextToken = morePage.continuation.takeUnless { it == nextToken }
                        extraPages++
                    }
                } catch (cancelled: kotlinx.coroutines.CancellationException) {
                    throw cancelled
                } catch (error: Exception) {
                    Diagnostics.record("catalog.artist_songs.failed", error)
                }
                val mergedTracks = CatalogParser.mergeArtistSongs(
                    primary = fetchedSongs,
                    fallback = overview.tracks + overview.shelves.flatMap { it.tracks },
                )
                // Keep non-song shelves (Albums / Singles / Related Artists) without duplicating the short top-5 preview
                val nonSongShelves = overview.shelves.filter { it.collections.isNotEmpty() }
                return overview.copy(
                    tracks = mergedTracks,
                    shelves = nonSongShelves,
                    continuation = nextToken,
                )
            }
            val fallbackTracks = CatalogParser.mergeArtistSongs(
                primary = overview.tracks,
                fallback = overview.shelves.flatMap { it.tracks },
            )
            val nonSongShelves = overview.shelves.filter { it.collections.isNotEmpty() }
            return overview.copy(tracks = fallbackTracks, shelves = nonSongShelves)
        }
        if (!item.isAlbum) {
            val body = browseBody(item.id, continuation, signedIn, item.browseParams)
            return CatalogParser.page(body, preserveShelves = false)
        }
        val body = browseBody(item.id, continuation, signedIn)
        val page = CatalogParser.page(body, albumTracksOnly = true, album = item)
        if (continuation != null || page.tracks.isNotEmpty() || page.continuation != null) return page
        val playlist = CatalogParser.albumPlaylist(body) ?: return page
        return CatalogParser.page(browseBody("VL$playlist", null, signedIn), albumTracksOnly = true, album = item)
    }

    private suspend fun browseCatalog(id: String, continuation: String?, login: Boolean): CatalogPage =
        CatalogParser.page(browseBody(id, continuation, login))

    private suspend fun browseBody(id: String, continuation: String?, login: Boolean, params: String? = null): String {
        val session = if (login) api else guestApi
        val reply = session.browse(YouTubeClient.WEB_REMIX, browseId = id.takeIf { continuation == null },
            params = params.takeIf { continuation == null }, continuation = continuation, setLogin = login)
        if (reply.status.value !in 200..299) throw InnerTubeHttpException("browse", reply.status)
        return reply.bodyAsText()
    }

    internal suspend fun createCollection(title: String) {
        check(signedIn)
        require(title.isNotBlank() && title.length <= 120)
        val reply = api.createPlaylist(YouTubeClient.WEB_REMIX, title)
        check(reply.status.value in 200..299 && Json.parseToJsonElement(reply.bodyAsText())
            .jsonObject["playlistId"]?.jsonPrimitive?.contentOrNull?.isNotBlank() == true)
    }

    internal suspend fun addToCollection(item: MusicCollection, track: Track) {
        check(signedIn) { "请先登录 YouTube Music 账号" }
        val bareId = item.id.removePrefix("VL")
        require(item.id.startsWith("VL") && item.id !in setOf("VLLM", "VLSE") && !item.id.startsWith("VLRD")) {
            "该歌单不支持添加歌曲"
        }
        val reply = api.addToPlaylist(YouTubeClient.WEB_REMIX, bareId, track.id)
        val raw = reply.bodyAsText()
        val body = Json.parseToJsonElement(raw).jsonObject
        val status = body["status"]?.jsonPrimitive?.contentOrNull.orEmpty()
        val hasConfirm = body["actions"]?.toString()?.contains("confirmDialogAction") == true
        if (hasConfirm) error("该歌曲已在此歌单中")
        val ok = reply.status.value in 200..299 &&
            (status == "STATUS_SUCCEEDED" || body["playlistEditResults"] != null)
        if (!ok) error("加入歌单失败（HTTP ${reply.status.value} ${status.ifBlank { "未知状态" }}）")
    }

    internal suspend fun renameCollection(item: MusicCollection, title: String) {
        require(title.isNotBlank() && title.length <= 120)
        checkPlaylistEdit(api.renamePlaylist(YouTubeClient.WEB_REMIX, editablePlaylistId(item), title).bodyAsText())
    }

    internal suspend fun removeCollectionTrack(item: MusicCollection, track: Track, entryId: String) {
        checkPlaylistEdit(api.removePlaylistSong(YouTubeClient.WEB_REMIX, editablePlaylistId(item), entryId, track.id).bodyAsText())
    }

    internal suspend fun moveCollectionTrack(item: MusicCollection, entryId: String, successorId: String?) {
        checkPlaylistEdit(api.movePlaylistSong(YouTubeClient.WEB_REMIX, editablePlaylistId(item), entryId, successorId).bodyAsText())
    }

    private fun editablePlaylistId(item: MusicCollection): String {
        check(signedIn)
        require(item.isPlaylist && item.id !in setOf("VLLM", "VLSE") && !item.id.startsWith("VLRD"))
        return item.id.removePrefix("VL")
    }

    private fun checkPlaylistEdit(response: String) {
        check(Json.parseToJsonElement(response).jsonObject["status"]?.jsonPrimitive?.contentOrNull == "STATUS_SUCCEEDED")
    }

    suspend fun stream(
        id: String,
        allowBoundedRange: Boolean = false,
        audioQuality: AudioQuality = AudioQuality.AUTO,
        allowHls: Boolean = true,
    ) =
        extractionLock.withLock {
        val hints = ContentHints()
            .withStreamCapabilities(allowHls = allowHls, allowSabr = false, allowBoundedRange = allowBoundedRange)
        requireNotNull(extractor.extract(videoId = id, hints = hints, audioQuality = audioQuality)) { "No playable stream" }
    }
    suspend fun videoStreamUrl(id: String, maxHeight: Int = 720): String? = extractionLock.withLock {
        val hints = ContentHints(wantVideo = true, maxVideoHeight = maxHeight)
            .withStreamCapabilities(allowHls = false, allowSabr = false, allowBoundedRange = true)
        extractor.extract(videoId = id, hints = hints, audioQuality = AudioQuality.AUTO)
            ?.videoUrl
            ?.takeIf { it.startsWith("https://") }
    }
    private val castHttp by lazy { OkHttpClient.Builder().followRedirects(false).build() }
    internal suspend fun castAudio(id: String): String {
        val stream = stream(id, audioQuality = AudioQuality.MP4)
        val url = stream.audioUrl.toHttpUrlOrNull()
        require(url != null && url.isHttps && (url.host == "googlevideo.com" || url.host.endsWith(".googlevideo.com")) &&
            !stream.requireBoundedRange && !stream.useRangeChunks && stream.sabrBootstrap == null)
        val request = Request.Builder().url(url).header("Range", "bytes=0-0").build()
        castHttp.newCall(request).awaitResponse().use { reply ->
            check(reply.code == 206 && reply.header("Content-Type")?.startsWith("audio/mp4", true) == true)
        }
        return url.toString()
    }
    suspend fun nativeLyrics(id: String): String? {
        fun find(node: JsonElement, predicate: (JsonObject) -> String?): String? = when(node) {
            is JsonObject -> predicate(node) ?: node.values.firstNotNullOfOrNull { find(it, predicate) }
            is JsonArray -> node.firstNotNullOfOrNull { find(it, predicate) }
            else -> null
        }
        val next = api.next(YouTubeClient.WEB_REMIX, id, null, null, null, null)
        check(next.status.value == 200)
        val page = Json.parseToJsonElement(next.bodyAsText())
        val browseId = find(page) { row -> (row["browseId"] as? JsonPrimitive)?.contentOrNull?.takeIf { it.startsWith("MPLY") } } ?: return null
        val response = api.browse(YouTubeClient.WEB_REMIX, browseId = browseId)
        check(response.status.value == 200)
        return find(Json.parseToJsonElement(response.bodyAsText())) { row ->
            val shelf = row["musicDescriptionShelfRenderer"] as? JsonObject
            val description = shelf?.get("description") as? JsonObject
            (description?.get("runs") as? JsonArray)?.joinToString("") { it.jsonObject["text"]?.jsonPrimitive?.contentOrNull.orEmpty() }
        }
    }

    internal suspend fun captions(id: String): List<Pair<String, String>> {
        val response = api.player(YouTubeClient.WEB_REMIX, id, null, null, null)
        if (response.status.value != 200) return emptyList()
        val tracks = YouTubeCaptions.manualTracks(Json.parseToJsonElement(response.bodyAsText()).jsonObject, id)
        return tracks.mapNotNull { track ->
            val reply = http.get(track.url) { timeout { requestTimeoutMillis = 8000 } }
            if (reply.status.value != 200) return@mapNotNull null
            val data = reply.bodyAsText()
            if (data.isBlank() || data.length > 2_000_000) return@mapNotNull null
            runCatching { YouTubeCaptions.parse(data) }.getOrNull()?.takeIf(String::isNotBlank)?.let { track.language to it }
        }
    }

    private val webHttp by lazy {
        OkHttpClient.Builder()
            .connectTimeout(10, java.util.concurrent.TimeUnit.SECONDS)
            .readTimeout(15, java.util.concurrent.TimeUnit.SECONDS)
            .build()
    }

    internal suspend fun songArtistFallback(id: String): String = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
        if (!id.matches(Regex("[A-Za-z0-9_-]{11}"))) return@withContext ""
        runCatching {
            val reply = (if (signedIn) api else guestApi).next(YouTubeClient.WEB_REMIX, id, null, null, null, null, null)
            if (reply.status.value !in 200..299) return@runCatching ""
            val body = reply.bodyAsText()
            CatalogParser.page(body).tracks.firstOrNull { it.id == id }?.artist.orEmpty().ifBlank {
                val root = Json.parseToJsonElement(body)
                var fallback = ""
                fun findAuthor(node: JsonElement?) {
                    if (fallback.isNotEmpty()) return
                    when (node) {
                        is JsonObject -> {
                            (node["videoDetails"] as? JsonObject)?.get("author")?.let {
                                fallback = (it as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()
                            }
                            node.values.forEach(::findAuthor)
                        }
                        is JsonArray -> node.forEach(::findAuthor)
                        else -> Unit
                    }
                }
                findAuthor(root)
                fallback
            }
        }.getOrDefault("")
    }

    internal suspend fun comments(id: String, newestFirst: Boolean = false): CommentsPage =
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            require(id.matches(Regex("[A-Za-z0-9_-]{11}"))) { "当前曲目暂不支持留言加载" }
            suspend fun postNext(extra: JsonObject): String {
                val payload = buildJsonObject {
                    extra.forEach { (k, v) -> put(k, v) }
                    putJsonObject("context") {
                        putJsonObject("client") {
                            put("clientName", "WEB")
                            put("clientVersion", "2.20250101.00.00")
                            put("hl", api.locale.hl)
                            put("gl", api.locale.gl)
                        }
                    }
                }.toString()
                val req = Request.Builder()
                    .url("https://www.youtube.com/youtubei/v1/next")
                    .post(payload.toRequestBody("application/json".toMediaType()))
                    .build()
                return webHttp.newCall(req).awaitResponse().use { res ->
                    check(res.isSuccessful) { "留言服务返回 ${res.code}" }
                    checkNotNull(res.body).byteStream().readLimited(6_000_000).toString(Charsets.UTF_8)
                }
            }
            val initial = postNext(buildJsonObject { put("videoId", id) })
            val token = CatalogParser.findCommentsContinuation(initial, newestFirst)
                ?: return@withContext CommentsPage("", emptyList())
            val page = postNext(buildJsonObject { put("continuation", token) })
            CatalogParser.parseComments(page)
        }

    internal suspend fun accountProfile(): AccountProfile =
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            val cookie = api.cookie?.takeIf(String::isNotBlank) ?: return@withContext AccountProfile()
            val sapisid = cookie.split(';')
                .map { it.trim().split('=', limit = 2) }
                .firstOrNull { it.size == 2 && it[0] in setOf("SAPISID", "__Secure-3PAPISID", "__Secure-1PAPISID") }
                ?.get(1).orEmpty()
            val origin = "https://music.youtube.com"
            val authHeader = if (sapisid.isNotBlank()) {
                val ts = System.currentTimeMillis() / 1000
                val digest = MessageDigest.getInstance("SHA-1")
                    .digest("$ts $sapisid $origin".toByteArray(Charsets.UTF_8))
                    .joinToString("") { "%02x".format(it) }
                "SAPISIDHASH ${ts}_$digest"
            } else ""
            val body = buildJsonObject {
                putJsonObject("context") {
                    putJsonObject("client") {
                        put("clientName", "WEB_REMIX")
                        put("clientVersion", "1.20250101.01.00")
                        put("hl", api.locale.hl)
                        put("gl", api.locale.gl)
                    }
                }
            }.toString()
            val req = Request.Builder()
                .url("$origin/youtubei/v1/account/account_menu?prettyPrint=false")
                .header("Cookie", cookie)
                .header("Origin", origin)
                .header("X-Origin", origin)
                .header("X-Goog-AuthUser", api.authUser)
                .apply { if (authHeader.isNotBlank()) header("Authorization", authHeader) }
                .post(body.toRequestBody("application/json".toMediaType()))
                .build()
            runCatching {
                webHttp.newCall(req).awaitResponse().use { res ->
                    if (!res.isSuccessful) return@use AccountProfile()
                    val text = checkNotNull(res.body).byteStream().readLimited(2_000_000).toString(Charsets.UTF_8)
                    CatalogParser.parseAccountProfile(text)
                }
            }.getOrDefault(AccountProfile())
        }
}

internal suspend fun recoverGuestHome(
    home: suspend (retrying: Boolean) -> CatalogPage, renew: suspend () -> Boolean, explore: suspend () -> CatalogPage,
): CatalogPage {
    val rejected = try {
        return home(false)
    } catch (error: InnerTubeHttpException) {
        if (error.status.value != 400) throw error
        error
    }
    if (renew()) {
        try {
            return home(true)
        } catch (error: InnerTubeHttpException) {
            if (error.status.value != 400) throw error
        }
    }
    val replacement = withTimeoutOrNull(8_000) { explore() }
    if (replacement == null || replacement.tracks.isEmpty() && replacement.collections.isEmpty()) {
        Diagnostics.record("catalog.home.explore_unavailable", operation = if (replacement == null) "timeout" else "empty")
        throw rejected
    }
    return replacement.copy(continuation = null, homeFromExplore = true)
}

internal suspend fun loadHomeWithGuestFallback(
    signedIn: Boolean, continuation: String?, read: suspend (login: Boolean) -> CatalogPage,
): CatalogPage = try {
    read(signedIn)
} catch (error: InnerTubeHttpException) {
    if (!signedIn || continuation != null || error.status.value !in setOf(400, 401, 403)) throw error
    Diagnostics.record("catalog.home.signed_in_failed", error)
    read(false).copy(guestFallback = true).also { Diagnostics.record("catalog.home.guest_loaded") }
}

internal fun createYouTubeHttpClient(configure: io.ktor.client.engine.okhttp.OkHttpConfig.() -> Unit = {}) =
    HttpClient(OkHttp) {
        engine {
            config {
                proxySelector(app.ytmdesk.android.core.ProxyConfig.selector)
                addInterceptor(CatalogLocaleFallback)
                addInterceptor(YouTubeHttpDiagnostics)
            }
            configure()
        }
        install(HttpTimeout) { requestTimeoutMillis = 30_000; connectTimeoutMillis = 15_000 }
        install(ContentNegotiation) {
            json(Json { ignoreUnknownKeys = true; explicitNulls = false; encodeDefaults = true })
        }
    }
