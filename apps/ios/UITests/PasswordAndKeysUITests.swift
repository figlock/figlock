import XCTest

/// FIG-349: Settings > Password and keys holds the password, the Secret Key and the Recovery Key on one screen,
/// against the made-up demo vault (`-figlock-seed-demo -figlock-unlock-demo`). Every value here is made up.
@MainActor
final class PasswordAndKeysUITests: XCTestCase {
    override func tearDown() async throws {
        XCUIDevice.shared.orientation = .portrait
    }

    func testOneScreenHoldsThePasswordTheSecretKeyAndTheRecoveryKey() {
        continueAfterFailure = false
        // On an iPad Settings is at the foot of the sidebar, which is docked in landscape.
        if UIDevice.current.userInterfaceIdiom == .pad { XCUIDevice.shared.orientation = .landscapeLeft }
        let app = XCUIApplication()
        app.launchArguments = ["-figlock-seed-demo", "-figlock-unlock-demo"]
        app.launch()
        let isPad = UIDevice.current.userInterfaceIdiom == .pad
        let settings = isPad ? app.buttons["sidebar-settings"] : app.buttons["Settings"]
        XCTAssertTrue(settings.waitForExistence(timeout: 30))
        settings.tap()

        // The old separate rows are gone, and no "Master password" wording is left.
        XCTAssertFalse(app.staticTexts["Master password"].exists)
        let hub = app.buttons["settings-password-and-keys"]
        for _ in 0..<4 where !hub.exists || !hub.isHittable { app.swipeUp() }
        XCTAssertTrue(hub.waitForExistence(timeout: 10))
        hub.tap()
        XCTAssertTrue(app.navigationBars["Password and keys"].waitForExistence(timeout: 10))

        XCTAssertTrue(app.buttons["settings-change-password"].waitForExistence(timeout: 10))
        XCTAssertTrue(app.staticTexts["Secret Key"].exists)
        XCTAssertTrue(app.buttons["Show"].exists)
        XCTAssertTrue(app.buttons["Download a new copy"].exists)
        XCTAssertTrue(app.staticTexts["Recovery Key"].exists)
        XCTAssertTrue(app.buttons["Set up a Recovery Key"].exists)
        XCTAssertFalse(app.staticTexts["Master password"].exists)
    }
}
