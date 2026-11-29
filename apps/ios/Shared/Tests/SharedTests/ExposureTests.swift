import FigLockFFI
import Foundation
import Testing

@testable import Shared

/// A screen the test controls: a recording or a second display starts and stops when the test says.
@MainActor
final class FakeScreens: ScreenSource, ExposureProviding {
    var isCaptured = false
    var hasExternalDisplay = false
    var exposure: ScreenExposure { .from(isCaptured: isCaptured, hasExternalDisplay: hasExternalDisplay) }
}

@Test func aRecordingOrAMirrorOutranksAnExternalDisplayAndBothHaveAReason() {
    #expect(ScreenExposure.from(isCaptured: false, hasExternalDisplay: false) == .clear)
    #expect(ScreenExposure.from(isCaptured: true, hasExternalDisplay: false) == .captured)
    #expect(ScreenExposure.from(isCaptured: false, hasExternalDisplay: true) == .externalDisplay)
    #expect(ScreenExposure.from(isCaptured: true, hasExternalDisplay: true) == .captured)
    #expect(ScreenExposure.clear.reason == nil)
    #expect(ScreenExposure.captured.reason?.contains("recorded") == true)
    #expect(ScreenExposure.externalDisplay.reason?.contains("external display") == true)
}

@Test func aWindowCoversItselfWhenInactiveCapturedOrOnAnExternalDisplay() {
    #expect(SceneCover.decide(isActive: true, isCaptured: false, isOnExternalDisplay: false) == .none)
    #expect(SceneCover.decide(isActive: false, isCaptured: false, isOnExternalDisplay: false) == .inactive)
    #expect(SceneCover.decide(isActive: true, isCaptured: true, isOnExternalDisplay: false) == .captured)
    #expect(SceneCover.decide(isActive: true, isCaptured: false, isOnExternalDisplay: true) == .externalDisplay)
    // The external display is the stricter reason, and an inactive window on it still says why.
    #expect(SceneCover.decide(isActive: false, isCaptured: true, isOnExternalDisplay: true) == .externalDisplay)
    #expect(SceneCover.inactive.message == nil)
    #expect(SceneCover.externalDisplay.message == "FigLock is not shown on an external display.")
    #expect(SceneCover.none.isCovering == false)
    #expect(SceneCover.captured.isCovering)
}

@MainActor
@Test func theMonitorFollowsTheScreensAndTheAppInstallsTheSystemsOwn() {
    let screens = FakeScreens()
    let monitor = ScreenExposureMonitor(source: NoScreens())
    #expect(monitor.exposure == .clear)
    monitor.install(source: screens)
    #expect(monitor.exposure == .clear)
    screens.isCaptured = true
    monitor.refresh()
    #expect(monitor.exposure == .captured)
    screens.isCaptured = false
    screens.hasExternalDisplay = true
    monitor.refresh()
    #expect(monitor.exposure == .externalDisplay)
    screens.hasExternalDisplay = false
    monitor.refresh()
    #expect(monitor.exposure == .clear)
}

// MARK: Revealed secrets

private func seeded() throws -> SeededVault {
    try SeededVault.make([("login", [("title", "Fastmail"), ("password", "generated-pass-42")])])
}

