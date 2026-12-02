import XCTest

/// The iPad vault screen (FIG-266, ADR-0048): sidebar, list and detail on the made-up demo vault. These need a regular
/// width window, so they skip on an iPhone. `just ios-uitest` runs on an iPhone; run these with an iPad simulator.
@MainActor
final class IPadVaultUITests: XCTestCase {
    private var app: XCUIApplication!

    override func setUp() async throws {
        try XCTSkipUnless(UIDevice.current.userInterfaceIdiom == .pad, "iPad layout")
        continueAfterFailure = false
        XCUIDevice.shared.orientation = .landscapeLeft
        app = XCUIApplication()
        app.launchArguments = ["-figlock-seed-demo", "-figlock-unlock-demo"]
        app.launch()
    }

    override func tearDown() async throws {
        XCUIDevice.shared.orientation = .portrait
    }

    /// An item row of the list column (the row is one accessibility element, "title, kind, subtitle").
    private func row(_ title: String) -> XCUIElement {
        app.otherElements.matching(NSPredicate(format: "label BEGINSWITH %@", "\(title),")).firstMatch
    }

    /// A sidebar row ("Passwords, 2").
    private func sidebar(_ title: String) -> XCUIElement {
        app.staticTexts.matching(NSPredicate(format: "label BEGINSWITH %@", "\(title),")).firstMatch
    }

    private func attach(_ name: String) {
        let shot = XCTAttachment(screenshot: app.screenshot())
        shot.name = name
        shot.lifetime = .keepAlways
        add(shot)
    }

    func testNothingSelectedShowsAnEmptyDetailThenAnItemFillsIt() {
        XCTAssertTrue(app.staticTexts["No item selected"].waitForExistence(timeout: 15))
        row("Fastmail").tap()
        XCTAssertTrue(app.buttons["Item actions"].waitForExistence(timeout: 10))
        XCTAssertFalse(app.staticTexts["No item selected"].exists)
        attach("ipad-landscape-selected")
    }

    func testTheSidebarFiltersTheListAndSearchNarrowsIt() {
        XCTAssertTrue(row("Fastmail").waitForExistence(timeout: 15))
        XCTAssertTrue(row("Stripe API key").exists)
        sidebar("Passwords").tap()
        XCTAssertTrue(row("Fastmail").waitForExistence(timeout: 5))
        XCTAssertFalse(row("Stripe API key").exists)
        let search = app.searchFields.firstMatch
        search.tap()
        search.typeText("linear")
        XCTAssertTrue(row("Linear").waitForExistence(timeout: 5))
        XCTAssertFalse(row("Fastmail").exists)
    }

    func testTheSelectionSurvivesARotation() {
        row("Fastmail").tap()
        XCTAssertTrue(app.buttons["Item actions"].waitForExistence(timeout: 10))
        XCUIDevice.shared.orientation = .portrait
        XCTAssertTrue(app.buttons["Item actions"].waitForExistence(timeout: 10))
        attach("ipad-portrait-selected")
        XCUIDevice.shared.orientation = .landscapeLeft
        XCTAssertTrue(app.buttons["Item actions"].waitForExistence(timeout: 10))
    }

    /// FIG-325: in portrait, opening the sidebar by hand must not squeeze the detail into a sliver where its labels and
    /// values wrap a few letters to a line.
    func testPortraitWithTheSidebarOpenKeepsTheDetailReadable() {
        row("Fastmail").tap()
        XCTAssertTrue(app.buttons["Item actions"].waitForExistence(timeout: 10))
        XCUIDevice.shared.orientation = .portrait
        XCTAssertTrue(app.buttons["Item actions"].waitForExistence(timeout: 10))
        // The split view settles after a rotation before its toolbar answers.
        let toggle = app.buttons["Show Sidebar"].firstMatch
        XCTAssertTrue(toggle.waitForExistence(timeout: 10), "the sidebar button: \(app.debugDescription)")
        toggle.tap()
        XCTAssertTrue(app.staticTexts["Recently deleted"].waitForExistence(timeout: 5), "the sidebar opened")
        Thread.sleep(forTimeInterval: 1)
        attach("ipad-portrait-sidebar-open")
        let actions = app.buttons["Item actions"]
        XCTAssertTrue(actions.waitForExistence(timeout: 5))
        // The detail keeps the width of the window: its action button stays at the right edge, and the username row
        // stays one line tall instead of wrapping letters in a sliver.
        XCTAssertGreaterThan(actions.frame.minX, app.frame.width - 120, "the detail is not pushed aside")
        let username = app.buttons.matching(NSPredicate(format: "label BEGINSWITH 'Username'")).firstMatch
        XCTAssertTrue(username.waitForExistence(timeout: 5))
        XCTAssertGreaterThan(username.frame.width, 300, "the detail keeps a readable width")
    }

