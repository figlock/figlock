import FigLockFFI
import Foundation
import Shared

/// Test fixture for the AutoFill extension (FIG-429): `-figlock-publish-demo` writes a made-up vault, its device keys
/// and a Touch ID quick unlock key into the shared container and keychain group, which is what the desktop app's
/// publisher does with the real vault (ADR-0057). Nothing here is a real secret.
enum DemoPublisher {
    static let password = "demo-password-1"

    static func run() -> String {
        do {
            let container = try VaultContainer.appGroup(AutofillShared.group)
            try? FileManager.default.removeItem(at: container.root.appendingPathComponent("vault"))
            try? FileManager.default.removeItem(at: container.root.appendingPathComponent("device"))
            try container.prepare()
            let local = LocalVault(container: container, access: .readWrite)
            let created = try createVault(
                password: password, deviceName: "Demo Mac", kdf: minimumKdfSettings(),
                nowMs: UInt64(Date().timeIntervalSince1970 * 1000))
            let store = try local.openStore()
            try store.putNew(path: "vault.json", bytes: created.vaultJson())
            let keys = created.deviceKeys()
            try store.putNew(path: "devices/\(keys.deviceId()).json", bytes: created.deviceRecord())
            let writer = try created.takeSession()
            let now = UInt64(Date().timeIntervalSince1970 * 1000)
            let logins: [(String, String, String, String)] = [
                ("Example", "test@example.com", "https://example.com", "demo-pass-example-1"),
                ("GitHub", "mira@example.com", "https://github.com", "demo-pass-github-2"),
                ("Spotify", "mira@example.com", "https://accounts.spotify.com", "demo-pass-spotify-3"),
            ]
            for (offset, login) in logins.enumerated() {
                _ = try writer.addItem(
                    itemType: "login", vault: "personal",
                    fields: [
                        FieldInput(name: "title", value: login.0), FieldInput(name: "username", value: login.1),
                        FieldInput(name: "url/a1", value: login.2), FieldInput(name: "password", value: login.3),
                    ], nowMs: now + UInt64(offset))
            }
            if let file = try writer.commit() { try store.putNew(path: file.path, bytes: file.bytes) }
            writer.lock()
            try local.markVaultPresent()
            guard case .ready(let id, _) = local.status() else { return "vault not ready" }
            let keeper = SecretKeyKeeper(
                store: KeychainSecretStore(accessGroup: AutofillShared.group, service: AutofillShared.service),
                container: container)
            try keeper.saveDeviceKeys(keys, vaultId: id)
            let chip = MacBlobChip(
                blobFile: container.deviceFolder.appendingPathComponent("quick-unlock.qk"), canCreate: true)
            let key = try deriveUnlockKey(
                vaultJson: created.vaultJson(), password: password, secretKey: created.secretKeyText())
            try QuickUnlock(container: container, chip: chip).enable(key: key, vaultId: id, deviceId: keys.deviceId())
            return "published \(logins.count) logins"
        } catch {
            return "publish failed: \(error)"
        }
    }
}
