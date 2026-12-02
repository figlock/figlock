import XCTest

/// FIG-326: Settings > Devices > Add a device shows the pairing code and QR on the made-up demo vault, with a folder
/// remote to hold the invite. The new device's side is covered by the `DeviceInvite` tests in `Shared`. Runs on an
/// iPhone and an iPad. Every value is made up.
@MainActor
final class AddDeviceUITests: XCTestCase {
    private var app: XCUIApplication!

    override func setUp() async throws {
        continueAfterFailure = false
        // On an iPad Settings is at the foot of the sidebar, which is docked in landscape.
        if UIDevice.current.userInterfaceIdiom == .pad { XCUIDevice.shared.orientation = .landscapeLeft }
        app = XCUIApplication()
        app.launchArguments = ["-figlock-seed-demo", "-figlock-unlock-demo", "-figlock-demo-remotes"]
        app.launch()
    }

    override func tearDown() async throws {
        XCUIDevice.shared.orientation = .portrait
    }

    private func openDevices() {
        // The iPhone has a Settings tab, the iPad a button at the foot of the sidebar.
        let isPad = UIDevice.current.userInterfaceIdiom == .pad
        let settings = isPad ? app.buttons["sidebar-settings"] : app.buttons["Settings"]
        XCTAssertTrue(settings.waitForExistence(timeout: 30))
        settings.tap()
        let row = app.buttons.matching(NSPredicate(format: "label BEGINSWITH 'Devices'")).firstMatch
        // The settings list is lazy: on an iPad the Devices row starts below the fold and does not exist yet.
        var swipes = 0
        while !row.waitForExistence(timeout: 2) && swipes < 6 {
            app.swipeUp()
            swipes += 1
        }
        XCTAssertTrue(row.exists)
        row.tap()
        XCTAssertTrue(app.navigationBars["Devices"].waitForExistence(timeout: 10))
    }

    func testAddADeviceShowsAPairingCodeAndAQRThenCancelCloses() {
        openDevices()
        app.buttons["devices-add"].tap()
        let code = app.staticTexts["add-device-code"]
        XCTAssertTrue(code.waitForExistence(timeout: 20))
        // Five groups of four, like the desktop shows.
        XCTAssertNotNil(
            code.label.range(of: #"^[0-9A-Z]{4}(-[0-9A-Z]{4}){4}$"#, options: .regularExpression), "code: \(code.label)"
        )
        XCTAssertTrue(
            app.images["QR code for the pairing code"].exists
                || app.otherElements["QR code for the pairing code"].exists)
        XCTAssertTrue(app.staticTexts["Waiting for the new device"].exists)
        let shot = XCTAttachment(screenshot: app.screenshot())
        shot.name = "add-device-code"
        shot.lifetime = .keepAlways
        add(shot)
        app.buttons["add-device-close"].tap()
        XCTAssertTrue(app.navigationBars["Devices"].waitForExistence(timeout: 5))
        XCTAssertFalse(code.exists)
    }

    /// FIG-336: the Linked-devices layout: the Add device button on top, the device list, the encryption note, and no
    /// revoked list.
    func testDevicesScreenShowsTheBannerListAndFooter() {
        openDevices()
        XCTAssertTrue(app.buttons["devices-add"].exists)
        XCTAssertEqual(app.buttons["devices-add"].label, "Add device")
        XCTAssertTrue(app.staticTexts["Your devices"].exists)
        XCTAssertTrue(
            app.staticTexts["Your vault is end-to-end encrypted on all of your devices."].exists)
        XCTAssertFalse(app.staticTexts["Revoked"].exists)
        let shot = XCTAttachment(screenshot: app.screenshot())
        shot.name = "devices-screen"
        shot.lifetime = .keepAlways
        add(shot)
    }
}
