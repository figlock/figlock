import XCTest

/// FIG-286: Settings > Import against the made-up demo vault. The system file picker cannot be driven, so Debug
/// builds take `-figlock-import-fixture good|bad` to stand in for a chosen file made of generated text.
@MainActor
final class ImportUITests: XCTestCase {
    private var app: XCUIApplication!

    private func launch(fixture: String) {
        continueAfterFailure = false
        app = XCUIApplication()
        app.launchArguments = ["-figlock-seed-demo", "-figlock-unlock-demo", "-figlock-import-fixture", fixture]
        app.launch()
        let settings = app.buttons["Settings"]
        XCTAssertTrue(settings.waitForExistence(timeout: 20))
        settings.tap()
        let row = app.buttons["settings-import"]
        for _ in 0..<3 where !row.exists || !row.isHittable { app.swipeUp() }
        XCTAssertTrue(row.waitForExistence(timeout: 10))
        row.tap()
        XCTAssertTrue(app.navigationBars["Import"].waitForExistence(timeout: 10))
    }

    func testPreviewShowsWhatWasFoundAndWritesNothingUntilConfirmed() {
        launch(fixture: "good")
        let warning = app.descendants(matching: .any)["import-plain-text-warning"]
        XCTAssertFalse(warning.exists, "no warning before a file is chosen")
        app.buttons["import-choose"].tap()
        let counts = app.descendants(matching: .any)["import-counts"]
        XCTAssertTrue(counts.waitForExistence(timeout: 10))
        XCTAssertTrue(counts.label.contains("2 logins"))
        XCTAssertTrue(app.staticTexts["Imported One"].exists)
        XCTAssertFalse(warning.exists, "no warning while previewing")
        // Cancel goes back to the chooser with nothing added.
        app.buttons["import-cancel"].tap()
        XCTAssertTrue(app.buttons["import-choose"].waitForExistence(timeout: 10))

        app.buttons["import-choose"].tap()
        XCTAssertTrue(app.buttons["import-confirm"].waitForExistence(timeout: 10))
        app.buttons["import-confirm"].tap()
        let message = app.descendants(matching: .any)["import-message"]
        XCTAssertTrue(message.waitForExistence(timeout: 30))
        XCTAssertTrue(message.label.contains("Imported 2 items"))
        XCTAssertTrue(warning.waitForExistence(timeout: 10))
        XCTAssertTrue(warning.label.contains("Recently Deleted"))
    }

    // FIG-359: the source choices come up as a sheet from the bottom, and picking one updates the row.
    func testSourceChoicesOpenAsASheetAndPickingOneUpdatesTheRow() {
        launch(fixture: "good")
        let source = app.buttons["import-source"]
        XCTAssertTrue(source.waitForExistence(timeout: 10))
        XCTAssertTrue(source.label.contains("Chrome"))
        source.tap()
        let notes = app.buttons["import-source-notes"]
        XCTAssertTrue(notes.waitForExistence(timeout: 10))
        XCTAssertTrue(app.buttons["import-source-apple"].exists)
        notes.tap()
        XCTAssertTrue(app.buttons["import-choose"].waitForExistence(timeout: 10))
        XCTAssertTrue(app.buttons["import-source"].label.contains("Notes"))
    }

    func testAFileThatIsNotThatExportShowsAClearError() {
        launch(fixture: "bad")
        app.buttons["import-choose"].tap()
        let message = app.descendants(matching: .any)["import-message"]
        XCTAssertTrue(message.waitForExistence(timeout: 10))
        XCTAssertTrue(message.label.contains("does not look like an export"))
        XCTAssertFalse(app.buttons["import-confirm"].exists)
        XCTAssertFalse(app.descendants(matching: .any)["import-plain-text-warning"].exists)
    }
}
