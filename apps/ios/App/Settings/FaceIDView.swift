import Shared
import SwiftUI

/// Turning Face ID on after onboarding, or off (ADR-0046). AutoFill needs it, because the extension unlocks only
/// with Face ID. Turning it on asks for the password, since the vault key is wrapped to a new hardware key.
struct FaceIDView: View {
    let context: SettingsContext

    @State private var isOn: Bool
    @State private var askingForPassword = false
    private let biometry = Biometry.current

    init(context: SettingsContext) {
        self.context = context
        _isOn = State(initialValue: context.lock.quickUnlockIsWanted)
    }

    /// The value shown on the Settings row.
    static func summary(_ lock: AppLock) -> String {
        guard lock.quickUnlockIsAvailable else { return "Unavailable" }
        return lock.quickUnlockIsWanted ? "On" : "Off"
    }

    var body: some View {
        List {
            Section {
                if context.lock.quickUnlockIsAvailable {
                    Text(isOn ? "\(biometry.name) is on" : "\(biometry.name) is off").foregroundStyle(
                        FLColor.textSecondary)
                    Button {
                        toggleFaceID()
                    } label: {
                        Text(isOn ? "Turn off \(biometry.name)" : "Turn on \(biometry.name)")
                            .font(FLFont.ui(FLText.md, weight: FLWeight.medium))
                            .frame(minHeight: FLSize.controlHeightLg, alignment: .leading)
                    }
                    .accessibilityIdentifier("face-id-button")
                } else {
                    Text("\(biometry.name) is unavailable").foregroundStyle(FLColor.textSecondary)
                }
            } footer: {
                Text(footer)
            }
            .flTileRows()
        }
        .flTileList()
        .navigationTitle(biometry.name)
        .navigationBarTitleDisplayMode(.inline)
        .sheet(isPresented: $askingForPassword) {
            FaceIDPasswordSheet(context: context) { isOn = true }
        }
    }

    private var footer: String {
        guard context.lock.quickUnlockIsAvailable else {
            return "Set up \(biometry.name) in the iOS Settings app. It unlocks FigLock and is required for AutoFill."
        }
        return "\(biometry.name) unlocks FigLock and is required for AutoFill."
    }

    private func toggleFaceID() {
        if isOn {
            context.lock.turnOffFaceID()
            isOn = false
        } else {
            askingForPassword = true
        }
    }
}

/// Asks for the password to make the new Face ID key.
private struct FaceIDPasswordSheet: View {
    let context: SettingsContext
    let turnedOn: () -> Void

    @Environment(\.dismiss) private var dismiss
    @State private var password = ""
    @State private var failed = false
    @State private var working = false

    var body: some View {
        NavigationStack {
            List {
                Section {
                    // No `.password` content type: it makes iOS offer "Save Password?" when the sheet closes.
                    SecureField("Password", text: $password)
                } header: {
                    Text("Confirm it is you")
                } footer: {
                    if failed { Text("That did not work. Check your password and try again.") }
                }
                .flTileRows()

                Section {
                    Button {
                        Task { await turnOn() }
                    } label: {
                        Text(working ? "Turning on" : "Turn on \(Biometry.current.name)")
                            .frame(maxWidth: .infinity, minHeight: FLSize.controlHeightLg)
                    }
                    .buttonStyle(PrimaryActionStyle())
                    .disabled(password.isEmpty || working)
                }
                .listRowBackground(Color.clear)
                .listRowSeparator(.hidden)
                .listRowInsets(EdgeInsets())
            }
            .flTileList()
            .navigationTitle("Turn on \(Biometry.current.name)")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) { Button("Cancel") { dismiss() } }
            }
        }
    }

    private func turnOn() async {
        working = true
        failed = false
        let done = await context.onboarding.turnOnFaceID(password: password)
        working = false
        password = ""
        if done {
            turnedOn()
            dismiss()
        } else {
            failed = true
        }
    }
}
