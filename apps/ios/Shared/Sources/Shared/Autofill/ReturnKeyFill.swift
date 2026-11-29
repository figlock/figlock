import Foundation

/// What Return in the AutoFill search field fills (FIG-272). Pure, so the rule is tested without the extension.
public enum ReturnKeyFill {
    /// The first shown login, but only when the person typed a query or the list holds real matches for the
    /// site. In the no-match fallback list (`unmatchedSite` set, every login shown) with an empty query Return
    /// fills nothing, so one site's credentials are never sent to another.
    public static func item(visible: [VaultItem], query: String, unmatchedSite: String?) -> VaultItem? {
        let searching = !query.trimmingCharacters(in: .whitespaces).isEmpty
        guard searching || unmatchedSite == nil else { return nil }
        return visible.first
    }
}
