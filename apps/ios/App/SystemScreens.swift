import Shared
import UIKit

// TEMPORARY (FIG-410, revert in FIG-411): a TestFlight build may carry FIGLOCK_CAPTURE for the website recordings, so
// the compile error that kept it out of non-DEBUG builds is gone. Restore it:
// #if FIGLOCK_CAPTURE && !DEBUG
//     #error("FIGLOCK_CAPTURE is for marketing recordings only")
// #endif

/// The system's answer. Capture comes from each scene's own state (`sceneCaptureState`, iOS 17) with the screen's
/// `isCaptured` as a second signal; an external display is a scene on a screen that is not the device's own.
@MainActor
struct SystemScreens: ScreenSource {
    init() {}

    /// A capture build (`OTHER_SWIFT_FLAGS=-DFIGLOCK_CAPTURE`, debug only) never reports a recording or a second
    /// display, so the screen can be recorded for the website with a demo vault.
    static var captureBuild: Bool {
        #if FIGLOCK_CAPTURE
            true
        #else
            false
        #endif
    }

    private var scenes: [UIWindowScene] {
        UIApplication.shared.connectedScenes.compactMap { $0 as? UIWindowScene }
    }

    var isCaptured: Bool {
        if Self.captureBuild { return false }
        #if DEBUG
            if let forced = Self.forced { return forced.captured }
        #endif
        return scenes.contains { Self.isCaptured($0) }
    }

    var hasExternalDisplay: Bool {
        if Self.captureBuild { return false }
        #if DEBUG
            if let forced = Self.forced { return forced.external }
        #endif
        return scenes.contains { Self.isExternal($0) }
    }

    #if DEBUG
        /// `-figlock-simulate-capture` and `-figlock-simulate-external-display` make a debug build behave as if the
        /// screen were recorded or a second display were attached, so a UI test can check the masking: a simulator
        /// cannot start a recording or attach a display by itself.
        static let forced: (captured: Bool, external: Bool)? = {
            let arguments = ProcessInfo.processInfo.arguments
            let captured = arguments.contains("-figlock-simulate-capture")
            let external = arguments.contains("-figlock-simulate-external-display")
            return captured || external ? (captured, external) : nil
        }()
    #endif

    /// The scene is being recorded, mirrored or AirPlayed (`UIScreen.isCaptured` is deprecated for this trait).
    static func isCaptured(_ scene: UIWindowScene) -> Bool {
        if Self.captureBuild { return false }
        #if DEBUG
            if let forced { return forced.captured }
        #endif
        return scene.traitCollection.sceneCaptureState == .active
    }

    /// A scene that shows on a display other than the device's own.
    static func isExternal(_ scene: UIWindowScene) -> Bool {
        if Self.captureBuild { return false }
        #if DEBUG
            if let forced { return forced.external }
        #endif
        if scene.session.role == .windowExternalDisplayNonInteractive { return true }
        guard let builtIn = builtInScreen else { return false }
        return scene.screen !== builtIn
    }

    /// The device's own display. `UIScreen.main` is deprecated and there is no scene based way to ask which screen
    /// is the built-in one yet, so it is looked up by name, here and only here, and only to tell a window on an
    /// external display from one that is not. It never sizes anything (ADR-0048).
    private static var builtInScreen: UIScreen? {
        UIScreen.perform(NSSelectorFromString("mainScreen"))?.takeUnretainedValue() as? UIScreen
    }
}
