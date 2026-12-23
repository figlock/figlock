#if canImport(UIKit)
    import SwiftUI
    import UIKit

    extension EnvironmentValues {
        /// Set by the window's privacy cover while it is covering (`SceneCover`), read by `SecretScreen`.
        @Entry public var sceneIsCovered = false
    }

    /// Keeps what is on screen out of screenshots, screen recordings and the app switcher (`DESIGN.md` 8: secret screens
    /// are blanked in the task switcher and screenshots are blocked where the platform allows).
    ///
    /// iOS has no switch for "do not capture this". The system does leave content of a secure text field out of
    /// captures, so a view hosted inside the layer of one is blank in a screenshot or recording. That layer is private
    /// UIKit structure: if a future iOS changes it and the layer is not found, the content is shown normally and
    /// the scene cover (`SceneCover`) still covers the screen while it is being recorded or mirrored, so a change in iOS can
    /// not blank the app, it can only make screenshots possible again.
    public struct SecretScreen<Content: View>: UIViewRepresentable {
        public typealias Host = SecretHostView<Content>
        private let content: Content
        /// False only in a capture build (FIG-410): the content is hosted plainly so a screenshot or recording shows it.
        private let shielded: Bool
        /// The window is under its privacy cover: what is inside is hidden from VoiceOver and the UI tree too.
        @Environment(\.sceneIsCovered) private var covered

        public init(shielded: Bool = true, @ViewBuilder content: () -> Content) {
            self.shielded = shielded
            self.content = content()
        }

        public func makeUIView(context: Context) -> SecretHostView<Content> {
            SecretHostView(rootView: content, shielded: shielded)
        }

        public func updateUIView(_ view: SecretHostView<Content>, context: Context) {
            view.host.rootView = content
            view.accessibilityElementsHidden = covered
            view.host.view.accessibilityElementsHidden = covered
            view.isUserInteractionEnabled = !covered
        }

        public func sizeThatFits(_ proposal: ProposedViewSize, uiView: Host, context: Context) -> CGSize? {
            // An unspecified side means "as large as it likes": no device size is assumed here (ADR-0041, ADR-0048).
            let open = UIView.layoutFittingExpandedSize
            let size = CGSize(width: proposal.width ?? open.width, height: proposal.height ?? open.height)
            return uiView.host.sizeThatFits(in: size)
        }
    }

    public final class SecretHostView<Content: View>: UIView {
        let host: UIHostingController<Content>
        private let field = CaptureLayerField()

        init(rootView: Content, shielded: Bool = true) {
            host = UIHostingController(rootView: rootView)
            super.init(frame: .zero)
            host.view.backgroundColor = .clear
            if !shielded {
                // Capture build: no secure field, so the system does not leave the app out of screenshots.
                host.view.translatesAutoresizingMaskIntoConstraints = false
                addSubview(host.view)
                NSLayoutConstraint.activate([
                    host.view.leadingAnchor.constraint(equalTo: leadingAnchor),
                    host.view.trailingAnchor.constraint(equalTo: trailingAnchor),
                    host.view.topAnchor.constraint(equalTo: topAnchor),
                    host.view.bottomAnchor.constraint(equalTo: bottomAnchor),
                ])
                return
            }
            // The secure field is only a capture shield. Without this the whole app shows up to VoiceOver and UI tests
            // as one secure text field with nothing inside it.
            field.isAccessibilityElement = false
            isAccessibilityElement = false
            accessibilityElements = [host.view as Any]
            field.isSecureTextEntry = true
            field.backgroundColor = .clear
            field.translatesAutoresizingMaskIntoConstraints = false
            addSubview(field)
            NSLayoutConstraint.activate([
                field.leadingAnchor.constraint(equalTo: leadingAnchor),
                field.trailingAnchor.constraint(equalTo: trailingAnchor),
                field.topAnchor.constraint(equalTo: topAnchor),
                field.bottomAnchor.constraint(equalTo: bottomAnchor),
            ])
            // The first subview of a secure field is the layer the system leaves out of captures.
            let canvas = field.subviews.first ?? self
            canvas.isUserInteractionEnabled = true
            host.view.translatesAutoresizingMaskIntoConstraints = false
            canvas.addSubview(host.view)
            NSLayoutConstraint.activate([
                host.view.leadingAnchor.constraint(equalTo: canvas.leadingAnchor),
                host.view.trailingAnchor.constraint(equalTo: canvas.trailingAnchor),
                host.view.topAnchor.constraint(equalTo: canvas.topAnchor),
                host.view.bottomAnchor.constraint(equalTo: canvas.bottomAnchor),
            ])
        }

        @available(*, unavailable)
        required init?(coder: NSCoder) { fatalError("not used") }
    }

    /// The secure field whose layer hides the app from captures. It exists only for that layer, so it must never take
    /// focus: a tap on the app content could otherwise make it the first responder, which raises the keyboard and a
    /// caret on screens that have no text field, and keeps them there.
    final class CaptureLayerField: UITextField {
        override var canBecomeFirstResponder: Bool { false }
        override func caretRect(for position: UITextPosition) -> CGRect { .zero }
        override func selectionRects(for range: UITextRange) -> [UITextSelectionRect] { [] }
    }

    /// A cover with the FigLock logo that replaces the app's content in the app switcher and while the screen is captured.
    public struct PrivacyCover: View {
        private let message: String?

        public init(message: String? = nil) { self.message = message }

        public var body: some View {
            ZStack {
                FLColor.bg.ignoresSafeArea()
                VStack(spacing: FLSpace.s4) {
                    // The FigLock logo from the app's asset catalog (the main bundle); only the app shows this cover.
                    Image("FigLockLogo", bundle: .main)
                        .resizable()
                        .interpolation(.high)
                        .frame(width: 88, height: 88)
                        .clipShape(RoundedRectangle(cornerRadius: 88 * 228 / 1024, style: .continuous))
                        .accessibilityHidden(true)
                    if let message {
                        Text(message)
                            .font(FLFont.ui(FLText.base, relativeTo: .callout))
                            .foregroundStyle(FLColor.textSecondary)
                            .multilineTextAlignment(.center)
                            .padding(.horizontal, FLSpace.s6)
                            .accessibilityIdentifier("privacy-cover-message")
                    }
                }
            }
        }
    }
#endif
