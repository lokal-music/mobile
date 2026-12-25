import SwiftUI

struct HomeView: View {
    @EnvironmentObject var app: AppState
    let onOpenDevices: () -> Void
    let onOpenRecap: () -> Void
    var onOpenSettings: () -> Void = {}
    @State private var showImporter = false
    @State private var homeMode: Int = 0 // 0 = Local, 1 = Discovery
    @State private var selectedSource: String = "ListenBrainz"
    @State private var showCustomizeSheet = false
    @State private var showInlineYtmSheet = false
    @State private var showInlineSpotifySheet = false
    @State private var showInlineLbSheet = false
    @State private var spCookieDraft = ""
    @State private var lbTokenDraft = ""
    @State private var radioMode: Int = 0 // 0=Explore, 1=Favorites, 2=Lossless
    @State private var radioQuery: String = ""
    @State private var openedDiscoveryMix: DiscoveryShelf? = nil
    private let discoverySources = ["ListenBrainz", "YouTube", "Spotify", "Last.fm", "Radio"]
    private let radioCountries: [(String, String)] = [
        ("", "Worldwide"), ("FR", "France"), ("US", "USA"), ("GB", "UK"),
        ("DE", "Germany"), ("CA", "Canada"), ("NL", "Netherlands"), ("JP", "Japan")
    ]
    private let radioTags: [(String, String)] = [
        ("", "All"), ("jazz", "Jazz"), ("electronic", "Electronic"), ("rock", "Rock"),
        ("classical", "Classical"), ("hip hop", "Hip-Hop"), ("ambient", "Ambient"), ("pop", "Pop")
    ]
    private let shelfOptions: [(id: String, label: String)] = [
        ("mixes", "Mixes for You"),
        ("albums", "Recommended Albums"),
        ("radio", "Lossless Radio")
    ]

    private var orderedShelfOptions: [(id: String, label: String)] {
        let lookup = Dictionary(uniqueKeysWithValues: shelfOptions.map { ($0.id, $0) })
        var ordered = app.discoveryShelfOrder.compactMap { lookup[$0] }
        for item in shelfOptions where !ordered.contains(where: { $0.id == item.id }) {
            ordered.append(item)
        }
        return ordered
    }

    private var greeting: String {
        let hour = Calendar.current.component(.hour, from: Date())
        switch hour {
        case 5..<12: return "Good morning"
        case 12..<17: return "Good afternoon"
        case 17..<22: return "Good evening"
        default: return "Late night"
        }
    }

    private var losslessCount: Int {
        app.tracks.filter { $0.qualityTier.lowercased().contains("lossless") }.count
    }

    /// One queue for the whole Cover Flow: previous/next walk the covers in order.
    private func playCoverFlowQueue(from album: CoverFlowAlbum) {
        let pairs: [(CoverFlowAlbum, Track)] = app.albumsForCoverFlow.compactMap { a in
            guard let t = a.tracks.first else { return nil }
            return (a, t)
        }
        guard !pairs.isEmpty else {
            app.playQueue(album.tracks, startIndex: 0, source: album.album)
            return
        }
        let idx = pairs.firstIndex(where: { $0.0.key == album.key }) ?? 0
        app.playQueue(pairs.map { $0.1 }, startIndex: idx, source: "Cover Flow")
    }

