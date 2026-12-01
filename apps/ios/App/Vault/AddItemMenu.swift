import Shared
import SwiftUI

/// The Add item menu (FIG-330): Password, Secure note and Document up front, and one quiet "More" row that opens the
/// developer types (API token, Env bundle, SSH key) in place. It is a popover on a regular width and the same view in
/// a bottom sheet on the iPhone and in a compact iPad window.
struct AddItemMenu: View {
    @Binding var expanded: Bool
    let onPick: (ItemKind) -> Void
    let onClose: () -> Void

    @Environment(\.horizontalSizeClass) private var sizeClass
    @AccessibilityFocusState private var focusedKind: ItemKind?

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: FLSpace.s1) {
                if sizeClass == .compact { header }
                ForEach(ItemKind.common) { row($0) }
                moreRow
                if expanded {
                    Text("Developer")
                        .font(FLFont.ui(FLText.base, weight: FLWeight.medium, relativeTo: .caption1))
                        .foregroundStyle(FLColor.textTertiary)
                        .padding(.horizontal, FLSpace.s3).padding(.top, FLSpace.s2)
                        .accessibilityAddTraits(.isHeader)
                    ForEach(ItemKind.developer) { row($0) }
                }
                Text("Press Shift+Cmd+N to open this menu anytime.")
                    .font(FLFont.ui(FLText.base, relativeTo: .caption1))
                    .foregroundStyle(FLColor.textTertiary)
                    .padding(.horizontal, FLSpace.s3).padding(.top, FLSpace.s3)
                    .accessibilityHidden(true)
            }
            .padding(FLSpace.s2)
        }
        .frame(minWidth: sizeClass == .compact ? nil : 340)
        .background(FLColor.bg)
    }

    private var header: some View {
        HStack {
            Text("Add item")
                .font(FLFont.ui(FLText.lg, weight: FLWeight.semibold, relativeTo: .headline))
                .foregroundStyle(FLColor.text)
                .accessibilityAddTraits(.isHeader)
            Spacer()
            Button(action: onClose) {
                Image(systemName: "xmark.circle.fill").font(.system(size: 24))
                    .foregroundStyle(FLColor.textTertiary)
            }
            .accessibilityLabel("Close")
            .flMinTouchTarget()
        }
        .padding(.horizontal, FLSpace.s3)
    }

    private func row(_ kind: ItemKind) -> some View {
        Button {
            onPick(kind)
        } label: {
            HStack(spacing: FLSpace.s3) {
                Image(systemName: kind.symbol)
                    .font(.system(size: 18))
                    .foregroundStyle(FLColor.textSecondary)
                    .frame(width: 36, height: 36)
                    .background(FLColor.surfaceSunken, in: RoundedRectangle(cornerRadius: FLRadius.md))
                    .accessibilityHidden(true)
                VStack(alignment: .leading, spacing: 2) {
                    Text(kind.menuTitle)
                        .font(FLFont.ui(FLText.md, weight: FLWeight.semibold, relativeTo: .body))
                        .foregroundStyle(FLColor.text)
                    Text(kind.menuDescription)
                        .font(FLFont.ui(FLText.base, relativeTo: .callout))
                        .foregroundStyle(FLColor.textSecondary)
                }
                .frame(maxWidth: .infinity, alignment: .leading)
            }
            .padding(.horizontal, FLSpace.s3)
            .frame(minHeight: FLSize.controlHeightLg + FLSpace.s2)
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .accessibilityElement(children: .ignore)
        .accessibilityLabel(kind.menuTitle)
        .accessibilityHint(kind.menuDescription)
        .accessibilityAddTraits(.isButton)
        .accessibilityFocused($focusedKind, equals: kind)
    }

    private var moreRow: some View {
        Button {
            withAnimation { expanded.toggle() }
            // VoiceOver lands on the first revealed type.
            if expanded { focusedKind = ItemKind.developer.first }
        } label: {
            HStack(spacing: FLSpace.s3) {
                Image(systemName: expanded ? "chevron.down" : "chevron.right")
                    .font(.system(size: 14, weight: .semibold))
                    .foregroundStyle(FLColor.textSecondary)
                    .frame(width: 36)
                    .accessibilityHidden(true)
                Text("More")
                    .font(FLFont.ui(FLText.md, weight: FLWeight.medium, relativeTo: .body))
                    .foregroundStyle(FLColor.textSecondary)
                Spacer()
            }
            .padding(.horizontal, FLSpace.s3)
            .frame(minHeight: FLSize.controlHeightLg)
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .accessibilityElement(children: .ignore)
        .accessibilityIdentifier("add-menu-more")
        .accessibilityLabel("More")
        .accessibilityValue(expanded ? "expanded" : "collapsed")
        .accessibilityHint(
            expanded ? "Double-tap to hide developer item types" : "Double-tap to show developer item types"
        )
        .accessibilityAddTraits(.isButton)
    }
}

/// Presents the Add item menu from a toolbar button: a popover that becomes a medium sheet on a compact width, and a
/// large one when More is open (or when the vault already holds a developer item, or at accessibility text sizes).
struct AddItemMenuPresentation: ViewModifier {
    @Binding var isPresented: Bool
    let hasDeveloperItems: Bool
    let onPick: (ItemKind) -> Void

    @Environment(\.dynamicTypeSize) private var typeSize
    @State private var expanded = false
    @State private var detent: PresentationDetent = .medium

    func body(content: Content) -> some View {
        content
            .popover(isPresented: $isPresented) {
                AddItemMenu(expanded: $expanded, onPick: onPick, onClose: { isPresented = false })
                    .presentationCompactAdaptation(.sheet)
                    .presentationDetents([.medium, .large], selection: $detent)
                    .presentationDragIndicator(.visible)
            }
            .onChange(of: isPresented) {
                guard isPresented else { return }
                expanded = hasDeveloperItems
                detent = (hasDeveloperItems || typeSize.isAccessibilitySize) ? .large : .medium
            }
            .onChange(of: expanded) { if expanded { detent = .large } }
    }
}
