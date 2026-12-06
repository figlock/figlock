import AuthenticationServices
import Shared
import SwiftUI
import UIKit

/// The AutoFill Credential Provider (ADR-0041 decision 7). It reads the local vault read-only, unlocks only
/// through Face ID (`AutofillAccess`, no password derivation anywhere), and holds one secret at a time.
final class CredentialProviderViewController: ASCredentialProviderViewController {
    private static let appGroup = "group.com.figlock.ios"

    private var vault: AutofillVault?
    private var hosting: UIHostingController<AnyView>?
    /// The unlock to run once the sheet is on screen. Face ID cannot be shown before that: on an iPad the sheet is
    /// still presenting when the request arrives, and the system refuses the prompt, which looked like a broken vault.
    private var pendingStart: (() -> Void)?
    private var hasAppeared = false
    private var lastStart: (() -> Void)?

    private func access() -> AutofillAccess? {
        guard let container = try? VaultContainer.appGroup(Self.appGroup) else { return nil }
        let local = LocalVault(container: container, access: .readOnly)
        let keeper = SecretKeyKeeper(store: KeychainSecretStore(accessGroup: nil), container: container)
        let quick = QuickUnlock(container: container, chip: SecureEnclaveChip(accessGroup: nil))
        return AutofillAccess(vault: local, keeper: keeper, quick: quick)
    }

    // MARK: Entry points

    /// A silent fill is never offered: the vault is locked until Face ID, so the system shows the UI instead.
    override func provideCredentialWithoutUserInteraction(for credentialRequest: any ASCredentialRequest) {
        finish(error: .userInteractionRequired)
    }

    override func prepareInterfaceToProvideCredential(for credentialRequest: any ASCredentialRequest) {
        guard let identity = credentialRequest.credentialIdentity as? ASPasswordCredentialIdentity,
            let itemId = identity.recordIdentifier
        else { return finish(error: .credentialIdentityNotFound) }
        start { Task { await self.unlockThen { vault in await self.complete(vault: vault, itemId: itemId) } } }
    }

    override func prepareCredentialList(for serviceIdentifiers: [ASCredentialServiceIdentifier]) {
        let identifiers = serviceIdentifiers.map(\.identifier)
        start { Task { await self.unlockThen { vault in self.showList(vault: vault, identifiers: identifiers) } } }
    }

    override func viewDidAppear(_ animated: Bool) {
        super.viewDidAppear(animated)
        hasAppeared = true
        if let run = pendingStart {
            pendingStart = nil
            run()
        }
    }

    /// Show the wait and run `unlock` now if the sheet is visible, otherwise as soon as it is.
    private func start(_ unlock: @escaping () -> Void) {
        show(.working("Unlocking"))
        lastStart = unlock
        if hasAppeared { unlock() } else { pendingStart = unlock }
    }

    private func retry() {
        guard let run = lastStart else { return }
        show(.working("Unlocking"))
        run()
    }

    // MARK: Flow

    private func unlockThen(_ next: @escaping @MainActor (AutofillVault) async -> Void) async {
        guard let access = access() else { return show(.message(.storage)) }
        do {
            let vault = try await access.open(reason: "Fill a password from FigLock")
            self.vault = vault
            await next(vault)
        } catch let failure as AutofillAccess.Failure {
            switch failure {
            case .cancelled: finish(error: .userCanceled)
            case .noVault:
                show(
                    .message(
                        .openApp(
                            why: "FigLock has no vault on this \(DeviceNoun.current).",
                            then: "Open FigLock to set it up.")))
            case .needsApp(let reason?):
                show(
                    .message(
                        .openApp(
                            why: reason.endedText(),
                            then: "Unlock FigLock with your password once, then try again.")))
            case .needsApp(nil):
                show(
                    .message(
                        .openApp(
                            why: "\(Biometry.current.name) is off for FigLock.",
                            then: "Open FigLock, then Settings, then \(Biometry.current.name) to turn it on.")))
            case .notRecognised(let left): show(.message(.retry(left)))
            case .failed: show(.message(.failed))
            }
        } catch {
            show(.message(.failed))
        }
    }

    private func complete(vault: AutofillVault, itemId: String) async {
        do {
            let credential = try vault.credential(itemId: itemId)
            let result = ASPasswordCredential(user: credential.username, password: credential.password)
            vault.close()
            self.vault = nil
            extensionContext.completeRequest(withSelectedCredential: result)
        } catch {
            finish(error: .credentialIdentityNotFound)
        }
    }

    private func showList(vault: AutofillVault, identifiers: [String]) {
        let suggestions = vault.suggestions(identifiers: identifiers)
        show(
            .list(
                CredentialListModel(
                    vault: vault, initial: suggestions.items, unmatchedSite: suggestions.unmatchedSite,
                    identifiers: identifiers,
                    pick: { [weak self] item in Task { await self?.complete(vault: vault, itemId: item.id) } },
                    cancel: { [weak self] in self?.finish(error: .userCanceled) })))
    }

    private func finish(error code: ASExtensionError.Code) {
        vault?.close()
        vault = nil
        extensionContext.cancelRequest(withError: NSError(domain: ASExtensionErrorDomain, code: code.rawValue))
    }

    // MARK: Screens

    private func show(_ screen: AutofillScreen.Content) {
        let view = AnyView(
            AutofillScreen(
                content: screen, cancel: { [weak self] in self?.finish(error: .userCanceled) },
                retry: { [weak self] in self?.retry() }))
        if let hosting {
            hosting.rootView = view
            return
        }
        let host = UIHostingController(rootView: view)
        addChild(host)
        host.view.frame = self.view.bounds
        host.view.autoresizingMask = [.flexibleWidth, .flexibleHeight]
        self.view.addSubview(host.view)
        host.didMove(toParent: self)
        hosting = host
    }
}