    var body: some View {
        let accent = app.accentTheme.primaryColor
        let cardFill = app.accentTheme.cardColor
        let desktopDiscovered = !app.discoveredDevices.isEmpty
        let desktopConnected = app.remoteState.connected

        ScrollView(showsIndicators: false) {
            VStack(alignment: .leading, spacing: 22) {
                // 1:1 Flutter Clean Home Header (Local / Discovery pill + Settings wheel; Lokal Link lives solely in Player)
                VStack(alignment: .leading, spacing: 14) {
                    ZStack {
                        HStack(spacing: 3) {
                            ForEach([(0, "LOCAL"), (1, "DISCOVERY")], id: \.0) { idx, label in
                                let active = homeMode == idx
                                Button {
                                    withAnimation(.easeOut(duration: 0.18)) { homeMode = idx }
                                } label: {
                                    Text(label)
                                        .font(.system(size: 11, weight: active ? .bold : .medium))
                                        .tracking(0.6)
                                        .foregroundColor(active ? .white : Color.white.opacity(0.62))
                                        .padding(.horizontal, 14)
                                        .frame(height: 36)
                                        .background(active ? Color.white.opacity(0.14) : Color.clear)
                                        .clipShape(Capsule())
                                }
                                .buttonStyle(.plain)
                            }
                        }
                        .padding(3)
                        .frame(height: 44)
                        .liquidGlass(cornerRadius: 22)

                        HStack {
                            Spacer()
                            LokalGlassCircleButton(systemName: "gearshape.fill", iconSize: 18, action: onOpenSettings)
                        }
                    }
                    .frame(height: 44)

                    if app.showHomeGreeting {
                        Text(greeting)
                            .font(.system(size: 28, weight: .heavy))
                            .foregroundColor(.white)
                            .lineLimit(1)
                    }

                    if homeMode == 1 {
                        // Centered thin glass capsule for Discovery sources (long-press any source except Releases to customize feed)
                        HStack {
                            Spacer(minLength: 0)
                            ScrollView(.horizontal, showsIndicators: false) {
                                HStack(spacing: 2) {
                                    ForEach(discoverySources, id: \.self) { src in
                                        let active = selectedSource == src
                                        Text(src)
                                            .font(.system(size: 11, weight: .semibold))
                                            .foregroundColor(active ? .black : Color.white.opacity(0.75))
                                            .padding(.horizontal, 10)
                                            .frame(minHeight: 38)
                                            .background(active ? accent : Color.clear)
                                            .clipShape(Capsule())
                                            .contentShape(Capsule())
                                            .onTapGesture {
                                                UISelectionFeedbackGenerator().selectionChanged()
                                                selectedSource = src
                                            }
                                            .onLongPressGesture(minimumDuration: 0.45) {
                                                if src != "Releases" {
                                                    UIImpactFeedbackGenerator(style: .medium).impactOccurred()
                                                    showCustomizeSheet = true
                                                }
                                            }
                                    }
                                }
                                .padding(3)
                            }
                            .liquidGlass(cornerRadius: 22)
                            Spacer(minLength: 0)
                        }
                    }
                }

                // Onboarding OR Hero "Continue Listening / Smart Shuffle All" Banner Card
                if app.tracks.isEmpty {
                    VStack(alignment: .leading, spacing: 12) {
                        Image(systemName: "waveform.circle.fill")
                            .font(.system(size: 36))
                            .foregroundColor(accent)
                        Text("Index Your Local Library")
                            .font(.system(size: 21, weight: .bold))
                            .foregroundColor(.white)
                        Text("Import FLAC, ALAC, WAV, or MP3 files from Files app into the zero-GC Rust SQLite library, or pair with Lokal Desktop over Wi-Fi.")
                            .font(.system(size: 13))
                            .foregroundColor(Color(red: 0.60, green: 0.62, blue: 0.70))
                        HStack(spacing: 10) {
                            Button {
                                showImporter = true
                            } label: {
                                Label("Import Files", systemImage: "folder.badge.plus")
                                    .font(.system(size: 13, weight: .bold))
                                    .foregroundColor(.black)
                                    .padding(.horizontal, 16)
                                    .padding(.vertical, 10)
                                    .background(accent)
                                    .clipShape(Capsule())
                            }
                            Button {
                                app.scanDocumentsLibrary()
                            } label: {
                                Text("Scan Docs")
                                    .font(.system(size: 13, weight: .semibold))
                                    .foregroundColor(.white)
                                    .padding(.horizontal, 14)
                                    .padding(.vertical, 10)
                                    .background(Color.white.opacity(0.08))
                                    .clipShape(Capsule())
                            }
                        }
                        if let status = app.scanStatus {
                            Text(status)
                                .font(.system(size: 12))
                                .foregroundColor(.cyan)
                        }
                    }
                    .padding(20)
                    .obsidianCard(cornerRadius: 24, highlight: accent, fill: cardFill)
                } else {
                    // Cover Flow Hero Stage (1:1 Flutter LokalCoverFlow parity)
                    if !app.albumsForCoverFlow.isEmpty {
                        CoverFlowView(
                            albums: app.albumsForCoverFlow,
                            accent: accent,
                            cardColor: cardFill,
                            onPlayAlbum: { album in
                                playCoverFlowQueue(from: album)
                            },
                            onPlayTrack: { track, list, albumName in
                                let idx = list.firstIndex(where: { $0.id == track.id }) ?? 0
                                app.playQueue(list, startIndex: idx, source: albumName)
                            },
                            onSelectAlbum: { album in
                                playCoverFlowQueue(from: album)
                            },
                            initialIndex: app.coverFlowIndex,
                            onActiveIndexChanged: { app.coverFlowIndex = $0 }
                        )
                        .padding(.horizontal, -16)
                    }

                    // Quick Action Strip (Resume / Smart Shuffle All)
                    HStack(spacing: 10) {
                        Button {
                            if app.currentTrack != nil {
                                app.togglePlayPause()
                            } else if !app.recentlyPlayed.isEmpty {
                                app.playQueue(app.recentlyPlayed, startIndex: 0, source: "Recently Played")
                            } else if !app.tracks.isEmpty {
                                app.playQueue(app.tracks, startIndex: 0, source: "Library")
                            }
                        } label: {
                            Label(app.isPlaying ? "Pause" : "Resume", systemImage: app.isPlaying ? "pause.fill" : "play.fill")
                                .font(.system(size: 13, weight: .bold))
                                .foregroundColor(Color(red: 0.04, green: 0.04, blue: 0.06))
                                .frame(maxWidth: .infinity)
                                .padding(.vertical, 11)
                                .background(accent)
                                .clipShape(Capsule())
                        }
                        .buttonStyle(.plain)

                        Button {
                            app.playSmartShuffled(app.tracks, source: "Smart Shuffle All")
                        } label: {
                            Label("Smart Shuffle", systemImage: "shuffle")
                                .font(.system(size: 13, weight: .bold))
                                .foregroundColor(.white)
                                .frame(maxWidth: .infinity)
                                .padding(.vertical, 11)
                                .background(Color.white.opacity(0.09))
                                .overlay(Capsule().stroke(Color.white.opacity(0.16), lineWidth: 1))
                                .clipShape(Capsule())
                        }
                        .buttonStyle(.plain)
                    }
                }

                // Ordered Local shelves OR provider-specific Discovery tab content (NO "All", NO "Followed Artists")
                if homeMode == 1 {
                    discoveryTabContent(accent: accent, cardFill: cardFill)
                } else {
                    ForEach(orderedShelfOptions, id: \.id) { shelf in
                        if !app.hiddenDiscoveryShelves.contains(shelf.id) {
                            discoveryShelfView(id: shelf.id, accent: accent, cardFill: cardFill)
                        }
                    }
                }
            }
            .padding(.horizontal, 16)
            .padding(.top, 12)
            .padding(.bottom, 165)
        }
        .refreshable {
            UISelectionFeedbackGenerator().selectionChanged()
            app.refreshHome()
            try? await Task.sleep(nanoseconds: 350_000_000)
        }
        .background(app.accentTheme.backgroundColor.ignoresSafeArea())
        .sheet(isPresented: $showImporter) {
            AudioDocumentPicker { urls in
                app.importAudioFiles(urls)
            }
        }
        .sheet(isPresented: $showCustomizeSheet) {
            NavigationView {
                List {
                    Section("Providers") {
                        ForEach(["listenbrainz", "youtube", "spotify", "lastfm"], id: \.self) { pid in
                            Toggle(pid.capitalized, isOn: Binding(
                                get: { app.enabledDiscoveryProviders.contains(pid) },
                                set: { _ in app.toggleDiscoveryProvider(pid) }
                            ))
                            .tint(accent)
                        }
                    }
                    Section("Shelf Order & Visibility") {
                        ForEach(orderedShelfOptions, id: \.id) { shelf in
                            Toggle(shelf.label, isOn: Binding(
                                get: { !app.hiddenDiscoveryShelves.contains(shelf.id) },
                                set: { _ in app.toggleDiscoveryShelf(shelf.id) }
                            ))
                            .tint(accent)
                        }
                        .onMove { from, to in
                            app.moveDiscoveryShelf(from: from, to: to)
                        }
                    }
                }
                .navigationTitle("Customize \(selectedSource)")
                .navigationBarTitleDisplayMode(.inline)
                .toolbar {
                    ToolbarItem(placement: .navigationBarLeading) {
                        EditButton()
                    }
                    ToolbarItem(placement: .confirmationAction) {
                        Button("Done") { showCustomizeSheet = false }
                    }
                }
            }
            .preferredColorScheme(.dark)
            .presentationDetents([.medium, .large])
        }
        .sheet(isPresented: $showInlineYtmSheet) {
            YouTubeMusicWebViewSheet(accent: accent) { cookiesJson, visitor, clientVer, user in
                showInlineYtmSheet = false
                app.saveYtmSession(cookiesJson: cookiesJson, visitorData: visitor, clientVersion: clientVer, username: user) { _ in }
            }
            .preferredColorScheme(.dark)
        }
        .sheet(isPresented: $showInlineSpotifySheet) {
            NavigationView {
                Form {
                    Section(header: Text("Spotify Cookie"), footer: Text("Paste your sp_dc cookie to enable Mixed for You & playlist sync.")) {
                        SecureField("sp_dc cookie", text: $spCookieDraft)
                    }
                }
                .navigationTitle("Connect Spotify")
                .navigationBarTitleDisplayMode(.inline)
                .toolbar {
                    ToolbarItem(placement: .cancellationAction) {
                        Button("Cancel") { showInlineSpotifySheet = false }
                    }
                    ToolbarItem(placement: .confirmationAction) {
                        Button("Connect") {
                            let c = spCookieDraft.trimmingCharacters(in: .whitespacesAndNewlines)
                            if !c.isEmpty {
                                app.saveSpotifySession(cookie: c, username: nil) { _ in
                                    spCookieDraft = ""
                                    showInlineSpotifySheet = false
                                }
                            }
                        }
                    }
                }
            }
            .preferredColorScheme(.dark)
        }
        .sheet(isPresented: $showInlineLbSheet) {
            NavigationView {
                Form {
                    Section(header: Text("ListenBrainz Token"), footer: Text("Paste your user token from listenbrainz.org/settings.")) {
                        TextField("User token", text: $lbTokenDraft)
                            .autocorrectionDisabled()
                            .textInputAutocapitalization(.never)
                    }
                }
                .navigationTitle("Connect ListenBrainz")
                .navigationBarTitleDisplayMode(.inline)
                .toolbar {
                    ToolbarItem(placement: .cancellationAction) {
                        Button("Cancel") { showInlineLbSheet = false }
                    }
                    ToolbarItem(placement: .confirmationAction) {
                        Button("Connect") {
                            let tok = lbTokenDraft.trimmingCharacters(in: .whitespacesAndNewlines)
                            if !tok.isEmpty {
                                app.connectListenBrainz(token: tok) { _ in
                                    lbTokenDraft = ""
                                    showInlineLbSheet = false
                                }
                            }
                        }
                    }
                }
            }
            .preferredColorScheme(.dark)
        }
    }

