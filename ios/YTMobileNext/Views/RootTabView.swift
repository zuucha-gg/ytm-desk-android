import SwiftUI

enum AppTab: Hashable {
    case home
    case search
    case library
    case queue
    case settings
}

enum LibrarySegment: String, CaseIterable, Identifiable {
    case downloads = "已下载"
    case favorites = "收藏"
    case recents = "最近"
    case playlists = "账号歌单"

    var id: String { rawValue }
}

struct RootTabView: View {
    @EnvironmentObject private var store: AppStore

    @State private var selectedTab: AppTab = .home
    @State private var librarySegment: LibrarySegment = .downloads
    @State private var showNowPlaying = false

    var body: some View {
        let palette = store.theme.palette

        ZStack(alignment: .bottom) {
            VStack(spacing: 0) {
                if store.isOffline || store.isWeakNetwork {
                    networkStatusBanner(palette: palette)
                        .transition(.move(edge: .top).combined(with: .opacity))
                }

                TabView(selection: $selectedTab) {
                    HomeView()
                        .tabItem {
                            Label("首页", systemImage: "house.fill")
                        }
                        .tag(AppTab.home)

                    SearchView()
                        .tabItem {
                            Label("搜索", systemImage: "magnifyingglass")
                        }
                        .tag(AppTab.search)

                    LibraryView(selectedSegment: $librarySegment)
                        .tabItem {
                            Label("音乐库", systemImage: "music.note.list")
                        }
                        .tag(AppTab.library)

                    QueueView()
                        .tabItem {
                            Label("队列", systemImage: "list.bullet")
                        }
                        .tag(AppTab.queue)

                    SettingsView()
                        .tabItem {
                            Label("设置", systemImage: "gearshape.fill")
                        }
                        .tag(AppTab.settings)
                }
            }
            .background(palette.background.ignoresSafeArea())

            if let track = store.currentTrack {
                MiniPlayerBar(track: track) {
                    showNowPlaying = true
                }
                .padding(.horizontal, 12)
                .padding(.bottom, 56)
                .transition(.move(edge: .bottom).combined(with: .opacity))
            }

            if let toast = store.toastMessage {
                VStack {
                    Text(toast)
                        .font(.footnote.weight(.medium))
                        .foregroundStyle(palette.onPrimary)
                        .padding(.horizontal, 16)
                        .padding(.vertical, 10)
                        .background(
                            Capsule(style: .continuous)
                                .fill(palette.primary)
                                .shadow(color: Color.black.opacity(0.25), radius: 8, y: 4)
                        )
                        .padding(.top, 12)
                    Spacer()
                }
                .allowsHitTesting(false)
                .transition(.opacity.combined(with: .move(edge: .top)))
            }
        }
        .animation(.easeInOut(duration: 0.22), value: store.isOffline)
        .animation(.easeInOut(duration: 0.22), value: store.isWeakNetwork)
        .animation(.easeInOut(duration: 0.22), value: store.toastMessage)
        .sheet(isPresented: $showNowPlaying) {
            NowPlayingSheet()
                .environmentObject(store)
        }
    }

