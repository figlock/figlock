import Shared
import SwiftUI

/// Optional, right after the Emergency Kit (FIG-315): make a Recovery Key now, or skip it and turn it on later in
/// Settings. Skipping carries no warning and no later nag.
struct RecoveryKeyStepView: View {
    @Bindable var model: OnboardingModel

    var body: some View {
        Screen(
            title: "Set up a Recovery Key", step: "Step 5 of 5",
            subtitle: "A way back in if you lose both your password and your Secret Key. You can skip this."
        ) {
            switch model.recoveryStage {
            case .choose: choose
            case .show: show
            case .confirm: confirm
            }
        }
        .onChange(of: model.recoveryVerification) { _, _ in model.clearError() }
    }

    @ViewBuilder private var choose: some View {
        ErrorNotice(model: model)
        Busy(label: "Creating vault", busy: model.busy)
        Button("Create Recovery Key") { model.beginRecoveryKey() }
            .buttonStyle(PrimaryActionStyle()).disabled(model.busy)
        Button("Skip for now") { Task { await model.finishCreation(withRecoveryKey: false) } }
            .buttonStyle(SecondaryActionStyle()).disabled(model.busy)
        Text("You can turn it on later in Settings.")
            .font(FLFont.ui(FLText.sm, relativeTo: .footnote)).foregroundStyle(FLColor.textTertiary)
    }

    @ViewBuilder private var show: some View {
        Notice(
            text: "Shown once. Store it offline, not in this vault. Anyone with it can open your vault.", isError: false
        )
        // The code is a secret: while the screen is recorded or mirrored it is not drawn and the buttons stay off.
        if let reason = ScreenExposureMonitor.shared.exposure.reason {
            Notice(text: reason, isError: false).accessibilityIdentifier("secret-hidden-reason")
        } else {
            Text(model.recoveryCode)
                .font(FLFont.mono(FLText.base, weight: FLWeight.medium)).foregroundStyle(FLColor.text)
                .textSelection(.disabled)
                .frame(maxWidth: .infinity, alignment: .leading).padding(FLSpace.s3)
                .background(FLColor.surfaceSunken, in: RoundedRectangle(cornerRadius: FLRadius.sm))
                .accessibilityLabel("Recovery Key")
        }
        if let url = model.recoveryKitURL {
            KitShareButton(
                url: url, onOpen: { model.recoveryKitOpened = true },
                label: { Label("Save the Recovery Key page", systemImage: "square.and.arrow.up") }
            )
            .buttonStyle(PrimaryActionStyle())
            .disabled(ScreenExposureMonitor.shared.exposure.isExposed)
        }
        Button("I saved it, continue") { model.recoveryStage = .confirm }
            .buttonStyle(SecondaryActionStyle())
            .disabled(
                ScreenExposureMonitor.shared.exposure.isExposed
                    || (model.recoveryKitURL != nil && !model.recoveryKitOpened))
        Button("Skip for now") { Task { await model.finishCreation(withRecoveryKey: false) } }
            .buttonStyle(SecondaryActionStyle()).disabled(model.busy)
    }

    @ViewBuilder private var confirm: some View {
        LabeledField(label: "Last two groups of the Recovery Key") {
            TextField("XXXX-XXXX", text: $model.recoveryVerification)
                .textInputAutocapitalization(.characters).autocorrectionDisabled()
                .font(FLFont.mono(FLText.md))
        }
        ErrorNotice(model: model)
        Busy(label: "Creating vault", busy: model.busy)
        Button("Create vault") { Task { await model.finishCreation(withRecoveryKey: true) } }
            .buttonStyle(PrimaryActionStyle()).disabled(model.recoveryVerification.count < 8 || model.busy)
        Button("Show the code again") { model.recoveryStage = .show }
            .buttonStyle(SecondaryActionStyle()).disabled(model.busy)
        Button("Skip for now") { Task { await model.finishCreation(withRecoveryKey: false) } }
            .buttonStyle(SecondaryActionStyle()).disabled(model.busy)
    }
}
