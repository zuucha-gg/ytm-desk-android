import Combine
import Foundation

@MainActor
public final class OfflineManager: ObservableObject {
    @Published public private(set) var downloadedIds: Set<String> = []
    @Published public private(set) var favorites: [Track] = []
    @Published public private(set) var recents: [Track] = []
    @Published public private(set) var snapshot: OfflineLibrarySnapshot = OfflineLibrarySnapshot()
    @Published public private(set) var batchProgress: BatchDownloadProgress = BatchDownloadProgress()
    @Published public private(set) var activeDownloadIds: Set<String> = []

    private let fileManager = FileManager.default
    private let baseDirectory: URL
    private let audioDirectory: URL
    private let coverDirectory: URL
    private let lyricsDirectory: URL
    private let snapshotURL: URL
    private let favoritesURL: URL
    private let recentsURL: URL

    private var batchTask: Task<Void, Never>?

    public init() {
        let docs = FileManager.default.urls(for: .documentDirectory, in: .userDomainMask)[0]
        self.baseDirectory = docs
        self.audioDirectory = docs.appendingPathComponent("offline", isDirectory: true)
        self.coverDirectory = docs.appendingPathComponent("offline_covers", isDirectory: true)
        self.lyricsDirectory = docs.appendingPathComponent("offline_lyrics", isDirectory: true)
        self.snapshotURL = docs.appendingPathComponent("offline_library_snapshot.json")
        self.favoritesURL = docs.appendingPathComponent("favorites.json")
        self.recentsURL = docs.appendingPathComponent("recents.json")

        ensureDirectories()
        loadInitialState()
    }

    private func ensureDirectories() {
        for dir in [audioDirectory, coverDirectory, lyricsDirectory] {
            try? fileManager.createDirectory(at: dir, withIntermediateDirectories: true)
        }
    }

    private func loadInitialState() {
        if let loaded: OfflineLibrarySnapshot = decodeJSON(from: snapshotURL) {
            self.snapshot = loaded
        }
        if let loadedFavs: [Track] = decodeJSON(from: favoritesURL) {
            self.favorites = loadedFavs
        }
        if let loadedRecents: [Track] = decodeJSON(from: recentsURL) {
            self.recents = loadedRecents
        }
        refreshDownloadedIds()
    }

    public func refreshDownloadedIds() {
        guard let entries = try? fileManager.contentsOfDirectory(at: audioDirectory, includingPropertiesForKeys: [.fileSizeKey]) else {
            downloadedIds = []
            return
        }
        var ids = Set<String>()
        for url in entries where url.pathExtension.lowercased() == "m4a" {
            if let size = (try? url.resourceValues(forKeys: [.fileSizeKey]).fileSize), size > 1024 {
                ids.insert(url.deletingPathExtension().lastPathComponent)
            }
        }
        downloadedIds = ids
    }

    // MARK: - File Paths & Queries

    public func offlineAudioURL(for trackId: String) -> URL? {
        let url = audioDirectory.appendingPathComponent("\(sanitizedId(trackId)).m4a")
        guard fileManager.fileExists(atPath: url.path) else { return nil }
        if let size = (try? url.resourceValues(forKeys: [.fileSizeKey]).fileSize), size > 1024 {
            return url
        }
        return nil
    }

    public func offlineCoverURL(for trackId: String) -> URL? {
        let url = coverDirectory.appendingPathComponent("\(sanitizedId(trackId)).jpg")
        return fileManager.fileExists(atPath: url.path) ? url : nil
    }

    public func isDownloaded(_ trackId: String) -> Bool {
        downloadedIds.contains(sanitizedId(trackId))
    }

    public func downloadedTracks() -> [Track] {
        let ids = downloadedIds
        return ids.compactMap { id in
            snapshot.downloadedTracks[id] ?? favorites.first(where: { $0.id == id }) ?? recents.first(where: { $0.id == id })
        }.sorted { $0.title.localizedCaseInsensitiveCompare($1.title) == .orderedAscending }
    }

    public func totalOfflineBytes() -> Int64 {
        var total: Int64 = 0
        for dir in [audioDirectory, coverDirectory, lyricsDirectory] {
            guard let items = try? fileManager.contentsOfDirectory(at: dir, includingPropertiesForKeys: [.fileSizeKey]) else {
                continue
            }
            for item in items {
                if let size = try? item.resourceValues(forKeys: [.fileSizeKey]).fileSize {
                    total += Int64(size)
                }
            }
        }
        return total
    }

