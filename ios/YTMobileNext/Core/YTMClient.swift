import CryptoKit
import Foundation

public enum YTMClientError: LocalizedError, Sendable {
    case invalidURL
    case httpError(Int, String)
    case invalidResponse
    case notSignedIn
    case streamUnavailable(String)

    public var errorDescription: String? {
        switch self {
        case .invalidURL:
            return "Invalid YouTube Music URL"
        case .httpError(let code, let endpoint):
            return "YouTube Music HTTP \(code) (\(endpoint))"
        case .invalidResponse:
            return "Invalid response from YouTube Music"
        case .notSignedIn:
            return "请先登录 YouTube Music 账号"
        case .streamUnavailable(let reason):
            return reason
        }
    }
}

public actor YTMClient {
    private static let cookieDefaultsKey = "ytm_mobile_next_cookie"
    private static let authUserDefaultsKey = "ytm_mobile_next_auth_user"
    private static let musicOrigin = "https://music.youtube.com"
    private static let youtubeOrigin = "https://www.youtube.com"

    private let session: URLSession
    private var cookie: String
    private var authUser: String
    private var visitorData: String?

    public init() {
        let config = URLSessionConfiguration.default
        config.timeoutIntervalForRequest = 20
        config.timeoutIntervalForResource = 45
        config.httpShouldSetCookies = false
        self.session = URLSession(configuration: config)
        self.cookie = UserDefaults.standard.string(forKey: Self.cookieDefaultsKey) ?? ""
        self.authUser = UserDefaults.standard.string(forKey: Self.authUserDefaultsKey) ?? "0"
    }

    public var isSignedIn: Bool {
        !cookie.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
    }

    public func currentCookie() -> String {
        cookie
    }

    public func setCookie(_ newCookie: String, authUser: String = "0") {
        let trimmed = newCookie.trimmingCharacters(in: .whitespacesAndNewlines)
        self.cookie = trimmed
        self.authUser = authUser.isEmpty ? "0" : authUser
        if trimmed.isEmpty {
            UserDefaults.standard.removeObject(forKey: Self.cookieDefaultsKey)
        } else {
            UserDefaults.standard.set(trimmed, forKey: Self.cookieDefaultsKey)
        }
        UserDefaults.standard.set(self.authUser, forKey: Self.authUserDefaultsKey)
    }

    public func clearCookie() {
        setCookie("")
    }

    // MARK: - Public API

    public func fetchHome(continuation: String? = nil) async throws -> [HomeShelf] {
        let useLogin = isSignedIn
        do {
            let data = try await browseRequest(
                browseId: continuation == nil ? "FEmusic_home" : nil,
                params: nil,
                continuation: continuation,
                authenticated: useLogin
            )
            let parsed = try parseCatalogJSON(data, preserveShelves: true)
            if !parsed.shelves.isEmpty {
                return parsed.shelves
            }
            if !parsed.tracks.isEmpty || !parsed.collections.isEmpty {
                let items = parsed.tracks.map(HomeItem.fromTrack) + parsed.collections.map(HomeItem.fromCollection)
                return [HomeShelf(title: "为你推荐", items: items)]
            }
        } catch let error as YTMClientError {
            if useLogin, continuation == nil, case .httpError(let code, _) = error, [400, 401, 403].contains(code) {
                let guestData = try await browseRequest(
                    browseId: "FEmusic_home",
                    params: nil,
                    continuation: nil,
                    authenticated: false
                )
                let parsed = try parseCatalogJSON(guestData, preserveShelves: true)
                if !parsed.shelves.isEmpty { return parsed.shelves }
            } else if !useLogin, continuation == nil {
                // Fallback to Explore if guest home returns 400
                let exploreData = try await browseRequest(
                    browseId: "FEmusic_explore",
                    params: nil,
                    continuation: nil,
                    authenticated: false
                )
                let parsed = try parseCatalogJSON(exploreData, preserveShelves: true)
                if !parsed.shelves.isEmpty { return parsed.shelves }
            }
            throw error
        }
        return []
    }

    public func search(query: String, params: String? = nil, continuation: String? = nil) async throws -> SearchResults {
        let trimmed = query.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmed.isEmpty || continuation != nil else {
            return SearchResults(query: "")
        }
        var body: [String: Any] = [
            "context": webRemixContext()
        ]
        if let continuation, !continuation.isEmpty {
            body["continuation"] = continuation
        } else {
            body["query"] = trimmed
            if let params, !params.isEmpty {
                body["params"] = params
            }
        }

        let data: Data
        if isSignedIn {
            do {
                data = try await postInnerTube(
                    baseURL: Self.musicOrigin,
                    path: "/youtubei/v1/search?prettyPrint=false",
                    payload: body,
                    authenticated: true
                )
            } catch let error as YTMClientError {
                if case .httpError(let code, _) = error, [400, 401, 403].contains(code) {
                    data = try await postInnerTube(
                        baseURL: Self.musicOrigin,
                        path: "/youtubei/v1/search?prettyPrint=false",
                        payload: body,
                        authenticated: false
                    )
                } else {
                    throw error
                }
            }
        } else {
            data = try await postInnerTube(
                baseURL: Self.musicOrigin,
                path: "/youtubei/v1/search?prettyPrint=false",
                payload: body,
                authenticated: false
            )
        }

        let parsed = try parseCatalogJSON(data, preserveShelves: false)
        return SearchResults(
            query: trimmed,
            tracks: parsed.tracks,
            collections: parsed.collections,
            topResult: parsed.topResult,
            didYouMean: parsed.didYouMean,
            continuation: parsed.continuation
        )
    }

    public func fetchCollection(
        browseId: String,
        params: String? = nil,
        continuation: String? = nil,
        titleHint: String = "",
        subtitleHint: String = "",
        artworkHint: String = ""
    ) async throws -> CollectionDetail {
        let useLogin = isSignedIn

        // Personalized mixes (VLRD...) use /next endpoint
        if browseId.hasPrefix("VLRD") {
            let playlistId = String(browseId.dropFirst(2))
            let seed: String? = playlistId.hasPrefix("RDAMVM") && playlistId.count == 17
                ? String(playlistId.dropFirst(6))
                : nil
            var payload: [String: Any] = [
                "context": webRemixContext(),
                "playlistId": playlistId
            ]
            if let seed { payload["videoId"] = seed }
            if let continuation { payload["continuation"] = continuation }
            let data = try await postInnerTube(
                baseURL: Self.musicOrigin,
                path: "/youtubei/v1/next?prettyPrint=false",
                payload: payload,
                authenticated: useLogin
            )
            let parsed = try parseCatalogJSON(data, preserveShelves: false)
            return CollectionDetail(
                id: browseId,
                title: titleHint.isEmpty ? "精选电台" : titleHint,
                subtitle: subtitleHint,
                artwork: artworkHint.isEmpty ? (parsed.tracks.first?.artwork ?? "") : artworkHint,
                tracks: parsed.tracks,
                shelves: [],
                continuation: parsed.continuation,
                browseParams: params
            )
        }

        // Artist page (UC...) with full Songs endpoint extraction
        if browseId.hasPrefix("UC") {
            if let continuation {
                let data = try await browseRequest(
                    browseId: nil,
                    params: nil,
                    continuation: continuation,
                    authenticated: useLogin
                )
                let parsed = try parseCatalogJSON(data, preserveShelves: false)
                return CollectionDetail(
                    id: browseId,
                    title: titleHint,
                    subtitle: subtitleHint,
                    artwork: artworkHint,
                    tracks: parsed.tracks,
                    shelves: [],
                    continuation: parsed.continuation,
                    browseParams: params
                )
            }

            let overviewData = try await browseRequest(
                browseId: browseId,
                params: params,
                continuation: nil,
                authenticated: useLogin
            )
            let overviewRoot = try parseJSONObject(overviewData)
            let overview = parseCatalogObject(overviewRoot, preserveShelves: true)
            let headerInfo = extractHeaderInfo(overviewRoot)
            let songsEndpoint = extractArtistSongsEndpoint(overviewRoot)

            var fetchedSongs: [Track] = []
            var nextToken: String? = nil

            if let endpoint = songsEndpoint {
                var seenTokens = Set<String>()
                do {
                    let firstData = try await browseRequest(
                        browseId: endpoint.browseId,
                        params: endpoint.params,
                        continuation: nil,
                        authenticated: useLogin
                    )
                    let firstPage = try parseCatalogJSON(firstData, preserveShelves: false)
                    fetchedSongs.append(contentsOf: firstPage.tracks)
                    nextToken = firstPage.continuation
                    var extraPages = 0
                    while let token = nextToken, extraPages < 5, fetchedSongs.count < 500, seenTokens.insert(token).inserted {
                        let moreData = try await browseRequest(
                            browseId: nil,
                            params: nil,
                            continuation: token,
                            authenticated: useLogin
                        )
                        let morePage = try parseCatalogJSON(moreData, preserveShelves: false)
                        if morePage.tracks.isEmpty {
                            nextToken = nil
                            break
                        }
                        fetchedSongs.append(contentsOf: morePage.tracks)
                        nextToken = (morePage.continuation == token) ? nil : morePage.continuation
                        extraPages += 1
                    }
                } catch {
                    // Fall back gracefully to overview tracks
                }
            }

            let mergedTracks = mergeUniqueTracks(
                primary: fetchedSongs,
                fallback: overview.tracks + overview.shelves.flatMap(\.tracks)
            )
            let nonSongShelves = overview.shelves.filter { !$0.collections.isEmpty }
            return CollectionDetail(
                id: browseId,
                title: headerInfo.title.isEmpty ? titleHint : headerInfo.title,
                subtitle: headerInfo.subtitle.isEmpty ? subtitleHint : headerInfo.subtitle,
                artwork: headerInfo.artwork.isEmpty ? artworkHint : headerInfo.artwork,
                tracks: mergedTracks,
                shelves: nonSongShelves,
                continuation: nextToken,
                browseParams: params,
                artistSongsBrowseId: songsEndpoint?.browseId
            )
        }

        // Album page (MPREb_...)
        let isAlbum = browseId.hasPrefix("MPREb_")
        let data = try await browseRequest(
            browseId: continuation == nil ? browseId : nil,
            params: continuation == nil ? params : nil,
            continuation: continuation,
            authenticated: useLogin
        )
        let root = try parseJSONObject(data)
        let headerInfo = extractHeaderInfo(root)
        var parsed = parseCatalogObject(
            root,
            albumTracksOnly: isAlbum,
            albumArtistHint: headerInfo.artist,
            albumArtworkHint: headerInfo.artwork.isEmpty ? artworkHint : headerInfo.artwork,
            preserveShelves: false
        )

        if isAlbum, continuation == nil, parsed.tracks.isEmpty, let fallbackPlaylist = extractAlbumPlaylistId(root) {
            let fallbackData = try await browseRequest(
                browseId: "VL\(fallbackPlaylist)",
                params: nil,
                continuation: nil,
                authenticated: useLogin
            )
            let fallbackRoot = try parseJSONObject(fallbackData)
            parsed = parseCatalogObject(
                fallbackRoot,
                albumTracksOnly: true,
                albumArtistHint: headerInfo.artist,
                albumArtworkHint: headerInfo.artwork.isEmpty ? artworkHint : headerInfo.artwork,
                preserveShelves: false
            )
        }

        return CollectionDetail(
            id: browseId,
            title: headerInfo.title.isEmpty ? titleHint : headerInfo.title,
            subtitle: headerInfo.subtitle.isEmpty ? subtitleHint : headerInfo.subtitle,
            artwork: headerInfo.artwork.isEmpty ? artworkHint : headerInfo.artwork,
            tracks: parsed.tracks,
            shelves: parsed.shelves,
            continuation: parsed.continuation,
            browseParams: params
        )
    }

    public func fetchLibraryPlaylists() async throws -> [PlaylistSummary] {
        guard isSignedIn else { throw YTMClientError.notSignedIn }
        let data = try await browseRequest(
            browseId: "FEmusic_liked_playlists",
            params: nil,
            continuation: nil,
            authenticated: true
        )
        let parsed = try parseCatalogJSON(data, preserveShelves: false)
        return parsed.collections
    }

    public func fetchAccountProfile() async throws -> AccountProfile {
        guard isSignedIn else { return AccountProfile() }
        let payload: [String: Any] = [
            "context": webRemixContext()
        ]
        let data = try await postInnerTube(
            baseURL: Self.musicOrigin,
            path: "/youtubei/v1/account/account_menu?prettyPrint=false",
            payload: payload,
            authenticated: true
        )
        let root = try parseJSONObject(data)
        guard let header = findFirstDict(in: root, key: "activeAccountHeaderRenderer") else {
            return AccountProfile()
        }
        let rawName = extractText(header["accountName"]).trimmingCharacters(in: .whitespacesAndNewlines)
        let placeholders: Set<String> = [
            "打开头像菜单", "開啟頭像選單", "Open avatar menu", "Open account menu", "Account menu", "Open menu"
        ]
        let name = placeholders.contains(rawName) ? "" : rawName
        let handle = extractText(header["channelHandle"] ?? header["email"]).trimmingCharacters(in: .whitespacesAndNewlines)
        let avatar = extractBestArtwork(header["accountPhoto"]) ?? ""
        return AccountProfile(name: name, avatar: avatar, handle: handle)
    }

    public func fetchRadio(videoId: String) async throws -> [Track] {
        let playlists: [String?] = ["RDAMVM\(videoId)", nil]
        for playlist in playlists {
            var payload: [String: Any] = [
                "context": webRemixContext(),
                "videoId": videoId
            ]
            if let playlist { payload["playlistId"] = playlist }
            do {
                let data = try await postInnerTube(
                    baseURL: Self.musicOrigin,
                    path: "/youtubei/v1/next?prettyPrint=false",
                    payload: payload,
                    authenticated: isSignedIn
                )
                let parsed = try parseCatalogJSON(data, preserveShelves: false)
                let filtered = parsed.tracks.filter { $0.id != videoId }
                if !filtered.isEmpty {
                    return Array(filtered.prefix(25))
                }
            } catch {
                if playlist == nil { throw error }
            }
        }
        return []
    }

    public func resolveAudioStream(videoId: String, lowBitrate: Bool = false) async throws -> ResolvedAudioStream {
        struct ClientSpec {
            let name: String
            let baseURL: String
            let clientContext: [String: Any]
            let userAgent: String
            let clientIdHeader: String
            let clientVersionHeader: String
        }

        let locale = currentLocale()
        let specs: [ClientSpec] = [
            ClientSpec(
                name: "IOS_MUSIC",
                baseURL: Self.musicOrigin,
                clientContext: [
                    "clientName": "IOS_MUSIC",
                    "clientVersion": "7.27.52",
                    "deviceMake": "Apple",
                    "deviceModel": "iPhone16,2",
                    "osName": "iPhone",
                    "osVersion": "18.1.1.22B91",
                    "hl": locale.hl,
                    "gl": locale.gl
                ],
                userAgent: "com.google.ios.youtubemusic/7.27.52 (iPhone16,2; U; CPU iOS 18_1_1 like Mac OS X;)",
                clientIdHeader: "26",
                clientVersionHeader: "7.27.52"
            ),
            ClientSpec(
                name: "IOS",
                baseURL: Self.youtubeOrigin,
                clientContext: [
                    "clientName": "IOS",
                    "clientVersion": "19.45.4",
                    "deviceMake": "Apple",
                    "deviceModel": "iPhone16,2",
                    "osName": "iPhone",
                    "osVersion": "18.1.1.22B91",
                    "hl": locale.hl,
                    "gl": locale.gl
                ],
                userAgent: "com.google.ios.youtube/19.45.4 (iPhone16,2; U; CPU iOS 18_1_1 like Mac OS X;)",
                clientIdHeader: "5",
                clientVersionHeader: "19.45.4"
            ),
            ClientSpec(
                name: "ANDROID_VR",
                baseURL: Self.youtubeOrigin,
                clientContext: [
                    "clientName": "ANDROID_VR",
                    "clientVersion": "1.61.48",
                    "deviceMake": "Oculus",
                    "deviceModel": "Quest 3",
                    "osName": "Android",
                    "osVersion": "12L",
                    "androidSdkVersion": 32,
                    "hl": locale.hl,
                    "gl": locale.gl
                ],
                userAgent: "com.google.android.apps.youtube.vr.oculus/1.61.48 (Linux; U; Android 12L; eureka-user Build/SQ3A.220605.009.A1) gzip",
                clientIdHeader: "28",
                clientVersionHeader: "1.61.48"
            )
        ]

        var lastReason = "无法解析音频流"

        for spec in specs {
            let payload: [String: Any] = [
                "context": ["client": spec.clientContext],
                "videoId": videoId,
                "contentCheckOk": true,
                "racyCheckOk": true
            ]
            guard let url = URL(string: "\(spec.baseURL)/youtubei/v1/player?prettyPrint=false") else {
                continue
            }
            var request = URLRequest(url: url)
            request.httpMethod = "POST"
            request.setValue("application/json", forHTTPHeaderField: "Content-Type")
            request.setValue(spec.userAgent, forHTTPHeaderField: "User-Agent")
            request.setValue(spec.clientIdHeader, forHTTPHeaderField: "X-YouTube-Client-Name")
            request.setValue(spec.clientVersionHeader, forHTTPHeaderField: "X-YouTube-Client-Version")
            if let visitorData, !visitorData.isEmpty {
                request.setValue(visitorData, forHTTPHeaderField: "X-Goog-Visitor-Id")
            }
            if spec.name == "IOS_MUSIC" && isSignedIn {
                applyAuthHeaders(to: &request, origin: spec.baseURL)
            }
            request.httpBody = try? JSONSerialization.data(withJSONObject: payload)

            do {
                let (data, response) = try await session.data(for: request)
                guard let http = response as? HTTPURLResponse, (200...299).contains(http.statusCode) else {
                    continue
                }
                guard let root = try? parseJSONObject(data) else { continue }
                if let playability = root["playabilityStatus"] as? [String: Any],
                   let status = playability["status"] as? String,
                   status != "OK" {
                    if let reason = playability["reason"] as? String, !reason.isEmpty {
                        lastReason = reason
                    }
                    continue
                }
                guard let streamingData = root["streamingData"] as? [String: Any] else {
                    continue
                }

                if let selected = selectBestAudioFormat(from: streamingData, lowBitrate: lowBitrate, userAgent: spec.userAgent) {
                    return selected
                }
            } catch {
                lastReason = error.localizedDescription
            }
        }

        throw YTMClientError.streamUnavailable(lastReason)
    }

    public func resolveAudioStreamURL(videoId: String, lowBitrate: Bool = false) async throws -> URL {
        let stream = try await resolveAudioStream(videoId: videoId, lowBitrate: lowBitrate)
        return stream.url
    }

    // MARK: - InnerTube Networking

    private func browseRequest(
        browseId: String?,
        params: String?,
        continuation: String?,
        authenticated: Bool
    ) async throws -> Data {
        var payload: [String: Any] = [
            "context": webRemixContext()
        ]
        if let continuation, !continuation.isEmpty {
            payload["continuation"] = continuation
        } else {
            if let browseId { payload["browseId"] = browseId }
            if let params, !params.isEmpty { payload["params"] = params }
        }
        return try await postInnerTube(
            baseURL: Self.musicOrigin,
            path: "/youtubei/v1/browse?prettyPrint=false",
            payload: payload,
            authenticated: authenticated
        )
    }

    private func postInnerTube(
        baseURL: String,
        path: String,
        payload: [String: Any],
        authenticated: Bool
    ) async throws -> Data {
        guard let url = URL(string: baseURL + path) else {
            throw YTMClientError.invalidURL
        }
        var request = URLRequest(url: url)
        request.httpMethod = "POST"
        request.setValue("application/json", forHTTPHeaderField: "Content-Type")
        request.setValue(
            "Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36",
            forHTTPHeaderField: "User-Agent"
        )
        request.setValue(baseURL, forHTTPHeaderField: "Origin")
        request.setValue(baseURL, forHTTPHeaderField: "X-Origin")
        request.setValue(baseURL + "/", forHTTPHeaderField: "Referer")
        request.setValue("67", forHTTPHeaderField: "X-YouTube-Client-Name")
        request.setValue("1.20250101.01.00", forHTTPHeaderField: "X-YouTube-Client-Version")
        if let visitorData, !visitorData.isEmpty {
            request.setValue(visitorData, forHTTPHeaderField: "X-Goog-Visitor-Id")
        }
        if authenticated && isSignedIn {
            applyAuthHeaders(to: &request, origin: baseURL)
        }
        request.httpBody = try JSONSerialization.data(withJSONObject: payload)

        let (data, response) = try await session.data(for: request)
        guard let http = response as? HTTPURLResponse else {
            throw YTMClientError.invalidResponse
        }
        guard (200...299).contains(http.statusCode) else {
            throw YTMClientError.httpError(http.statusCode, path)
        }
        if visitorData == nil,
           let json = try? JSONSerialization.jsonObject(with: data) as? [String: Any],
           let ctx = json["responseContext"] as? [String: Any],
           let vd = ctx["visitorData"] as? String,
           !vd.isEmpty {
            self.visitorData = vd
        }
        return data
    }

    private func applyAuthHeaders(to request: inout URLRequest, origin: String) {
        request.setValue(cookie, forHTTPHeaderField: "Cookie")
        request.setValue(authUser, forHTTPHeaderField: "X-Goog-AuthUser")
        if let sapisidHash = makeSAPISIDHash(cookie: cookie, origin: origin) {
            request.setValue(sapisidHash, forHTTPHeaderField: "Authorization")
        }
    }

    public nonisolated func makeSAPISIDHash(cookie: String, origin: String = "https://music.youtube.com") -> String? {
        let targetKeys: Set<String> = ["SAPISID", "__Secure-3PAPISID", "__Secure-1PAPISID"]
        var sapisid: String?
        for part in cookie.split(separator: ";") {
            let trimmed = part.trimmingCharacters(in: .whitespacesAndNewlines)
            guard let eqIdx = trimmed.firstIndex(of: "=") else { continue }
            let key = String(trimmed[..<eqIdx]).trimmingCharacters(in: .whitespaces)
            if targetKeys.contains(key) {
                let value = String(trimmed[trimmed.index(after: eqIdx)...]).trimmingCharacters(in: .whitespaces)
                if !value.isEmpty {
                    sapisid = value
                    break
                }
            }
        }
        guard let sapisid else { return nil }
        let timestamp = Int(Date().timeIntervalSince1970)
        let input = "\(timestamp) \(sapisid) \(origin)"
        let digest = Insecure.SHA1.hash(data: Data(input.utf8))
        let hex = digest.map { String(format: "%02x", $0) }.joined()
        return "SAPISIDHASH \(timestamp)_\(hex)"
    }

    private func currentLocale() -> (hl: String, gl: String) {
        let preferred = Locale.preferredLanguages.first ?? "en-US"
        let lang = preferred.lowercased()
        let hl: String
        if lang.hasPrefix("zh-hans") || lang.hasPrefix("zh-cn") {
            hl = "zh-CN"
        } else if lang.hasPrefix("zh-hant") || lang.hasPrefix("zh-tw") || lang.hasPrefix("zh-hk") {
            hl = "zh-TW"
        } else if lang.hasPrefix("ja") {
            hl = "ja"
        } else if lang.hasPrefix("ko") {
            hl = "ko"
        } else {
            hl = "en"
        }
        let region = Locale.current.region?.identifier ?? "US"
        let gl = region.count == 2 ? region : "US"
        return (hl, gl)
    }

    private func webRemixContext() -> [String: Any] {
        let locale = currentLocale()
        return [
            "client": [
                "clientName": "WEB_REMIX",
                "clientVersion": "1.20250101.01.00",
                "hl": locale.hl,
                "gl": locale.gl
            ]
        ]
    }

    // MARK: - Audio Format Selection (iOS AVPlayer prefers audio/mp4 m4a & HLS)

    private func selectBestAudioFormat(
        from streamingData: [String: Any],
        lowBitrate: Bool,
        userAgent: String
    ) -> ResolvedAudioStream? {
        let adaptive = (streamingData["adaptiveFormats"] as? [[String: Any]]) ?? []
        let muxed = (streamingData["formats"] as? [[String: Any]]) ?? []

        struct Candidate {
            let url: URL
            let mimeType: String
            let bitrate: Int
            let isMP4Audio: Bool
        }

        func extractCandidates(from list: [[String: Any]], audioOnly: Bool) -> [Candidate] {
            list.compactMap { item in
                guard let urlStr = item["url"] as? String,
                      let url = URL(string: urlStr),
                      let mime = item["mimeType"] as? String else {
                    return nil
                }
                let lower = mime.lowercased()
                if audioOnly && !lower.hasPrefix("audio/") { return nil }
                let isMP4 = lower.contains("audio/mp4") || lower.contains("mp4a")
                let bitrate = (item["averageBitrate"] as? Int) ?? (item["bitrate"] as? Int) ?? 0
                return Candidate(url: url, mimeType: mime, bitrate: bitrate, isMP4Audio: isMP4)
            }
        }

        let audioCandidates = extractCandidates(from: adaptive, audioOnly: true)
        let mp4Candidates = audioCandidates.filter(\.isMP4Audio)

        if !mp4Candidates.isEmpty {
            let chosen: Candidate?
            if lowBitrate {
                chosen = mp4Candidates.min { $0.bitrate < $1.bitrate }
            } else {
                chosen = mp4Candidates.max { $0.bitrate < $1.bitrate }
            }
            if let chosen {
                return ResolvedAudioStream(
                    url: chosen.url,
                    mimeType: chosen.mimeType,
                    isHLS: false,
                    bitrate: chosen.bitrate,
                    headers: ["User-Agent": userAgent]
                )
            }
        }

        // HLS manifest is natively supported by AVPlayer on iOS
        if let hlsStr = streamingData["hlsManifestUrl"] as? String, let hlsURL = URL(string: hlsStr) {
            return ResolvedAudioStream(
                url: hlsURL,
                mimeType: "application/x-mpegURL",
                isHLS: true,
                bitrate: 0,
                headers: ["User-Agent": userAgent]
            )
        }

        // Fallback to muxed mp4 if present
        let muxedMP4 = extractCandidates(from: muxed, audioOnly: false).filter {
            $0.mimeType.lowercased().contains("mp4")
        }
        if let chosen = lowBitrate ? muxedMP4.min(by: { $0.bitrate < $1.bitrate }) : muxedMP4.max(by: { $0.bitrate < $1.bitrate }) {
            return ResolvedAudioStream(
                url: chosen.url,
                mimeType: chosen.mimeType,
                isHLS: false,
                bitrate: chosen.bitrate,
                headers: ["User-Agent": userAgent]
            )
        }

        return nil
    }

    // MARK: - InnerTube JSON Parsing

    private struct ParsedCatalog {
        let tracks: [Track]
        let collections: [PlaylistSummary]
        let shelves: [HomeShelf]
        let continuation: String?
        let topResult: HomeItem?
        let didYouMean: String?
    }

    private struct ArtistSongsEndpoint {
        let browseId: String
        let params: String?
    }

    private struct HeaderInfo {
        let title: String
        let subtitle: String
        let artwork: String
        let artist: String
    }

    private func parseJSONObject(_ data: Data) throws -> [String: Any] {
        guard let obj = try JSONSerialization.jsonObject(with: data) as? [String: Any] else {
            throw YTMClientError.invalidResponse
        }
        return obj
    }

    private func parseCatalogJSON(_ data: Data, preserveShelves: Bool) throws -> ParsedCatalog {
        let root = try parseJSONObject(data)
        return parseCatalogObject(root, preserveShelves: preserveShelves)
    }

    private func parseCatalogObject(
        _ root: Any,
        albumTracksOnly: Bool = false,
        albumArtistHint: String = "",
        albumArtworkHint: String = "",
        preserveShelves: Bool = false
    ) -> ParsedCatalog {
        var trackOrder: [String] = []
        var tracksById: [String: Track] = [:]
        var collectionOrder: [String] = []
        var collectionsByKey: [String: PlaylistSummary] = [:]
        var shelves: [HomeShelf] = []
        var continuation: String? = nil
        var topResult: HomeItem? = nil
        var didYouMean: String? = nil

        let homeShelfRenderers: Set<String> = [
            "musicCarouselShelfRenderer",
            "musicImmersiveCarouselShelfRenderer",
            "musicShelfRenderer",
            "gridRenderer",
            "musicCardShelfRenderer"
        ]
        let itemRenderers = [
            "musicResponsiveListItemRenderer",
            "musicTwoRowItemRenderer",
            "musicMultiRowListItemRenderer",
            "playlistPanelVideoRenderer",
            "musicCardShelfRenderer",
            "musicNavigationButtonRenderer"
        ]
        let albumTrackShelves: Set<String> = [
            "musicShelfRenderer",
            "musicPlaylistShelfRenderer",
            "musicShelfContinuation",
            "musicPlaylistShelfContinuation",
            "appendContinuationItemsAction"
        ]

        func visit(_ node: Any, inTrackShelf: Bool) {
            if let array = node as? [Any] {
                for element in array {
                    visit(element, inTrackShelf: inTrackShelf)
                }
                return
            }
            guard let dict = node as? [String: Any] else { return }

            if topResult == nil && !albumTracksOnly, let card = dict["musicCardShelfRenderer"] as? [String: Any] {
                if let col = parseCollectionItem(card) {
                    let art = col.artwork.isEmpty ? (extractBestArtwork(card["thumbnail"]) ?? "") : col.artwork
                    topResult = HomeItem(
                        id: "top:\(col.cacheKey)",
                        title: col.title,
                        subtitle: col.subtitle.isEmpty ? col.categoryLabel : col.subtitle,
                        artwork: art,
                        track: nil,
                        collection: col
                    )
                } else if let trk = parseTrackItem(card, albumTrack: false, albumArtist: "", albumArtwork: "") {
                    let art = trk.artwork.isEmpty ? (extractBestArtwork(card["thumbnail"]) ?? "") : trk.artwork
                    topResult = HomeItem(
                        id: "top:\(trk.id)",
                        title: trk.title,
                        subtitle: trk.artist.isEmpty ? "歌曲" : trk.artist,
                        artwork: art,
                        track: trk,
                        collection: nil
                    )
                }
            }

            if didYouMean == nil {
                let dym = (dict["didYouMeanRenderer"] as? [String: Any]) ?? (dict["showingResultsForRenderer"] as? [String: Any])
                if let dym {
                    let corrected = findFirstString(in: dym["correctedQueryEndpoint"], key: "query")
                        ?? extractText(dym["correctedQuery"]).trimmingCharacters(in: .whitespacesAndNewlines)
                    if !corrected.isEmpty {
                        didYouMean = corrected
                    }
                }
            }

            for rendererName in itemRenderers {
                guard let item = dict[rendererName] as? [String: Any] else { continue }
                let col = albumTracksOnly ? nil : parseCollectionItem(item)
                let trk = (col == nil && (!albumTracksOnly || inTrackShelf))
                    ? parseTrackItem(item, albumTrack: albumTracksOnly, albumArtist: albumArtistHint, albumArtwork: albumArtworkHint)
                    : nil
                if let trk {
                    if tracksById[trk.id] == nil {
                        tracksById[trk.id] = trk
                        trackOrder.append(trk.id)
                    }
                } else if let col {
                    if collectionsByKey[col.cacheKey] == nil {
                        collectionsByKey[col.cacheKey] = col
                        collectionOrder.append(col.cacheKey)
                    }
                }
            }

            if continuation == nil && (!albumTracksOnly || inTrackShelf) {
                let contRenderer = dict["continuationItemRenderer"] as? [String: Any]
                let contEndpoint = contRenderer?["continuationEndpoint"] as? [String: Any]
                let contCommand = contEndpoint?["continuationCommand"] as? [String: Any]
                let nextCont = dict["nextContinuationData"] as? [String: Any]
                if let token = (contCommand?["token"] as? String) ?? (nextCont?["continuation"] as? String),
                   !token.isEmpty, token.count <= 8192 {
                    continuation = token
                }
            }

            for (key, value) in dict {
                if preserveShelves && homeShelfRenderers.contains(key), let shelfDict = value as? [String: Any] {
                    let sub = parseCatalogObject(shelfDict, preserveShelves: false)
                    let headerNode = shelfDict["header"]
                    let titleNode = findFirstDict(in: headerNode, key: "title") ?? shelfDict["title"]
                    let title = extractText(titleNode).trimmingCharacters(in: .whitespacesAndNewlines)
                    if !title.isEmpty && (!sub.tracks.isEmpty || !sub.collections.isEmpty) {
                        let items = sub.tracks.map(HomeItem.fromTrack) + sub.collections.map(HomeItem.fromCollection)
                        shelves.append(HomeShelf(id: "\(title)_\(shelves.count)", title: title, items: items))
                    }
                }
                if !albumTracksOnly || key != "musicCarouselShelfRenderer" {
                    visit(value, inTrackShelf: inTrackShelf || albumTrackShelves.contains(key))
                }
            }
        }

        visit(root, inTrackShelf: false)

        return ParsedCatalog(
            tracks: trackOrder.compactMap { tracksById[$0] },
            collections: collectionOrder.compactMap { collectionsByKey[$0] },
            shelves: shelves,
            continuation: continuation,
            topResult: topResult,
            didYouMean: didYouMean
        )
    }

    private func extractArtistSongsEndpoint(_ root: [String: Any]) -> ArtistSongsEndpoint? {
        var shelves: [[String: Any]] = []
        func collect(_ node: Any) {
            if let dict = node as? [String: Any] {
                if let shelf = dict["musicShelfRenderer"] as? [String: Any] {
                    shelves.append(shelf)
                }
                for value in dict.values { collect(value) }
            } else if let arr = node as? [Any] {
                for item in arr { collect(item) }
            }
        }
        collect(root)

        func isValidSongsBrowseId(_ id: String) -> Bool {
            (id.hasPrefix("VL") || id.hasPrefix("MPAD")) && id.count > 2 && id.count <= 165
        }

        func extract(from shelf: [String: Any]) -> ArtistSongsEndpoint? {
            let candidates: [Any?] = [
                shelf["bottomEndpoint"],
                shelf["moreContentButton"],
                shelf["title"],
                shelf["header"]
            ]
            for candidate in candidates {
                if let browse = findFirstDict(in: candidate, key: "browseEndpoint"),
                   let browseId = findFirstString(in: browse, key: "browseId"),
                   isValidSongsBrowseId(browseId) {
                    return ArtistSongsEndpoint(browseId: browseId, params: findFirstString(in: browse, key: "params"))
                }
            }
            for candidate in candidates {
                if let watch = findFirstDict(in: candidate, key: "watchPlaylistEndpoint"),
                   let playlistId = findFirstString(in: watch, key: "playlistId"),
                   !playlistId.isEmpty, playlistId.count <= 160 {
                    let prefixed = playlistId.hasPrefix("VL") ? playlistId : "VL\(playlistId)"
                    if isValidSongsBrowseId(prefixed) {
                        return ArtistSongsEndpoint(browseId: prefixed, params: findFirstString(in: watch, key: "params"))
                    }
                }
            }
            return nil
        }

        if let songShelf = shelves.first(where: { findFirstString(in: $0["contents"], key: "videoId") != nil && extract(from: $0) != nil }) {
            return extract(from: songShelf)
        }
        return shelves.compactMap(extract(from:)).first
    }

    private func extractAlbumPlaylistId(_ root: [String: Any]) -> String? {
        guard let microformat = root["microformat"] as? [String: Any],
              let renderer = microformat["microformatDataRenderer"] as? [String: Any],
              let urlStr = renderer["urlCanonical"] as? String,
              let components = URLComponents(string: urlStr),
              let list = components.queryItems?.first(where: { $0.name == "list" })?.value,
              list.hasPrefix("OLAK5uy_") else {
            return nil
        }
        return list
    }

    private func extractHeaderInfo(_ root: [String: Any]) -> HeaderInfo {
        let header = findFirstDict(in: root["header"], key: "musicResponsiveHeaderRenderer")
            ?? findFirstDict(in: root["header"], key: "musicDetailHeaderRenderer")
            ?? findFirstDict(in: root["header"], key: "musicImmersiveHeaderRenderer")
            ?? findFirstDict(in: root["header"], key: "musicVisualHeaderRenderer")
            ?? findFirstDict(in: root["contents"], key: "musicResponsiveHeaderRenderer")
            ?? findFirstDict(in: root["contents"], key: "musicDetailHeaderRenderer")

        guard let header else {
            return HeaderInfo(title: "", subtitle: "", artwork: "", artist: "")
        }
        let title = extractText(header["title"]).trimmingCharacters(in: .whitespacesAndNewlines)
        let subtitle = extractText(header["subtitle"]).trimmingCharacters(in: .whitespacesAndNewlines)
        let artwork = extractBestArtwork(header["thumbnail"] ?? header["thumbnailRenderer"] ?? header["foregroundThumbnail"]) ?? ""
        let artist = extractArtistByline(header["straplineTextOne"])
            ?? extractArtistByline(header["subtitle"])
            ?? extractText(header["straplineTextOne"]).trimmingCharacters(in: .whitespacesAndNewlines)
        return HeaderInfo(title: title, subtitle: subtitle, artwork: artwork, artist: artist)
    }

    private func parseCollectionItem(_ item: [String: Any]) -> PlaylistSummary? {
        if findFirstString(in: item["playlistItemData"], key: "videoId") != nil {
            return nil
        }
        let columns = item["flexColumns"] as? [Any]
        let endpoints: [Any?] = [
            item["navigationEndpoint"],
            columns?.first,
            item["thumbnailOverlay"],
            item["overlay"],
            item["onTap"],
            item["clickCommand"]
        ]

        func isCollectionId(_ id: String) -> Bool {
            id.hasPrefix("VL") || id.hasPrefix("MPREb_") || id.hasPrefix("UC") || id.hasPrefix("MPSP")
                || id.hasPrefix("FEmusic_moods_and_genres")
        }

        var browseDict: [String: Any]?
        for ep in endpoints {
            if let b = findFirstDict(in: ep, key: "browseEndpoint"),
               let bid = findFirstString(in: b, key: "browseId"),
               isCollectionId(bid) {
                browseDict = b
                break
            }
        }

        let resolvedId: String?
        if let bid = findFirstString(in: browseDict, key: "browseId") {
            resolvedId = bid
        } else {
            var fallbackId: String?
            for ep in endpoints {
                let watchPl = findFirstDict(in: ep, key: "watchPlaylistEndpoint")
                let watch = findFirstDict(in: ep, key: "watchEndpoint")
                let target: [String: Any]?
                if let watchPl {
                    target = watchPl
                } else if let watch, (findFirstString(in: watch, key: "videoId") ?? "").isEmpty {
                    target = watch
                } else {
                    target = nil
                }
                if let pl = findFirstString(in: target, key: "playlistId"), !pl.isEmpty {
                    let prefixed = pl.hasPrefix("VL") ? pl : "VL\(pl)"
                    if isCollectionId(prefixed) {
                        fallbackId = prefixed
                        break
                    }
                }
            }
            resolvedId = fallbackId
        }

        guard let id = resolvedId else { return nil }
        let title = extractText(item["title"] ?? item["buttonText"] ?? columns?.first)
            .trimmingCharacters(in: .whitespacesAndNewlines)
        guard !title.isEmpty else { return nil }

        let thumbnail = item["thumbnailRenderer"] ?? item["thumbnail"]
        let artwork = extractBestArtwork(thumbnail) ?? findFirstString(in: thumbnail, key: "url").map { upgradeArtworkURL($0) } ?? ""
        let byline = item["subtitle"] ?? (columns != nil && columns!.count > 1 ? columns![1] : nil)
        let subtitle = extractText(byline).trimmingCharacters(in: .whitespacesAndNewlines)
        let artist = extractArtistByline(byline) ?? ""
        let browseParams = findFirstString(in: browseDict, key: "params")

        return PlaylistSummary(
            id: id,
            title: title,
            subtitle: subtitle,
            artwork: artwork,
            artist: artist,
            browseParams: browseParams
        )
    }

    private func parseTrackItem(
        _ item: [String: Any],
        albumTrack: Bool,
        albumArtist: String,
        albumArtwork: String
    ) -> Track? {
        let columns = item["flexColumns"] as? [Any]
        let videoId = (item["videoId"] as? String)
            ?? findFirstString(in: item["playlistItemData"], key: "videoId")
            ?? findFirstString(in: item["navigationEndpoint"], key: "videoId")
            ?? findFirstString(in: item["onTap"], key: "videoId")
            ?? findFirstString(in: item["thumbnailOverlay"], key: "videoId")
            ?? findFirstString(in: item["overlay"], key: "videoId")
            ?? findFirstString(in: columns?.first, key: "videoId")

        guard let id = videoId, isValidVideoId(id) else { return nil }
        let title = extractText(item["title"] ?? columns?.first).trimmingCharacters(in: .whitespacesAndNewlines)
        guard !title.isEmpty else { return nil }

        var bylineCandidates: [Any] = []
        for key in ["shortBylineText", "longBylineText", "subtitle", "secondTitle"] {
            if let v = item[key] { bylineCandidates.append(v) }
        }
        if let columns {
            if columns.count > 1 { bylineCandidates.append(columns[1]) }
            if columns.count > 2 { bylineCandidates.append(columns[2]) }
        }

        var extractedArtist = ""
        for candidate in bylineCandidates {
            if let artist = extractArtistByline(candidate), !artist.isEmpty {
                extractedArtist = artist
                break
            }
            if let cleaned = cleanBylineText(candidate), !cleaned.isEmpty {
                extractedArtist = cleaned
                break
            }
        }
        if extractedArtist.isEmpty && albumTrack {
            extractedArtist = albumArtist
        }

        let durationSeconds = parseDurationFromItem(item)
        let thumbnail = item["thumbnailRenderer"] ?? item["thumbnail"]
        let artwork = extractBestArtwork(thumbnail)
            ?? findFirstString(in: thumbnail, key: "url").map { upgradeArtworkURL($0) }
            ?? (!albumArtwork.isEmpty ? upgradeArtworkURL(albumArtwork) : nil)
            ?? (albumTrack ? "https://i.ytimg.com/vi/\(id)/hqdefault.jpg" : "")

        return Track(
            id: id,
            title: title,
            artist: extractedArtist,
            artwork: artwork,
            durationSeconds: durationSeconds
        )
    }

    private func parseDurationFromItem(_ item: [String: Any]) -> Double? {
        if let fixed = item["fixedColumns"] as? [Any] {
            for col in fixed {
                let raw = extractText(col).trimmingCharacters(in: .whitespacesAndNewlines)
                if let sec = parseClockDuration(raw) { return sec }
            }
        }
        let lengthText = extractText(item["lengthText"]).trimmingCharacters(in: .whitespacesAndNewlines)
        return parseClockDuration(lengthText)
    }

    private func parseClockDuration(_ text: String) -> Double? {
        let parts = text.split(separator: ":").compactMap { Int($0) }
        if parts.count == 2 {
            return Double(parts[0] * 60 + parts[1])
        } else if parts.count == 3 {
            return Double(parts[0] * 3600 + parts[1] * 60 + parts[2])
        }
        return nil
    }

    private func isValidVideoId(_ id: String) -> Bool {
        guard id.count == 11 else { return false }
        return id.unicodeScalars.allSatisfy { scalar in
            CharacterSet.alphanumerics.contains(scalar) || scalar == "-" || scalar == "_"
        }
    }

    private func extractArtistByline(_ node: Any?) -> String? {
        var artists: [String] = []
        var seen = Set<String>()
        func visit(_ element: Any?) {
            if let dict = element as? [String: Any] {
                if let ep = dict["navigationEndpoint"] {
                    let pageType = findFirstString(in: ep, key: "pageType")
                    let browseId = findFirstString(in: ep, key: "browseId")
                    if pageType == "MUSIC_PAGE_TYPE_ARTIST" || (browseId?.hasPrefix("UC") == true) {
                        if let t = (dict["text"] as? String)?.trimmingCharacters(in: .whitespacesAndNewlines),
                           !t.isEmpty, seen.insert(t).inserted {
                            artists.append(t)
                        }
                    }
                }
                for value in dict.values { visit(value) }
            } else if let arr = element as? [Any] {
                for item in arr { visit(item) }
            }
        }
        visit(node)
        return artists.isEmpty ? nil : artists.joined(separator: ", ")
    }

    private func cleanBylineText(_ node: Any?) -> String? {
        let raw = extractText(node)
        let parts = raw.components(separatedBy: CharacterSet(charactersIn: "•·"))
            .map { $0.trimmingCharacters(in: .whitespacesAndNewlines) }
            .filter { part in
                guard !part.isEmpty else { return false }
                if parseClockDuration(part) != nil { return false }
                let numericOnly = part.unicodeScalars.allSatisfy {
                    CharacterSet.decimalDigits.contains($0) || $0 == "." || $0 == "," || $0 == " "
                }
                return !numericOnly
            }
        return parts.isEmpty ? nil : parts.joined(separator: " • ")
    }

    private func extractBestArtwork(_ node: Any?) -> String? {
        if let dict = node as? [String: Any] {
            if let thumbs = dict["thumbnails"] as? [[String: Any]] {
                var bestURL: String?
                var bestWidth = -1
                for thumb in thumbs {
                    guard let url = thumb["url"] as? String, !url.isEmpty else { continue }
                    let width = min((thumb["width"] as? Int) ?? 0, 1200)
                    if width >= bestWidth {
                        bestWidth = width
                        bestURL = upgradeArtworkURL(url)
                    }
                }
                if let bestURL { return bestURL }
            }
            for value in dict.values {
                if let found = extractBestArtwork(value) { return found }
            }
        } else if let arr = node as? [Any] {
            for item in arr {
                if let found = extractBestArtwork(item) { return found }
            }
        }
        return nil
    }

    private func upgradeArtworkURL(_ raw: String, size: Int = 1200) -> String {
        let normalized = raw.hasPrefix("//") ? "https:\(raw)" : raw
        guard let url = URL(string: normalized), let host = url.host?.lowercased() else {
            return normalized
        }
        if host.hasSuffix("googleusercontent.com") || host.hasSuffix("ggpht.com") {
            if let range = normalized.range(of: #"=w\d+-h\d+[^/?#\s]*"#, options: [.regularExpression, .caseInsensitive]) {
                return normalized.replacingCharacters(in: range, with: "=w\(size)-h\(size)-l90-rj")
            }
            if let range = normalized.range(of: #"=s\d+[^/?#\s]*"#, options: [.regularExpression, .caseInsensitive]) {
                return normalized.replacingCharacters(in: range, with: "=s\(size)-c-no")
            }
            return normalized
        }
        if host == "i.ytimg.com" || host.hasSuffix(".ytimg.com") {
            return normalized
                .replacingOccurrences(of: "/mqdefault.jpg", with: "/hqdefault.jpg")
                .replacingOccurrences(of: "/default.jpg", with: "/hqdefault.jpg")
        }
        return normalized
    }

    private func findFirstDict(in node: Any?, key: String) -> [String: Any]? {
        if let dict = node as? [String: Any] {
            if let target = dict[key] as? [String: Any] {
                return target
            }
            for value in dict.values {
                if let found = findFirstDict(in: value, key: key) { return found }
            }
        } else if let arr = node as? [Any] {
            for item in arr {
                if let found = findFirstDict(in: item, key: key) { return found }
            }
        }
        return nil
    }

    private func findFirstString(in node: Any?, key: String) -> String? {
        if let dict = node as? [String: Any] {
            if let str = dict[key] as? String {
                return str
            }
            for value in dict.values {
                if let found = findFirstString(in: value, key: key) { return found }
            }
        } else if let arr = node as? [Any] {
            for item in arr {
                if let found = findFirstString(in: item, key: key) { return found }
            }
        }
        return nil
    }

    private func extractText(_ node: Any?) -> String {
        if let dict = node as? [String: Any] {
            if let text = dict["text"] as? String { return text }
            if let simple = dict["simpleText"] as? String { return simple }
            if let runs = dict["runs"] as? [Any] {
                return runs.map { extractText($0) }.joined()
            }
            return dict.values.map { extractText($0) }.joined()
        } else if let arr = node as? [Any] {
            return arr.map { extractText($0) }.joined()
        }
        return ""
    }

    private func mergeUniqueTracks(primary: [Track], fallback: [Track], maxTracks: Int = 1000) -> [Track] {
        var seen = Set<String>()
        var result: [Track] = []
        let source = primary.isEmpty ? fallback : (primary + fallback)
        for track in source {
            if result.count >= maxTracks { break }
            if !track.id.isEmpty && seen.insert(track.id).inserted {
                result.append(track)
            }
        }
        return result
    }
}
