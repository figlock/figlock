import Shared
import SwiftUI

/// What the app is built from: the App Group container, the shared keychain group and the lock.
@MainActor
final class AppEnvironment {
    static let appGroup = "group.com.figlock.ios"
    /// The keychain group is `<team id prefix>com.figlock.ios.shared`. The prefix comes from the signing team and
    /// is not known to the code, so `nil` means the first group of the app's entitlement, which is that one.
    static let keychainGroup: String? = nil

    let vault: LocalVault
    let lock: AppLock
    let keeper: SecretKeyKeeper
    let onboarding: Onboarding
    let identitySync: CredentialIdentitySync
    let autofill: AutofillSetup
    let drive: DriveConnection
    let sync: SyncModel
    let settings: SettingsContext
    let appearance: AppearanceModel
    /// Set when the App Group container cannot be reached; the app then shows this instead of working elsewhere.
    let startupError: String?
    /// The browser, writer and copier of the current unlock (ADR-0048 decision 4), built once when the vault
    /// unlocks and dropped when it locks.
    private var unlocked: UnlockedVault?

    /// The vault of the current unlocked session, built on first use. A new unlock has a new session, so it gets a
    /// new one; nil while locked.
    func unlockedVault() -> UnlockedVault? {
        guard let session = lock.session else { return nil }
        if let unlocked, unlocked.session === session { return unlocked }
        unlocked?.copier.clearNow()
        let fresh = UnlockedVault(session: session, vault: vault, sync: sync, identitySync: identitySync)
        unlocked = fresh
        return fresh
    }

    /// The vault locked: forget what it held and take a copied secret off the pasteboard.
    func endUnlockedVault() {
        unlocked?.copier.clearNow()
        unlocked = nil
    }

    /// The Secure Enclave key, or in a debug build a fake one when the launch asks for it (`DebugFaceIDChip`).
    private static func quickUnlockChip() -> any QuickUnlockChip {
        #if DEBUG
            if let fake = DebugFaceIDChip.fromLaunch() { return fake }
        #endif
        return SecureEnclaveChip(accessGroup: keychainGroup)
    }

    init() {
        var failure: String?
        var container: VaultContainer
        do {
            container = try VaultContainer.appGroup(Self.appGroup)
            try container.prepare()
        } catch {
            container = VaultContainer(
                root: FileManager.default.temporaryDirectory.appendingPathComponent("unavailable"))
            failure = "FigLock cannot reach its storage. Restart the app, or reinstall it if this stays."
        }
        startupError = failure
        vault = LocalVault(container: container, access: failure == nil ? .readWrite : .readOnly)
        keeper = SecretKeyKeeper(store: KeychainSecretStore(accessGroup: Self.keychainGroup), container: container)
        let quick = QuickUnlock(container: container, chip: Self.quickUnlockChip())
        let identitySync = CredentialIdentitySync()
        self.identitySync = identitySync
        #if DEBUG
            autofill = AutofillSetup(
                status: DebugAutofillStatus.fromLaunch() ?? SystemAutofillStatus(), identities: identitySync)
        #else
            autofill = AutofillSetup(identities: identitySync)
        #endif
        let driveSecrets = KeychainSecretStore(accessGroup: Self.keychainGroup)
        onboarding = Onboarding(
            vault: vault, keeper: keeper, quick: quick, identities: identitySync, driveGrants: driveSecrets)
        drive = DriveConnection(store: driveSecrets)
        sync = SyncModel(vault: vault, keeper: keeper, drive: drive)
        BackgroundSync.model = sync
        let deviceSettings = DeviceSettings(container: container)
        lock = AppLock(
            vault: vault,
            keeper: keeper,
            quick: quick,
            deviceName: UIDevice.current.name,
            autoLockAfter: deviceSettings.autoLock.seconds)
        appearance = AppearanceModel(settings: deviceSettings)
        settings = SettingsContext(
            lock: lock, service: SettingsService(vault: vault, keeper: keeper), settings: deviceSettings,
            onboarding: onboarding, drive: drive, sync: sync,
            appearance: appearance, autofill: autofill)
        #if DEBUG
            DebugSeed.freshIfRequested(self)
            DebugSeed.seedIfRequested(self, quick: quick)
            DebugSeed.seedRecoveryIfRequested(self)
            DebugSeed.remotesIfRequested(self)
            DebugSeed.otherVaultIfRequested(self)
            DebugSeed.unlockIfRequested(self)
        #endif
    }
}

#if DEBUG
    /// Debug builds only: `-figlock-autofill-on` and `-figlock-autofill-off` fix what the app believes about the
    /// system AutoFill switch, so UI tests can see both states without touching iOS Settings.
    enum DebugAutofillStatus {
        static func fromLaunch() -> FixedAutofillStatus? {
            let arguments = ProcessInfo.processInfo.arguments
            if arguments.contains("-figlock-autofill-on") { return FixedAutofillStatus(enabled: true) }
            if arguments.contains("-figlock-autofill-off") { return FixedAutofillStatus(enabled: false) }
            return nil
        }
    }
#endif
