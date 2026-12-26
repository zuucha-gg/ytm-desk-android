import SwiftUI

struct CollectionDetailView: View {
    @EnvironmentObject private var store: AppStore

    let summary: PlaylistSummary

    @State private var detail: CollectionDetail?
    @State private var tracks: [Track] = []
    @State private var continuation: String?
    @State private var isLoading = false
    @State private var isLoadingMore = false
    @State private var errorMessage: String?
    @State private var onlyOffline = false

    private var displayTitle: String {
        let title = detail?.title ?? ""
        return title.isEmpty ? summary.title : title
    }

    private var displaySubtitle: String {
        let sub = detail?.subtitle ?? ""
        return sub.isEmpty ? summary.subtitle : sub
    }

    private var displayArtwork: String {
        let art = detail?.artwork ?? ""
        return art.isEmpty ? summary.artwork : art
    }

    private var offlineCount: Int {
        tracks.filter { store.downloadedIds.contains($0.id) }.count
    }

    private var displayedTracks: [Track] {
        if onlyOffline {
            return tracks.filter { store.downloadedIds.contains($0.id) }
        }
        return tracks
    }

    var body: some View {
        let palette = store.theme.palette

        ScrollView {
            LazyVStack(alignment: .leading, spacing: 18) {
                heroHeader(palette: palette)

                actionButtons(palette: palette)

                if store.batchProgress.active {
                    batchProgressCard(palette: palette)
                }

                if !tracks.isEmpty {
                    filterBar(palette: palette)
                }

                if isLoading && tracks.isEmpty {
                    HStack {
                        Spacer()
                        ProgressView("正在加载曲目...")
                            .padding(.vertical, 36)
                        Spacer()
                    }
                } else if let errorMessage, tracks.isEmpty {
                    VStack(spacing: 12) {
                        Image(systemName: "exclamationmark.triangle")
                            .font(.system(size: 34))
                            .foregroundStyle(palette.error)
                        Text(errorMessage)
                            .font(.subheadline)
                            .foregroundStyle(palette.textSecondary)
                            .multilineTextAlignment(.center)
                        Button {
                            Task { await loadInitial() }
                        } label: {
                            Label("重试", systemImage: "arrow.clockwise")
                                .font(.subheadline.weight(.semibold))
                                .foregroundStyle(palette.onPrimary)
                                .padding(.horizontal, 18)
                                .padding(.vertical, 8)
                                .background(Capsule().fill(palette.primary))
                        }
                        .buttonStyle(.plain)
                    }
                    .frame(maxWidth: .infinity)
                    .padding(.vertical, 36)
                } else if displayedTracks.isEmpty {
                    VStack(spacing: 10) {
                        Image(systemName: onlyOffline ? "arrow.down.circle" : "music.note")
                            .font(.system(size: 32))
                            .foregroundStyle(palette.textSecondary)
                        Text(onlyOffline ? "当前列表暂无已离线歌曲" : "暂无可显示曲目")
                            .font(.subheadline)
                            .foregroundStyle(palette.textSecondary)
                    }
                    .frame(maxWidth: .infinity)
                    .padding(.vertical, 32)
                } else {
                    VStack(spacing: 2) {
                        ForEach(Array(displayedTracks.enumerated()), id: \.offset) { idx, track in
                            TrackRowView(track: track, indexNumber: idx + 1, showQueueButton: true) {
                                store.play(track: track, in: displayedTracks)
                            }
                        }
                    }
                    .padding(.horizontal, 4)

                    if let cont = continuation, !cont.isEmpty, !store.isOffline {
                        HStack {
                            Spacer()
                            Button {
                                Task { await loadMore(token: cont) }
                            } label: {
                                HStack(spacing: 8) {
                                    if isLoadingMore {
                                        ProgressView()
                                            .scaleEffect(0.85)
                                    } else {
                                        Image(systemName: "arrow.down.circle")
                                    }
                                    Text(isLoadingMore ? "加载中..." : "加载更多")
                                        .font(.subheadline.weight(.medium))
                                }
                                .foregroundStyle(palette.textPrimary)
                                .padding(.horizontal, 20)
                                .padding(.vertical, 10)
                                .background(
                                    Capsule()
                                        .fill(palette.surfaceVariant)
                                )
                            }
                            .buttonStyle(.plain)
                            .disabled(isLoadingMore)
                            Spacer()
                        }
                        .padding(.top, 6)
                    }
                }

                if let shelves = detail?.shelves, !shelves.isEmpty {
                    ForEach(shelves) { shelf in
                        subShelfSection(shelf: shelf, palette: palette)
                    }
                }
            }
            .padding(.top, 12)
            .padding(.bottom, 108)
        }
        .background(palette.background.ignoresSafeArea())
        .navigationTitle(displayTitle)
        .navigationBarTitleDisplayMode(.inline)
        .task(id: summary.cacheKey) {
            await loadInitial()
        }
    }

