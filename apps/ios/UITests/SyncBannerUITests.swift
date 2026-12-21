import XCTest

/// FIG-413: Settings > Sync against the made-up demo vault. A folder holding a different vault is not listed, and
/// the banner that says why goes away on its own. Runs on an iPhone and an iPad.
@MainActor
final class SyncBannerUITests: XCTestCase {
    private var app: XCUIApplication!

    override func setUp() async throws {
        continueAfterFailure = false
        // On an iPad Settings is at the foot of the sidebar, which is docked in landscape.
        if UIDevice.current.userInterfaceIdiom == .pad { XCUIDevice.shared.orientation = .landscapeLeft }
        app = XCUIApplication()
        app.launchArguments = ["-figlock-seed-demo", "-figlock-unlock-demo", "-figlock-demo-other-vault"]
        app.launch()
    }

    override func tearDown() async throws {
        XCUIDevice.shared.orientation = .portrait
    }

    func testAFolderWithADifferentVaultIsNotListedAndTheBannerGoesAway() {
        let isPad = UIDevice.current.userInterfaceIdiom == .pad
        let settings = isPad ? app.buttons["sidebar-settings"] : app.buttons["Settings"]
        XCTAssertTrue(settings.waitForExistence(timeout: 30))
        settings.tap()
        let sync = app.buttons.matching(NSPredicate(format: "label BEGINSWITH 'Sync'")).firstMatch
        for _ in 0..<6 where !sync.waitForExistence(timeout: 2) { app.swipeUp() }
        // The row can exist under the tab bar, where a tap does not reach it.
        app.swipeUp()
        sync.tap()
        XCTAssertTrue(app.navigationBars["Sync"].waitForExistence(timeout: 10))

        let banner = app.staticTexts.matching(NSPredicate(format: "label CONTAINS 'different vault'")).firstMatch
        XCTAssertTrue(banner.waitForExistence(timeout: 20))
        let shot = XCTAttachment(screenshot: app.screenshot())
        shot.name = "sync-refused-folder"
        shot.lifetime = .keepAlways
        add(shot)
        XCTAssertTrue(app.buttons["Sync to iCloud Drive"].exists)
        XCTAssertFalse(app.staticTexts["Different vault"].exists)
        XCTAssertFalse(app.buttons.matching(NSPredicate(format: "label CONTAINS 'TestVault'")).firstMatch.exists)
        XCTAssertTrue(banner.waitForNonExistence(timeout: 10), "the banner stays on screen")
    }
}
