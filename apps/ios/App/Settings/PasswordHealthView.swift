import FigLockFFI
import Shared
import SwiftUI

/// Settings > Password health (FIG-292): the Mac Health page on the iPhone. Weak, reused and old passwords are found
/// on this iPhone and nothing leaves it; the breach check is opt-in and sends only 5 character hash prefixes. Each
/// item that needs attention opens the item.
struct PasswordHealthView: View {
    let browser: VaultBrowser
    let copier: ClipboardCopier

    @State private var health: PasswordHealthModel

    init(browser: VaultBrowser, copier: ClipboardCopier) {
        self.browser = browser
        self.copier = copier
        #if DEBUG
            let service: any BreachRangeFetching =
                DebugSeed.breachServiceOffline ? OfflineRangeService() : PwnedRangeService()
        #else
            let service: any BreachRangeFetching = PwnedRangeService()
        #endif
        _health = State(initialValue: PasswordHealthModel(session: browser.session, service: service))
    }

    var body: some View {
        List {
            if health.breaches == .unreachable {
                Notice(
                    text:
                        "Could not reach the breach service, so breaches were not checked. The other results are below. Try again when you are online.",
                    isError: true
                )
                .listRowBackground(Color.clear).listRowInsets(EdgeInsets())
                .accessibilityIdentifier("health-unreachable")
            }

            Section {
                Button {
                    Task { await health.checkBreaches() }
                } label: {
                    Label(breachButtonTitle, systemImage: "shield.lefthalf.filled.badge.checkmark").rowLabel()
                        .frame(maxWidth: .infinity, minHeight: FLSize.controlHeightLg, alignment: .leading)
                }
                .disabled(health.breaches == .checking || !health.loaded)
                .accessibilityIdentifier("health-check-breaches")
            } header: {
                FLSectionHeader("Known breaches")
            } footer: {
                Text(
                    "Only the first 5 characters of a scrambled fingerprint of each password go to Have I Been Pwned. The match is made on this \(DeviceNoun.current)."
                )
            }
            .flTileRows()

            if health.loaded {
                resultSection
            } else {
                Section { ProgressView().frame(maxWidth: .infinity) }.flTileRows()
            }
        }
        .flTileList()
        .navigationTitle("Password health")
        .navigationBarTitleDisplayMode(.inline)
        .task { await health.load() }
    }

    private var breachButtonTitle: String {
        switch health.breaches {
        case .checking: "Checking..."
        case .checked: "Check again"
        case .notChecked, .unreachable: "Check for breaches"
        }
    }

    @ViewBuilder
    private var resultSection: some View {
        if health.rows.isEmpty {
            Section {
                VStack(spacing: FLSpace.s2) {
                    Image(systemName: "checkmark.shield.fill").font(.system(size: 32)).foregroundStyle(FLColor.success)
                        .accessibilityHidden(true)
                    Text(health.checked == 0 ? "No passwords to check yet" : "No problems found")
                        .font(FLFont.ui(FLText.md, weight: FLWeight.semibold)).foregroundStyle(FLColor.text)
                    Text(emptyDetail)
                        .font(FLFont.ui(FLText.base, relativeTo: .callout)).foregroundStyle(FLColor.textSecondary)
                        .multilineTextAlignment(.center)
                }
                .frame(maxWidth: .infinity).padding(.vertical, FLSpace.s4)
                .accessibilityElement(children: .combine)
                .accessibilityIdentifier("health-clean")
            }
            .listRowBackground(Color.clear)
        } else {
            Section {
                ForEach(health.rows) { row in
                    if let item = browser.item(id: row.id) {
                        NavigationLink {
                            ItemDetailHost(id: item.id, browser: browser, copier: copier)
                        } label: {
                            HealthItemRow(item: item, row: row)
                        }
                        .accessibilityIdentifier("health-row-\(item.id)")
                    }
                }
            } header: {
                FLSectionHeader("Needs attention")
            } footer: {
                Text("\(health.rows.count) of \(count(health.checked, "password", "passwords")) need attention.")
            }
            .flTileRows()
        }
    }

    private var emptyDetail: String {
        if health.checked == 0 { return "Passwords and documents with a password show up here." }
        let checks = health.breaches == .checked ? ", and for known breaches" : ""
        return "Checked \(count(health.checked, "password", "passwords")) for weak, reused and old ones\(checks)."
    }

    private func count(_ amount: Int, _ one: String, _ many: String) -> String {
        "\(amount) \(amount == 1 ? one : many)"
    }
}

/// One item that needs attention: its title and one line naming each problem.
private struct HealthItemRow: View {
    let item: VaultItem
    let row: HealthRow

    var body: some View {
        HStack(spacing: FLSpace.s3) {
            TypeTile(kind: item.kind, size: 40)
            VStack(alignment: .leading, spacing: 2) {
                Text(item.title)
                    .font(FLFont.ui(FLText.md, weight: FLWeight.semibold)).foregroundStyle(FLColor.text).lineLimit(1)
                Text(problems.joined(separator: " \u{B7} "))
                    .font(FLFont.ui(FLText.sm, relativeTo: .footnote))
                    .foregroundStyle(isSevere ? FLColor.danger : FLColor.textSecondary)
                    .fixedSize(horizontal: false, vertical: true)
            }
        }
        .padding(.vertical, FLSpace.s2)
        .frame(minHeight: FLSize.controlHeightLg)
        .accessibilityElement(children: .ignore)
        .accessibilityLabel("\(item.title), \(problems.joined(separator: ", "))")
    }

    /// Breached or weak passwords are the urgent ones; reused and old ones read as plain notes.
    private var isSevere: Bool { row.breached != nil || row.weakBits != nil }

    private var problems: [String] {
        var out: [String] = []
        if let times = row.breached { out.append(times == 1 ? "In 1 known breach" : "In \(times) known breaches") }
        if row.weakBits != nil { out.append("Weak") }
        if row.reusedWith > 0 {
            out.append("Reused with \(row.reusedWith == 1 ? "1 other item" : "\(row.reusedWith) other items")")
        }
        if let days = row.oldDays {
            out.append(days >= 730 ? "Unchanged for \(days / 365) years" : "Unchanged for \(days / 30) months")
        }
        return out
    }
}

#if DEBUG
    /// Debug builds only: a breach service that is never reachable, for `-figlock-breach-offline`.
    private struct OfflineRangeService: BreachRangeFetching {
        func range(prefix: String) async throws -> String { throw PwnedRangeService.Unreachable() }
    }
#endif
