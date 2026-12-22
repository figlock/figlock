import FigLockFFI
import Shared
import SwiftUI
import UIKit

/// What the screens know about syncing: one row per remote, each with its own state (ADR-0043), and the actions
/// that add, remove and run them. The work itself is `RemoteSyncCoordinator` in `Shared`.
@MainActor
@Observable
final class SyncModel {
    struct Row: Identifiable, Equatable {
        let entry: RemoteEntry
        var state: RemoteState
        var id: String { entry.id }
    }

    private(set) var rows: [Row] = []
    /// Counts syncs that changed the local vault, so the vault list reloads.
    private(set) var changeCount = 0
    private(set) var isSyncing = false
    /// True for a few seconds after a sync finished cleanly, so the vault list can say "Synced" and then go quiet.
    private(set) var justSynced = false
    private var syncedReset: Task<Void, Never>?
    /// Why a picked folder was just dropped from the list, until the Sync screen has said so.
    var refusal: FolderProblem?

    let list: RemoteList
    let drive: DriveConnection
    private let vault: LocalVault
    private let coordinator: RemoteSyncCoordinator
    private var loop: Task<Void, Never>?
    /// Sends a local write on its way at once (FIG-261). Built after `init`, because it calls back into the model.
    private var pusher: PushScheduler?

    init(
        vault: LocalVault, keeper: SecretKeyKeeper, drive: DriveConnection
    ) {
        self.vault = vault
        self.drive = drive
        let list = RemoteList(container: vault.container)
        self.list = list
        list.adoptSignedInDrive(signedIn: drive.isSignedIn)
        coordinator = RemoteSyncCoordinator(
            .init(
                vault: vault, list: list, drive: { [drive] in drive.remoteIfSignedIn() },
                deviceId: {
                    guard case .ready(let id, _) = vault.status() else { return nil }
                    return (try? keeper.deviceKeys(vaultId: id))?.deviceId()
                }))
        pusher = PushScheduler { [weak self] in await self?.runKeepingAlive(force: true) }
        Task { await reload() }
    }

    // MARK: Reading

    func reload() async {
        var next: [Row] = []
        for entry in list.entries() {
            let state = await coordinator.state(of: entry)
            if state.refuses(entry) {
                list.remove(id: entry.id)
                await coordinator.forget(id: entry.id)
                refusal = .differentVault
                continue
            }
            next.append(Row(entry: entry, state: state))
        }
        if next != rows { rows = next }
        isSyncing = next.contains { $0.state.phase == .syncing }
    }

    func row(id: String) -> Row? { rows.first { $0.id == id } }

    /// Where a pairing invite goes: the first place this phone mirrors to (Google Drive before a folder), opened for the
    /// invite. Nil when there is no such place or it cannot be opened right now.
    func openPairingRemote() async -> RemoteSyncCoordinator.OpenedRemote? {
        let entries = list.entries()
        guard let entry = entries.first(where: { $0.kind == .drive }) ?? entries.first else { return nil }
        return await coordinator.openRemote(entry)
    }

    /// The one line for the vault list and the Settings value.
    var summary: String {
        guard !rows.isEmpty else { return "This \(DeviceNoun.current) only" }
        return rows.map(\.entry.name).joined(separator: ", ")
    }

    /// The line under the Vault title: nothing, "Syncing", "Synced" (for 3 seconds) or "Offline".
    var statusLine: SyncStatusLine? {
        SyncStatusLine.resolve(phases: rows.map(\.state.phase), isSyncing: isSyncing, justSynced: justSynced)
    }

    private var lastSyncStamp: UInt64? { rows.compactMap(\.state.lastSyncMs).max() }

    /// Show "Synced" now and take it away after `SyncStatusLine.syncedVisibleSeconds`, but only when a sync really ran (the newest finish time moved): a run skipped for back-off stays quiet.
    private func flashSynced(since before: UInt64?) {
        guard lastSyncStamp != before, rows.allSatisfy({ $0.state.phase == .synced }) else { return }
        justSynced = true
        syncedReset?.cancel()
        syncedReset = Task { [weak self] in
            try? await Task.sleep(for: .seconds(SyncStatusLine.syncedVisibleSeconds))
            guard !Task.isCancelled else { return }
            self?.justSynced = false
        }
    }

