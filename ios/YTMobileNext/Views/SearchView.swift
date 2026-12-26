import SwiftUI

struct SearchView: View {
    @EnvironmentObject private var store: AppStore

    @State private var query: String = ""

    private var albums: [PlaylistSummary] {
        store.searchResults.collections.filter(\.isAlbum)
    }

    private var playlists: [PlaylistSummary] {
        store.searchResults.collections.filter(\.isPlaylist)
    }

    private var artists: [PlaylistSummary] {
        store.searchResults.collections.filter(\.isArtist)
    }

    private var otherCollections: [PlaylistSummary] {
        store.searchResults.collections.filter { !$0.isAlbum && !$0.isPlaylist && !$0.isArtist }
    }

    var body: some View {
        let palette = store.theme.palette

        NavigationStack {
            ScrollView {
                LazyVStack(alignment: .leading, spacing: 20) {
                    if store.isOffline {
                        HStack(spacing: 8) {
                            Image(systemName: "arrow.down.circle.fill")
                                .foregroundStyle(palette.tertiary)
                            Text("离线搜索：正在匹配本地已下载歌曲")
                                .font(.caption)
                                .foregroundStyle(palette.textSecondary)
                        }
                        .padding(.horizontal, 16)
                    }

                    if let suggestion = store.searchResults.didYouMean, !suggestion.isEmpty {
                        Button {
                            query = suggestion
                            Task { await store.search(query: suggestion) }
                        } label: {
                            HStack(spacing: 6) {
                                Image(systemName: "magnifyingglass")
                                Text("您是不是要找：\(suggestion)")
                            }
                            .font(.subheadline.weight(.medium))
                            .foregroundStyle(palette.primary)
                            .padding(.horizontal, 14)
                            .padding(.vertical, 8)
                            .background(Capsule().fill(palette.surfaceVariant))
                        }
                        .buttonStyle(.plain)
                        .padding(.horizontal, 16)
                    }

                    if store.isSearching {
                        HStack {
                            Spacer()
                            ProgressView("正在搜索...")
                                .padding(.vertical, 48)
                            Spacer()
                        }
                    } else if store.searchResults.isEmpty {
                        emptySearchState(palette: palette)
                    } else {
                        resultsContent(palette: palette)
                    }
                }
                .padding(.top, 8)
                .padding(.bottom, 108)
            }
            .background(palette.background.ignoresSafeArea())
            .navigationTitle("搜索")
            .searchable(
                text: $query,
                placement: .navigationBarDrawer(displayMode: .always),
                prompt: "搜索歌曲、专辑、歌单或艺人"
            )
            .onSubmit(of: .search) {
                Task { await store.search(query: query) }
            }
            .onChange(of: query) { newValue in
                if newValue.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
                    store.clearSearch()
                }
            }
            .navigationDestination(for: PlaylistSummary.self) { summary in
                CollectionDetailView(summary: summary)
            }
        }
    }

    @ViewBuilder
    private func resultsContent(palette: ThemePalette) -> some View {
        if let top = store.searchResults.topResult {
            VStack(alignment: .leading, spacing: 10) {
                sectionHeader("最佳匹配", palette: palette)
                if let track = top.track {
                    TrackRowView(track: track, showQueueButton: true) {
                        store.play(track: track, in: store.searchResults.tracks)
                    }
                    .padding(.horizontal, 4)
                } else if let col = top.collection {
                    NavigationLink(value: col) {
                        collectionRow(col, palette: palette)
                    }
                    .buttonStyle(.plain)
                    .padding(.horizontal, 16)
                }
            }
        }

        if !store.searchResults.tracks.isEmpty {
            VStack(alignment: .leading, spacing: 8) {
                sectionHeader("歌曲", palette: palette)
                VStack(spacing: 2) {
                    ForEach(store.searchResults.tracks) { track in
                        TrackRowView(track: track, showQueueButton: true) {
                            store.play(track: track, in: store.searchResults.tracks)
                        }
                    }
                }
                .padding(.horizontal, 4)
            }
        }

        if !albums.isEmpty {
            collectionCarouselSection(title: "专辑", items: albums, isCircle: false, palette: palette)
        }

        if !playlists.isEmpty {
            collectionCarouselSection(title: "歌单", items: playlists, isCircle: false, palette: palette)
        }

        if !artists.isEmpty {
            collectionCarouselSection(title: "艺人", items: artists, isCircle: true, palette: palette)
        }

        if !otherCollections.isEmpty {
            collectionCarouselSection(title: "更多结果", items: otherCollections, isCircle: false, palette: palette)
        }
    }

    private func sectionHeader(_ title: String, palette: ThemePalette) -> some View {
        Text(title)
            .font(.title3.weight(.bold))
            .foregroundStyle(palette.textPrimary)
            .padding(.horizontal, 16)
    }

    private func collectionCarouselSection(
        title: String,
        items: [PlaylistSummary],
        isCircle: Bool,
        palette: ThemePalette
    ) -> some View {
        VStack(alignment: .leading, spacing: 12) {
            sectionHeader(title, palette: palette)

            ScrollView(.horizontal, showsIndicators: false) {
                LazyHStack(alignment: .top, spacing: 14) {
                    ForEach(items) { col in
                        NavigationLink(value: col) {
                            VStack(alignment: .leading, spacing: 8) {
                                ArtworkImage(
                                    urlString: col.artwork,
                                    cornerRadius: isCircle ? 68 : 12,
                                    fallbackSymbol: isCircle ? "person.fill" : "square.stack.fill"
                                )
                                .frame(width: 136, height: 136)

                                Text(col.title)
                                    .font(.subheadline.weight(.semibold))
                                    .foregroundStyle(palette.textPrimary)
                                    .lineLimit(2)

                                if !col.subtitle.isEmpty {
                                    Text(col.subtitle)
                                        .font(.caption)
                                        .foregroundStyle(palette.textSecondary)
                                        .lineLimit(1)
                                }
                            }
                            .frame(width: 136, alignment: .leading)
                        }
                        .buttonStyle(.plain)
                    }
                }
                .padding(.horizontal, 16)
            }
        }
    }

    private func collectionRow(_ col: PlaylistSummary, palette: ThemePalette) -> some View {
        HStack(spacing: 12) {
            ArtworkImage(
                urlString: col.artwork,
                cornerRadius: col.isArtist ? 28 : 10,
                fallbackSymbol: col.isArtist ? "person.fill" : "music.note.list"
            )
            .frame(width: 56, height: 56)

            VStack(alignment: .leading, spacing: 3) {
                Text(col.title)
                    .font(.headline)
                    .foregroundStyle(palette.textPrimary)
                    .lineLimit(1)
                Text(col.subtitle.isEmpty ? col.categoryLabel : col.subtitle)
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
    }

    private func emptySearchState(palette: ThemePalette) -> some View {
        VStack(spacing: 14) {
            Image(systemName: "magnifyingglass")
                .font(.system(size: 40))
                .foregroundStyle(palette.textSecondary)

            Text(store.searchResults.query.isEmpty ? "探索曲库" : "未找到「\(store.searchResults.query)」相关结果")
                .font(.headline)
                .foregroundStyle(palette.textPrimary)

            Text("输入歌名、歌手、专辑或歌单关键词后按回车搜索")
                .font(.subheadline)
                .foregroundStyle(palette.textSecondary)
                .multilineTextAlignment(.center)
                .padding(.horizontal, 32)
        }
        .frame(maxWidth: .infinity)
        .padding(.vertical, 64)
    }
}
