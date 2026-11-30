import Shared
import SwiftUI

extension OnboardingModel {
    func openVault(password: String, secretKey: String?) async {
        let outcome = await lock.unlock(password: password, secretKey: secretKey)
        if case .unlocked = outcome {
            clearSecrets()
            // The last step, only while AutoFill is off: the vault opens once the person leaves it (FIG-324).
            await autofill.refresh()
            if autofill.needsSetup {
                path = [.autofill]
            } else {
                lock.vaultDidChange()
            }
            return
        }
        lock.vaultDidChange()
        switch outcome {
        case .unlocked: break
        case .wrongCredentials: errorText = "That password or Secret Key isn't right. Check them and try again."
        default: errorText = "FigLock could not open the vault. Try again."
        }
    }
}
