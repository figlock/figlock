import FigLockFFI
import Foundation

/// Face ID unlock of the vault: the Account Unlock Key wrapped to a Secure Enclave key (`crypto.md` 8, ADR-0025).
///
/// The blob and the policy state live in the device folder of the container, which is excluded from backups; the
/// key lives in the chip. The wrap and unwrap are the Rust functions of `figlock-core`; this type only moves
/// bytes between the chip, the files and those functions, and enforces the policy limits.
public struct QuickUnlock: Sendable {
    public enum Status: Equatable, Sendable {
        /// The person has not turned it on, or the device cannot do it.
        case off
        /// Face ID can be tried now.
        case ready
        /// It was on, a rule ended it, and the password is needed once to turn it on again.
        case needsPassword(QuickUnlockPolicy.Reason)
    }

    public enum Failure: Error, Equatable, Sendable {
        case off
        case needsPassword(QuickUnlockPolicy.Reason)
        /// The person dismissed the prompt. Nothing is counted against them.
        case cancelled
        /// Face ID did not recognise the person. `triesLeft` is how many more prompts before the password is needed.
        case notRecognised(triesLeft: Int)
        case failed
    }

    private struct Saved: Codable {
        var wanted: Bool
        var policy: QuickUnlockPolicy?
    }

    private let chip: any QuickUnlockChip
    private let stateFile: URL
    private let blobFile: URL

    public init(
        container: VaultContainer,
        chip: any QuickUnlockChip,
    ) {
        self.chip = chip
        self.stateFile = container.deviceFolder.appendingPathComponent("quick-unlock.json")
        self.blobFile = container.deviceFolder.appendingPathComponent("quick-unlock.blob")
    }

    public var isAvailable: Bool { chip.isAvailable }

    // MARK: State

    private func load() -> Saved {
        guard let data = try? Data(contentsOf: stateFile), let saved = try? JSONDecoder().decode(Saved.self, from: data)
        else { return Saved(wanted: false, policy: nil) }
        return saved
    }

    private func save(_ saved: Saved) throws {
        try FileManager.default.createDirectory(
            at: stateFile.deletingLastPathComponent(), withIntermediateDirectories: true)
        let data = try JSONEncoder().encode(saved)
        try data.write(to: stateFile, options: [.atomic, .completeFileProtectionUntilFirstUserAuthentication])
    }

    /// Whether the person wants Face ID, whatever state the key is in.
    public var isWanted: Bool { load().wanted }

    public func status() -> Status {
        let saved = load()
        guard saved.wanted, chip.isAvailable else { return .off }
        guard let policy = saved.policy, FileManager.default.fileExists(atPath: blobFile.path) else {
            return .needsPassword(saved.policy?.endedBy ?? .passwordChanged)
        }
        switch policy.decision {
        case .allowed: return .ready
        case .needsPassword(let reason): return .needsPassword(reason)
        }
    }

    // MARK: Turn on, off

    /// Turn Face ID on, or on again after a full unlock. `key` is the unlock key the password just gave.
    /// Creates a fresh hardware key and wraps `key` to it. No prompt. Throws when the device cannot do it, and
    /// leaves nothing half done: either the key, the blob and the state are all there or Face ID stays off.
    public func enable(key: UnlockKey, vaultId: String, deviceId: String) throws {
        guard chip.isAvailable else { throw ChipError.unavailable }
        do {
            let publicPoint = try chip.createKey()
            let blob = try key.sealForQuickUnlock(qkPublic: publicPoint, vaultId: vaultId, deviceId: deviceId)
            try blob.write(to: blobFile, options: [.atomic, .completeFileProtectionUntilFirstUserAuthentication])
            try save(Saved(wanted: true, policy: QuickUnlockPolicy()))
        } catch {
            removeKeyMaterial()
            throw error
        }
    }

    /// A full password unlock worked while Face ID is wanted but was ended by a rule: turn it on again.
    /// Returns whether it did.
    @discardableResult
    public func renewAfterFullUnlock(key: UnlockKey, vaultId: String, deviceId: String) -> Bool {
        let saved = load()
        guard saved.wanted, chip.isAvailable else { return false }
        if case .ready = status() {
            // Still valid: only the failure count restarts.
            var policy = saved.policy
            policy?.failedAttempts = 0
            try? save(Saved(wanted: true, policy: policy))
            return true
        }
        return (try? enable(key: key, vaultId: vaultId, deviceId: deviceId)) != nil
    }

    /// The person turned Face ID off, or the vault was removed from this phone: key, blob and state all go.
    public func disable() {
        removeKeyMaterial()
        try? FileManager.default.removeItem(at: stateFile)
    }

    /// A rule ended it (`crypto.md` 8): the key and blob go, the person's wish stays, so the next full unlock
    /// can turn it on again.
    public func end(_ reason: QuickUnlockPolicy.Reason) {
        removeKeyMaterial()
        var saved = load()
        guard saved.wanted else { return }
        var policy = saved.policy ?? QuickUnlockPolicy()
        policy.endedBy = reason
        saved.policy = policy
        try? save(saved)
    }

    private func removeKeyMaterial() {
        try? chip.deleteKey()
        try? FileManager.default.removeItem(at: blobFile)
    }

    // MARK: Unlock

    /// Ask for Face ID and return the unlock key. The check order is: the rules of `crypto.md` 8 first (no prompt
    /// when one is hit), then the chip.
    public func unlock(vaultId: String, deviceId: String, reason: String) async throws -> UnlockKey {
        let saved = load()
        guard saved.wanted, chip.isAvailable else { throw Failure.off }
        guard var policy = saved.policy, let blob = try? Data(contentsOf: blobFile) else {
            throw Failure.needsPassword(saved.policy?.endedBy ?? .passwordChanged)
        }
        switch policy.decision {
        case .allowed: break
        case .needsPassword(let why):
            end(why)
            throw Failure.needsPassword(why)
        }

        do {
            let qkPublic = try chip.publicPoint()
            let ephemeral = try quickUnlockEphemeralPublic(blob: blob)
            let shared = try await chip.agree(ephemeralPublic: ephemeral, reason: reason)
            let key = try openQuickUnlock(
                blob: blob, qkPublic: qkPublic, shared: shared, vaultId: vaultId, deviceId: deviceId)
            policy.recordQuickUnlock()
            try? save(Saved(wanted: true, policy: policy))
            return key
        } catch ChipError.cancelled {
            throw Failure.cancelled
        } catch ChipError.authFailed {
            policy.recordFailure()
            try? save(Saved(wanted: true, policy: policy))
            if policy.failedAttempts >= QuickUnlockPolicy.failureLimit {
                end(.tooManyFailures)
                throw Failure.needsPassword(.tooManyFailures)
            }
            throw Failure.notRecognised(triesLeft: QuickUnlockPolicy.failureLimit - policy.failedAttempts)
        } catch ChipError.keyMissing {
            // The system removed the key (passcode or biometrics reset), or the blob belongs to another chip.
            end(.biometricsChanged)
            throw Failure.needsPassword(.biometricsChanged)
        } catch is FigLockError {
            // A blob that does not open (damaged, another vault, another device) is as good as gone.
            end(.biometricsChanged)
            throw Failure.needsPassword(.biometricsChanged)
        } catch {
            // Lockout, a busy keychain and the like are not the end of quick unlock: keep the key and try later.
            throw Failure.failed
        }
    }
}
