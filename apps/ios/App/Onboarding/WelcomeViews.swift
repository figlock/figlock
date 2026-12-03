import Shared
import SwiftUI

// MARK: Welcome

/// Two ways in: make a vault, or open one that exists (FIG-342). Where an existing vault comes from is the next screen.
struct WelcomeView: View {
    let model: OnboardingModel

    var body: some View {
        GeometryReader { proxy in
            ScrollView {
                VStack(spacing: FLSpace.s4) {
                    Spacer(minLength: FLSpace.s8)
                    FigLockLogo(size: 88)
                    Text("Welcome to FigLock").font(FLFont.ui(FLText.xl3, weight: FLWeight.bold, relativeTo: .title1))
                        .foregroundStyle(FLColor.text).accessibilityAddTraits(.isHeader)
                    Text("Passwords, tokens and files. Only you can open them.")
                        .font(FLFont.ui(FLText.md)).foregroundStyle(FLColor.textSecondary)
                        .multilineTextAlignment(.center)
                    Spacer(minLength: FLSpace.s6)
                    VStack(spacing: FLSpace.s3) {
                        Button("Create a new vault") { model.path.append(.create) }
                            .buttonStyle(PrimaryActionStyle())
                        Button("Open an existing vault") { model.path.append(.existing) }
                            .buttonStyle(SecondaryActionStyle())
                    }
                }
                .padding(.horizontal, FLSpace.s4)
                .padding(.bottom, FLSpace.s4)
                .flFormColumn()
                .frame(minHeight: proxy.size.height)
            }
        }
        .background(FLColor.bg.ignoresSafeArea())
    }
}

// MARK: Open an existing vault

/// How an existing vault reaches this device: pairing with a device that has it (the large tile), or reading it from
/// Google Drive or an iCloud Drive folder (the two half tiles).
struct ExistingVaultView: View {
    let model: OnboardingModel

    var body: some View {
        Screen(
            title: "Open an existing vault",
            subtitle: "Choose how your vault gets to this \(DeviceNoun.current)."
        ) {
            VStack(spacing: FLSpace.s3) {
                SourceTile(
                    icon: "iphone.and.arrow.forward", title: "Join by pairing",
                    detail: "Scan or enter a code from a device that already has your vault.", large: true
                ) { model.path.append(.pairCode) }
                .accessibilityIdentifier("existing-pair")
                HStack(spacing: FLSpace.s3) {
                    SourceTile(icon: "cloud", title: "Google Drive", detail: "Open the vault saved there.") {
                        model.source = .drive
                        model.path.append(.drive)
                    }
                    .accessibilityIdentifier("existing-google-drive")
                    SourceTile(icon: "icloud", title: "iCloud Drive", detail: "Pick the folder it is saved in.") {
                        model.source = .icloud
                        model.path.append(.drive)
                    }
                    .accessibilityIdentifier("existing-icloud-drive")
                }
            }
        }
    }
}

private struct SourceTile: View {
    let icon: String
    let title: String
    let detail: String
    var large = false
    let action: () -> Void

    var body: some View {
        Button(action: action) {
            VStack(alignment: .leading, spacing: FLSpace.s2) {
                Image(systemName: icon).font(.system(size: large ? 30 : 24)).foregroundStyle(FLColor.primary)
                    .frame(width: large ? 56 : 48, height: large ? 56 : 48)
                    .background(FLColor.primarySubtle, in: RoundedRectangle(cornerRadius: FLRadius.sm))
                    .accessibilityHidden(true)
                if large { Spacer(minLength: FLSpace.s4) }
                Text(title).font(FLFont.ui(large ? FLText.lg : FLText.md, weight: FLWeight.semibold))
                    .foregroundStyle(FLColor.text).multilineTextAlignment(.leading)
                Text(detail).font(FLFont.ui(FLText.base, relativeTo: .callout))
                    .foregroundStyle(FLColor.textSecondary).multilineTextAlignment(.leading)
                    .fixedSize(horizontal: false, vertical: true)
                if !large { Spacer(minLength: 0) }
            }
            .padding(FLSpace.s4)
            .frame(maxWidth: .infinity, minHeight: large ? 190 : 150, alignment: .topLeading)
            .background(FLColor.surface, in: RoundedRectangle(cornerRadius: FLRadius.lg))
            .contentShape(RoundedRectangle(cornerRadius: FLRadius.lg))
        }
        .buttonStyle(.plain)
        .accessibilityElement(children: .combine)
    }
}
