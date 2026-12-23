import SwiftUI

/// Stand-in for the desktop app while the AutoFill extension is proved (FIG-429). The real app is the Tauri
/// bundle; this only carries the extension so it can be signed, registered and enabled.
@main
struct SpikeApp: App {
    var body: some Scene {
        WindowGroup {
            Text("FigLock AutoFill spike")
                .padding(40)
        }
    }
}