    private func networkStatusBanner(palette: ThemePalette) -> some View {
        HStack(spacing: 10) {
            Image(systemName: store.isOffline ? "wifi.slash" : "exclamationmark.triangle.fill")
                .font(.subheadline.weight(.semibold))
                .foregroundStyle(store.isOffline ? palette.error : palette.tertiary)

            VStack(alignment: .leading, spacing: 1) {
                Text(store.isOffline ? (store.manualOfflineMode ? "手动离线模式" : "当前无网络连接") : "网络较弱")
                    .font(.caption.weight(.semibold))
                    .foregroundStyle(palette.textPrimary)
                Text(store.isOffline ? "仅可播放已离线缓存歌曲" : "已自动优先低码率与离线缓存")
                    .font(.caption2)
                    .foregroundStyle(palette.textSecondary)
            }

            Spacer(minLength: 4)

            Button {
                librarySegment = .downloads
                selectedTab = .library
            } label: {
                Text("已下载")
                    .font(.caption.weight(.semibold))
                    .foregroundStyle(palette.onPrimary)
                    .padding(.horizontal, 10)
                    .padding(.vertical, 5)
                    .background(Capsule().fill(palette.primary))
            }
            .buttonStyle(.plain)

            Button {
                store.setManualOfflineMode(!store.manualOfflineMode)
            } label: {
                Text(store.manualOfflineMode ? "恢复联网" : "离线模式")
                    .font(.caption.weight(.medium))
                    .foregroundStyle(palette.textPrimary)
                    .padding(.horizontal, 10)
                    .padding(.vertical, 5)
                    .background(
                        Capsule()
                            .strokeBorder(palette.outline, lineWidth: 1)
                    )
            }
            .buttonStyle(.plain)
        }
        .padding(.horizontal, 14)
        .padding(.vertical, 8)
        .background(palette.surface)
        .overlay(alignment: .bottom) {
            Divider().overlay(palette.outline)
        }
    }
}

private struct MiniPlayerBar: View {
    @EnvironmentObject private var store: AppStore

    let track: Track
    let onOpen: () -> Void

    private var progressFraction: Double {
        guard store.duration > 0 else { return 0 }
        return min(1.0, max(0.0, store.position / store.duration))
    }

    var body: some View {
        let palette = store.theme.palette

        VStack(spacing: 0) {
            HStack(spacing: 12) {
                ArtworkImage(urlString: track.artwork, trackId: track.id, cornerRadius: 8)
                    .frame(width: 44, height: 44)

                VStack(alignment: .leading, spacing: 2) {
                    Text(track.title)
                        .font(.subheadline.weight(.semibold))
                        .foregroundStyle(palette.textPrimary)
                        .lineLimit(1)

                    HStack(spacing: 5) {
                        if store.downloadedIds.contains(track.id) {
                            Image(systemName: "arrow.down.circle.fill")
                                .font(.caption2)
                                .foregroundStyle(palette.tertiary)
                        }
                        Text(track.displayArtist)
                            .font(.caption)
                            .foregroundStyle(palette.textSecondary)
                            .lineLimit(1)
                    }
                }

                Spacer(minLength: 4)

                Button {
                    store.togglePlayPause()
                } label: {
                    Group {
                        if store.isBuffering {
                            ProgressView()
                                .scaleEffect(0.85)
                        } else {
                            Image(systemName: store.isPlaying ? "pause.fill" : "play.fill")
                                .font(.system(size: 19, weight: .semibold))
                                .foregroundStyle(palette.textPrimary)
                        }
                    }
                    .frame(width: 36, height: 36)
                    .contentShape(Rectangle())
                }
                .buttonStyle(.plain)

                Button {
                    store.nextTrack()
                } label: {
                    Image(systemName: "forward.fill")
                        .font(.system(size: 16, weight: .semibold))
                        .foregroundStyle(palette.textPrimary)
                        .frame(width: 32, height: 36)
                        .contentShape(Rectangle())
                }
                .buttonStyle(.plain)
            }
            .padding(.horizontal, 12)
            .padding(.vertical, 8)

            GeometryReader { geo in
                ZStack(alignment: .leading) {
                    Rectangle()
                        .fill(palette.outline.opacity(0.5))
                    Rectangle()
                        .fill(palette.primary)
                        .frame(width: geo.size.width * progressFraction)
                }
            }
            .frame(height: 2.5)
        }
        .background(
            RoundedRectangle(cornerRadius: 16, style: .continuous)
                .fill(palette.isGlass ? palette.surface.opacity(0.92) : palette.surface)
                .shadow(color: Color.black.opacity(palette.isLight ? 0.12 : 0.42), radius: 12, y: 4)
        )
        .overlay(
            RoundedRectangle(cornerRadius: 16, style: .continuous)
                .strokeBorder(palette.outline, lineWidth: 0.75)
        )
        .clipShape(RoundedRectangle(cornerRadius: 16, style: .continuous))
        .contentShape(Rectangle())
        .onTapGesture {
            onOpen()
        }
    }
}
