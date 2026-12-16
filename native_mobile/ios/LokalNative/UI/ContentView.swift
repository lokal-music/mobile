import SwiftUI

struct ContentView: View {
    @EnvironmentObject var app: AppState
    @State private var selectedTab = 0

    var body: some View {
        let accent = app.accentTheme.primaryColor
        ZStack(alignment: .bottom) {
            TabView(selection: $selectedTab) {
                HomeView(onOpenDevices: { selectedTab = 2 })
                    .tabItem { Label("Home", systemImage: "house.fill") }
                    .tag(0)

                LibraryView()
                    .tabItem { Label("Library", systemImage: "music.note.list") }
                    .tag(1)

                DevicesLinkView()
                    .tabItem { Label("Devices", systemImage: "hifispeaker.2.fill") }
                    .tag(2)

                SettingsView()
                    .tabItem { Label("Settings", systemImage: "gearshape.fill") }
                    .tag(3)
            }
            .tint(accent)

            if app.currentTrack != nil {
                MiniPlayerBar()
                    .padding(.bottom, 56)
                    .transition(.move(edge: .bottom).combined(with: .opacity))
            }
        }
        .preferredColorScheme(.dark)
        .sheet(isPresented: $app.showNowPlayingSheet) {
            NowPlayingSheet()
                .environmentObject(app)
        }
    }
}
