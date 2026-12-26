import SwiftUI

struct ContentView: View {
    @EnvironmentObject var app: AppState
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @Environment(\.scenePhase) private var scenePhase

    @State private var selectedTab: Int = 0 // 0 = Home, 1 = Library, 2 = You, 3 = Search
    @State private var lastCapsuleIdx: Int = 0
    @State private var dockCollapsed: Bool = false
    @State private var dockDragX: CGFloat? = nil
    @State private var dockDragIdx: Int? = nil
    @State private var showDevicesSheet: Bool = false
    @State private var showSettingsSheet: Bool = false
    @State private var detailStack: [DetailDestination] = []
    @State private var initialPlayerPanel: String? = nil
    @State private var sheetProgress: CGFloat = 0
    @State private var draggingSheet: Bool = false
    @Namespace private var dockNamespace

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
                // Keep all 4 tabs mounted in an isolated host so sheetProgress changes never invalidate tab trees.
                MainTabsHostView(
                    selectedTab: $selectedTab,
                    onOpenDevices: { showDevicesSheet = true },
                    onOpenRecap: { selectedTab = 2 },
                    onOpenSettings: { showSettingsSheet = true },
                    onOpenDetail: { detailStack.append($0) }
                )
                .background(app.accentTheme.backgroundColor.ignoresSafeArea())
                .simultaneousGesture(
                    DragGesture(minimumDistance: 18)
                        .onChanged { value in
                            guard abs(value.translation.height) > abs(value.translation.width) * 1.4 else { return }
                            guard app.currentTrack != nil, sheetProgress < 0.05 else { return }
                            if value.translation.height < -24 && !dockCollapsed {
                                withAnimation(reduceMotion ? nil : .easeInOut(duration: 0.25)) {
                                    dockCollapsed = true
                                }
                            } else if value.translation.height > 24 && dockCollapsed {
                                withAnimation(reduceMotion ? nil : .easeInOut(duration: 0.25)) {
                                    dockCollapsed = false
                                }
                            }
                        }
                )

                // Full-screen Edge-to-Edge Album / Artist Detail Overlay (1:1 Flutter LokalMusicDetailPage)
                if let top = detailStack.last {
                    MusicDetailView(
                        destination: top,
                        topSafeAreaInset: geo.safeAreaInsets.top,
                        onBack: {
                            if !detailStack.isEmpty { detailStack.removeLast() }
                        },
                        onNavigate: { dest in
                            detailStack.append(dest)
                        }
                    )
                    .environmentObject(app)
                    .id(top.id)
                    .ignoresSafeArea(edges: .top)
                    .transition(.move(edge: .trailing))
                    .zIndex(2)
                }

                // Auto-clearing playback error banner
                if let err = app.playbackError {
                    Text(err)
                        .font(.system(size: 12, weight: .semibold))
                        .foregroundColor(.white)
                        .padding(.horizontal, 14)
                        .padding(.vertical, 10)
                        .background(Color.red.opacity(0.88))
                        .clipShape(Capsule())
                        .padding(.horizontal, 20)
                        .padding(.bottom, dockCollapsed ? 72 : 148)
                        .onTapGesture { app.playbackError = nil }
                        .zIndex(8)
                }

                // Floating Liquid Glass Dock with drag-to-switch & scroll-driven collapse morph (1:1 Flutter)
                floatingGlassDock(
                    accent: accent,
                    availableWidth: min(560, max(240, geo.size.width - 28)),
                    miniAlpha: miniAlpha,
                    travel: travel
                )
                .padding(.horizontal, 14)
                .padding(.bottom, 8)
                .zIndex(5)

