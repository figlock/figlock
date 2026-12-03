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

    private func settingsButton(_ app: XCUIApplication) -> XCUIElement {
        app.buttons.matching(NSPredicate(format: "label CONTAINS[c] 'Settings'")).firstMatch
    }

    func testOpeningTheAppUnlocksWithoutATap() {
        let app = launch("-figlock-fake-faceid")
        XCTAssertTrue(settingsButton(app).waitForExistence(timeout: 15), "the vault opened without a tap")
    }

    func testLockingAgainAsksAgainByItself() {
        let app = launch("-figlock-fake-faceid")
        let settings = settingsButton(app)
        XCTAssertTrue(settings.waitForExistence(timeout: 15))
        settings.tap()
        let lock = app.buttons["Lock"]
        XCTAssertTrue(app.buttons["settings-face-id"].waitForExistence(timeout: 10))
        for _ in 0..<6 where !lock.exists || !lock.isHittable { app.swipeUp() }
        XCTAssertTrue(lock.isHittable, "Lock is at the foot of Settings")
        lock.tap()
        // The lock screen shows and Face ID opens the vault again; the Lock row is gone only once the vault is.
        XCTAssertTrue(settingsButton(app).waitForExistence(timeout: 15), "the second lock asked by itself")
    }

    func testCancelLeavesTheLockScreenWithUsePassword() {
        let app = launch("-figlock-fake-faceid-cancel")
        let faceID = app.buttons.matching(NSPredicate(format: "label BEGINSWITH 'Unlock with'")).firstMatch
        XCTAssertTrue(faceID.waitForExistence(timeout: 15))
        // Nothing asks again on its own: the screen is still the lock screen a moment later.
        Thread.sleep(forTimeInterval: 3)
        XCTAssertTrue(faceID.exists)
        XCTAssertFalse(settingsButton(app).exists)
        app.buttons["Use password"].tap()
        XCTAssertTrue(app.secureTextFields.firstMatch.waitForExistence(timeout: 5))
    }
}
