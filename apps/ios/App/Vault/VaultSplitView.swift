import Shared
import SwiftUI

/// The iPad layout (`design/prototypes/ipad`): sidebar, item list and detail. Everything the person has chosen is in
/// the window's `VaultNavigation`; this view only draws it.
struct VaultSplitView: View {
    let unlocked: UnlockedVault
    @Bindable var navigation: VaultNavigation
    let sync: SyncModel

    @State private var columns = NavigationSplitViewVisibility.automatic
    @State private var windowSize = CGSize(width: 1194, height: 834)
    @Environment(\.dynamicTypeSize) private var typeSize

    var body: some View {
        if let browser = unlocked.browser {
            NavigationSplitView(columnVisibility: $columns) {
                SidebarColumn(browser: browser, navigation: navigation, sync: sync)
                    .navigationSplitViewColumnWidth(
                        min: SplitLayout.sidebarMinWidth, ideal: 280, max: 340)
            } content: {
                ItemListColumn(
                    browser: browser, navigation: navigation, copier: unlocked.copier,
                    showsChips: columns != .all
                )
                .navigationSplitViewColumnWidth(min: SplitLayout.listMinWidth, ideal: 380, max: 460)
            } detail: {
                DetailColumn(browser: browser, navigation: navigation, copier: unlocked.copier)
            }
            // Landscape shares the width between the columns. Portrait keeps the detail at full width and lets the
            // sidebar slide over the list, so opening it by hand never squeezes the detail into a sliver (FIG-325).
            .modifier(SplitStyle(sharesWidth: Self.docked(windowSize, largeText: typeSize.isAccessibilitySize)))
            // Wide windows dock the sidebar; a tall one (11 inch portrait) starts with it hidden (ADR-0048), and so does
            // any window at an accessibility text size, where a docked sidebar is too narrow for its own labels
            // (FIG-319). A rotation, resize or text size change applies the same rule; opening the sidebar by hand
            // holds until the next change.
            .onGeometryChange(for: CGSize.self) {
                $0.size
            } action: { size in
                windowSize = size
                let docked = Self.docked(size, largeText: typeSize.isAccessibilitySize)
                // The next turn of the run loop: the split view ignores a change made before its first layout.
                Task { @MainActor in columns = Self.visibility(docked: docked) }
            }
            // Without a docked sidebar (portrait) opening an item gives the detail the whole window; the toolbar's
            // sidebar button brings the list back (FIG-339). A docked window keeps its columns.
            .onChange(of: navigation.selectedItemId) { _, id in
                guard id != nil, !Self.docked(windowSize, largeText: typeSize.isAccessibilitySize) else { return }
                withAnimation { columns = .detailOnly }
            }
            .onChange(of: typeSize.isAccessibilitySize) { _, large in
                columns = Self.visibility(docked: Self.docked(windowSize, largeText: large))
            }
            .sheet(isPresented: $navigation.showsSettings) {
                NavigationStack {
                    SettingsTab(browser: browser, copier: unlocked.copier)
                        .toolbar {
                            ToolbarItem(placement: .confirmationAction) {
                                Button("Done") { navigation.showsSettings = false }
                            }
                        }
                }
                .presentationSizing(.page)
            }
        } else {
            ProgressView().frame(maxWidth: .infinity, maxHeight: .infinity).background(FLColor.bg)
        }
    }
}

/// The column style for the window: balanced while there is room for three columns, otherwise the detail stays put and
/// the other columns overlay it.
private struct SplitStyle: ViewModifier {
    let sharesWidth: Bool

    func body(content: Content) -> some View {
        if sharesWidth {
            content.navigationSplitViewStyle(.balanced)
        } else {
            content.navigationSplitViewStyle(.prominentDetail)
        }
    }
}

extension VaultSplitView {
    fileprivate static func docked(_ size: CGSize, largeText: Bool) -> Bool {
        SplitLayout.dockedSidebar(width: size.width, height: size.height, largeText: largeText)
    }

    fileprivate static func visibility(docked: Bool) -> NavigationSplitViewVisibility {
        docked ? .all : .doubleColumn
    }
}

