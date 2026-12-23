import FigLockFFI

/// The one place the apps reach the Rust core. Later tickets (FIG-159 onwards) put the vault storage and the
/// session on top of this; for now it proves the library links and answers.
public enum FigLockCore {
    /// Argon2id cost parameters.
    public struct Kdf: Equatable, Sendable {
        public let memoryKiB: UInt32
        public let iterations: UInt32
        public let parallelism: UInt32
    }

    /// The Argon2id profile a real vault is created with.
    public static var defaultKdf: Kdf {
        let settings = defaultKdfSettings()
        return Kdf(memoryKiB: settings.mKib, iterations: settings.t, parallelism: settings.p)
    }

    /// True when `text` is a well formed Secret Key (`FL1-...`).
    public static func isValidSecretKey(_ text: String) -> Bool {
        secretKeyIsValid(text: text)
    }

    /// A Secret Key or Recovery Key as it should read in the field once `text` is typed or pasted: dashes after
    /// every four characters, upper case. `caret` counts characters from the start. The Rust core owns the rules
    /// so every app formats alike (FIG-323).
    public static func formattedKey(_ text: String, caret: Int) -> (text: String, caret: Int) {
        let out = FigLockFFI.formatKeyInput(text: text, caret: UInt32(max(0, caret)))
        return (out.text, Int(out.caret))
    }

    /// A pairing code as it should read in the field once `text` is typed, pasted or scanned: a dash after every
    /// four characters, upper case, at most 20 characters. `caret` counts characters from the start. The Rust core
    /// owns the rules, so the iPhone formats the code as Android does. This does not check the code.
    public static func formattedInviteCode(_ text: String, caret: Int) -> (text: String, caret: Int) {
        let out = FigLockFFI.formatInviteInput(text: text, caret: UInt32(max(0, caret)))
        return (out.text, Int(out.caret))
    }
}
