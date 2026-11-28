import FigLockFFI
import Foundation
import LocalAuthentication
import Testing

@testable import Shared

@Test func theBiometricTypeOfTheDeviceNamesEveryString() {
    #expect(Biometry(.faceID).name == "Face ID")
    #expect(Biometry(.touchID).name == "Touch ID")
    #expect(Biometry(.opticID).name == "Optic ID")
    #expect(Biometry(.faceID).symbol == "faceid")
    #expect(Biometry(.touchID).symbol == "touchid")
    // A device that does not say (a passcode only iPad) names neither alone.
    #expect(Biometry(.none).name == "Face ID or Touch ID")
    #expect(Biometry(.touchID).orPasscode == "Touch ID or your passcode")
    #expect(Biometry(.touchID).changeExample.contains("fingerprint"))
    #expect(Biometry(.faceID).changeExample.contains("face"))
}

@Test func theSentenceOfAnEndedQuickUnlockNamesTheDevicesBiometric() {
    let touch = QuickUnlockPolicy.Reason.biometricsChanged.endedText(biometry: Biometry(.touchID), device: "iPad")
    #expect(touch == "Touch ID on this iPad changed.")
    let face = QuickUnlockPolicy.Reason.tooManyFailures.endedText(biometry: Biometry(.faceID), device: "iPhone")
    #expect(face == "Face ID did not recognise you too often.")
    #expect(
        QuickUnlockPolicy.Reason.phoneRestarted.endedText(biometry: Biometry(.touchID), device: "iPad").contains("iPad")
    )
    for reason in [QuickUnlockPolicy.Reason.biometricsChanged, .tooManyFailures, .phoneRestarted, .idleTooLong] {
        #expect(!reason.endedText(biometry: Biometry(.touchID), device: "iPad").contains("Face ID"))
    }
}

/// Nothing in the app, the shared package or the extension spells the biometric by hand: the words come from
/// `Biometry` (FIG-271). Doc comments and Biometry.swift itself are the only places that may say "Face ID".
@Test func noSourceFileHardCodesFaceIDInAStringLiteral() throws {
    let ios = URL(fileURLWithPath: #filePath)
        .deletingLastPathComponent().deletingLastPathComponent().deletingLastPathComponent().deletingLastPathComponent()
    var offenders: [String] = []
    for folder in ["App", "Shared/Sources/Shared", "AutofillExtension"] {
        let root = ios.appendingPathComponent(folder)
        let files = FileManager.default.enumerator(at: root, includingPropertiesForKeys: nil)!
        for case let file as URL in files where file.pathExtension == "swift" {
            if file.lastPathComponent == "Biometry.swift" { continue }
            let text = try String(contentsOf: file, encoding: .utf8)
            for (number, line) in text.split(separator: "\n", omittingEmptySubsequences: false).enumerated() {
                let trimmed = line.trimmingCharacters(in: .whitespaces)
                if trimmed.hasPrefix("//") { continue }
                if line.contains("Face ID") || line.contains("Touch ID") || line.contains("this iPhone") {
                    offenders.append("\(file.lastPathComponent):\(number + 1)")
                }
            }
        }
    }
    #expect(offenders.isEmpty, "hard-coded biometric or device names: \(offenders)")
}

@MainActor
@Test func removingTheLastFingerprintTurnsQuickUnlockOff() async throws {
    let phone = try Phone.make()
    defer { phone.cleanup() }
    let lock = phone.makeLock()
    #expect(await lock.unlock(password: Phone.password, secretKey: nil) == .unlocked)
    let key = try deriveUnlockKey(
        vaultJson: try phone.vault.openStore().get(path: "vault.json"), password: Phone.password,
        secretKey: phone.secretKey)
    try phone.quick.enable(key: key, vaultId: phone.vaultId, deviceId: phone.deviceKeys.deviceId())
    lock.lock()
    #expect(lock.quickUnlockStatus == .ready)

    // Un-enrol: the system ends the key and the sensor reports nothing enrolled.
    phone.chip.available = false
    phone.chip.systemEndsTheKey()
    #expect(lock.quickUnlockStatus == .off)
    #expect(!lock.quickUnlockIsAvailable)
    #expect(await lock.unlock(password: Phone.password, secretKey: nil) == .unlocked)
}

@MainActor
@Test func enrollingAFingerprintAfterwardsNeedsThePasswordOnceAndThenWorks() async throws {
    let phone = try Phone.make()
    defer { phone.cleanup() }
    let lock = phone.makeLock()
    #expect(await lock.unlock(password: Phone.password, secretKey: nil) == .unlocked)
    let key = try deriveUnlockKey(
        vaultJson: try phone.vault.openStore().get(path: "vault.json"), password: Phone.password,
        secretKey: phone.secretKey)
    try phone.quick.enable(key: key, vaultId: phone.vaultId, deviceId: phone.deviceKeys.deviceId())
    lock.lock()
    phone.chip.available = false
    phone.chip.systemEndsTheKey()

    // The person enrols a new fingerprint: the sensor is back, the old key is not (ADR-0046, `.biometryCurrentSet`).
    phone.chip.available = true
    #expect(await lock.unlockWithFaceID() == .passwordNeeded(.biometricsChanged))
    #expect(await lock.unlock(password: Phone.password, secretKey: nil) == .unlocked)
    // The password unlock made a key for the new set.
    lock.lock()
    #expect(lock.quickUnlockStatus == .ready)
    #expect(await lock.unlockWithFaceID() == .unlocked)
}