    // MARK: - Single & Batch Download

    public func downloadTrack(
        _ track: Track,
        client: YTMClient,
        lyricsManager: LyricsManager? = nil,
        lowBitrate: Bool = false
    ) async throws {
        let safeId = sanitizedId(track.id)
        if offlineAudioURL(for: safeId) != nil {
            snapshot.downloadedTracks[safeId] = track
            persistSnapshot()
            downloadedIds.insert(safeId)
            return
        }

        activeDownloadIds.insert(safeId)
        defer { activeDownloadIds.remove(safeId) }

        let stream = try await client.resolveAudioStream(videoId: track.id, lowBitrate: lowBitrate)
        if stream.isHLS {
            throw YTMClientError.streamUnavailable("直播或 HLS 音频暂不支持离线下载")
        }

        var request = URLRequest(url: stream.url)
        for (k, v) in stream.headers {
            request.setValue(v, forHTTPHeaderField: k)
        }
        let (tempURL, response) = try await URLSession.shared.download(for: request)
        guard let http = response as? HTTPURLResponse, (200...299).contains(http.statusCode) else {
            try? fileManager.removeItem(at: tempURL)
            throw YTMClientError.streamUnavailable("离线下载失败")
        }

        let targetAudio = audioDirectory.appendingPathComponent("\(safeId).m4a")
        if fileManager.fileExists(atPath: targetAudio.path) {
            try? fileManager.removeItem(at: targetAudio)
        }
        try fileManager.moveItem(at: tempURL, to: targetAudio)

        // Download cover art best-effort
        if let artURL = track.fallbackArtworkURL {
            Task.detached(priority: .utility) { [coverDirectory] in
                if let (data, resp) = try? await URLSession.shared.data(from: artURL),
                   let httpResp = resp as? HTTPURLResponse,
                   (200...299).contains(httpResp.statusCode),
                   !data.isEmpty {
                    let coverFile = coverDirectory.appendingPathComponent("\(safeId).jpg")
                    try? data.write(to: coverFile, options: .atomic)
                }
            }
        }

        // Cache lyrics best-effort
        if let lyricsManager {
            if let lyrics = await lyricsManager.fetchLyrics(for: track, cached: nil) {
                saveCachedLyrics(lyrics)
            }
        }

        snapshot.downloadedTracks[safeId] = track
        snapshot.updatedAt = Date()
        persistSnapshot()
        downloadedIds.insert(safeId)
    }

    public func downloadPlaylist(
        title: String,
        tracks: [Track],
        client: YTMClient,
        lyricsManager: LyricsManager? = nil,
        lowBitrate: Bool = false
    ) {
        batchTask?.cancel()
        let uniqueTracks: [Track] = {
            var seen = Set<String>()
            return tracks.filter { seen.insert($0.id).inserted }
        }()
        guard !uniqueTracks.isEmpty else { return }

        batchProgress = BatchDownloadProgress(
            active: true,
            title: title,
            done: 0,
            total: uniqueTracks.count,
            failed: 0
        )

        batchTask = Task { @MainActor [weak self] in
            guard let self else { return }
            var done = 0
            var failed = 0
            for track in uniqueTracks {
                if Task.isCancelled { break }
                do {
                    try await self.downloadTrack(
                        track,
                        client: client,
                        lyricsManager: lyricsManager,
                        lowBitrate: lowBitrate
                    )
                } catch {
                    if Task.isCancelled { break }
                    failed += 1
                }
                done += 1
                self.batchProgress = BatchDownloadProgress(
                    active: true,
                    title: title,
                    done: done,
                    total: uniqueTracks.count,
                    failed: failed
                )
            }
            self.batchProgress = BatchDownloadProgress(
                active: false,
                title: title,
                done: done,
                total: uniqueTracks.count,
                failed: failed
            )
            self.batchTask = nil
        }
    }

    public func cancelBatchDownload() {
        batchTask?.cancel()
        batchTask = nil
        if batchProgress.active {
            batchProgress = BatchDownloadProgress(
                active: false,
                title: batchProgress.title,
                done: batchProgress.done,
                total: batchProgress.total,
                failed: batchProgress.failed
            )
        }
    }

