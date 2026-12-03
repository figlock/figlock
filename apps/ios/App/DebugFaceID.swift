#if DEBUG
    import CryptoKit
    import Foundation
    import Shared

    /// Debug builds only: `-figlock-fake-faceid` (a prompt that works) or `-figlock-fake-faceid-cancel` (a prompt the
    /// person dismisses) stand in for the Secure Enclave, which the simulator does not have, so the UI tests can see
    /// Face ID start by itself. The key is a software P-256 key kept in memory and the prompts are counted. With
    /// `-figlock-seed-demo` the seeded vault also has Face ID turned on. Nothing here is compiled into a release build.
    final class DebugFaceIDChip: QuickUnlockChip, @unchecked Sendable {
        private let lock = NSLock()
        private var key: P256.KeyAgreement.PrivateKey?
        private let cancels: Bool

        init(cancels: Bool) { self.cancels = cancels }

        static func fromLaunch() -> DebugFaceIDChip? {
            let arguments = ProcessInfo.processInfo.arguments
            if arguments.contains("-figlock-fake-faceid") { return DebugFaceIDChip(cancels: false) }
            if arguments.contains("-figlock-fake-faceid-cancel") { return DebugFaceIDChip(cancels: true) }
            return nil
        }

        var isAvailable: Bool { true }

        func createKey() throws -> Data {
            lock.withLock {
                let fresh = P256.KeyAgreement.PrivateKey()
                key = fresh
                return fresh.publicKey.x963Representation
            }
        }

        func publicPoint() throws -> Data {
            try lock.withLock {
                guard let key else { throw ChipError.keyMissing }
                return key.publicKey.x963Representation
            }
        }

        func agree(ephemeralPublic: Data, reason: String) async throws -> Data {
            if cancels { throw ChipError.cancelled }
            let current = lock.withLock { key }
            guard let current else { throw ChipError.keyMissing }
            let peer = try P256.KeyAgreement.PublicKey(x963Representation: ephemeralPublic)
            return try current.sharedSecretFromKeyAgreement(with: peer).withUnsafeBytes { Data($0) }
        }

        func deleteKey() throws { lock.withLock { key = nil } }
    }
#endif
