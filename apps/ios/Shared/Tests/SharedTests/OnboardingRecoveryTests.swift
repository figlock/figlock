import FigLockFFI
import Foundation
import Testing

@testable import Shared

@MainActor
@Test func aVaultCreatedWithAConfirmedRecoveryKeyHasItAndStillOpensWithThePassword() async throws {
    let phone = try Blank.make()
    defer { phone.cleanup() }
    let pending = try await phone.onboarding.startCreation(password: Blank.password, deviceName: "Test iPhone")
    let draft = try newRecoveryDraft()
    try await phone.onboarding.commitCreation(pending, enableFaceID: false, recovery: draft)

    let lock = phone.lock
    #expect(await lock.unlock(password: Blank.password, secretKey: nil) == .unlocked)
    let session = try #require(lock.session)
    #expect(try session.hasRecoveryKey())
    // The stored file is the one with the key: a reader of vault.json sees it too.
    #expect(try vaultHasRecoveryKey(vaultJson: phone.vault.openStore().get(path: "vault.json")))
}

@MainActor
@Test func aFailedCreationWithARecoveryKeyCanBeRetriedWithTheSamePendingVault() async throws {
    let phone = try Blank.make()
    defer { phone.cleanup() }
    let failing = onboarding(phone, refusing: "secret-key.")
    let pending = try await failing.startCreation(password: Blank.password, deviceName: "Test iPhone")
    let draft = try newRecoveryDraft()

    await #expect(throws: Onboarding.Failure.failed) {
        try await failing.commitCreation(pending, enableFaceID: false, recovery: draft)
    }
    #expect(phone.vault.status() == .noVault)

    try await phone.onboarding.commitCreation(pending, enableFaceID: false, recovery: draft)
    let lock = phone.lock
    #expect(await lock.unlock(password: Blank.password, secretKey: nil) == .unlocked)
    #expect(try #require(lock.session).hasRecoveryKey())
}

@MainActor
@Test func aVaultCreatedByTheSkipHasNoRecoveryKey() async throws {
    let phone = try Blank.make()
    defer { phone.cleanup() }
    let pending = try await phone.onboarding.startCreation(password: Blank.password, deviceName: "Test iPhone")
    try await phone.onboarding.commitCreation(pending, enableFaceID: false, recovery: nil)

    let lock = phone.lock
    #expect(await lock.unlock(password: Blank.password, secretKey: nil) == .unlocked)
    #expect(try #require(lock.session).hasRecoveryKey() == false)
}

@Test func syncRowsNameTheKindOfStorageAboveTheFolder() {
    #expect(RemoteEntry.drive.storageTitle == "Google Drive")
    #expect(RemoteEntry.folder(name: "Vault", bookmark: Data([1]), inICloud: true).storageTitle == "iCloud Drive")
    #expect(RemoteEntry.folder(name: "Files folder", bookmark: Data([1]), inICloud: false).storageTitle == "Folder")
    // An entry saved before the flag existed, with a bookmark that leads nowhere, is a plain folder.
    #expect(RemoteEntry.folder(name: "Old", bookmark: Data([1])).storageTitle == "Folder")
}
