import SwiftUI

struct HomeView: View {
    @EnvironmentObject private var store: AppStore

    private struct MoodChip: Identifiable, Hashable {
        let id: String
        let title: String
        let icon: String
        let query: String?
    }

    private let moods: [MoodChip] = [
        MoodChip(id: "all", title: "全部", icon: "sparkles", query: nil),
        MoodChip(id: "focus", title: "专注", icon: "brain.head.profile", query: "专注 学习 纯音乐"),
        MoodChip(id: "chill", title: "放松", icon: "cup.and.saucer.fill", query: "放松 轻音乐 Chill"),
        MoodChip(id: "commute", title: "通勤", icon: "tram.fill", query: "通勤 流行 热歌"),
        MoodChip(id: "workout", title: "健身", icon: "figure.run", query: "健身 动感 节奏"),
        MoodChip(id: "night", title: "夜晚", icon: "moon.stars.fill", query: "深夜 抒情 晚安")
    ]

    @State private var selectedMoodId: String = "all"
    @State private var moodTracks: [Track] = []
    @State private var moodCollections: [PlaylistSummary] = []
    @State private var isLoadingMood = false

    var body: some View {
        let palette = store.theme.palette

        NavigationStack {
            ScrollView {
                LazyVStack(alignment: .leading, spacing: 22) {
                    moodChipBar(palette: palette)

                    if selectedMoodId != "all" {
                        moodContentSection(palette: palette)
                    } else if store.isLoadingHome && store.homeShelves.isEmpty {
                        HStack {
                            Spacer()
                            ProgressView("正在加载首页推荐...")
                                .padding(.vertical, 48)
                            Spacer()
                        }
                    } else if store.homeShelves.isEmpty {
                        emptyHomeState(palette: palette)
                    } else {
                        homeShelvesContent(palette: palette)
                    }
                }
                .padding(.top, 8)
                .padding(.bottom, 108)
            }
            .background(palette.background.ignoresSafeArea())
            .navigationTitle("首页")
            .refreshable {
                if selectedMoodId == "all" {
                    await store.loadHome(force: true)
                } else if let mood = moods.first(where: { $0.id == selectedMoodId }) {
                    await loadMood(mood)
                }
            }
            .navigationDestination(for: PlaylistSummary.self) { summary in
                CollectionDetailView(summary: summary)
            }
        }
    }

    private func moodChipBar(palette: ThemePalette) -> some View {
        ScrollView(.horizontal, showsIndicators: false) {
            HStack(spacing: 10) {
                ForEach(moods) { mood in
                    let isSelected = selectedMoodId == mood.id
                    Button {
                        selectedMoodId = mood.id
                        if mood.query == nil {
                            moodTracks = []
                            moodCollections = []
                        } else {
                            Task { await loadMood(mood) }
                        }
                    } label: {
                        HStack(spacing: 6) {
                            Image(systemName: mood.icon)
                                .font(.caption.weight(.semibold))
                            Text(mood.title)
                                .font(.subheadline.weight(.medium))
                        }
                        .foregroundStyle(isSelected ? palette.onPrimary : palette.textPrimary)
                        .padding(.horizontal, 14)
                        .padding(.vertical, 8)
                        .background(
                            Capsule(style: .continuous)
                                .fill(isSelected ? palette.primary : palette.surfaceVariant)
                        )
                    }
                    .buttonStyle(.plain)
                }
            }
            .padding(.horizontal, 16)
        }
    }

    @ViewBuilder
    private func homeShelvesContent(palette: ThemePalette) -> some View {
        let quickPickShelf = store.homeShelves.first(where: { !$0.tracks.isEmpty })

        if let quickPickShelf {
            VStack(alignment: .leading, spacing: 10) {
                HStack {
                    Text(quickPickShelf.title.isEmpty ? "快速点播" : quickPickShelf.title)
                        .font(.title3.weight(.bold))
                        .foregroundStyle(palette.textPrimary)
                    Spacer()
                    Button {
                        store.playQueue(quickPickShelf.tracks, startAt: 0)
                    } label: {
                        Label("全部播放", systemImage: "play.fill")
                            .font(.caption.weight(.semibold))
                            .foregroundStyle(palette.primary)
                    }
                    .buttonStyle(.plain)
                }
                .padding(.horizontal, 16)

                VStack(spacing: 2) {
                    ForEach(Array(quickPickShelf.tracks.prefix(6))) { track in
                        TrackRowView(track: track, showQueueButton: true) {
                            store.play(track: track, in: quickPickShelf.tracks)
                        }
                    }
                }
                .padding(.horizontal, 4)
            }
        }

        ForEach(store.homeShelves) { shelf in
            if shelf.id != quickPickShelf?.id {
                shelfCarousel(shelf: shelf, palette: palette)
            }
        }
    }

    private func shelfCarousel(shelf: HomeShelf, palette: ThemePalette) -> some View {
        VStack(alignment: .leading, spacing: 12) {
            Text(shelf.title)
                .font(.title3.weight(.bold))
                .foregroundStyle(palette.textPrimary)
                .padding(.horizontal, 16)

            ScrollView(.horizontal, showsIndicators: false) {
                LazyHStack(alignment: .top, spacing: 14) {
                    ForEach(shelf.items) { item in
                        if let collection = item.collection {
                            NavigationLink(value: collection) {
                                shelfCard(
                                    title: item.title,
                                    subtitle: item.subtitle,
                                    artwork: item.artwork,
                                    trackId: nil,
                                    badge: collection.categoryLabel,
                                    isCircle: collection.isArtist,
                                    palette: palette
                                )
                            }
                            .buttonStyle(.plain)
                        } else if let track = item.track {
                            Button {
                                store.play(track: track, in: shelf.tracks)
                            } label: {
                                shelfCard(
                                    title: track.title,
                                    subtitle: track.displayArtist,
                                    artwork: track.artwork,
                                    trackId: track.id,
                                    badge: store.downloadedIds.contains(track.id) ? "已离线" : nil,
                                    isCircle: false,
                                    palette: palette
                                )
                            }
                            .buttonStyle(.plain)
                        }
                    }
                }
                .padding(.horizontal, 16)
            }
        }
    }

