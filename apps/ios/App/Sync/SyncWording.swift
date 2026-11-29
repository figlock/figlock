import Shared
import SwiftUI

/// The words and look of each sync state (ADR-0026 table, ADR-0043). One place, so the vault list chip, the Sync
/// screen and the remote's own screen never disagree.
extension RemoteState {
    enum Tone { case good, busy, warn, off }

    var title: String {
        switch phase {
        case .idle: lastSyncMs == nil ? "Not synced yet" : "Synced"
        case .syncing: "Syncing"
        case .synced: "Synced"
        case .unavailable(let problem): problem.title
        default: problemTitle
        }
    }

    private var problemTitle: String {
        switch phase {
        case .offline: "Offline"
        case .signInNeeded: "Sign in again"
        case .waitingForDownload: "Waiting for iCloud"
        case .differentVault: "Different vault"
        case .remoteLost: "Vault not found"
        case .damaged: "Vault file damaged"
        default: "Sync failed"
        }
    }

    func detail(for entry: RemoteEntry, now: Date = Date()) -> String {
        let place = entry.kind == .drive ? "Google Drive" : entry.name
        switch phase {
        case .idle where lastSyncMs == nil: return "Not tried yet."
        case .idle, .synced: return lastSyncMs.map { "Last synced \(Self.when($0, now: now))." } ?? "Synced."
        case .syncing: return "Checking for changes."
        case .unavailable(let problem): return problem.detail(place: place)
        default: return problemDetail(place: place)
        }
    }

    private func problemDetail(place: String) -> String {
        switch phase {
        case .offline: "No connection. Changes save on this \(DeviceNoun.current) and go up when you are back online."
        case .signInNeeded: "Google needs you to sign in again. Sync with Google Drive is paused."
        case .waitingForDownload:
            "iCloud has not finished downloading files in \(place). FigLock asks for them again shortly."
        case .differentVault: "\(place) holds a different vault than this \(DeviceNoun.current). Nothing was merged."
        case .remoteLost:
            "The copy of your vault in \(place) is gone. Upload this \(DeviceNoun.current)'s copy there again?"
        case .damaged: "The vault file in \(place) cannot be read. Nothing was changed."
        default: "Something went wrong. FigLock tries again shortly."
        }
    }

    var symbol: String {
        switch phase {
        case .idle: "circle.dashed"
        case .syncing: "arrow.triangle.2.circlepath"
        case .synced: "checkmark.circle.fill"
        case .offline: "wifi.slash"
        case .waitingForDownload: "icloud.and.arrow.down"
        default: "exclamationmark.triangle.fill"
        }
    }

    var tone: Tone {
        switch phase {
        case .synced: .good
        case .syncing: .busy
        case .idle, .offline, .waitingForDownload: .off
        default: .warn
        }
    }

    static func when(_ millis: UInt64, now: Date) -> String {
        let date = Date(timeIntervalSince1970: Double(millis) / 1000)
        if now.timeIntervalSince(date) < 60 { return "just now" }
        return date.formatted(.relative(presentation: .named, unitsStyle: .wide))
    }
}

extension RemoteState.Tone {
    var color: Color {
        switch self {
        case .good: FLColor.success
        case .busy: FLColor.textLink
        case .warn: FLColor.warning
        case .off: FLColor.textSecondary
        }
    }

    var background: Color {
        switch self {
        case .good: FLColor.successSubtle
        case .busy: FLColor.primarySubtle
        case .warn: FLColor.warningSubtle
        case .off: FLColor.surfaceSunken
        }
    }
}

extension FolderProblem {
    var title: String {
        switch self {
        case .missing: "Folder not found"
        case .pickAgain: "Pick the folder again"
        case .insideVault: "Folder not allowed"
        case .alreadyRemote: "Already syncing"
        case .iCloudOff: "iCloud Drive is off"
        case .denied: "No access"
        default: "Folder not usable"
        }
    }

    func detail(place: String) -> String {
        switch self {
        case .missing:
            "\(place) was moved or deleted. FigLock does not create it again. Pick it again or stop syncing with it."
        case .pickAgain: "iOS no longer lets FigLock open \(place). Pick the folder again."
        case .insideVault: "\(place) overlaps the vault on this \(DeviceNoun.current), so it cannot be a sync folder."
        case .alreadyRemote: "\(place) is, or overlaps, a folder FigLock already syncs with."
        case .iCloudOff: "Turn on iCloud Drive in Settings, under your name, then iCloud. Then sync again."
        case .denied: "The Files app did not let FigLock read \(place)."
        default: "FigLock cannot use \(place) right now."
        }
    }
}

extension RemoteEntry {
    /// The row icon: Drive is a globe, a picked folder (iCloud Drive or any other) a folder.
    var symbol: String { kind == .drive ? "globe" : "folder" }
}

extension SyncStatusLine {
    /// The words for the line under the Vault title (a problem uses its own title).
    var text: String {
        switch self {
        case .attention: "Needs attention"
        case .offline: "Offline"
        case .syncing: "Syncing"
        case .synced: "Synced"
        }
    }

    var symbol: String {
        switch self {
        case .attention: "exclamationmark.triangle.fill"
        case .offline: "icloud.slash"
        case .syncing: "arrow.triangle.2.circlepath"
        case .synced: "icloud"
        }
    }

    var color: Color {
        switch self {
        case .attention: FLColor.warning
        case .offline: FLColor.textSecondary
        case .syncing: FLColor.textSecondary
        case .synced: FLColor.success
        }
    }
}
