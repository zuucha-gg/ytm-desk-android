import Foundation
import SwiftUI
import UIKit

// MARK: - Palette Tokens

struct ThemePalette: Sendable {
    let background: Color
    let surface: Color
    let surfaceVariant: Color
    let primary: Color
    let onPrimary: Color
    let textPrimary: Color
    let textSecondary: Color
    let tertiary: Color
    let outline: Color
    let tint: Color
    let error: Color
    let isLight: Bool
    let isGlass: Bool
}

extension Color {
    init(hex: UInt32, alpha: Double = 1.0) {
        let r = Double((hex >> 16) & 0xFF) / 255.0
        let g = Double((hex >> 8) & 0xFF) / 255.0
        let b = Double(hex & 0xFF) / 255.0
        self.init(.sRGB, red: r, green: g, blue: b, opacity: alpha)
    }
}

extension ThemeStyle {
    var paletteName: String {
        switch self {
        case .defaultDark: return "默认深色"
        case .airGlassDark: return "空气玻璃 · 深色"
        case .airGlassLight: return "空气玻璃 · 浅色"
        case .ivoryClayDark: return "象牙陶土 · 深色"
        case .ivoryClayLight: return "象牙陶土 · 浅色"
        }
    }

    var paletteSubtitle: String {
        switch self {
        case .defaultDark: return "经典黑绿高对比"
        case .airGlassDark: return "深邃雾面毛玻璃"
        case .airGlassLight: return "通透冷调轻玻璃"
        case .ivoryClayDark: return "温润暖调深陶土"
        case .ivoryClayLight: return "柔和纸感暖象牙"
        }
    }

    var palette: ThemePalette {
        switch self {
        case .defaultDark:
            return ThemePalette(
                background: Color(hex: 0x080808),
                surface: Color(hex: 0x121212),
                surfaceVariant: Color(hex: 0x1C1C20),
                primary: Color(hex: 0x1ED760),
                onPrimary: Color(hex: 0x080808),
                textPrimary: Color(hex: 0xF7F5FC),
                textSecondary: Color(hex: 0xA8ABB5),
                tertiary: Color(hex: 0x1ED760),
                outline: Color.white.opacity(0.14),
                tint: Color(hex: 0x12261A),
                error: Color(hex: 0xF0764C),
                isLight: false,
                isGlass: false
            )
        case .airGlassDark:
            return ThemePalette(
                background: Color(hex: 0x0E1014),
                surface: Color(hex: 0x1A1C22, alpha: 0.94),
                surfaceVariant: Color(hex: 0x242730),
                primary: Color(hex: 0xF5F6F8),
                onPrimary: Color(hex: 0x0E1014),
                textPrimary: Color(hex: 0xF5F6F8),
                textSecondary: Color(hex: 0xB4B8C2),
                tertiary: Color(hex: 0x2EC48D),
                outline: Color.white.opacity(0.18),
                tint: Color(hex: 0x1D2633),
                error: Color(hex: 0xF0764C),
                isLight: false,
                isGlass: true
            )
        case .airGlassLight:
            return ThemePalette(
                background: Color(hex: 0xEDF0F4),
                surface: Color.white.opacity(0.96),
                surfaceVariant: Color(hex: 0xE4E7EC),
                primary: Color(hex: 0x0E0E11),
                onPrimary: Color.white,
                textPrimary: Color(hex: 0x0E0E11),
                textSecondary: Color(hex: 0x42424A),
                tertiary: Color(hex: 0x14875E),
                outline: Color(hex: 0x111114, alpha: 0.16),
                tint: Color(hex: 0xDFE8F2),
                error: Color(hex: 0xC93F0B),
                isLight: true,
                isGlass: true
            )
        case .ivoryClayDark:
            return ThemePalette(
                background: Color(hex: 0x191816),
                surface: Color(hex: 0x24221F),
                surfaceVariant: Color(hex: 0x2F2C28),
                primary: Color(hex: 0xF5F2EB),
                onPrimary: Color(hex: 0x191816),
                textPrimary: Color(hex: 0xF5F2EB),
                textSecondary: Color(hex: 0xC4BEB2),
                tertiary: Color(hex: 0xE28566),
                outline: Color(hex: 0x524D45),
                tint: Color(hex: 0x2F2C28),
                error: Color(hex: 0xEB7B59),
                isLight: false,
                isGlass: false
            )
        case .ivoryClayLight:
            return ThemePalette(
                background: Color(hex: 0xF6F4EE),
                surface: Color.white,
                surfaceVariant: Color(hex: 0xECE9DF),
                primary: Color(hex: 0x141413),
                onPrimary: Color(hex: 0xFAF9F5),
                textPrimary: Color(hex: 0x141413),
                textSecondary: Color(hex: 0x47453F),
                tertiary: Color(hex: 0xC25937),
                outline: Color(hex: 0xC9C4B6),
                tint: Color(hex: 0xECE9DF),
                error: Color(hex: 0xB84524),
                isLight: true,
                isGlass: false
            )
        }
    }
}

