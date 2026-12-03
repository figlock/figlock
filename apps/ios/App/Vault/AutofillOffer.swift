import Shared
import SwiftUI

/// The one-time offer to turn on AutoFill, shown on the dashboard the first time it appears after onboarding (FIG-342),
/// whichever way the person got in (new vault, pairing, Google Drive, iCloud Drive). Onboarding leaves a flag; this
/// reads it, clears it before showing anything, and asks only if AutoFill is still off. After that the Settings row is
/// the only reminder.
struct AutofillOffer: ViewModifier {
    @Environment(\.settingsContext) private var context
    @State private var showing = false

    func body(content: Content) -> some View {
        content
            .task {
                guard let context, context.settings.autofillOfferPending else { return }
                try? context.settings.setAutofillOfferPending(false)
                await context.autofill.refresh()
                showing = context.autofill.needsSetup
            }
            .alert("Fill passwords automatically", isPresented: $showing) {
                Button("Turn on AutoFill") { Task { await context?.autofill.openSystemSettings() } }
                Button("Not now", role: .cancel) {}
            } message: {
                Text(
                    "Let FigLock fill your logins in Safari and other apps. Turn on FigLock under AutoFill & Passwords in iOS Settings. You can also do this later from Settings."
                )
            }
    }
}
