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
    private let discoverySources = ["ListenBrainz", "YouTube", "Spotify", "Last.fm", "Releases"]
    private let shelfOptions: [(id: String, label: String)] = [
        ("mixes", "Mixes for You"),
        ("albums", "Recommended Albums"),
        ("artists", "Artists to Follow"),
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

    var body: some View {
        let accent = app.accentTheme.primaryColor
        let cardFill = app.accentTheme.cardColor
        let desktopDiscovered = !app.discoveredDevices.isEmpty
        let desktopConnected = app.remoteState.connected

        ScrollView(showsIndicators: false) {
            VStack(alignment: .leading, spacing: 22) {
                // 1:1 Flutter Clean Home Header (Local / Discovery pill + Settings wheel; Lokal Link lives solely in Player)
                VStack(alignment: .leading, spacing: 14) {
                    HStack(spacing: 10) {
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

                        Spacer()

                        LokalGlassCircleButton(systemName: "gearshape.fill", iconSize: 18, action: onOpenSettings)
                    }
                    .frame(height: 44)

                    Text(greeting)
                        .font(.system(size: 28, weight: .heavy))
                        .foregroundColor(.white)
                        .lineLimit(1)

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
                                app.playQueue(album.tracks, startIndex: 0, source: album.album)
                            },
                            onPlayTrack: { track, list, albumName in
                                let idx = list.firstIndex(where: { $0.id == track.id }) ?? 0
                                app.playQueue(list, startIndex: idx, source: albumName)
                            },
                            onSelectAlbum: { album in
                                app.playQueue(album.tracks, startIndex: 0, source: album.album)
                            }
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

                // Ordered & customizable Home / Discovery shelves (persisted in SQLite)
                ForEach(orderedShelfOptions, id: \.id) { shelf in
                    if !app.hiddenDiscoveryShelves.contains(shelf.id) {
                        switch shelf.id {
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
