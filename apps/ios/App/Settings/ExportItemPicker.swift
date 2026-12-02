import Shared
import SwiftUI

/// Step one of Export (FIG-332, FIG-338), laid out like the Passwords app's export sheet: Close at the leading edge,
/// the title "Export" in the middle and Continue at the trailing edge (off until something is chosen), search under
/// the header with a short helper line, the items in letter sections each in a rounded tile (selection circle, letter
/// avatar, title and subtitle), the A-Z index on the edge, and one floating Select All button that turns into Deselect
/// All once everything shown is chosen.
struct ExportItemPicker: View {
    @Bindable var selection: ExportSelection
    let browser: VaultBrowser
    let onContinue: () -> Void

    @Environment(\.dismiss) private var dismiss

    var body: some View {
        let sections = selection.sections(in: browser)
        List {
            if sections.isEmpty {
                Text(selection.query.isEmpty ? "There are no items to export." : "No items match your search.")
                    .font(FLFont.ui(FLText.base, relativeTo: .callout))
                    .foregroundStyle(FLColor.textSecondary)
                    .listRowBackground(Color.clear)
            }
            ForEach(sections) { section in
                Section {
                    ForEach(section.items) { item in row(item) }
                } header: {
                    Text(section.letter).textCase(nil)
                }
                .flTileRows()
                .modifier(IndexLabel(letter: section.letter))
            }
            // Room so the floating button never covers the last row.
            Color.clear.frame(height: 56).listRowBackground(Color.clear).listRowSeparator(.hidden)
                .accessibilityHidden(true)
        }
        .flTileList()
        .modifier(SectionIndex())
        .safeAreaInset(edge: .top, spacing: 0) { searchHeader }
        .navigationTitle("Export")
        .navigationBarTitleDisplayMode(.inline)
        .navigationBarBackButtonHidden()
        .toolbar {
            ToolbarItem(placement: .topBarLeading) {
                Button {
                    dismiss()
                } label: {
                    Image(systemName: "xmark")
                }
                .accessibilityLabel("Close")
                .accessibilityIdentifier("export-close")
            }
            ToolbarItem(placement: .topBarTrailing) {
                Button("Continue", action: onContinue)
                    .fontWeight(.semibold)
                    .disabled(!selection.canContinue)
                    .accessibilityIdentifier("export-continue")
            }
        }
        .overlay(alignment: .bottomTrailing) { selectAllButton }
    }

    /// Search and the helper line sit directly under the header, so the list starts at the top.
    private var searchHeader: some View {
        VStack(alignment: .leading, spacing: FLSpace.s2) {
            HStack(spacing: FLSpace.s2) {
                Image(systemName: "magnifyingglass").foregroundStyle(FLColor.textTertiary)
                    .accessibilityHidden(true)
                TextField("Search", text: $selection.query)
                    .autocorrectionDisabled()
                    .textInputAutocapitalization(.never)
                    .submitLabel(.search)
                    .accessibilityIdentifier("export-search")
                if !selection.query.isEmpty {
                    Button {
                        selection.query = ""
                    } label: {
                        Image(systemName: "xmark.circle.fill").foregroundStyle(FLColor.textTertiary)
                    }
                    .accessibilityLabel("Clear search")
                }
            }
            .padding(.horizontal, FLSpace.s3)
            .frame(minHeight: 40)
            .background(FLColor.surface, in: Capsule())
            Text(helper)
                .font(FLFont.ui(FLText.base, relativeTo: .callout))
                .foregroundStyle(FLColor.textSecondary)
                .padding(.horizontal, FLSpace.s1)
                .accessibilityIdentifier("export-count")
        }
        .padding(.horizontal, FLSpace.s4)
        .padding(.bottom, FLSpace.s2)
        .background(FLColor.bg)
    }

    private var helper: String {
        let count = selection.count == 1 ? "1 item selected" : "\(selection.count) items selected"
        return "Choose what goes in the file. \(count)."
    }

    private var selectAllButton: some View {
        let all = selection.allSelected(in: browser)
        return Button {
            selection.toggleAll(in: browser)
        } label: {
            Text(all ? "Deselect All" : "Select All")
                .font(FLFont.ui(FLText.md, weight: FLWeight.semibold, relativeTo: .body))
                .foregroundStyle(FLColor.text)
                .padding(.horizontal, FLSpace.s4)
                .frame(minHeight: FLSize.controlHeightLg)
                .background(.regularMaterial, in: Capsule())
                .overlay(Capsule().stroke(FLColor.border))
                .shadow(color: .black.opacity(0.15), radius: 8, y: 2)
        }
        .buttonStyle(.plain)
        .disabled(browser.items.isEmpty)
        .padding(.trailing, FLSpace.s4)
        .padding(.bottom, FLSpace.s4)
        .accessibilityIdentifier("export-select-all")
    }

    private func row(_ item: VaultItem) -> some View {
        let chosen = selection.isSelected(item.id)
        return Button {
            selection.toggle(item.id)
        } label: {
            HStack(spacing: FLSpace.s3) {
                Image(systemName: chosen ? "checkmark.circle.fill" : "circle")
                    .font(.system(size: 22))
                    .foregroundStyle(chosen ? FLColor.primary : FLColor.textTertiary)
                    .accessibilityHidden(true)
                Text(ExportSelection.letter(for: item.title))
                    .font(FLFont.ui(FLText.md, weight: FLWeight.semibold, relativeTo: .body))
                    .foregroundStyle(FLColor.textSecondary)
                    .frame(width: 36, height: 36)
                    .background(FLColor.surfaceSunken, in: Circle())
                    .accessibilityHidden(true)
                VStack(alignment: .leading, spacing: 2) {
                    Text(item.title)
                        .font(FLFont.ui(FLText.md, weight: FLWeight.semibold, relativeTo: .body))
                        .foregroundStyle(FLColor.text)
                    Text(item.subtitle)
                        .font(FLFont.ui(FLText.base, relativeTo: .callout))
                        .foregroundStyle(FLColor.textSecondary)
                }
                .frame(maxWidth: .infinity, alignment: .leading)
            }
            .frame(minHeight: FLSize.controlHeightLg)
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .accessibilityElement(children: .ignore)
        .accessibilityLabel("\(item.title), \(item.subtitle)")
        .accessibilityValue(chosen ? "selected" : "not selected")
        .accessibilityAddTraits(chosen ? [.isButton, .isSelected] : .isButton)
        .accessibilityIdentifier("export-row-\(item.id)")
    }
}

/// The index on the right edge for fast jumping (iOS 26 and later; earlier systems have the sections without it).
private struct SectionIndex: ViewModifier {
    func body(content: Content) -> some View {
        if #available(iOS 26, *) {
            content.listSectionIndexVisibility(.visible)
        } else {
            content
        }
    }
}

private struct IndexLabel: ViewModifier {
    let letter: String

    func body(content: Content) -> some View {
        if #available(iOS 26, *) {
            content.sectionIndexLabel(letter)
        } else {
            content
        }
    }
}
