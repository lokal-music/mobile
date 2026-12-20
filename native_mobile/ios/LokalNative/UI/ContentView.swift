import SwiftUI

struct ContentView: View {
    @EnvironmentObject var app: AppState
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    @State private var selectedTab: Int = 0 // 0 = Home, 1 = Library, 2 = You, 3 = Search
    @State private var showDevicesSheet: Bool = false
    @State private var showSettingsSheet: Bool = false
    @State private var detailStack: [DetailDestination] = []
    @State private var sheetProgress: CGFloat = 0
    @State private var draggingSheet: Bool = false

    private let mainTabs: [(id: Int, label: String, icon: String)] = [
        (0, "Home", "house.fill"),
        (1, "Library", "music.note.list"),
        (2, "You", "person.fill")
    ]

    private func setSheetOpen(_ open: Bool, velocityPts: CGFloat = 0, travel: CGFloat = 700) {
        app.showNowPlayingSheet = open
        let target: CGFloat = open ? 1 : 0
        if reduceMotion {
            sheetProgress = target
        } else {
            let response = open ? 0.34 : 0.42
            withAnimation(.spring(response: response, dampingFraction: 1.0)) {
                sheetProgress = target
            }
        }
    }

    var body: some View {
        let accent = app.accentTheme.primaryColor

        GeometryReader { geo in
            let travel = max(geo.size.height - 140, 200)
            let miniAlpha = max(0, min(1, 1 - sheetProgress * 3.5))

            ZStack(alignment: .bottom) {
                // Active Screen Canvas
                Group {
                    switch selectedTab {
                    case 0:
                        HomeView(
                            onOpenDevices: { showDevicesSheet = true },
                            onOpenRecap: { selectedTab = 2 },
                            onOpenSettings: { showSettingsSheet = true }
                        )
                    case 1:
                        LibraryView(
                            onOpenSettings: { showSettingsSheet = true },
                            onOpenDetail: { detailStack.append($0) }
                        )
                    case 2:
                        YouRecapView(
                            onOpenDevices: { showDevicesSheet = true },
                            onOpenSettings: { showSettingsSheet = true }
                        )
                    default:
                        SearchView(
                            onOpenSettings: { showSettingsSheet = true },
                            onOpenDetail: { detailStack.append($0) }
                        )
                    }
                }
                .frame(maxWidth: .infinity, maxHeight: .infinity)
                .background(app.accentTheme.backgroundColor.ignoresSafeArea())

                // Full-screen Album / Artist Detail Overlay (1:1 Flutter LokalMusicDetailPage)
                if let top = detailStack.last {
                    MusicDetailView(
                        destination: top,
                        onBack: {
                            if !detailStack.isEmpty { detailStack.removeLast() }
                        },
                        onNavigate: { dest in
                            detailStack.append(dest)
                        }
                    )
                    .environmentObject(app)
                    .id(top.id)
                    .transition(.move(edge: .trailing))
                    .zIndex(2)
                }

                // Floating Liquid Glass Dock (`Home · Library · You` capsule + separate circular `Search` button)
                VStack(spacing: 8) {
                    if app.currentTrack != nil {
                        MiniPlayerBar(
                            onOpenTap: { setSheetOpen(true, travel: travel) },
                            onOpenDrag: { upPts in
                                draggingSheet = true
                                sheetProgress = max(0, min(1, upPts / travel))
                            },
                            onOpenDragEnd: { upVel in
                                draggingSheet = false
                                let open = sheetProgress >= 0.25 || upVel >= 700
                                setSheetOpen(open, velocityPts: upVel, travel: travel)
                            }
                        )
                        .opacity(Double(miniAlpha))
                        .offset(y: (1 - miniAlpha) * 14)
                        .allowsHitTesting(sheetProgress < 0.2)
                    }

                    floatingGlassDock(accent: accent)
                }
                .padding(.horizontal, 16)
                .padding(.bottom, 10)
                .zIndex(5)

                // Unified Finger-Driven Full Player Overlay
                if app.showNowPlayingSheet || sheetProgress > 0.001 {
                    Color.black
                        .opacity(0.60 * Double(sheetProgress))
                        .ignoresSafeArea()
                        .allowsHitTesting(false)
                        .zIndex(9)

                    NowPlayingSheet(
                        onCollapse: { setSheetOpen(false, travel: travel) },
                        onDragDismissStart: { draggingSheet = true },
                        onDragDismissDelta: { rawDown in
                            let knee = travel * 0.40
                            let resisted = rawDown <= knee ? rawDown : knee + (rawDown - knee) * 0.5
                            sheetProgress = max(0, min(1, 1 - resisted / travel))
                        },
                        onDragDismissEnd: { velDown in
                            draggingSheet = false
                            let shouldClose = sheetProgress < 0.75 || velDown >= 700
                            setSheetOpen(!shouldClose, velocityPts: -velDown, travel: travel)
                        },
                        onOpenDevices: { showDevicesSheet = true }
                    )
                    .environmentObject(app)
                    .clipShape(RoundedRectangle(cornerRadius: 36 * (1 - sheetProgress), style: .continuous))
                    .offset(y: (1 - sheetProgress) * travel)
                    .opacity(Double(min(1, sheetProgress / 0.12)))
                    .ignoresSafeArea()
                    .zIndex(10)
                }
            }
            .animation(.easeInOut(duration: 0.24), value: detailStack.count)
            .onChange(of: app.showNowPlayingSheet) { open in
                if !draggingSheet {
                    setSheetOpen(open, travel: travel)
                }
            }
        }
        .preferredColorScheme(.dark)
        .sheet(isPresented: $showDevicesSheet) {
            DevicesLinkView()
                .environmentObject(app)
                .preferredColorScheme(.dark)
        }
        .sheet(isPresented: $showSettingsSheet) {
            SettingsView()
                .environmentObject(app)
                .preferredColorScheme(.dark)
        }
    }

