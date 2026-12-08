import XCTest

/// FIG-172: the main path through the app on a simulator, from the lock screen to the lock screen again:
/// unlock, search, edit, add, settings, lock. Runs against the made-up demo vault (`-figlock-seed-demo`).
@MainActor
final class VaultFlowUITests: XCTestCase {
    private var app: XCUIApplication!

    override func setUp() async throws {
        continueAfterFailure = false
        app = XCUIApplication()
        app.launchArguments = ["-figlock-seed-demo"]
        app.launch()
    }

    private func row(_ title: String) -> XCUIElement {
        app.buttons.matching(NSPredicate(format: "label BEGINSWITH %@", title)).firstMatch
    }

    private func unlock() {
        let field = app.secureTextFields.firstMatch
        XCTAssertTrue(field.waitForExistence(timeout: 15))
        field.tap()
        field.typeText("demo-password-1")
        Thread.sleep(forTimeInterval: 1.5)
        app.buttons["Unlock"].tap()
        XCTAssertTrue(row("Fastmail").waitForExistence(timeout: 30), "the vault list shows after unlock")
    }

    private func openSettings() {
        let tab = app.tabBars.buttons["Settings"]
        if tab.waitForExistence(timeout: 5) {
            tab.tap()
        } else {
            app.buttons["sidebar-settings"].tap()
        }
    }

    private func lockFromSettings() {
        openSettings()
        let lock = app.buttons["Lock"]
        for _ in 0..<6 where !lock.isHittable { app.swipeUp() }
        lock.tap()
        XCTAssertTrue(app.secureTextFields.firstMatch.waitForExistence(timeout: 15), "the lock screen is back")
    }

    /// Unlock, search, edit an item, lock, unlock again: the edit survived the lock.
    func testUnlockSearchEditLockAndUnlockAgain() {
        unlock()

        let search = app.textFields["vault-search"]
        XCTAssertTrue(search.waitForExistence(timeout: 10))
        search.tap()
        search.typeText("linear")
        XCTAssertTrue(row("Linear").waitForExistence(timeout: 10))
        XCTAssertFalse(row("Fastmail").exists, "search narrows the list")
        row("Linear").tap()

        app.buttons["Item actions"].tap()
        app.buttons["Edit"].tap()
        XCTAssertTrue(app.navigationBars["Edit Password"].waitForExistence(timeout: 5))
        let name = app.textFields["Name"]
        XCTAssertTrue(name.waitForExistence(timeout: 5))
        name.tap()
        name.typeText(" work")
        app.buttons["Save"].tap()
        XCTAssertTrue(app.staticTexts["Linear work"].waitForExistence(timeout: 10))

        lockFromSettings()
        unlock()
        XCTAssertTrue(row("Linear work").exists, "the edit is still there after locking and unlocking")
    }

    /// A new note is saved and listed.
    func testAddANote() {
        unlock()
        app.buttons["Add item"].tap()
        let note = app.buttons["Secure note"]
        XCTAssertTrue(note.waitForExistence(timeout: 5))
        note.tap()
        let name = app.textFields["Name"]
        XCTAssertTrue(name.waitForExistence(timeout: 5))
        name.typeText("Parking code")
        app.buttons["Save"].tap()
        XCTAssertTrue(row("Parking code").waitForExistence(timeout: 10))
    }

    /// FIG-330: the Add item menu leads with Password, Secure note and Document, and keeps the developer types behind
    /// a "More" row. The demo vault already holds developer items, so More opens expanded.
    func testAddMenuTucksDeveloperTypesUnderMore() {
        unlock()
        app.buttons["Add item"].tap()
        XCTAssertTrue(app.buttons["Password"].waitForExistence(timeout: 5))
        XCTAssertTrue(app.buttons["Secure note"].exists)
        XCTAssertTrue(app.buttons["Document"].exists)
        let more = app.buttons["add-menu-more"]
        XCTAssertTrue(more.exists)
        XCTAssertEqual(more.value as? String, "expanded", "the vault holds a developer item")
        for name in ["API token", "Env bundle", "SSH key"] {
            XCTAssertTrue(app.buttons[name].waitForExistence(timeout: 5), name)
        }
        more.tap()
        XCTAssertEqual(more.value as? String, "collapsed")
        XCTAssertFalse(app.buttons["SSH key"].waitForExistence(timeout: 1))
        more.tap()
        app.buttons["SSH key"].tap()
        XCTAssertTrue(app.navigationBars["New SSH key"].waitForExistence(timeout: 5))
    }

    /// Every row of Settings is there and the ones that open a screen open it.
    func testSettingsRowsOpen() {
        unlock()
        openSettings()
        for id in [
            "settings-appearance", "settings-auto-lock", "settings-face-id", "settings-security",
            "settings-password-health",
            "settings-import", "settings-export",
            "settings-remove", "about-figlock",
        ] {
            let element = app.buttons[id]
            for _ in 0..<6 where !element.exists { app.swipeUp() }
            XCTAssertTrue(element.exists, "\(id) is in Settings")
        }
        app.buttons["about-figlock"].tap()
        XCTAssertTrue(app.navigationBars["About FigLock"].waitForExistence(timeout: 5))
    }
}