    var attentionRows: [Row] { rows.filter { $0.state.needsAttention } }

    // MARK: Running

    /// Sync every remote that is due. A person asking for it (`force`) skips the back-off.
    func syncNow(force: Bool) async {
        guard !list.entries().isEmpty else { return }
        let before = lastSyncStamp
        isSyncing = true
        let work = Task { await coordinator.syncAll(force: force) }
        // Show "syncing" on the rows while the work runs.
        let watcher = Task {
            while !Task.isCancelled {
                await reload()
                try? await Task.sleep(for: .milliseconds(400))
            }
        }
        let wasWaiting = rows.contains { $0.state.phase == .waitingForDownload }
        let pulled = await work.value
        watcher.cancel()
        await reload()
        // Files that arrived late change what the log holds, even when this run pulled none itself (iCloud may
        // have delivered them into the folder between runs): read the vault again once nothing is missing.
        flashSynced(since: before)
        let stillWaiting = rows.contains { $0.state.phase == .waitingForDownload }
        if pulled > 0 || (wasWaiting && !stillWaiting) { changeCount += 1 }
    }

    func sync(_ id: String, confirmReupload: Bool = false) async {
        guard let entry = list.entry(id: id) else { return }
        let before = lastSyncStamp
        let pulled = await coordinator.sync(entry, force: true, confirmReupload: confirmReupload)
        if pulled > 0 { changeCount += 1 }
        await reload()
        flashSynced(since: before)
    }

    /// An item was saved, deleted or restored on this phone: push it now instead of waiting for the next turn of
    /// the loop. Writes close together share one run (`PushScheduler`).
    func noteLocalWrite() { pusher?.noteWrite() }

    /// The app is leaving the front: finish the push of anything just written, inside the time iOS grants for it.
    func finishPushes() async {
        guard let pusher, pusher.isBusy else { return }
        let keepAlive = beginKeepAlive()
        await pusher.finish()
        keepAlive.end()
    }

    /// Sync once while holding a background task, so a person who saves and switches away does not cut the upload.
    private func runKeepingAlive(force: Bool) async {
        let keepAlive = beginKeepAlive()
        await syncNow(force: force)
        keepAlive.end()
    }

    /// Hold a background task. When iOS says the time is up, the push in flight is cancelled and the task ends, so
    /// the system does not terminate the app.
    private func beginKeepAlive() -> KeepAlive {
        let keepAlive = KeepAlive()
        keepAlive.begin { [weak self] in
            MainActor.assumeIsolated { self?.pusher?.cancel() }
        }
        return keepAlive
    }

    /// Keep syncing while the app is in front: now, then every `syncIntervalSecs`. Cheap to call again.
    func startForeground() {
        guard loop == nil else { return }
        loop = Task { [weak self] in
            while !Task.isCancelled {
                await self?.syncNow(force: false)
                try? await Task.sleep(for: .seconds(Double(syncIntervalSecs())))
            }
        }
    }

    func stopForeground() {
        loop?.cancel()
        loop = nil
    }

    // MARK: Changing the list

    /// Add the folder the person picked as a remote. The vault on this phone is the one it must hold or be empty
    /// for (ADR-0043): a folder of other files is refused, and nothing is created in it here.
    /// Returns the new remote's id. Its row may not be there: see `RemoteState.refuses`.
    func addFolder(_ url: URL) async throws -> String {
        guard case .ready(let vaultId, _) = vault.status() else { throw FolderProblem.noVault }
        let opened = try FolderRemote.open(url: url, localVault: vault.container.vaultFolder)
        defer { opened.close() }
        try FolderRemote.checkNotARemote(url, among: list.entries())
        try FolderRemote.checkCanHold(vaultId: vaultId, in: opened.store)
        let entry = try FolderRemote.entry(for: url)
        list.add(entry)
        await sync(entry.id)
        return entry.id
    }

