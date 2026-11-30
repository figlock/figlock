import AuthenticationServices
import Foundation
import Observation

/// Whether FigLock is turned on as a password provider in iOS Settings, as a protocol so tests and UI tests do not
/// need the system.
public protocol AutofillStatusReading: Sendable {
    func isEnabled() async -> Bool
}

public struct SystemAutofillStatus: AutofillStatusReading {
    public init() {}
    public func isEnabled() async -> Bool { await ASCredentialIdentityStore.shared.state().isEnabled }
}

/// A fixed answer, for debug builds and tests.
public struct FixedAutofillStatus: AutofillStatusReading {
    public let enabled: Bool
    public init(enabled: Bool) { self.enabled = enabled }
    public func isEnabled() async -> Bool { enabled }
}

/// What the app knows about AutoFill being on (FIG-324). The last onboarding step and the Settings row show only
/// while it is off; `refresh` is called each time the app returns to the foreground, so both go away after the
/// person turns it on in iOS Settings, and it hands the QuickType identities another try (FIG-327).
@MainActor
@Observable
public final class AutofillSetup {
    /// Nil until the first read, so no screen flashes a prompt that is not needed.
    public private(set) var isEnabled: Bool?
    @ObservationIgnored private let status: any AutofillStatusReading
    @ObservationIgnored private let identities: CredentialIdentitySync?

    public init(status: any AutofillStatusReading = SystemAutofillStatus(), identities: CredentialIdentitySync? = nil) {
        self.status = status
        self.identities = identities
    }

    /// True only when AutoFill is known to be off.
    public var needsSetup: Bool { isEnabled == false }

    public func refresh() async {
        let enabled = await status.isEnabled()
        isEnabled = enabled
        if enabled { identities?.retry() }
    }

    /// Open the system page where FigLock is turned on as a password provider.
    public func openSystemSettings() async {
        try? await ASSettingsHelper.openCredentialProviderAppSettings()
    }
}
