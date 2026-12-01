import FigLockFFI
import Foundation

/// The trusted side of pairing on a phone (`pairing-recovery.md` 3.2): open an invite in the vault's storage, show
/// its code, wait for the new device's request, and approve it. The invite secret lives inside the Rust handle;
/// this class only holds the text to draw and the storage to talk to.
public final class DeviceInvite: @unchecked Sendable {
    /// What the person is asked to approve. The fingerprint is shown on the new device too.
    public struct Request: Equatable, Sendable {
        public let deviceName: String
        public let fingerprint: String
    }

    public enum Failure: Error, Equatable, Sendable {
        /// The invite ran out (10 minutes). Make a new one.
        case expired
        /// This phone keeps no Secret Key and none was typed (or it is not well formed).
        case secretKeyNeeded
        /// This device was removed from the vault, or the vault is locked.
        case notAllowed
        /// The storage could not be reached, or refused the write.
        case storage
        /// The vault refused: the invite expired, or the device is already in it.
        case failed
        /// The device is in the vault but its record or answer has not reached the storage. `approve` again to retry
        /// only the uploads; the invite stays open.
        case uploadPending
    }

    /// `XXXX-XXXX-XXXX-XXXX-XXXX`, as text and as the QR code. Held only while the invite is open.
    public let code: String
    /// The QR modules for `code`, one string per row of `1` and `0`, the same picture the desktop draws.
    public let qrRows: [String]
    public let expiresAt: Date

    private let handle: InviteHandle
    private let session: VaultSession
    private let remote: any BlobStoreFfi
    private let local: (any BlobStoreFfi)?
    private let releaseOnce: @Sendable () -> Void
    private let now: @Sendable () -> Date
    private var opened: Request?
    private var pending: ApprovalFiles?

    private init(
        start: InviteStart, qrRows: [String], session: VaultSession, remote: any BlobStoreFfi,
        local: (any BlobStoreFfi)?, release: @escaping @Sendable () -> Void, now: @escaping @Sendable () -> Date
    ) {
        code = start.code
        self.qrRows = qrRows
        expiresAt = Date(timeIntervalSince1970: Double(start.expiresMs) / 1000)
        handle = start.handle
        self.session = session
        self.remote = remote
        self.local = local
        let once = Once()
        releaseOnce = { once.run(release) }
        self.now = now
    }

    /// Open an invite and store its `.inv` in `remote`, where the new device finds it. `release` runs when the
    /// invite ends (for a folder, it lets go of the security scope). `local` also receives the new device's record,
    /// so this phone's copy has it before the next sync.
    public static func open(
        session: VaultSession, remote: any BlobStoreFfi, local: (any BlobStoreFfi)? = nil,
        release: @escaping @Sendable () -> Void = {}, now: @escaping @Sendable () -> Date = { Date() }
    ) throws -> DeviceInvite {
        let start: InviteStart
        do {
            start = try session.createInvite(nowMs: ms(now()))
        } catch FigLockError.Locked, FigLockError.DeviceRemoved {
            throw Failure.notAllowed
        } catch {
            throw Failure.failed
        }
        do {
            try remote.putNew(path: start.inv.path, bytes: start.inv.bytes)
            return DeviceInvite(
                start: start, qrRows: try qrModules(text: start.code), session: session, remote: remote, local: local,
                release: release, now: now)
        } catch {
            try? remote.delete(path: start.inv.path)
            throw error is StoreFailure ? Failure.storage : Failure.failed
        }
    }

    public var isExpired: Bool { ms(now()) >= UInt64(expiresAt.timeIntervalSince1970 * 1000) }

    /// Look for the new device's request. Nil while there is none. A file that does not open under this invite is
    /// deleted (anyone can write to the inbox). Once a request has opened it is returned again by every call.
    public func checkForRequest() throws -> Request? {
        if let opened { return opened }
        if isExpired { throw Failure.expired }
        let bytes: Data
        do {
            bytes = try remote.get(path: handle.requestPath())
        } catch StoreFailure.NotFound {
            return nil
        } catch {
            throw Failure.storage
        }
        do {
            guard let shown = try handle.openRequest(bytes: bytes, nowMs: ms(now())) else {
                try? remote.delete(path: handle.requestPath())
                return nil
            }
            let request = Request(deviceName: shown.deviceName, fingerprint: shown.fingerprint)
            opened = request
            return request
        } catch {
            throw Failure.failed
        }
    }

    /// Approve the opened request: the signed record first, then the sealed answer, then the inbox files go.
    /// `secretKey` is the vault's (`SettingsService.approvalSecretKey`). The invite ends afterwards. If an upload
    /// fails after the vault accepted the device, this throws `uploadPending` and the invite stays open: calling
    /// `approve` again only repeats the uploads.
    public func approve(secretKey: String) throws {
        if let pending { return try upload(pending) }
        guard opened != nil else { throw Failure.failed }
        let files: ApprovalFiles
        do {
            files = try handle.approve(session: session, secretKey: secretKey, nowMs: ms(now()))
        } catch FigLockError.InvalidInput {
            throw Failure.secretKeyNeeded
        } catch FigLockError.Locked, FigLockError.DeviceRemoved {
            throw Failure.notAllowed
        } catch {
            throw Failure.failed
        }
        pending = files
        try upload(files)
    }

    private func upload(_ files: ApprovalFiles) throws {
        do {
            try remote.putReplace(path: files.record.path, bytes: files.record.bytes)
            try local?.putReplace(path: files.record.path, bytes: files.record.bytes)
            do {
                try remote.putNew(path: files.response.path, bytes: files.response.bytes)
            } catch StoreFailure.Exists {}
        } catch {
            throw Failure.uploadPending
        }
        pending = nil
        for path in files.remove { try? remote.delete(path: path) }
        releaseOnce()
    }

    /// The person cancelled, declined, or the invite ran out: take its files out of the inbox.
    public func end() {
        for path in handle.cleanupPaths() { try? remote.delete(path: path) }
        releaseOnce()
    }

    private static func ms(_ date: Date) -> UInt64 { UInt64(max(0, date.timeIntervalSince1970) * 1000) }
    private func ms(_ date: Date) -> UInt64 { Self.ms(date) }
}

private final class Once: @unchecked Sendable {
    private let lock = NSLock()
    private var done = false

    func run(_ work: () -> Void) {
        lock.lock()
        let first = !done
        done = true
        lock.unlock()
        if first { work() }
    }
}
