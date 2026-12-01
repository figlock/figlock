import Foundation
import Observation

/// Which items the list shows: everything, one kind, one tag, the kinds the chips call "Other", or the trash.
public enum VaultScope: Hashable, Sendable {
    case all
    case kind(ItemKind)
    /// Every kind but logins and notes: the iPhone "Other" chip.
    case otherKinds
    case tag(String)
    case deleted

    public func matches(_ item: VaultItem) -> Bool {
        switch self {
        case .all, .deleted: true
        case .kind(let kind): item.kind == kind
        case .otherKinds: item.kind != .login && item.kind != .note
        case .tag(let tag): item.tags.contains(tag)
        }
    }

    /// The scope as the compact layout can show it: its chips have no trash and no single tag.
    public var forCompact: VaultScope { self == .deleted ? .all : self }

    /// The iPhone chips, in order.
    public static let chips: [(title: String, scope: VaultScope)] = [
        ("All", .all), ("Passwords", .kind(.login)), ("Notes", .kind(.note)), ("Other", .otherKinds),
    ]

    public var title: String {
        switch self {
        case .all: "All items"
        case .kind(let kind): kind.pluralName
        case .otherKinds: "Other"
        case .tag(let tag): tag
        case .deleted: "Recently deleted"
        }
    }
}

/// What one window is looking at: the sidebar choice, the search text, the selected item and the list's scroll anchor
/// (ADR-0048 decision 2). It belongs to the window, not to the view, so the regular layout and the compact one read
/// and write the same state: a window that goes narrow and wide again, or a rotation, keeps its selection. Nothing
/// here is written to disk, so a relaunch starts at All with nothing selected and no item title leaves the vault.
@MainActor
@Observable
public final class VaultNavigation {
    public var scope: VaultScope = .all {
        // A different list: what was selected in the old one may not be in it, and an old anchor means nothing.
        didSet { if scope != oldValue { scrollAnchor = nil } }
    }
    public var query = ""
    public var selectedItemId: String?
    /// The id of the row at the top of the list.
    public var scrollAnchor: String?
    /// What the window is presenting over the vault. They live here, not in the views, so a menu bar command or a
    /// keyboard shortcut can open them (FIG-268). Nothing here is written to disk either.
    public var creatingKind: ItemKind?
    public var isEditing = false
    public var showsSettings = false
    /// The Add item menu (popover or sheet) is open; Shift+Cmd+N sets it (FIG-330).
    public var showsAddMenu = false
    /// Bumped by "Find" (Cmd+F); the list's search field takes focus when it changes.
    public private(set) var searchRequest = 0

    public init() {}

    public func requestSearch() { searchRequest += 1 }

    public var isSearching: Bool { !query.trimmingCharacters(in: .whitespaces).isEmpty }

    /// Drop the selection when the item is gone (deleted elsewhere, or the vault was reloaded without it).
    public func clearSelectionIfMissing(in browser: VaultBrowser) {
        if let id = selectedItemId, browser.item(id: id) == nil { selectedItemId = nil }
    }
}

extension ItemKind {
    /// "Logins", "API tokens": the sidebar row for the kind.
    public var pluralName: String {
        switch self {
        case .login: "Passwords"
        case .token: "Tokens"
        case .note: "Notes"
        case .env: "Environments"
        case .ssh: "SSH keys"
        case .document: "Documents"
        }
    }

    /// The three types most people use, in the Add item menu's order. The rest are developer types, behind "More".
    public static let common: [ItemKind] = [.login, .note, .document]
    public static let developer: [ItemKind] = [.token, .env, .ssh]
    public var isDeveloper: Bool { Self.developer.contains(self) }

    /// The row title in the Add item menu (FIG-330).
    public var menuTitle: String {
        switch self {
        case .login: "Password"
        case .note: "Secure note"
        case .document: "Document"
        case .token: "API token"
        case .env: "Env bundle"
        case .ssh: "SSH key"
        }
    }

    /// The line on a card of the empty vault.
    public var emptyDescription: String {
        switch self {
        case .login: "Save a login for a site or app"
        case .note: "Keep private text safe"
        case .document: "Store a PDF or scan"
        default: menuDescription
        }
    }

    /// The line under the title in the Add item menu.
    public var menuDescription: String {
        switch self {
        case .login: "A login for a site or app"
        case .note: "Private text, like a recovery code"
        case .document: "A PDF or scan, kept encrypted"
        case .token: "Hosts agents may use it for"
        case .env: "Variables for figlock run"
        case .ssh: "Private key and passphrase"
        }
    }
}
