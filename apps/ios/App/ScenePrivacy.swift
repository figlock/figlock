import Shared
import SwiftUI
import UIKit

/// What one window knows about the screen it is on: whether it is being captured (recorded, mirrored, AirPlayed) and
/// whether it sits on an external display. Read per scene, not from the main screen (ADR-0048 decision 5).
@MainActor
@Observable
final class ScenePrivacy {
    private(set) var isCaptured = false
    private(set) var isOnExternalDisplay = false

    func update(isCaptured: Bool, isOnExternalDisplay: Bool) {
        if self.isCaptured != isCaptured { self.isCaptured = isCaptured }
        if self.isOnExternalDisplay != isOnExternalDisplay { self.isOnExternalDisplay = isOnExternalDisplay }
    }
}

/// An invisible view that reports its window scene's capture state and display to a `ScenePrivacy`. It re-reads on
/// every trait change (the scene's capture state is a trait), when the window moves to another display (that changes
/// its layout), and when the system says a screen was captured or a scene came or went.
struct ScenePrivacyProbe: UIViewRepresentable {
    let model: ScenePrivacy

    func makeUIView(context: Context) -> ProbeView { ProbeView(model: model) }
    func updateUIView(_ view: ProbeView, context: Context) { view.refresh() }
}

final class ProbeView: UIView {
    private let model: ScenePrivacy
    private nonisolated(unsafe) var observers: [any NSObjectProtocol] = []

    init(model: ScenePrivacy) {
        self.model = model
        super.init(frame: .zero)
        isUserInteractionEnabled = false
        isAccessibilityElement = false
        registerForTraitChanges([UITraitSceneCaptureState.self]) { (view: ProbeView, _) in view.refresh() }
        let names: [Notification.Name] = [
            UIScreen.capturedDidChangeNotification, UIScene.didActivateNotification,
            UIScene.willEnterForegroundNotification,
        ]
        observers = names.map { name in
            NotificationCenter.default.addObserver(forName: name, object: nil, queue: .main) { [weak self] _ in
                MainActor.assumeIsolated { self?.refresh() }
            }
        }
    }

    @available(*, unavailable)
    required init?(coder: NSCoder) { fatalError("not used") }

    deinit {
        for observer in observers { NotificationCenter.default.removeObserver(observer) }
    }

    override func didMoveToWindow() {
        super.didMoveToWindow()
        refresh()
    }

    override func layoutSubviews() {
        super.layoutSubviews()
        refresh()
    }

    @MainActor
    func refresh() {
        guard let scene = window?.windowScene else { return }
        model.update(isCaptured: SystemScreens.isCaptured(scene), isOnExternalDisplay: SystemScreens.isExternal(scene))
        ScreenExposureMonitor.shared.refresh()
    }
}

/// Covers one window with the logo (and the reason) when it must not show the vault. Each window decides for itself:
/// the app switcher and the Stage Manager thumbnail picture a scene that is not active, and a recording, a mirror or an
/// external display must not get the vault (ADR-0048 decisions 4 and 5).
struct SceneCoverModifier: ViewModifier {
    @Environment(\.scenePhase) private var scenePhase
    @State private var privacy = ScenePrivacy()

    private var cover: SceneCover {
        .decide(
            isActive: scenePhase == .active, isCaptured: privacy.isCaptured,
            isOnExternalDisplay: privacy.isOnExternalDisplay)
    }

    func body(content: Content) -> some View {
        content
            // What is covered is also hidden from VoiceOver and from taps, not only painted over.
            .environment(\.sceneIsCovered, cover.isCovering)
            .accessibilityHidden(cover.isCovering)
            .allowsHitTesting(!cover.isCovering)
            .background { ScenePrivacyProbe(model: privacy).frame(width: 0, height: 0) }
            .overlay {
                if cover.isCovering { PrivacyCover(message: cover.message) }
            }
    }
}

extension View {
    func sceneCover() -> some View { modifier(SceneCoverModifier()) }
}
