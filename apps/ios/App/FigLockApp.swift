import Shared
import SwiftUI

@main
struct FigLockApp: App {
    @State private var environment = AppEnvironment()
    /// The phase of the whole app: the aggregate over its windows, so the auto-lock clock starts when the last window
    /// leaves the foreground and stops when the first comes back (ADR-0048 decision 4). Each window covers itself from
    /// its own phase (`sceneCover`).
    @Environment(\.scenePhase) private var scenePhase

    init() {
        BackgroundSync.register()
        ScreenExposureMonitor.shared.install(source: SystemScreens())
    }

    var body: some Scene {
        WindowGroup {
            RootView(environment: environment)
                .preferredColorScheme(environment.appearance.colorScheme)
                // The app switcher, the Stage Manager thumbnail, a recording, a mirror or an external display get a
                // cover with the logo instead of the vault (DESIGN.md 8), per window.
                .sceneCover()
                .onChange(of: scenePhase) { _, phase in
                    switch phase {
                    case .background:
                        environment.lock.appDidEnterBackground()
                        environment.sync.stopForeground()
                        BackgroundSync.schedule()
                        // A save made just before leaving still reaches the remotes.
                        Task { await environment.sync.finishPushes() }
                    case .active:
                        environment.lock.appWillEnterForeground()
                        environment.sync.startForeground()
                        // The person may have turned AutoFill on in iOS Settings: prompts go away, QuickType catches up.
                        Task { await environment.autofill.refresh() }
                    default: break
                    }
                }
        }
        .commands { FigLockCommands(environment: environment) }
    }
}

/// Where the app is: unlock screen, or what a locked or unlocked vault shows. The vault screens (FIG-162) and
/// onboarding (FIG-161) replace the two placeholders.
struct RootView: View {
    let environment: AppEnvironment

    var body: some View {
        SecretScreen(shielded: !SystemScreens.captureBuild) {
            Group {
                if let error = environment.startupError {
                    Placeholder(title: "Storage unavailable", detail: error)
                } else {
                    switch environment.vault.status() {
                    case .ready:
                        if let unlocked = environment.unlockedVault() {
                            VaultRootView(unlocked: unlocked, sync: environment.sync)
                                .environment(\.settingsContext, environment.settings)
                        } else {
                            LockScreen(lock: environment.lock, environment: environment)
                        }
                    case .noVault:
                        OnboardingRoot(environment: environment)
                    case .missing:
                        RecoveryScreen(
                            service: environment.onboarding, drive: environment.drive, lock: environment.lock)
                    case .damaged, .unreadable:
                        Placeholder(
                            title: "Vault cannot be read",
                            detail: "The vault file on this \(DeviceNoun.current) is damaged or unavailable.")
                    }
                }
            }
            // Onboarding and recovery change the vault under this view; a new version redraws it.
            .id(environment.lock.vaultVersion)
            .onChange(of: environment.lock.isUnlocked) { _, unlocked in
                if !unlocked { environment.endUnlockedVault() }
            }
        }
        .ignoresSafeArea()
    }
}

private struct Placeholder: View {
    let title: String
    let detail: String

    var body: some View {
        VStack(spacing: FLSpace.s3) {
            Text(title).font(FLFont.ui(FLText.xl2, weight: FLWeight.bold, relativeTo: .title2))
                .foregroundStyle(FLColor.text)
                .accessibilityAddTraits(.isHeader)
            Text(detail).font(FLFont.ui(FLText.md)).foregroundStyle(FLColor.textSecondary).multilineTextAlignment(
                .center)
        }
        .padding(FLSpace.s6)
        .frame(maxWidth: .infinity, maxHeight: .infinity)
        .background(FLColor.bg)
    }
}
