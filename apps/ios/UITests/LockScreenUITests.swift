import XCTest

/// Runs the debug build against the made-up demo vault, left locked (`-figlock-seed-demo`).
@MainActor
final class LockScreenUITests: XCTestCase {
    private var app: XCUIApplication!

    override func setUp() async throws {
        continueAfterFailure = false
        app = XCUIApplication()
        app.launchArguments = ["-figlock-seed-demo"]
        app.launch()
    }

    // FIG-216: a rejected password does not stay in the field.
    // FIG-219: one tap on Unlock is enough while the keyboard is up.
    func testWrongPasswordIsClearedAfterOneTapOnUnlock() {
        let field = app.secureTextFields.firstMatch
        XCTAssertTrue(field.waitForExistence(timeout: 15))
        field.tap()
        field.typeText("not-the-password")
        XCTAssertTrue(app.keyboards.firstMatch.exists)
        settleKeyboard()
        app.buttons["Unlock"].tap()
        XCTAssertTrue(
            app.staticTexts.matching(NSPredicate(format: "label CONTAINS \"isn't right\"")).firstMatch
                .waitForExistence(timeout: 15))
        XCTAssertTrue(app.buttons["Unlock"].exists)
        XCTAssertFalse(app.buttons["Unlock"].isEnabled, "the empty field disables Unlock")
        assertFieldEmpty()
    }

    // FIG-220: the attempt that starts the pause clears the field too.
    func testPasswordIsClearedWhenTheAttemptStartsThePause() {
        for attempt in 1...3 {
            // After a rejected attempt the field is cleared and the screen re-renders: wait for it to be tappable again.
            let field = app.secureTextFields.firstMatch
            XCTAssertTrue(field.waitForExistence(timeout: 15), "attempt \(attempt): no password field")
            XCTAssertTrue(waitUntil(15) { field.isHittable }, "attempt \(attempt): password field is not hittable")
            field.tap()
            field.typeText("not-the-password")
            settleKeyboard()
            let unlock = app.buttons["Unlock"]
            XCTAssertTrue(waitUntil(15) { unlock.exists && unlock.isEnabled && unlock.isHittable })
            unlock.tap()
            if attempt < 3 {
                XCTAssertTrue(
                    app.staticTexts.matching(NSPredicate(format: "label CONTAINS \"isn't right\"")).firstMatch
                        .waitForExistence(timeout: 15))
            }
        }
        XCTAssertTrue(
            app.staticTexts.matching(NSPredicate(format: "label CONTAINS \"Too many tries\"")).firstMatch
                .waitForExistence(timeout: 15))
        assertFieldEmpty()
    }

    /// A tap right after `typeText` can be swallowed while the keyboard and its suggestion bar settle.
    private func settleKeyboard() { Thread.sleep(forTimeInterval: 1.5) }

    /// Polls `condition` until it holds or `timeout` seconds pass (the run loop keeps spinning, no fixed sleep).
    private func waitUntil(_ timeout: TimeInterval, _ condition: () -> Bool) -> Bool {
        let deadline = Date().addingTimeInterval(timeout)
        while Date() < deadline {
            if condition() { return true }
            RunLoop.current.run(until: Date().addingTimeInterval(0.25))
        }
        return condition()
    }

    /// An empty secure field reports its placeholder ("Password") as its value.
    private func assertFieldEmpty(file: StaticString = #filePath, line: UInt = #line) {
        let value = app.secureTextFields.firstMatch.value as? String ?? ""
        XCTAssertTrue(value.isEmpty || value == "Password", "the field still holds text", file: file, line: line)
    }
}
