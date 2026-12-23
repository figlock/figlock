#if canImport(UIKit)
    import Foundation
    import UIKit

    /// Which revealed secret is on screen, across every window (ADR-0048 decision 4). A secret shown in one window hides
    /// when another is shown and when another window takes focus, so a second window never has a secret waiting in it
    /// that nobody is looking at. The app passes `SecretVisibility.shared` to every holder; a holder built without one (a
    /// test) gets a private one and sees nobody else's secrets.
    @MainActor
    public final class SecretVisibility {
        public static let shared = SecretVisibility()

        private struct Entry {
            weak var owner: AnyObject?
            let hide: () -> Void
        }

        private var entries: [Entry] = []
        private var keyScene: String?
        private nonisolated(unsafe) var observer: (any NSObjectProtocol)?

        public init(center: NotificationCenter = .default) {
            let name = UIWindow.didBecomeKeyNotification
            observer = center.addObserver(forName: name, object: nil, queue: .main) { [weak self] note in
                let scene = (note.object as? UIWindow)?.windowScene?.session.persistentIdentifier
                MainActor.assumeIsolated { self?.sceneBecameKey(scene) }
            }
        }

        deinit {
            if let observer { NotificationCenter.default.removeObserver(observer) }
        }

        /// A holder of a revealed secret says how to hide it.
        public func register(_ owner: AnyObject, hide: @escaping () -> Void) {
            entries.removeAll { $0.owner == nil || $0.owner === owner }
            entries.append(Entry(owner: owner, hide: hide))
        }

        public func unregister(_ owner: AnyObject) {
            entries.removeAll { $0.owner == nil || $0.owner === owner }
        }

        /// `owner` just showed a secret: every other holder hides its own.
        public func didReveal(_ owner: AnyObject) {
            for entry in entries where entry.owner !== owner { entry.hide() }
        }

        public func hideAll() {
            for entry in entries { entry.hide() }
        }

        /// A window of the scene `id` became the key window. Moving to a different scene hides every secret; the same
        /// scene taking key again (a sheet closing, the Face ID prompt going away) does not.
        public func sceneBecameKey(_ id: String?) {
            defer { keyScene = id }
            guard let id, let previous = keyScene, previous != id else { return }
            hideAll()
        }
    }
#endif
