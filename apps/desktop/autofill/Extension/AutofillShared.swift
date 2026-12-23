/// Where the desktop app publishes what the extension reads (ADR-0057). The group id starts with the team id, as a
/// macOS App Group and a shared keychain access group must.
enum AutofillShared {
    static let group = "8MA98VD2G2.com.figlock.shared"
    static let service = "com.figlock.desktop.autofill"
}