// MARK: - Formatting Helpers

enum Formatters {
    static func duration(_ seconds: TimeInterval) -> String {
        guard seconds.isFinite, seconds >= 0 else { return "0:00" }
        let total = Int(seconds.rounded(.down))
        let hours = total / 3600
        let mins = (total % 3600) / 60
        let secs = total % 60
        if hours > 0 {
            return String(format: "%d:%02d:%02d", hours, mins, secs)
        }
        return String(format: "%d:%02d", mins, secs)
    }

    static func byteCount(_ bytes: Int64) -> String {
        let formatter = ByteCountFormatter()
        formatter.allowedUnits = [.useKB, .useMB, .useGB]
        formatter.countStyle = .file
        return formatter.string(fromByteCount: max(0, bytes))
    }
}

// MARK: - Shared Artwork View (Local Offline Cache -> AsyncImage)

struct ArtworkImage: View {
    @EnvironmentObject private var store: AppStore

    let urlString: String
    let trackId: String?
    let cornerRadius: CGFloat
    let fallbackSymbol: String

    init(
        urlString: String,
        trackId: String? = nil,
        cornerRadius: CGFloat = 10,
        fallbackSymbol: String = "music.note"
    ) {
        self.urlString = urlString
        self.trackId = trackId
        self.cornerRadius = cornerRadius
        self.fallbackSymbol = fallbackSymbol
    }

    private var localImage: UIImage? {
        guard let trackId,
              let fileURL = store.offline.offlineCoverURL(for: trackId),
              let image = UIImage(contentsOfFile: fileURL.path) else {
            return nil
        }
        return image
    }

    private var remoteURL: URL? {
        if !urlString.isEmpty, let direct = URL(string: urlString) {
            return direct
        }
        if let trackId, !trackId.isEmpty {
            return URL(string: "https://i.ytimg.com/vi/\(trackId)/hqdefault.jpg")
        }
        return nil
    }

    var body: some View {
        let palette = store.theme.palette
        ZStack {
            RoundedRectangle(cornerRadius: cornerRadius, style: .continuous)
                .fill(palette.surfaceVariant)

            if let localImage {
                Image(uiImage: localImage)
                    .resizable()
                    .scaledToFill()
            } else if let remoteURL {
                AsyncImage(url: remoteURL) { phase in
                    switch phase {
                    case .success(let image):
                        image
                            .resizable()
                            .scaledToFill()
                    case .failure, .empty:
                        placeholder(palette: palette)
                    @unknown default:
                        placeholder(palette: palette)
                    }
                }
            } else {
                placeholder(palette: palette)
            }
        }
        .clipShape(RoundedRectangle(cornerRadius: cornerRadius, style: .continuous))
    }

    private func placeholder(palette: ThemePalette) -> some View {
        Image(systemName: fallbackSymbol)
            .font(.system(size: 18, weight: .medium))
            .foregroundStyle(palette.textSecondary.opacity(0.75))
    }
}

// MARK: - Shared Track Row View

struct TrackRowView: View {
    @EnvironmentObject private var store: AppStore

    let track: Track
    let indexNumber: Int?
    let showQueueButton: Bool
    let onTap: () -> Void

    init(
        track: Track,
        indexNumber: Int? = nil,
        showQueueButton: Bool = false,
        onTap: @escaping () -> Void
    ) {
        self.track = track
        self.indexNumber = indexNumber
        self.showQueueButton = showQueueButton
        self.onTap = onTap
    }

