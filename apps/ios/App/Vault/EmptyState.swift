import Shared
import SwiftUI

struct EmptyState: View {
    let isSearching: Bool
    let hasItems: Bool
    /// Starts an item of that kind. When the vault is empty it shows the three everyday types as cards (FIG-330).
    var onPick: ((ItemKind) -> Void)?

    @State private var showsMore = false

    var body: some View {
        if let onPick, !isSearching, !hasItems {
            starters(onPick)
        } else {
            message
        }
    }

    private func starters(_ onPick: @escaping (ItemKind) -> Void) -> some View {
        VStack(spacing: FLSpace.s3) {
            Text("Your vault is empty")
                .font(FLFont.ui(FLText.lg, weight: FLWeight.semibold, relativeTo: .headline))
                .foregroundStyle(FLColor.text)
                .accessibilityAddTraits(.isHeader)
            ForEach(ItemKind.common) { kind in
                Button {
                    onPick(kind)
                } label: {
                    VStack(spacing: FLSpace.s1) {
                        Image(systemName: kind.symbol).font(.system(size: 22))
                            .foregroundStyle(FLColor.textSecondary).accessibilityHidden(true)
                        Text(kind == .note ? "Note" : kind.menuTitle)
                            .font(FLFont.ui(FLText.md, weight: FLWeight.semibold, relativeTo: .body))
                            .foregroundStyle(FLColor.text)
                        Text(kind.emptyDescription)
                            .font(FLFont.ui(FLText.base, relativeTo: .callout))
                            .foregroundStyle(FLColor.textSecondary).multilineTextAlignment(.center)
                    }
                    .frame(maxWidth: .infinity, minHeight: FLSize.controlHeightLg)
                    .padding(FLSpace.s3)
                    .background(FLColor.surface, in: RoundedRectangle(cornerRadius: FLRadius.lg))
                }
                .buttonStyle(.plain)
                .accessibilityLabel(kind.menuTitle)
                .accessibilityHint(kind.emptyDescription)
            }
            Button {
                withAnimation { showsMore.toggle() }
            } label: {
                Label("More", systemImage: showsMore ? "chevron.down" : "chevron.right")
                    .font(FLFont.ui(FLText.base, weight: FLWeight.medium, relativeTo: .callout))
                    .frame(minHeight: FLSize.controlHeightMd)
            }
            .accessibilityValue(showsMore ? "expanded" : "collapsed")
            .accessibilityHint(
                showsMore ? "Double-tap to hide developer item types" : "Double-tap to show developer item types")
            if showsMore {
                Text("Developer").font(FLFont.ui(FLText.base, weight: FLWeight.medium, relativeTo: .caption1))
                    .foregroundStyle(FLColor.textTertiary).accessibilityAddTraits(.isHeader)
                ForEach(ItemKind.developer) { kind in
                    Button(kind.menuTitle) { onPick(kind) }
                        .frame(minHeight: FLSize.controlHeightMd)
                }
            }
        }
        .frame(maxWidth: .infinity)
        .padding(.vertical, FLSpace.s6)
    }

    private var message: some View {
        VStack(spacing: FLSpace.s2) {
            Image(systemName: isSearching ? "magnifyingglass" : "tray")
                .font(.system(size: 32))
                .foregroundStyle(FLColor.textTertiary)
                .accessibilityHidden(true)
            Text(title).font(FLFont.ui(FLText.lg, weight: FLWeight.semibold, relativeTo: .headline))
                .foregroundStyle(FLColor.text)
            Text(detail).font(FLFont.ui(FLText.base, relativeTo: .callout))
                .foregroundStyle(FLColor.textSecondary).multilineTextAlignment(.center)
        }
        .frame(maxWidth: .infinity)
        .padding(.vertical, FLSpace.s8)
        .accessibilityElement(children: .combine)
    }

    private var title: String { isSearching ? "No matches" : hasItems ? "Nothing of this type" : "Your vault is empty" }
    private var detail: String {
        isSearching
            ? "Try a different search."
            : hasItems ? "Choose All to see everything." : "Tap + to add one."
    }
}
