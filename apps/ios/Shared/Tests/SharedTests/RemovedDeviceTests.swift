import FigLockFFI
import Foundation
import Testing

@testable import Shared

/// FIG-318: a phone whose device id shows up in a synced `vault.json` revoked list stops writing and says why.
/// The file is edited by hand here: the phone cannot verify its signature without a full unlock, so the list is
/// only a hint that stops writes, and that is what these tests check.
@MainActor
private func removeThisDevice(_ seeded: SeededVault, atMs: UInt64) throws {
    let store = try seeded.vault.openStore()
    var json = try #require(
        JSONSerialization.jsonObject(with: try store.get(path: "vault.json")) as? [String: Any])
    json["revoked"] = [
        ["device_id": try seeded.session.deviceId(), "revoked_at": [atMs, 0], "epoch": 2]
    ]
    try store.putReplace(
        path: "vault.json", bytes: try JSONSerialization.data(withJSONObject: json))
}

@MainActor
@Test func aPhoneThatSeesItsOwnRevocationStopsWritingAndKeepsReading() async throws {
    let seeded = try SeededVault.make([("login", [("title", "Fastmail")])])
    defer { seeded.cleanup() }
    let browser = await seeded.browser()
    let store = try seeded.vault.openStore()
    let editor = VaultEditor(
        browser: browser, store: store, pending: PendingSync(container: seeded.container),
        lastSyncMs: { nil }, now: { SeededVault.tick() })
    #expect(browser.removedAt == nil)

    try removeThisDevice(seeded, atMs: 1_800_000_500_000)
    await browser.reload()

    #expect(browser.removedAt == Date(timeIntervalSince1970: 1_800_000_500))
    var draft = ItemDraft(kind: .login)
    draft.title = "After"
    let before = try store.list(prefix: "log/").count
    await #expect(throws: EditFailure.self) { _ = try await editor.create(draft) }
    await #expect(throws: EditFailure.self) { try await editor.delete(id: seeded.itemIds[0]) }
    #expect(try store.list(prefix: "log/").count == before, "nothing was written")
    #expect(browser.items.map(\.id) == seeded.itemIds, "reading still works")
}

@Test func theRemovedMessageNamesTheDateAndTheWayOut() {
    let text = RemovedDevice.message(removedAt: Date(timeIntervalSince1970: 1_800_000_500))
    #expect(text.hasPrefix("This device was removed from the vault on "))
    #expect(text.contains("Changes made here are no longer accepted."))
    #expect(text.contains("join again with a new invite"))
    #expect(RemovedDevice.message(removedAt: nil).hasPrefix("This device was removed from the vault."))
}
