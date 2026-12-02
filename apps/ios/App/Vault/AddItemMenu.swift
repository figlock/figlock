import Shared
import SwiftUI

/// The Add item sheet (FIG-330, FIG-337): a native bottom sheet in the pattern of the system's "New chat" sheets. A
/// centred title with a circular close button at the trailing edge, a card of the three types most people use with a
/// quiet "More" row at its end, and, once More is open, a second card of the developer types (API token, Env bundle,
/// SSH key) that slides in below it.
struct AddItemMenu: View {
    @Binding var expanded: Bool
    let onPick: (ItemKind) -> Void
    let onClose: () -> Void

    @Environment(\.horizontalSizeClass) private var sizeClass
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @AccessibilityFocusState private var focusedKind: ItemKind?

    var body: some View {
        VStack(spacing: 0) {
            header
            ScrollView {
                VStack(alignment: .leading, spacing: FLSpace.s4) {
                    card {
                        ForEach(ItemKind.common) { kind in
                            row(kind)
                            divider
                        }
                        moreRow
                    }
                    if expanded {
                        VStack(alignment: .leading, spacing: FLSpace.s2) {
                            Text("Developer")
                                .font(FLFont.ui(FLText.base, weight: FLWeight.medium, relativeTo: .caption1))
                                .foregroundStyle(FLColor.textTertiary)
                                .padding(.horizontal, FLSpace.s3)
                                .accessibilityAddTraits(.isHeader)
                            card {
                                ForEach(Array(ItemKind.developer.enumerated()), id: \.element) { index, kind in
                                    row(kind)
                                    if index < ItemKind.developer.count - 1 { divider }
                                }
                            }
                        }
                        .transition(reduceMotion ? .opacity : .move(edge: .top).combined(with: .opacity))
                    }
                    if sizeClass != .compact {
                        Text("Press Shift+Cmd+N to open this menu anytime.")
                            .font(FLFont.ui(FLText.base, relativeTo: .caption1))
                            .foregroundStyle(FLColor.textTertiary)
                            .padding(.horizontal, FLSpace.s3)
                            .accessibilityHidden(true)
                    }
                }
                .padding(.horizontal, FLSpace.s4)
                .padding(.bottom, FLSpace.s4)
            }
        }
        .frame(minWidth: sizeClass == .compact ? nil : 340)
        .background(FLColor.bg)
    }

    /// The title is centred on the sheet, not between the two sides, so the leading side holds a spacer as wide as
    /// the close button.
    private var header: some View {
        ZStack {
            Text("New secret")
                .font(FLFont.ui(FLText.lg, weight: FLWeight.semibold, relativeTo: .headline))
                .foregroundStyle(FLColor.text)
                .accessibilityAddTraits(.isHeader)
            HStack {
                Spacer()
                Button(action: onClose) {
                    Image(systemName: "xmark")
                        .font(.system(size: 14, weight: .bold))
                        .foregroundStyle(FLColor.textSecondary)
                        .frame(width: 32, height: 32)
                        .background(FLColor.surfaceSunken, in: Circle())
                }
                .buttonStyle(.plain)
                .accessibilityLabel("Close")
                .accessibilityIdentifier("add-menu-close")
                .flMinTouchTarget()
            }
        }
        .padding(.horizontal, FLSpace.s4)
        .padding(.top, FLSpace.s4)
        .padding(.bottom, FLSpace.s3)
    }

    private func card<Content: View>(@ViewBuilder _ content: () -> Content) -> some View {
        VStack(spacing: 0) { content() }
            .background(FLColor.surface, in: RoundedRectangle(cornerRadius: FLRadius.lg))
            .clipShape(RoundedRectangle(cornerRadius: FLRadius.lg))
    }

    private var divider: some View {
        Divider().padding(.leading, FLSpace.s3 + 36 + FLSpace.s3)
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
            withAnimation(reduceMotion ? nil : .smooth) { expanded.toggle() }
            // VoiceOver lands on the first revealed type.
            if expanded { focusedKind = ItemKind.developer.first }
        } label: {
            HStack(spacing: FLSpace.s3) {
                Image(systemName: "chevron.right")
                    .font(.system(size: 14, weight: .semibold))
                    .foregroundStyle(FLColor.textSecondary)
                    .rotationEffect(.degrees(expanded ? 90 : 0))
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

/// Presents the Add item sheet from a toolbar button with the system sheet: it slides up from the bottom, drags down
/// to dismiss, and on an iPad is the system's centred form sheet. It opens at the medium detent and grows to large when
/// More opens (or when the vault already holds a developer item, or at accessibility text sizes). The form for the
/// chosen type opens once the sheet has finished leaving, never while it is still on screen.
struct AddItemMenuPresentation: ViewModifier {
    @Binding var isPresented: Bool
    let hasDeveloperItems: Bool
    let onPick: (ItemKind) -> Void

    @Environment(\.dynamicTypeSize) private var typeSize
    @State private var expanded = false
    @State private var detent: PresentationDetent = .medium
    @State private var picked: ItemKind?

    private func openPicked() {
        guard let kind = picked else { return }
        picked = nil
        onPick(kind)
    }

    func body(content: Content) -> some View {
        content
            .sheet(isPresented: $isPresented, onDismiss: openPicked) {
                AddItemMenu(
                    expanded: $expanded,
                    onPick: { kind in
                        picked = kind
                        isPresented = false
                    },
                    onClose: { isPresented = false }
                )
                .presentationDetents([.medium, .large], selection: $detent)
                .presentationDragIndicator(.visible)
                .presentationSizing(.form)
            }
            .onChange(of: isPresented) {
                guard isPresented else { return }
                picked = nil
                expanded = hasDeveloperItems
                detent = (hasDeveloperItems || typeSize.isAccessibilitySize) ? .large : .medium
            }
            .onChange(of: expanded) { if expanded { detent = .large } }
    }
}