    @ViewBuilder
    private func discoveryTabContent(accent: Color, cardFill: Color) -> some View {
        switch selectedSource {
        case "ListenBrainz":
            if !app.accountsStatus.listenbrainzConnected {
                discoverySetupCard(
                    symbol: "safari.fill",
                    title: "Connect ListenBrainz",
                    subtitle: "Add your ListenBrainz token to unlock Daily & Weekly Jams and personalized stats.",
                    primaryLabel: "Add Token",
                    accent: accent,
                    cardFill: cardFill,
                    onPrimary: { showInlineLbSheet = true },
                    secondaryLabel: "Settings",
                    onSecondary: onOpenSettings
                )
            } else {
                realDiscoveryFeedView(
                    providerKey: "listenbrainz",
                    title: "ListenBrainz",
                    subtitle: "Weekly Jams & collaborative filtering (\(app.accountsStatus.listenbrainzUsername))",
                    accent: accent,
                    cardFill: cardFill
                )
            }
        case "YouTube":
            if !app.accountsStatus.ytmConnected {
                discoverySetupCard(
                    symbol: "play.circle.fill",
                    title: "Sign in to YouTube Music",
                    subtitle: "Sign in directly with Google to see your mixes, picks, and music video matches.",
                    primaryLabel: "Sign in",
                    accent: accent,
                    cardFill: cardFill,
                    onPrimary: { showInlineYtmSheet = true },
                    secondaryLabel: "Settings",
                    onSecondary: onOpenSettings
                )
            } else {
                realDiscoveryFeedView(
                    providerKey: "youtube",
                    title: "YouTube Music",
                    subtitle: "Signed in (\(app.accountsStatus.ytmUsername.isEmpty ? "Connected" : app.accountsStatus.ytmUsername))",
                    accent: accent,
                    cardFill: cardFill
                )
            }
        case "Spotify":
            if !app.accountsStatus.spotifyConnected {
                discoverySetupCard(
                    symbol: "music.note.list",
                    title: "Connect Spotify",
                    subtitle: "Paste your Spotify sp_dc cookie to enable Mixed for You & playlist sync.",
                    primaryLabel: "Enter cookie",
                    accent: accent,
                    cardFill: cardFill,
                    onPrimary: { showInlineSpotifySheet = true },
                    secondaryLabel: "Settings",
                    onSecondary: onOpenSettings
                )
            } else {
                realDiscoveryFeedView(
                    providerKey: "spotify",
                    title: "Spotify",
                    subtitle: "Connected (\(app.accountsStatus.spotifyUsername))",
                    accent: accent,
                    cardFill: cardFill
                )
            }
        case "Last.fm":
            if !app.accountsStatus.lastfmConnected {
                discoverySetupCard(
                    symbol: "waveform",
                    title: "Connect Last.fm",
                    subtitle: "Link Last.fm in Settings → Accounts to unlock scrobble recommendations.",
                    primaryLabel: "Open Settings",
                    accent: accent,
                    cardFill: cardFill,
                    onPrimary: onOpenSettings,
                    secondaryLabel: "ListenBrainz",
                    onSecondary: { selectedSource = "ListenBrainz" }
                )
            } else {
                realDiscoveryFeedView(
                    providerKey: "lastfm",
                    title: "Last.fm",
                    subtitle: "Scrobble graph for \(app.accountsStatus.lastfmUsername)",
                    accent: accent,
                    cardFill: cardFill
                )
            }
        default: // "Radio"
            onlineRadioSection(accent: accent, cardFill: cardFill)
        }
    }

