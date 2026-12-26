import SwiftUI

struct QueueView: View {
    @EnvironmentObject private var store: AppStore

    var body: some View {
        let palette = store.theme.palette

        NavigationStack {
            Group {
                if store.queue.isEmpty {
                    VStack(spacing: 14) {
                        Image(systemName: "list.bullet.rectangle")
                            .font(.system(size: 42))
                            .foregroundStyle(palette.textSecondary)
                        Text("播放队列为空")
                            .font(.headline)
                            .foregroundStyle(palette.textPrimary)
                        Text("从首页、搜索或音乐库点播歌曲，即可查看和管理队列。")
                            .font(.subheadline)
                            .foregroundStyle(palette.textSecondary)
                            .multilineTextAlignment(.center)
                            .padding(.horizontal, 32)
                    }
                    .frame(maxWidth: .infinity, maxHeight: .infinity)
                } else {
                    List {
                        if let current = store.currentTrack {
                            Section("正在播放") {
                                HStack(spacing: 12) {
                                    ArtworkImage(urlString: current.artwork, trackId: current.id, cornerRadius: 10)
                                        .frame(width: 54, height: 54)

                                    VStack(alignment: .leading, spacing: 3) {
                                        Text(current.title)
                                            .font(.subheadline.weight(.semibold))
                                            .foregroundStyle(palette.primary)
                                            .lineLimit(1)
                                        Text(current.displayArtist)
                                            .font(.caption)
                                            .foregroundStyle(palette.textSecondary)
                                            .lineLimit(1)
                                    }

                                    Spacer()

                                    Image(systemName: store.isPlaying ? "waveform" : "pause.fill")
                                        .font(.subheadline.weight(.bold))
                                        .foregroundStyle(palette.primary)
                                }
                                .padding(.vertical, 4)
                            }
                            .listRowBackground(palette.surface)
                        }

                        Section("队列列表（共 \(store.queue.count) 首）") {
                            ForEach(Array(store.queue.enumerated()), id: \.offset) { index, track in
                                TrackRowView(track: track, indexNumber: index + 1) {
                                    store.playQueue(store.queue, startAt: index)
                                }
                                .listRowInsets(EdgeInsets(top: 2, leading: 4, bottom: 2, trailing: 4))
                                .listRowBackground(Color.clear)
                                .swipeActions(edge: .trailing, allowsFullSwipe: true) {
                                    Button(role: .destructive) {
                                        store.removeFromQueue(at: index)
                                    } label: {
                                        Label("移除", systemImage: "trash")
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
            }
            .background(palette.background.ignoresSafeArea())
            .navigationTitle("播放队列")
            .toolbar {
                if !store.queue.isEmpty {
                    ToolbarItem(placement: .navigationBarTrailing) {
                        Button("清空", role: .destructive) {
                            store.clearQueue()
                        }
                    }
                }
            }
        }
    }
}
