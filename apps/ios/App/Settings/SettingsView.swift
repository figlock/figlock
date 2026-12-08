import Shared
import SwiftUI

/// The entry from the vault list: a gear in the navigation bar that opens Settings.
/// The Settings tab: the settings list once the context is in the environment.
struct SettingsTab: View {
    @Environment(\.settingsContext) private var context
    /// The loaded vault, for the screens that open an item (Password health). Nil until it has loaded.
    let browser: VaultBrowser?
    let copier: ClipboardCopier

    var body: some View {
        if let context { SettingsView(context: context, browser: browser, copier: copier) }
    }
}

/// Settings (`design/prototypes/ios`, "settings"), grouped as on the Mac app: General, This vault and More (FIG-353).
struct SettingsView: View {
    let context: SettingsContext
    let browser: VaultBrowser?
    let copier: ClipboardCopier

    /// Whether the App Store has a newer FigLock (FIG-348). Looked up at most once a day.
    @State private var appUpdate = AppUpdateModel(
        installed: Bundle.main.infoDictionary?["CFBundleShortVersionString"] as? String ?? "0")
    @Environment(\.openURL) private var openURL

    var body: some View {
        List {
            // Only while a newer version is listed; it is not there when the app is current.
            if let listing = appUpdate.available {
                Section {
                    Button {
                        openURL(listing.url)
                    } label: {
                        SettingsRow(
                            symbol: "arrow.down.circle", title: "Update FigLock", value: listing.version)
                    }
                    .accessibilityIdentifier("settings-update")
                } header: {
                    FLSectionHeader("App")
                } footer: {
                    Text("Opens FigLock in the App Store.")
                }
                .flTileRows()
            }

            // Only while FigLock is not a password provider; it goes away once the person turns it on (FIG-324).
            if context.autofill.needsSetup {
                Section {
                    Button {
                        Task { await context.autofill.openSystemSettings() }
                    } label: {
                        SettingsRow(symbol: "key.viewfinder", title: "Turn on AutoFill", value: "Off")
                    }
                    .accessibilityIdentifier("settings-autofill")
                } header: {
                    FLSectionHeader("AutoFill")
                } footer: {
                    Text("Fill your logins in Safari and other apps.")
                }
                .flTileRows()
            }

            Section {
                NavigationLink {
                    AppearanceView(context: context)
                } label: {
                    SettingsRow(
                        symbol: "circle.lefthalf.filled", title: "Appearance",
                        value: context.appearance.option.title)
                }
                .accessibilityIdentifier("settings-appearance")
                NavigationLink {
                    AutoLockView(context: context)
                } label: {
                    SettingsRow(
                        symbol: "clock", title: "Auto-lock",
                        value: AutoLockOption.from(
                            seconds: context.lock.autoLockAfter
                        ).title)
                }
                .accessibilityIdentifier("settings-auto-lock")
                NavigationLink {
                    FaceIDView(context: context)
                } label: {
                    SettingsRow(
                        symbol: Biometry.current.symbol, title: Biometry.current.name,
                        value: FaceIDView.summary(context.lock))
                }
                .accessibilityIdentifier("settings-face-id")
            } header: {
                FLSectionHeader("General")
            }
            .flTileRows()

            Section {
                NavigationLink {
                    SecurityView(context: context)
                } label: {
                    SettingsRow(symbol: "shield", title: "Security")
                }
                .accessibilityIdentifier("settings-security")
                if let browser {
                    NavigationLink {
                        PasswordHealthView(browser: browser, copier: copier)
                    } label: {
                        SettingsRow(symbol: "checkmark.shield", title: "Password health")
                    }
                    .accessibilityIdentifier("settings-password-health")
                }
                NavigationLink {
                    DevicesView(context: context)
                } label: {
                    SettingsRow(symbol: "laptopcomputer.and.iphone", title: "Devices")
                }
                NavigationLink {
                    SyncSettingsView(context: context)
                } label: {
                    SettingsRow(
                        symbol: "arrow.triangle.2.circlepath", title: "Sync",
                        value: context.sync.summary)
                }
                NavigationLink {
                    ImportView()
                } label: {
                    SettingsRow(symbol: "square.and.arrow.down", title: "Import")
                }
                .accessibilityIdentifier("settings-import")
                NavigationLink {
                    ExportView(context: context, browser: browser)
                } label: {
                    SettingsRow(symbol: "square.and.arrow.up", title: "Export")
                }
                .accessibilityIdentifier("settings-export")
            } header: {
                FLSectionHeader("This vault")
            }
            .flTileRows()

            Section {
                NavigationLink {
                    RemoveVaultView(context: context)
                } label: {
                    SettingsRow(symbol: "trash", title: "Remove this vault")
                }
                .accessibilityIdentifier("settings-remove")
                NavigationLink {
                    AboutView()
                } label: {
                    SettingsRow(symbol: "info.circle", title: "About FigLock")
                }
                .accessibilityIdentifier("about-figlock")
                Button {
                    context.lock.lock()
                } label: {
                    SettingsRow(symbol: "lock", title: "Lock")
                }
                .accessibilityIdentifier("settings-lock")
            } header: {
                FLSectionHeader("More")
            }
            .flTileRows()
        }
        .flTileList()
        .navigationTitle("Settings")
        .task { await appUpdate.refreshIfDue() }
    }
}

