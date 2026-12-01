import FigLockFFI
import Foundation
import Testing

@testable import Shared

/// FIG-326: a phone that is already in the vault adds another device. The new device is played through the same
/// exported API the onboarding uses; the storage is a folder store in a temporary directory. Values are generated.
@MainActor
private struct Pairing {
    let seeded: SeededVault
    let remote: any BlobStoreFfi
    let remoteRoot: URL
    let now: @Sendable () -> Date

    static func make() throws -> Pairing {
        let seeded = try SeededVault.make([("login", [("title", "Fastmail")])])
        let root = FileManager.default.temporaryDirectory
            .appendingPathComponent("figlock-remote-\(UUID().uuidString)", isDirectory: true)
        try FileManager.default.createDirectory(at: root, withIntermediateDirectories: true)
        let store = try FolderStore.open(path: root.path)
        let moment = Date(timeIntervalSince1970: 1_800_000_000 + 2_000)
        return Pairing(seeded: seeded, remote: store, remoteRoot: root, now: { moment })
    }

    func cleanup() {
        seeded.cleanup()
        try? FileManager.default.removeItem(at: remoteRoot)
    }

    func later(_ seconds: TimeInterval) -> @Sendable () -> Date {
        let moment = now().addingTimeInterval(seconds)
        return { moment }
    }

    /// The new device reads the invite from the storage with the code and leaves its request there.
    func join(code: String, name: String, keys: DeviceKeysHandle? = nil) throws -> JoinStart {
        let vaultJson = try remote.get(path: "vault.json")
        let path = try invitePath(code: code, vaultJson: vaultJson)
        let inv = try remote.get(path: path)
        let start = try startJoin(
            code: code, inviteBytes: inv, device: try keys ?? DeviceKeysHandle.generate(), deviceName: name,
            nowMs: UInt64(now().timeIntervalSince1970 * 1000))
        try remote.putNew(path: start.request.path, bytes: start.request.bytes)
        return start
    }

    func seedRemote() throws {
        let local = try seeded.vault.openStore()
        for entry in try local.list(prefix: "") {
            try remote.putNew(path: entry.path, bytes: try local.get(path: entry.path))
        }
    }
}

@MainActor
@Test func aPhoneInvitesApprovesAndTheNewDeviceJoins() async throws {
    let pairing = try Pairing.make()
    defer { pairing.cleanup() }
    try pairing.seedRemote()
    let invite = try DeviceInvite.open(session: pairing.seeded.session, remote: pairing.remote, now: pairing.now)
    #expect(invite.code.count == 24)
    #expect(invite.qrRows.count >= 21)
    #expect(invite.qrRows.allSatisfy { $0.count == invite.qrRows.count })
    #expect(invite.expiresAt > pairing.now())
    #expect(try invite.checkForRequest() == nil)

    let start = try pairing.join(code: invite.code, name: "Test iPad")
    let request = try #require(try invite.checkForRequest())
    #expect(request.deviceName == "Test iPad")
    #expect(request.fingerprint == start.handle.fingerprint())

    try invite.approve(secretKey: pairing.seeded.secretKey)
    // The inbox is cleaned and the answer and the record are in the storage.
    #expect(try pairing.remote.list(prefix: "inbox/").map(\.path) == [start.handle.responsePath()])
    let records = try pairing.remote.list(prefix: "devices/").compactMap { try? pairing.remote.get(path: $0.path) }
    let outcome = try start.handle.finish(
        response: try pairing.remote.get(path: start.handle.responsePath()),
        vaultJson: try pairing.remote.get(path: "vault.json"),
        records: records, password: SeededVault.password, nowMs: UInt64(pairing.now().timeIntervalSince1970 * 1000) + 5)
    #expect(outcome.secretKeyText == pairing.seeded.secretKey)
    #expect(try pairing.seeded.session.devices().count == 2)
}