@MainActor
@Test(arguments: [ScreenExposure.captured, .externalDisplay])
func aSecretStaysMaskedAndNothingIsAskedWhileTheScreenIsExposed(exposure: ScreenExposure) async throws {
    let seeded = try seeded()
    defer { seeded.cleanup() }
    _ = await seeded.browser()
    let screens = FakeScreens()
    screens.isCaptured = exposure == .captured
    screens.hasExternalDisplay = exposure == .externalDisplay
    let authenticator = GatedAuthenticator()
    let reveal = SecretReveal(
        session: seeded.session, itemId: seeded.itemIds[0], authenticator: authenticator, screens: screens,
        visibility: SecretVisibility(), sleep: { _ in })

    #expect(await reveal.show("password", label: "Password") == false)
    #expect(reveal.shown.isEmpty)
    #expect(reveal.blockedReason == exposure.reason)
    // Not even the biometric prompt came up.
    #expect(await authenticator.pending == 0)

    // Copying is not showing: it still works, and it is the person's own pasteboard.
    #expect(reveal.valueForCopy("password") == "generated-pass-42")

    // The recording ends: the same secret can be shown again.
    screens.isCaptured = false
    screens.hasExternalDisplay = false
    reveal.exposureChanged()
    #expect(reveal.blockedReason == nil)
    let again = SecretReveal(
        session: seeded.session, itemId: seeded.itemIds[0], authenticator: FakeAuthenticator(allow: true),
        screens: screens, visibility: SecretVisibility(), sleep: { _ in })
    #expect(await again.show("password", label: "Password"))
}

@MainActor
@Test func aShownSecretIsHiddenTheMomentTheScreenIsRecorded() async throws {
    let seeded = try seeded()
    defer { seeded.cleanup() }
    _ = await seeded.browser()
    let screens = FakeScreens()
    let reveal = SecretReveal(
        session: seeded.session, itemId: seeded.itemIds[0], authenticator: FakeAuthenticator(allow: true),
        screens: screens, visibility: SecretVisibility(), sleep: { _ in })
    #expect(await reveal.show("password", label: "Password"))
    #expect(reveal.shown["password"] == "generated-pass-42")

    screens.isCaptured = true
    reveal.exposureChanged()
    #expect(reveal.shown.isEmpty)
    #expect(reveal.blockedReason == ScreenExposure.captured.reason)
}

@MainActor
@Test func aRecordingThatStartsWhileBiometricsIsUpShowsNothing() async throws {
    let seeded = try seeded()
    defer { seeded.cleanup() }
    _ = await seeded.browser()
    let screens = FakeScreens()
    let authenticator = GatedAuthenticator()
    let reveal = SecretReveal(
        session: seeded.session, itemId: seeded.itemIds[0], authenticator: authenticator, screens: screens,
        visibility: SecretVisibility(), sleep: { _ in })

    let pending = Task { await reveal.show("password", label: "Password") }
    await waitFor { await authenticator.pending > 0 }
    screens.hasExternalDisplay = true
    await authenticator.release()
    #expect(await pending.value == false)
    #expect(reveal.shown.isEmpty)
    #expect(reveal.blockedReason == ScreenExposure.externalDisplay.reason)
}

@MainActor
@Test(arguments: [ScreenExposure.captured, .externalDisplay])
func theSecretKeyAndTheEmergencyKitAreNotMadeWhileTheScreenIsExposed(exposure: ScreenExposure) async throws {
    let phone = try Phone.make()
    defer { phone.cleanup() }
    let screens = FakeScreens()
    screens.isCaptured = exposure == .captured
    screens.hasExternalDisplay = exposure == .externalDisplay
    let folder = FileManager.default.temporaryDirectory.appendingPathComponent("kit-\(UUID().uuidString)")
    try FileManager.default.createDirectory(at: folder, withIntermediateDirectories: true)
    defer { try? FileManager.default.removeItem(at: folder) }
    let authenticator = GatedAuthenticator()
    let reveal = SecretKeyReveal(
        service: SettingsService(vault: phone.vault, keeper: phone.keeper), authenticator: authenticator,
        screens: screens, visibility: SecretVisibility(), kitFolder: folder, sleep: { _ in })

    #expect(await reveal.show() == false)
    #expect(reveal.shown == nil)
    #expect(reveal.blockedReason == exposure.reason)
    #expect(await reveal.prepareKit(storage: "On this iPhone") == nil)
    #expect(try FileManager.default.contentsOfDirectory(atPath: folder.path).isEmpty)
    #expect(await authenticator.pending == 0)
}