    private func heroHeader(palette: ThemePalette) -> some View {
        VStack(spacing: 14) {
            ArtworkImage(
                urlString: displayArtwork,
                cornerRadius: summary.isArtist ? 92 : 18,
                fallbackSymbol: summary.isArtist ? "person.fill" : "music.note.list"
            )
            .frame(width: 184, height: 184)
            .shadow(color: Color.black.opacity(0.28), radius: 16, y: 8)

            VStack(spacing: 6) {
                Text(displayTitle)
                    .font(.title2.weight(.bold))
                    .foregroundStyle(palette.textPrimary)
                    .multilineTextAlignment(.center)
                    .padding(.horizontal, 20)

                if !displaySubtitle.isEmpty {
                    Text(displaySubtitle)
                        .font(.subheadline)
                        .foregroundStyle(palette.textSecondary)
                        .multilineTextAlignment(.center)
                        .padding(.horizontal, 24)
                }

                HStack(spacing: 10) {
                    Label("\(tracks.count) 首", systemImage: "music.note")
                    if offlineCount > 0 {
                        Label("已离线 \(offlineCount)", systemImage: "arrow.down.circle.fill")
                            .foregroundStyle(palette.tertiary)
                    }
                }
                .font(.caption.weight(.medium))
                .foregroundStyle(palette.textSecondary)
            }
        }
        .frame(maxWidth: .infinity)
    }

    private func actionButtons(palette: ThemePalette) -> some View {
        VStack(spacing: 10) {
            HStack(spacing: 12) {
                Button {
                    guard !displayedTracks.isEmpty else { return }
                    store.playQueue(displayedTracks, startAt: 0)
                } label: {
                    HStack {
                        Spacer()
                        Label("播放全部", systemImage: "play.fill")
                            .font(.subheadline.weight(.semibold))
                        Spacer()
                    }
                    .foregroundStyle(palette.onPrimary)
                    .padding(.vertical, 12)
                    .background(RoundedRectangle(cornerRadius: 12, style: .continuous).fill(palette.primary))
                }
                .buttonStyle(.plain)
                .disabled(displayedTracks.isEmpty)

                Button {
                    guard !displayedTracks.isEmpty else { return }
                    store.shuffle = true
                    store.playQueue(displayedTracks.shuffled(), startAt: 0)
                } label: {
                    HStack {
                        Spacer()
                        Label("随机播放", systemImage: "shuffle")
                            .font(.subheadline.weight(.semibold))
                        Spacer()
                    }
                    .foregroundStyle(palette.textPrimary)
                    .padding(.vertical, 12)
                    .background(
                        RoundedRectangle(cornerRadius: 12, style: .continuous)
                            .fill(palette.surfaceVariant)
                    )
                }
                .buttonStyle(.plain)
                .disabled(displayedTracks.isEmpty)
            }

            Button {
                if store.batchProgress.active {
                    store.cancelBatchDownload()
                } else {
                    store.downloadPlaylist(title: displayTitle, tracks: tracks)
                }
            } label: {
                HStack {
                    Spacer()
                    Label(
                        store.batchProgress.active ? "取消批量下载" : "全部下载离线",
                        systemImage: store.batchProgress.active ? "xmark.circle.fill" : "arrow.down.circle.fill"
                    )
                    .font(.subheadline.weight(.semibold))
                    Spacer()
                }
                .foregroundStyle(store.batchProgress.active ? palette.error : palette.textPrimary)
                .padding(.vertical, 11)
                .background(
                    RoundedRectangle(cornerRadius: 12, style: .continuous)
                        .strokeBorder(palette.outline, lineWidth: 1)
                )
            }
            .buttonStyle(.plain)
            .disabled(tracks.isEmpty || (store.isOffline && !store.batchProgress.active))
        }
        .padding(.horizontal, 16)
    }

