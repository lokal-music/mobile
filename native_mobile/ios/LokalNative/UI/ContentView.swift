import SwiftUI

struct ContentView: View {
    @EnvironmentObject var app: AppState
    @State private var selectedTab: Int = 0

    private let tabs: [(id: Int, label: String, icon: String)] = [
        (0, "Home", "house.fill"),
        (1, "Library", "music.note.list"),
        (2, "Devices", "hifispeaker.2.fill"),
        (3, "Recap", "gearshape.fill")
    ]

    var body: some View {
        let accent = app.accentTheme.primaryColor
        ZStack(alignment: .bottom) {
            // Active Screen Canvas
            Group {
                switch selectedTab {
                case 0:
                    HomeView(
                        onOpenDevices: { selectedTab = 2 },
                        onOpenRecap: { selectedTab = 3 }
                    )
                case 1:
                    LibraryView()
                case 2:
                    DevicesLinkView()
                default:
                    SettingsView()
                }
            }
            .frame(maxWidth: .infinity, maxHeight: .infinity)
            .background(app.accentTheme.backgroundColor.ignoresSafeArea())

            // Floating Liquid Glass Chrome Stack (Mini-Player Capsule + Floating Pill Nav Dock)
            VStack(spacing: 8) {
                if app.currentTrack != nil {
                    MiniPlayerBar()
                        .transition(.move(edge: .bottom).combined(with: .opacity))
                }

                floatingPillNavDock(accent: accent)
            }
            .padding(.horizontal, 14)
            .padding(.bottom, 8)
        }
        .preferredColorScheme(.dark)
        .sheet(isPresented: $app.showNowPlayingSheet) {
            NowPlayingSheet(onOpenDevices: {
                app.showNowPlayingSheet = false
                selectedTab = 2
            })
            .environmentObject(app)
        }
    }

    @ViewBuilder
    private func floatingPillNavDock(accent: Color) -> some View {
        let hasDesktop = app.remoteState.connected || !app.discoveredDevices.isEmpty
        HStack(spacing: 4) {
            ForEach(tabs, id: \.id) { tab in
                let isSelected = selectedTab == tab.id
                Button {
                    withAnimation(.spring(response: 0.30, dampingFraction: 0.78)) {
                        selectedTab = tab.id
                    }
                } label: {
                    HStack(spacing: 6) {
                        ZStack(alignment: .topTrailing) {
                            Image(systemName: tab.icon)
                                .font(.system(size: 16, weight: .semibold))
                            if tab.id == 2 && hasDesktop && !isSelected {
                                Circle()
                                    .fill(app.remoteState.connected ? Color.green : accent)
                                    .frame(width: 7, height: 7)
                                    .offset(x: 4, y: -3)
                            }
                        }
                        if isSelected {
                            Text(tab.label)
                                .font(.system(size: 12, weight: .bold))
                                .lineLimit(1)
                        }
                    }
                    .foregroundColor(isSelected ? Color(red: 0.04, green: 0.04, blue: 0.06) : Color(red: 0.60, green: 0.62, blue: 0.70))
                    .frame(maxWidth: .infinity)
                    .padding(.vertical, 10)
                    .background(
                        Capsule()
                            .fill(isSelected ? accent : Color.clear)
                    )
                }
                .buttonStyle(.plain)
            }
        }
        .padding(6)
        .liquidGlass(cornerRadius: 32)
    }
}
