import SwiftUI

/// 1:1 port of Flutter's `KonnektedYou` (`konnekted_you.dart`), keeping the top-right
/// Settings wheel and omitting Flutter's bottom More/Settings links as requested.
struct YouRecapView: View {
    @EnvironmentObject var app: AppState
    var onOpenDevices: () -> Void = {}
    var onOpenSettings: () -> Void = {}

    private enum Period: String, CaseIterable, Identifiable {
        case week = "Week"
        case month = "Month"
        case year = "Year"
        var id: String { rawValue }
    }

    @State private var statsPeriod: Period = .week
    @State private var showSourcesSheet: Bool = false
    @State private var showEditProfile: Bool = false
    @State private var nameDraft: String = ""
    @State private var showHistorySheet: Bool = false
    @State private var showMilestonesSheet: Bool = false
    @State private var storyPeriod: Period? = nil

    private var displayName: String {
        if !app.profileName.isEmpty && app.profileName != "Listener" { return app.profileName }
        if !app.accountsStatus.lastfmUsername.isEmpty { return app.accountsStatus.lastfmUsername }
        if !app.accountsStatus.listenbrainzUsername.isEmpty { return app.accountsStatus.listenbrainzUsername }
        return "You"
    }

    private func stats(for period: Period) -> RecapStats {
        switch period {
        case .week: return app.recapSummary.week
        case .month: return app.recapSummary.month
        case .year: return app.recapSummary.year
        }
    }

    private func formatHour(_ hour: Int?) -> String {
        guard let hour else { return "—" }
        let h12 = hour == 0 ? 12 : (hour > 12 ? hour - 12 : hour)
        return "\(h12) \(hour < 12 ? "AM" : "PM")"
    }

    private var milestones: [(id: String, title: String, detail: String, unlocked: Bool, progress: String)] {
        let plays = max(app.recapSummary.allTime.totalPlays, app.recap.totalPlays)
        let mins = Int(max(app.recapSummary.allTime.totalListeningMinutes, app.recap.totalListeningMinutes))
        let streak = app.recapSummary.dayStreak
        let lib = app.tracks.count
        return [
            ("plays_100", "100 Plays", "Listen to 100 songs.", plays >= 100, "\(plays) / 100"),
            ("plays_500", "500 Plays", "Listen to 500 songs.", plays >= 500, "\(plays) / 500"),
            ("hrs_10", "10 Hours", "Spend 600 minutes listening.", mins >= 600, "\(mins) / 600m"),
            ("streak_7", "7-Day Streak", "Listen 7 days in a row.", streak >= 7, "\(streak) / 7d"),
            ("lib_500", "500 Tracks", "Build a 500-song library.", lib >= 500, "\(lib) / 500"),
            ("lib_1000", "1K Vault", "Build a 1,000-song library.", lib >= 1000, "\(lib) / 1000")
        ]
    }

