#if canImport(UIKit)
    import Foundation

    /// What one window shows over its content (ADR-0048 decision 4 and 5): the app switcher and the Stage Manager
    /// thumbnail take their picture of a scene that is not active, a recording or mirror shows everything, and an external
    /// display is not a place the vault is drawn.
    public enum SceneCover: Equatable, Sendable {
        case none
        /// The window is not the active one: the cover is the logo only.
        case inactive
        case captured
        case externalDisplay

        public static func decide(isActive: Bool, isCaptured: Bool, isOnExternalDisplay: Bool) -> SceneCover {
            // The external display is the stricter reason, so it wins over a recording of it.
            if isOnExternalDisplay { return .externalDisplay }
            if isCaptured { return .captured }
            return isActive ? .none : .inactive
        }

        public var isCovering: Bool { self != .none }

        /// The one line shown with the logo; the app switcher cover has none.
        public var message: String? {
            switch self {
            case .none, .inactive: nil
            case .captured: ScreenExposure.captured.reason
            case .externalDisplay: "FigLock is not shown on an external display."
            }
        }
    }
#endif
