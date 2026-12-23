import AppKit
import AuthenticationServices
import Shared
import SwiftUI

/// The macOS AutoFill credential provider (ADR-0057, ADR-0041 decision 7 for the iPhone one). It reads the copy of the
/// vault the desktop app published into the App Group, read-only, unlocks only through Touch ID (`AutofillAccess`,
/// no password derivation anywhere), and holds one secret at a time.
final class CredentialProviderViewController: ASCredentialProviderViewController {
    private var vault: AutofillVault?
    private var hosting: NSHostingView<AnyView>?

    private func access() -> AutofillAccess? {
        guard let container = try? VaultContainer.appGroup(AutofillShared.group) else { return nil }
        let local = LocalVault(container: container, access: .readOnly)
        let keeper = SecretKeyKeeper(
            store: KeychainSecretStore(accessGroup: AutofillShared.group, service: AutofillShared.service),
            container: container)
        let chip = MacBlobChip(blobFile: container.deviceFolder.appendingPathComponent("quick-unlock.qk"))
        return AutofillAccess(vault: local, keeper: keeper, quick: QuickUnlock(container: container, chip: chip))
    }

    override func loadView() {
        view = NSView(frame: NSRect(x: 0, y: 0, width: 420, height: 360))
        preferredContentSize = NSSize(width: 420, height: 360)
    }

    // MARK: Entry points

    /// A silent fill is never offered: the vault is locked until Touch ID, so the system shows the UI instead.
    override func provideCredentialWithoutUserInteraction(for credentialRequest: any ASCredentialRequest) {
        finish(error: .userInteractionRequired)
    }

    override func prepareInterfaceToProvideCredential(for credentialRequest: any ASCredentialRequest) {
        guard let identity = credentialRequest.credentialIdentity as? ASPasswordCredentialIdentity,
            let itemId = identity.recordIdentifier
        else { return finish(error: .credentialIdentityNotFound) }
        show(.working("Unlocking"))
        Task { await unlockThen { vault in await self.complete(vault: vault, itemId: itemId) } }
    }

    override func prepareCredentialList(for serviceIdentifiers: [ASCredentialServiceIdentifier]) {
        show(.working("Unlocking"))
        let identifiers = serviceIdentifiers.map(\.identifier)
        Task { await unlockThen { vault in self.showList(vault: vault, identifiers: identifiers) } }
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
                            why: "Touch ID is off for FigLock.",
                            then: "Open FigLock, then Settings, then Touch ID to turn it on.")))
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
        let content = AnyView(
            AutofillScreen(content: screen, cancel: { [weak self] in self?.finish(error: .userCanceled) }))
        if let hosting {
            hosting.rootView = content
            return
        }
        let host = NSHostingView(rootView: content)
        host.frame = view.bounds
        host.autoresizingMask = [.width, .height]
        view.addSubview(host)
        hosting = host
    }
}
