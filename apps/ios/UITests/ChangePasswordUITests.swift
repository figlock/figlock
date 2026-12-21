import XCTest

/// FIG-346: Settings > Security > Change password against the made-up demo vault (`-figlock-seed-demo -figlock-unlock-demo`),
/// which keeps its Secret Key. Runs on an iPhone and an iPad. Every value here is made up.
@MainActor
final class ChangePasswordUITests: XCTestCase {
    private static let password = "demo-password-1"
    private var app: XCUIApplication!

    override func setUp() async throws {
        continueAfterFailure = false
        // On an iPad Settings is at the foot of the sidebar, which is docked in landscape.
        if UIDevice.current.userInterfaceIdiom == .pad { XCUIDevice.shared.orientation = .landscapeLeft }
        app = XCUIApplication()
        app.launchArguments = ["-figlock-seed-demo", "-figlock-unlock-demo"]
        app.launch()
    }

    override func tearDown() async throws {
        XCUIDevice.shared.orientation = .portrait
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

    private func openChangePassword() {
        let isPad = UIDevice.current.userInterfaceIdiom == .pad
        let settings = isPad ? app.buttons["sidebar-settings"] : app.buttons["Settings"]
        XCTAssertTrue(settings.waitForExistence(timeout: 30))
        settings.tap()
        let hub = app.buttons["settings-security"]
        for _ in 0..<4 where !hub.exists || !hub.isHittable { app.swipeUp() }
        XCTAssertTrue(hub.waitForExistence(timeout: 10))
        hub.tap()
        let row = app.buttons["settings-change-password"]
        XCTAssertTrue(row.waitForExistence(timeout: 10))
        row.tap()
        XCTAssertTrue(app.navigationBars["Password"].waitForExistence(timeout: 10))
    }

    func testTheCurrentPasswordIsNotAcceptedAsTheNewOne() {
        openChangePassword()
        type(Self.password, into: app.secureTextFields["change-password-current"])
        type(Self.password, into: app.secureTextFields["change-password-new"])
        type(Self.password, into: app.secureTextFields["change-password-repeat"])
        XCTAssertTrue(app.staticTexts["The new password must be different from the current one."].exists)
        XCTAssertFalse(app.buttons["change-password-save"].isEnabled)
        let shot = XCTAttachment(screenshot: app.screenshot())
        shot.name = "same-password"
        shot.lifetime = .keepAlways
        add(shot)
    }

    func testChangingThePasswordChecksTheCurrentOneAndTheNewOnes() {
        openChangePassword()

        let save = app.buttons["change-password-save"]
        XCTAssertFalse(save.isEnabled, "nothing typed yet")
        type("wrong-password", into: app.secureTextFields["change-password-current"])
        type("generated-new-password-2", into: app.secureTextFields["change-password-new"])
        type("generated-new-password-X", into: app.secureTextFields["change-password-repeat"])
        XCTAssertFalse(save.isEnabled, "the two new passwords differ")
        XCTAssertTrue(app.staticTexts["The two passwords don't match."].exists)

        let repeatField = app.secureTextFields["change-password-repeat"]
        repeatField.tap()
        repeatField.typeText(String(repeating: XCUIKeyboardKey.delete.rawValue, count: 24) + "generated-new-password-2")
        XCTAssertTrue(save.isEnabled)
        save.tap()
        XCTAssertTrue(app.staticTexts["That password or Secret Key is not right."].waitForExistence(timeout: 30))

        let current = app.secureTextFields["change-password-current"]
        current.tap()
        current.typeText(String(repeating: XCUIKeyboardKey.delete.rawValue, count: 14) + Self.password)
        save.tap()
        XCTAssertTrue(app.staticTexts["Your password is changed."].waitForExistence(timeout: 30))
        // What was typed is gone, so nothing stays in the fields.
        XCTAssertFalse(app.staticTexts["That password or Secret Key is not right."].exists)
        XCTAssertFalse(save.isEnabled)
    }
}
