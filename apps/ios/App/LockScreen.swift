import Shared
import SwiftUI

/// The unlock screen (`design/prototypes/ios`, "unlock"): Face ID first, the password as the fallback.
struct LockScreen: View {
    let lock: AppLock
    let environment: AppEnvironment

    @State private var password = ""
    @State private var secretKey = ""
    @State private var showPassword = false
    @State private var revealPassword = false
    @State private var working = false
    @State private var forgot = false
    /// True until this window has asked for Face ID since it came to the front from the background. The system's own
    /// prompt moves the scene to inactive and back, which must not ask again after a cancel (FIG-341).
    @State private var promptDue = true
    @FocusState private var focus: Field?
    @Environment(\.scenePhase) private var scenePhase

    private enum Field { case password, secretKey }

    /// A text field is 50 pt tall, as the system's sign-in fields are.
    private static let fieldHeight: CGFloat = 50

    private var quick: QuickUnlock.Status { lock.quickUnlockStatus }
    private var faceIDReady: Bool { quick == .ready }
    private var needsSecretKey: Bool { lock.needsSecretKeyTyped() }
    private var pausedUntil: Date? { lock.passwordPausedUntil }
    private var showPasswordFields: Bool { showPassword || !faceIDReady || pausedUntil != nil }

    var body: some View {
        GeometryReader { proxy in
            ScrollView {
                Group {
                    if showPasswordFields { passwordLayout } else { restingLayout }
                }
                .padding(.horizontal, FLSpace.s4)
                .padding(.bottom, FLSpace.s4)
                .flFormColumn()
                .frame(minHeight: proxy.size.height)
            }
        }
        .scrollDismissesKeyboard(.interactively)
        .background(FLColor.bg.ignoresSafeArea())
        .sheet(isPresented: $forgot) { ForgotPasswordView(environment: environment) }
        // Quick unlock is offered by itself whenever this window comes to the front locked: at launch, after the
        // auto-lock and after a manual lock, as the system apps do. A cancel or a miss leaves the person here with
        // the button and Use password; nothing asks again until the app has been away and comes back.
        // Only the window in front asks; another window of the app waits and opens when the lock does.
        .onChange(of: scenePhase, initial: true) { _, phase in
            switch phase {
            case .background: promptDue = true
            case .active where promptDue:
                promptDue = false
                if faceIDReady { Task { await faceID() } }
            default: break
            }
        }
    }

    /// The screen as it first shows, with Face ID ready: the logo and name in the middle as on the welcome screen, the
    /// actions at the foot. Tapping Use password swaps it for `passwordLayout`.
    private var restingLayout: some View {
        VStack(spacing: FLSpace.s4) {
            Spacer(minLength: FLSpace.s8)
            FigLockLogo(size: 88)
            Text("Welcome back").font(FLFont.ui(FLText.xl3, weight: FLWeight.bold, relativeTo: .title1))
                .foregroundStyle(FLColor.text).accessibilityAddTraits(.isHeader)
            Text("Unlock your vault to continue.")
                .font(FLFont.ui(FLText.md)).foregroundStyle(FLColor.textSecondary)
                .multilineTextAlignment(.center)
            if let message { Notice(text: message.text, isError: message.isError) }
            if working { scanning }
            Spacer(minLength: FLSpace.s6)
            actions
        }
    }

    /// The password form, with the brand at the top left (unlock B).
    private var passwordLayout: some View {
        VStack(alignment: .leading, spacing: FLSpace.s4) {
            brand
            VStack(alignment: .leading, spacing: FLSpace.s2) {
                Text("Enter your password")
                    .font(FLFont.ui(FLText.xl3, weight: FLWeight.bold, relativeTo: .title1))
                    .foregroundStyle(FLColor.text).accessibilityAddTraits(.isHeader)
                Text("Unlocking your vault.")
                    .font(FLFont.ui(FLText.md)).foregroundStyle(FLColor.textSecondary)
            }
            .padding(.top, FLSpace.s4)
            if let message { Notice(text: message.text, isError: message.isError) }
            passwordFields
            Spacer(minLength: FLSpace.s6)
            actions
        }
        .padding(.top, FLSpace.s6)
    }

    /// The logo and name at the top left (`design/prototypes/first-run-unlock`, unlock B).
    private var brand: some View {
        HStack(spacing: FLSpace.s2) {
            FigLockLogo(size: 32)
            Text("FigLock").font(FLFont.ui(FLText.lg, weight: FLWeight.bold, relativeTo: .headline))
                .foregroundStyle(FLColor.text)
        }
        .accessibilityElement(children: .combine)
    }

    /// Shown while the Face ID prompt is up.
    private var scanning: some View {
        HStack(spacing: FLSpace.s2) {
            Image(systemName: Biometry.current.symbol).foregroundStyle(FLColor.primary).accessibilityHidden(true)
            Text("Scanning for \(Biometry.current.name)").font(FLFont.ui(FLText.base, relativeTo: .callout))
                .foregroundStyle(FLColor.textSecondary)
            Spacer(minLength: 0)
        }
        .padding(FLSpace.s3)
        .background(Color(uiColor: .tertiarySystemFill), in: RoundedRectangle(cornerRadius: FLRadius.sm))
        .accessibilityElement(children: .combine)
    }

