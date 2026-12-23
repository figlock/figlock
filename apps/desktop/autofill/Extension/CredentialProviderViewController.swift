import AppKit
import AuthenticationServices

/// The macOS AutoFill credential provider (ADR-0057). This first version proves the plumbing only: it is
/// signed, loads, shows up under System Settings > AutoFill & Passwords and answers with a fixed test login.
/// It reads no vault and holds no secret. The test value below is not a real credential.
final class CredentialProviderViewController: ASCredentialProviderViewController {
    override func loadView() {
        let label = NSTextField(labelWithString: "FigLock AutoFill spike")
        let button = NSButton(title: "Fill test login", target: self, action: #selector(fill))
        let stack = NSStackView(views: [label, button])
        stack.orientation = .vertical
        stack.spacing = 12
        stack.edgeInsets = NSEdgeInsets(top: 20, left: 20, bottom: 20, right: 20)
        view = stack
        preferredContentSize = NSSize(width: 320, height: 120)
    }

    /// A silent fill is never offered: the vault is locked until Touch ID, so the system shows the UI instead.
    override func provideCredentialWithoutUserInteraction(for credentialIdentity: ASPasswordCredentialIdentity) {
        extensionContext.cancelRequest(
            withError: NSError(domain: ASExtensionErrorDomain, code: ASExtensionError.userInteractionRequired.rawValue))
    }

    @objc private func fill() {
        let credential = ASPasswordCredential(user: "test@example.com", password: "spike-not-a-secret")
        extensionContext.completeRequest(withSelectedCredential: credential, completionHandler: nil)
    }
}
