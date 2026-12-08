import XCTest

/// FIG-341: Face ID starts by itself when the lock screen comes up, and a cancel leaves the person on it. The simulator
/// has no Secure Enclave, so a debug build takes `-figlock-fake-faceid` (the prompt works) or
/// `-figlock-fake-faceid-cancel` (the prompt is dismissed) with `-figlock-seed-demo`, which also turns Face ID on.
@MainActor
final class AutoFaceIDUITests: XCTestCase {
    private func launch(_ fake: String) -> XCUIApplication {
        continueAfterFailure = false
        let app = XCUIApplication()
        app.launchArguments = ["-figlock-seed-demo", fake]
        app.launch()
        return app
    }

    /// Only the vault has an Add item button, on an iPhone and on an iPad.
    private func vaultOpened(_ app: XCUIApplication) -> Bool {
        app.buttons["Add item"].waitForExistence(timeout: 15)
    }

    /// Settings: the tab on an iPhone; on an iPad the foot of the sidebar, which a portrait window keeps closed.
    private func openSettings(_ app: XCUIApplication) {
        let sidebar = app.buttons["sidebar-settings"]
        if !sidebar.waitForExistence(timeout: 3), app.buttons["Show Sidebar"].firstMatch.exists {
            app.buttons["Show Sidebar"].firstMatch.tap()
        }
        if sidebar.waitForExistence(timeout: 5) {
            sidebar.tap()
        } else {
            app.buttons.matching(NSPredicate(format: "label CONTAINS[c] 'Settings'")).firstMatch.tap()
        }
    }

    func testOpeningTheAppUnlocksWithoutATap() {
        let app = launch("-figlock-fake-faceid")
        XCTAssertTrue(vaultOpened(app), "the vault opened without a tap")
    }

    func testLockingAgainAsksAgainByItself() {
        let app = launch("-figlock-fake-faceid")
        XCTAssertTrue(vaultOpened(app))
        openSettings(app)
        let lock = app.buttons["Lock"]
        XCTAssertTrue(app.buttons["settings-security"].waitForExistence(timeout: 10))
        for _ in 0..<6 where !lock.exists || !lock.isHittable { app.swipeUp() }
        XCTAssertTrue(lock.isHittable, "Lock is at the foot of Settings")
        lock.tap()
        // The lock screen shows and Face ID opens the vault again; the Lock row is gone only once the vault is.
        XCTAssertTrue(vaultOpened(app), "the second lock asked by itself")
    }

    func testCancelLeavesTheLockScreenWithUsePassword() {
        let app = launch("-figlock-fake-faceid-cancel")
        let faceID = app.buttons.matching(NSPredicate(format: "label BEGINSWITH 'Unlock with'")).firstMatch
        XCTAssertTrue(faceID.waitForExistence(timeout: 15))
        // Nothing asks again on its own: the screen is still the lock screen a moment later.
        Thread.sleep(forTimeInterval: 3)
        XCTAssertTrue(faceID.exists)
        XCTAssertFalse(app.buttons["Add item"].exists)
        app.buttons["Use password"].tap()
        XCTAssertTrue(app.secureTextFields.firstMatch.waitForExistence(timeout: 5))
    }
}
