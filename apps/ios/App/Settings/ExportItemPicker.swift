import Shared
import SwiftUI

/// Step one of Export (FIG-332): choose which items go in the file. Items in sections by first letter with an index
/// on the edge, a selection circle on each row, search, Select All and Deselect All pinned at the bottom, and
/// Continue, which waits for at least one item.
struct ExportItemPicker: View {
    @Bindable var selection: ExportSelection
    let browser: VaultBrowser
    let onContinue: () -> Void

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
                    Text(section.letter)
                }
                .modifier(IndexLabel(letter: section.letter))
            }
        }
        .listStyle(.plain)
        .scrollContentBackground(.hidden)
        .background(FLColor.bg)
        .modifier(SectionIndex())
        .searchable(text: $selection.query, placement: .navigationBarDrawer(displayMode: .always), prompt: "Search")
        .autocorrectionDisabled()
        .textInputAutocapitalization(.never)
        .navigationTitle("Choose items")
        .navigationBarTitleDisplayMode(.inline)
        .safeAreaInset(edge: .bottom, spacing: 0) { bar }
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
                Image(systemName: item.kind.symbol)
                    .foregroundStyle(FLColor.textSecondary)
                    .frame(width: 32, height: 32)
                    .background(FLColor.surfaceSunken, in: RoundedRectangle(cornerRadius: FLRadius.md))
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

    private var bar: some View {
        VStack(spacing: FLSpace.s2) {
            Text(selection.count == 1 ? "1 item selected" : "\(selection.count) items selected")
                .font(FLFont.ui(FLText.base, relativeTo: .callout))
                .foregroundStyle(FLColor.textSecondary)
                .accessibilityIdentifier("export-count")
            HStack(spacing: FLSpace.s3) {
                Button("Select All") { selection.selectAll(in: browser) }
                    .accessibilityIdentifier("export-select-all")
                Spacer()
                Button("Deselect All") { selection.deselectAll(in: browser) }
                    .disabled(selection.count == 0)
                    .accessibilityIdentifier("export-deselect-all")
            }
            .font(FLFont.ui(FLText.md, weight: FLWeight.medium, relativeTo: .body))
            Button {
                onContinue()
            } label: {
                Text("Continue").frame(maxWidth: .infinity, minHeight: FLSize.controlHeightLg)
            }
            .buttonStyle(PrimaryActionStyle())
            .disabled(!selection.canContinue)
            .accessibilityIdentifier("export-continue")
        }
        .padding(.horizontal, FLSpace.s4)
        .padding(.vertical, FLSpace.s3)
        .background(.bar)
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
