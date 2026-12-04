import FigLockFFI
import Shared
import SwiftUI

extension OnboardingModel {
    // MARK: Open from Drive

    func lookForVault() async {
        await run {
            foundVault = try service.inspect(remote: try currentRemote().store)
            if foundVault == nil {
                // Nothing to open here, so keep nothing of it: sign out of Google, or let go of the folder. The
                // screen then offers the sign-in or the folder picker again, never a stale result (FIG-313, FIG-314).
                forgetRemote()
                throw Onboarding.Failure.noVaultInStorage
            }
        }
        if foundVault == nil, let text = errorText { expire(text) }
    }

    /// Drop the account or the folder this attempt used.
    private func forgetRemote() {
        switch source {
        case .drive: drive.signOut()
        case .icloud: closeFolder()
        }
    }

    /// Clear `text` after a few seconds unless something else has replaced it.
    private func expire(_ text: String, after seconds: Double = 8) {
        expiry?.cancel()
        expiry = Task { [weak self] in
            try? await Task.sleep(for: .seconds(seconds))
            guard !Task.isCancelled, let self, self.errorText == text else { return }
            self.errorText = nil
        }
    }

    /// Look again after a failure that did not drop the remote (offline, the vault not downloaded yet).
    func retryLookup() async {
        errorText = nil
        await lookForVault()
    }

    var secretKeyLooksValid: Bool { FigLockCore.isValidSecretKey(typedSecretKey) }

    func openFromRemote() async {
        guard secretKeyLooksValid else {
            errorText = "That Secret Key is not well formed. It starts with FL1- and is in your downloaded Secret Key."
            return
        }
        await run {
            let (store, entry) = try currentRemote()
            try await service.openFromRemote(store, entry: entry)
            let password = self.password
            let key = typedSecretKey
            await openVault(password: password, secretKey: key)
            if faceID, lock.isUnlocked { await service.turnOnFaceID(password: password, secretKey: key) }
        }
    }
}
