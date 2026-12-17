import FigLockFFI
import Shared
import SwiftUI

/// The state of the onboarding screens (`design/prototypes/ios`: welcome, create vault, pairing, open from Drive)
/// over the `Onboarding` service. All the storage, key and pairing work is in `Shared`; this holds what the
/// screens show and what the person typed.
@MainActor
@Observable
final class OnboardingModel {
    enum Route: Hashable {
        case create, secretKey, kit, verify, recovery
        /// Choose how an existing vault reaches this device: pairing, Google Drive or iCloud Drive (FIG-342).
        case existing
        case pairCode, pairWait, pairApproved
        case drive
    }

    /// Where the vault is read from while onboarding: Google Drive, or a folder picked in the Files picker (iCloud
    /// Drive). Pairing and opening work the same over both (ADR-0043).
    enum Source: String, CaseIterable, Identifiable {
        case drive = "Google Drive"
        case icloud = "iCloud Drive"
        var id: Self { self }
    }

    /// Every move between screens starts the next one with a clean error, and going back to the welcome screen drops
    /// what a half done "open from storage" left behind (the picked folder, the vault it found) (FIG-313, FIG-314).
    var path: [Route] = [] {
        didSet {
            guard path != oldValue else { return }
            errorText = nil
            if path.isEmpty {
                foundVault = nil
                closeFolder()
            }
        }
    }
    var busy = false
    /// What went wrong, for the screen to show. A "found no vault" notice also clears itself after a few seconds.
    var errorText: String? {
        didSet { if errorText == nil { expiry?.cancel() } }
    }
    var expiry: Task<Void, Never>?

    // Create
    var password = ""
    var confirmation = ""
    var secretKeyShown = false
    var kitURL: URL?
    var kitOpened = false
    var verification = ""
    var faceID = true

    // Recovery Key (optional, after the Secret Key: FIG-315)
    enum RecoveryStage { case choose, show, confirm }
    var recoveryStage = RecoveryStage.choose
    var recoveryDraft: RecoveryDraft?
    var recoveryKitURL: URL?
    var recoveryKitOpened = false
    var recoveryVerification = ""

    // Pairing
    var code = ""
    var fingerprint = ""

    // Drive
    var source: Source = .drive {
        didSet {
            guard source != oldValue else { return }
            foundVault = nil
            errorText = nil
        }
    }
    private(set) var folder: OpenedFolder?
    private var folderEntry: RemoteEntry?
    var foundVault: Onboarding.RemoteVault?
    var typedSecretKey = ""

    private var pending: Onboarding.PendingVault?
    private var pairing: Onboarding.Pairing?
    private var pollTask: Task<Void, Never>?

    let service: Onboarding
    let lock: AppLock
    let drive: DriveConnection
    private let deviceName: String
    let copier: ClipboardCopier
    let autofill: AutofillSetup
    let settings: DeviceSettings

    init(
        service: Onboarding, lock: AppLock, drive: DriveConnection, deviceName: String, autofill: AutofillSetup,
        settings: DeviceSettings, copier: ClipboardCopier = ClipboardCopier()
    ) {
        self.autofill = autofill
        self.settings = settings
        self.copier = copier
        self.service = service
        self.lock = lock
        self.drive = drive
        self.deviceName = deviceName
    }

    var faceIDAvailable: Bool { service.quickAvailable }

    // MARK: The remote

    /// Whether the chosen source is ready: signed in to Google, or a folder picked.
    var hasRemote: Bool { source == .drive ? drive.isSignedIn : folder != nil }

    func currentRemote() throws -> (store: any BlobStoreFfi, entry: RemoteEntry) {
        switch source {
        case .drive: return (try drive.remote(), .drive)
        case .icloud:
            guard let folder, let folderEntry else { throw FolderProblem.pickAgain }
            return (folder.store, folderEntry)
        }
    }

    /// The person picked a folder. Nothing is created in it; it only has to be a folder FigLock may use.
    func chooseFolder(_ result: Result<URL, Error>) async {
        guard case .success(let url) = result else { return }
        await run {
            closeFolder()
            foundVault = nil
            let opened = try FolderRemote.open(url: url, localVault: service.vaultFolder)
            do {
                folderEntry = try FolderRemote.entry(for: url)
            } catch {
                opened.close()
                throw FolderProblem.pickAgain
            }
            folder = opened
        }
    }

