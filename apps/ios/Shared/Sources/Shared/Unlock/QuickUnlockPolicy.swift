import Foundation

/// When Face ID may stand in for the password (`crypto.md` 8, ADR-0054). It stays valid until something real ends it:
/// five misrecognised attempts in a row, a changed Face ID set, or a password changed on another device. There is no
/// idle, age or restart limit. The state is local to this phone and never synced.
public struct QuickUnlockPolicy: Codable, Equatable, Sendable {
    /// A full password unlock is needed after this many failed Face ID attempts in a row.
    public static let failureLimit = 5

    public enum Reason: String, Codable, Equatable, Sendable {
        case tooManyFailures
        /// Face ID or Touch ID enrolments changed (the system ended the key, ADR-0046), or the key is gone.
        case biometricsChanged
        case lockedByUser
        /// The vault no longer opens with the key Face ID holds: the password changed on another device.
        case passwordChanged

        /// States saved before ADR-0054 may name a limit that no longer exists. Quick unlock was ended then, so the
        /// password is needed once; it reads as a plain "enter your password".
        public init(from decoder: any Decoder) throws {
            let raw = try decoder.singleValueContainer().decode(String.self)
            self = Self(rawValue: raw) ?? .passwordChanged
        }
    }

    public enum Decision: Equatable, Sendable {
        case allowed
        case needsPassword(Reason)
    }

    public var failedAttempts: Int
    /// Set when a rule above (or the person) ended quick unlock. It stays until a full unlock turns it on again.
    public var endedBy: Reason?

    public init(failedAttempts: Int = 0, endedBy: Reason? = nil) {
        self.failedAttempts = failedAttempts
        self.endedBy = endedBy
    }

    /// Whether quick unlock may be tried now. A change of the enrolled faces is not decided here: the system ends the
    /// key itself (ADR-0046) and the unlock then finds it gone.
    public var decision: Decision {
        if let endedBy { return .needsPassword(endedBy) }
        if failedAttempts >= Self.failureLimit { return .needsPassword(.tooManyFailures) }
        return .allowed
    }

    /// A Face ID unlock worked.
    public mutating func recordQuickUnlock() {
        failedAttempts = 0
    }

    /// Face ID did not release the key. Cancelling is not a failure: only a recognised mismatch counts.
    public mutating func recordFailure() {
        failedAttempts += 1
    }
}

/// Slows down password guesses on this phone. The Argon2id cost already limits an offline attacker; this
/// stops someone holding an unlocked phone from guessing at the screen. The state survives a restart of the app,
/// so killing it does not reset the count.
public struct PasswordThrottle: Codable, Equatable, Sendable {
    /// Wrong passwords in a row that are free before entry pauses (the prototype says "3 tries").
    public static let freeAttempts = 3
    public static let firstPause: TimeInterval = 60
    public static let longestPause: TimeInterval = 3600

    public private(set) var failures: Int
    public private(set) var pausedUntil: Date?

    public init(failures: Int = 0, pausedUntil: Date? = nil) {
        self.failures = failures
        self.pausedUntil = pausedUntil
    }

    /// Tries left before entry pauses, or nil while it is already paused. After a pause ends, one more try is
    /// allowed and a wrong one pauses again for twice as long.
    public func triesLeft(now: Date) -> Int? {
        isPaused(now: now) ? nil : max(Self.freeAttempts - failures, 1)
    }

    public func isPaused(now: Date) -> Bool {
        guard let pausedUntil else { return false }
        return now < pausedUntil
    }

    public mutating func recordFailure(at now: Date) {
        failures += 1
        guard failures >= Self.freeAttempts else { return }
        // 1 minute at the third failure, doubling with each further one, up to an hour.
        let doublings = min(failures - Self.freeAttempts, 6)
        let pause = min(Self.firstPause * pow(2, Double(doublings)), Self.longestPause)
        pausedUntil = now.addingTimeInterval(pause)
    }

    public mutating func recordSuccess() {
        self = PasswordThrottle()
    }
}

extension Date {
    /// The start of the next whole minute, or this instant if it is already on a minute. A time shown without
    /// seconds must not be earlier than the moment it stands for, or someone acting at that minute is too early.
    public var roundedUpToMinute: Date {
        let seconds = timeIntervalSinceReferenceDate
        return Date(timeIntervalSinceReferenceDate: (seconds / 60).rounded(.up) * 60)
    }
}

extension QuickUnlockPolicy.Reason {
    /// Why quick unlock ended, in a sentence, for the AutoFill screen that cannot ask for the password. The names
    /// follow the device (Face ID or Touch ID, iPhone or iPad).
    public func endedText(biometry: Biometry = .current, device: String = DeviceNoun.current) -> String {
        switch self {
        case .tooManyFailures: "\(biometry.name) did not recognise you too often."
        case .biometricsChanged: "\(biometry.name) on this \(device) changed."
        case .lockedByUser: "FigLock was locked by you."
        case .passwordChanged: "Your password changed on another device."
        }
    }
}
