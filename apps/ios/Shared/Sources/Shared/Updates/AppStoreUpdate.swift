import Foundation
import Observation

/// What the App Store lists for FigLock: its newest version and where to open it.
public struct AppStoreListing: Equatable, Sendable {
    public let version: String
    public let url: URL

    /// Reads Apple's public lookup answer (`itunes.apple.com/lookup?bundleId=...`). Nil when nothing is listed yet
    /// (a TestFlight-only app has no listing), or the answer is not what was expected.
    public static func parse(_ data: Data) -> AppStoreListing? {
        guard let first = (try? JSONDecoder().decode(LookupAnswer.self, from: data))?.results.first,
            let url = URL(string: first.trackViewUrl), url.scheme == "https", url.host()?.hasSuffix("apple.com") == true
        else { return nil }
        return AppStoreListing(version: first.version, url: url)
    }
}

/// Apple's lookup answer, as far as FigLock reads it.
private struct LookupAnswer: Decodable {
    struct Result: Decodable {
        let version: String
        let trackViewUrl: String
    }
    let results: [Result]
}

/// Whether the App Store has a newer FigLock than the one installed (FIG-348). At most one quiet lookup a day, to
/// Apple's public lookup address; nothing from the vault is sent. Offline, a failure or no listing means no update is
/// shown, and the last answer is kept in the meantime.
@MainActor
@Observable
public final class AppUpdateModel {
    /// The newer listing, or nil when the installed app is current or nothing is known.
    public private(set) var available: AppStoreListing?

    private let defaults: UserDefaults
    private let installed: String
    private let lookup: URL
    private let fetch: @Sendable (URL) async throws -> Data
    private let now: @Sendable () -> Date
    private static let interval: TimeInterval = 24 * 60 * 60

    public init(
        installed: String, bundleID: String = "com.figlock.ios", defaults: UserDefaults = .standard,
        now: @escaping @Sendable () -> Date = { Date() },
        fetch: @escaping @Sendable (URL) async throws -> Data = { url in
            try await URLSession.shared.data(from: url).0
        }
    ) {
        self.installed = installed
        self.defaults = defaults
        self.now = now
        self.fetch = fetch
        lookup = URL(string: "https://itunes.apple.com/lookup?bundleId=\(bundleID)")!
        available = Self.newer(
            than: installed, version: defaults.string(forKey: "figlock.storeVersion"),
            url: defaults.string(forKey: "figlock.storeURL"))
    }

    private var recentlyChecked: Bool {
        guard let last = defaults.object(forKey: "figlock.storeCheckedAt") as? Date else { return false }
        let age = now().timeIntervalSince(last)
        return age >= 0 && age < Self.interval
    }

    /// Ask Apple, unless it was asked less than a day ago.
    public func refreshIfDue() async {
        if recentlyChecked { return }
        guard let data = try? await fetch(lookup) else { return }
        defaults.set(now(), forKey: "figlock.storeCheckedAt")
        if let listing = AppStoreListing.parse(data) {
            defaults.set(listing.version, forKey: "figlock.storeVersion")
            defaults.set(listing.url.absoluteString, forKey: "figlock.storeURL")
        } else {
            defaults.removeObject(forKey: "figlock.storeVersion")
            defaults.removeObject(forKey: "figlock.storeURL")
        }
        available = Self.newer(
            than: installed, version: defaults.string(forKey: "figlock.storeVersion"),
            url: defaults.string(forKey: "figlock.storeURL"))
    }

    private static func newer(than installed: String, version: String?, url: String?) -> AppStoreListing? {
        guard let version, let url, let link = URL(string: url), AppVersion.compare(version, installed) > 0 else {
            return nil
        }
        return AppStoreListing(version: version, url: link)
    }
}
