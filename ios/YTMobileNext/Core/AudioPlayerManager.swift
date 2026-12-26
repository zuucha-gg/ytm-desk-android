import AVFoundation
import Combine
import Foundation
import MediaPlayer
import UIKit

@MainActor
public final class AudioPlayerManager: ObservableObject {
    @Published public private(set) var isPlaying: Bool = false
    @Published public private(set) var isBuffering: Bool = false
    @Published public private(set) var position: TimeInterval = 0
    @Published public private(set) var duration: TimeInterval = 0
    @Published public private(set) var currentTrack: Track?
    @Published public private(set) var lastError: String?

    public var onTrackEnded: (@MainActor () -> Void)?
    public var onRemoteNext: (@MainActor () -> Void)?
    public var onRemotePrevious: (@MainActor () -> Void)?
    public var onRemoteTogglePlayPause: (@MainActor () -> Void)?
    public var onStreamFailure: (@MainActor (Track, String) -> Void)?

    private let player: AVPlayer = {
        let p = AVPlayer()
        p.automaticallyWaitsToMinimizeStalling = true
        return p
    }()

    private var timeObserver: Any?
    private var endObserver: NSObjectProtocol?
    private var interruptionObserver: NSObjectProtocol?
    private var routeChangeObserver: NSObjectProtocol?
    private var itemStatusObservation: NSKeyValueObservation?
    private var timeControlObservation: NSKeyValueObservation?

    private var loadTask: Task<Void, Never>?
    private var artworkTask: Task<Void, Never>?
    private var cachedArtworkTrackId: String?
    private var cachedArtworkImage: UIImage?

    public init() {
        configureAudioSession()
        setupPlayerObservers()
        setupRemoteCommands()
    }

    // MARK: - Playback Controls

    public func loadAndPlay(
        track: Track,
        localFileURL: URL?,
        localCoverURL: URL?,
        isOffline: Bool,
        lowBitrate: Bool,
        client: YTMClient,
        onNetworkMetrics: (@MainActor (TimeInterval, Bool) -> Void)? = nil
    ) {
        loadTask?.cancel()
        currentTrack = track
        position = 0
        duration = track.durationSeconds ?? 0
        lastError = nil
        isBuffering = true
        updateNowPlayingInfo(track: track, artworkImage: loadLocalArtwork(url: localCoverURL))
        fetchArtworkIfNeeded(track: track, localCoverURL: localCoverURL)

        if let localFileURL {
            let item = AVPlayerItem(url: localFileURL)
            attachAndPlay(item: item, track: track)
            return
        }

        if isOffline {
            isBuffering = false
            isPlaying = false
            let msg = "离线模式：该曲目未下载"
            lastError = msg
            onStreamFailure?(track, msg)
            return
        }

        loadTask = Task { @MainActor [weak self] in
            guard let self else { return }
            let started = Date()
            do {
                let stream = try await client.resolveAudioStream(videoId: track.id, lowBitrate: lowBitrate)
                guard !Task.isCancelled else { return }
                let elapsed = Date().timeIntervalSince(started)
                onNetworkMetrics?(elapsed, true)

                let asset: AVURLAsset
                if stream.headers.isEmpty {
                    asset = AVURLAsset(url: stream.url)
                } else {
                    asset = AVURLAsset(
                        url: stream.url,
                        options: ["AVURLAssetHTTPHeaderFieldsKey": stream.headers]
                    )
                }
                let item = AVPlayerItem(asset: asset)
                self.attachAndPlay(item: item, track: track)
            } catch {
                guard !Task.isCancelled else { return }
                let elapsed = Date().timeIntervalSince(started)
                onNetworkMetrics?(elapsed, false)
                self.isBuffering = false
                self.isPlaying = false
                let msg = error.localizedDescription
                self.lastError = msg
                self.onStreamFailure?(track, msg)
            }
        }
    }

    public func play() {
        activateAudioSession()
        player.play()
        isPlaying = true
        updateNowPlayingPlaybackState()
    }

    public func pause() {
        player.pause()
        isPlaying = false
        updateNowPlayingPlaybackState()
    }

    public func togglePlayPause() {
        if isPlaying {
            pause()
        } else {
            play()
        }
    }

    public func seek(to seconds: TimeInterval) {
        let clamped = max(0, duration > 0 ? min(seconds, duration) : seconds)
        let target = CMTime(seconds: clamped, preferredTimescale: 600)
        position = clamped
        player.seek(to: target, toleranceBefore: .zero, toleranceAfter: .zero) { [weak self] _ in
            Task { @MainActor [weak self] in
                self?.updateNowPlayingPlaybackState()
            }
        }
    }

    public func stop() {
        loadTask?.cancel()
        artworkTask?.cancel()
        player.pause()
        player.replaceCurrentItem(with: nil)
        itemStatusObservation = nil
        isPlaying = false
        isBuffering = false
        position = 0
        duration = 0
        currentTrack = nil
        MPNowPlayingInfoCenter.default().nowPlayingInfo = nil
    }