    @ViewBuilder
    private func realDiscoveryFeedView(providerKey: String, title: String, subtitle: String, accent: Color, cardFill: Color) -> some View {
        let feed = app.discoveryFeeds[providerKey]
        let loading = app.discoveryLoadingProvider == providerKey
        VStack(alignment: .leading, spacing: 14) {
            HStack {
                VStack(alignment: .leading, spacing: 2) {
                    Text(title)
                        .font(.system(size: 18, weight: .bold))
                        .foregroundColor(.white)
                    Text(subtitle)
                        .font(.system(size: 12))
                        .foregroundColor(.gray)
                        .lineLimit(1)
                }
                Spacer()
                Button("Manage", action: onOpenSettings)
                    .font(.system(size: 12, weight: .semibold))
                    .foregroundColor(accent)
            }

            if loading && feed == nil {
                HStack {
                    Spacer()
                    ProgressView().tint(accent)
                    Spacer()
                }
                .padding(.vertical, 28)
            } else if let feed, (!feed.mixes.isEmpty || !feed.quickPicks.isEmpty || !feed.freshFinds.isEmpty || !feed.albums.isEmpty) {
                if !feed.mixes.isEmpty {
                    Text("MADE FOR YOU")
                        .font(.system(size: 10, weight: .semibold, design: .monospaced))
                        .foregroundColor(.gray)
                    ScrollView(.horizontal, showsIndicators: false) {
                        HStack(spacing: 12) {
                            ForEach(feed.mixes) { shelf in
                                Button {
                                    if shelf.tracks.count > 1 {
                                        openedDiscoveryMix = shelf
                                    } else if !shelf.tracks.isEmpty {
                                        app.playDiscoveryQueue(shelf.tracks, startIndex: 0, sourceLabel: shelf.title)
                                    }
                                } label: {
                                    VStack(alignment: .leading, spacing: 6) {
                                        TrackArtworkView(urlString: shelf.artworkUrl, size: 134, cornerRadius: 12, accent: accent, seed: "\(title):\(shelf.title)")
                                        Text(shelf.title)
                                            .font(.system(size: 13, weight: .semibold))
                                            .foregroundColor(.white)
                                            .lineLimit(1)
                                        Text("\(shelf.tracks.count) tracks")
                                            .font(.system(size: 11))
                                            .foregroundColor(.gray)
                                            .lineLimit(1)
                                    }
                                    .frame(width: 144)
                                    .padding(8)
                                    .obsidianCard(cornerRadius: 16, fill: cardFill)
                                }
                                .buttonStyle(.plain)
                            }
                        }
                    }
                }
                if !feed.quickPicks.isEmpty {
                    Text("QUICK PICKS")
                        .font(.system(size: 10, weight: .semibold, design: .monospaced))
                        .foregroundColor(.gray)
                    VStack(spacing: 8) {
                        ForEach(Array(feed.quickPicks.prefix(12).enumerated()), id: \.element.id) { idx, tr in
                            Button {
                                app.playDiscoveryQueue(feed.quickPicks, startIndex: idx, sourceLabel: "\(title) · Quick Picks")
                            } label: {
                                HStack(spacing: 12) {
                                    TrackArtworkView(urlString: tr.artworkUrl, size: 42, cornerRadius: 8, accent: accent, seed: "\(tr.artist):\(tr.title)")
                                    VStack(alignment: .leading, spacing: 2) {
                                        Text(tr.title).font(.system(size: 14, weight: .semibold)).foregroundColor(.white).lineLimit(1)
                                        Text(tr.artist).font(.system(size: 12)).foregroundColor(.gray).lineLimit(1)
                                    }
                                    Spacer()
                                    Image(systemName: "play.fill").font(.system(size: 13)).foregroundColor(accent)
                                }
                                .padding(10)
                                .obsidianCard(cornerRadius: 12, fill: cardFill)
                            }
                            .buttonStyle(.plain)
                        }
                    }
                }
                if !feed.freshFinds.isEmpty {
                    Text("FRESH FINDS")
                        .font(.system(size: 10, weight: .semibold, design: .monospaced))
                        .foregroundColor(.gray)
                    VStack(spacing: 8) {
                        ForEach(Array(feed.freshFinds.prefix(12).enumerated()), id: \.element.id) { idx, tr in
                            Button {
                                app.playDiscoveryQueue(feed.freshFinds, startIndex: idx, sourceLabel: "\(title) · Fresh Finds")
                            } label: {
                                HStack(spacing: 12) {
                                    TrackArtworkView(urlString: tr.artworkUrl, size: 40, cornerRadius: 8, accent: accent, seed: "\(tr.artist):\(tr.title)")
                                    VStack(alignment: .leading, spacing: 2) {
                                        Text(tr.title).font(.system(size: 13, weight: .semibold)).foregroundColor(.white).lineLimit(1)
                                        Text(tr.artist).font(.system(size: 11)).foregroundColor(.gray).lineLimit(1)
                                    }
                                    Spacer()
                                    Image(systemName: "play.fill").font(.system(size: 12)).foregroundColor(.gray)
                                }
                                .padding(9)
                                .obsidianCard(cornerRadius: 12, fill: cardFill)
                            }
                            .buttonStyle(.plain)
                        }
                    }
                }
            } else {
                VStack(alignment: .leading, spacing: 10) {
                    Text(feed?.error ?? "No \(title) recommendations loaded yet.")
                        .font(.system(size: 13))
                        .foregroundColor(.gray)
                    Button("Retry") {
                        app.loadDiscoveryFeed(provider: providerKey, forceRefresh: true)
                    }
                    .font(.system(size: 13, weight: .bold))
                    .foregroundColor(.black)
                    .padding(.horizontal, 16)
                    .padding(.vertical, 8)
                    .background(accent)
                    .clipShape(Capsule())
                }
                .padding(14)
                .obsidianCard(cornerRadius: 16, fill: cardFill)
            }
        }
        .onAppear {
            app.loadDiscoveryFeed(provider: providerKey, forceRefresh: false)
        }
        .sheet(item: $openedDiscoveryMix) { shelf in
            NavigationStack {
                ZStack {
                    Color(red: 0.04, green: 0.04, blue: 0.06).ignoresSafeArea()
                    ScrollView(showsIndicators: false) {
                        VStack(alignment: .leading, spacing: 14) {
                            HStack(spacing: 14) {
                                TrackArtworkView(urlString: shelf.artworkUrl, size: 84, cornerRadius: 14, accent: accent, seed: shelf.title)
                                VStack(alignment: .leading, spacing: 4) {
                                    Text(shelf.title)
                                        .font(.system(size: 20, weight: .bold))
                                        .foregroundColor(.white)
                                        .lineLimit(2)
                                    Text("\(shelf.tracks.count) tracks")
                                        .font(.system(size: 13))
                                        .foregroundColor(.gray)
                                    HStack(spacing: 8) {
                                        Button {
                                            app.playDiscoveryQueue(shelf.tracks, startIndex: 0, sourceLabel: shelf.title)
                                            openedDiscoveryMix = nil
                                        } label: {
                                            Label("Play", systemImage: "play.fill")
                                                .font(.system(size: 12, weight: .bold))
                                                .foregroundColor(.black)
                                                .padding(.horizontal, 14)
                                                .padding(.vertical, 7)
                                                .background(accent)
                                                .clipShape(Capsule())
                                        }
                                        .buttonStyle(.plain)
                                        Button {
                                            app.playDiscoveryQueue(shelf.tracks.shuffled(), startIndex: 0, sourceLabel: shelf.title)
                                            openedDiscoveryMix = nil
                                        } label: {
                                            Label("Shuffle", systemImage: "shuffle")
                                                .font(.system(size: 12, weight: .semibold))
                                                .foregroundColor(.white)
                                                .padding(.horizontal, 12)
                                                .padding(.vertical, 7)
                                                .background(Color.white.opacity(0.12))
                                                .clipShape(Capsule())
                                        }
                                        .buttonStyle(.plain)
                                    }
                                    .padding(.top, 4)
                                }
                            }
                            .padding(.horizontal, 16)

                            LazyVStack(spacing: 6) {
                                ForEach(Array(shelf.tracks.enumerated()), id: \.offset) { idx, tr in
                                    Button {
                                        app.playDiscoveryQueue(shelf.tracks, startIndex: idx, sourceLabel: shelf.title)
                                        openedDiscoveryMix = nil
                                    } label: {
                                        HStack(spacing: 12) {
                                            TrackArtworkView(urlString: tr.artworkUrl ?? shelf.artworkUrl, size: 42, cornerRadius: 8, accent: accent, seed: "\(tr.artist):\(tr.title)")
                                            VStack(alignment: .leading, spacing: 2) {
                                                Text(tr.title).font(.system(size: 14, weight: .semibold)).foregroundColor(.white).lineLimit(1)
                                                Text(tr.artist).font(.system(size: 12)).foregroundColor(.gray).lineLimit(1)
                                            }
                                            Spacer()
                                            Image(systemName: "play.fill").font(.system(size: 12)).foregroundColor(accent)
                                        }
                                        .padding(.horizontal, 14)
                                        .padding(.vertical, 8)
                                        .obsidianCard(cornerRadius: 12, fill: cardFill)
                                    }
                                    .buttonStyle(.plain)
                                }
                            }
                            .padding(.horizontal, 16)
                        }
                        .padding(.vertical, 16)
                    }
                }
                .toolbar {
                    ToolbarItem(placement: .topBarTrailing) {
                        Button("Done") { openedDiscoveryMix = nil }
                            .foregroundColor(accent)
                    }
                }
            }
            .preferredColorScheme(.dark)
        }
    }