@MainActor
@Test func aShownSecretKeyAndAKitAreDroppedWhenTheScreenIsRecorded() async throws {
    let phone = try Phone.make()
    defer { phone.cleanup() }
    let screens = FakeScreens()
    let folder = FileManager.default.temporaryDirectory.appendingPathComponent("kit-\(UUID().uuidString)")
    try FileManager.default.createDirectory(at: folder, withIntermediateDirectories: true)
    defer { try? FileManager.default.removeItem(at: folder) }
    let reveal = SecretKeyReveal(
        service: SettingsService(vault: phone.vault, keeper: phone.keeper),
        authenticator: FakeAuthenticator(allow: true), screens: screens, visibility: SecretVisibility(),
        kitFolder: folder, sleep: { _ in })
    #expect(await reveal.show())
    let kit = try #require(await reveal.prepareKit(storage: "On this iPhone"))

    screens.isCaptured = true
    reveal.exposureChanged()
    #expect(reveal.shown == nil)
    #expect(reveal.kitFile == nil)
    #expect(!FileManager.default.fileExists(atPath: kit.path))
}

// MARK: Several windows

@MainActor
@Test func showingASecretInOneWindowHidesTheOneShownInAnother() async throws {
    let seeded = try SeededVault.make([
        ("login", [("title", "Fastmail"), ("password", "generated-pass-42")]),
        ("login", [("title", "Bank"), ("password", "generated-pass-43")]),
    ])
    defer { seeded.cleanup() }
    _ = await seeded.browser()
    let visibility = SecretVisibility()
    let screens = FakeScreens()
    func reveal(_ id: String) -> SecretReveal {
        SecretReveal(
            session: seeded.session, itemId: id, authenticator: FakeAuthenticator(allow: true), screens: screens,
            visibility: visibility, sleep: { _ in })
    }
    let first = reveal(seeded.itemIds[0])
    let second = reveal(seeded.itemIds[1])
    #expect(await first.show("password", label: "Password"))
    #expect(first.shown["password"] != nil)
    #expect(await second.show("password", label: "Password"))
    #expect(first.shown.isEmpty)
    #expect(second.shown["password"] == "generated-pass-43")
}

@MainActor
@Test func aSecretHidesWhenAnotherWindowTakesFocusButNotWhenTheSameOneDoes() async throws {
    let seeded = try seeded()
    defer { seeded.cleanup() }
    _ = await seeded.browser()
    let visibility = SecretVisibility()
    let reveal = SecretReveal(
        session: seeded.session, itemId: seeded.itemIds[0], authenticator: FakeAuthenticator(allow: true),
        screens: FakeScreens(), visibility: visibility, sleep: { _ in })
    visibility.sceneBecameKey("window-1")
    #expect(await reveal.show("password", label: "Password"))

    // The same window becomes key again (a sheet closed, the biometric prompt went away): the secret stays.
    visibility.sceneBecameKey("window-1")
    #expect(reveal.shown["password"] != nil)
    // The first window of the app is not a "move" either.
    // Another window is now the one in front.
    visibility.sceneBecameKey("window-2")
    #expect(reveal.shown.isEmpty)
}

@MainActor
@Test func aSecretKeyShownInOneWindowHidesWhenAnItemSecretIsShownInAnother() async throws {
    let phone = try Phone.make()
    defer { phone.cleanup() }
    let seeded = try seeded()
    defer { seeded.cleanup() }
    _ = await seeded.browser()
    let visibility = SecretVisibility()
    let screens = FakeScreens()
    let key = SecretKeyReveal(
        service: SettingsService(vault: phone.vault, keeper: phone.keeper),
        authenticator: FakeAuthenticator(allow: true), screens: screens, visibility: visibility, sleep: { _ in })
    let item = SecretReveal(
        session: seeded.session, itemId: seeded.itemIds[0], authenticator: FakeAuthenticator(allow: true),
        screens: screens, visibility: visibility, sleep: { _ in })
    #expect(await key.show())
    #expect(await item.show("password", label: "Password"))
    #expect(key.shown == nil)
    #expect(item.shown["password"] != nil)
    visibility.hideAll()
    #expect(item.shown.isEmpty)
}

