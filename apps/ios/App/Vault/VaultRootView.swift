import FigLockFFI
import Shared
import SwiftUI

/// The unlocked app. On regular width (an iPad window that is wide enough) it is the three column split view; on
/// compact width (an iPhone, Split View 1/3, Slide Over) it is the phone's tabs and stack (ADR-0048 decision 2).
/// The window can cross that line at any time, so what the person is looking at lives in a `VaultNavigation` that both
/// layouts read and write. The items, the writer and the copied value belong to the unlock (`UnlockedVault`), not to
/// this view, and go away when the vault locks.
struct VaultRootView: View {
    let unlocked: UnlockedVault
    let sync: SyncModel

    @State private var navigation = VaultNavigation()
    @Environment(\.horizontalSizeClass) private var sizeClass

    private var windowActions: VaultActions {
        vaultActions(
            navigation: navigation, browser: unlocked.browser, copier: unlocked.copier,
            canEdit: unlocked.activeEditor != nil)
    }

    var body: some View {
        Group {
            if sizeClass == .regular {
                VaultSplitView(unlocked: unlocked, navigation: navigation, sync: sync)
            } else {
                VaultCompactView(unlocked: unlocked, navigation: navigation, sync: sync)
            }
        }
        .tint(FLColor.primary)
        .safeAreaInset(edge: .top, spacing: 0) {
            if let removedAt = unlocked.browser?.removedAt { RemovedDeviceBanner(removedAt: removedAt) }
        }
        // Above the stack, not on the list: a pushed detail screen takes its environment from the stack, so the
        // item actions (edit, delete) only see the editor from here.
        .environment(unlocked.activeEditor)
        .environment(navigation)
        .modifier(
            PublishesVaultActions(
                actions: windowActions, window: ObjectIdentifier(navigation))
        )
        .background { WindowShortcuts(actions: windowActions) }
        .task { await unlocked.load() }
        .modifier(AutofillOffer())
        .modifier(WhatsNewCard())
        // A sync finished: items it covered are no longer "not synced".
        .onChange(of: sync.rows) { unlocked.editor?.refreshUnsynced() }
        // A sync that brought files in: read the log again.
        .onChange(of: sync.changeCount) { Task { await unlocked.browser?.reload() } }
        // An item that is gone (deleted on another device) cannot stay selected.
        .onChange(of: unlocked.browser?.items.map(\.id)) {
            if let browser = unlocked.browser { navigation.clearSelectionIfMissing(in: browser) }
        }
    }
}

/// The iPhone layout: Vault and Settings tabs, each a stack. The stack's path is the navigation model's selected
/// item, so a window that was wide and went narrow shows the item it had open.
private struct VaultCompactView: View {
    let unlocked: UnlockedVault
    @Bindable var navigation: VaultNavigation
    let sync: SyncModel

    private var path: Binding<[String]> {
        Binding(
            get: { navigation.selectedItemId.map { [$0] } ?? [] },
            set: { navigation.selectedItemId = $0.last })
    }

    private enum Tabs: Hashable { case vault, settings }

    /// The tab is the window's "Settings is open" state, so Cmd+, and Cmd+F switch it from the keyboard.
    private var tab: Binding<Tabs> {
        Binding(
            get: { navigation.showsSettings ? .settings : .vault },
            set: { navigation.showsSettings = $0 == .settings })
    }

    var body: some View {
        let browser = unlocked.browser
        TabView(selection: tab) {
            Tab("Vault", systemImage: "lock", value: Tabs.vault) {
                NavigationStack(path: path) {
                    if let browser {
                        VaultListView(browser: browser, navigation: navigation, copier: unlocked.copier, sync: sync)
                    } else {
                        ProgressView().frame(maxWidth: .infinity, maxHeight: .infinity).background(FLColor.bg)
                    }
                }
            }
            Tab("Settings", systemImage: "gearshape", value: Tabs.settings) {
                NavigationStack { SettingsTab(browser: browser, copier: unlocked.copier) }
            }
        }
    }
}

/// Shown on every screen of a device that was removed from the vault: the message from the spec and the way out. The
/// copy on this phone stays readable (FIG-318).
private struct RemovedDeviceBanner: View {
    let removedAt: Date
    @Environment(\.settingsContext) private var context
    @State private var confirming = false
    @State private var failed = false

    var body: some View {
        VStack(alignment: .leading, spacing: FLSpace.s2) {
            Label {
                Text(RemovedDevice.message(removedAt: removedAt)).font(FLFont.ui(FLText.sm))
                    .foregroundStyle(FLColor.text).fixedSize(horizontal: false, vertical: true)
            } icon: {
                Image(systemName: "exclamationmark.triangle.fill").foregroundStyle(FLColor.danger)
            }
            Button("Remove vault from this \(DeviceNoun.current)") { confirming = true }
                .buttonStyle(SecondaryActionStyle()).accessibilityIdentifier("removed-device-remove")
        }
        .padding(FLSpace.s3)
        .frame(maxWidth: .infinity, alignment: .leading)
        .background(FLColor.surface)
        .accessibilityElement(children: .contain).accessibilityIdentifier("removed-device-banner")
        .alert("Remove this vault from this \(DeviceNoun.current)?", isPresented: $confirming) {
            Button("Cancel", role: .cancel) {}
            Button("Remove vault", role: .destructive) {
                do { try context?.finishRemoval() } catch { failed = true }
            }
        } message: {
            Text(
                "This removes the vault, its keys and \(Biometry.current.name) from this \(DeviceNoun.current). Your synced copies are not deleted. To join again, choose Join my vault by pairing and enter a new invite code."
            )
        }
        .alert("Could not remove the vault", isPresented: $failed) {
            Button("OK", role: .cancel) {}
        } message: {
            Text("Try again.")
        }
    }
}