    /// FIG-339: in portrait, opening an item from the list leaves the detail the whole window, so the list and the
    /// sidebar are not left over it.
    func testPortraitOpeningAnItemShowsTheDetailFullScreen() {
        XCUIDevice.shared.orientation = .portrait
        XCTAssertTrue(row("Fastmail").waitForExistence(timeout: 15))
        row("Fastmail").tap()
        XCTAssertTrue(app.buttons["Item actions"].waitForExistence(timeout: 10))
        Thread.sleep(forTimeInterval: 1)
        attach("ipad-portrait-after-open")
        XCTAssertFalse(row("Stripe API key").isHittable, "the list is out of the way of the detail")
        let username = app.buttons.matching(NSPredicate(format: "label BEGINSWITH 'Username'")).firstMatch
        XCTAssertTrue(username.waitForExistence(timeout: 5))
        XCTAssertGreaterThan(username.frame.width, app.frame.width - 120, "the detail uses the window width")
    }

    /// FIG-339: Add > Password opened and closed again and again, in both orientations and with an item open, always
    /// ends in the form. (The delay itself is not asserted: XCUITest adds seconds of idle waiting to any timing.)
    func testAddPasswordOpensTheFormRepeatedly() {
        for orientation in [UIDeviceOrientation.portrait, .landscapeLeft] {
            XCUIDevice.shared.orientation = orientation
            if orientation == .landscapeLeft {
                row("Fastmail").tap()
                XCTAssertTrue(app.buttons["Item actions"].waitForExistence(timeout: 10))
            }
            for round in 1...3 {
                XCTAssertTrue(app.buttons["Add item"].waitForExistence(timeout: 15))
                app.buttons["Add item"].tap()
                let password = app.buttons["Password"]
                XCTAssertTrue(password.waitForExistence(timeout: 5), "round \(round)")
                password.tap()
                XCTAssertTrue(app.navigationBars["New Password"].waitForExistence(timeout: 5), "round \(round)")
                app.buttons["Cancel"].firstMatch.tap()
                XCTAssertTrue(app.navigationBars["New Password"].waitForNonExistence(timeout: 5))
            }
        }
    }

    /// FIG-339: a hurried person double taps Password, taps More, or taps Add again while the sheet is still moving.
    func testHurriedTapsOnTheAddMenuDoNotCrash() {
        XCUIDevice.shared.orientation = .portrait
        for round in 1...4 {
            XCTAssertTrue(app.buttons["Add item"].waitForExistence(timeout: 15), "round \(round)")
            app.buttons["Add item"].tap()
            let password = app.buttons["Password"]
            XCTAssertTrue(password.waitForExistence(timeout: 5), "round \(round)")
            if round % 2 == 0 { app.buttons["add-menu-more"].tap() }
            password.doubleTap()
            XCTAssertTrue(app.navigationBars["New Password"].waitForExistence(timeout: 8), "round \(round)")
            XCTAssertEqual(app.state, .runningForeground)
            app.buttons["Cancel"].firstMatch.tap()
            XCTAssertTrue(app.navigationBars["New Password"].waitForNonExistence(timeout: 5))
        }
    }

    func testSettingsOpensFromTheFootOfTheSidebar() {
        XCTAssertTrue(app.buttons["sidebar-settings"].waitForExistence(timeout: 15))
        app.buttons["sidebar-settings"].tap()
        XCTAssertTrue(app.navigationBars["Settings"].waitForExistence(timeout: 5))
    }

    // FIG-332: Export starts with choosing items; Continue waits for a choice and then the options follow.
    func testExportStartsWithChoosingItems() {
        XCTAssertTrue(app.buttons["sidebar-settings"].waitForExistence(timeout: 15))
        app.buttons["sidebar-settings"].tap()
        let row = app.buttons["settings-export"]
        for _ in 0..<4 where !row.exists || !row.isHittable { app.swipeUp() }
        XCTAssertTrue(row.waitForExistence(timeout: 10))
        row.tap()
        XCTAssertTrue(app.navigationBars["Export"].waitForExistence(timeout: 10))
        XCTAssertFalse(app.buttons["export-continue"].isEnabled)
        XCTAssertTrue(app.staticTexts["export-count"].label.contains("0 items selected"))
        app.buttons["export-select-all"].tap()
        XCTAssertTrue(app.buttons["export-continue"].isEnabled)
        app.buttons["export-continue"].tap()
        XCTAssertTrue(app.buttons["export-button"].waitForExistence(timeout: 10))
    }

