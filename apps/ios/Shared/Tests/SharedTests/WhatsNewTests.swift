import Foundation
import Testing

@testable import Shared

// The what's-new card and the App Store update row (FIG-348).

private func defaults() -> UserDefaults {
    let name = "whatsnew-\(UUID().uuidString)"
    let store = UserDefaults(suiteName: name)!
    store.removePersistentDomain(forName: name)
    return store
}

@Test func releaseNotesKeepNewBulletsAndMarkFixedOnes() {
    let file = "# FigLock 0.8.0\n\n## New\n- You can do a thing.\n\n## Fixed\n- It no longer breaks.\n"
    #expect(ReleaseNotes.parse(file) == ["You can do a thing.", "Fixed: It no longer breaks."])
    #expect(ReleaseNotes.parse("nothing here").isEmpty)
}

@Test func versionsCompareByNumberNotText() {
    #expect(AppVersion.compare("0.10.0", "0.9.0") > 0)
    #expect(AppVersion.compare("0.8.0", "0.8.0") == 0)
    #expect(AppVersion.compare("0.7.0", "0.8.0-rc1") < 0)
}

@Test func theCardShowsOnceOnTheFirstLaunchAfterTheVersionChanges() {
    #expect(WhatsNew.decide(running: "0.8.0", lastSeen: nil, hasNotes: true) == .record, "a first install is silent")
    #expect(WhatsNew.decide(running: "0.8.0", lastSeen: "0.7.0", hasNotes: true) == .show)
    #expect(WhatsNew.decide(running: "0.8.0", lastSeen: "0.7.0", hasNotes: false) == .record)
    #expect(WhatsNew.decide(running: "0.8.0", lastSeen: "0.8.0", hasNotes: true) == .none)
    #expect(WhatsNew.decide(running: "0.7.0", lastSeen: "0.8.0", hasNotes: true) == .record, "a downgrade")
}

@Test func aShownCardIsRememberedOnlyWhenDismissed() {
    let store = WhatsNew(defaults: defaults())
    #expect(store.launch(running: "0.7.0", notes: ["a"]) == nil)
    #expect(store.lastSeen == "0.7.0")
    #expect(store.launch(running: "0.8.0", notes: ["a"]) == ["a"])
    #expect(store.lastSeen == "0.7.0", "not remembered until dismissed")
    #expect(store.launch(running: "0.8.0", notes: ["a"]) == ["a"], "still shown if it was never dismissed")
    store.dismiss(running: "0.8.0")
    #expect(store.launch(running: "0.8.0", notes: ["a"]) == nil, "never returns")
}

private func answer(_ version: String) -> Data {
    Data(
        #"{"resultCount":1,"results":[{"version":"\#(version)","trackViewUrl":"https://apps.apple.com/app/id1"}]}"#.utf8
    )
}

@Test func theListingIsReadFromApplesAnswerAndNothingElseIsTrusted() {
    #expect(AppStoreListing.parse(answer("0.8.0"))?.version == "0.8.0")
    #expect(AppStoreListing.parse(Data(#"{"resultCount":0,"results":[]}"#.utf8)) == nil, "no listing yet")
    #expect(AppStoreListing.parse(Data("junk".utf8)) == nil)
    let elsewhere = Data(#"{"results":[{"version":"9.0.0","trackViewUrl":"https://example.com/x"}]}"#.utf8)
    #expect(AppStoreListing.parse(elsewhere) == nil, "the link must be on apple.com")
}

private final class Clock: @unchecked Sendable {
    var date = Date(timeIntervalSince1970: 1_000_000)
}

private actor Counter {
    var count = 0
    func bump() { count += 1 }
}

@MainActor
@Test func theUpdateRowAppearsOnlyForANewerVersionAndAsksAtMostOnceADay() async {
    let store = defaults()
    let calls = Counter()
    let clock = Clock()
    let model = AppUpdateModel(
        installed: "0.7.0", defaults: store, now: { clock.date },
        fetch: { _ in
            await calls.bump()
            return answer("0.8.0")
        })
    #expect(model.available == nil)
    await model.refreshIfDue()
    #expect(model.available?.version == "0.8.0")
    await model.refreshIfDue()
    #expect(await calls.count == 1, "asked once today")
    clock.date = clock.date.addingTimeInterval(25 * 3600)
    await model.refreshIfDue()
    #expect(await calls.count == 2, "asked again a day later")

    let current = AppUpdateModel(installed: "0.8.0", defaults: defaults(), fetch: { _ in answer("0.8.0") })
    await current.refreshIfDue()
    #expect(current.available == nil, "up to date: no row")

    let offline = AppUpdateModel(
        installed: "0.7.0", defaults: defaults(), fetch: { _ in throw URLError(.notConnectedToInternet) })
    await offline.refreshIfDue()
    #expect(offline.available == nil, "offline: no row")
}
