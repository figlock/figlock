import Shared
import SwiftUI
import UIKit

/// What the menu bar and the keyboard can do in the focused window (FIG-268). The window that is in front publishes
/// its own set, so "Edit" edits the item open in that window and not in another. No action reveals a secret: Copy
/// password puts it on the pasteboard (local only, cleared after 30 seconds) and showing it still needs
/// biometrics.
struct VaultActions {
    let newItem: () -> Void
    /// Opens the Add item menu (Shift+Cmd+N).
    let openAddMenu: () -> Void
    let find: () -> Void
    let openSettings: () -> Void
    /// Nil when no item is open (or it is deleted).
    let edit: (() -> Void)?
    /// Nil when the open item has nothing to copy.
    let copyPassword: (() -> Void)?
    let copyUsername: (() -> Void)?
    /// Changes whenever what the actions can do changes, so the menu bar republishes them.
    let revision: String
}

/// The actions of every open window, and which window is in front. The vault screens live in a hosting controller of
/// their own (`SecretScreen`), and SwiftUI does not carry focused values across it, so a window publishes here and
/// the menu bar reads the one that is key. Only the window in front is ever acted on.
@MainActor
@Observable
final class WindowActions {
    static let shared = WindowActions()

    private var byWindow: [ObjectIdentifier: VaultActions] = [:]
    private var focusedWindow: ObjectIdentifier?

    /// The actions of the window in front, nil with no vault window open (locked) or none focused.
    var focused: VaultActions? { focusedWindow.flatMap { byWindow[$0] } }

    func publish(_ actions: VaultActions, for window: ObjectIdentifier) { byWindow[window] = actions }

    func focus(_ window: ObjectIdentifier) { focusedWindow = window }

    func remove(_ window: ObjectIdentifier) {
        byWindow[window] = nil
        if focusedWindow == window { focusedWindow = nil }
    }
}

/// Publishes one window's actions to the menu bar and tells it when this window is the key one.
struct PublishesVaultActions: ViewModifier {
    let actions: VaultActions
    let window: ObjectIdentifier

    func body(content: Content) -> some View {
        content
            .background { KeyWindowProbe(window: window).frame(width: 0, height: 0) }
            .onAppear { WindowActions.shared.publish(actions, for: window) }
            .onChange(of: actions.revision) { WindowActions.shared.publish(actions, for: window) }
            .onDisappear { WindowActions.shared.remove(window) }
    }
}

/// Reports, from inside the window, when it becomes the key window.
private struct KeyWindowProbe: UIViewRepresentable {
    let window: ObjectIdentifier

    func makeUIView(context: Context) -> KeyProbeView { KeyProbeView(id: window) }
    func updateUIView(_ view: KeyProbeView, context: Context) {}
}

private final class KeyProbeView: UIView {
    private let id: ObjectIdentifier
    private nonisolated(unsafe) var observer: (any NSObjectProtocol)?

    init(id: ObjectIdentifier) {
        self.id = id
        super.init(frame: .zero)
        isUserInteractionEnabled = false
        observer = NotificationCenter.default.addObserver(
            forName: UIWindow.didBecomeKeyNotification, object: nil, queue: .main
        ) { [weak self] note in
            let keyed = (note.object as? UIWindow).map(ObjectIdentifier.init)
            MainActor.assumeIsolated {
                guard let self, let keyed, self.window.map(ObjectIdentifier.init) == keyed else { return }
                WindowActions.shared.focus(self.id)
            }
        }
    }

    @available(*, unavailable)
    required init?(coder: NSCoder) { fatalError("not used") }

    deinit {
        if let observer { NotificationCenter.default.removeObserver(observer) }
    }

    override func didMoveToWindow() {
        super.didMoveToWindow()
        if window?.isKeyWindow == true { WindowActions.shared.focus(id) }
    }
}

/// The menu bar commands of the app, shown on an iPad when the Cmd key is held (and in the menu bar of a hardware
/// keyboard). Lock is the app's, the rest belong to the window in front.
struct FigLockCommands: Commands {
    let environment: AppEnvironment
    private var actions: VaultActions? { WindowActions.shared.focused }

    var body: some Commands {
        CommandGroup(replacing: .newItem) {
            Button("New Item") {
                actions?.newItem()
            }
            .keyboardShortcut("n", modifiers: .command)
            .disabled(actions == nil)
            Button("New Item Menu") {
                actions?.openAddMenu()
            }
            .keyboardShortcut("n", modifiers: [.command, .shift])
            .disabled(actions == nil)
            Button("Lock FigLock") { environment.lock.lock() }
                .keyboardShortcut("l", modifiers: .command)
                .disabled(!environment.lock.isUnlocked)
        }
        CommandGroup(replacing: .appSettings) {
            Button("Settings...") { actions?.openSettings() }
                .keyboardShortcut(",", modifiers: .command)
                .disabled(actions == nil)
        }
        CommandGroup(after: .textEditing) {
            Button("Edit Item") {
                actions?.edit?()
            }
            .disabled(actions?.edit == nil)
        }
        CommandGroup(after: .pasteboard) {
            Button("Copy Password") { actions?.copyPassword?() }
                .keyboardShortcut("c", modifiers: [.command, .shift])
                .disabled(actions?.copyPassword == nil)
            Button("Copy Username") { actions?.copyUsername?() }
                .keyboardShortcut("u", modifiers: [.command, .shift])
                .disabled(actions?.copyUsername == nil)
        }
    }
}

/// The actions of one window, built from its navigation model and the items of this unlock.
@MainActor
func vaultActions(
    navigation: VaultNavigation, browser: VaultBrowser?, copier: ClipboardCopier, canEdit: Bool
) -> VaultActions {
    let item = navigation.selectedItemId.flatMap { browser?.item(id: $0) }
    let live = (item?.isDeleted == false) ? item : nil
    return VaultActions(
        newItem: {
            if canEdit { navigation.creatingKind = .login }
        },
        openAddMenu: {
            if canEdit { navigation.showsAddMenu = true }
        },
        find: {
            navigation.showsSettings = false
            navigation.requestSearch()
        },
        openSettings: { navigation.showsSettings = true },
        edit: canEdit && live != nil ? { navigation.isEditing = true } : nil,
        copyPassword: live?.copyableSecretField.map { field in
            {
                guard let live, let value = try? browser?.session.revealField(itemId: live.id, field: field)
                else { return }
                copier.copy(value, key: live.id + field)
            }
        },
        copyUsername: live?.copyableUsername.map { name in
            {
                guard let live else { return }
                copier.copy(name, key: live.id + "row0")
            }
        },
        revision: "\(live?.id ?? "-")\(canEdit)\(live?.copyableSecretField ?? "-")\(live?.copyableUsername ?? "-")")
}

/// Find and Edit as shortcuts of the window itself. The menu bar items of the same names carry no key: on
/// an iPad the system's own Find, Use Selection for Find commands hold Cmd+F and Cmd+E and
/// swallow them before a menu command can run, while a shortcut on a view in the window reaches the app first.
struct WindowShortcuts: View {
    let actions: VaultActions

    var body: some View {
        Group {
            Button("Find") { actions.find() }.keyboardShortcut("f", modifiers: .command)
            Button("Edit Item") { actions.edit?() }
                .keyboardShortcut("e", modifiers: .command).disabled(actions.edit == nil)
        }
        .frame(width: 0, height: 0)
        .opacity(0)
        .accessibilityHidden(true)
    }
}
