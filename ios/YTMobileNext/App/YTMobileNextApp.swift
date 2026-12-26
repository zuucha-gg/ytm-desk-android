import SwiftUI

@main
struct YTMobileNextApp: App {
    @StateObject private var store = AppStore()

    var body: some Scene {
        WindowGroup {
            RootTabView()
                .environmentObject(store)
                .preferredColorScheme(store.theme.isLight ? .light : .dark)
                .tint(store.theme.palette.primary)
                .task {
                    await store.bootstrap()
                }
        }
    }
}