    func closeFolder() {
        folder?.close()
        folder = nil
        folderEntry = nil
    }

    // MARK: Create

    var passwordsMatch: Bool { password == confirmation }
    var canContinuePassword: Bool { VaultPasswordRule.isLongEnough(password) && passwordsMatch && !busy }

    func startCreation() async {
        guard canContinuePassword else { return }
        await run {
            pending = try await service.startCreation(password: password, deviceName: deviceName)
            secretKeyShown = false
            path.append(.secretKey)
        }
    }

    func secretKeyText() -> String { (try? pending?.secretKeyText()) ?? "" }

    /// The key as plain text, local-only and expiring (ADR-0041 decision 6); never the Secret Key PDF (FIG-218).
    func copySecretKey() { copier.copy(secretKeyText(), key: Self.secretKeyCopyKey) }
    static let secretKeyCopyKey = "secretKey"

    func prepareKit() {
        guard kitURL == nil, let pending else { return }
        let date = ISO8601DateFormatter().string(from: Date()).prefix(10)
        guard let pdf = try? pending.emergencyKit(vaultName: "My vault", date: String(date)) else { return }
        let url = FileManager.default.temporaryDirectory.appendingPathComponent("FigLock Secret Key.pdf")
        try? pdf.write(to: url, options: [.atomic, .completeFileProtectionUntilFirstUserAuthentication])
        kitURL = url
    }

    var verificationMatches: Bool { pending?.verify(typed: verification) ?? false }

    /// The forced check of the Secret Key passed: on to the optional Recovery Key step.
    func continueToRecovery() {
        guard verificationMatches else {
            errorText =
                "That doesn't match the last two groups of your Secret Key. Check the Secret Key you downloaded and try again."
            return
        }
        errorText = nil
        path.append(.recovery)
    }

    /// Create the vault. With `withRecoveryKey` the confirmed code is written into it; "Skip for now" passes false and
    /// the vault has none, which Settings can turn on later.
    func finishCreation(withRecoveryKey: Bool) async {
        guard let pending else { return }
        if withRecoveryKey, !recoveryTailMatches {
            errorText =
                "That doesn't match the last two groups of the Recovery Key. Check what you saved and try again."
            return
        }
        let draft = withRecoveryKey ? recoveryDraft : nil
        await run {
            _ = try await service.commitCreation(
                pending, enableFaceID: faceID, keepRemote: source == .drive && drive.isSignedIn ? .drive : nil,
                recovery: draft)
            removeKit()
            discardRecoveryDraft()
            let password = self.password
            self.pending = nil
            await openVault(password: password, secretKey: nil)
        }
    }

    // MARK: Pairing

    var codeLooksValid: Bool { inviteCodeIsValid(code: code) }

    func signInToDrive() async {
        await run { try await drive.signIn() }
    }

    func beginPairing() async {
        guard codeLooksValid else {
            errorText =
                "That code is not the right length. It has 20 letters and numbers, like ABCD-EFGH-JKMN-PQRS-TVWX."
            return
        }
        await run {
            let (remote, entry) = try currentRemote()
            let started = try await service.beginPairing(
                code: code, remote: remote, deviceName: deviceName, entry: entry)
            pairing = started
            fingerprint = started.fingerprint
            path.append(.pairWait)
            startPolling()
        }
    }

    private func startPolling() {
        pollTask?.cancel()
        pollTask = Task { [weak self] in
            while !Task.isCancelled {
                guard let self, let pairing = self.pairing else { return }
                if (try? pairing.answered()) == true {
                    self.path = [.pairApproved]
                    return
                }
                try? await Task.sleep(for: .seconds(3))
            }
        }
    }

    func cancelPairing() {
        pollTask?.cancel()
        pairing = nil
        closeFolder()
        path = []
    }

