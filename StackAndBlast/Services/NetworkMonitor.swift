import Foundation
import Network
import Observation

/// Watches the internet connection. The game is paid for by ads, so it's only playable online.
@Observable
final class NetworkMonitor {

    static let shared = NetworkMonitor()

    /// No connection for a couple of seconds. (Switching between Wi-Fi and mobile data drops
    /// it for a moment, which must not interrupt a game.)
    private(set) var isOffline = false

    private static let gracePeriod: TimeInterval = 2

    private let monitor = NWPathMonitor()
    @ObservationIgnored private var pendingOffline: DispatchWorkItem?

    private init() {
        monitor.pathUpdateHandler = { [weak self] path in
            self?.update(isConnected: path.status == .satisfied)
        }
        monitor.start(queue: .main)
    }

    private func update(isConnected: Bool) {
        pendingOffline?.cancel()
        guard !isConnected else {
            isOffline = false
            return
        }
        let work = DispatchWorkItem { [weak self] in self?.isOffline = true }
        pendingOffline = work
        DispatchQueue.main.asyncAfter(deadline: .now() + Self.gracePeriod, execute: work)
    }
}
