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
        XCTAssertTrue(app.buttons["settings-face-id"].waitForExistence(timeout: 10))
        XCTAssertFalse(app.buttons["settings-autofill"].exists)
    }

    func testOnboardingEndsWithTheAutofillStepWhileItIsOff() {
        let app = launch(["-figlock-fresh", "-figlock-autofill-off", "-figlock-autofill-step"])
        XCTAssertTrue(app.staticTexts["Fill passwords automatically"].waitForExistence(timeout: 15))
        XCTAssertTrue(app.buttons["onboarding-autofill-open"].exists)
        XCTAssertTrue(app.buttons["onboarding-autofill-skip"].exists)
        XCTAssertFalse(app.buttons["onboarding-autofill-continue"].exists)
    }

    func testOnboardingStepOffersToContinueOnceAutofillIsOn() {
        let app = launch(["-figlock-fresh", "-figlock-autofill-on", "-figlock-autofill-step"])
        XCTAssertTrue(app.staticTexts["Fill passwords automatically"].waitForExistence(timeout: 15))
        // The first foreground read finds AutoFill on, so the step swaps its buttons for a continue button.
        XCTAssertTrue(app.buttons["onboarding-autofill-continue"].waitForExistence(timeout: 10))
        XCTAssertFalse(app.buttons["onboarding-autofill-open"].exists)
    }
}