    var body: some View {
        let accent = app.accentTheme.primaryColor
        let cardFill = app.accentTheme.cardColor
        let activeStats = stats(for: statsPeriod)
        let unlocked = milestones.filter { $0.unlocked }
        let weekMins = Int(app.recapSummary.week.totalListeningMinutes.rounded())

        ScrollView(showsIndicators: false) {
            VStack(alignment: .leading, spacing: 18) {
                // 1. _YouHeader (avatar + name + Edit + Settings wheel)
                VStack(alignment: .leading, spacing: 16) {
                    HStack(spacing: 10) {
                        ZStack {
                            Circle()
                                .fill(LinearGradient(colors: [accent, accent.opacity(0.62)], startPoint: .topLeading, endPoint: .bottomTrailing))
                                .frame(width: 44, height: 44)
                            Text(String(displayName.prefix(1)).uppercased())
                                .font(.system(size: 20, weight: .bold))
                                .foregroundColor(.black)
                        }
                        .onTapGesture {
                            nameDraft = app.profileName
                            showEditProfile = true
                        }

                        Text(displayName)
                            .font(.system(size: 22, weight: .heavy))
                            .foregroundColor(.white)
                            .lineLimit(1)

                        Spacer()

                        LokalGlassCircleButton(systemName: "pencil", iconSize: 17) {
                            nameDraft = app.profileName
                            showEditProfile = true
                        }
                        LokalGlassCircleButton(systemName: "gearshape.fill", iconSize: 18, action: onOpenSettings)
                    }
                    .frame(height: 44)

                    HStack(spacing: 10) {
                        headerStat(value: "\(weekMins)", label: "MINUTES THIS WEEK", cardFill: cardFill)
                        headerStat(value: "\(app.recapSummary.dayStreak)", label: "DAY STREAK", cardFill: cardFill)
                    }
                }

                // 2. Period story cards (Week / Month / Year — no redundant RECAP header/subtitle)
                ScrollView(.horizontal, showsIndicators: false) {
                    HStack(spacing: 10) {
                        ForEach(Period.allCases) { p in
                            let st = stats(for: p)
                            let rawName = st.topArtists.first?.artist ?? ""
                            let primary = splitArtistCredits(rawName).first ?? rawName
                            let portrait = app.artistPortraits[primary.lowercased()]
                            let localArt = primary.isEmpty ? nil : app.tracks.first(where: {
                                ($0.artist.caseInsensitiveCompare(rawName) == .orderedSame ||
                                 $0.artist.localizedCaseInsensitiveContains(primary)) && $0.artworkUri != nil
                            })?.artworkUri
                            recapStoryCard(period: p, stats: st, artUri: portrait ?? localArt, accent: accent, cardFill: cardFill)
                                .onAppear {
                                    if !primary.isEmpty { app.resolveArtistPortrait(primary) }
                                }
                        }
                    }
                }

                // 4. STATS card with Week | Month | Year segmented picker
                VStack(alignment: .leading, spacing: 10) {
                    HStack {
                        sectionLabel("STATS")
                        Spacer()
                        Picker("Period", selection: $statsPeriod) {
                            ForEach(Period.allCases) { p in
                                Text(p.rawValue).tag(p)
                            }
                        }
                        .pickerStyle(.segmented)
                        .frame(maxWidth: 185)
                    }

                    VStack(alignment: .leading, spacing: 14) {
                        HStack {
                            statFigure("\(Int(activeStats.totalListeningMinutes.rounded()))", "MINUTES")
                            Spacer()
                            statFigure("\(activeStats.totalPlays)", "PLAYS")
                            Spacer()
                            statFigure(formatHour(activeStats.peakHour), "PEAK HOUR")
                        }

                        if activeStats.totalPlays == 0 {
                            Text("Your top artists and songs show up here once you’ve played some music.")
                                .font(.system(size: 13))
                                .foregroundColor(.gray)
                        } else {
                            if !activeStats.topArtists.isEmpty {
                                topList("TOP ARTISTS", activeStats.topArtists.prefix(3).map { ($0.artist, "\($0.playCount) plays") }, accent: accent)
                            }
                            if !activeStats.topTracks.isEmpty {
                                topList("TOP SONGS", activeStats.topTracks.prefix(3).map { ($0.title, $0.artist) }, accent: accent)
                            }
                            if let albums = activeStats.topAlbums, !albums.isEmpty {
                                topList("TOP ALBUMS", albums.prefix(3).map { ($0.album, $0.artist) }, accent: accent)
                            }
                        }

                        Divider().background(Color.white.opacity(0.08))
                        Button {
                            showHistorySheet = true
                        } label: {
                            HStack(spacing: 12) {
                                Image(systemName: "clock.arrow.circlepath")
                                    .foregroundColor(accent)
                                VStack(alignment: .leading, spacing: 2) {
                                    Text("Full history")
                                        .font(.system(size: 15, weight: .semibold))
                                        .foregroundColor(.white)
                                    Text("Every song you’ve played, newest first.")
                                        .font(.system(size: 12))
                                        .foregroundColor(.gray)
                                }
                                Spacer()
                                Image(systemName: "chevron.right")
                                    .font(.system(size: 13, weight: .semibold))
                                    .foregroundColor(.gray)
                            }
                        }
                        .buttonStyle(.plain)
                    }
                    .padding(16)
                    .obsidianCard(cornerRadius: 20, fill: cardFill)
                }

                // 5. MILESTONES
                VStack(alignment: .leading, spacing: 10) {
                    HStack {
                        sectionLabel("MILESTONES")
                        Spacer()
                        Button("SEE ALL") { showMilestonesSheet = true }
                            .font(.system(size: 11, weight: .bold))
                            .foregroundColor(accent)
                    }

                    if unlocked.isEmpty {
                        Button { showMilestonesSheet = true } label: {
                            HStack(spacing: 12) {
                                Image(systemName: "trophy")
                                    .foregroundColor(accent)
                                VStack(alignment: .leading, spacing: 2) {
                                    Text("No badges yet")
                                        .font(.system(size: 15, weight: .semibold))
                                        .foregroundColor(.white)
                                    Text("Your first one unlocks at 100 songs.")
                                        .font(.system(size: 12))
                                        .foregroundColor(.gray)
                                }
                                Spacer()
                                Image(systemName: "chevron.right")
                                    .font(.system(size: 13))
                                    .foregroundColor(.gray)
                            }
                            .padding(14)
                            .obsidianCard(cornerRadius: 18, fill: cardFill)
                        }
                        .buttonStyle(.plain)
                    } else {
                        ScrollView(.horizontal, showsIndicators: false) {
                            HStack(spacing: 12) {
                                ForEach(unlocked, id: \.id) { m in
                                    VStack(spacing: 6) {
                                        ZStack {
                                            Circle()
                                                .fill(accent.opacity(0.20))
                                                .frame(width: 58, height: 58)
                                                .overlay(Circle().stroke(accent.opacity(0.40), lineWidth: 1))
                                            Image(systemName: "trophy.fill")
                                                .foregroundColor(accent)
                                                .font(.system(size: 22))
                                        }
                                        Text(m.title)
                                            .font(.system(size: 11))
                                            .foregroundColor(.gray)
                                            .lineLimit(2)
                                            .multilineTextAlignment(.center)
                                    }
                                    .frame(width: 76)
                                    .onTapGesture { showMilestonesSheet = true }
                                }
                            }
                        }
                    }
                }

                // 6. ACCOUNTS chips (NO bottom Settings access!)
                VStack(alignment: .leading, spacing: 10) {
                    sectionLabel("ACCOUNTS")
                    ScrollView(.horizontal, showsIndicators: false) {
                        HStack(spacing: 8) {
                            accountChip("Last.fm", connected: app.accountsStatus.lastfmConnected, accent: accent, cardFill: cardFill) { showSourcesSheet = true }
                            accountChip("ListenBrainz", connected: app.accountsStatus.listenbrainzConnected, accent: accent, cardFill: cardFill) { showSourcesSheet = true }
                            accountChip("YouTube", connected: app.accountsStatus.ytmConnected, accent: accent, cardFill: cardFill) { showSourcesSheet = true }
                            accountChip("Spotify", connected: app.accountsStatus.spotifyConnected, accent: accent, cardFill: cardFill) { showSourcesSheet = true }
                        }
                    }
                }
            }
            .padding(.horizontal, 16)
            .padding(.top, 12)
            .padding(.bottom, 165)
        }
        .background(app.accentTheme.backgroundColor.ignoresSafeArea())
        .sheet(isPresented: $showSourcesSheet) {
            SourcesAndAccountsView().environmentObject(app).preferredColorScheme(.dark)
        }
        .sheet(isPresented: $showHistorySheet) {
            NavigationView {
                Group {
                    if app.fullPlayHistory.isEmpty {
                        List(app.recentlyPlayed) { tr in
                            HStack(spacing: 12) {
                                TrackArtworkView(urlString: tr.artworkUri, size: 42, cornerRadius: 8, accent: accent, seed: "\(tr.artist):\(tr.album)")
                                VStack(alignment: .leading, spacing: 2) {
                                    Text(tr.title).foregroundColor(.white).font(.system(size: 14, weight: .semibold)).lineLimit(1)
                                    Text(tr.artist).foregroundColor(.gray).font(.system(size: 12)).lineLimit(1)
                                }
                            }
                            .listRowBackground(app.accentTheme.backgroundColor)
                            .onTapGesture {
                                if let idx = app.recentlyPlayed.firstIndex(where: { $0.id == tr.id }) {
                                    app.playQueue(app.recentlyPlayed, startIndex: idx, source: "History")
                                }
                            }
                        }
                    } else {
                        List(app.fullPlayHistory) { entry in
                            let local = app.tracks.first(where: { $0.id == entry.trackId })
                            HStack(spacing: 12) {
                                TrackArtworkView(urlString: local?.artworkUri ?? entry.artworkUri, size: 42, cornerRadius: 8, accent: accent, seed: "\(entry.artist):\(entry.title)")
                                VStack(alignment: .leading, spacing: 2) {
                                    Text(entry.title).foregroundColor(.white).font(.system(size: 14, weight: .semibold)).lineLimit(1)
                                    Text(entry.artist).foregroundColor(.gray).font(.system(size: 12)).lineLimit(1)
                                }
                                Spacer()
                                Text(Date(timeIntervalSince1970: Double(entry.playedAt) / 1000.0).formatted(date: .abbreviated, time: .shortened))
                                    .font(.system(size: 10, design: .monospaced))
                                    .foregroundColor(.gray)
                            }
                            .listRowBackground(app.accentTheme.backgroundColor)
                            .onTapGesture {
                                if let local {
                                    app.playQueue([local], startIndex: 0, source: "History")
                                }
                            }
                        }
                    }
                }
                .listStyle(.plain)
                .background(app.accentTheme.backgroundColor)
                .navigationTitle("Full History (\(app.fullPlayHistory.count))")
                .navigationBarTitleDisplayMode(.inline)
                .onAppear { app.loadFullPlayHistory() }
            }
            .preferredColorScheme(.dark)
        }
        .sheet(isPresented: $showMilestonesSheet) {
            NavigationView {
                ScrollView {
                    VStack(spacing: 10) {
                        ForEach(milestones, id: \.id) { m in
                            HStack(spacing: 12) {
                                Image(systemName: "trophy.fill")
                                    .foregroundColor(m.unlocked ? accent : .gray)
                                    .font(.system(size: 20))
                                VStack(alignment: .leading, spacing: 2) {
                                    Text(m.title).font(.system(size: 15, weight: .semibold)).foregroundColor(.white)
                                    Text(m.detail).font(.system(size: 12)).foregroundColor(.gray)
                                }
                                Spacer()
                                Text(m.progress)
                                    .font(.system(size: 11, design: .monospaced))
                                    .foregroundColor(m.unlocked ? accent : .gray)
                            }
                            .padding(14)
                            .obsidianCard(cornerRadius: 16, fill: cardFill)
                        }
                    }
                    .padding(16)
                }
                .background(app.accentTheme.backgroundColor.ignoresSafeArea())
                .navigationTitle("Milestones")
                .navigationBarTitleDisplayMode(.inline)
            }
            .preferredColorScheme(.dark)
        }
        .sheet(item: $storyPeriod) { p in
            let s = stats(for: p)
            VStack(alignment: .leading, spacing: 14) {
                Text("\(p.rawValue.uppercased()) RECAP")
                    .font(.system(size: 11, weight: .bold, design: .monospaced))
                    .foregroundColor(accent)
                Text("\(Int(s.totalListeningMinutes.rounded())) minutes")
                    .font(.system(size: 32, weight: .heavy))
                    .foregroundColor(.white)
                Text("\(s.totalPlays) plays · \(s.uniqueArtists) artists · Peak \(formatHour(s.peakHour))")
                    .font(.system(size: 13))
                    .foregroundColor(.gray)
                if !s.topArtists.isEmpty {
                    topList("TOP ARTISTS", s.topArtists.prefix(5).map { ($0.artist, "\($0.playCount) plays") }, accent: accent)
                }
                if !s.topTracks.isEmpty {
                    topList("TOP SONGS", s.topTracks.prefix(5).map { ($0.title, $0.artist) }, accent: accent)
                }
                Spacer()
            }
            .padding(24)
            .frame(maxWidth: .infinity, alignment: .leading)
            .background(app.accentTheme.backgroundColor.ignoresSafeArea())
            .preferredColorScheme(.dark)
        }
        .alert("Edit Profile", isPresented: $showEditProfile) {
            TextField("Display name", text: $nameDraft)
            Button("Save") { app.updateProfileName(nameDraft) }
            Button("Cancel", role: .cancel) {}
        }
    }