@MainActor
@Test func aStrangersFileInTheInboxIsDeletedAndDoesNotEndTheInvite() async throws {
    let pairing = try Pairing.make()
    defer { pairing.cleanup() }
    try pairing.seedRemote()
    let invite = try DeviceInvite.open(session: pairing.seeded.session, remote: pairing.remote, now: pairing.now)
    let reqPath = try #require(
        try pairing.remote.list(prefix: "inbox/").first { $0.path.hasSuffix(".inv") }
    ).path.replacingOccurrences(of: ".inv", with: ".req")
    try pairing.remote.putNew(path: reqPath, bytes: Data(repeating: 7, count: 200))
    #expect(try invite.checkForRequest() == nil)
    #expect(throws: StoreFailure.self) { _ = try pairing.remote.get(path: reqPath) }
    let start = try pairing.join(code: invite.code, name: "Test iPad")
    #expect(try invite.checkForRequest()?.deviceName == "Test iPad")
    _ = start
}

@MainActor
@Test func anInviteExpiresAfterTenMinutesAndEndingItCleansTheInbox() async throws {
    let pairing = try Pairing.make()
    defer { pairing.cleanup() }
    try pairing.seedRemote()
    let clock = ClockBox(pairing.now())
    let invite = try DeviceInvite.open(session: pairing.seeded.session, remote: pairing.remote, now: { clock.date })
    #expect(try pairing.remote.list(prefix: "inbox/").count == 1)
    clock.date = pairing.now().addingTimeInterval(11 * 60)
    #expect(invite.isExpired)
    #expect(throws: DeviceInvite.Failure.expired) { _ = try invite.checkForRequest() }
    invite.end()
    #expect(try pairing.remote.list(prefix: "inbox/").isEmpty)
}

@MainActor
@Test func approvingNeedsAnOpenedRequestAndAWellFormedSecretKey() async throws {
    let pairing = try Pairing.make()
    defer { pairing.cleanup() }
    try pairing.seedRemote()
    let invite = try DeviceInvite.open(session: pairing.seeded.session, remote: pairing.remote, now: pairing.now)
    #expect(throws: DeviceInvite.Failure.failed) { try invite.approve(secretKey: pairing.seeded.secretKey) }
    _ = try pairing.join(code: invite.code, name: "Test iPad")
    _ = try invite.checkForRequest()
    #expect(throws: DeviceInvite.Failure.secretKeyNeeded) { try invite.approve(secretKey: "not a key") }
    #expect(try pairing.seeded.session.devices().count == 1, "nothing was added")
}

@MainActor
@Test func aLockedPhoneCannotOpenAnInvite() async throws {
    let pairing = try Pairing.make()
    defer { pairing.cleanup() }
    pairing.seeded.session.lock()
    #expect(throws: DeviceInvite.Failure.notAllowed) {
        _ = try DeviceInvite.open(session: pairing.seeded.session, remote: pairing.remote, now: pairing.now)
    }
    #expect(try pairing.remote.list(prefix: "inbox/").isEmpty)
}

@MainActor
@Test func theStorageFailingWhenOpeningTheInviteIsReportedAndLeavesNothingBehind() async throws {
    let pairing = try Pairing.make()
    defer { pairing.cleanup() }
    try pairing.seedRemote()
    let broken = FailingStore(wrapping: pairing.remote)
    #expect(throws: DeviceInvite.Failure.storage) {
        _ = try DeviceInvite.open(session: pairing.seeded.session, remote: broken, now: pairing.now)
    }
    #expect(try pairing.remote.list(prefix: "inbox/").isEmpty)
}

