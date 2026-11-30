import FigLockFFI
import Foundation
import Testing

@testable import Shared

/// FIG-321: two devices of one vault end up with the same device list, and a device that was revoked cannot come
/// back as the entry it had. Every credential is generated for these tests.
@MainActor
private func joinAsNewDevice(
    _ seeded: SeededVault, name: String, replacing old: String? = nil, keys: DeviceKeysHandle? = nil
) throws -> (keys: DeviceKeysHandle, record: Data?) {
    let keys = try keys ?? DeviceKeysHandle.generate()
    if let old { try keys.setReplaces(oldId: old) }
    let store = try seeded.vault.openStore()
    let records = try store.list(prefix: "devices/").map { try store.get(path: $0.path) }
    let outcome = try unlockVault(
        vaultJson: try store.get(path: "vault.json"), password: SeededVault.password, secretKey: seeded.secretKey,
        device: keys, deviceName: name, deviceRecords: records, nowMs: 1_800_000_900_000)
    if let record = outcome.newDeviceRecord {
        try store.putNew(path: "devices/\(keys.deviceId()).json", bytes: record)
    }
    outcome.session.lock()
    return (keys, outcome.newDeviceRecord)
}

@MainActor
@Test func aDeviceThatJoinedOnAnotherDeviceShowsUpAfterTheNextReloadWithoutUnlockingAgain() async throws {
    let seeded = try SeededVault.make([("login", [("title", "Fastmail")])])
    defer { seeded.cleanup() }
    let browser = await seeded.browser()
    #expect(try seeded.session.devices().count == 1)

    _ = try joinAsNewDevice(seeded, name: "Test iPad")
    #expect(try seeded.session.devices().count == 1, "nothing has told this session yet")

    await browser.reload()
    let names = try seeded.session.devices().map(\.name)
    #expect(names.count == 2 && names.contains("Test iPad"))
}

@MainActor
@Test func aRevokedDeviceThatJoinsAgainWithNewKeysShowsOnceAsLiveAndOnceAsRevokedOnBothDevices() async throws {
    let seeded = try SeededVault.make([("login", [("title", "Fastmail")])])
    defer { seeded.cleanup() }
    let browser = await seeded.browser()
    let ipad = try joinAsNewDevice(seeded, name: "Test iPad")
    await browser.reload()
    let oldId = ipad.keys.deviceId()

    // The iPhone revokes the iPad and stores the files the way Settings does.
    let files = try seeded.session.revokeDevice(
        deviceId: oldId, password: SeededVault.password, secretKey: seeded.secretKey, nowMs: 1_800_000_800_000)
    try SettingsService.write(files, to: try seeded.vault.openStore())

    // The revoked keys cannot make a record again (ADR-0044 decision 5): the iPad is not a device any more.
    let again = try joinAsNewDevice(seeded, name: "Test iPad", keys: ipad.keys)
    #expect(again.record == nil)

    // Added again from the same Drive, the iPad has new keys and says which entry it replaces.
    let rejoined = try joinAsNewDevice(seeded, name: "Test iPad", replacing: oldId)
    #expect(rejoined.record != nil)
    await browser.reload()

    let rows = DeviceList.rows(entries: try seeded.session.devices(), nicknames: [:])
    let live = rows.filter { !$0.isRevoked }
    let revoked = rows.filter(\.isRevoked)
    #expect(live.map(\.displayName).sorted() == ["Test iPad", "Test iPhone"])
    #expect(live.first { $0.displayName == "Test iPad" }?.id == rejoined.keys.deviceId())
    #expect(revoked.map(\.id) == [oldId], "the old entry stays revoked and is never live again")
}
