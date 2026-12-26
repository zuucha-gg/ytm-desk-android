import Foundation

public struct Track: Identifiable, Codable, Hashable, Sendable {
    public let id: String
    public let title: String
    public let artist: String
    public let artwork: String
    public let durationSeconds: Double?

    public init(
        id: String,
        title: String,
        artist: String,
        artwork: String = "",
        durationSeconds: Double? = nil
    ) {
        self.id = id
        self.title = title
        self.artist = artist
        self.artwork = artwork
        self.durationSeconds = durationSeconds
    }

    public var displayArtist: String {
        artist.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty ? "Unknown Artist" : artist
    }

    public var fallbackArtworkURL: URL? {
        if !artwork.isEmpty, let url = URL(string: artwork) {
            return url
        }
        return URL(string: "https://i.ytimg.com/vi/\(id)/hqdefault.jpg")
    }
}

public struct PlaylistSummary: Identifiable, Codable, Hashable, Sendable {
    public let id: String
    public let title: String
    public let subtitle: String
    public let artwork: String
    public let artist: String
    public let browseParams: String?

    public init(
        id: String,
        title: String,
        subtitle: String = "",
        artwork: String = "",
        artist: String = "",
        browseParams: String? = nil
    ) {
        self.id = id
        self.title = title
        self.subtitle = subtitle
        self.artwork = artwork
        self.artist = artist
        self.browseParams = browseParams
    }

    public var isAlbum: Bool { id.hasPrefix("MPREb_") }
    public var isPlaylist: Bool { id.hasPrefix("VL") }
    public var isArtist: Bool { id.hasPrefix("UC") }

    public var categoryLabel: String {
        if isAlbum { return "专辑" }
        if isPlaylist { return "歌单" }
        if isArtist { return "艺人" }
        if id.hasPrefix("MPSP") { return "播客" }
        return "分类"
    }

    public var cacheKey: String {
        if let browseParams, !browseParams.isEmpty {
            return "\(id):\(browseParams)"
        }
        return id
    }
}

public struct HomeItem: Identifiable, Codable, Hashable, Sendable {
    public let id: String
    public let title: String
    public let subtitle: String
    public let artwork: String
    public let track: Track?
    public let collection: PlaylistSummary?

    public init(
        id: String,
        title: String,
        subtitle: String = "",
        artwork: String = "",
        track: Track? = nil,
        collection: PlaylistSummary? = nil
    ) {
        self.id = id
        self.title = title
        self.subtitle = subtitle
        self.artwork = artwork
        self.track = track
        self.collection = collection
    }

    public static func fromTrack(_ track: Track) -> HomeItem {
        HomeItem(
            id: "track:\(track.id)",
            title: track.title,
            subtitle: track.artist,
            artwork: track.artwork,
            track: track,
            collection: nil
        )
    }

    public static func fromCollection(_ collection: PlaylistSummary) -> HomeItem {
        HomeItem(
            id: "col:\(collection.cacheKey)",
            title: collection.title,
            subtitle: collection.subtitle.isEmpty ? collection.categoryLabel : collection.subtitle,
            artwork: collection.artwork,
            track: nil,
            collection: collection
        )
    }
}

public struct HomeShelf: Identifiable, Codable, Hashable, Sendable {
    public let id: String
    public let title: String
    public let items: [HomeItem]

    public init(id: String? = nil, title: String, items: [HomeItem]) {
        self.id = id ?? title
        self.title = title
        self.items = items
    }

    public var tracks: [Track] {
        items.compactMap(\.track)
    }

    public var collections: [PlaylistSummary] {
        items.compactMap(\.collection)
    }
}

public struct CollectionDetail: Identifiable, Codable, Hashable, Sendable {
    public let id: String
    public let title: String
    public let subtitle: String
    public let artwork: String
    public let tracks: [Track]
    public let shelves: [HomeShelf]
    public let continuation: String?
    public let browseParams: String?
    public let artistSongsBrowseId: String?

    public init(
        id: String,
        title: String,
        subtitle: String = "",
        artwork: String = "",
        tracks: [Track] = [],
        shelves: [HomeShelf] = [],
        continuation: String? = nil,
        browseParams: String? = nil,
        artistSongsBrowseId: String? = nil
    ) {
        self.id = id
        self.title = title
        self.subtitle = subtitle
        self.artwork = artwork
        self.tracks = tracks
        self.shelves = shelves
        self.continuation = continuation
        self.browseParams = browseParams
        self.artistSongsBrowseId = artistSongsBrowseId
    }
}

public struct SearchResults: Codable, Hashable, Sendable {
    public let query: String
    public let tracks: [Track]
    public let collections: [PlaylistSummary]
    public let topResult: HomeItem?
    public let didYouMean: String?
    public let continuation: String?

