import Foundation
import Testing

@testable import Shared

// FIG-327: a login made while AutoFill was still off never reached QuickType until the list next changed.
@MainActor
@Test func identitiesThatCouldNotBeWrittenAreWrittenOnRetryWithoutAnyListChange() async throws {
    let store = RecordingStore()
    await store.setSucceeds(false)
    let sync = CredentialIdentitySync(store: store)
    sync.update(from: [autofillItem("a", urls: ["https://play.example.com"])])
    try await eventually { await store.replaced.count == 1 }
    try await Task.sleep(for: .milliseconds(100))
    await store.setSucceeds(true)
    sync.retry()
    try await eventually { await store.replaced.count == 2 }
    try await Task.sleep(for: .milliseconds(100))
    sync.retry()
    try await Task.sleep(for: .milliseconds(100))
    #expect(await store.replaced.count == 2)
}

@MainActor
@Test func retryAfterClearWritesNothing() async throws {
    let store = RecordingStore()
    let sync = CredentialIdentitySync(store: store)
    sync.update(from: [autofillItem("a", urls: ["https://example.com"])])
    try await eventually { await store.replaced.count == 1 }
    sync.clear()
    try await eventually { await store.cleared == 1 }
    sync.retry()
    try await Task.sleep(for: .milliseconds(100))
    #expect(await store.replaced.count == 1)
}

@MainActor
@Test func retryBeforeAnyUpdateWritesNothing() async throws {
    let store = RecordingStore()
    let sync = CredentialIdentitySync(store: store)
    sync.retry()
    try await Task.sleep(for: .milliseconds(100))
    #expect(await store.replaced.isEmpty)
}

@MainActor
@Test func theSetupModelReportsNoPromptUntilAutofillIsKnownToBeOff() async throws {
    let off = AutofillSetup(status: FixedAutofillStatus(enabled: false))
    #expect(off.isEnabled == nil && !off.needsSetup)
    await off.refresh()
    #expect(off.needsSetup)
    let enabled = AutofillSetup(status: FixedAutofillStatus(enabled: true))
    await enabled.refresh()
    #expect(!enabled.needsSetup && enabled.isEnabled == true)
}

@MainActor
@Test func turningAutofillOnRetriesTheIdentitiesThatFailedBefore() async throws {
    let store = RecordingStore()
    await store.setSucceeds(false)
    let sync = CredentialIdentitySync(store: store)
    sync.update(from: [autofillItem("a", urls: ["https://example.com"])])
    try await eventually { await store.replaced.count == 1 }
    try await Task.sleep(for: .milliseconds(100))
    await store.setSucceeds(true)
    await AutofillSetup(status: FixedAutofillStatus(enabled: true), identities: sync).refresh()
    try await eventually { await store.replaced.count == 2 }
}