    private func sectionLabel(_ text: String) -> some View {
        Text(text)
            .font(.system(size: 11, weight: .semibold, design: .monospaced))
            .tracking(1.0)
            .foregroundColor(.gray)
    }

    private func headerStat(value: String, label: String, cardFill: Color) -> some View {
        VStack(alignment: .leading, spacing: 2) {
            Text(value)
                .font(.system(size: 24, weight: .bold))
                .foregroundColor(.white)
            Text(label)
                .font(.system(size: 9.5, weight: .medium, design: .monospaced))
                .foregroundColor(.gray)
                .lineLimit(1)
        }
        .frame(maxWidth: .infinity, alignment: .leading)
        .padding(.horizontal, 14)
        .padding(.vertical, 12)
        .obsidianCard(cornerRadius: 18, fill: cardFill)
    }

    private func recapStoryCard(period: Period, stats: RecapStats, artUri: String?, accent: Color, cardFill: Color) -> some View {
        let has = stats.totalPlays > 0
        let headline = has ? "\(Int(stats.totalListeningMinutes.rounded())) min" : "Nothing yet"
        let detail = has ? (stats.topArtists.first?.artist ?? "\(stats.totalPlays) plays") : "Play a few songs"
        return ZStack(alignment: .topLeading) {
            if let artUri, let url = URL(string: artUri) {
                AsyncImage(url: url) { phase in
                    if case .success(let image) = phase {
                        image.resizable().scaledToFill()
                    }
                }
                .frame(width: 156, height: 136)
                .clipped()
                LinearGradient(colors: [Color.black.opacity(0.55), Color.black.opacity(0.4), Color.black.opacity(0.88)], startPoint: .top, endPoint: .bottom)
            }
            VStack(alignment: .leading, spacing: 2) {
                HStack {
                    Text(period.rawValue.uppercased())
                        .font(.system(size: 11, weight: .bold, design: .monospaced))
                        .foregroundColor(artUri == nil ? accent : .white)
                    Spacer()
                    Image(systemName: "play.circle.fill")
                        .foregroundColor(artUri == nil ? accent : .white)
                }
                Spacer()
                Text(headline)
                    .font(.system(size: 20, weight: .bold))
                    .foregroundColor(.white)
                    .lineLimit(1)
                Text(detail)
                    .font(.system(size: 12))
                    .foregroundColor(Color.white.opacity(0.78))
                    .lineLimit(1)
            }
            .padding(14)
        }
        .frame(width: 156, height: 136)
        .obsidianCard(cornerRadius: 20, fill: cardFill)
        .onTapGesture { storyPeriod = period }
    }

