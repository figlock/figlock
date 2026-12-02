import Foundation
import Testing

@testable import Shared

// FIG-332: choosing which items to export. Every value is generated.

private func seeded() throws -> SeededVault {
    try SeededVault.make([
        ("login", [("title", "Alpha bank"), ("username", "ann"), ("password", "generated-secret-alpha")]),
        ("login", [("title", "bravo mail"), ("username", "bo"), ("password", "generated-secret-bravo")]),
        ("note", [("title", "Alpine notes"), ("body", "generated note body")]),
        ("note", [("title", "7 digits"), ("body", "generated")]),
    ])
}

private func folder() throws -> URL {
    let url = FileManager.default.temporaryDirectory.appendingPathComponent("figlock-export-\(UUID().uuidString)")
    try FileManager.default.createDirectory(at: url, withIntermediateDirectories: true)
    return url
}

@MainActor
@Test func nothingIsSelectedAtFirstAndContinueWaitsForAChoice() async throws {
    let vault = try seeded()
    defer { vault.cleanup() }
    _ = await vault.browser()
    let selection = ExportSelection()
    #expect(selection.count == 0)
    #expect(!selection.canContinue)
    let id = try #require(await vault.browser().items.first?.id)
    selection.toggle(id)
    #expect(selection.canContinue && selection.isSelected(id))
    selection.toggle(id)
    #expect(!selection.canContinue)
}

@MainActor
@Test func itemsAreInSectionsByFirstLetterWithOthersUnderHash() async throws {
    let vault = try seeded()
    defer { vault.cleanup() }
    let browser = await vault.browser()
    let sections = ExportSelection().sections(in: browser)
    #expect(sections.map(\.letter) == ["A", "B", "#"])
    #expect(sections[0].items.map(\.title) == ["Alpha bank", "Alpine notes"])
    #expect(ExportSelection.letter(for: "Émile") == "E")
    #expect(ExportSelection.letter(for: "") == "#")
}

@MainActor
@Test func aSelectionSurvivesASearchThatHidesIt() async throws {
    let vault = try seeded()
    defer { vault.cleanup() }
    let browser = await vault.browser()
    let selection = ExportSelection()
    selection.selectAll(in: browser)
    #expect(selection.count == 4)

    // Searching, then Deselect All, only touches what the search shows.
    selection.query = "bravo"
    let shown = selection.visible(in: browser)
    #expect(shown.map(\.title) == ["bravo mail"])
    selection.deselectAll(in: browser)
    #expect(selection.count == 3)
    selection.query = ""
    #expect(selection.ids(in: browser).count == 3)
    selection.deselectAll(in: browser)
    #expect(selection.count == 0)
}

// FIG-338: one floating button, Select All until everything shown is chosen, then Deselect All.
@MainActor
@Test func theFloatingButtonTogglesBetweenSelectAllAndDeselectAll() async throws {
    let vault = try seeded()
    defer { vault.cleanup() }
    let browser = await vault.browser()
    let selection = ExportSelection()
    #expect(!selection.allSelected(in: browser))
    selection.toggleAll(in: browser)
    #expect(selection.count == 4 && selection.allSelected(in: browser))
    selection.toggle(try #require(browser.items.first?.id))
    #expect(!selection.allSelected(in: browser), "one item short, so the button offers Select All again")
    selection.toggleAll(in: browser)
    #expect(selection.count == 4)
    selection.toggleAll(in: browser)
    #expect(selection.count == 0)

    // It follows the search: it only judges and changes what the search shows.
    selection.query = "bravo"
    selection.toggleAll(in: browser)
    #expect(selection.count == 1 && selection.allSelected(in: browser))
    selection.query = "no such item"
    #expect(!selection.allSelected(in: browser), "nothing shown is never all selected")
}

@MainActor
@Test func theExportHoldsOnlyTheChosenItemsInBothModes() async throws {
    let vault = try seeded()
    defer { vault.cleanup() }
    let browser = await vault.browser()
    let selection = ExportSelection()
    let chosen = try #require(browser.items.first { $0.title == "Alpha bank" })
    selection.toggle(chosen.id)
    let dir = try folder()
    defer { try? FileManager.default.removeItem(at: dir) }

    for secrets in [false, true] {
        let exporter = VaultExporter(authenticator: FakeAuthenticator(allow: true), folder: dir)
        let outcome = await exporter.prepare(
            session: vault.session, includeSecrets: secrets, includeDeleted: false,
            itemIds: selection.ids(in: browser))
        guard case .ready(let url) = outcome else {
            Issue.record("expected a file, got \(outcome)")
            return
        }
        let text = try String(contentsOf: url, encoding: .utf8)
        let doc = try #require(try JSONSerialization.jsonObject(with: Data(text.utf8)) as? [String: Any])
        #expect((doc["items"] as? [Any])?.count == 1)
        #expect(text.contains("Alpha bank"))
        #expect(text.contains("generated-secret-alpha") == secrets)
        for left in ["bravo mail", "Alpine notes", "7 digits", "generated-secret-bravo", "generated note body"] {
            #expect(!text.contains(left), "\(left) must not be in the file")
        }
        exporter.cleanUp()
    }
}

@MainActor
@Test func aMalformedItemIdIsRefusedAndWritesNoFile() async throws {
    let vault = try seeded()
    defer { vault.cleanup() }
    _ = await vault.browser()
    let dir = try folder()
    defer { try? FileManager.default.removeItem(at: dir) }
    let exporter = VaultExporter(authenticator: FakeAuthenticator(allow: true), folder: dir)
    let outcome = await exporter.prepare(
        session: vault.session, includeSecrets: false, includeDeleted: false, itemIds: ["not-an-id"])
    #expect(outcome == .failed)
    #expect(try FileManager.default.contentsOfDirectory(atPath: dir.path).isEmpty)
}
