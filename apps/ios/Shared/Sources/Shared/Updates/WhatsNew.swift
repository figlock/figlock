import Foundation

/// The "FigLock is now <version>" card (FIG-348). It shows once, on the first launch after the version changes, and
/// only when that version has release notes. The notes are `release-notes/<version>.md`, copied into the app bundle at
/// build time, so the card works offline.
public enum ReleaseNotes {
    /// The bullets of a release-notes file: "New" ones as written, "Fixed" ones start with "Fixed: ".
    public static func parse(_ markdown: String) -> [String] {
        var out: [String] = []
        var section: String?
        for raw in markdown.split(separator: "\n", omittingEmptySubsequences: false) {
            let line = raw.trimmingCharacters(in: .whitespaces)
            if line == "## New" || line == "## Fixed" {
                section = String(line.dropFirst(3))
            } else if let section, line.hasPrefix("- ") {
                let text = line.dropFirst(2).trimmingCharacters(in: .whitespaces)
                if !text.isEmpty { out.append(section == "Fixed" ? "Fixed: \(text)" : text) }
            }
        }
        return out
    }

    /// The bullets for `version` from the notes bundled in `bundle`, or none.
    public static func notes(for version: String, in bundle: Bundle = .main) -> [String] {
        guard let url = bundle.url(forResource: version, withExtension: "md"),
            let text = try? String(contentsOf: url, encoding: .utf8)
        else { return [] }
        return parse(text)
    }
}

/// Dotted version numbers, compared by number and not as text. A pre-release suffix is ignored.
public enum AppVersion {
    /// Negative when `a` is older than `b`.
    public static func compare(_ lhs: String, _ rhs: String) -> Int {
        let left = parts(lhs)
        let right = parts(rhs)
        for index in 0..<max(left.count, right.count) {
            let diff = (index < left.count ? left[index] : 0) - (index < right.count ? right[index] : 0)
            if diff != 0 { return diff }
        }
        return 0
    }

    private static func parts(_ version: String) -> [Int] {
        version.split(separator: "-").first.map { $0.split(separator: ".").map { Int($0) ?? 0 } } ?? []
    }
}

/// Remembers which version's card was last dealt with, in this app's defaults.
public struct WhatsNew {
    public enum Action: Equatable { case show, record, none }

    private let defaults: UserDefaults
    static let key = "figlock.lastSeenVersion"

    public init(defaults: UserDefaults = .standard) { self.defaults = defaults }

    /// What to do at launch. `show`: the card, then `dismiss`. `record`: remembered silently (first install, a version
    /// without notes, or a downgrade). `none`: this version was already seen.
    public static func decide(running: String, lastSeen: String?, hasNotes: Bool) -> Action {
        guard let lastSeen else { return .record }
        let order = AppVersion.compare(running, lastSeen)
        if order == 0 { return .none }
        if order < 0 { return .record }
        return hasNotes ? .show : .record
    }

    /// The notes to show for `running`, or nil when there is nothing to show. Remembers the version at once when
    /// nothing is shown; a card that is shown is remembered by `dismiss`.
    public func launch(running: String, notes: [String]) -> [String]? {
        let action = Self.decide(
            running: running, lastSeen: defaults.string(forKey: Self.key), hasNotes: !notes.isEmpty)
        switch action {
        case .show: return notes
        case .record: defaults.set(running, forKey: Self.key)
        case .none: break
        }
        return nil
    }

    public func dismiss(running: String) { defaults.set(running, forKey: Self.key) }

    public var lastSeen: String? { defaults.string(forKey: Self.key) }
}