    @ViewBuilder
    private func floatingGlassDock(accent: Color) -> some View {
        let hasDesktop = app.remoteState.connected || !app.discoveredDevices.isEmpty
        let searchActive = selectedTab == 3

        HStack(spacing: 10) {
            HStack(spacing: 4) {
                ForEach(mainTabs, id: \.id) { tab in
                    let active = selectedTab == tab.id
                    Button {
                        withAnimation(reduceMotion ? nil : .spring(response: 0.28, dampingFraction: 0.8)) {
                            selectedTab = tab.id
                        }
                    } label: {
                        VStack(spacing: 2) {
                            ZStack(alignment: .topTrailing) {
                                Image(systemName: tab.icon)
                                    .font(.system(size: 16, weight: .semibold))
                                if tab.id == 2 && hasDesktop && !active {
                                    Circle()
                                        .fill(app.remoteState.connected ? Color.green : accent)
                                        .frame(width: 6, height: 6)
                                        .offset(x: 4, y: -2)
                                }
                            }
                            Text(tab.label)
                                .font(.system(size: 10, weight: active ? .semibold : .medium))
                        }
                        .foregroundColor(active ? accent : Color(red: 0.62, green: 0.64, blue: 0.72))
                        .frame(maxWidth: .infinity)
                        .frame(height: 44)
                        .background(active ? accent.opacity(0.16) : Color.clear)
                        .clipShape(Capsule())
                    }
                    .buttonStyle(.plain)
                }
            }
            .padding(.horizontal, 6)
            .frame(height: 54)
            .liquidGlass(cornerRadius: 27)

            // Separate Circular Search Glass Button
            Button {
                withAnimation(reduceMotion ? nil : .spring(response: 0.28, dampingFraction: 0.8)) {
                    selectedTab = 3
                }
            } label: {
                Image(systemName: "magnifyingglass")
                    .font(.system(size: 19, weight: .semibold))
                    .foregroundColor(searchActive ? accent : .white)
                    .frame(width: 54, height: 54)
                    .liquidGlass(cornerRadius: 27, highlight: searchActive ? accent : nil)
            }
            .buttonStyle(.plain)
        }
    }
}
