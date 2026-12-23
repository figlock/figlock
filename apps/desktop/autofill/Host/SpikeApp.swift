import SwiftUI

/// Stand-in for the desktop app while the AutoFill extension is proved (FIG-429). The real app is the Tauri
/// bundle; this only carries the extension and a login form to fill, so it can be signed, registered and tried.
@main
struct SpikeApp: App {
    var body: some Scene {
        WindowGroup {
            LoginForm()
        }
    }
}

struct LoginForm: View {
    @State private var user = ""
    @State private var password = ""

    var body: some View {
        VStack(alignment: .leading, spacing: 12) {
            Text("FigLock AutoFill spike").font(.headline)
            TextField("Username", text: $user)
                .textContentType(.username)
            SecureField("Password", text: $password)
                .textContentType(.password)
            Text("user: \(user)  password length: \(password.count)")
                .font(.caption)
        }
        .frame(width: 320)
        .padding(30)
    }
}
