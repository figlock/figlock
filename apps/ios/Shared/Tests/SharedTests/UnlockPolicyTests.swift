import Foundation
import Testing

@testable import Shared

private let start = Date(timeIntervalSince1970: 1_800_000_000)

private typealias Decision = QuickUnlockPolicy.Decision
private typealias Policy = QuickUnlockPolicy

@Test func faceIDIsAllowedWhateverTimePasses() {
    // The policy holds no clock and no boot id: nothing about time or a restart can end it.
    #expect(Policy().decision == .allowed)
}

@Test func fiveFailedAttemptsNeedThePasswordAndASuccessResetsTheCount() {
    var state = Policy()
    for _ in 0..<4 { state.recordFailure() }
    #expect(state.decision == .allowed)
    state.recordQuickUnlock()
    #expect(state.failedAttempts == 0)
    for _ in 0..<5 { state.recordFailure() }
    #expect(state.decision == .needsPassword(.tooManyFailures))
}

@Test func aEndedPolicyStaysEndedWhateverElseIsTrue() {
    var state = Policy()
    state.endedBy = .lockedByUser
    #expect(state.decision == .needsPassword(.lockedByUser))
}

@Test func passwordEntryPausesAfterThreeWrongPasswordsAndDoublesFromThere() {
    var throttle = PasswordThrottle()
    #expect(throttle.triesLeft(now: start) == 3)
    throttle.recordFailure(at: start)
    throttle.recordFailure(at: start)
    #expect(throttle.triesLeft(now: start) == 1)
    #expect(!throttle.isPaused(now: start))
    throttle.recordFailure(at: start)
    #expect(throttle.isPaused(now: start))
    #expect(throttle.pausedUntil == start.addingTimeInterval(60))
    #expect(throttle.triesLeft(now: start) == nil)

    let later = start.addingTimeInterval(61)
    #expect(!throttle.isPaused(now: later))
    #expect(throttle.triesLeft(now: later) == 1)
    throttle.recordFailure(at: later)
    #expect(throttle.pausedUntil == later.addingTimeInterval(120))

    throttle.recordSuccess()
    #expect(throttle == PasswordThrottle())
}

@Test func thePauseNeverGrowsPastAnHour() {
    var throttle = PasswordThrottle()
    for _ in 0..<30 { throttle.recordFailure(at: start) }
    #expect(throttle.pausedUntil == start.addingTimeInterval(3600))
}

@Test func aRetryTimeIsRoundedUpToTheNextMinute() {
    let minute = Date(timeIntervalSinceReferenceDate: 600)
    #expect(minute.addingTimeInterval(15).roundedUpToMinute == minute.addingTimeInterval(60))
    #expect(minute.addingTimeInterval(0.5).roundedUpToMinute == minute.addingTimeInterval(60))
    #expect(minute.roundedUpToMinute == minute)
}

@Test func aStateSavedBeforeTheLimitsWereRemovedStillDecodes() throws {
    let old = #"{"bootSession":"boot-1","lastFullUnlock":0,"lastUse":0,"failedAttempts":2,"endedBy":"idleTooLong"}"#
    let state = try JSONDecoder().decode(Policy.self, from: Data(old.utf8))
    #expect(state.failedAttempts == 2)
    #expect(state.decision == .needsPassword(.passwordChanged))
}