/// One row of a settings list: an icon tile, a title, and what it is set to or a line under it.
struct SettingsRow: View {
    let symbol: String
    let title: String
    var value: String?
    var detail: String?
    var destructive = false

    var body: some View {
        HStack(spacing: FLSpace.s3) {
            FLIconTile(symbol: symbol, destructive: destructive)
            VStack(alignment: .leading, spacing: 2) {
                Text(title).font(FLFont.ui(FLRowText.title)).foregroundStyle(
                    destructive ? FLColor.danger : FLColor.text)
                if let detail {
                    Text(detail).font(FLFont.ui(FLRowText.subtitle, relativeTo: .subheadline))
                        .foregroundStyle(FLColor.textSecondary)
                }
            }
            Spacer(minLength: FLSpace.s2)
            if let value {
                Text(value).font(FLFont.ui(FLRowText.title, relativeTo: .body)).foregroundStyle(
                    FLColor.textSecondary)
            }
        }
        .padding(.vertical, FLRow.verticalPadding)
        .frame(minHeight: FLSize.controlHeightLg)
        .accessibilityElement(children: .combine)
    }
}

struct AutoLockView: View {
    let context: SettingsContext

    @State private var selected: AutoLockOption
    @State private var failed = false

    init(context: SettingsContext) {
        self.context = context
        _selected = State(initialValue: AutoLockOption.from(seconds: context.lock.autoLockAfter))
    }

    var body: some View {
        List {
            Section {
                ForEach(AutoLockOption.allCases) { option in
                    Button {
                        choose(option)
                    } label: {
                        HStack {
                            Text(option.title).font(FLFont.ui(FLRowText.title)).foregroundStyle(FLColor.text)
                            Spacer()
                            if option == selected {
                                Image(systemName: "checkmark").foregroundStyle(FLColor.primary)
                                    .accessibilityHidden(true)
                            }
                        }
                        .frame(minHeight: FLSize.controlHeightLg)
                    }
                    .accessibilityAddTraits(option == selected ? .isSelected : [])
                }
            } footer: {
                Text("Locks after you leave the app for this long.")
            }
            .flTileRows()
            if failed {
                Notice(text: "Could not save. Try again.", isError: true)
                    .listRowBackground(Color.clear)
            }
        }
        .font(FLFont.ui(FLText.md))
        .flTileList()
        .navigationTitle("Auto-lock")
        .navigationBarTitleDisplayMode(.inline)
    }