    private var isDownloaded: Bool {
        store.downloadedIds.contains(track.id)
    }

    private var isDownloading: Bool {
        store.activeDownloadIds.contains(track.id)
    }

    private var isCurrent: Bool {
        store.currentTrack?.id == track.id
    }

    private var isDimmedOffline: Bool {
        store.isOffline && !isDownloaded
    }

    var body: some View {
        let palette = store.theme.palette

        HStack(spacing: 12) {
            if let indexNumber {
                Text("\(indexNumber)")
                    .font(.caption.monospacedDigit())
                    .foregroundStyle(isCurrent ? palette.primary : palette.textSecondary)
                    .frame(width: 24, alignment: .center)
            }

            ArtworkImage(urlString: track.artwork, trackId: track.id, cornerRadius: 8)
                .frame(width: 48, height: 48)
                .overlay(alignment: .center) {
                    if isCurrent {
                        RoundedRectangle(cornerRadius: 8, style: .continuous)
                            .fill(Color.black.opacity(0.45))
                        Image(systemName: store.isPlaying ? "waveform" : "pause.fill")
                            .font(.system(size: 15, weight: .bold))
                            .foregroundStyle(.white)
                    }
                }

            VStack(alignment: .leading, spacing: 3) {
                HStack(spacing: 6) {
                    Text(track.title)
                        .font(.subheadline.weight(isCurrent ? .semibold : .medium))
                        .foregroundStyle(isCurrent ? palette.primary : palette.textPrimary)
                        .lineLimit(1)

                    if isDownloaded {
                        Image(systemName: "arrow.down.circle.fill")
                            .font(.caption)
                            .foregroundStyle(palette.tertiary)
                    } else if isDownloading {
                        ProgressView()
                            .scaleEffect(0.65)
                    }
                }

                HStack(spacing: 6) {
                    Text(track.displayArtist)
                        .font(.caption)
                        .foregroundStyle(palette.textSecondary)
                        .lineLimit(1)

                    if let dur = track.durationSeconds, dur > 0 {
                        Text("·")
                            .font(.caption)
                            .foregroundStyle(palette.textSecondary.opacity(0.6))
                        Text(Formatters.duration(dur))
                            .font(.caption.monospacedDigit())
                            .foregroundStyle(palette.textSecondary)
                    }
                }
            }

            Spacer(minLength: 4)

            if showQueueButton {
                Button {
                    store.appendToQueue(track)
                } label: {
                    Image(systemName: "text.badge.plus")
                        .font(.system(size: 15, weight: .medium))
                        .foregroundStyle(palette.textSecondary)
                        .padding(6)
                }
                .buttonStyle(.plain)
            }

            Menu {
                Button {
                    store.playNext(track)
                } label: {
                    Label("下一首播放", systemImage: "text.insert")
                }

                Button {
                    store.appendToQueue(track)
                } label: {
                    Label("添加到队列", systemImage: "text.badge.plus")
                }

                Button {
                    store.toggleFavorite(track)
                } label: {
                    Label(
                        store.isFavorite(track.id) ? "取消收藏" : "添加到收藏",
                        systemImage: store.isFavorite(track.id) ? "heart.slash" : "heart"
                    )
                }

                if isDownloaded {
                    Button(role: .destructive) {
                        store.deleteDownload(trackId: track.id)
                    } label: {
                        Label("删除离线缓存", systemImage: "trash")
                    }
                } else {
                    Button {
                        store.downloadTrack(track)
                    } label: {
                        Label("下载离线", systemImage: "arrow.down.circle")
                    }
                    .disabled(store.isOffline || isDownloading)
                }
            } label: {
                Image(systemName: "ellipsis")
                    .font(.system(size: 15, weight: .medium))
                    .foregroundStyle(palette.textSecondary)
                    .frame(width: 30, height: 30)
                    .contentShape(Rectangle())
            }
        }
        .padding(.vertical, 6)
        .padding(.horizontal, 12)
        .background(
            RoundedRectangle(cornerRadius: 12, style: .continuous)
                .fill(isCurrent ? palette.surfaceVariant.opacity(0.75) : Color.clear)
        )
        .opacity(isDimmedOffline ? 0.42 : 1.0)
        .contentShape(Rectangle())
        .onTapGesture {
            onTap()
        }
    }
}