    @ViewBuilder
    private func discoverySetupCard(
        symbol: String,
        title: String,
        subtitle: String,
        primaryLabel: String,
        accent: Color,
        cardFill: Color,
        onPrimary: @escaping () -> Void,
        secondaryLabel: String? = nil,
        onSecondary: (() -> Void)? = nil
    ) -> some View {
        VStack(spacing: 10) {
            Image(systemName: symbol)
                .font(.system(size: 32, weight: .semibold))
                .foregroundColor(accent)
            Text(title)
                .font(.system(size: 19, weight: .bold))
                .foregroundColor(.white)
            Text(subtitle)
                .font(.system(size: 13))
                .foregroundColor(Color.white.opacity(0.68))
                .multilineTextAlignment(.center)
            HStack(spacing: 10) {
                Button(action: onPrimary) {
                    Text(primaryLabel)
                        .font(.system(size: 13, weight: .bold))
                        .foregroundColor(.black)
                        .padding(.horizontal, 18)
                        .padding(.vertical, 10)
                        .background(accent)
                        .clipShape(Capsule())
                }
                .buttonStyle(.plain)
                if let sLabel = secondaryLabel, let sAct = onSecondary {
                    Button(action: sAct) {
                        Text(sLabel)
                            .font(.system(size: 13, weight: .semibold))
                            .foregroundColor(.white)
                            .padding(.horizontal, 16)
                            .padding(.vertical, 10)
                            .background(Color.white.opacity(0.12))
                            .clipShape(Capsule())
                    }
                    .buttonStyle(.plain)
                }
            }
            .padding(.top, 4)
        }
        .frame(maxWidth: .infinity)
        .padding(20)
        .obsidianCard(cornerRadius: 22, fill: cardFill)
    }