// MARK: Sidebar

private struct SidebarColumn: View {
    let browser: VaultBrowser
    @Bindable var navigation: VaultNavigation
    let sync: SyncModel

    private var selection: Binding<VaultScope?> {
        Binding(get: { navigation.scope }, set: { if let scope = $0 { navigation.scope = scope } })
    }

    var body: some View {
        List(selection: selection) {
            row("All", symbol: "square.stack.3d.up", scope: .all, count: browser.count(in: .all))
            Section("Kinds") {
                // Passwords, Notes and Other: the developer types and documents live under Other (FIG-330).
                ForEach(Array(VaultScope.chips.dropFirst()), id: \.title) { chip in
                    let count = browser.count(in: chip.scope)
                    if count > 0 || navigation.scope == chip.scope {
                        row(chip.title, symbol: chip.scope.symbol, scope: chip.scope, count: count)
                    }
                }
            }
            if !browser.tagCounts.isEmpty || navigation.scope.isTag {
                Section("Tags") {
                    ForEach(browser.tagCounts, id: \.tag) { entry in
                        row(entry.tag, symbol: "tag", scope: .tag(entry.tag), count: entry.count)
                    }
                }
            }
            Section("Vault") {
                row("Recently deleted", symbol: "trash", scope: .deleted, count: browser.count(in: .deleted))
            }
        }
        .listStyle(.sidebar)
        .scrollContentBackground(.hidden)
        .background(FLColor.bg)
        .navigationTitle("FigLock")
        .safeAreaInset(edge: .bottom, spacing: 0) {
            VStack(alignment: .leading, spacing: FLSpace.s2) {
                SyncStatusText(sync: sync)
                Button {
                    navigation.showsSettings = true
                } label: {
                    Label("Settings", systemImage: "gearshape")
                        .font(FLFont.ui(FLText.md))
                        .frame(maxWidth: .infinity, minHeight: FLSize.controlHeightLg, alignment: .leading)
                        .contentShape(Rectangle())
                }
                .buttonStyle(.plain)
                .foregroundStyle(FLColor.text)
                .accessibilityIdentifier("sidebar-settings")
            }
            .padding(.horizontal, FLSpace.s4)
            .padding(.vertical, FLSpace.s2)
            .background(FLColor.bg)
        }
    }

    private func row(_ title: String, symbol: String, scope: VaultScope, count: Int) -> some View {
        HStack {
            Label(title, systemImage: symbol)
                .font(FLFont.ui(FLText.md))
            Spacer(minLength: FLSpace.s2)
            Text("\(count)")
                .font(FLFont.ui(FLText.base, relativeTo: .callout))
                .foregroundStyle(FLColor.textSecondary)
                .monospacedDigit()
        }
        .tag(scope)
        .accessibilityElement(children: .combine)
        .accessibilityLabel("\(title), \(count)")
    }
}

extension VaultScope {
    /// The sidebar icon of a kind filter.
    fileprivate var symbol: String {
        switch self {
        case .kind(let kind): kind.symbol
        case .otherKinds: "square.grid.2x2"
        default: "square.stack.3d.up"
        }
    }

    fileprivate var isTag: Bool {
        if case .tag = self { return true }
        return false
    }
}

// MARK: Item list

private struct ItemListColumn: View {
    let browser: VaultBrowser
    @Bindable var navigation: VaultNavigation
    let copier: ClipboardCopier
    /// With the sidebar hidden (11 inch portrait) the kinds are one tap away in the list.
    let showsChips: Bool

    @Environment(VaultEditor.self) private var editor: VaultEditor?
    @FocusState private var searchFocused: Bool

    var body: some View {
        Group {
            if navigation.scope == .deleted {
                DeletedItemsView(browser: browser)
            } else {
                list
            }
        }
        .navigationTitle(navigation.scope.title)
        .navigationBarTitleDisplayMode(.large)
    }