    func finishPairing() async {
        guard let pairing else { return }
        await run {
            let password = self.password
            do {
                try await pairing.finish(password: password)
            } catch Onboarding.Failure.joinFailed {
                // The answer cannot be used again: start over with a new code. A wrong password keeps the pairing.
                pollTask?.cancel()
                self.pairing = nil
                closeFolder()
                path = []
                throw Onboarding.Failure.joinFailed
            }
            if faceID { await service.turnOnFaceID(password: password) }
            self.pairing = nil
            await openVault(password: password, secretKey: nil)
        }
    }

    // MARK: Shared

    private func removeKit() {
        if let kitURL { try? FileManager.default.removeItem(at: kitURL) }
        kitURL = nil
    }

    func clearSecrets() {
        closeFolder()
        password = ""
        confirmation = ""
        verification = ""
        recoveryVerification = ""
        typedSecretKey = ""
        code = ""
    }

    func clearError() { errorText = nil }

    /// Run a step with the busy flag and one place that words every failure.
    func run(_ step: () async throws -> Void) async {
        busy = true
        errorText = nil
        defer { busy = false }
        do {
            try await step()
        } catch let failure as Onboarding.Failure {
            errorText = Self.text(failure, source: source)
        } catch let failure as SignInError {
            errorText = Self.text(failure)
        } catch let problem as FolderProblem {
            errorText = SyncSettingsView.text(problem)
        } catch {
            errorText = "Something went wrong. Try again."
        }
    }

    static func text(_ failure: Onboarding.Failure, source: Source = .drive) -> String {
        let place = source == .drive ? "that Google Drive" : "that folder"
        switch failure {
        case .noVaultInStorage: return "FigLock found no vault in \(place)."
        case .offline: return "FigLock could not reach \(place). Check your connection and try again."
        case .waitingForDownload:
            return "iCloud has not downloaded the vault in \(place) yet. Wait a moment and try again."
        case .foreignVault:
            let name = place.prefix(1).uppercased() + place.dropFirst()
            return "\(name) holds a different vault than this \(DeviceNoun.current)."
        default: return text(failure)
        }
    }
}

extension OnboardingModel {
    static func text(_ failure: Onboarding.Failure) -> String {
        switch failure {
        case .invalidCode: "That code is not valid, has expired, or belongs to a different vault."
        case .alreadyAnswered: "Someone already answered that code. Ask for a new one on your other device."
        case .joinFailed: "Could not join. Ask your other device for a new pairing code and try again."
        case .wrongPassword: "That password is not right. Try again."
        case .signIn: "Google Drive refused the sign-in. Sign in again."
        case .damaged: "The vault file is damaged."
        case .alreadyHasVault: "This \(DeviceNoun.current) already has a vault."
        default: "Something went wrong. Try again."
        }
    }

    static func text(_ failure: SignInError) -> String {
        switch failure {
        case .notConfigured: "Google sign-in is not set up in this build yet."
        case .cancelled: "Sign-in was cancelled."
        case .refused: "Google did not accept the sign-in. Try again."
        case .accessDenied:
            "Google was not given permission. Sign in again and allow FigLock to keep its vault in your Drive."
        case .clientRejected:
            "Google does not recognise this build of FigLock as a sign-in client. It needs an iOS OAuth client made for this app."
        case .codeRejected: "Google's sign-in code expired or was already used. Try again."
        case .noRefreshToken:
            "Google did not let FigLock stay signed in. Remove FigLock under your Google account's third-party access, then try again."
        case .broaderScope: "Google offered more access than FigLock asked for, so FigLock refused it. Try again."
        case .unavailable: "FigLock could not reach Google. Check your connection and try again."
        }
    }
}

extension OnboardingModel {
    /// A scanned QR code: fill the field and go on as if the code had been typed. Anything that is not an
    /// invite code is refused without touching storage.
    func pairFromScan(_ scanned: String) async {
        let text = scanned.trimmingCharacters(in: .whitespacesAndNewlines)
        guard inviteCodeIsValid(code: text) else {
            errorText = "That QR code is not a FigLock pairing code. Scan the one in Settings, Devices, Add device."
            return
        }
        code = text
        await beginPairing()
    }
}