    public func deleteDownload(trackId: String) {
        let safeId = sanitizedId(trackId)
        try? fileManager.removeItem(at: audioDirectory.appendingPathComponent("\(safeId).m4a"))
        try? fileManager.removeItem(at: coverDirectory.appendingPathComponent("\(safeId).jpg"))
        try? fileManager.removeItem(at: lyricsDirectory.appendingPathComponent("\(safeId).json"))
        snapshot.downloadedTracks.removeValue(forKey: safeId)
        snapshot.updatedAt = Date()
        persistSnapshot()
        downloadedIds.remove(safeId)
    }

    public func clearAllDownloads() {
        cancelBatchDownload()
        for dir in [audioDirectory, coverDirectory, lyricsDirectory] {
            if let items = try? fileManager.contentsOfDirectory(at: dir, includingPropertiesForKeys: nil) {
                for item in items {
                    try? fileManager.removeItem(at: item)
                }
            }
        }
        snapshot.downloadedTracks.removeAll()
        snapshot.updatedAt = Date()
        persistSnapshot()
        downloadedIds.removeAll()
    }

    // MARK: - Lyrics Disk Cache

    public func saveCachedLyrics(_ lyrics: LyricsData) {
        let file = lyricsDirectory.appendingPathComponent("\(sanitizedId(lyrics.trackId)).json")
        encodeJSON(lyrics, to: file)
    }

    public func loadCachedLyrics(for trackId: String) -> LyricsData? {
        let file = lyricsDirectory.appendingPathComponent("\(sanitizedId(trackId)).json")
        return decodeJSON(from: file)
    }

    // MARK: - Favorites & Recents

    @discardableResult
    public func toggleFavorite(_ track: Track) -> Bool {
        if let idx = favorites.firstIndex(where: { $0.id == track.id }) {
            favorites.remove(at: idx)
            encodeJSON(favorites, to: favoritesURL)
            return false
        } else {
            favorites.insert(track, at: 0)
            encodeJSON(favorites, to: favoritesURL)
            return true
        }
    }

    public func isFavorite(_ trackId: String) -> Bool {
        favorites.contains(where: { $0.id == trackId })
    }

    public func recordRecent(_ track: Track) {
        recents.removeAll { $0.id == track.id }
        recents.insert(track, at: 0)
        if recents.count > 100 {
            recents = Array(recents.prefix(100))
        }
        encodeJSON(recents, to: recentsURL)
    }

    // MARK: - Library Snapshot & Account Sign-Out

    public func updateSnapshotPlaylists(_ playlists: [PlaylistSummary]) {
        snapshot.playlists = playlists
        snapshot.updatedAt = Date()
        persistSnapshot()
    }

    public func updateSnapshotCollection(id: String, tracks: [Track]) {
        snapshot.collectionTracks[id] = tracks
        snapshot.updatedAt = Date()
        persistSnapshot()
    }

    public func cachedCollectionTracks(for id: String) -> [Track] {
        snapshot.collectionTracks[id] ?? []
    }

    /// Clears account playlists in snapshot while preserving offline downloads, favorites, and recents.
    public func clearAccountData() {
        snapshot.playlists = []
        snapshot.collectionTracks = [:]
        snapshot.updatedAt = Date()
        persistSnapshot()
    }

    // MARK: - Helpers

    private func persistSnapshot() {
        encodeJSON(snapshot, to: snapshotURL)
    }

    private func sanitizedId(_ raw: String) -> String {
        let allowed = CharacterSet.alphanumerics.union(CharacterSet(charactersIn: "-_"))
        let cleaned = raw.unicodeScalars.filter { allowed.contains($0) }
        return cleaned.isEmpty ? "unknown" : String(String.UnicodeScalarView(cleaned))
    }

    private func encodeJSON<T: Encodable>(_ value: T, to url: URL) {
        let encoder = JSONEncoder()
        encoder.dateEncodingStrategy = .iso8601
        if let data = try? encoder.encode(value) {
            try? data.write(to: url, options: .atomic)
        }
    }

    private func decodeJSON<T: Decodable>(from url: URL) -> T? {
        guard let data = try? Data(contentsOf: url) else { return nil }
        let decoder = JSONDecoder()
        decoder.dateDecodingStrategy = .iso8601
        return try? decoder.decode(T.self, from: data)
    }
}