    private var list: some View {
        let rows = browser.rows(query: navigation.query, scope: navigation.scope)
        return List(selection: $navigation.selectedItemId) {
            if showsChips && !browser.items.isEmpty {
                FilterRail(chips: chips, selection: $navigation.scope)
                    .listRowInsets(EdgeInsets())
                    .listRowBackground(Color.clear)
                    .listRowSeparator(.hidden)
            }
            if rows.isEmpty {
                EmptyState(
                    isSearching: navigation.isSearching, hasItems: !browser.items.isEmpty,
                    onPick: editor == nil ? nil : { navigation.creatingKind = $0 }
                )
                .listRowBackground(Color.clear)
                .listRowSeparator(.hidden)
            } else {
                Text(rows.count == 1 ? "1 item" : "\(rows.count) items")
                    .font(FLFont.ui(FLText.base, relativeTo: .callout))
                    .foregroundStyle(FLColor.textSecondary)
                    .listRowBackground(Color.clear)
                    .listRowSeparator(.hidden)
            }
            ForEach(rows) { item in
                let selected = navigation.selectedItemId == item.id
                ItemRow(item: item, isSelected: selected)
                    .tag(item.id)
                    .id(item.id)
                    .listRowSeparator(.hidden)
                    .listRowInsets(EdgeInsets(top: 2, leading: FLSpace.s3, bottom: 2, trailing: FLSpace.s3))
                    .listRowBackground(
                        RoundedRectangle(cornerRadius: FLRadius.lg).fill(selected ? FLColor.primary : FLColor.surface)
                    )
                    .hoverEffect(.highlight)
                    .contextMenu {
                        RowContextMenu(item: item, browser: browser, navigation: navigation, copier: copier)
                    }
            }
        }
        .listStyle(.plain)
        .scrollContentBackground(.hidden)
        .background(FLColor.bg)
        .scrollPosition(id: $navigation.scrollAnchor, anchor: .top)
        .searchable(text: $navigation.query, placement: .navigationBarDrawer(displayMode: .always), prompt: "Search")
        .searchFocused($searchFocused)
        // Cmd+F: the search field takes the keyboard.
        .onChange(of: navigation.searchRequest) {
            // The next turn of the run loop: a key press that arrives while a control holds focus loses it otherwise.
            Task { @MainActor in searchFocused = true }
        }
        .autocorrectionDisabled()
        .textInputAutocapitalization(.never)
        .modifier(ItemManagementToolbar(browser: browser, copier: copier, listsDeleted: false))
    }

    /// All, Passwords, Notes, Other.
    private var chips: [(title: String, scope: VaultScope)] { VaultScope.chips }
}

// MARK: Detail

private struct DetailColumn: View {
    let browser: VaultBrowser
    let navigation: VaultNavigation
    let copier: ClipboardCopier

    var body: some View {
        if let id = navigation.selectedItemId {
            if browser.item(id: id) != nil {
                ItemDetailHost(id: id, browser: browser, copier: copier)
                    // A new item is a new screen: a shown secret must not carry over to the next one.
                    .id(id)
            } else {
                NoItem(title: "No longer available", detail: "This item was deleted or changed on another device.")
            }
        } else {
            NoItem(title: "No item selected", detail: "Choose an item to see its details.")
        }
    }
}

/// The detail column with nothing to show. It carries no item data.
private struct NoItem: View {
    let title: String
    let detail: String

    var body: some View {
        VStack(spacing: FLSpace.s2) {
            Image(systemName: "lock")
                .font(.system(size: 40))
                .foregroundStyle(FLColor.textTertiary)
                .accessibilityHidden(true)
            Text(title).font(FLFont.ui(FLText.lg, weight: FLWeight.semibold, relativeTo: .headline))
                .foregroundStyle(FLColor.text)
            Text(detail).font(FLFont.ui(FLText.base, relativeTo: .callout))
                .foregroundStyle(FLColor.textSecondary).multilineTextAlignment(.center)
        }
        .padding(FLSpace.s6)
        .frame(maxWidth: .infinity, maxHeight: .infinity)
        .background(FLColor.bg)
        .accessibilityElement(children: .combine)
    }
}
