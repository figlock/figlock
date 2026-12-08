import FigLockFFI
import Shared
import SwiftUI

/// Settings > Security (FIG-349, FIG-353): Face ID, Password health, the password, the Secret Key and the Recovery Key
/// on one screen, as on the Mac app (`design/prototypes/password-and-keys`). Changing the password opens its own form. Showing the Secret Key and
/// saving its document both need Face ID or the passcode, and the key hides itself again. The Recovery Key is
/// made here, shown once and checked by typing its last two groups (ADR-0029).
struct SecurityView: View {
    let context: SettingsContext
    let browser: VaultBrowser?
    let copier: ClipboardCopier

    @State private var reveal: SecretKeyReveal
    @State private var recovery: RecoveryKeyModel
    @State private var failed = false
    @State private var settingUp = false
    @State private var removing = false
    @Environment(\.scenePhase) private var scenePhase
    private var screens: ScreenExposureMonitor { .shared }

    init(context: SettingsContext, browser: VaultBrowser?, copier: ClipboardCopier) {
        self.context = context
        self.browser = browser
        self.copier = copier
        _reveal = State(initialValue: SecretKeyReveal(service: context.service, visibility: .shared))
        _recovery = State(initialValue: RecoveryKeyModel(context: context))
    }

    var body: some View {
        List {
            if let reason = reveal.blockedReason {
                Notice(text: reason, isError: false)
                    .listRowBackground(Color.clear)
                    .accessibilityIdentifier("secret-hidden-reason")
            }
            unlockSection
            passwordSection
            secretKeySection
            recoveryKeySection
        }
        .listStyle(.insetGrouped)
        .scrollContentBackground(.hidden)
        .background(FLColor.bg)
        .navigationTitle("Security")
        .navigationBarTitleDisplayMode(.inline)
        .onChange(of: scenePhase) { _, phase in
            if phase != .active { reveal.cleanUpForScenePhase(isBackground: phase == .background) }
        }
        .onDisappear { reveal.cleanUp() }
        // The Secret Key is blocked while the screen is shared: the key and its document go, with the reason.
        .onChange(of: screens.exposure) { reveal.exposureChanged() }
        .onAppear {
            reveal.exposureChanged()
            recovery.reload()
        }
        .sheet(
            isPresented: $settingUp,
            onDismiss: {
                recovery.cancel()
                recovery.reload()
            },
            content: { SetUpRecoveryKeySheet(model: recovery) }
        )
        .sheet(
            isPresented: $removing,
            onDismiss: {
                recovery.cancel()
                recovery.reload()
            },
            content: { RemoveRecoveryKeySheet(model: recovery) })
    }

    // MARK: Face ID and Password health

    private var unlockSection: some View {
        Section {
            NavigationLink {
                FaceIDView(context: context)
            } label: {
                SettingsRow(
                    symbol: Biometry.current.symbol, title: Biometry.current.name,
                    value: FaceIDView.summary(context.lock))
            }
            .accessibilityIdentifier("settings-face-id")
            if let browser {
                NavigationLink {
                    PasswordHealthView(browser: browser, copier: copier)
                } label: {
                    SettingsRow(symbol: "checkmark.shield", title: "Password health")
                }
                .accessibilityIdentifier("settings-password-health")
            }
        }
        .flTileRows()
    }

    // MARK: Password

    private var passwordSection: some View {
        Section {
            NavigationLink {
                ChangePasswordView(context: context)
            } label: {
                SettingsRow(symbol: "lock.rotation", title: "Change password")
            }
            .accessibilityIdentifier("settings-change-password")
        } header: {
            FLSectionHeader("Password")
        } footer: {
            FLSectionFooter("Other devices ask for the new password when they next unlock.")
        }
        .flTileRows()
    }

    // MARK: Secret Key

