import SwiftUI
import WebKit

struct LoginSheetView: View {
    @Environment(\.dismiss) private var dismiss
    @EnvironmentObject private var store: AppStore

    @State private var isLoadingPage = true
    @State private var didCaptureLogin = false
    @State private var triggerManualCheck = false

    var body: some View {
        let palette = store.theme.palette
        NavigationStack {
            ZStack {
                LoginWebView(
                    isLoading: $isLoadingPage,
                    triggerManualCheck: $triggerManualCheck
                ) { cookieHeader in
                    guard !didCaptureLogin else { return }
                    didCaptureLogin = true
                    Task { @MainActor in
                        await store.signIn(cookie: cookieHeader)
                        dismiss()
                    }
                }

                if isLoadingPage {
                    ProgressView("正在加载登录页面...")
                        .padding(16)
                        .background(.ultraThinMaterial, in: RoundedRectangle(cornerRadius: 12, style: .continuous))
                }
            }
            .navigationTitle("登录 YouTube Music")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("取消") {
                        dismiss()
                    }
                }
                ToolbarItem(placement: .confirmationAction) {
                    Button("完成") {
                        triggerManualCheck = true
                    }
                }
            }
            .background(palette.background)
        }
    }
}

struct LoginWebView: UIViewRepresentable {
    @Binding var isLoading: Bool
    @Binding var triggerManualCheck: Bool
    let onCookiesCaptured: (String) -> Void

    static let startURL = URL(string: "https://accounts.google.com/ServiceLogin?service=youtube&continue=https%3A%2F%2Fmusic.youtube.com%2F")!

    @MainActor
    static func clearWebCookies() async {
        let store = WKWebsiteDataStore.default()
        let types = WKWebsiteDataStore.allWebsiteDataTypes()
        await store.removeData(ofTypes: types, modifiedSince: .distantPast)
    }

    func makeCoordinator() -> Coordinator {
        Coordinator(parent: self)
    }

    func makeUIView(context: Context) -> WKWebView {
        let config = WKWebViewConfiguration()
        config.websiteDataStore = .default()
        let webView = WKWebView(frame: .zero, configuration: config)
        webView.navigationDelegate = context.coordinator
        webView.allowsBackForwardNavigationGestures = true
        webView.customUserAgent = "Mozilla/5.0 (iPhone; CPU iPhone OS 17_5 like Mac OS X) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/17.5 Mobile/15E148 Safari/604.1"
        webView.load(URLRequest(url: Self.startURL))
        return webView
    }

    func updateUIView(_ webView: WKWebView, context: Context) {
        if triggerManualCheck {
            DispatchQueue.main.async {
                triggerManualCheck = false
                context.coordinator.inspectCookies(in: webView, forceEmit: true)
            }
        }
    }

    final class Coordinator: NSObject, WKNavigationDelegate {
        private let parent: LoginWebView
        private var captured = false

        init(parent: LoginWebView) {
            self.parent = parent
        }

        func webView(_ webView: WKWebView, didStartProvisionalNavigation navigation: WKNavigation!) {
            DispatchQueue.main.async {
                self.parent.isLoading = true
            }
        }

        func webView(_ webView: WKWebView, didFinish navigation: WKNavigation!) {
            DispatchQueue.main.async {
                self.parent.isLoading = false
            }
            let host = webView.url?.host?.lowercased() ?? ""
            if host.contains("music.youtube.com") || host.contains("youtube.com") {
                inspectCookies(in: webView, forceEmit: false)
            }
        }

        func webView(_ webView: WKWebView, didFail navigation: WKNavigation!, withError error: Error) {
            DispatchQueue.main.async {
                self.parent.isLoading = false
            }
        }

        func inspectCookies(in webView: WKWebView, forceEmit: Bool) {
            guard !captured else { return }
            webView.configuration.websiteDataStore.httpCookieStore.getAllCookies { [weak self] cookies in
                guard let self, !self.captured else { return }
                let ytCookies = cookies.filter { cookie in
                    let domain = cookie.domain.lowercased()
                    return domain.contains("youtube.com") || domain.contains("google.com")
                }
                let names = Set(ytCookies.map(\.name))
                let hasAuthCookie = names.contains("SAPISID")
                    || names.contains("__Secure-3PAPISID")
                    || names.contains("__Secure-1PAPISID")
                    || names.contains("SID")

                guard hasAuthCookie || (forceEmit && !ytCookies.isEmpty) else { return }

                // Deduplicate cookie names, preferring music.youtube.com / .youtube.com over generic google.com
                var chosen: [String: HTTPCookie] = [:]
                for cookie in ytCookies {
                    if let existing = chosen[cookie.name] {
                        let existingIsYT = existing.domain.lowercased().contains("youtube.com")
                        let candidateIsYT = cookie.domain.lowercased().contains("youtube.com")
                        if candidateIsYT && !existingIsYT {
                            chosen[cookie.name] = cookie
                        }
                    } else {
                        chosen[cookie.name] = cookie
                    }
                }

                let header = chosen.values
                    .sorted { $0.name < $1.name }
                    .map { "\($0.name)=\($0.value)" }
                    .joined(separator: "; ")

                guard !header.isEmpty else { return }
                self.captured = true
                DispatchQueue.main.async {
                    self.parent.onCookiesCaptured(header)
                }
            }
        }
    }
}
