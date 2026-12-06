import Shared
import SwiftUI

/// The "FigLock is now <version>" card (FIG-348): shown once, at the top of the vault, on the first launch after an
/// update, and only when that version has release notes. "Got it" remembers the version, so it never returns.
struct WhatsNewCard: ViewModifier {
    @State private var notes: [String]?

    private static var running: String {
        Bundle.main.infoDictionary?["CFBundleShortVersionString"] as? String ?? ""
    }

    func body(content: Content) -> some View {
        content
            .safeAreaInset(edge: .top, spacing: 0) {
                if let notes {
                    card(notes)
                }
            }
            .task {
                let running = Self.running
                guard !running.isEmpty else { return }
                notes = WhatsNew().launch(running: running, notes: ReleaseNotes.notes(for: running))
            }
    }

    private func card(_ notes: [String]) -> some View {
        VStack(alignment: .leading, spacing: FLSpace.s2) {
            Text("FigLock is now \(Self.running)")
                .font(FLFont.ui(FLText.md, weight: FLWeight.semibold))
                .foregroundStyle(FLColor.text)
                .accessibilityAddTraits(.isHeader)
            Text("Here is what changed.")
                .font(FLFont.ui(FLRowText.subtitle, relativeTo: .subheadline))
                .foregroundStyle(FLColor.textSecondary)
            ForEach(notes, id: \.self) { note in
                Label(note, systemImage: "checkmark")
                    .font(FLFont.ui(FLRowText.subtitle, relativeTo: .subheadline))
                    .foregroundStyle(FLColor.text)
            }
            Button("Got it") {
                WhatsNew().dismiss(running: Self.running)
                withAnimation { self.notes = nil }
            }
            .buttonStyle(.borderedProminent)
            .tint(FLColor.primary)
            .accessibilityIdentifier("whats-new-dismiss")
        }
        .frame(maxWidth: .infinity, alignment: .leading)
        .padding(FLSpace.s4)
        .background(FLColor.surface)
        .overlay(alignment: .bottom) { Divider() }
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier("whats-new")
    }
}
