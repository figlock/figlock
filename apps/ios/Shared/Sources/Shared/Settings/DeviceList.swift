import FigLockFFI
import Foundation

/// One row of the device list.
public struct DeviceRow: Identifiable, Equatable, Sendable {
    public let id: String
    /// What the vault knows the device as; nil when it never had a name (an old revocation, ADR-0036).
    public let vaultName: String?
    /// The name given on this iPhone, if any.
    public let nickname: String?
    public let fingerprint: String
    /// When the vault recorded the device; nil when it did not say.
    public let addedAt: Date?
    public let isThisDevice: Bool

    /// What the list shows.
    public var displayName: String { nickname ?? vaultName ?? "Unnamed device" }
}

public enum DeviceList {
    /// The devices with access to the vault, this iPhone at the top and the rest by name. A revoked device has no
    /// access any more and is not listed. A live entry that a later entry of the same device replaces (the phone was
    /// removed and added again, ADR-0044) is not listed either.
    public static func rows(entries: [DeviceEntry], nicknames: [String: String]) -> [DeviceRow] {
        entries.filter { $0.revokedMs == nil && $0.replacedBy == nil }.map { entry in
            DeviceRow(
                id: entry.id,
                vaultName: entry.name,
                nickname: nicknames[entry.id],
                fingerprint: entry.fingerprint,
                addedAt: entry.addedMs.map { Date(timeIntervalSince1970: TimeInterval($0) / 1000) },
                isThisDevice: entry.isThisDevice)
        }.sorted {
            if $0.isThisDevice != $1.isThisDevice { return $0.isThisDevice }
            return $0.displayName.localizedCaseInsensitiveCompare($1.displayName) == .orderedAscending
        }
    }
}
