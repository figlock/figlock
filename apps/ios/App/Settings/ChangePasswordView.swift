import FigLockFFI
import Shared
import SwiftUI

/// Change the password in Settings > Security (ADR-0022, FIG-346). The current password is asked for again, and the
/// Secret Key when this phone keeps none, because the vault checks them before it rewraps the Vault Key. The Secret
/// Key and the vault's contents stay the same; other devices ask for the new password at their next unlock.
@MainActor
@Observable
final class ChangePasswordModel {
    let context: SettingsContext
    private(set) var busy = false
    var current = ""
    var secretKey = ""
    var newPassword = ""
    var confirmation = ""
    var errorText: String?
    /// Set once the change is stored, so the screen can say so.
    private(set) var done = false
    /// Whether Face ID could not be turned on again with the new password.
    private(set) var faceIDNeedsTurningOn = false

    init(context: SettingsContext) { self.context = context }

    var needsSecretKey: Bool { context.service.keptSecretKey() == nil }

    var longEnough: Bool { VaultPasswordRule.isLongEnough(newPassword) }
    var matches: Bool { !confirmation.isEmpty && newPassword == confirmation }

    private static let samePasswordText = "The new password must be different from the current one."

    var sameAsCurrent: Bool { !current.isEmpty && newPassword == current }

    var canSave: Bool {
        !current.isEmpty && (!needsSecretKey || !secretKey.isEmpty) && longEnough && matches && !sameAsCurrent
            && !busy
    }

    /// Hint under the new password fields, once the person has started typing them.
    var hint: String? {
        if !newPassword.isEmpty && !longEnough {
            return "Use at least \(VaultPasswordRule.minimumLength) characters."
        }
        if sameAsCurrent { return Self.samePasswordText }
        if !confirmation.isEmpty && !matches { return "The two passwords don't match." }
        return nil
    }

    func save() async {
        guard canSave, let session = context.lock.session else { return }
        busy = true
        errorText = nil
        defer { busy = false }
        let password = newPassword
        do {
            try await context.service.changePassword(
                password: current, typedSecretKey: needsSecretKey ? secretKey : nil, newPassword: password,
                session: session)
        } catch let failure as SettingsService.Failure {
            show(failure)
            return
        } catch {
            errorText = "FigLock could not change the password. Nothing was changed."
            return
        }
        // Face ID's key opened the old password: make a new one with the new password, as turning it on does.
        if context.lock.quickUnlockIsWanted {
            let kept = !needsSecretKey
            let typed = kept ? nil : secretKey
            let enrolled = await context.onboarding.turnOnFaceID(password: password, secretKey: typed)
            faceIDNeedsTurningOn = !enrolled
            if !enrolled { context.lock.turnOffFaceID() }
        }
        clear()
        done = true
        let sync = context.sync
        Task { await sync.syncNow(force: true) }
    }

    private func show(_ failure: SettingsService.Failure) {
        switch failure {
        case .wrongCredentials: errorText = "That password or Secret Key is not right."
        case .secretKeyNeeded: errorText = "Type your Secret Key. It starts with FL1-."
        case .weakPassword: errorText = "Use at least \(VaultPasswordRule.minimumLength) characters."
        case .samePassword: errorText = Self.samePasswordText
        case .changeUncertain:
            // The vault took the change but the write failed: lock, so the next unlock reads what is stored.
            clear()
            context.lock.lock()
        default: errorText = "FigLock could not change the password. Nothing was changed."
        }
    }

    /// Emptied once done: a filled password field going away makes iOS offer "Save Password?".
    func clear() {
        current = ""
        secretKey = ""
        newPassword = ""
        confirmation = ""
    }
}

struct ChangePasswordView: View {
    @State private var model: ChangePasswordModel

    init(context: SettingsContext) {
        _model = State(initialValue: ChangePasswordModel(context: context))
    }

    var body: some View {
        @Bindable var model = model
        List {
            if model.done {
                Notice(text: doneText, isError: false)
                    .accessibilityIdentifier("change-password-done")
                    .listRowBackground(Color.clear).listRowInsets(EdgeInsets())
            }
            Section {
                // No `.password` content type: it makes iOS offer "Save Password?" over the list.
                SecureField("Current password", text: $model.current)
                    .accessibilityIdentifier("change-password-current")
                if model.needsSecretKey {
                    KeyInputField("Secret Key (FL1-...)", text: $model.secretKey)
                }
            } header: {
                Text("Confirm it is you").textCase(nil)
            }
            .flTileRows()

            Section {
                SecureField("New password", text: $model.newPassword)
                    .accessibilityIdentifier("change-password-new")
                SecureField("Repeat new password", text: $model.confirmation)
                    .accessibilityIdentifier("change-password-repeat")
            } header: {
                Text("New password").textCase(nil)
            } footer: {
                Text(
                    model.hint
                        ?? "Your Secret Key stays the same. Your other devices ask for the new password the next time they unlock."
                )
            }
            .flTileRows()

            if let errorText = model.errorText {
                Section { Notice(text: errorText, isError: true).listRowInsets(EdgeInsets()) }
                    .listRowBackground(Color.clear)
            }

            Section {
                Button {
                    Task { await model.save() }
                } label: {
                    HStack {
                        if model.busy { ProgressView() }
                        Text("Change password")
                    }
                    .frame(maxWidth: .infinity, minHeight: FLSize.controlHeightLg)
                }
                .buttonStyle(PrimaryActionStyle())
                .disabled(!model.canSave)
                .accessibilityIdentifier("change-password-save")
            }
            .listRowBackground(Color.clear)
            .listRowSeparator(.hidden)
            .listRowInsets(EdgeInsets())
        }
        .flTileList()
        .navigationTitle("Password")
        .navigationBarTitleDisplayMode(.inline)
        .onDisappear { model.clear() }
    }

    private var doneText: String {
        model.faceIDNeedsTurningOn
            ? "Your password is changed. Turn \(Biometry.current.name) on again in Settings."
            : "Your password is changed."
    }
}
