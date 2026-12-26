import SwiftUI

struct LibraryView: View {
    @EnvironmentObject private var store: AppStore
    @Binding var selectedSegment: LibrarySegment

    @State private var showLoginSheet = false

    var body: some View {
        let palette = store.theme.palette

        NavigationStack {
            VStack(spacing: 12) {
                Picker("音乐库分类", selection: $selectedSegment) {
                    ForEach(LibrarySegment.allCases) { seg in
                        Text(seg.rawValue).tag(seg)
                    }
                }
                .pickerStyle(.segmented)
                .padding(.horizontal, 16)
                .padding(.top, 4)

                Group {
                    switch selectedSegment {
                    case .downloads:
                        downloadsSection(palette: palette)
                    case .favorites:
                        favoritesSection(palette: palette)
                    case .recents:
                        recentsSection(palette: palette)
                    case .playlists:
                        accountPlaylistsSection(palette: palette)
                    }
                }
            }
            .background(palette.background.ignoresSafeArea())
            .navigationTitle("音乐库")
            .navigationDestination(for: PlaylistSummary.self) { summary in
                CollectionDetailView(summary: summary)
            }
            .sheet(isPresented: $showLoginSheet) {
                LoginSheetView()
                    .environmentObject(store)
            }
        }
    }

    private func downloadsSection(palette: ThemePalette) -> some View {
        let tracks = store.downloadedTracks()

        return List {
            if store.batchProgress.active {
                Section {
                    VStack(alignment: .leading, spacing: 8) {
                        HStack {
                            Label("正在离线下载「\(store.batchProgress.title)」", systemImage: "arrow.down.circle")
                                .font(.subheadline.weight(.semibold))
                                .foregroundStyle(palette.textPrimary)
                            Spacer()
                            Button("取消") {
                                store.cancelBatchDownload()
                            }
                            .font(.caption.weight(.semibold))
                            .foregroundStyle(palette.error)
                        }
                        ProgressView(value: store.batchProgress.fraction)
                            .tint(palette.primary)
                        Text("已完成 \(store.batchProgress.done) / \(store.batchProgress.total)（失败 \(store.batchProgress.failed)）")
                            .font(.caption)
                            .foregroundStyle(palette.textSecondary)
                    }
                    .padding(.vertical, 4)
                }
                .listRowBackground(palette.surface)
            }

            if tracks.isEmpty {
                Section {
                    emptyCard(
                        icon: "arrow.down.circle",
                        title: "暂无已下载歌曲",
                        subtitle: "在歌曲或歌单页面点击「下载离线」，即可在无网络时畅听。",
                        palette: palette
                    )
                }
                .listRowBackground(Color.clear)
                .listRowSeparator(.hidden)
            } else {
                Section {
                    HStack(spacing: 12) {
                        VStack(alignment: .leading, spacing: 2) {
                            Text("共 \(tracks.count) 首离线歌曲")
                                .font(.subheadline.weight(.semibold))
                                .foregroundStyle(palette.textPrimary)
                            Text("已占用 \(Formatters.byteCount(store.totalOfflineBytes()))")
                                .font(.caption)
                                .foregroundStyle(palette.textSecondary)
                        }
                        Spacer()
                        Button {
                            store.playQueue(tracks, startAt: 0)
                        } label: {
                            Label("播放全部", systemImage: "play.fill")
                                .font(.caption.weight(.semibold))
                                .foregroundStyle(palette.onPrimary)
                                .padding(.horizontal, 12)
                                .padding(.vertical, 7)
                                .background(Capsule().fill(palette.primary))
                        }
                        .buttonStyle(.plain)
                    }
                    .padding(.vertical, 4)
                }
                .listRowBackground(palette.surface)

                Section {
                    ForEach(tracks) { track in
                        TrackRowView(track: track) {
                            store.play(track: track, in: tracks)
                        }
                        .listRowInsets(EdgeInsets(top: 2, leading: 4, bottom: 2, trailing: 4))
                        .listRowBackground(Color.clear)
                        .swipeActions(edge: .trailing, allowsFullSwipe: true) {
                            Button(role: .destructive) {
                                store.deleteDownload(trackId: track.id)
                            } label: {
                                Label("删除", systemImage: "trash")
                            }
                        }
                    }
                }
            }
        }
        .listStyle(.plain)
        .scrollContentBackground(.hidden)
        .safeAreaInset(edge: .bottom) {
            Color.clear.frame(height: 88)
        }
    }

