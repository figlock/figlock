import XCTest

/// FIG-422: "Sync to iCloud Drive" goes once an iCloud Drive folder is syncing, and comes back when it is removed.
/// A folder outside iCloud Drive does not hide it. Runs on an iPhone and an iPad.
@MainActor
final class SyncICloudButtonUITests: XCTestCase {
    private var app: XCUIApplication!

    override func setUp() async throws {
        continueAfterFailure = false
        if UIDevice.current.userInterfaceIdiom == .pad { XCUIDevice.shared.orientation = .landscapeLeft }
    }

    override func tearDown() async throws {
        XCUIDevice.shared.orientation = .portrait
    }

    private func launch(inICloud: Bool) {
        app = XCUIApplication()
        app.launchArguments = ["-figlock-seed-demo", "-figlock-unlock-demo", "-figlock-demo-remotes"]
        if inICloud { app.launchArguments.append("-figlock-demo-icloud") }
        app.launch()
        let isPad = UIDevice.current.userInterfaceIdiom == .pad
        let settings = isPad ? app.buttons["sidebar-settings"] : app.buttons["Settings"]
        XCTAssertTrue(settings.waitForExistence(timeout: 30))
        settings.tap()
        let sync = app.buttons.matching(NSPredicate(format: "label BEGINSWITH 'Sync'")).firstMatch
        for _ in 0..<6 where !sync.waitForExistence(timeout: 2) { app.swipeUp() }
        app.swipeUp()
        sync.tap()
        XCTAssertTrue(app.navigationBars["Sync"].waitForExistence(timeout: 10))
    }

    private var pickFolderText: XCUIElement {
        app.staticTexts.matching(NSPredicate(format: "label CONTAINS 'Pick an empty folder in iCloud Drive'"))
            .firstMatch
    }

    func testAFolderOutsideICloudDriveKeepsTheButton() {
        launch(inICloud: false)
        XCTAssertTrue(app.buttons["Sync to iCloud Drive"].waitForExistence(timeout: 20))
        XCTAssertTrue(pickFolderText.exists)
    }

    func testAnICloudDriveFolderHidesTheButtonUntilItIsRemoved() {
        launch(inICloud: true)
        let folder = app.buttons.matching(
            NSPredicate(format: "label CONTAINS 'iCloud Drive' AND label CONTAINS 'FigLock'")
        )
        .firstMatch
        XCTAssertTrue(folder.waitForExistence(timeout: 20))
        XCTAssertFalse(app.buttons["Sync to iCloud Drive"].exists)
        XCTAssertFalse(pickFolderText.exists)
        let shot = XCTAttachment(screenshot: app.screenshot())
        shot.name = "sync-icloud-button-hidden"
        shot.lifetime = .keepAlways
        add(shot)

        folder.tap()
        let stop = app.buttons["Stop syncing with this folder"]
        XCTAssertTrue(stop.waitForExistence(timeout: 10))
        stop.tap()
        app.buttons["Stop syncing"].tap()
        XCTAssertTrue(app.buttons["Sync to iCloud Drive"].waitForExistence(timeout: 15))
        XCTAssertTrue(pickFolderText.exists)
    }
}
