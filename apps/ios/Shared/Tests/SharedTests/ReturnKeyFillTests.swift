import Foundation
import Testing

@testable import Shared

private func generatedLogin(_ id: String) -> VaultItem {
    VaultItem(id: id, kind: .login, updated: Date(timeIntervalSince1970: 0), fields: ["title": id], secretFields: [])
}

@Test func returnFillsTheFirstLoginWhenTheListHoldsRealMatches() {
    let shown = [generatedLogin("a"), generatedLogin("b")]
    #expect(ReturnKeyFill.item(visible: shown, query: "", unmatchedSite: nil)?.id == "a")
}

@Test func returnFillsTheFirstResultOfATypedQueryEvenOnTheNoMatchList() {
    let shown = [generatedLogin("b"), generatedLogin("a")]
    #expect(ReturnKeyFill.item(visible: shown, query: " a ", unmatchedSite: "example.com")?.id == "b")
}

@Test func returnFillsNothingForAnEmptyQueryOnTheNoMatchList() {
    let shown = [generatedLogin("a")]
    #expect(ReturnKeyFill.item(visible: shown, query: "", unmatchedSite: "example.com") == nil)
    #expect(ReturnKeyFill.item(visible: shown, query: "   ", unmatchedSite: "") == nil)
}

@Test func returnFillsNothingWhenNothingIsShown() {
    #expect(ReturnKeyFill.item(visible: [], query: "zzz", unmatchedSite: nil) == nil)
}