    private func favoritesSection(palette: ThemePalette) -> some View {
        List {
            if store.favorites.isEmpty {
                Section {
                    emptyCard(
                        icon: "heart",
                        title: "还没有收藏歌曲",
                        subtitle: "在播放器或歌曲菜单中轻点爱心即可收藏。",
                        palette: palette
                    )
                }
                .listRowBackground(Color.clear)
                .listRowSeparator(.hidden)
            } else {
                Section {
                    HStack {
                        Text("共 \(store.favorites.count) 首收藏")
                            .font(.subheadline.weight(.semibold))
                            .foregroundStyle(palette.textPrimary)
                        Spacer()
                        Button {
                            store.playQueue(store.favorites, startAt: 0)
                        } label: {
                            Label("播放全部", systemImage: "play.fill")
                                .font(.caption.weight(.semibold))
                                .foregroundStyle(palette.onPrimary)
                                .padding(.horizontal, 12)
                                .padding(.vertical, 7)
                                .background(Capsule().fill(palette.primary))
                        }
                        .buttonStyle(.plain)
                    }
                }
                .listRowBackground(palette.surface)

                Section {
                    ForEach(store.favorites) { track in
                        TrackRowView(track: track, showQueueButton: true) {
                            store.play(track: track, in: store.favorites)
                        }
                        .listRowInsets(EdgeInsets(top: 2, leading: 4, bottom: 2, trailing: 4))
                        .listRowBackground(Color.clear)
                        .swipeActions(edge: .trailing, allowsFullSwipe: true) {
                            Button(role: .destructive) {
                                store.toggleFavorite(track)
                            } label: {
                                Label("取消收藏", systemImage: "heart.slash")
                            }
                        }
                    }
                }
            }
        }
        .listStyle(.plain)
        .scrollContentBackground(.hidden)
        .safeAreaInset(edge: .bottom) {
            Color.clear.frame(height: 88)
        }
    }

    private func recentsSection(palette: ThemePalette) -> some View {
        List {
            if store.recents.isEmpty {
                Section {
                    emptyCard(
                        icon: "clock",
                        title: "暂无最近播放",
                        subtitle: "播放过的歌曲会自动记录在这里。",
                        palette: palette
                    )
                }
                .listRowBackground(Color.clear)
                .listRowSeparator(.hidden)
            } else {
                Section {
                    ForEach(store.recents) { track in
                        TrackRowView(track: track, showQueueButton: true) {
                            store.play(track: track, in: store.recents)
                        }
                        .listRowInsets(EdgeInsets(top: 2, leading: 4, bottom: 2, trailing: 4))
                        .listRowBackground(Color.clear)
                    }
                }
            }
        }
        .listStyle(.plain)
        .scrollContentBackground(.hidden)
        .safeAreaInset(edge: .bottom) {
            Color.clear.frame(height: 88)
        }
    }