    // MARK: - Internal Player Attachment

    private func attachAndPlay(item: AVPlayerItem, track: Track) {
        activateAudioSession()
        itemStatusObservation?.invalidate()
        itemStatusObservation = item.observe(\.status, options: [.new]) { [weak self] observedItem, _ in
            let status = observedItem.status
            let errorMessage = observedItem.error?.localizedDescription
            let itemDuration = observedItem.duration
            Task { @MainActor [weak self] in
                guard let self else { return }
                switch status {
                case .readyToPlay:
                    self.isBuffering = false
                    if itemDuration.isNumeric && !itemDuration.isIndefinite {
                        let secs = CMTimeGetSeconds(itemDuration)
                        if secs.isFinite && secs > 0 {
                            self.duration = secs
                        }
                    }
                    self.updateNowPlayingPlaybackState()
                case .failed:
                    self.isBuffering = false
                    self.isPlaying = false
                    let msg = errorMessage ?? "音频播放失败"
                    self.lastError = msg
                    if self.currentTrack?.id == track.id {
                        self.onStreamFailure?(track, msg)
                    }
                case .unknown:
                    break
                @unknown default:
                    break
                }
            }
        }

        if let endObserver {
            NotificationCenter.default.removeObserver(endObserver)
        }
        endObserver = NotificationCenter.default.addObserver(
            forName: .AVPlayerItemDidPlayToEndTime,
            object: item,
            queue: .main
        ) { [weak self] _ in
            Task { @MainActor [weak self] in
                guard let self else { return }
                self.isPlaying = false
                self.onTrackEnded?()
            }
        }

        player.replaceCurrentItem(with: item)
        player.play()
        isPlaying = true
        updateNowPlayingPlaybackState()
    }

    // MARK: - Audio Session & Observers

    private func configureAudioSession() {
        let session = AVAudioSession.sharedInstance()
        try? session.setCategory(.playback, mode: .default, options: [])
    }

    private func activateAudioSession() {
        let session = AVAudioSession.sharedInstance()
        try? session.setCategory(.playback, mode: .default, options: [])
        try? session.setActive(true)
    }

    private func setupPlayerObservers() {
        let interval = CMTime(seconds: 0.25, preferredTimescale: 600)
        timeObserver = player.addPeriodicTimeObserver(forInterval: interval, queue: .main) { [weak self] time in
            let secs = CMTimeGetSeconds(time)
            Task { @MainActor [weak self] in
                guard let self else { return }
                if secs.isFinite && secs >= 0 {
                    self.position = secs
                }
                if let currentItem = self.player.currentItem {
                    let dur = CMTimeGetSeconds(currentItem.duration)
                    if dur.isFinite && dur > 0 {
                        self.duration = dur
                    }
                }
            }
        }

        timeControlObservation = player.observe(\.timeControlStatus, options: [.new]) { [weak self] observed, _ in
            let status = observed.timeControlStatus
            Task { @MainActor [weak self] in
                guard let self else { return }
                switch status {
                case .playing:
                    self.isPlaying = true
                    self.isBuffering = false
                case .waitingToPlayAtSpecifiedRate:
                    self.isBuffering = true
                case .paused:
                    self.isPlaying = false
                    self.isBuffering = false
                @unknown default:
                    break
                }
                self.updateNowPlayingPlaybackState()
            }
        }

        interruptionObserver = NotificationCenter.default.addObserver(
            forName: AVAudioSession.interruptionNotification,
            object: AVAudioSession.sharedInstance(),
            queue: .main
        ) { [weak self] notification in
            let typeRaw = notification.userInfo?[AVAudioSessionInterruptionTypeKey] as? UInt
            let optionsRaw = notification.userInfo?[AVAudioSessionInterruptionOptionKey] as? UInt
            Task { @MainActor [weak self] in
                guard let self, let typeRaw, let type = AVAudioSession.InterruptionType(rawValue: typeRaw) else { return }
                switch type {
                case .began:
                    self.pause()
                case .ended:
                    if let optionsRaw {
                        let options = AVAudioSession.InterruptionOptions(rawValue: optionsRaw)
                        if options.contains(.shouldResume) {
                            self.play()
                        }
                    }
                @unknown default:
                    break
                }
            }
        }

        routeChangeObserver = NotificationCenter.default.addObserver(
            forName: AVAudioSession.routeChangeNotification,
            object: AVAudioSession.sharedInstance(),
            queue: .main
        ) { [weak self] notification in
            let reasonRaw = notification.userInfo?[AVAudioSessionRouteChangeReasonKey] as? UInt
            Task { @MainActor [weak self] in
                guard let self, let reasonRaw,
                      let reason = AVAudioSession.RouteChangeReason(rawValue: reasonRaw),
                      reason == .oldDeviceUnavailable else { return }
                self.pause()
            }
        }
    }