@MainActor
@Test func twoWindowsOfALockedVaultAskForOneQuickUnlockPromptNotTwo() async throws {
    let phone = try Phone.make()
    defer { phone.cleanup() }
    let lock = phone.makeLock()
    #expect(await lock.unlock(password: Phone.password, secretKey: nil) == .unlocked)
    let key = try deriveUnlockKey(
        vaultJson: try phone.vault.openStore().get(path: "vault.json"), password: Phone.password,
        secretKey: phone.secretKey)
    try phone.quick.enable(key: key, vaultId: phone.vaultId, deviceId: phone.deviceKeys.deviceId())
    lock.lock()
    phone.chip.promptDelay = .milliseconds(200)

    // Both windows show the lock screen and both ask on appearing.
    async let first = lock.unlockWithFaceID()
    async let second = lock.unlockWithFaceID()
    _ = await (first, second)
    #expect(phone.chip.prompts == 1)
    #expect(lock.isUnlocked)
}

@MainActor
@Test func lockingFromAnyWindowLocksTheOneSessionEveryWindowReads() async throws {
    let phone = try Phone.make()
    defer { phone.cleanup() }
    let lock = phone.makeLock()
    #expect(await lock.unlock(password: Phone.password, secretKey: nil) == .unlocked)
    // Two windows read the same lock object: one `isUnlocked`, one session.
    let seenByFirst = lock.session
    let seenBySecond = lock.session
    #expect(seenByFirst === seenBySecond)
    lock.lock()
    #expect(!lock.isUnlocked)
    #expect(lock.session == nil)
}

@MainActor
@Test func aRelaunchStartsLockedWhateverWasOpenBefore() async throws {
    let phone = try Phone.make()
    defer { phone.cleanup() }
    let lock = phone.makeLock()
    #expect(await lock.unlock(password: Phone.password, secretKey: nil) == .unlocked)
    // A new process builds a new lock over the same files (state restoration of a window): it is locked.
    let restored = phone.makeLock()
    #expect(!restored.isUnlocked)
    #expect(restored.session == nil)
}

// MARK: Keyboard shortcuts

@Test func theCopyShortcutsCopyThePasswordOfALoginAndItsUsername() {
    let login = VaultItem(
        id: "a", kind: .login, updated: Date(), fields: ["title": "Fastmail", "username": "sam@example.com"],
        secretFields: ["password", "totp"])
    #expect(login.copyableSecretField == "password")
    #expect(login.copyableUsername == "sam@example.com")

    let token = VaultItem(
        id: "b", kind: .token, updated: Date(), fields: ["title": "CI"], secretFields: ["token"])
    #expect(token.copyableSecretField == "token")
    #expect(token.copyableUsername == nil)

    let note = VaultItem(id: "c", kind: .note, updated: Date(), fields: ["title": "Note"], secretFields: [])
    #expect(note.copyableSecretField == nil)

    // A document's file contents are saved to Files, not copied.
    let document = VaultItem(
        id: "d", kind: .document, updated: Date(), fields: ["title": "Scan"], secretFields: ["file/1/data"])
    #expect(document.copyableSecretField == nil)
}

@MainActor
@Test func theWindowKeepsWhatAShortcutOpensAndFindAsksTheListForTheKeyboard() {
    let navigation = VaultNavigation()
    #expect(navigation.creatingKind == nil)
    #expect(!navigation.isEditing)
    #expect(!navigation.showsSettings)
    let before = navigation.searchRequest
    navigation.requestSearch()
    navigation.requestSearch()
    #expect(navigation.searchRequest == before + 2)
}