    private func statFigure(_ value: String, _ label: String) -> some View {
        VStack(alignment: .leading, spacing: 2) {
            Text(value)
                .font(.system(size: 22, weight: .bold))
                .foregroundColor(.white)
            Text(label)
                .font(.system(size: 10, design: .monospaced))
                .foregroundColor(.gray)
        }
    }

    private func topList(_ title: String, _ rows: [(String, String)], accent: Color) -> some View {
        VStack(alignment: .leading, spacing: 6) {
            Text(title)
                .font(.system(size: 10, weight: .semibold, design: .monospaced))
                .foregroundColor(.gray)
            ForEach(Array(rows.enumerated()), id: \.offset) { idx, row in
                HStack(spacing: 8) {
                    Text("\(idx + 1)")
                        .font(.system(size: 12, weight: .semibold, design: .monospaced))
                        .foregroundColor(accent)
                        .frame(width: 18, alignment: .leading)
                    Text(row.0)
                        .font(.system(size: 14, weight: .semibold))
                        .foregroundColor(.white)
                        .lineLimit(1)
                    Spacer()
                    Text(row.1)
                        .font(.system(size: 12))
                        .foregroundColor(.gray)
                        .lineLimit(1)
                }
            }
        }
    }

    private func accountChip(_ label: String, connected: Bool, accent: Color, cardFill: Color, action: @escaping () -> Void) -> some View {
        Button(action: action) {
            HStack(spacing: 7) {
                Circle()
                    .fill(connected ? accent : Color.gray.opacity(0.6))
                    .frame(width: 8, height: 8)
                Text(label)
                    .font(.system(size: 13, weight: .semibold))
                    .foregroundColor(.white)
                Text(connected ? "CONNECTED" : "CONNECT")
                    .font(.system(size: 10, weight: .medium, design: .monospaced))
                    .foregroundColor(connected ? accent : .gray)
            }
            .padding(.horizontal, 13)
            .padding(.vertical, 9)
            .background(cardFill)
            .overlay(Capsule().stroke(connected ? accent.opacity(0.4) : Color.white.opacity(0.1), lineWidth: 1))
            .clipShape(Capsule())
        }
        .buttonStyle(.plain)
    }
}
