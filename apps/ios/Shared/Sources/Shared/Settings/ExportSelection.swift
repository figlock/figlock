import Foundation
import Observation

/// Which items the person has chosen to export (FIG-332): the selection set, the search text and the list the picker
/// shows. The set belongs to the model, not to the rows on screen, so a search that hides a chosen item does not
/// drop it. Nothing is selected to begin with. Only ids are kept; no title or secret is copied here.
@MainActor
@Observable
public final class ExportSelection {
    /// One section of the picker: the items whose title starts with `letter` ("#" for anything else).
    public struct Section: Identifiable, Equatable {
        public let letter: String
        public let items: [VaultItem]
        public var id: String { letter }
    }

    public private(set) var selected: Set<String> = []
    public var query = ""

    public init() {}

    public var count: Int { selected.count }
    public var canContinue: Bool { !selected.isEmpty }

    /// The items the search shows, by title.
    public func visible(in browser: VaultBrowser) -> [VaultItem] {
        browser.rows(query: query, scope: .all).sorted {
            $0.title.localizedCaseInsensitiveCompare($1.title) == .orderedAscending
        }
    }

    /// The same items in sections by first letter, for the list and its index.
    public func sections(in browser: VaultBrowser) -> [Section] {
        var out: [Section] = []
        for item in visible(in: browser) {
            let letter = Self.letter(for: item.title)
            if let last = out.last, last.letter == letter {
                out[out.count - 1] = Section(letter: letter, items: last.items + [item])
            } else {
                out.append(Section(letter: letter, items: [item]))
            }
        }
        // Titles that do not start with a letter sort first; the index keeps them last, as lists do.
        if let hash = out.firstIndex(where: { $0.letter == "#" }) { out.append(out.remove(at: hash)) }
        return out
    }

    public static func letter(for title: String) -> String {
        let folded = title.trimmingCharacters(in: .whitespaces).prefix(1)
            .folding(options: .diacriticInsensitive, locale: nil).uppercased()
        guard let first = folded.first, first.isASCII, first.isLetter else { return "#" }
        return String(first)
    }

    public func isSelected(_ id: String) -> Bool { selected.contains(id) }

    public func toggle(_ id: String) {
        if selected.contains(id) { selected.remove(id) } else { selected.insert(id) }
    }

    /// Every item the search shows is chosen (and there is at least one): the floating button then reads Deselect All.
    public func allSelected(in browser: VaultBrowser) -> Bool {
        let shown = visible(in: browser)
        return !shown.isEmpty && shown.allSatisfy { selected.contains($0.id) }
    }

    /// The one floating button (FIG-338): Select All, and once everything shown is chosen, Deselect All.
    public func toggleAll(in browser: VaultBrowser) {
        if allSelected(in: browser) { deselectAll(in: browser) } else { selectAll(in: browser) }
    }

    /// Select what the search shows: with no search, everything.
    public func selectAll(in browser: VaultBrowser) {
        selected.formUnion(visible(in: browser).map(\.id))
    }

    /// Deselect what the search shows: with no search, everything. An item the search hides stays chosen.
    public func deselectAll(in browser: VaultBrowser) {
        selected.subtract(visible(in: browser).map(\.id))
    }

    /// The chosen ids that are still in the vault, in list order. An item deleted meanwhile is left out.
    public func ids(in browser: VaultBrowser) -> [String] {
        browser.items.map(\.id).filter(selected.contains)
    }
}