    private func choose(_ option: AutoLockOption) {
        do {
            try context.settings.setAutoLock(option)
            context.lock.autoLockAfter = option.seconds
            selected = option
            failed = false
        } catch {
            failed = true
        }
    }
}

/// Appearance: follow the system, or always light or always dark.
struct AppearanceView: View {
    let context: SettingsContext
    @State private var failed = false

    var body: some View {
        List {
            Section {
                ForEach(AppearanceOption.allCases) { option in
                    Button {
                        failed = !context.appearance.choose(option)
                    } label: {
                        HStack {
                            Text(option.title).font(FLFont.ui(FLRowText.title)).foregroundStyle(FLColor.text)
                            Spacer()
                            if option == context.appearance.option {
                                Image(systemName: "checkmark").foregroundStyle(FLColor.primary)
                                    .accessibilityHidden(true)
                            }
                        }
                        .frame(minHeight: FLSize.controlHeightLg)
                    }
                    .accessibilityIdentifier("appearance-\(option.rawValue)")
                    .accessibilityAddTraits(option == context.appearance.option ? .isSelected : [])
                }
            } footer: {
                Text("System follows the light or dark setting of this \(DeviceNoun.current).")
            }
            .flTileRows()
            if failed {
                Notice(text: "Could not save. Try again.", isError: true)
                    .listRowBackground(Color.clear)
            }
        }
        .flTileList()
        .navigationTitle("Appearance")
        .navigationBarTitleDisplayMode(.inline)
    }
}

/// Remove this vault: from this device only, or from everywhere. Two separate actions, as on the Mac app.
struct RemoveVaultView: View {
    let context: SettingsContext

    @State private var confirmingRemoval = false
    @State private var removalFailed = false
    @State private var deletingEverywhere = false

    var body: some View {
        List {
            Section {
                Button(role: .destructive) {
                    confirmingRemoval = true
                } label: {
                    SettingsRow(
                        symbol: "rectangle.portrait.and.arrow.right", title: "Remove from this \(DeviceNoun.current)",
                        destructive: true)
                }
                .tint(FLColor.danger)
                .accessibilityIdentifier("settings-remove-here")
            } footer: {
                FLSectionFooter("Your items stay in your sync places and on your other devices.")
            }
            .flTileRows()

            Section {
                Button(role: .destructive) {
                    deletingEverywhere = true
                } label: {
                    SettingsRow(symbol: "trash", title: "Delete everywhere", destructive: true)
                }
                .tint(FLColor.danger)
                .accessibilityIdentifier("settings-delete-everywhere")
            } footer: {
                FLSectionFooter(
                    "Permanently deletes the vault from this \(DeviceNoun.current), Google Drive and iCloud Drive. This cannot be undone."
                )
            }
            .flTileRows()
        }
        .flTileList()
        .navigationTitle("Remove this vault")
        .navigationBarTitleDisplayMode(.inline)
        .alert(removalTitle, isPresented: $confirmingRemoval) {
            Button("Cancel", role: .cancel) {}
            Button("Remove from this \(DeviceNoun.current)", role: .destructive) { remove() }
        } message: {
            Text(
                "This removes the vault, its keys and \(Biometry.current.name) from this \(DeviceNoun.current). Your synced copies are not deleted. To add it again you need your Secret Key and password."
            )
        }
        .sheet(isPresented: $deletingEverywhere) {
            DeleteEverywhereSheet(context: context)
        }
        .alert("Could not remove the vault", isPresented: $removalFailed) {
            Button("OK", role: .cancel) {}
        } message: {
            Text("Try again.")
        }
    }

    private var removalTitle: String {
        "Remove \u{201C}\(SettingsService.vaultName)\u{201D} from this \(DeviceNoun.current)?"
    }

    private func remove() {
        do {
            try context.finishRemoval()
        } catch {
            removalFailed = true
        }
    }
}