    /// The actions sit at the foot, in thumb reach: the main one, the other way in, and the way out.
    private var actions: some View {
        VStack(spacing: FLSpace.s3) {
            if showPasswordFields {
                Button("Unlock") { Task { await unlock() } }
                    .buttonStyle(PrimaryActionStyle())
                    .disabled(working || password.isEmpty || pausedUntil != nil)
                if faceIDReady && pausedUntil == nil {
                    Button("Use \(Biometry.current.name) instead") {
                        showPassword = false
                        focus = nil
                        Task { await faceID() }
                    }
                    .buttonStyle(PlainActionStyle())
                }
            } else {
                if faceIDReady { faceIDButton }
                Button("Use password") {
                    showPassword = true
                    focus = .password
                }
                .buttonStyle(SecondaryActionStyle())
            }
            Button("Forgot password?") { forgot = true }
                .buttonStyle(PlainActionStyle())
        }
    }

    private var faceIDButton: some View {
        Button {
            Task { await faceID() }
        } label: {
            Label(
                faceIDFailed ? "Try \(Biometry.current.name) again" : "Unlock with \(Biometry.current.name)",
                systemImage: Biometry.current.symbol)
        }
        .buttonStyle(PrimaryActionStyle())
        .disabled(working)
    }

    private var faceIDFailed: Bool {
        if case .faceIDNotRecognised = lock.lastOutcome { return true }
        return false
    }

    private var passwordFields: some View {
        VStack(spacing: FLSpace.s4) {
            if needsSecretKey {
                VStack(alignment: .leading, spacing: FLSpace.s1) {
                    KeyInputField("Secret Key (FL1-...)", text: $secretKey)
                        .font(FLFont.mono(FLText.md))
                        .focused($focus, equals: .secretKey)
                        .padding(.horizontal, FLSpace.s3)
                        .frame(minHeight: Self.fieldHeight)
                        .background(
                            Color(uiColor: .tertiarySystemFill),
                            in: RoundedRectangle(cornerRadius: FLRadius.md))
                }
            }
            VStack(alignment: .leading, spacing: FLSpace.s1) {
                HStack {
                    Group {
                        if revealPassword {
                            TextField("Password", text: $password)
                        } else {
                            SecureField("Password", text: $password)
                        }
                    }
                    .textContentType(.password)
                    .textInputAutocapitalization(.never)
                    .autocorrectionDisabled()
                    .focused($focus, equals: .password)
                    .submitLabel(.go)
                    .onSubmit { Task { await unlock() } }
                    Button {
                        revealPassword.toggle()
                    } label: {
                        Image(systemName: revealPassword ? "eye.slash" : "eye").foregroundStyle(FLColor.textSecondary)
                    }
                    .flMinTouchTarget()
                    .accessibilityLabel(revealPassword ? "Hide password" : "Show password")
                }
                .padding(.horizontal, FLSpace.s3)
                .frame(minHeight: Self.fieldHeight)
                .background(Color(uiColor: .tertiarySystemFill), in: RoundedRectangle(cornerRadius: FLRadius.md))
            }
        }
    }

    // MARK: Messages

    private struct Message {
        let text: String
        let isError: Bool
    }

    private var message: Message? {
        if let until = pausedUntil {
            return Message(
                text: "Too many tries. Try again at "
                    + until.roundedUpToMinute.formatted(date: .omitted, time: .shortened)
                    + (faceIDReady ? ", or use \(Biometry.current.name)." : "."),
                isError: true)
        }
        switch lock.lastOutcome {
        case .wrongCredentials(let left):
            let tries = left.map { " \($0) \($0 == 1 ? "try" : "tries") left." } ?? ""
            return Message(text: "That password isn't right." + tries, isError: true)
        case .secretKeyNeeded:
            return Message(text: "Enter your Secret Key to continue.", isError: true)
        case .faceIDNotRecognised(let left):
            return Message(
                text: "\(Biometry.current.name) did not work. \(left) \(left == 1 ? "try" : "tries") left.",
                isError: true)
        case .passwordNeeded(let reason):
            return Message(text: Self.reasonText(reason), isError: false)
        case .notSetUp:
            return Message(text: "This \(DeviceNoun.current) is not set up for this vault.", isError: true)
        case .failed:
            return Message(text: "Could not unlock. Try again.", isError: true)
        default:
            if case .needsPassword(let reason) = quick { return Message(text: Self.reasonText(reason), isError: false) }
            return nil
        }
    }

    private static func reasonText(_ reason: QuickUnlockPolicy.Reason) -> String {
        switch reason {
        case .tooManyFailures: "\(Biometry.current.name) failed too often. Enter your password."
        case .biometricsChanged: "\(Biometry.current.name) changed. Enter your password."
        case .lockedByUser: "Enter your password to unlock."
        case .passwordChanged: "Your password changed on another device. Enter your new password."
        }
    }