    public init(
        query: String = "",
        tracks: [Track] = [],
        collections: [PlaylistSummary] = [],
        topResult: HomeItem? = nil,
        didYouMean: String? = nil,
        continuation: String? = nil
    ) {
        self.query = query
        self.tracks = tracks
        self.collections = collections
        self.topResult = topResult
        self.didYouMean = didYouMean
        self.continuation = continuation
    }

    public var isEmpty: Bool {
        tracks.isEmpty && collections.isEmpty && topResult == nil
    }
}

public struct LyricLine: Identifiable, Codable, Hashable, Sendable {
    public let id: String
    public let time: TimeInterval
    public let text: String
    public let translation: String?
    public let isInterlude: Bool

    public init(
        id: String? = nil,
        time: TimeInterval,
        text: String,
        translation: String? = nil,
        isInterlude: Bool = false
    ) {
        self.id = id ?? "\(Int(time * 1000))_\(text.hashValue)"
        self.time = time
        self.text = text
        self.translation = translation
        self.isInterlude = isInterlude
    }
}

public struct LyricsData: Codable, Hashable, Sendable {
    public let trackId: String
    public let lines: [LyricLine]
    public let isSynced: Bool
    public let source: String
    public let plainText: String?

    public init(
        trackId: String,
        lines: [LyricLine],
        isSynced: Bool,
        source: String,
        plainText: String? = nil
    ) {
        self.trackId = trackId
        self.lines = lines
        self.isSynced = isSynced
        self.source = source
        self.plainText = plainText
    }

    public var hasTranslation: Bool {
        lines.contains { line in
            guard let t = line.translation else { return false }
            return !t.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
        }
    }
}

public enum RepeatMode: String, Codable, CaseIterable, Sendable {
    case off
    case all
    case one

    public var next: RepeatMode {
        switch self {
        case .off: return .all
        case .all: return .one
        case .one: return .off
        }
    }

    public var displayName: String {
        switch self {
        case .off: return "列表顺序"
        case .all: return "列表循环"
        case .one: return "单曲循环"
        }
    }
}

public enum ThemeStyle: String, Codable, CaseIterable, Identifiable, Sendable {
    case defaultDark
    case airGlassDark
    case airGlassLight
    case ivoryClayDark
    case ivoryClayLight

    public var id: String { rawValue }

    public var isLight: Bool {
        switch self {
        case .airGlassLight, .ivoryClayLight:
            return true
        case .defaultDark, .airGlassDark, .ivoryClayDark:
            return false
        }
    }

    public var displayName: String {
        switch self {
        case .defaultDark: return "默认暗黑"
        case .airGlassDark: return "液态玻璃 · 暗"
        case .airGlassLight: return "液态玻璃 · 亮"
        case .ivoryClayDark: return "象牙陶土 · 暗"
        case .ivoryClayLight: return "象牙陶土 · 亮"
        }
    }
}

public enum NetworkQuality: String, Codable, Sendable {
    case good
    case poor
    case offline
}

public struct AccountProfile: Codable, Hashable, Sendable {
    public let name: String
    public let avatar: String
    public let handle: String

    public init(name: String = "", avatar: String = "", handle: String = "") {
        self.name = name
        self.avatar = avatar
        self.handle = handle
    }

    public var isEmpty: Bool {
        name.isEmpty && avatar.isEmpty && handle.isEmpty
    }
}

public struct BatchDownloadProgress: Equatable, Sendable {
    public let active: Bool
    public let title: String
    public let done: Int
    public let total: Int
    public let failed: Int

    public init(
        active: Bool = false,
        title: String = "",
        done: Int = 0,
        total: Int = 0,
        failed: Int = 0
    ) {
        self.active = active
        self.title = title
        self.done = done
        self.total = total
        self.failed = failed
    }

    public var fraction: Double {
        guard total > 0 else { return 0 }
        return min(1.0, max(0.0, Double(done) / Double(total)))
    }
}

public struct OfflineLibrarySnapshot: Codable, Sendable {
    public var playlists: [PlaylistSummary]
    public var collectionTracks: [String: [Track]]
    public var downloadedTracks: [String: Track]
    public var updatedAt: Date

    public init(
        playlists: [PlaylistSummary] = [],
        collectionTracks: [String: [Track]] = [:],
        downloadedTracks: [String: Track] = [:],
        updatedAt: Date = Date()
    ) {
        self.playlists = playlists
        self.collectionTracks = collectionTracks
        self.downloadedTracks = downloadedTracks
        self.updatedAt = updatedAt
    }
}

public struct ResolvedAudioStream: Sendable {
    public let url: URL
    public let mimeType: String
    public let isHLS: Bool
    public let bitrate: Int
    public let headers: [String: String]

    public init(
        url: URL,
        mimeType: String,
        isHLS: Bool = false,
        bitrate: Int = 0,
        headers: [String: String] = [:]
    ) {
        self.url = url
        self.mimeType = mimeType
        self.isHLS = isHLS
        self.bitrate = bitrate
        self.headers = headers
    }
}
