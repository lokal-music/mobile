import SwiftUI

@main
struct LokalNativeApp: App {
    @StateObject private var appState = AppState()

    init() {
        DiagnosticsLogger.shared.install()
    }

    var body: some Scene {
        WindowGroup {
            ContentView()
                .environmentObject(appState)
                .environmentObject(appState.clock)
        }
    }
}
