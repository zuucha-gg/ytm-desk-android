import SwiftUI

struct SettingsView: View {
    @EnvironmentObject private var store: AppStore

    @State private var showLoginSheet = false
    @State private var showLogoutAlert = false
    @State private var showClearDownloadsAlert = false

    var body: some View {
        let palette = store.theme.palette

        NavigationStack {
            List {
                accountSection(palette: palette)
                themeSection(palette: palette)
                offlineSection(palette: palette)
                lyricsSection(palette: palette)
                aboutSection(palette: palette)
            }
            .listStyle(.insetGrouped)
            .scrollContentBackground(.hidden)
            .background(palette.background.ignoresSafeArea())
            .navigationTitle("设置")
            .safeAreaInset(edge: .bottom) {
                Color.clear.frame(height: 88)
            }
            .sheet(isPresented: $showLoginSheet) {
                LoginSheetView()
                    .environmentObject(store)
            }
            .alert("确认退出登录？", isPresented: $showLogoutAlert) {
                Button("取消", role: .cancel) {}
                Button("退出登录", role: .destructive) {
                    Task {
                        await LoginWebView.clearWebCookies()
                        await store.signOut()
                    }
                }
            } message: {
                Text("退出账号后，已下载的离线歌曲、本地收藏与最近播放记录都会完整保留。")
            }
            .alert("清空全部离线缓存？", isPresented: $showClearDownloadsAlert) {
                Button("取消", role: .cancel) {}
                Button("清空", role: .destructive) {
                    store.clearAllDownloads()
                }
            } message: {
                Text("将删除所有本地音频、封面和歌词缓存，释放 \(Formatters.byteCount(store.totalOfflineBytes())) 空间。")
            }
        }
    }

    private func accountSection(palette: ThemePalette) -> some View {
        Section("YouTube Music 账号") {
            HStack(spacing: 12) {
                ArtworkImage(
                    urlString: store.accountProfile.avatar,
                    cornerRadius: 24,
                    fallbackSymbol: store.signedIn ? "person.crop.circle.fill" : "person.crop.circle"
                )
                .frame(width: 48, height: 48)

                VStack(alignment: .leading, spacing: 3) {
                    Text(store.signedIn ? (store.accountProfile.name.isEmpty ? "已登录账号" : store.accountProfile.name) : "未登录")
                        .font(.subheadline.weight(.semibold))
                        .foregroundStyle(palette.textPrimary)
                    Text(store.signedIn ? (store.accountProfile.handle.isEmpty ? "已同步个人歌单与推荐" : store.accountProfile.handle) : "登录后可同步个人歌单与收藏")
                        .font(.caption)
                        .foregroundStyle(palette.textSecondary)
                }
            }
            .padding(.vertical, 4)

            if store.signedIn {
                Button {
                    Task {
                        await LoginWebView.clearWebCookies()
                        await store.signOut()
                        showLoginSheet = true
                    }
                } label: {
                    Label("切换账号", systemImage: "arrow.triangle.2.circlepath")
                        .foregroundStyle(palette.primary)
                }

                Button(role: .destructive) {
                    showLogoutAlert = true
                } label: {
                    Label("退出登录", systemImage: "rectangle.portrait.and.arrow.right")
                }
            } else {
                Button {
                    showLoginSheet = true
                } label: {
                    Label("登录 YouTube Music", systemImage: "person.badge.plus")
                        .foregroundStyle(palette.primary)
                }
            }
        }
        .listRowBackground(palette.surface)
    }

    private func themeSection(palette: ThemePalette) -> some View {
        Section("外观主题") {
            ForEach(ThemeStyle.allCases) { style in
                let p = style.palette
                let isSelected = store.theme == style
                Button {
                    store.setTheme(style)
                } label: {
                    HStack(spacing: 12) {
                        HStack(spacing: 3) {
                            Circle()
                                .fill(p.background)
                                .overlay(Circle().strokeBorder(p.outline, lineWidth: 1))
                                .frame(width: 18, height: 18)
                            Circle()
                                .fill(p.primary)
                                .frame(width: 18, height: 18)
                            Circle()
                                .fill(p.tertiary)
                                .frame(width: 18, height: 18)
                        }

                        VStack(alignment: .leading, spacing: 2) {
                            Text(style.paletteName)
                                .font(.subheadline.weight(.medium))
                                .foregroundStyle(palette.textPrimary)
                            Text(style.paletteSubtitle)
                                .font(.caption2)
                                .foregroundStyle(palette.textSecondary)
                        }

                        Spacer()

                        if isSelected {
                            Image(systemName: "checkmark.circle.fill")
                                .foregroundStyle(palette.primary)
                        }
                    }
                    .contentShape(Rectangle())
                }
                .buttonStyle(.plain)
            }
        }
        .listRowBackground(palette.surface)
    }

    private func offlineSection(palette: ThemePalette) -> some View {
        Section("网络与离线缓存") {
            Toggle(
                isOn: Binding(
                    get: { store.manualOfflineMode },
                    set: { store.setManualOfflineMode($0) }
                )
            ) {
                Label("手动离线模式", systemImage: "airplane")
                    .foregroundStyle(palette.textPrimary)
            }

            HStack {
                Label("当前网络状态", systemImage: store.isOffline ? "wifi.slash" : "wifi")
                    .foregroundStyle(palette.textPrimary)
                Spacer()
                Text(store.isOffline ? "离线" : (store.isWeakNetwork ? "弱网" : "正常"))
                    .font(.subheadline)
                    .foregroundStyle(store.isOffline ? palette.error : palette.tertiary)
            }

            HStack {
                Label("已下载歌曲", systemImage: "arrow.down.circle")
                    .foregroundStyle(palette.textPrimary)
                Spacer()
                Text("\(store.downloadedIds.count) 首 · \(Formatters.byteCount(store.totalOfflineBytes()))")
                    .font(.subheadline)
                    .foregroundStyle(palette.textSecondary)
            }

            if !store.downloadedIds.isEmpty {
                Button(role: .destructive) {
                    showClearDownloadsAlert = true
                } label: {
                    Label("清空全部离线缓存", systemImage: "trash")
                }
            }
        }
        .listRowBackground(palette.surface)
    }

    private func lyricsSection(palette: ThemePalette) -> some View {
        Section("歌词") {
            Toggle(isOn: $store.showTranslation) {
                Label("显示双语歌词翻译", systemImage: "character.book.closed")
                    .foregroundStyle(palette.textPrimary)
            }
        }
        .listRowBackground(palette.surface)
    }

    private func aboutSection(palette: ThemePalette) -> some View {
        Section("关于") {
            HStack {
                Label("应用名称", systemImage: "music.note.house")
                    .foregroundStyle(palette.textPrimary)
                Spacer()
                Text("YTM Mobile Next")
                    .foregroundStyle(palette.textSecondary)
            }

            HStack {
                Label("版本", systemImage: "info.circle")
                    .foregroundStyle(palette.textPrimary)
                Spacer()
                Text("1.1.7 (iOS)")
                    .foregroundStyle(palette.textSecondary)
            }
        }
        .listRowBackground(palette.surface)
    }
}
