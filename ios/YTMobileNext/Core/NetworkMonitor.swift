import Combine
import Foundation
import Network

@MainActor
public final class NetworkMonitor: ObservableObject {
    @Published public private(set) var isOnline: Bool = true
    @Published public private(set) var isConstrained: Bool = false
    @Published public private(set) var isExpensive: Bool = false
    @Published public private(set) var quality: NetworkQuality = .good

    private let monitor = NWPathMonitor()
    private let queue = DispatchQueue(label: "app.ytmdesk.ios.networkmonitor", qos: .utility)
    private var slowCooldownUntil: Date?
    private var consecutiveFailures: Int = 0
    private var cooldownTask: Task<Void, Never>?

    public init() {
        monitor.pathUpdateHandler = { [weak self] path in
            let online = path.status == .satisfied
            let constrained = path.isConstrained
            let expensive = path.isExpensive
            Task { @MainActor [weak self] in
                guard let self else { return }
                self.isOnline = online
                self.isConstrained = constrained
                self.isExpensive = expensive
                if online {
                    self.consecutiveFailures = 0
                }
                self.recomputeQuality()
            }
        }
        monitor.start(queue: queue)
    }

    public func reportSlowRequest(duration: TimeInterval) {
        if duration >= 6.0 {
            enterSlowCooldown(seconds: 45)
        }
    }

    public func reportNetworkFailure() {
        consecutiveFailures += 1
        if consecutiveFailures >= 2 {
            enterSlowCooldown(seconds: 60)
        }
    }

    public func reportNetworkSuccess(duration: TimeInterval = 0) {
        consecutiveFailures = 0
        if duration >= 6.0 {
            enterSlowCooldown(seconds: 45)
        } else if duration > 0 && duration < 2.0 {
            slowCooldownUntil = nil
            cooldownTask?.cancel()
            cooldownTask = nil
            recomputeQuality()
        }
    }

    private func enterSlowCooldown(seconds: TimeInterval) {
        let target = Date().addingTimeInterval(seconds)
        if let existing = slowCooldownUntil, existing > target {
            return
        }
        slowCooldownUntil = target
        recomputeQuality()

        cooldownTask?.cancel()
        cooldownTask = Task { @MainActor [weak self] in
            let ns = UInt64(max(1, seconds) * 1_000_000_000)
            try? await Task.sleep(nanoseconds: ns)
            guard let self, !Task.isCancelled else { return }
            if let until = self.slowCooldownUntil, Date() >= until {
                self.slowCooldownUntil = nil
            }
            self.recomputeQuality()
        }
    }

    private func recomputeQuality() {
        if !isOnline {
            quality = .offline
            return
        }
        let inCooldown = slowCooldownUntil.map { Date() < $0 } ?? false
        if isConstrained || inCooldown {
            quality = .poor
        } else {
            quality = .good
        }
    }
}
