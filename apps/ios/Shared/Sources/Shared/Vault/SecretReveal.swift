import FigLockFFI
import Foundation
import LocalAuthentication
import Observation

/// The check that stands between a stored secret and the screen: Face ID, falling back to the passcode.
public protocol Authenticating: Sendable {
    func authenticate(reason: String) async -> Bool
}

public struct DeviceAuthenticator: Authenticating {
    public init() {}

    public func authenticate(reason: String) async -> Bool {
        let context = LAContext()
        var error: NSError?
        guard context.canEvaluatePolicy(.deviceOwnerAuthentication, error: &error) else { return false }
        return (try? await context.evaluatePolicy(.deviceOwnerAuthentication, localizedReason: reason)) ?? false
    }
}

#if canImport(UIKit)
    /// Showing secrets of one item: masked by default, shown for 10 seconds when the person taps the eye, then masked
    /// again (`DESIGN.md` 8). The vault is already unlocked, so the eye asks for nothing (FIG-340); only a recorded,
    /// mirrored or externally displayed screen refuses it. Only this type asks the session for a secret value, and
    /// it forgets it when it re-masks.
    @MainActor
    @Observable
    public final class SecretReveal {
        public static let visibleFor: TimeInterval = 10

        public private(set) var shown: [String: String] = [:]
        public private(set) var failed: Set<String> = []
        /// Why a secret is not shown right now: the screen is recorded, mirrored or on an external display.
        public private(set) var blockedReason: String?

        private let session: VaultSession
        private let itemId: String
        private let screens: any ExposureProviding
        private let visibility: SecretVisibility
        private let sleep: @Sendable (TimeInterval) async -> Void
        private var timers: [String: Task<Void, Never>] = [:]

        public init(
            session: VaultSession, itemId: String,
            screens: any ExposureProviding = ScreenExposureMonitor.shared,
            visibility: SecretVisibility = SecretVisibility(),
            sleep: @escaping @Sendable (TimeInterval) async -> Void = { seconds in
                try? await Task.sleep(for: .seconds(seconds))
            }
        ) {
            self.session = session
            self.itemId = itemId
            self.screens = screens
            self.visibility = visibility
            self.sleep = sleep
            visibility.register(self) { [weak self] in self?.hideAll() }
        }

        public func isShown(_ field: String) -> Bool { shown[field] != nil }

        /// Show `field` unless the screen is shared. Returns whether it is shown now.
        @discardableResult
        public func show(_ field: String) -> Bool {
            failed.remove(field)
            // A recording, a mirror or a second display: nothing is shown.
            if let reason = screens.exposure.reason {
                blockedReason = reason
                return false
            }
            blockedReason = nil
            guard let value = try? session.revealField(itemId: itemId, field: field) else {
                failed.insert(field)
                return false
            }
            shown[field] = value
            visibility.didReveal(self)
            timers[field]?.cancel()
            let wait = sleep
            timers[field] = Task { [weak self] in
                await wait(Self.visibleFor)
                guard !Task.isCancelled else { return }
                self?.hide(field)
            }
            return true
        }

        public func hide(_ field: String) {
            timers[field]?.cancel()
            timers[field] = nil
            shown[field] = nil
        }

        public func hideAll() {
            for field in Array(shown.keys) { hide(field) }
        }

        /// The screen became exposed (or clear again): hide what is shown, and say why while it stays hidden.
        public func exposureChanged() {
            if let reason = screens.exposure.reason {
                hideAll()
                blockedReason = reason
            } else {
                blockedReason = nil
            }
        }

        /// The value for copying, read straight from the session without showing it. Copy needs no extra check: the
        /// vault is already unlocked, and the clipboard value is local-only and cleared after 30 seconds.
        public func valueForCopy(_ field: String) -> String? {
            try? session.revealField(itemId: itemId, field: field)
        }
    }
#endif
