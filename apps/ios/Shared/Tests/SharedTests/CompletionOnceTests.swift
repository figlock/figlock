import Foundation
import Testing

@testable import Shared

// The background refresh ends exactly once, whichever of "work finished" and "iOS ran out of time" comes first.

private final class Calls: @unchecked Sendable {
    private let lock = NSLock()
    private var values: [Bool] = []
    func add(_ value: Bool) {
        lock.lock()
        values.append(value)
        lock.unlock()
    }
    var all: [Bool] {
        lock.lock()
        defer { lock.unlock() }
        return values
    }
}

@Test func theCompletionRunsOnceAndTheFirstResultWins() {
    let calls = Calls()
    let once = CompletionOnce { calls.add($0) }
    #expect(once.finish(success: false))
    #expect(!once.finish(success: true))
    #expect(calls.all == [false])
}

@Test func theCompletionRunsOnceWhenManyThreadsRaceForIt() async {
    let calls = Calls()
    let once = CompletionOnce { calls.add($0) }
    await withTaskGroup(of: Void.self) { group in
        for index in 0..<64 {
            group.addTask { once.finish(success: index.isMultiple(of: 2)) }
        }
    }
    #expect(calls.all.count == 1)
}
