import XCTest

/// FIG-324: the AutoFill prompt in onboarding and in Settings shows only while AutoFill is off. The state is fixed
/// by a debug launch argument, since the tests cannot turn the iOS switch.
@MainActor
final class AutofillPromptUITests: XCTestCase {
    private func launch(_ arguments: [String]) -> XCUIApplication {
        continueAfterFailure = false
        let app = XCUIApplication()
        app.launchArguments = arguments
        app.launch()
        return app
    }

    private func openSettings(_ app: XCUIApplication) {
        let settings = app.buttons.matching(NSPredicate(format: "label CONTAINS[c] 'Settings'")).firstMatch
        XCTAssertTrue(settings.waitForExistence(timeout: 15))
        settings.tap()
    }

    func testSettingsOffersAutofillWhileItIsOff() {
        let app = launch(["-figlock-seed-demo", "-figlock-unlock-demo", "-figlock-autofill-off"])
        openSettings(app)
        let row = app.buttons["settings-autofill"]
        XCTAssertTrue(row.waitForExistence(timeout: 10))
        XCTAssertTrue(row.label.contains("Turn on AutoFill"), row.label)
    }

    func testSettingsHasNoAutofillRowOnceItIsOn() {
        let app = launch(["-figlock-seed-demo", "-figlock-unlock-demo", "-figlock-autofill-on"])
        openSettings(app)
        XCTAssertTrue(app.buttons["settings-security"].waitForExistence(timeout: 10))
        XCTAssertFalse(app.buttons["settings-autofill"].exists)
    }

    // FIG-342: onboarding has no AutoFill step; the dashboard offers it once, in a dialog.
    func testDashboardOffersAutofillOnceAfterOnboardingWhileItIsOff() {
        let app = launch([
            "-figlock-seed-demo", "-figlock-unlock-demo", "-figlock-autofill-off", "-figlock-autofill-offer",
        ])
        let dialog = app.alerts["Fill passwords automatically"]
        XCTAssertTrue(dialog.waitForExistence(timeout: 20))
        XCTAssertTrue(dialog.buttons["Turn on AutoFill"].exists)
        dialog.buttons["Not now"].tap()
        XCTAssertTrue(dialog.waitForNonExistence(timeout: 5))
        // Settings carries the row from now on.
        openSettings(app)
        XCTAssertTrue(app.buttons["settings-autofill"].waitForExistence(timeout: 10))
        // Leaving and coming back to the dashboard does not ask again.
        app.buttons.matching(NSPredicate(format: "label CONTAINS[c] 'Vault' OR label CONTAINS[c] 'Passwords'"))
            .firstMatch
            .tap()
        XCTAssertFalse(dialog.waitForExistence(timeout: 3))
    }

    func testNoOfferWithoutTheFlagOrOnceAutofillIsOn() {
        let plain = launch(["-figlock-seed-demo", "-figlock-unlock-demo", "-figlock-autofill-off"])
        XCTAssertTrue(
            plain.buttons.matching(NSPredicate(format: "label CONTAINS[c] 'Settings'")).firstMatch.waitForExistence(
                timeout: 15))
        XCTAssertFalse(plain.alerts["Fill passwords automatically"].waitForExistence(timeout: 3))
        plain.terminate()
        let enabled = launch([
            "-figlock-seed-demo", "-figlock-unlock-demo", "-figlock-autofill-on", "-figlock-autofill-offer",
        ])
        XCTAssertTrue(
            enabled.buttons.matching(NSPredicate(format: "label CONTAINS[c] 'Settings'")).firstMatch.waitForExistence(
                timeout: 15))
        XCTAssertFalse(enabled.alerts["Fill passwords automatically"].waitForExistence(timeout: 3))
    }
}