    // MARK: - MPRemoteCommandCenter & MPNowPlayingInfoCenter

    private func setupRemoteCommands() {
        let center = MPRemoteCommandCenter.shared()

        center.playCommand.isEnabled = true
        center.playCommand.addTarget { [weak self] _ in
            Task { @MainActor [weak self] in
                self?.play()
            }
            return .success
        }

        center.pauseCommand.isEnabled = true
        center.pauseCommand.addTarget { [weak self] _ in
            Task { @MainActor [weak self] in
                self?.pause()
            }
            return .success
        }

        center.togglePlayPauseCommand.isEnabled = true
        center.togglePlayPauseCommand.addTarget { [weak self] _ in
            Task { @MainActor [weak self] in
                guard let self else { return }
                if let handler = self.onRemoteTogglePlayPause {
                    handler()
                } else {
                    self.togglePlayPause()
                }
            }
            return .success
        }

        center.nextTrackCommand.isEnabled = true
        center.nextTrackCommand.addTarget { [weak self] _ in
            Task { @MainActor [weak self] in
                self?.onRemoteNext?()
            }
            return .success
        }

        center.previousTrackCommand.isEnabled = true
        center.previousTrackCommand.addTarget { [weak self] _ in
            Task { @MainActor [weak self] in
                self?.onRemotePrevious?()
            }
            return .success
        }

        center.changePlaybackPositionCommand.isEnabled = true
        center.changePlaybackPositionCommand.addTarget { [weak self] event in
            guard let posEvent = event as? MPChangePlaybackPositionCommandEvent else {
                return .commandFailed
            }
            let targetTime = posEvent.positionTime
            Task { @MainActor [weak self] in
                self?.seek(to: targetTime)
            }
            return .success
        }
    }

    private func updateNowPlayingInfo(track: Track, artworkImage: UIImage?) {
        var info = MPNowPlayingInfoCenter.default().nowPlayingInfo ?? [:]
        info[MPMediaItemPropertyTitle] = track.title
        info[MPMediaItemPropertyArtist] = track.displayArtist
        info[MPMediaItemPropertyPlaybackDuration] = duration > 0 ? duration : (track.durationSeconds ?? 0)
        info[MPNowPlayingInfoPropertyElapsedPlaybackTime] = position
        info[MPNowPlayingInfoPropertyPlaybackRate] = isPlaying ? 1.0 : 0.0
        if let artworkImage {
            let artwork = MPMediaItemArtwork(boundsSize: artworkImage.size) { _ in artworkImage }
            info[MPMediaItemPropertyArtwork] = artwork
        }
        MPNowPlayingInfoCenter.default().nowPlayingInfo = info
    }

    private func updateNowPlayingPlaybackState() {
        guard let track = currentTrack else { return }
        var info = MPNowPlayingInfoCenter.default().nowPlayingInfo ?? [:]
        info[MPMediaItemPropertyTitle] = track.title
        info[MPMediaItemPropertyArtist] = track.displayArtist
        info[MPMediaItemPropertyPlaybackDuration] = duration > 0 ? duration : (track.durationSeconds ?? 0)
        info[MPNowPlayingInfoPropertyElapsedPlaybackTime] = position
        info[MPNowPlayingInfoPropertyPlaybackRate] = isPlaying ? 1.0 : 0.0
        if cachedArtworkTrackId == track.id, let img = cachedArtworkImage {
            let artwork = MPMediaItemArtwork(boundsSize: img.size) { _ in img }
            info[MPMediaItemPropertyArtwork] = artwork
        }
        MPNowPlayingInfoCenter.default().nowPlayingInfo = info
    }

    private func loadLocalArtwork(url: URL?) -> UIImage? {
        guard let url, let data = try? Data(contentsOf: url) else { return nil }
        return UIImage(data: data)
    }

    private func fetchArtworkIfNeeded(track: Track, localCoverURL: URL?) {
        artworkTask?.cancel()
        if let local = loadLocalArtwork(url: localCoverURL) {
            cachedArtworkTrackId = track.id
            cachedArtworkImage = local
            updateNowPlayingInfo(track: track, artworkImage: local)
            return
        }
        guard let url = track.fallbackArtworkURL else { return }
        artworkTask = Task { @MainActor [weak self] in
            guard let self else { return }
            guard let (data, _) = try? await URLSession.shared.data(from: url),
                  !Task.isCancelled,
                  let image = UIImage(data: data),
                  self.currentTrack?.id == track.id else {
                return
            }
            self.cachedArtworkTrackId = track.id
            self.cachedArtworkImage = image
            self.updateNowPlayingInfo(track: track, artworkImage: image)
        }
    }
}
