import Foundation

/// Runs a completion at most once, from any thread. iOS ends a background refresh by calling
/// `setTaskCompleted`, and both the finished work and the expiry handler want to: whichever comes second does nothing.
public final class CompletionOnce: @unchecked Sendable {
    private let lock = NSLock()
    private var complete: (@Sendable (Bool) -> Void)?

    public init(_ complete: @escaping @Sendable (Bool) -> Void) {
        self.complete = complete
    }

    /// Returns whether this call was the one that ran the completion.
    @discardableResult
    public func finish(success: Bool) -> Bool {
        lock.lock()
        let run = complete
        complete = nil
        lock.unlock()
        guard let run else { return false }
        run(success)
        return true
    }
}
