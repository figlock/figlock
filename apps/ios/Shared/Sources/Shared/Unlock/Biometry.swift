import Foundation
import LocalAuthentication
import UIKit

/// Which biometric the device has, so every sentence, button and icon names the right one: Face ID on an iPhone or
/// an iPad Pro, Touch ID on an iPad with the sensor in the top button (ADR-0048 decision 7). Nothing outside this
/// type spells "Face ID" for the person. The quick unlock key is bound to the enrolled set whichever it is (ADR-0046),
/// so the code that unlocks does not care; only the words do.
public struct Biometry: Equatable, Sendable {
    public enum Kind: Equatable, Sendable {
        case faceID, touchID, opticID
        /// No biometric hardware, or the system does not say (an iPad on a passcode only).
        case none
    }

    public let kind: Kind

    public init(kind: Kind) { self.kind = kind }

    public init(_ type: LABiometryType) {
        switch type {
        case .faceID: self.init(kind: .faceID)
        case .touchID: self.init(kind: .touchID)
        case .opticID: self.init(kind: .opticID)
        default: self.init(kind: .none)
        }
    }

    /// The device's biometric. The system fills `biometryType` once a policy was asked about, enrolled or not, so
    /// this is right before anyone has added a face or fingerprint.
    public static var current: Biometry {
        let context = LAContext()
        var error: NSError?
        _ = context.canEvaluatePolicy(.deviceOwnerAuthenticationWithBiometrics, error: &error)
        return Biometry(context.biometryType)
    }

    /// "Face ID", "Touch ID", "Optic ID"; "Face ID or Touch ID" when the device does not say.
    public var name: String {
        switch kind {
        case .faceID: "Face ID"
        case .touchID: "Touch ID"
        case .opticID: "Optic ID"
        case .none: "Face ID or Touch ID"
        }
    }

    /// The SF Symbol for the unlock button and Settings.
    public var symbol: String {
        switch kind {
        case .faceID: "faceid"
        case .touchID: "touchid"
        case .opticID: "opticid"
        case .none: "lock.shield"
        }
    }

    /// "a face is added or removed" or "a fingerprint ...": what changes the enrolled set, for the Settings footer.
    public var changeExample: String {
        switch kind {
        case .touchID: "a fingerprint is added or removed"
        case .opticID: "an iris is added or removed"
        default: "a face is added or removed"
        }
    }

    /// What the person sees for "the passcode as well": the system sheet falls back to it.
    public var orPasscode: String { "\(name) or your passcode" }

    /// The text of the `NSFaceIDUsageDescription` style reason for a system prompt.
    public func unlockReason(_ what: String) -> String { "Use \(name) to \(what)" }
}

/// "iPhone" or "iPad", for sentences that name this device (`UIDevice.model`, not the idiom, so a layout never
/// depends on it).
public enum DeviceNoun {
    /// The SF Symbol of this device, for the "this device" row of the device list.
    public static var symbol: String { current == "iPad" ? "ipad" : "iphone" }

    public static var current: String {
        switch UIDevice.current.model {
        case let model where model.hasPrefix("iPad"): "iPad"
        default: "iPhone"
        }
    }
}