@MainActor
@Test func aFailedUploadKeepsTheInviteOpenAndRetryingDoesNotApproveAgain() async throws {
    let pairing = try Pairing.make()
    defer { pairing.cleanup() }
    try pairing.seedRemote()
    let flaky = FlakyResponseStore(wrapping: pairing.remote)
    let invite = try DeviceInvite.open(session: pairing.seeded.session, remote: flaky, now: pairing.now)
    let start = try pairing.join(code: invite.code, name: "Test iPad")
    _ = try invite.checkForRequest()

    flaky.failResponse = true
    #expect(throws: DeviceInvite.Failure.uploadPending) { try invite.approve(secretKey: pairing.seeded.secretKey) }
    #expect(try pairing.seeded.session.devices().count == 2, "the device was added once")
    let inbox = try pairing.remote.list(prefix: "inbox/")
    #expect(inbox.contains { $0.path.hasSuffix(".inv") }, "the invite is still open")

    flaky.failResponse = false
    try invite.approve(secretKey: "")
    #expect(try pairing.seeded.session.devices().count == 2, "approve did not run again")
    #expect(try pairing.remote.list(prefix: "inbox/").map(\.path) == [start.handle.responsePath()])
    let records = try pairing.remote.list(prefix: "devices/").compactMap { try? pairing.remote.get(path: $0.path) }
    let outcome = try start.handle.finish(
        response: try pairing.remote.get(path: start.handle.responsePath()),
        vaultJson: try pairing.remote.get(path: "vault.json"),
        records: records, password: SeededVault.password, nowMs: UInt64(pairing.now().timeIntervalSince1970 * 1000) + 5)
    #expect(outcome.secretKeyText == pairing.seeded.secretKey)
}

private final class FlakyResponseStore: BlobStoreFfi, @unchecked Sendable {
    let inner: any BlobStoreFfi
    var failResponse = false
    init(wrapping inner: any BlobStoreFfi) { self.inner = inner }
    func get(path: String) throws -> Data { try inner.get(path: path) }
    func putNew(path: String, bytes: Data) throws {
        if failResponse && path.hasSuffix(".resp") { throw StoreFailure.Unavailable }
        try inner.putNew(path: path, bytes: bytes)
    }
    func putReplace(path: String, bytes: Data) throws { try inner.putReplace(path: path, bytes: bytes) }
    func list(prefix: String) throws -> [BlobEntry] { try inner.list(prefix: prefix) }
    func delete(path: String) throws { try inner.delete(path: path) }
}

private final class ClockBox: @unchecked Sendable {
    var date: Date
    init(_ date: Date) { self.date = date }
}

private final class FailingStore: BlobStoreFfi, @unchecked Sendable {
    let inner: any BlobStoreFfi
    init(wrapping inner: any BlobStoreFfi) { self.inner = inner }
    func get(path: String) throws -> Data { try inner.get(path: path) }
    func putNew(path: String, bytes: Data) throws { throw StoreFailure.Unavailable }
    func putReplace(path: String, bytes: Data) throws { try inner.putReplace(path: path, bytes: bytes) }
    func list(prefix: String) throws -> [BlobEntry] { try inner.list(prefix: prefix) }
    func delete(path: String) throws { try inner.delete(path: path) }
}

@MainActor
@Test func aDevicePairedAgainWithAnEarlierIdIsListedOnce() async throws {
    let pairing = try Pairing.make()
    defer { pairing.cleanup() }
    try pairing.seedRemote()

    let firstKeys = try DeviceKeysHandle.generate()
    let first = try DeviceInvite.open(session: pairing.seeded.session, remote: pairing.remote, now: pairing.now)
    _ = try pairing.join(code: first.code, name: "Test iPad", keys: firstKeys)
    _ = try #require(try first.checkForRequest())
    try first.approve(secretKey: pairing.seeded.secretKey)

    // The iPad was removed from the vault and joins again with new keys, saying which entry was its own.
    let newKeys = try DeviceKeysHandle.generate()
    try newKeys.setReplaces(oldId: firstKeys.deviceId())
    let second = try DeviceInvite.open(session: pairing.seeded.session, remote: pairing.remote, now: pairing.now)
    _ = try pairing.join(code: second.code, name: "Test iPad", keys: newKeys)
    _ = try #require(try second.checkForRequest())
    try second.approve(secretKey: pairing.seeded.secretKey)

    let rows = DeviceList.rows(entries: try pairing.seeded.session.devices(), nicknames: [:])
    #expect(rows.map(\.displayName).sorted() == ["Test iPad", "Test iPhone"])
    #expect(rows.first { $0.displayName == "Test iPad" }?.id == newKeys.deviceId())
    #expect(rows.allSatisfy { !$0.isRevoked })
}
