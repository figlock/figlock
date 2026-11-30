import Shared
import SwiftUI

/// The last step of onboarding, shown only while FigLock is not yet a password provider (FIG-324): turn AutoFill on
/// in iOS Settings, or skip it and do it later from FigLock's Settings.
struct AutofillStepView: View {
    let model: OnboardingModel

    var body: some View {
        let autofill = model.autofill
        Screen(
            title: "Fill passwords automatically",
            subtitle:
                "Let FigLock fill your logins in Safari and other apps. Turn on FigLock under AutoFill & Passwords in iOS Settings."
        ) {
            if autofill.isEnabled == true {
                Notice(text: "AutoFill is on.", isError: false).accessibilityIdentifier("onboarding-autofill-on")
                Button("Open my vault") { model.lock.vaultDidChange() }
                    .buttonStyle(PrimaryActionStyle()).accessibilityIdentifier("onboarding-autofill-continue")
            } else {
                Button("Turn on AutoFill") { Task { await autofill.openSystemSettings() } }
                    .buttonStyle(PrimaryActionStyle()).accessibilityIdentifier("onboarding-autofill-open")
                Button("Not now") { model.lock.vaultDidChange() }
                    .buttonStyle(SecondaryActionStyle()).accessibilityIdentifier("onboarding-autofill-skip")
                Text("You can turn it on later in Settings.")
                    .font(FLFont.ui(FLText.sm, relativeTo: .footnote)).foregroundStyle(FLColor.textTertiary)
            }
        }
        .navigationBarBackButtonHidden()
    }
}