    // MARK: Actions

    private func faceID() async {
        working = true
        defer { working = false }
        let outcome = await lock.unlockWithFaceID()
        if case .passwordNeeded = outcome { showPassword = true }
    }

    private func unlock() async {
        working = true
        defer { working = false }
        let outcome = await lock.unlock(password: password, secretKey: needsSecretKey ? secretKey : nil)
        if outcome == .unlocked {
            password = ""
            secretKey = ""
        } else {
            // A rejected password never stays in the field (FIG-216), including the attempt that starts the pause
            // (FIG-220). A Secret Key typed beside it is kept: it is long to retype and the message already tells
            // the person which part to check.
            switch outcome {
            case .wrongCredentials, .paused: password = ""
            default: break
            }
            focus = outcome == .secretKeyNeeded ? .secretKey : .password
        }
    }
}

// MARK: Pieces

struct Notice: View {
    let text: String
    let isError: Bool

    var body: some View {
        HStack(alignment: .top, spacing: FLSpace.s3) {
            Image(systemName: isError ? "exclamationmark.triangle.fill" : "info.circle.fill")
                .foregroundStyle(isError ? FLColor.danger : FLColor.primary)
                .accessibilityHidden(true)
            Text(text).font(FLFont.ui(FLText.base, relativeTo: .callout)).foregroundStyle(FLColor.text)
            Spacer(minLength: 0)
        }
        .padding(FLSpace.s3)
        .background(
            isError ? FLColor.dangerSubtle : FLColor.primarySubtle, in: RoundedRectangle(cornerRadius: FLRadius.sm)
        )
        .accessibilityElement(children: .combine)
    }
}

extension View {
    /// Takes a banner away on its own, a few seconds after it appeared (FIG-413).
    func expiringNotice(_ text: Binding<String?>) -> some View {
        task(id: text.wrappedValue) {
            guard text.wrappedValue != nil, (try? await Task.sleep(for: .seconds(6))) != nil else { return }
            text.wrappedValue = nil
        }
    }
}

/// Dimmed look shared by the action styles. A `ButtonStyle` cannot read the environment in `makeBody`, so the
/// label is wrapped in a view that reads `\.isEnabled`.
extension EnvironmentValues {
    /// True while the button's own action runs. The button stays at full colour (it is working, not unavailable)
    /// though it takes no taps; `BusyButton` sets it.
    @Entry var actionBusy = false
}

private struct ActionBody<Background: View>: View {
    @Environment(\.isEnabled) private var isEnabled
    @Environment(\.actionBusy) private var busy
    let configuration: ButtonStyle.Configuration
    let foreground: Color
    let background: Background

    var body: some View {
        configuration.label
            .font(FLFont.ui(FLText.md, weight: FLWeight.semibold))
            .foregroundStyle(foreground)
            .tint(foreground)
            .multilineTextAlignment(.center)
            .frame(maxWidth: .infinity, minHeight: FLSize.controlHeightLg)
            .background(background)
            .clipShape(Capsule())
            .opacity(isEnabled || busy ? 1 : 0.4)
            .scaleEffect(configuration.isPressed ? 0.97 : 1)
            .animation(.easeOut(duration: 0.12), value: configuration.isPressed)
            .sensoryFeedback(.impact(weight: .light), trigger: configuration.isPressed) { _, pressed in pressed }
    }
}

struct PrimaryActionStyle: ButtonStyle {
    func makeBody(configuration: Configuration) -> some View {
        ActionBody(
            configuration: configuration, foreground: FLColor.textOnPrimary,
            background: Capsule().fill(FLColor.primary))
    }
}

struct SecondaryActionStyle: ButtonStyle {
    func makeBody(configuration: Configuration) -> some View {
        ActionBody(
            configuration: configuration, foreground: FLColor.text,
            background: Capsule().fill(Color(uiColor: .tertiarySystemFill)))
    }
}

struct PlainActionStyle: ButtonStyle {
    func makeBody(configuration: Configuration) -> some View {
        configuration.label
            .font(FLFont.ui(FLText.md, weight: FLWeight.semibold))
            .foregroundStyle(FLColor.textLink)
            .multilineTextAlignment(.center)
            .frame(maxWidth: .infinity, minHeight: FLSize.controlHeightLg)
            .contentShape(Rectangle())
            .opacity(configuration.isPressed ? 0.7 : 1)
    }
}

/// A Label whose icon and title share one colour. In a list row a plain `Label` tints its icon with the accent
/// colour while the title keeps its own, so link rows and destructive rows get a mismatched pair.
struct RowLabelStyle: LabelStyle {
    let color: Color

    func makeBody(configuration: Configuration) -> some View {
        HStack(spacing: FLSpace.s3) {
            configuration.icon
            configuration.title
        }
        .foregroundStyle(color)
    }
}

extension Label {
    /// The row look for tappable list rows: link colour, or the danger colour for destructive ones.
    func rowLabel(destructive: Bool = false) -> some View {
        labelStyle(RowLabelStyle(color: destructive ? FLColor.danger : FLColor.textLink))
    }
}
