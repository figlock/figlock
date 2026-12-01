import XCTest

/// Captures the App Store screenshots of screens that need taps (FIG-174). It does nothing unless
/// `FIGLOCK_SCREENSHOT_DIR` is set, so the normal UI test run skips it. The demo vault holds made-up
/// items only; `apps/ios/scripts/app-store-screenshots.sh` drives this test and takes the pictures.
@MainActor
final class AppStoreScreenshotsUITests: XCTestCase {
    private var app: XCUIApplication!
    private var directory: String!
    private var isPad: Bool { UIDevice.current.userInterfaceIdiom == .pad }

    override func setUp() async throws {
        continueAfterFailure = false
        guard let directory = ProcessInfo.processInfo.environment["FIGLOCK_SCREENSHOT_DIR"], !directory.isEmpty else {
            throw XCTSkip("Set FIGLOCK_SCREENSHOT_DIR to capture App Store screenshots.")
        }
        self.directory = directory
        app = XCUIApplication()
    }

    private func launch(_ arguments: [String]) {
        app.launchArguments = arguments
        app.launch()
    }

    /// The app hides itself from in-process screenshots on purpose (design/DESIGN.md 8), so the test only navigates:
    /// it writes `<name>.ready` and waits for `<name>.done`, and the script takes the picture with `simctl io`.
    private func capture(_ name: String) throws {
        let base = URL(fileURLWithPath: directory)
        try Data().write(to: base.appendingPathComponent("\(name).ready"))
        let done = base.appendingPathComponent("\(name).done").path
        let deadline = Date().addingTimeInterval(60)
        while !FileManager.default.fileExists(atPath: done) {
            XCTAssertLessThan(Date(), deadline, "the screenshot script did not answer for \(name)")
            Thread.sleep(forTimeInterval: 0.3)
        }
    }

    private func row(_ title: String) -> XCUIElement {
        app.buttons.matching(NSPredicate(format: "label BEGINSWITH %@", title)).firstMatch
    }

    func testCaptureItemDetailAndSettings() throws {
        try XCTSkipIf(isPad, "iPad has its own captures")
        launch(["-figlock-seed-demo", "-figlock-unlock-demo"])
        let stripe = row("Stripe API key")
        XCTAssertTrue(stripe.waitForExistence(timeout: 15))
        stripe.tap()
        XCTAssertTrue(app.buttons["Item actions"].waitForExistence(timeout: 10))
        try capture("04-item-detail")
        app.navigationBars.buttons.firstMatch.tap()
        let settings = app.buttons.matching(NSPredicate(format: "label CONTAINS[c] 'Settings'")).firstMatch
        XCTAssertTrue(settings.waitForExistence(timeout: 10))
        settings.tap()
        XCTAssertTrue(app.navigationBars.firstMatch.waitForExistence(timeout: 10))
        try capture("05-settings")
    }

    /// FIG-278: the iPad shots, landscape, where the three columns show. Each screen is a fresh launch, so the
    /// welcome and lock screens come from the launch arguments like the iPhone ones do.
    func testCaptureIPadScreens() throws {
        try XCTSkipUnless(isPad, "iPad only")
        XCUIDevice.shared.orientation = .landscapeLeft
        launch(["-figlock-fresh"])
        let create = app.buttons.matching(NSPredicate(format: "label BEGINSWITH \"Create a new vault\"")).firstMatch
        XCTAssertTrue(create.waitForExistence(timeout: 15))
        try capture("01-welcome")
        app.terminate()
        launch(["-figlock-seed-demo"])
        XCTAssertTrue(app.secureTextFields.firstMatch.waitForExistence(timeout: 15))
        try capture("02-lock")
        app.terminate()
        launch(["-figlock-seed-demo", "-figlock-unlock-demo"])
        let stripe = app.otherElements.matching(NSPredicate(format: "label BEGINSWITH %@", "Stripe API key,"))
            .firstMatch
        XCTAssertTrue(stripe.waitForExistence(timeout: 15))
        stripe.tap()
        XCTAssertTrue(app.buttons["Item actions"].waitForExistence(timeout: 10))
        try capture("03-vault")
        let logins = app.staticTexts.matching(NSPredicate(format: "label BEGINSWITH %@", "Passwords,")).firstMatch
        logins.tap()
        let fastmail = app.otherElements.matching(NSPredicate(format: "label BEGINSWITH %@", "Fastmail,")).firstMatch
        XCTAssertTrue(fastmail.waitForExistence(timeout: 10))
        fastmail.tap()
        XCTAssertTrue(app.buttons["Item actions"].waitForExistence(timeout: 10))
        try capture("04-login-detail")
    }
}