    @ViewBuilder
    private func onlineRadioSection(accent: Color, cardFill: Color) -> some View {
        let stations: [RadioStation] = {
            if radioMode == 1 {
                let q = radioQuery.trimmingCharacters(in: .whitespacesAndNewlines)
                return app.radioFavorites.filter { st in
                    (q.isEmpty || st.name.localizedCaseInsensitiveContains(q) || st.tags.localizedCaseInsensitiveContains(q)) &&
                    (app.radioCountryCode.isEmpty || st.countryCode.caseInsensitiveCompare(app.radioCountryCode) == .orderedSame) &&
                    (app.radioTag.isEmpty || st.tags.localizedCaseInsensitiveContains(app.radioTag))
                }
            }
            return app.radioStations
        }()

        VStack(alignment: .leading, spacing: 12) {
            if let cur = app.currentTrack, cur.id.hasPrefix("radio:") {
                HStack(spacing: 12) {
                    TrackArtworkView(urlString: cur.artworkUri, size: 42, cornerRadius: 10, accent: accent, seed: cur.title)
                    VStack(alignment: .leading, spacing: 2) {
                        Text("ON AIR").font(.system(size: 9, weight: .heavy, design: .monospaced)).foregroundColor(accent)
                        Text(cur.title).font(.system(size: 14, weight: .bold)).foregroundColor(.white).lineLimit(1)
                        Text("\(cur.codec.uppercased()) · \(cur.qualityTier)").font(.system(size: 11)).foregroundColor(.gray)
                    }
                    Spacer()
                    Button { app.togglePlayPause() } label: {
                        Image(systemName: app.isPlaying ? "pause.fill" : "play.fill").foregroundColor(accent)
                    }
                    .buttonStyle(.plain)
                }
                .padding(12)
                .obsidianCard(cornerRadius: 16, fill: cardFill)
            }

            HStack(spacing: 8) {
                Image(systemName: "magnifyingglass").foregroundColor(.gray)
                TextField("Search stations worldwide", text: $radioQuery)
                    .foregroundColor(.white)
                    .font(.system(size: 14))
                    .onSubmit {
                        app.searchRadio(query: radioQuery, losslessOnly: radioMode == 2, append: false)
                    }
                if !radioQuery.isEmpty {
                    Button { radioQuery = ""; app.searchRadio(query: "", losslessOnly: radioMode == 2, append: false) } label: {
                        Image(systemName: "xmark.circle.fill").foregroundColor(.gray)
                    }
                    .buttonStyle(.plain)
                }
            }
            .padding(.horizontal, 14)
            .padding(.vertical, 10)
            .background(Color.white.opacity(0.08))
            .clipShape(Capsule())

            HStack(spacing: 8) {
                ForEach([(0, "Explore"), (1, "Favorites (\(app.radioFavorites.count))"), (2, "Lossless")], id: \.0) { idx, label in
                    Button {
                        radioMode = idx
                        if idx != 1 {
                            app.searchRadio(query: radioQuery, losslessOnly: idx == 2, append: false)
                        }
                    } label: {
                        Text(label)
                            .font(.system(size: 12, weight: .semibold))
                            .foregroundColor(radioMode == idx ? .black : .white)
                            .padding(.horizontal, 12)
                            .padding(.vertical, 6)
                            .background(radioMode == idx ? accent : Color.white.opacity(0.10))
                            .clipShape(Capsule())
                    }
                    .buttonStyle(.plain)
                }
            }

            ScrollView(.horizontal, showsIndicators: false) {
                HStack(spacing: 6) {
                    ForEach(radioCountries, id: \.0) { code, label in
                        Button {
                            app.searchRadio(query: radioQuery, countryCode: code, losslessOnly: radioMode == 2, append: false)
                        } label: {
                            Text(label)
                                .font(.system(size: 11, weight: .semibold))
                                .foregroundColor(app.radioCountryCode == code ? .black : .white)
                                .padding(.horizontal, 10)
                                .padding(.vertical, 5)
                                .background(app.radioCountryCode == code ? accent : Color.white.opacity(0.08))
                                .clipShape(Capsule())
                        }
                        .buttonStyle(.plain)
                    }
                }
            }
            ScrollView(.horizontal, showsIndicators: false) {
                HStack(spacing: 6) {
                    ForEach(radioTags, id: \.0) { tagId, label in
                        Button {
                            app.searchRadio(query: radioQuery, tag: tagId, losslessOnly: radioMode == 2, append: false)
                        } label: {
                            Text(label)
                                .font(.system(size: 11, weight: .semibold))
                                .foregroundColor(app.radioTag == tagId ? .black : .white)
                                .padding(.horizontal, 10)
                                .padding(.vertical, 5)
                                .background(app.radioTag == tagId ? accent : Color.white.opacity(0.08))
                                .clipShape(Capsule())
                        }
                        .buttonStyle(.plain)
                    }
                }
            }

            if app.radioLoading && stations.isEmpty {
                ProgressView().tint(accent).frame(maxWidth: .infinity).padding(24)
            } else if stations.isEmpty {
                Text(radioMode == 1 ? "No favorite stations yet." : "No 256+ kbps / lossless stations matched.")
                    .font(.system(size: 13))
                    .foregroundColor(.gray)
                    .padding(.vertical, 18)
            } else {
                ForEach(stations) { st in
                    let isFav = app.radioFavorites.contains(where: { $0.id == st.id || $0.url == st.url })
                    let isActive = app.currentTrack?.id == "radio:\(st.id)"
                    let liveMeta = app.radioRowMetadata[st.id]
                    let rowArt = (liveMeta?.artworkUrl?.isEmpty == false) ? liveMeta?.artworkUrl : st.favicon
                    let hasLiveArt = (liveMeta?.artworkUrl?.isEmpty == false)
                    HStack(spacing: 12) {
                        ZStack(alignment: .bottomTrailing) {
                            TrackArtworkView(urlString: rowArt, size: 44, cornerRadius: 10, accent: accent, seed: liveMeta?.title.isEmpty == false ? liveMeta!.title : st.name)
                            if hasLiveArt, let fav = st.favicon, !fav.isEmpty {
                                TrackArtworkView(urlString: fav, size: 16, cornerRadius: 4, accent: accent, seed: st.name)
                                    .padding(1.5)
                                    .background(Color.black.opacity(0.72))
                                    .clipShape(RoundedRectangle(cornerRadius: 5, style: .continuous))
                            }
                        }
                        VStack(alignment: .leading, spacing: 2) {
                            Text(st.name).font(.system(size: 14, weight: .semibold)).foregroundColor(isActive ? accent : .white).lineLimit(1)
                            if let disp = liveMeta?.display, !disp.isEmpty {
                                Text(disp)
                                    .font(.system(size: 12, weight: .medium))
                                    .foregroundColor(accent.opacity(0.92))
                                    .lineLimit(1)
                            }
                            Text(st.isLossless ? "LOSSLESS · \(st.codec)" : "\(st.codec) · \(st.bitrateKbps) kbps")
                                .font(.system(size: 11, design: .monospaced))
                                .foregroundColor(st.isLossless ? .cyan : .gray)
                        }
                        Spacer()
                        Button { app.toggleRadioFavorite(st) } label: {
                            Image(systemName: isFav ? "heart.fill" : "heart")
                                .foregroundColor(isFav ? accent : .gray)
                        }
                        .buttonStyle(.plain)
                    }
                    .padding(10)
                    .obsidianCard(cornerRadius: 14, fill: cardFill)
                    .onAppear { app.loadRadioRowMetadata(for: st) }
                    .onTapGesture { app.playRadioStation(st) }
                }
                if radioMode != 1 && app.radioHasMore {
                    Button {
                        app.searchRadio(query: radioQuery, losslessOnly: radioMode == 2, append: true)
                    } label: {
                        Text(app.radioLoading ? "Loading…" : "Show more stations")
                            .font(.system(size: 13, weight: .semibold))
                            .foregroundColor(accent)
                            .frame(maxWidth: .infinity)
                            .padding(.vertical, 10)
                    }
                    .buttonStyle(.plain)
                }
            }
        }
        .onAppear {
            if app.radioStations.isEmpty {
                app.searchRadio(query: "", losslessOnly: false, append: false)
            }
        }
    }