    private func shelfCard(
        title: String,
        subtitle: String,
        artwork: String,
        trackId: String?,
        badge: String?,
        isCircle: Bool,
        palette: ThemePalette
    ) -> some View {
        VStack(alignment: .leading, spacing: 8) {
            ZStack(alignment: .topTrailing) {
                ArtworkImage(
                    urlString: artwork,
                    trackId: trackId,
                    cornerRadius: isCircle ? 74 : 12,
                    fallbackSymbol: isCircle ? "person.fill" : "music.note"
                )
                .frame(width: 148, height: 148)

                if let badge, !badge.isEmpty {
                    Text(badge)
                        .font(.caption2.weight(.semibold))
                        .foregroundStyle(.white)
                        .padding(.horizontal, 8)
                        .padding(.vertical, 3)
                        .background(Capsule().fill(Color.black.opacity(0.65)))
                        .padding(8)
                }
            }

            Text(title)
                .font(.subheadline.weight(.semibold))
                .foregroundStyle(palette.textPrimary)
                .lineLimit(2)
                .multilineTextAlignment(.leading)

            if !subtitle.isEmpty {
                Text(subtitle)
                    .font(.caption)
                    .foregroundStyle(palette.textSecondary)
                    .lineLimit(1)
            }
        }
        .frame(width: 148, alignment: .leading)
    }

    @ViewBuilder
    private func moodContentSection(palette: ThemePalette) -> some View {
        if isLoadingMood {
            HStack {
                Spacer()
                ProgressView("正在筛选场景音乐...")
                    .padding(.vertical, 40)
                Spacer()
            }
        } else {
            if !moodCollections.isEmpty {
                VStack(alignment: .leading, spacing: 12) {
                    Text("精选歌单与专辑")
                        .font(.title3.weight(.bold))
                        .foregroundStyle(palette.textPrimary)
                        .padding(.horizontal, 16)

                    ScrollView(.horizontal, showsIndicators: false) {
                        LazyHStack(alignment: .top, spacing: 14) {
                            ForEach(moodCollections) { col in
                                NavigationLink(value: col) {
                                    shelfCard(
                                        title: col.title,
                                        subtitle: col.subtitle,
                                        artwork: col.artwork,
                                        trackId: nil,
                                        badge: col.categoryLabel,
                                        isCircle: col.isArtist,
                                        palette: palette
                                    )
                                }
                                .buttonStyle(.plain)
                            }
                        }
                        .padding(.horizontal, 16)
                    }
                }
            }

            if !moodTracks.isEmpty {
                VStack(alignment: .leading, spacing: 10) {
                    Text("推荐单曲")
                        .font(.title3.weight(.bold))
                        .foregroundStyle(palette.textPrimary)
                        .padding(.horizontal, 16)

                    VStack(spacing: 2) {
                        ForEach(moodTracks) { track in
                            TrackRowView(track: track, showQueueButton: true) {
                                store.play(track: track, in: moodTracks)
                            }
                        }
                    }
                    .padding(.horizontal, 4)
                }
            } else if moodCollections.isEmpty {
                VStack(spacing: 12) {
                    Image(systemName: "music.note.list")
                        .font(.system(size: 36))
                        .foregroundStyle(palette.textSecondary)
                    Text(store.isOffline ? "离线状态下仅显示本地已下载内容" : "暂未找到该场景推荐")
                        .font(.subheadline)
                        .foregroundStyle(palette.textSecondary)
                }
                .frame(maxWidth: .infinity)
                .padding(.vertical, 48)
            }
        }
    }

    private func emptyHomeState(palette: ThemePalette) -> some View {
        VStack(spacing: 14) {
            Image(systemName: store.isOffline ? "wifi.slash" : "music.quarternote.3")
                .font(.system(size: 42))
                .foregroundStyle(palette.textSecondary)

            Text(store.isOffline ? "当前处于离线模式" : "暂无首页推荐")
                .font(.headline)
                .foregroundStyle(palette.textPrimary)

            Text(store.isOffline ? "前往「音乐库 → 已下载」即可离线畅听缓存歌曲" : "下拉刷新或点击下方按钮重新加载")
                .font(.subheadline)
                .foregroundStyle(palette.textSecondary)
                .multilineTextAlignment(.center)
                .padding(.horizontal, 32)

            if !store.isOffline {
                Button {
                    Task { await store.loadHome(force: true) }
                } label: {
                    Label("重新加载", systemImage: "arrow.clockwise")
                        .font(.subheadline.weight(.semibold))
                        .foregroundStyle(palette.onPrimary)
                        .padding(.horizontal, 20)
                        .padding(.vertical, 10)
                        .background(Capsule().fill(palette.primary))
                }
                .buttonStyle(.plain)
            }
        }
        .frame(maxWidth: .infinity)
        .padding(.vertical, 56)
    }

    private func loadMood(_ mood: MoodChip) async {
        guard let query = mood.query else { return }
        if store.isOffline {
            moodCollections = []
            moodTracks = store.downloadedTracks()
            return
        }
        isLoadingMood = true
        defer { isLoadingMood = false }
        if let results = try? await store.client.search(query: query) {
            moodTracks = results.tracks
            moodCollections = results.collections
        }
    }
}