    private func batchProgressCard(palette: ThemePalette) -> some View {
        VStack(alignment: .leading, spacing: 8) {
            HStack {
                Label("正在下载「\(store.batchProgress.title)」", systemImage: "arrow.down.circle")
                    .font(.caption.weight(.semibold))
                    .foregroundStyle(palette.textPrimary)
                Spacer()
                Button("取消") {
                    store.cancelBatchDownload()
                }
                .font(.caption.weight(.semibold))
                .foregroundStyle(palette.error)
                .buttonStyle(.plain)
            }

            ProgressView(value: store.batchProgress.fraction)
                .tint(palette.primary)

            Text("进度 \(store.batchProgress.done) / \(store.batchProgress.total)（失败 \(store.batchProgress.failed)）")
                .font(.caption2)
                .foregroundStyle(palette.textSecondary)
        }
        .padding(14)
        .background(
            RoundedRectangle(cornerRadius: 14, style: .continuous)
                .fill(palette.surface)
        )
        .overlay(
            RoundedRectangle(cornerRadius: 14, style: .continuous)
                .strokeBorder(palette.outline, lineWidth: 0.75)
        )
        .padding(.horizontal, 16)
    }

    private func filterBar(palette: ThemePalette) -> some View {
        HStack {
            Text("歌曲列表")
                .font(.headline)
                .foregroundStyle(palette.textPrimary)
            Spacer()
            Toggle(isOn: $onlyOffline) {
                Text("仅看已离线 (\(offlineCount))")
                    .font(.caption.weight(.medium))
                    .foregroundStyle(palette.textSecondary)
            }
            .toggleStyle(.switch)
            .fixedSize()
        }
        .padding(.horizontal, 16)
    }

    private func subShelfSection(shelf: HomeShelf, palette: ThemePalette) -> some View {
        VStack(alignment: .leading, spacing: 10) {
            Text(shelf.title)
                .font(.headline)
                .foregroundStyle(palette.textPrimary)
                .padding(.horizontal, 16)

            ScrollView(.horizontal, showsIndicators: false) {
                LazyHStack(alignment: .top, spacing: 14) {
                    ForEach(shelf.items) { item in
                        if let col = item.collection {
                            NavigationLink(value: col) {
                                VStack(alignment: .leading, spacing: 6) {
                                    ArtworkImage(urlString: col.artwork, cornerRadius: col.isArtist ? 64 : 12)
                                        .frame(width: 128, height: 128)
                                    Text(col.title)
                                        .font(.caption.weight(.semibold))
                                        .foregroundStyle(palette.textPrimary)
                                        .lineLimit(2)
                                }
                                .frame(width: 128, alignment: .leading)
                            }
                            .buttonStyle(.plain)
                        } else if let track = item.track {
                            Button {
                                store.play(track: track, in: shelf.tracks)
                            } label: {
                                VStack(alignment: .leading, spacing: 6) {
                                    ArtworkImage(urlString: track.artwork, trackId: track.id, cornerRadius: 12)
                                        .frame(width: 128, height: 128)
                                    Text(track.title)
                                        .font(.caption.weight(.semibold))
                                        .foregroundStyle(palette.textPrimary)
                                        .lineLimit(2)
                                }
                                .frame(width: 128, alignment: .leading)
                            }
                            .buttonStyle(.plain)
                        }
                    }
                }
                .padding(.horizontal, 16)
            }
        }
    }

    private func loadInitial() async {
        isLoading = true
        errorMessage = nil
        defer { isLoading = false }

        do {
            let loaded = try await store.loadCollection(summary)
            detail = loaded
            tracks = loaded.tracks
            continuation = loaded.continuation
        } catch {
            errorMessage = "加载失败：\(error.localizedDescription)"
        }
    }

    private func loadMore(token: String) async {
        guard !isLoadingMore else { return }
        isLoadingMore = true
        defer { isLoadingMore = false }

        do {
            let page = try await store.loadCollection(
                browseId: detail?.id ?? summary.id,
                params: detail?.browseParams ?? summary.browseParams,
                continuation: token,
                titleHint: displayTitle,
                subtitleHint: displaySubtitle,
                artworkHint: displayArtwork
            )
            let existingIds = Set(tracks.map(\.id))
            let appended = page.tracks.filter { !existingIds.contains($0.id) }
            tracks.append(contentsOf: appended)
            continuation = page.continuation
        } catch {
            store.showToast("加载更多失败：\(error.localizedDescription)")
        }
    }
}
