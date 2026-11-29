import FigLockFFI
import Shared
import SwiftUI

extension OnboardingModel {
    // MARK: Recovery Key

    /// Make the code to show. Nothing about the vault changes until the vault is created with it.
    func beginRecoveryKey() {
        discardRecoveryDraft()
        guard let draft = try? newRecoveryDraft() else {
            errorText = "FigLock could not make a Recovery Key. Try again."
            return
        }
        recoveryDraft = draft
        let date = String(ISO8601DateFormatter().string(from: Date()).prefix(10))
        let storage = "On this \(DeviceNoun.current)"
        let page = try? draft.renderKit(vaultName: "My vault", storage: storage, created: date)
        if let page {
            let url = FileManager.default.temporaryDirectory.appendingPathComponent("FigLock Recovery Key.pdf")
            try? page.write(to: url, options: [.atomic, .completeFileProtectionUntilFirstUserAuthentication])
            recoveryKitURL = url
        }
        recoveryStage = .show
    }

    var recoveryCode: String { recoveryDraft?.code() ?? "" }
    var recoveryTailMatches: Bool { recoveryDraft?.verifyTail(typed: recoveryVerification) ?? false }

    /// Back to the choice, with no code kept.
    func discardRecoveryDraft() {
        recoveryDraft = nil
        recoveryStage = .choose
        recoveryKitOpened = false
        recoveryVerification = ""
        if let recoveryKitURL { try? FileManager.default.removeItem(at: recoveryKitURL) }
        recoveryKitURL = nil
    }
}
