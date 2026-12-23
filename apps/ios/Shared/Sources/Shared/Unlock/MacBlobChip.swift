#if os(macOS)
    import CryptoKit
    import Foundation
    import LocalAuthentication
    import Security

    /// `QK` on a Mac: a Secure Enclave key kept as an opaque blob in a file (`quick-unlock.qk`), not as a keychain item.
    /// The desktop app and the CLI made it (`figlock-biometric/swift/enclave.swift`, ADR-0025) and the AutoFill extension
    /// only reads a copy of it, so it can ask for Touch ID but never make, replace or delete the key (ADR-0057).
    /// `canCreate` is for tests and the demo publisher: it lets `createKey` make a key the way the CLI does.
    public struct MacBlobChip: QuickUnlockChip {
        private let blobFile: URL
        private let canCreate: Bool

        public init(blobFile: URL, canCreate: Bool = false) {
            self.blobFile = blobFile
            self.canCreate = canCreate
        }

        public var isAvailable: Bool { SecureEnclave.isAvailable }

        public func createKey() throws -> Data {
            guard canCreate, isAvailable else { throw ChipError.unavailable }
            var error: Unmanaged<CFError>?
            guard
                let access = SecAccessControlCreateWithFlags(
                    nil, kSecAttrAccessibleWhenUnlockedThisDeviceOnly, [.privateKeyUsage, .userPresence], &error)
            else { throw ChipError.failed }
            do {
                let key = try SecureEnclave.P256.KeyAgreement.PrivateKey(accessControl: access)
                try key.dataRepresentation.write(to: blobFile, options: .atomic)
                return key.publicKey.x963Representation
            } catch {
                throw ChipError.failed
            }
        }

        /// Only a chip that may create removes: the extension has no key of its own, and the app's copy is not its to remove.
        public func deleteKey() throws {
            if canCreate { try? FileManager.default.removeItem(at: blobFile) }
        }

        private func load(context: LAContext?) throws -> SecureEnclave.P256.KeyAgreement.PrivateKey {
            guard let blob = try? Data(contentsOf: blobFile) else { throw ChipError.keyMissing }
            do {
                if let context {
                    return try SecureEnclave.P256.KeyAgreement.PrivateKey(
                        dataRepresentation: blob, authenticationContext: context)
                }
                return try SecureEnclave.P256.KeyAgreement.PrivateKey(dataRepresentation: blob)
            } catch {
                throw ChipError.keyMissing
            }
        }

        public func publicPoint() throws -> Data {
            try load(context: nil).publicKey.x963Representation
        }

        public func agree(ephemeralPublic: Data, reason: String) async throws -> Data {
            let file = blobFile
            // The system call blocks while the person touches the sensor, so it stays off the main thread.
            return try await Task.detached {
                let context = LAContext()
                context.localizedReason = reason
                let key = try MacBlobChip(blobFile: file).load(context: context)
                guard let peer = try? P256.KeyAgreement.PublicKey(x963Representation: ephemeralPublic) else {
                    throw ChipError.failed
                }
                do {
                    let secret = try key.sharedSecretFromKeyAgreement(with: peer)
                    return secret.withUnsafeBytes { Data($0) }
                } catch {
                    if let authError = error as? LAError {
                        switch authError.code {
                        case .userCancel, .appCancel, .systemCancel: throw ChipError.cancelled
                        case .authenticationFailed, .userFallback: throw ChipError.authFailed
                        default: throw ChipError.failed
                        }
                    }
                    throw ChipError.failed
                }
            }.value
        }
    }
#endif
