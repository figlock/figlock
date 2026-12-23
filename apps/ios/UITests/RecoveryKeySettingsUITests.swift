import XCTest

/// FIG-237: Settings > Security against the made-up demo vault (`-figlock-seed-demo -figlock-unlock-demo`),
/// which starts without a Recovery Key and keeps its Secret Key. Every value here is made up.
@MainActor
final class RecoveryKeySettingsUITests: XCTestCase {
    private static let password = "demo-password-1"
    private var app: XCUIApplication!

    override func setUp() async throws {
        continueAfterFailure = false
        // On an iPad Settings is at the foot of the sidebar, which is docked in landscape.
        if UIDevice.current.userInterfaceIdiom == .pad { XCUIDevice.shared.orientation = .landscapeLeft }
        app = XCUIApplication()
        app.launchArguments = ["-figlock-seed-demo", "-figlock-unlock-demo", "-figlock-expose-new-key"]
        app.launch()
    }

    override func tearDown() async throws {
        XCUIDevice.shared.orientation = .portrait
    }

    private func openRecoveryKey() {
        let isPad = UIDevice.current.userInterfaceIdiom == .pad
        let settings = isPad ? app.buttons["sidebar-settings"] : app.buttons["Settings"]
        XCTAssertTrue(settings.waitForExistence(timeout: 20))
        settings.tap()
        let row = app.buttons["settings-security"]
        for _ in 0..<3 where !row.exists || !row.isHittable { app.swipeUp() }
        XCTAssertTrue(row.waitForExistence(timeout: 10))
        row.tap()
        XCTAssertTrue(app.navigationBars["Security"].waitForExistence(timeout: 10))
    }

    /// The list behind the sheet has a button of the same name; the sheet's is the one in the form that holds
    /// the password field.
    private func sheetTurnOffButton() -> XCUIElement {
        app.collectionViews.containing(.secureTextField, identifier: "Password")
            .buttons["Turn off the Recovery Key"]
    }

    private func type(_ text: String, into field: XCUIElement) {
        XCTAssertTrue(field.waitForExistence(timeout: 10))
        field.tap()
        let focused = NSPredicate(format: "hasKeyboardFocus == true")
        if XCTWaiter.wait(for: [expectation(for: focused, evaluatedWith: field)], timeout: 3) != .completed {
            field.tap()
        }
        field.typeText(text)
    }

    /// Closes the share sheet the page opened in, then taps "I saved it, continue" once the sheet has finished
    /// dismissing and the button is enabled, otherwise the tap lands on the closing sheet (FIG-438).
    private func closeTheShareSheetAndContinue() {
        let close = app.buttons["Close"].firstMatch
        XCTAssertTrue(close.waitForExistence(timeout: 15))
        close.tap()
        let saved = app.buttons["I saved it, continue"]
        let ready = NSPredicate(format: "isHittable == true AND isEnabled == true")
        XCTAssertEqual(XCTWaiter.wait(for: [expectation(for: ready, evaluatedWith: saved)], timeout: 15), .completed)
        saved.tap()
    }

    func testTurningTheRecoveryKeyOnChecksTheCodeAndThePasswordThenTurnsItOff() {
        openRecoveryKey()
        XCTAssertTrue(app.staticTexts["Off"].exists)
        app.buttons["Set up a Recovery Key"].tap()

        // Step 1: the code is shown, and the person has to open the page before going on.
        XCTAssertTrue(app.staticTexts["Step 1 of 2: save it"].waitForExistence(timeout: 10))
        XCTAssertFalse(app.buttons["I saved it, continue"].isEnabled)
        app.buttons["Save the Recovery Key page"].tap()
        closeTheShareSheetAndContinue()

        // Step 2: a wrong check or a wrong password changes nothing.
        XCTAssertTrue(app.staticTexts["Step 2 of 2: check it"].waitForExistence(timeout: 10))
        let tail = app.staticTexts["debug-recovery-tail"].label
        let turnOn = app.buttons["Turn on Recovery Key"]
        type("AAAA-AAAA", into: app.textFields["Last two groups of the Recovery Key"])
        type(Self.password, into: app.secureTextFields["Password"])
        XCTAssertFalse(turnOn.isEnabled, "the code was not typed back")

        let check = app.textFields["Last two groups of the Recovery Key"]
        check.tap()
        check.typeText(String(repeating: XCUIKeyboardKey.delete.rawValue, count: 9) + tail)
        let password = app.secureTextFields["Password"]
        password.tap()
        password.typeText(
            String(repeating: XCUIKeyboardKey.delete.rawValue, count: Self.password.count) + "wrong-password")
        turnOn.tap()
        XCTAssertTrue(app.staticTexts["That password or Secret Key is not right."].waitForExistence(timeout: 30))

        password.tap()
        password.typeText(String(repeating: XCUIKeyboardKey.delete.rawValue, count: 14) + Self.password)
        turnOn.tap()
        XCTAssertTrue(app.staticTexts["Your Recovery Key is on."].waitForExistence(timeout: 30))
        // The sheet is gone, not left on step 1 while the sync runs.
        XCTAssertTrue(app.staticTexts["On"].waitForExistence(timeout: 10))
        XCTAssertTrue(app.staticTexts["Step 2 of 2: check it"].waitForNonExistence(timeout: 10))
        XCTAssertFalse(app.staticTexts["Step 1 of 2: save it"].exists)
        XCTAssertFalse(app.buttons["Back"].exists)
        XCTAssertTrue(app.buttons["Replace Recovery Key"].exists)

        // Turning it off needs the password too.
        let turnOff = app.buttons["Turn off the Recovery Key"]
        // The Security page is long now, so the row below the fold is not built until the list scrolls to it.
        for _ in 0..<4 where !turnOff.exists || !turnOff.isHittable { app.swipeUp() }
        XCTAssertTrue(turnOff.waitForExistence(timeout: 10))
        let hittable = NSPredicate(format: "isHittable == true")
        XCTAssertEqual(
            XCTWaiter.wait(for: [expectation(for: hittable, evaluatedWith: turnOff)], timeout: 10), .completed)
        turnOff.tap()
        let offPassword = app.secureTextFields["Password"]
        type("wrong-password", into: offPassword)
        sheetTurnOffButton().tap()
        XCTAssertTrue(app.staticTexts["That password or Secret Key is not right."].waitForExistence(timeout: 30))
        // Cancelling clears what was typed; the second try opens the sheet again.
        app.buttons["Cancel"].tap()
        app.buttons["Turn off the Recovery Key"].tap()
        type(Self.password, into: app.secureTextFields["Password"])
        sheetTurnOffButton().tap()
        XCTAssertTrue(
            app.staticTexts["Your Recovery Key is off. The old code opens nothing from now on."]
                .waitForExistence(timeout: 30))
        XCTAssertTrue(app.staticTexts["Off"].waitForExistence(timeout: 10))
    }
}
