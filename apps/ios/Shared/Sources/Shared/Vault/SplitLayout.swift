import Foundation

/// When the iPad vault screen docks all three columns side by side (FIG-325). The columns have minimum widths, and
/// the detail needs room of its own: with less than the sum, a docked sidebar squeezes the detail until its labels
/// and values wrap a few letters to a line. Below it, the sidebar is hidden and slides over when opened.
public enum SplitLayout {
    public static let sidebarMinWidth = 220.0
    public static let listMinWidth = 300.0
    public static let detailMinWidth = 420.0

    /// The window width below which three columns do not fit.
    public static var threeColumnsWidth: Double { sidebarMinWidth + listMinWidth + detailMinWidth }

    /// Whether the window docks the sidebar next to the list and the detail: a landscape window wide enough for
    /// all three, with text below the accessibility sizes (a docked sidebar is too narrow for its own labels there,
    /// FIG-319). Portrait starts with the sidebar hidden (ADR-0048).
    public static func dockedSidebar(width: Double, height: Double, largeText: Bool) -> Bool {
        width > height && width >= threeColumnsWidth && !largeText
    }
}
