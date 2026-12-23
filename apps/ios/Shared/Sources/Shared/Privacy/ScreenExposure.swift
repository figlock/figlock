#if canImport(UIKit)
    import Foundation
    import Observation
    import UIKit

    /// Whether what is on screen can leave the device by way of a screen: a recording, a mirror or AirPlay (captured),
    /// or an external display (ADR-0048 decision 5, FIG-270). While it is, revealed secrets and the Secret Key stay masked.
    public enum ScreenExposure: Equatable, Sendable {
        case clear
        /// The screen is being recorded, mirrored or AirPlayed.
        case captured
        /// A second display is attached.
        case externalDisplay

        public static func from(isCaptured: Bool, hasExternalDisplay: Bool) -> ScreenExposure {
            if isCaptured { return .captured }
            return hasExternalDisplay ? .externalDisplay : .clear
        }

        public var isExposed: Bool { self != .clear }

        /// The one line the screen shows in place of a secret.
        public var reason: String? {
            switch self {
            case .clear: nil
            case .captured: "Hidden while your screen is being recorded or shared."
            case .externalDisplay: "Hidden while an external display is connected."
            }
        }
    }

    /// Anything that can say whether the screen is exposed, so a test can play a recording or a second display.
    @MainActor
    public protocol ExposureProviding: AnyObject {
        var exposure: ScreenExposure { get }
    }

    /// The screens as the system reports them. The reads are in one place so the rest of the code and the tests never
    /// touch UIKit's screen API.
    @MainActor
    public protocol ScreenSource {
        var isCaptured: Bool { get }
        var hasExternalDisplay: Bool { get }
    }

    /// The default source before the app installs the system's: nothing is exposed. Tests and the AutoFill extension
    /// (which has no windows of its own to protect and cannot read the app's scenes) use it.
    @MainActor
    public struct NoScreens: ScreenSource {
        public init() {}
        public var isCaptured: Bool { false }
        public var hasExternalDisplay: Bool { false }
    }

    /// The exposure of the whole app, for the places that hide a secret. One answer for every window: a recording or a
    /// second display hides secrets in all of them, whichever window it shows.
    @MainActor
    @Observable
    public final class ScreenExposureMonitor: ExposureProviding {
        public static let shared = ScreenExposureMonitor()

        public private(set) var exposure: ScreenExposure

        @ObservationIgnored private var source: any ScreenSource
        @ObservationIgnored private nonisolated(unsafe) var observers: [any NSObjectProtocol] = []

        public init(source: any ScreenSource = NoScreens(), center: NotificationCenter = .default) {
            self.source = source
            exposure = ScreenExposure.from(isCaptured: source.isCaptured, hasExternalDisplay: source.hasExternalDisplay)
            let names: [Notification.Name] = [
                UIScreen.capturedDidChangeNotification, UIScene.willConnectNotification,
                UIScene.didDisconnectNotification, UIScene.didActivateNotification,
            ]
            for name in names {
                observers.append(
                    center.addObserver(forName: name, object: nil, queue: .main) { [weak self] _ in
                        MainActor.assumeIsolated { self?.refresh() }
                    })
            }
        }

        deinit {
            for observer in observers { NotificationCenter.default.removeObserver(observer) }
        }

        /// The app gives the monitor the system's screens at launch (`UIApplication` is not available to the extension, so
        /// this package cannot read it itself).
        public func install(source: any ScreenSource) {
            self.source = source
            refresh()
        }

        /// Read the screens again. Called on every change the system announces, and by a window whose own capture state
        /// changed.
        public func refresh() {
            let now = ScreenExposure.from(isCaptured: source.isCaptured, hasExternalDisplay: source.hasExternalDisplay)
            if now != exposure { exposure = now }
        }
    }
#endif
