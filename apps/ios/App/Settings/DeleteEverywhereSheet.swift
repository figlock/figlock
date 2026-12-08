import Shared
import SwiftUI

/// The typed confirmation of ADR-0051. The button stays off until the phrase is typed. Nothing is deleted unless
/// every place the vault is kept can be reached and holds this vault.
struct DeleteEverywhereSheet: View {
    let context: SettingsContext

    @Environment(\.dismiss) private var dismiss
    @State private var typed = ""
    @State private var busy = false
    @State private var errorText: String?

    /// Where the vault is kept besides this device, by name.
    private var places: [String] { context.sync.rows.map(\.entry.name) }

    var body: some View {
        NavigationStack {
            Form {
                Section {
                    Text(
                        "This permanently deletes \(SettingsService.vaultName) and every item in it. It cannot be undone, and FigLock cannot get it back."
                    )
                    .font(FLFont.ui(FLText.base, relativeTo: .callout))
                    VStack(alignment: .leading, spacing: FLSpace.s2) {
                        Text("Deleted from this \(DeviceNoun.current).")
                        ForEach(places, id: \.self) { Text("Deleted from \($0).") }
                        Text(
                            "This \(DeviceNoun.current) forgets its keys and \(Biometry.current.name), and signs out of Google."
                        )
                        Text("Your other devices will find the vault missing and ask before they upload it again.")
                    }
                    .font(FLFont.ui(FLText.base, relativeTo: .callout))
                    .foregroundStyle(FLColor.textSecondary)
                    Text(
                        "To keep the vault in your sync places and on your other devices, cancel and choose Remove this vault, then Remove from this \(DeviceNoun.current) instead."
                    )
                    .font(FLFont.ui(FLText.base, relativeTo: .callout))
                    .foregroundStyle(FLColor.textSecondary)
                }
                Section {
                    TextField(SettingsService.deleteEverywherePhrase, text: $typed)
                        .textInputAutocapitalization(.never)
                        .autocorrectionDisabled()
                        .accessibilityIdentifier("delete-everywhere-phrase")
                } header: {
                    Text("Type \u{201C}\(SettingsService.deleteEverywherePhrase)\u{201D} to continue").textCase(nil)
                }
                if let errorText {
                    Section { Notice(text: errorText, isError: true).listRowInsets(EdgeInsets()) }
                        .listRowBackground(Color.clear)
                }
                Section {
                    Button(role: .destructive) {
                        Task { await delete() }
                    } label: {
                        HStack {
                            if busy { ProgressView() }
                            Text("Delete everywhere")
                        }
                        .frame(maxWidth: .infinity, minHeight: FLSize.controlHeightLg)
                    }
                    .disabled(!SettingsService.isDeleteEverywherePhrase(typed) || busy)
                    .accessibilityIdentifier("delete-everywhere-confirm")
                }
            }
            .scrollContentBackground(.hidden)
            .background(FLColor.bg)
            .navigationTitle("Delete everywhere")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) { Button("Cancel") { dismiss() }.disabled(busy) }
            }
        }
        .interactiveDismissDisabled(busy)
    }

    private func delete() async {
        busy = true
        defer { busy = false }
        do {
            try await context.sync.deleteEverywhere(typed: typed)
            try context.finishRemoval()
            dismiss()
        } catch let failure as RemoteSyncCoordinator.DeleteEverywhereFailure {
            errorText = Self.words(for: failure)
        } catch {
            errorText =
                "FigLock deleted the vault but could not finish removing it from this \(DeviceNoun.current). Open Settings and choose Remove this vault, then Remove from this \(DeviceNoun.current)."
        }
    }

    static func words(for failure: RemoteSyncCoordinator.DeleteEverywhereFailure) -> String {
        switch failure {
        case .signIn:
            "Google needs you to sign in again, or turn Google Drive sync off first. Nothing was deleted."
        case .offline:
            "FigLock could not reach where the vault is kept. Check your connection and try again. Nothing was deleted."
        case .foreignVault:
            "A place this vault is kept holds a different vault. Nothing was deleted."
        case .folderUnavailable:
            "A sync folder cannot be opened. Pick it again in Sync, or stop syncing with it first. Nothing was deleted."
        case .incomplete:
            "FigLock could not finish deleting. Nothing of yours is lost. Tap Delete everywhere again."
        case .notConfirmed, .failed:
            "FigLock could not delete the vault. Try again."
        }
    }
}