    // FIG-273: Sync settings on an iPad offers both remotes, and its text wraps inside the form column.
    func testSyncSettingsOffersBothRemotesInsideTheFormColumn() {
        XCTAssertTrue(app.buttons["sidebar-settings"].waitForExistence(timeout: 15))
        app.buttons["sidebar-settings"].tap()
        // The settings list is lazy: the Sync row starts below the fold in the iPad sheet and does not exist yet.
        let syncRow = app.staticTexts["Sync"].firstMatch
        var swipes = 0
        while !syncRow.waitForExistence(timeout: 2) && swipes < 6 {
            app.swipeUp()
            swipes += 1
        }
        syncRow.tap()
        let folder = app.buttons["Add an iCloud Drive folder"]
        XCTAssertTrue(folder.waitForExistence(timeout: 10))
        XCTAssertTrue(app.buttons["Sign in to Google Drive"].exists)
        XCTAssertTrue(app.staticTexts["Where your vault is kept"].exists)
        XCTAssertLessThanOrEqual(folder.frame.maxX, app.windows.firstMatch.frame.maxX)
        attach("ipad-sync-settings")
    }

    func testDeletingTheSelectedItemEmptiesTheDetail() {
        row("Fastmail").tap()
        app.buttons["Item actions"].tap()
        app.buttons["Delete"].tap()
        app.buttons["Delete"].tap()
        XCTAssertTrue(app.staticTexts["No item selected"].waitForExistence(timeout: 10))
    }

    // FIG-267: the delete confirmation is a popover pointing at the actions button, not a bottom sheet.
    func testTheDeleteConfirmationIsAPopover() {
        row("Fastmail").tap()
        app.buttons["Item actions"].tap()
        app.buttons["Delete"].tap()
        XCTAssertTrue(app.popovers.firstMatch.waitForExistence(timeout: 5))
        XCTAssertTrue(app.buttons["Delete"].exists)
    }

    // FIG-267: the generator opens as a popover from the toolbar button, and from the password field of the editor.
    func testTheGeneratorIsAPopover() {
        XCTAssertTrue(app.buttons["Password generator"].waitForExistence(timeout: 15))
        app.buttons["Password generator"].tap()
        XCTAssertTrue(app.popovers.firstMatch.waitForExistence(timeout: 5))
        XCTAssertTrue(app.navigationBars["Generator"].exists)
    }

    // FIG-267: a new item is a form sheet over the vault, and the generator pops over the form.
    func testANewItemIsAFormSheetWithAGeneratorPopover() {
        XCTAssertTrue(app.buttons["Add item"].waitForExistence(timeout: 15))
        app.buttons["Add item"].tap()
        app.buttons["Password"].tap()
        XCTAssertTrue(app.navigationBars["New Password"].waitForExistence(timeout: 5))
        // A form sheet is narrower than the window; a full height page would fill it.
        XCTAssertLessThan(app.navigationBars["New Password"].frame.width, app.windows.firstMatch.frame.width - 100)
        app.buttons["Generate a password"].tap()
        XCTAssertTrue(app.popovers.firstMatch.waitForExistence(timeout: 5))
    }
}

/// Onboarding and unlock are one centred column on an iPad, not stretched across the window (ADR-0048 decision 3).
@MainActor
final class IPadFormColumnUITests: XCTestCase {
    override func setUp() async throws {
        try XCTSkipUnless(UIDevice.current.userInterfaceIdiom == .pad, "iPad layout")
        continueAfterFailure = false
        XCUIDevice.shared.orientation = .landscapeLeft
    }

    override func tearDown() async throws {
        XCUIDevice.shared.orientation = .portrait
    }

    func testWelcomeIsACappedColumn() {
        let app = XCUIApplication()
        app.launchArguments = ["-figlock-fresh"]
        app.launch()
        let choice = app.buttons["Create a new vault"]
        XCTAssertTrue(choice.waitForExistence(timeout: 15))
        XCTAssertLessThanOrEqual(choice.frame.width, 540)
        XCTAssertLessThan(choice.frame.width, app.windows.firstMatch.frame.width / 2)
    }
}