                // Unified Finger-Driven Full Player Overlay
                if app.showNowPlayingSheet || sheetProgress > 0.001 {
                    Color.black
                        .opacity(0.60 * Double(sheetProgress))
                        .ignoresSafeArea()
                        .allowsHitTesting(false)
                        .zIndex(9)

                    NowPlayingSheet(
                        initialPanel: initialPlayerPanel,
                        isSheetSettled: app.showNowPlayingSheet && !draggingSheet && sheetProgress >= 0.98,
                        onConsumeInitialPanel: { initialPlayerPanel = nil },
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
                        onOpenDevices: { showDevicesSheet = true },
                        onNavigateToAlbum: { title, artist, year, artwork in
                            setSheetOpen(false, travel: travel)
                            detailStack.append(.album(
                                title: title,
                                artist: artist,
                                year: year,
                                collectionId: nil,
                                artworkUrl: artwork,
                                initialOnline: true
                            ))
                        },
                        onNavigateToArtist: { artistName in
                            setSheetOpen(false, travel: travel)
                            detailStack.append(.artist(
                                name: artistName,
                                appleArtistId: nil,
                                initialOnline: true
                            ))
                        }
                    )
                    .environmentObject(app)
                    .environmentObject(app.clock)
                    .clipShape(RoundedRectangle(cornerRadius: sheetProgress >= 0.995 ? 0 : (36 * (1 - sheetProgress)), style: .continuous))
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
            .onChange(of: selectedTab) { newTab in
                detailStack = []
                if newTab < 3 { lastCapsuleIdx = newTab }
                if dockCollapsed {
                    withAnimation(reduceMotion ? nil : .easeInOut(duration: 0.25)) { dockCollapsed = false }
                }
            }
            .onChange(of: scenePhase) { phase in
                if phase == .inactive || phase == .background {
                    app.persistLastPlayed()
                }
            }
            .onChange(of: app.playbackError) { err in
                if err != nil {
                    DispatchQueue.main.asyncAfter(deadline: .now() + 4.0) {
                        if app.playbackError == err { app.playbackError = nil }
                    }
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
    private func floatingGlassDock(accent: Color, availableWidth: CGFloat, miniAlpha: CGFloat, travel: CGFloat) -> some View {
        let hasMini = app.currentTrack != nil
        let isShut = dockCollapsed && hasMini && sheetProgress < 0.05
        let t: CGFloat = isShut ? 1.0 : 0.0
        let barH: CGFloat = 58
        let miniH: CGFloat = 58
        let shutH: CGFloat = 48
        let gap: CGFloat = 8
        let inlineInset: CGFloat = 14
        let inlineGap: CGFloat = 14
        let topOff: CGFloat = hasMini ? miniH + gap : 0
        let containerH = (topOff + barH) * (1 - t) + shutH * t

        let capOpenW = max(120, availableWidth - barH - gap)
        let capW = capOpenW * (1 - t) + shutH * t
        let capH = barH * (1 - t) + shutH * t
        let capX = inlineInset * t
        let capY = topOff * (1 - t)

        let searchSize = barH * (1 - t) + shutH * t
        let searchX = (availableWidth - barH) * (1 - t) + (availableWidth - inlineInset - shutH) * t
        let searchY = topOff * (1 - t)

        let miniShutW = max(80, availableWidth - 2 * (inlineInset + shutH + inlineGap))
        let miniW = availableWidth * (1 - t) + miniShutW * t
        let miniHNow = miniH * (1 - t) + shutH * t
        let miniX = (inlineInset + shutH + inlineGap) * t

        let searchActive = selectedTab == 3
        let activeCapIdx = dockDragIdx ?? (selectedTab < 3 ? selectedTab : lastCapsuleIdx)
        let inset: CGFloat = 4
        let slotW = max(1, (capOpenW - inset * 2) / 3)

        ZStack(alignment: .topLeading) {
            Color.clear
                .frame(width: availableWidth, height: containerH)
                .allowsHitTesting(false)

            // 1. Miniplayer Pill
            if hasMini {
                MiniPlayerBar(
                    collapseProgress: t,
                    onOpenTap: {
                        initialPlayerPanel = nil
                        setSheetOpen(true, travel: travel)
                    },
                    onOpenQueue: {
                        initialPlayerPanel = "queue"
                        setSheetOpen(true, travel: travel)
                    },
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
                .frame(width: miniW, height: miniHNow)
                .offset(x: miniX, y: 0)
                .opacity(Double(miniAlpha))
                .allowsHitTesting(sheetProgress < 0.2)
            }

            // 2. Navigation Capsule with Drag-to-Switch & Collapse Morph
            ZStack {
                if !isShut {
                    let lensLeft: CGFloat = {
                        if let dx = dockDragX {
                            return max(inset, min(capOpenW - inset - slotW, dx - slotW / 2))
                        }
                        return inset + slotW * CGFloat(max(0, min(2, activeCapIdx)))
                    }()
                    ZStack(alignment: .leading) {
                        Capsule()
                            .fill(accent.opacity(dockDragX != nil ? 0.20 : 0.14))
                            .frame(width: slotW, height: 50)
                            .scaleEffect(dockDragX != nil && !reduceMotion ? 1.08 : 1.0)
                            .offset(x: lensLeft - inset)
                            .opacity(selectedTab < 3 || dockDragX != nil ? 1 : 0)

                        HStack(spacing: 0) {
                            ForEach(mainTabs, id: \.id) { tab in
                                let active = dockDragIdx != nil ? dockDragIdx == tab.id : selectedTab == tab.id
                                Button {
                                    withAnimation(reduceMotion ? nil : .easeOut(duration: 0.16)) {
                                        selectedTab = tab.id
                                    }
                                } label: {
                                    VStack(spacing: 2) {
                                        Image(systemName: tab.icon)
                                            .font(.system(size: 19, weight: .semibold))
                                        Text(tab.label)
                                            .font(.system(size: 11, weight: active ? .bold : .semibold))
                                    }
                                    .foregroundColor(active ? accent : .white)
                                    .shadow(color: .black.opacity(0.82), radius: 4)
                                    .frame(maxWidth: .infinity)
                                    .frame(height: 50)
                                    .contentShape(Capsule())
                                }
                                .buttonStyle(.plain)
                            }
                        }
                    }
                    .padding(inset)
                    .gesture(
                        DragGesture(minimumDistance: 6)
                            .onChanged { value in
                                let x = max(0, min(capOpenW, value.location.x))
                                let idx = max(0, min(2, Int((x - inset) / slotW)))
                                if dockDragIdx != idx {
                                    UISelectionFeedbackGenerator().selectionChanged()
                                    dockDragIdx = idx
                                }
                                dockDragX = x
                            }
                            .onEnded { _ in
                                let target = dockDragIdx ?? selectedTab
                                dockDragX = nil
                                dockDragIdx = nil
                                withAnimation(reduceMotion ? nil : .easeOut(duration: 0.16)) {
                                    selectedTab = target
                                }
                            }
                    )
                } else {
                    Button {
                        withAnimation(reduceMotion ? nil : .easeInOut(duration: 0.25)) {
                            dockCollapsed = false
                        }
                    } label: {
                        Image(systemName: mainTabs[max(0, min(2, activeCapIdx))].icon)
                            .font(.system(size: 20, weight: .semibold))
                            .foregroundColor(accent)
                            .frame(width: shutH, height: shutH)
                    }
                    .buttonStyle(.plain)
                }
            }
            .frame(width: capW, height: capH)
            .liquidGlass(cornerRadius: capH / 2)
            .offset(x: capX, y: capY)

            // 3. Separate Circular Search Glass Button
            Button {
                detailStack = []
                withAnimation(reduceMotion ? nil : .easeOut(duration: 0.16)) {
                    selectedTab = 3
                }
            } label: {
                ZStack {
                    if searchActive {
                        Circle()
                            .fill(accent.opacity(0.14))
                            .padding(4)
                    }
                    Image(systemName: "magnifyingglass")
                        .font(.system(size: 22 - 3 * t, weight: .semibold))
                        .foregroundColor(searchActive ? accent : .white)
                }
                .frame(width: searchSize, height: searchSize)
                .liquidGlass(cornerRadius: searchSize / 2, highlight: searchActive ? accent : nil)
            }
            .buttonStyle(.plain)
            .offset(x: searchX, y: searchY)
        }
        .frame(width: availableWidth, height: containerH, alignment: .topLeading)
    }
}

/// Isolated tab host with zero dependency on `sheetProgress` so finger-driven
/// sheet drags never re-evaluate Home, Library, You, or Search view hierarchies.
private struct MainTabsHostView: View {
    @Binding var selectedTab: Int
    let onOpenDevices: () -> Void
    let onOpenRecap: () -> Void
    let onOpenSettings: () -> Void
    let onOpenDetail: (DetailDestination) -> Void

    var body: some View {
        ZStack {
            HomeView(
                onOpenDevices: onOpenDevices,
                onOpenRecap: onOpenRecap,
                onOpenSettings: onOpenSettings
            )
            .opacity(selectedTab == 0 ? 1 : 0)
            .allowsHitTesting(selectedTab == 0)

            LibraryView(
                onOpenSettings: onOpenSettings,
                onOpenDetail: onOpenDetail
            )
            .opacity(selectedTab == 1 ? 1 : 0)
            .allowsHitTesting(selectedTab == 1)

            YouRecapView(
                onOpenDevices: onOpenDevices,
                onOpenSettings: onOpenSettings
            )
            .opacity(selectedTab == 2 ? 1 : 0)
            .allowsHitTesting(selectedTab == 2)

            SearchView(
                onOpenSettings: onOpenSettings,
                onOpenDetail: onOpenDetail
            )
            .opacity(selectedTab == 3 ? 1 : 0)
            .allowsHitTesting(selectedTab == 3)
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity)
    }
}