    @ViewBuilder
    private func discoveryShelfView(id: String, accent: Color, cardFill: Color) -> some View {
        switch id {
        case "mixes":
            if !app.smartMixes.isEmpty {
                VStack(alignment: .leading, spacing: 12) {
                    HStack {
                        Text("Personal Mixes")
                            .font(.system(size: 19, weight: .bold))
                            .foregroundColor(.white)
                        Spacer()
                        Text("CURATED LOCALLY")
                            .font(.system(size: 10, weight: .bold))
                            .tracking(1)
                            .foregroundColor(Color(red: 0.45, green: 0.47, blue: 0.56))
                    }
                    ScrollView(.horizontal, showsIndicators: false) {
                        HStack(spacing: 12) {
                            ForEach(app.smartMixes) { mix in
                                editorialMixCard(mix: mix, accent: accent, cardFill: cardFill)
                            }
                        }
                    }
                }
            }
        case "albums":
            if !app.recentlyPlayed.isEmpty {
                VStack(alignment: .leading, spacing: 12) {
                    Text("Recently Played")
                        .font(.system(size: 19, weight: .bold))
                        .foregroundColor(.white)
                    ScrollView(.horizontal, showsIndicators: false) {
                        HStack(spacing: 12) {
                            ForEach(Array(app.recentlyPlayed.prefix(12).enumerated()), id: \.element.id) { idx, track in
                                VStack(alignment: .leading, spacing: 6) {
                                    TrackArtworkView(
                                        urlString: track.artworkUri,
                                        size: 116,
                                        cornerRadius: 14,
                                        accent: accent,
                                        seed: "\(track.artist):\(track.album)"
                                    )
                                    Text(track.title)
                                        .font(.system(size: 13, weight: .semibold))
                                        .foregroundColor(.white)
                                        .lineLimit(1)
                                    Text(track.artist)
                                        .font(.system(size: 11))
                                        .foregroundColor(Color(red: 0.58, green: 0.60, blue: 0.68))
                                        .lineLimit(1)
                                    QualityPillView(tier: track.qualityTier, accent: accent)
                                }
                                .frame(width: 118)
                                .padding(10)
                                .obsidianCard(cornerRadius: 18, fill: cardFill)
                                .onTapGesture { app.playQueue(app.recentlyPlayed, startIndex: idx, source: "Recently Played") }
                            }
                        }
                    }
                }
            }
        case "artists":
            if homeMode == 1 && !app.tracks.isEmpty {
                let groupedArtists = Dictionary(grouping: app.tracks) { $0.artist.isEmpty ? "Unknown Artist" : $0.artist }
                let topArtists = groupedArtists.keys.sorted { (groupedArtists[$0]?.count ?? 0) > (groupedArtists[$1]?.count ?? 0) }.prefix(6)
                VStack(alignment: .leading, spacing: 10) {
                    Text("Followed Artists (\(app.followedArtists.count))")
                        .font(.system(size: 19, weight: .bold))
                        .foregroundColor(.white)
                    ForEach(Array(topArtists), id: \.self) { artistName in
                        let list = groupedArtists[artistName] ?? []
                        let following = app.followedArtists.contains(artistName)
                        HStack(spacing: 12) {
                            TrackArtworkView(
                                urlString: list.compactMap(\.artworkUri).first,
                                size: 42,
                                cornerRadius: 21,
                                accent: accent,
                                seed: artistName
                            )
                            VStack(alignment: .leading, spacing: 2) {
                                Text(artistName)
                                    .font(.system(size: 14, weight: .semibold))
                                    .foregroundColor(.white)
                                    .lineLimit(1)
                                Text("\(list.count) local tracks")
                                    .font(.system(size: 12))
                                    .foregroundColor(Color(red: 0.58, green: 0.60, blue: 0.68))
                            }
                            Spacer()
                            Button {
                                app.toggleFollowArtist(artistName)
                            } label: {
                                Text(following ? "Following" : "Follow")
                                    .font(.system(size: 12, weight: .semibold))
                                    .foregroundColor(following ? .white : .black)
                                    .padding(.horizontal, 12)
                                    .padding(.vertical, 6)
                                    .background(following ? Color.white.opacity(0.14) : accent)
                                    .clipShape(Capsule())
                            }
                            .buttonStyle(.plain)
                        }
                        .padding(.vertical, 4)
                    }
                }
            }
        case "radio":
            Button(action: onOpenRecap) {
                HStack(spacing: 14) {
                    ZStack {
                        RoundedRectangle(cornerRadius: 12, style: .continuous)
                            .fill(accent.opacity(0.14))
                            .frame(width: 40, height: 40)
                        Image(systemName: "chart.bar.fill")
                            .foregroundColor(accent)
                    }
                    VStack(alignment: .leading, spacing: 2) {
                        Text(String(format: "%.0f min listened · %llu plays", app.recap.totalListeningMinutes, app.recap.totalPlays))
                            .font(.system(size: 14, weight: .semibold))
                            .foregroundColor(.white)
                            .lineLimit(1)
                        Text("Top artist: \(app.recap.topArtists.first?.artist ?? "Start listening")")
                            .font(.system(size: 12))
                            .foregroundColor(Color(red: 0.58, green: 0.60, blue: 0.68))
                            .lineLimit(1)
                    }
                    Spacer()
                    Image(systemName: "chevron.right")
                        .font(.system(size: 13, weight: .semibold))
                        .foregroundColor(Color(red: 0.45, green: 0.47, blue: 0.56))
                }
                .padding(14)
                .obsidianCard(cornerRadius: 20, fill: cardFill)
            }
            .buttonStyle(.plain)
        default:
            EmptyView()
        }
    }

