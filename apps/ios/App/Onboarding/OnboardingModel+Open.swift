import Shared
import SwiftUI

extension OnboardingModel {
    func openVault(password: String, secretKey: String?) async {
        let outcome = await lock.unlock(password: password, secretKey: secretKey)
        if case .unlocked = outcome {
            clearSecrets()
            // Every way in ends here. The dashboard offers AutoFill once, if it is off by then (FIG-342).
            try? settings.setAutofillOfferPending(true)
            lock.vaultDidChange()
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
