import AppKit
import SwiftUI

/// Stand-in for the desktop app while the AutoFill extension is proved (FIG-429). The real app is the Tauri
/// bundle; this only carries the extension and a login form to fill, so it can be signed, registered and tried.
/// The form is plain AppKit on purpose: a Tauri window is a web view, and the SwiftUI form only filled one field.
@main
struct SpikeApp: App {
    var body: some Scene {
        WindowGroup {
            LoginForm().frame(width: 380, height: 200)
        }
    }
}

struct LoginForm: NSViewRepresentable {
    func makeNSView(context: Context) -> NSView {
        let published =
            ProcessInfo.processInfo.arguments.contains("-figlock-publish-demo") ? DemoPublisher.run() : ""
        let user = NSTextField()
        user.placeholderString = "Username"
        user.contentType = .username
        let password = NSSecureTextField()
        password.placeholderString = "Password"
        password.contentType = .password
        let caption = NSTextField(labelWithString: "")
        let status = NSTextField(labelWithString: published)
        let title = NSTextField(labelWithString: "FigLock AutoFill spike (AppKit)")
        let stack = NSStackView(views: [title, user, password, caption, status])
        stack.orientation = .vertical
        stack.alignment = .leading
        stack.spacing = 12
        stack.edgeInsets = NSEdgeInsets(top: 30, left: 30, bottom: 30, right: 30)
        for field in [user, password] { field.widthAnchor.constraint(equalToConstant: 300).isActive = true }
        context.coordinator.user = user
        context.coordinator.password = password
        context.coordinator.caption = caption
        NotificationCenter.default.addObserver(
            context.coordinator, selector: #selector(Coordinator.changed), name: NSControl.textDidChangeNotification,
            object: nil)
        Timer.scheduledTimer(timeInterval: 0.3, target: context.coordinator, selector: #selector(Coordinator.changed), userInfo: nil, repeats: true)
        user.delegate = context.coordinator
        password.delegate = context.coordinator
        return stack
    }

    func updateNSView(_ nsView: NSView, context: Context) {}
    func makeCoordinator() -> Coordinator { Coordinator() }

    final class Coordinator: NSObject, NSTextFieldDelegate {
        var user: NSTextField?
        var password: NSTextField?
        var caption: NSTextField?

        func controlTextDidChange(_ obj: Notification) { changed() }
        func controlTextDidEndEditing(_ obj: Notification) { changed() }
        @objc func changed() {
            caption?.stringValue =
                "user: \(user?.stringValue ?? "")  password length: \(password?.stringValue.count ?? 0)"
        }
    }
}
