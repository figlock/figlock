import BackgroundTasks
import Foundation
import Shared

/// The periodic refresh iOS gives the app (ADR-0026): every remote is synced, each on its own. The system decides
/// when it runs; a person who never opens the app still gets a sync now and then, and the foreground loop of
/// `SyncModel` does the rest while the app is in front.
///
/// Not `@MainActor` on purpose. BackgroundTasks calls the launch handler and the expiration handler on a background
/// queue, and under Swift 6 a closure written inside a main-actor type is main-actor too: the runtime checks the queue
/// before the first line runs and traps (FIG-320). Only the state and the sync itself are main-actor.
enum BackgroundSync {
    static let identifier = "com.figlock.ios.sync"

    /// Set by `AppEnvironment` once the model exists. The task handler is registered before that, at launch.
    @MainActor static var model: SyncModel?

    /// Must run before the app finishes launching.
    static func register() {
        BGTaskScheduler.shared.register(forTaskWithIdentifier: identifier, using: nil) { task in
            guard let task = task as? BGAppRefreshTask else { return }
            handle(task)
        }
    }

    /// Ask for the next refresh, no sooner than 15 minutes from now.
    static func schedule() {
        let request = BGAppRefreshTaskRequest(identifier: identifier)
        request.earliestBeginDate = Date(timeIntervalSinceNow: 15 * 60)
        try? BGTaskScheduler.shared.submit(request)
    }

    /// Runs on whatever queue iOS picked; hops to the main actor for the sync and nothing else.
    private static func handle(_ task: BGAppRefreshTask) {
        schedule()
        let box = TaskBox(task: task)
        let completion = CompletionOnce { box.task.setTaskCompleted(success: $0) }
        let work = Task { @MainActor in
            guard let model else {
                completion.finish(success: false)
                return
            }
            await model.syncNow(force: false)
            completion.finish(success: true)
        }
        task.expirationHandler = {
            work.cancel()
            completion.finish(success: false)
        }
    }
}

/// `setTaskCompleted` is documented as callable from any thread; the SDK just does not say so with `Sendable`.
private struct TaskBox: @unchecked Sendable {
    let task: BGAppRefreshTask
}
