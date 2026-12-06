import Shared
import SwiftUI

/// What the extension shows: a short wait, a message (open the app, try again), or the list of matching logins.
struct AutofillScreen: View {
    enum Message {
        /// Quick unlock cannot be used here. `why` says which rule ended it, so a wrong 'open the app' is not a mystery.
        case openApp(why: String, then: String)
        case retry(Int)
        case failed
        case storage

        /// A failure that may pass on a second try; the other messages need the app first.
        var canRetry: Bool {
            switch self {
            case .failed, .retry: true
            case .openApp, .storage: false
            }
        }

        var title: String {
            switch self {
            case .openApp: "Open FigLock to unlock"
            case .retry: "\(Biometry.current.name) did not recognise you"
            case .failed: "FigLock could not open the vault"
            case .storage: "FigLock cannot reach its storage"
            }
        }

        var detail: String {
            switch self {
            case .openApp(let why, let then): "\(why) \(then)"
            case .retry(let left):
                "You have \(left) more \(left == 1 ? "try" : "tries") before the password is needed."
            case .failed: "Try again. If this stays, open FigLock."
            case .storage: "Open FigLock, or reinstall it if this stays."
            }
        }
    }

    enum Content {
        case working(String)
        case message(Message)
        case list(CredentialListModel)
    }

    let content: Content
    let cancel: () -> Void
    let retry: () -> Void

    var body: some View {
        NavigationStack {
            Group {
                switch content {
                case .working(let text):
                    ProgressView(text).frame(maxWidth: .infinity, maxHeight: .infinity)
                case .message(let message):
                    ContentUnavailableView {
                        Label(message.title, systemImage: "lock")
                    } description: {
                        Text(message.detail)
                    } actions: {
                        if message.canRetry { Button("Try again", action: retry).buttonStyle(.borderedProminent) }
                    }
                case .list(let model):
                    CredentialListView(model: model)
                }
            }
            .navigationTitle("FigLock")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    // Esc closes the sheet on an iPad with a hardware keyboard.
                    Button("Cancel", action: cancel).keyboardShortcut(.cancelAction)
                }
            }
        }
    }
}

@MainActor
@Observable
final class CredentialListModel {
    let vault: AutofillVault
    let identifiers: [String]
    let matches: [VaultItem]
    /// Set when no login matched and `matches` holds every login: the site the request was for.
    let unmatchedSite: String?
    let pick: (VaultItem) -> Void
    let cancel: () -> Void
    var query = ""

    init(
        vault: AutofillVault, initial: [VaultItem], unmatchedSite: String? = nil, identifiers: [String],
        pick: @escaping (VaultItem) -> Void, cancel: @escaping () -> Void
    ) {
        self.vault = vault
        self.matches = initial
        self.unmatchedSite = unmatchedSite
        self.identifiers = identifiers
        self.pick = pick
        self.cancel = cancel
    }

    /// The matching logins until the person types, then a search of every login.
    var visible: [VaultItem] {
        query.trimmingCharacters(in: .whitespaces).isEmpty ? matches : vault.search(query)
    }
}

struct CredentialListView: View {
    @Bindable var model: CredentialListModel

    var body: some View {
        List {
            if let site = model.unmatchedSite, model.query.trimmingCharacters(in: .whitespaces).isEmpty {
                Text(site.isEmpty ? "No saved login for this site" : "No saved login for \(site)")
                    .font(.footnote).foregroundStyle(.secondary)
                    .accessibilityIdentifier("autofill-no-match")
                    .listRowBackground(Color.clear)
            }
            if model.visible.isEmpty {
                ContentUnavailableView.search(text: model.query)
            }
            ForEach(model.visible) { item in
                Button {
                    model.pick(item)
                } label: {
                    VStack(alignment: .leading, spacing: 2) {
                        Text(item.title).font(.body)
                        Text(item.subtitle).font(.footnote).foregroundStyle(.secondary)
                    }
                }
                .buttonStyle(.plain)
                // A full height row for a finger or a pointer, with the pointer highlight of a list row.
                .frame(minHeight: 44)
                .contentShape(Rectangle())
                .hoverEffect(.highlight)
            }
        }
        .searchable(text: $model.query, placement: .navigationBarDrawer(displayMode: .always))
        // Return in the search field fills the first login shown (a keyboard on an iPad, FIG-272).
        .onSubmit(of: .search) {
            let first = ReturnKeyFill.item(
                visible: model.visible, query: model.query, unmatchedSite: model.unmatchedSite)
            if let first { model.pick(first) }
        }
        .textInputAutocapitalization(.never)
        .autocorrectionDisabled()
    }
}