    @ViewBuilder
    private func editorialMixCard(mix: SmartMix, accent: Color, cardFill: Color) -> some View {
        let mixTint: Color = {
            switch mix.id {
            case "mix_lossless": return Color(red: 0.0, green: 0.90, blue: 1.0)
            case "mix_favorites": return accent
            case "mix_rediscover": return Color(red: 1.0, green: 0.49, blue: 0.70)
            default: return Color(red: 0.61, green: 0.43, blue: 1.0)
            }
        }()
        let symbol: String = {
            switch mix.id {
            case "mix_lossless": return "hifispeaker.fill"
            case "mix_favorites": return "flame.fill"
            case "mix_rediscover": return "sparkles"
            default: return "bolt.fill"
            }
        }()

        ZStack(alignment: .topLeading) {
            RoundedRectangle(cornerRadius: 22, style: .continuous)
                .fill(
                    LinearGradient(
                        colors: [mixTint.opacity(0.28), cardFill, Color(red: 0.05, green: 0.05, blue: 0.08)],
                        startPoint: .topLeading,
                        endPoint: .bottomTrailing
                    )
                )
            VStack(alignment: .leading) {
                HStack {
                    Text("\(mix.tracks.count) TRACKS")
                        .font(.system(size: 9, weight: .heavy))
                        .tracking(0.7)
                        .foregroundColor(mixTint)
                        .padding(.horizontal, 8)
                        .padding(.vertical, 3)
                        .background(mixTint.opacity(0.18))
                        .clipShape(Capsule())
                    Spacer()
                    Image(systemName: symbol)
                        .font(.system(size: 15, weight: .semibold))
                        .foregroundColor(mixTint)
                }
                Spacer()
                HStack(alignment: .bottom) {
                    VStack(alignment: .leading, spacing: 2) {
                        Text(mix.title)
                            .font(.system(size: 16, weight: .bold))
                            .foregroundColor(.white)
                            .lineLimit(1)
                        Text(mix.subtitle)
                            .font(.system(size: 11))
                            .foregroundColor(Color(red: 0.62, green: 0.64, blue: 0.72))
                            .lineLimit(2)
                    }
                    Spacer(minLength: 6)
                    Image(systemName: "play.circle.fill")
                        .font(.system(size: 34))
                        .foregroundColor(accent)
                }
            }
            .padding(14)
        }
        .frame(width: 192, height: 196)
        .overlay(
            RoundedRectangle(cornerRadius: 22, style: .continuous)
                .stroke(
                    LinearGradient(
                        colors: [mixTint.opacity(0.45), Color.white.opacity(0.04)],
                        startPoint: .topLeading,
                        endPoint: .bottomTrailing
                    ),
                    lineWidth: 1
                )
        )
        .onTapGesture {
            app.playQueue(mix.tracks, startIndex: 0, source: mix.title)
        }
    }
}