    private var secretKeySection: some View {
        Section {
            if reveal.isKept {
                keyRow
                if let url = reveal.kitFile {
                    KitShareButton(url: url) {
                        Label("Download Secret Key", systemImage: "square.and.arrow.up")
                            .frame(maxWidth: .infinity, minHeight: FLSize.controlHeightLg, alignment: .leading)
                    }
                    Button("Done") { reveal.cleanUp() }
                        .frame(minHeight: FLSize.controlHeightLg, alignment: .leading)
                } else {
                    Button {
                        Task { failed = await reveal.prepareKit(storage: context.storageLabel) == nil }
                    } label: {
                        Label("Download a new copy", systemImage: "doc.badge.arrow.up")
                            .frame(maxWidth: .infinity, minHeight: FLSize.controlHeightLg, alignment: .leading)
                    }
                    .disabled(reveal.blockedReason != nil)
                }
                if failed {
                    Notice(text: "The Secret Key could not be downloaded. Try again.", isError: true)
                        .listRowBackground(Color.clear)
                }
            } else {
                Label(
                    "This \(DeviceNoun.current) does not keep your Secret Key. Find it in your saved copy or on another device.",
                    systemImage: "info.circle"
                )
                .font(FLFont.ui(FLText.base, relativeTo: .callout))
                .foregroundStyle(FLColor.textSecondary)
            }
        } header: {
            FLSectionHeader("Secret Key")
        } footer: {
            FLSectionFooter("Needed, with your password, to add a device.")
        }
        .flTileRows()
    }

    private var keyRow: some View {
        HStack {
            if let key = reveal.shown {
                Text(key)
                    .font(FLFont.mono(FLText.base))
                    .foregroundStyle(FLColor.text)
                    .textSelection(.disabled)
                    .fixedSize(horizontal: false, vertical: true)
            } else {
                Text(
                    "FL1-\u{2022}\u{2022}\u{2022}\u{2022}-\u{2022}\u{2022}\u{2022}\u{2022}-\u{2022}\u{2022}\u{2022}\u{2022}"
                )
                .font(FLFont.mono(FLText.base))
                .foregroundStyle(FLColor.textSecondary)
                .accessibilityLabel("Secret Key hidden")
            }
            Spacer(minLength: FLSpace.s2)
            Button(reveal.shown == nil ? "Show" : "Hide") {
                if reveal.shown == nil {
                    Task { await reveal.show() }
                } else {
                    reveal.hide()
                }
            }
            .buttonStyle(.borderless)
            .foregroundStyle(FLColor.textLink)
            .flMinTouchTarget()
            .disabled(reveal.blockedReason != nil)
        }
        .frame(minHeight: FLSize.controlHeightLg)
    }

    // MARK: Recovery Key

    private var recoveryKeySection: some View {
        Section {
            if let notice = recovery.notice {
                Notice(text: notice, isError: false).listRowBackground(Color.clear).listRowInsets(EdgeInsets())
            }
            SettingsRow(
                symbol: recovery.hasKey ? "checkmark.shield" : "shield.slash", title: recovery.hasKey ? "On" : "Off",
                detail: recovery.hasKey
                    ? "Opens your vault if you forget your password."
                    : "Without one, a forgotten password can't be recovered.")
            Button {
                recovery.notice = nil
                recovery.begin()
                settingUp = true
            } label: {
                Label(
                    recovery.hasKey ? "Replace Recovery Key" : "Set up a Recovery Key",
                    systemImage: "arrow.triangle.2.circlepath"
                )
                .frame(maxWidth: .infinity, minHeight: FLSize.controlHeightLg, alignment: .leading)
            }
            if recovery.hasKey {
                Button(role: .destructive) {
                    recovery.notice = nil
                    removing = true
                } label: {
                    Label("Turn off the Recovery Key", systemImage: "xmark.shield")
                        .frame(maxWidth: .infinity, minHeight: FLSize.controlHeightLg, alignment: .leading)
                }
                .tint(FLColor.danger)
            }
        } header: {
            FLSectionHeader("Recovery Key")
        } footer: {
            FLSectionFooter("It can't be shown again. If you lost it, make a new one.")
        }
        .flTileRows()
    }
}