    private func accountPlaylistsSection(palette: ThemePalette) -> some View {
        ScrollView {
            LazyVStack(spacing: 12) {
                if !store.signedIn {
                    signedOutWelcomeCard(palette: palette)
                        .padding(.horizontal, 16)
                        .padding(.top, 16)
                } else if store.isLoadingLibrary && store.libraryPlaylists.isEmpty {
                    ProgressView("正在同步账号歌单...")
                        .padding(.vertical, 48)
                } else if store.libraryPlaylists.isEmpty {
                    emptyCard(
                        icon: "music.note.list",
                        title: "暂无账号歌单",
                        subtitle: "下拉刷新以同步你的 YouTube Music 个人歌单。",
                        palette: palette
                    )
                    .padding(.top, 24)
                } else {
                    ForEach(store.libraryPlaylists) { playlist in
                        NavigationLink(value: playlist) {
                            HStack(spacing: 12) {
                                ArtworkImage(urlString: playlist.artwork, cornerRadius: 10, fallbackSymbol: "music.note.list")
                                    .frame(width: 56, height: 56)

                                VStack(alignment: .leading, spacing: 3) {
                                    Text(playlist.title)
                                        .font(.subheadline.weight(.semibold))
                                        .foregroundStyle(palette.textPrimary)
                                        .lineLimit(1)
                                    Text(playlist.subtitle.isEmpty ? playlist.categoryLabel : playlist.subtitle)
                                        .font(.caption)
                                        .foregroundStyle(palette.textSecondary)
                                        .lineLimit(1)
                                }

                                Spacer()

                                Image(systemName: "chevron.right")
                                    .font(.caption.weight(.semibold))
                                    .foregroundStyle(palette.textSecondary)
                            }
                            .padding(12)
                            .background(
                                RoundedRectangle(cornerRadius: 14, style: .continuous)
                                    .fill(palette.surface)
                            )
                            .overlay(
                                RoundedRectangle(cornerRadius: 14, style: .continuous)
                                    .strokeBorder(palette.outline.opacity(0.6), lineWidth: 0.5)
                            )
                        }
                        .buttonStyle(.plain)
                        .padding(.horizontal, 16)
                    }
                }
            }
            .padding(.bottom, 108)
        }
        .refreshable {
            await store.loadLibraryPlaylists()
        }
    }

    private func signedOutWelcomeCard(palette: ThemePalette) -> some View {
        VStack(alignment: .leading, spacing: 14) {
            HStack(spacing: 12) {
                Image(systemName: "person.crop.circle.badge.plus")
                    .font(.system(size: 36))
                    .foregroundStyle(palette.primary)

                VStack(alignment: .leading, spacing: 3) {
                    Text("登录 YouTube Music 账号")
                        .font(.headline)
                        .foregroundStyle(palette.textPrimary)
                    Text("同步你的自建歌单、收藏专辑与个性化首页推荐")
                        .font(.caption)
                        .foregroundStyle(palette.textSecondary)
                }
            }

            HStack(spacing: 8) {
                Image(systemName: "checkmark.shield.fill")
                    .font(.caption)
                    .foregroundStyle(palette.tertiary)
                Text("Cookie 仅保存在本机，退出登录也不会删除离线缓存。")
                    .font(.caption2)
                    .foregroundStyle(palette.textSecondary)
            }

            Button {
                showLoginSheet = true
            } label: {
                HStack {
                    Spacer()
                    Label("立即登录", systemImage: "arrow.right.circle.fill")
                        .font(.subheadline.weight(.semibold))
                    Spacer()
                }
                .foregroundStyle(palette.onPrimary)
                .padding(.vertical, 12)
                .background(RoundedRectangle(cornerRadius: 12, style: .continuous).fill(palette.primary))
            }
            .buttonStyle(.plain)
        }
        .padding(18)
        .background(
            RoundedRectangle(cornerRadius: 18, style: .continuous)
                .fill(palette.surface)
        )
        .overlay(
            RoundedRectangle(cornerRadius: 18, style: .continuous)
                .strokeBorder(palette.outline, lineWidth: 0.75)
        )
    }

    private func emptyCard(icon: String, title: String, subtitle: String, palette: ThemePalette) -> some View {
        VStack(spacing: 12) {
            Image(systemName: icon)
                .font(.system(size: 38))
                .foregroundStyle(palette.textSecondary)
            Text(title)
                .font(.headline)
                .foregroundStyle(palette.textPrimary)
            Text(subtitle)
                .font(.subheadline)
                .foregroundStyle(palette.textSecondary)
                .multilineTextAlignment(.center)
                .padding(.horizontal, 24)
        }
        .frame(maxWidth: .infinity)
        .padding(.vertical, 48)
    }
}
