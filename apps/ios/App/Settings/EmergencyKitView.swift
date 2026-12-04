import Shared
import SwiftUI

/// the Secret Key (`design/prototypes/ios`, "secret-key"). Showing the key and saving the kit
/// both need Face ID or the passcode; the key hides itself after 10 seconds.
struct EmergencyKitView: View {
    let context: SettingsContext

    @State private var reveal: SecretKeyReveal
    @State private var failed = false
    @Environment(\.scenePhase) private var scenePhase
    private var screens: ScreenExposureMonitor { .shared }

    init(context: SettingsContext) {
        self.context = context
        _reveal = State(initialValue: SecretKeyReveal(service: context.service, visibility: .shared))
    }

    var body: some View {
        List {
            if let reason = reveal.blockedReason {
                Notice(text: reason, isError: false)
                    .listRowBackground(Color.clear)
                    .accessibilityIdentifier("secret-hidden-reason")
            }
            Section {
                if reveal.isKept {
                    keyRow
                } else {
                    Label(
                        "This \(DeviceNoun.current) does not keep your Secret Key. Find it in your downloaded copy, or on another device that keeps it.",
                        systemImage: "info.circle"
                    )
                    .font(FLFont.ui(FLText.base, relativeTo: .callout))
                    .foregroundStyle(FLColor.textSecondary)
                }
            } header: {
                Text("Needed, with your password, to add a device.").textCase(nil)
            } footer: {
                if reveal.isKept {
                    Text("Required to set up this vault on a new device.")
                }
            }
            .flTileRows()

            if reveal.isKept {
                Section {
                    if let url = reveal.kitFile {
                        KitShareButton(url: url) {
                            Label("Download Secret Key", systemImage: "square.and.arrow.up")
                                .frame(maxWidth: .infinity, minHeight: FLSize.controlHeightLg)
                        }
                        .buttonStyle(PrimaryActionStyle())
                        Button("Done") { reveal.cleanUp() }
                            .buttonStyle(PlainActionStyle())
                    } else {
                        Button {
                            Task { failed = await reveal.prepareKit(storage: context.storageLabel) == nil }
                        } label: {
                            Label("Download a new copy", systemImage: "doc.badge.arrow.up")
                                .frame(maxWidth: .infinity, minHeight: FLSize.controlHeightLg)
                        }
                        .buttonStyle(SecondaryActionStyle())
                        .disabled(reveal.blockedReason != nil)
                    }
                } header: {
                    Text("Download")
                } footer: {
                    Text("This document contains your Secret Key and onboarding steps.")
                }
                .listRowBackground(Color.clear)
                .listRowInsets(EdgeInsets())
            }
            if failed {
                Notice(text: "The Secret Key could not be downloaded. Try again.", isError: true)
                    .listRowBackground(Color.clear)
            }
        }
        .listStyle(.insetGrouped)
        .scrollContentBackground(.hidden)
        .background(FLColor.bg)
        .navigationTitle("Secret Key")
        .navigationBarTitleDisplayMode(.inline)
        .onChange(of: scenePhase) { _, phase in
            if phase != .active { reveal.cleanUpForScenePhase(isBackground: phase == .background) }
        }
        .onDisappear { reveal.cleanUp() }
        // The Secret Key view is blocked while the screen is shared: the key and the kit go, with the reason.
        .onChange(of: screens.exposure) { reveal.exposureChanged() }
        .onAppear { reveal.exposureChanged() }
    }

    private var keyRow: some View {
        HStack {
            if let key = reveal.shown {
                Text(key)
                    .font(FLFont.mono(FLText.base))
                    .foregroundStyle(FLColor.text)
                    .textSelection(.disabled)
                    .fixedSize(horizontal: false, vertical: true)
            } else {
                Text(
                    "FL1-\u{2022}\u{2022}\u{2022}\u{2022}-\u{2022}\u{2022}\u{2022}\u{2022}-\u{2022}\u{2022}\u{2022}\u{2022}"
                )
                .font(FLFont.mono(FLText.base))
                .foregroundStyle(FLColor.textSecondary)
                .accessibilityLabel("Secret Key hidden")
            }
            Spacer(minLength: FLSpace.s2)
            Button(reveal.shown == nil ? "Show" : "Hide") {
                if reveal.shown == nil {
                    Task { await reveal.show() }
                } else {
                    reveal.hide()
                }
            }
            .buttonStyle(.borderless)
            .foregroundStyle(FLColor.textLink)
            .flMinTouchTarget()
            .disabled(reveal.blockedReason != nil)
        }
        .frame(minHeight: FLSize.controlHeightLg)
    }
}
