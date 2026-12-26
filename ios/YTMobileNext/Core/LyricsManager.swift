import Foundation

public actor LyricsManager {
    private static let amllIndexCacheFile = "amll_raw_lyrics_index.jsonl"
    private static let amllIndexTTL: TimeInterval = 24 * 60 * 60
    private static let amllIndexURLs = [
        "https://cdn.jsdelivr.net/gh/Steve-xmh/amll-ttml-db@main/metadata/raw-lyrics-index.jsonl",
        "https://raw.githubusercontent.com/Steve-xmh/amll-ttml-db/main/metadata/raw-lyrics-index.jsonl"
    ]
    private static let amllRawBaseURLs = [
        "https://cdn.jsdelivr.net/gh/Steve-xmh/amll-ttml-db@main/raw-lyrics/",
        "https://raw.githubusercontent.com/Steve-xmh/amll-ttml-db/main/raw-lyrics/"
    ]

    private struct AMLLIndexEntry: Sendable {
        let fileName: String
        let normalizedTitles: [String]
        let normalizedArtists: [String]
    }

    private let session: URLSession
    private var amllIndex: [AMLLIndexEntry]?
    private var memoryCache: [String: LyricsData] = [:]
    private var edgeToken: (token: String, expiresAt: Date)?

    public init() {
        let config = URLSessionConfiguration.default
        config.timeoutIntervalForRequest = 12
        config.timeoutIntervalForResource = 25
        self.session = URLSession(configuration: config)
    }

    public func fetchLyrics(for track: Track, cached: LyricsData?) async -> LyricsData? {
        if let mem = memoryCache[track.id] {
            return mem
        }
        if let cached, !cached.lines.isEmpty {
            memoryCache[track.id] = cached
            return cached
        }

        // 1. AMLL TTML DB
        if let amll = await fetchFromAMLL(track: track) {
            let processed = await postProcessLyrics(amll)
            memoryCache[track.id] = processed
            return processed
        }

        // 2. LRCLIB
        if let lrclib = await fetchFromLRCLIB(track: track) {
            let processed = await postProcessLyrics(lrclib)
            memoryCache[track.id] = processed
            return processed
        }

        // 3. NetEase Cloud Music (with Chinese translation)
        if let netease = await fetchFromNetEase(track: track) {
            let processed = await postProcessLyrics(netease)
            memoryCache[track.id] = processed
            return processed
        }

        return nil
    }

    // MARK: - AMLL TTML DB

    private func fetchFromAMLL(track: Track) async -> LyricsData? {
        let entries = await loadAMLLIndex()
        guard !entries.isEmpty else { return nil }

        let targetTitle = normalizeMatchKey(cleanTitleForSearch(track.title))
        let targetArtist = normalizeMatchKey(primaryArtist(track.artist))
        guard !targetTitle.isEmpty else { return nil }

        var bestEntry: AMLLIndexEntry?
        var bestScore = 0

        for entry in entries {
            let titleMatch = entry.normalizedTitles.contains { $0 == targetTitle }
            let partialTitle = !titleMatch && entry.normalizedTitles.contains { $0.contains(targetTitle) || targetTitle.contains($0) }
            guard titleMatch || partialTitle else { continue }

            var score = titleMatch ? 10 : 5
            if !targetArtist.isEmpty {
                if entry.normalizedArtists.contains(where: { $0 == targetArtist }) {
                    score += 10
                } else if entry.normalizedArtists.contains(where: { $0.contains(targetArtist) || targetArtist.contains($0) }) {
                    score += 6
                }
            }
            if score > bestScore {
                bestScore = score
                bestEntry = entry
            }
            if bestScore >= 20 { break }
        }

        guard let matched = bestEntry, bestScore >= 10 else { return nil }
        guard let encodedFile = matched.fileName.addingPercentEncoding(withAllowedCharacters: .urlPathAllowed) else {
            return nil
        }

        for base in Self.amllRawBaseURLs {
            guard let url = URL(string: base + encodedFile) else { continue }
            guard let (data, resp) = try? await session.data(from: url),
                  let http = resp as? HTTPURLResponse,
                  (200...299).contains(http.statusCode),
                  let xml = String(data: data, encoding: .utf8) else {
                continue
            }
            let lines = parseTTML(xml)
            if !lines.isEmpty {
                return LyricsData(
                    trackId: track.id,
                    lines: lines,
                    isSynced: true,
                    source: "AMLL TTML",
                    plainText: lines.map(\.text).joined(separator: "\n")
                )
            }
        }
        return nil
    }

    private func loadAMLLIndex() async -> [AMLLIndexEntry] {
        if let amllIndex { return amllIndex }

        let cacheURL = FileManager.default.urls(for: .cachesDirectory, in: .userDomainMask)[0]
            .appendingPathComponent(Self.amllIndexCacheFile)

        var rawData: Data?
        if let attrs = try? FileManager.default.attributesOfItem(atPath: cacheURL.path),
           let modified = attrs[.modificationDate] as? Date,
           Date().timeIntervalSince(modified) < Self.amllIndexTTL,
           let diskData = try? Data(contentsOf: cacheURL),
           !diskData.isEmpty {
            rawData = diskData
        }

        if rawData == nil {
            for urlStr in Self.amllIndexURLs {
                guard let url = URL(string: urlStr) else { continue }
                if let (data, resp) = try? await session.data(from: url),
                   let http = resp as? HTTPURLResponse,
                   (200...299).contains(http.statusCode),
                   !data.isEmpty {
                    rawData = data
                    try? data.write(to: cacheURL, options: .atomic)
                    break
                }
            }
        }

        guard let data = rawData, let content = String(data: data, encoding: .utf8) else {
            return []
        }

        var parsed: [AMLLIndexEntry] = []
        content.enumerateLines { line, _ in
            guard let lineData = line.data(using: .utf8),
                  let obj = try? JSONSerialization.jsonObject(with: lineData) as? [String: Any],
                  let fileName = obj["rawLyricFile"] as? String,
                  let metadata = obj["metadata"] as? [[Any]] else {
                return
            }
            var titles: [String] = []
            var artists: [String] = []
            for pair in metadata {
                guard pair.count >= 2, let key = pair[0] as? String, let values = pair[1] as? [String] else { continue }
                if key == "musicName" {
                    titles.append(contentsOf: values.map { Self.normalizeMatchKeyStatic($0) })
                } else if key == "artists" {
                    artists.append(contentsOf: values.map { Self.normalizeMatchKeyStatic($0) })
                }
            }
            if !titles.isEmpty {
                parsed.append(AMLLIndexEntry(fileName: fileName, normalizedTitles: titles, normalizedArtists: artists))
            }
        }
        self.amllIndex = parsed
        return parsed
    }

    private func parseTTML(_ xml: String) -> [LyricLine] {
        guard let pRegex = try? NSRegularExpression(
            pattern: #"<p\b([^>]*)>([\s\S]*?)</p>"#,
            options: [.caseInsensitive]
        ) else { return [] }

        let ns = xml as NSString
        let matches = pRegex.matches(in: xml, range: NSRange(location: 0, length: ns.length))
        var lines: [LyricLine] = []

        for match in matches {
            let attrs = ns.substring(with: match.range(at: 1))
            let inner = ns.substring(with: match.range(at: 2))
            guard let beginStr = extractAttribute("begin", from: attrs),
                  let time = parseTTMLTime(beginStr) else { continue }

            var translation: String?
            var mainInner = inner
            if let transRegex = try? NSRegularExpression(
                pattern: #"<span\b[^>]*ttm:role="x-translation"[^>]*>([\s\S]*?)</span>"#,
                options: [.caseInsensitive]
            ) {
                let innerNS = mainInner as NSString
                let tMatches = transRegex.matches(in: mainInner, range: NSRange(location: 0, length: innerNS.length))
                if let firstT = tMatches.first {
                    let rawT = stripXMLTags(innerNS.substring(with: firstT.range(at: 1)))
                    let cleanedT = normalizeNFKC(rawT)
                    if !cleanedT.isEmpty {
                        translation = cleanedT
                    }
                    mainInner = transRegex.stringByReplacingMatches(
                        in: mainInner,
                        range: NSRange(location: 0, length: innerNS.length),
                        withTemplate: ""
                    )
                }
            }

            // Strip romanization spans from main text
            if let romaRegex = try? NSRegularExpression(
                pattern: #"<span\b[^>]*ttm:role="x-roman"[^>]*>[\s\S]*?</span>"#,
                options: [.caseInsensitive]
            ) {
                let nsMain = mainInner as NSString
                mainInner = romaRegex.stringByReplacingMatches(
                    in: mainInner,
                    range: NSRange(location: 0, length: nsMain.length),
                    withTemplate: ""
                )
            }

            let text = normalizeNFKC(stripXMLTags(mainInner))
            if !text.isEmpty {
                lines.append(LyricLine(time: time, text: text, translation: translation))
            }
        }
        return lines.sorted { $0.time < $1.time }
    }

    private func extractAttribute(_ name: String, from attrs: String) -> String? {
        guard let regex = try? NSRegularExpression(pattern: #"\b\#(name)="([^"]+)""#) else { return nil }
        let ns = attrs as NSString
        guard let match = regex.firstMatch(in: attrs, range: NSRange(location: 0, length: ns.length)) else { return nil }
        return ns.substring(with: match.range(at: 1))
    }

    private func parseTTMLTime(_ raw: String) -> TimeInterval? {
        let trimmed = raw.trimmingCharacters(in: .whitespacesAndNewlines)
        if trimmed.hasSuffix("s") {
            return Double(trimmed.dropLast())
        }
        let parts = trimmed.split(separator: ":")
        if parts.count == 3, let h = Double(parts[0]), let m = Double(parts[1]), let s = Double(parts[2]) {
            return h * 3600 + m * 60 + s
        } else if parts.count == 2, let m = Double(parts[0]), let s = Double(parts[1]) {
            return m * 60 + s
        } else if parts.count == 1, let s = Double(parts[0]) {
            return s
        }
        return nil
    }

    private func stripXMLTags(_ raw: String) -> String {
        let withoutTags = raw.replacingOccurrences(of: #"<[^>]+>"#, with: "", options: .regularExpression)
        return withoutTags
            .replacingOccurrences(of: "&amp;", with: "&")
            .replacingOccurrences(of: "&lt;", with: "<")
            .replacingOccurrences(of: "&gt;", with: ">")
            .replacingOccurrences(of: "&quot;", with: "\"")
            .replacingOccurrences(of: "&#39;", with: "'")
            .replacingOccurrences(of: "&apos;", with: "'")
    }

    // MARK: - LRCLIB

    private func fetchFromLRCLIB(track: Track) async -> LyricsData? {
        let title = cleanTitleForSearch(track.title)
        let artist = primaryArtist(track.artist)
        guard !title.isEmpty else { return nil }

        var components = URLComponents(string: "https://lrclib.net/api/search")
        components?.queryItems = [
            URLQueryItem(name: "track_name", value: title),
            URLQueryItem(name: "artist_name", value: artist)
        ]
        guard let url = components?.url else { return nil }

        var request = URLRequest(url: url)
        request.setValue("YTMobileNext-iOS/1.1.7", forHTTPHeaderField: "User-Agent")

        guard let (data, resp) = try? await session.data(for: request),
              let http = resp as? HTTPURLResponse,
              (200...299).contains(http.statusCode),
              let array = try? JSONSerialization.jsonObject(with: data) as? [[String: Any]],
              !array.isEmpty else {
            return nil
        }

        let best = array.first(where: { ($0["syncedLyrics"] as? String)?.isEmpty == false }) ?? array.first
        guard let best else { return nil }

        if let synced = best["syncedLyrics"] as? String, !synced.isEmpty {
            let lines = parseLRC(synced)
            if !lines.isEmpty {
                return LyricsData(
                    trackId: track.id,
                    lines: lines,
                    isSynced: true,
                    source: "LRCLIB",
                    plainText: best["plainLyrics"] as? String
                )
            }
        }
        if let plain = best["plainLyrics"] as? String, !plain.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
            let lines = plain.components(separatedBy: .newlines)
                .map { normalizeNFKC($0) }
                .filter { !$0.isEmpty }
                .enumerated()
                .map { idx, text in LyricLine(id: "plain_\(idx)", time: 0, text: text) }
            if !lines.isEmpty {
                return LyricsData(
                    trackId: track.id,
                    lines: lines,
                    isSynced: false,
                    source: "LRCLIB",
                    plainText: plain
                )
            }
        }
        return nil
    }

    // MARK: - NetEase Cloud Music

    private func fetchFromNetEase(track: Track) async -> LyricsData? {
        let query = "\(cleanTitleForSearch(track.title)) \(primaryArtist(track.artist))".trimmingCharacters(in: .whitespacesAndNewlines)
        guard !query.isEmpty else { return nil }

        var searchComp = URLComponents(string: "https://music.163.com/api/search/get/web")
        searchComp?.queryItems = [
            URLQueryItem(name: "s", value: query),
            URLQueryItem(name: "type", value: "1"),
            URLQueryItem(name: "limit", value: "5")
        ]
        guard let searchURL = searchComp?.url else { return nil }

        var req = URLRequest(url: searchURL)
        req.setValue("https://music.163.com/", forHTTPHeaderField: "Referer")
        req.setValue("Mozilla/5.0", forHTTPHeaderField: "User-Agent")

        guard let (searchData, searchResp) = try? await session.data(for: req),
              let searchHTTP = searchResp as? HTTPURLResponse,
              (200...299).contains(searchHTTP.statusCode),
              let searchJSON = try? JSONSerialization.jsonObject(with: searchData) as? [String: Any],
              let result = searchJSON["result"] as? [String: Any],
              let songs = result["songs"] as? [[String: Any]],
              let firstSong = songs.first,
              let songId = firstSong["id"] as? Int else {
            return nil
        }

        guard let lyricURL = URL(string: "https://music.163.com/api/song/lyric?id=\(songId)&lv=1&tv=1") else {
            return nil
        }
        var lyricReq = URLRequest(url: lyricURL)
        lyricReq.setValue("https://music.163.com/", forHTTPHeaderField: "Referer")
        lyricReq.setValue("Mozilla/5.0", forHTTPHeaderField: "User-Agent")

        guard let (lyricData, lyricResp) = try? await session.data(for: lyricReq),
              let lyricHTTP = lyricResp as? HTTPURLResponse,
              (200...299).contains(lyricHTTP.statusCode),
              let lyricJSON = try? JSONSerialization.jsonObject(with: lyricData) as? [String: Any] else {
            return nil
        }

        let mainLRC = (lyricJSON["lrc"] as? [String: Any])?["lyric"] as? String ?? ""
        let transLRC = (lyricJSON["tlyric"] as? [String: Any])?["lyric"] as? String ?? ""
        guard !mainLRC.isEmpty else { return nil }

        let mainLines = parseLRC(mainLRC)
        guard !mainLines.isEmpty else { return nil }
        let transLines = parseLRC(transLRC)

        let merged = mergeTranslations(main: mainLines, translations: transLines)
        return LyricsData(
            trackId: track.id,
            lines: merged,
            isSynced: true,
            source: "NetEase",
            plainText: merged.map(\.text).joined(separator: "\n")
        )
    }

    // MARK: - LRC Parsing

    private func parseLRC(_ raw: String) -> [LyricLine] {
        guard let regex = try? NSRegularExpression(pattern: #"\[(\d{1,3}):(\d{2})(?:\.(\d{1,3}))?\]"#) else {
            return []
        }
        var output: [LyricLine] = []
        raw.enumerateLines { line, _ in
            let ns = line as NSString
            let matches = regex.matches(in: line, range: NSRange(location: 0, length: ns.length))
            guard !matches.isEmpty else { return }
            let textPart = regex.stringByReplacingMatches(
                in: line,
                range: NSRange(location: 0, length: ns.length),
                withTemplate: ""
            )
            let cleaned = self.normalizeNFKC(textPart)
            guard !cleaned.isEmpty else { return }

            for match in matches {
                let minStr = ns.substring(with: match.range(at: 1))
                let secStr = ns.substring(with: match.range(at: 2))
                let fracStr = match.range(at: 3).location != NSNotFound ? ns.substring(with: match.range(at: 3)) : "0"
                guard let m = Double(minStr), let s = Double(secStr) else { continue }
                let frac: Double
                if fracStr.count == 1 {
                    frac = (Double(fracStr) ?? 0) / 10.0
                } else if fracStr.count == 2 {
                    frac = (Double(fracStr) ?? 0) / 100.0
                } else {
                    frac = (Double(fracStr) ?? 0) / 1000.0
                }
                let time = m * 60 + s + frac
                output.append(LyricLine(time: time, text: cleaned))
            }
        }
        return output.sorted { $0.time < $1.time }
    }

    private func mergeTranslations(main: [LyricLine], translations: [LyricLine]) -> [LyricLine] {
        guard !translations.isEmpty else { return main }
        return main.map { line in
            let matched = translations.min(by: { abs($0.time - line.time) < abs($1.time - line.time) })
            if let matched, abs(matched.time - line.time) <= 0.8 {
                return LyricLine(
                    id: line.id,
                    time: line.time,
                    text: line.text,
                    translation: matched.text,
                    isInterlude: line.isInterlude
                )
            }
            return line
        }
    }

    // MARK: - Post-Processing: NFKC, Credit Stripping, Translation Fallback, Interludes

    private func postProcessLyrics(_ data: LyricsData) async -> LyricsData {
        // 1. NFKC normalization & credit-header stripping
        var lines: [LyricLine] = data.lines.enumerated().compactMap { idx, line in
            let normText = normalizeNFKC(line.text)
            guard !normText.isEmpty else { return nil }
            if idx < 8 && isCreditHeaderLine(normText) {
                return nil
            }
            let normTrans = line.translation.map { normalizeNFKC($0) }.flatMap { $0.isEmpty ? nil : $0 }
            return LyricLine(
                id: line.id,
                time: line.time,
                text: normText,
                translation: normTrans,
                isInterlude: line.isInterlude
            )
        }

        // 2. Bing/Edge batch translation fallback if synced & missing translation & mostly non-Chinese
        let hasTranslation = lines.contains { ($0.translation?.isEmpty == false) }
        if !hasTranslation && !lines.isEmpty && shouldAutoTranslate(lines) {
            let translated = await batchTranslateToChinese(lines.map(\.text))
            if translated.count == lines.count {
                lines = zip(lines, translated).map { line, trans in
                    let normTrans = normalizeNFKC(trans)
                    let finalTrans = (normTrans.isEmpty || normTrans == line.text) ? nil : normTrans
                    return LyricLine(
                        id: line.id,
                        time: line.time,
                        text: line.text,
                        translation: finalTrans,
                        isInterlude: line.isInterlude
                    )
                }
            }
        }

        // 3. Interlude synthesis (intro >= 8s, mid-song >= 14s)
        if data.isSynced && !lines.isEmpty {
            lines = synthesizeInterludes(lines)
        }

        return LyricsData(
            trackId: data.trackId,
            lines: lines,
            isSynced: data.isSynced,
            source: data.source,
            plainText: data.plainText
        )
    }

    private func synthesizeInterludes(_ lines: [LyricLine]) -> [LyricLine] {
        var result: [LyricLine] = []
        if let first = lines.first, first.time >= 8.0 {
            result.append(LyricLine(id: "interlude_intro", time: 0.0, text: "♪ ♪ ♪", isInterlude: true))
        }
        for i in 0..<lines.count {
            let current = lines[i]
            result.append(current)
            if i + 1 < lines.count {
                let next = lines[i + 1]
                let gap = next.time - current.time
                if gap >= 14.0 {
                    let interludeTime = current.time + min(3.0, gap * 0.25)
                    result.append(LyricLine(
                        id: "interlude_\(i)",
                        time: interludeTime,
                        text: "♪ ♪ ♪",
                        isInterlude: true
                    ))
                }
            }
        }
        return result
    }

    private func isCreditHeaderLine(_ text: String) -> Bool {
        let lower = text.lowercased()
        let patterns = [
            #"^(?:作词|作詞|作曲|编曲|編曲|制作人|製作人|混音|母带|母帶|监制|監製|录音|錄音|出品|发行|發行|词|詞|曲|演唱|歌手)\s*[:：/]"#,
            #"^(?:lyrics|music|composed|arranged|produced|mixed|mastered|written)\s*(?:by)?\s*[:：]"#
        ]
        for pattern in patterns {
            if lower.range(of: pattern, options: .regularExpression) != nil {
                return true
            }
        }
        return false
    }

    private func shouldAutoTranslate(_ lines: [LyricLine]) -> Bool {
        let sample = lines.prefix(12).map(\.text).joined()
        guard !sample.isEmpty else { return false }
        var cjkCount = 0
        var totalLetters = 0
        for scalar in sample.unicodeScalars {
            if CharacterSet.letters.contains(scalar) {
                totalLetters += 1
                if (0x4E00...0x9FFF).contains(scalar.value) {
                    cjkCount += 1
                }
            }
        }
        guard totalLetters > 0 else { return false }
        let cjkRatio = Double(cjkCount) / Double(totalLetters)
        // Skip if already predominantly Chinese (and no Japanese Kana)
        let hasKana = sample.unicodeScalars.contains { (0x3040...0x30FF).contains($0.value) }
        return hasKana || cjkRatio < 0.35
    }

    // MARK: - Bing / Edge Batch Translation

    private func fetchEdgeAuthToken() async -> String? {
        if let cached = edgeToken, Date() < cached.expiresAt {
            return cached.token
        }
        guard let url = URL(string: "https://edge.microsoft.com/translate/auth") else { return nil }
        var req = URLRequest(url: url)
        req.setValue("Mozilla/5.0", forHTTPHeaderField: "User-Agent")
        guard let (data, resp) = try? await session.data(for: req),
              let http = resp as? HTTPURLResponse,
              (200...299).contains(http.statusCode),
              let token = String(data: data, encoding: .utf8)?.trimmingCharacters(in: .whitespacesAndNewlines),
              !token.isEmpty else {
            return nil
        }
        edgeToken = (token, Date().addingTimeInterval(8 * 60))
        return token
    }

    private func batchTranslateToChinese(_ texts: [String]) async -> [String] {
        guard let token = await fetchEdgeAuthToken() else { return [] }
        guard let url = URL(string: "https://api-edge.cognitive.microsofttranslator.com/translate?from=&to=zh-Hans&api-version=3.0") else {
            return []
        }
        var results: [String] = []
        let chunkSize = 40
        var index = 0
        while index < texts.count {
            let end = min(index + chunkSize, texts.count)
            let chunk = Array(texts[index..<end])
            let body = chunk.map { ["Text": $0] }
            guard let bodyData = try? JSONSerialization.data(withJSONObject: body) else { return [] }

            var req = URLRequest(url: url)
            req.httpMethod = "POST"
            req.setValue("Bearer \(token)", forHTTPHeaderField: "Authorization")
            req.setValue("application/json", forHTTPHeaderField: "Content-Type")
            req.httpBody = bodyData

            guard let (data, resp) = try? await session.data(for: req),
                  let http = resp as? HTTPURLResponse,
                  (200...299).contains(http.statusCode),
                  let array = try? JSONSerialization.jsonObject(with: data) as? [[String: Any]] else {
                return []
            }
            for item in array {
                let translations = item["translations"] as? [[String: Any]]
                let text = (translations?.first?["text"] as? String) ?? ""
                results.append(text)
            }
            index = end
        }
        return results
    }

    // MARK: - String Normalization Helpers

    private nonisolated func normalizeNFKC(_ input: String) -> String {
        input.precomposedStringWithCompatibilityMapping
            .trimmingCharacters(in: .whitespacesAndNewlines)
    }

    private func cleanTitleForSearch(_ title: String) -> String {
        let nfkc = normalizeNFKC(title)
        let stripped = nfkc.replacingOccurrences(
            of: #"\s*[\(\[（【](?:official|mv|music video|lyric|audio|live|hd|4k|feat\.|ft\.)[^)\]\）】]*[\)\]）】]"#,
            with: "",
            options: [.regularExpression, .caseInsensitive]
        )
        return stripped.trimmingCharacters(in: .whitespacesAndNewlines)
    }

    private func primaryArtist(_ artist: String) -> String {
        let parts = artist.components(separatedBy: CharacterSet(charactersIn: "•·,&、"))
        return normalizeNFKC(parts.first ?? artist)
    }

    private func normalizeMatchKey(_ input: String) -> String {
        Self.normalizeMatchKeyStatic(input)
    }

    private static func normalizeMatchKeyStatic(_ input: String) -> String {
        let nfkc = input.precomposedStringWithCompatibilityMapping.lowercased()
        let allowed = nfkc.unicodeScalars.filter { CharacterSet.alphanumerics.contains($0) }
        return String(String.UnicodeScalarView(allowed))
    }
}