    /// The person picked a folder again for a remote whose folder went missing or whose bookmark went stale. The
    /// same checks as adding apply; the remote keeps its id, so its sync record stays.
    func replaceFolder(_ id: String, with url: URL) async throws {
        guard let old = list.entry(id: id), old.kind == .folder,
            case .ready(let vaultId, _) = vault.status()
        else { throw FolderProblem.noVault }
        let opened = try FolderRemote.open(url: url, localVault: vault.container.vaultFolder)
        defer { opened.close() }
        try FolderRemote.checkNotARemote(url, among: list.entries(), ignoring: id)
        try FolderRemote.checkCanHold(vaultId: vaultId, in: opened.store)
        var entry = old
        entry.name = FolderRemote.displayName(for: url)
        entry.inICloud = FolderRemote.isInICloudDrive(url)
        entry.bookmark = try FolderRemote.bookmark(for: url)
        list.add(entry)
        await sync(id)
    }

    func remove(_ id: String) async {
        list.remove(id: id)
        await coordinator.forget(id: id)
        await reload()
    }

    func driveSignedIn() async {
        list.reconcileDrive(signedIn: true)
        await reload()
        await sync(RemoteEntry.driveID)
    }

    /// Delete the copy in Google Drive, then stop syncing with it: a Drive row left syncing would upload the
    /// vault again at once (ADR-0035). The Google sign-in stays, so Drive can be turned on again from Sync.
    func deleteDriveCopy(using service: SettingsService, typed: String, remote: any BlobStoreFfi) async throws {
        _ = try await coordinator.exclusive(RemoteEntry.driveID) {
            try await service.deleteDriveCopy(typed: typed, remote: remote)
        }
        list.remove(id: RemoteEntry.driveID)
        await coordinator.forget(id: RemoteEntry.driveID)
        await reload()
    }

    /// Delete the vault from this phone and every remote (ADR-0051). The caller then forgets this phone's side of
    /// it (`SettingsContext.finishRemoval`).
    func deleteEverywhere(typed: String) async throws {
        _ = try await coordinator.deleteEverywhere(typed: typed)
        await vaultRemoved()
    }

    func driveSignedOut() async {
        drive.signOut()
        list.reconcileDrive(signedIn: false)
        await coordinator.forget(id: RemoteEntry.driveID)
        await reload()
    }

    /// True once the vault has removed this device (FIG-431): it no longer syncs, and Sync offers no place to add.
    private(set) var isRemoved = false

    static var removedNote: String {
        "This \(DeviceNoun.current) was removed from the vault, so it no longer syncs to Google Drive or iCloud Drive. "
            + "The copies there are not deleted. To use the vault here again, join it with a new invite."
    }

    /// The vault removed this device: stop syncing, sign out of Google Drive and drop every remote, an iCloud Drive
    /// folder too. The encrypted copies stay where they are, and so does the readable vault on this device. Safe to
    /// call after every reload.
    func leaveRemotesAfterRemoval() async {
        isRemoved = true
        stopForeground()
        guard drive.isSignedIn || !list.entries().isEmpty else { return }
        pusher?.cancel()
        drive.signOut()
        for entry in list.entries() {
            list.remove(id: entry.id)
            await coordinator.forget(id: entry.id)
        }
        await reload()
    }

    /// Forget everything after the vault was removed from this phone.
    func vaultRemoved() async {
        stopForeground()
        rows = []
        for entry in list.entries() { await coordinator.forget(id: entry.id) }
    }
}

/// A UIKit background task that ends exactly once, whether the work finishes or iOS runs out of time first.
@MainActor
private final class KeepAlive {
    private var id: UIBackgroundTaskIdentifier = .invalid

    func begin(onExpiry: @escaping @Sendable () -> Void) {
        id = UIApplication.shared.beginBackgroundTask(withName: "FigLock push") { [weak self] in
            onExpiry()
            MainActor.assumeIsolated { self?.end() }
        }
    }

    func end() {
        guard id != .invalid else { return }
        UIApplication.shared.endBackgroundTask(id)
        id = .invalid
    }
}
