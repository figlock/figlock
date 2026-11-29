import Foundation

/// What a device that was removed from the vault is told (`pairing-recovery.md` 4, step 6). The date is the removal;
/// the vault does not record who removed the device, so the message does not either.
public enum RemovedDevice {
    public static func message(removedAt: Date?) -> String {
        let when = removedAt.map { " on \($0.formatted(.dateTime.day().month(.wide).year()))" } ?? ""
        return
            "This device was removed from the vault\(when). Changes made here are no longer accepted. Your copy stays readable. Remove the vault from this device, or join again with a new invite."
    }
}
