import FigLockFFI
import Foundation
import Testing

@testable import Shared

// Settings > Change password (FIG-346, ADR-0022). Passwords and keys are generated for these tests.

@MainActor
private func unlocked(_ phone: Phone) async throws -> VaultSession {
    let lock = phone.makeLock()
    #expect(await lock.unlock(password: Phone.password, secretKey: nil) == .unlocked)
    return try #require(lock.session)
}

@MainActor
@Test func aNewPasswordOpensTheVaultAndTheOldOneNoLongerDoes() async throws {
    let phone = try Phone.make()
    defer { phone.cleanup() }
    let session = try await unlocked(phone)
    let service = SettingsService(vault: phone.vault, keeper: phone.keeper)
    let store = try phone.vault.openStore()
    let before = try store.get(path: "vault.json")

    try await service.changePassword(
        password: Phone.password, typedSecretKey: nil, newPassword: "generated-new-password-2", session: session)
    #expect(try store.get(path: "vault.json") != before)

    let lock = phone.makeLock()
    let old = await lock.unlock(password: Phone.password, secretKey: nil)
    #expect(old != .unlocked)
    #expect(await phone.makeLock().unlock(password: "generated-new-password-2", secretKey: nil) == .unlocked)
}

@MainActor
@Test func aWrongCurrentPasswordOrSecretKeyChangesNothing() async throws {
    let phone = try Phone.make()
    defer { phone.cleanup() }
    let session = try await unlocked(phone)
    let service = SettingsService(vault: phone.vault, keeper: phone.keeper)
    let store = try phone.vault.openStore()
    let before = try store.get(path: "vault.json")

    await #expect(throws: SettingsService.Failure.wrongCredentials) {
        try await service.changePassword(
            password: "generated-wrong-password", typedSecretKey: nil, newPassword: "generated-new-password-2",
            session: session)
    }
    let stranger = try createVault(
        password: "generated-other-password", deviceName: "x", kdf: minimumKdfSettings(), nowMs: 1_800_000_000_000)
    await #expect(throws: SettingsService.Failure.wrongCredentials) {
        try await service.changePassword(
            password: Phone.password, typedSecretKey: try stranger.secretKeyText(),
            newPassword: "generated-new-password-2", session: session)
    }
    await #expect(throws: SettingsService.Failure.secretKeyNeeded) {
        try await service.changePassword(
            password: Phone.password, typedSecretKey: "FL1-nope", newPassword: "generated-new-password-2",
            session: session)
    }
    #expect(try store.get(path: "vault.json") == before, "nothing was written")
}

@MainActor
@Test func aTooShortNewPasswordIsRefusedBeforeAnythingIsChecked() async throws {
    let phone = try Phone.make()
    defer { phone.cleanup() }
    let session = try await unlocked(phone)
    let service = SettingsService(vault: phone.vault, keeper: phone.keeper)
    let store = try phone.vault.openStore()
    let before = try store.get(path: "vault.json")
    await #expect(throws: SettingsService.Failure.weakPassword) {
        try await service.changePassword(
            password: Phone.password, typedSecretKey: nil, newPassword: "short", session: session)
    }
    #expect(try store.get(path: "vault.json") == before)
}

@MainActor
@Test func theCurrentPasswordIsRefusedAsTheNewOne() async throws {
    let phone = try Phone.make()
    defer { phone.cleanup() }
    let session = try await unlocked(phone)
    let service = SettingsService(vault: phone.vault, keeper: phone.keeper)
    let store = try phone.vault.openStore()
    let before = try store.get(path: "vault.json")
    await #expect(throws: SettingsService.Failure.samePassword) {
        try await service.changePassword(
            password: Phone.password, typedSecretKey: nil, newPassword: Phone.password, session: session)
    }
    #expect(try store.get(path: "vault.json") == before)
}
