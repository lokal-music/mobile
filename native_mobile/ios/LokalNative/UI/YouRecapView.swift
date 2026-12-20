import SwiftUI

struct YouRecapView: View {
    @EnvironmentObject var app: AppState
    var onOpenDevices: () -> Void = {}
    var onOpenSettings: () -> Void = {}
    @State private var showSourcesSheet: Bool = false

    var body: some View {
        let accent = app.accentTheme.primaryColor
        let cardFill = app.accentTheme.cardColor
        let maxHour = max(1, Int(app.recap.hourlyClock.max() ?? 1))
        let maxArtistPlays = max(UInt64(1), app.recap.topArtists.map(\.playCount).max() ?? 1)

        ScrollView(showsIndicators: false) {
            VStack(alignment: .leading, spacing: 16) {
                HStack {
                    VStack(alignment: .leading, spacing: 2) {
                        Text("Profile & Activity")
                            .font(.system(size: 12))
                            .foregroundColor(Color(red: 0.60, green: 0.62, blue: 0.70))
                        Text("You")
                            .font(.system(size: 30, weight: .bold))
                            .foregroundColor(.white)
                    }
                    Spacer()
                    Button(action: onOpenDevices) {
                        HStack(spacing: 6) {
                            Circle()
                                .fill(app.remoteState.connected ? Color.green : (!app.discoveredDevices.isEmpty ? accent : Color.gray.opacity(0.6)))
                                .frame(width: 7, height: 7)
                            Image(systemName: "hifispeaker.2.fill")
                                .font(.system(size: 12, weight: .semibold))
                            Text(app.remoteState.connected ? String(app.remoteState.deviceName.prefix(10)) : "Link")
                                .font(.system(size: 11, weight: .bold))
                        }
                        .foregroundColor(.white)
                        .padding(.horizontal, 12)
                        .padding(.vertical, 8)
                        .liquidGlass(cornerRadius: 20, highlight: app.remoteState.connected ? .green : nil)
                    }
                    .buttonStyle(.plain)

                    Button(action: onOpenSettings) {
                        Image(systemName: "gearshape.fill")
                            .font(.system(size: 18))
                            .foregroundColor(Color(red: 0.65, green: 0.67, blue: 0.75))
                            .frame(width: 38, height: 38)
                            .background(cardFill)
                            .clipShape(Circle())
                    }
                    .buttonStyle(.plain)
                }

                // Listening Recap card
                VStack(alignment: .leading, spacing: 14) {
                    HStack {
                        Text("LISTENING RECAP")
                            .font(.system(size: 10, weight: .heavy))
                            .tracking(1.1)
                            .foregroundColor(accent)
                        Spacer()
                        Text("RUST SQLITE")
                            .font(.system(size: 10, weight: .bold))
                            .foregroundColor(.gray)
                    }

                    HStack {
                        metric("Plays", "\(app.recap.totalPlays)")
                        Spacer()
                        metric("Minutes", String(format: "%.0f", app.recap.totalListeningMinutes))
                        Spacer()
                        metric("Artists", "\(app.recap.uniqueArtists)")
                        Spacer()
                        metric("Tracks", "\(app.recap.uniqueTracks)")
                    }

                    if !app.recap.topArtists.isEmpty {
                        Divider().background(Color.white.opacity(0.08))
                        Text("Top Artists")
                            .font(.system(size: 15, weight: .bold))
                            .foregroundColor(.white)

                        VStack(spacing: 10) {
                            ForEach(Array(app.recap.topArtists.prefix(5).enumerated()), id: \.offset) { idx, artist in
                                let ratio = max(0.12, Double(artist.playCount) / Double(maxArtistPlays))
                                VStack(alignment: .leading, spacing: 4) {
                                    HStack {
                                        Text("\(idx + 1). \(artist.artist)")
                                            .font(.system(size: 13, weight: .semibold))
                                            .foregroundColor(.white)
                                            .lineLimit(1)
                                        Spacer()
                                        Text("\(artist.playCount) plays")
                                            .font(.system(size: 11).monospacedDigit())
                                            .foregroundColor(.gray)
                                    }
                                    GeometryReader { geo in
                                        ZStack(alignment: .leading) {
                                            Capsule().fill(Color.white.opacity(0.07))
                                            Capsule()
                                                .fill(idx == 0 ? accent : app.accentTheme.secondaryColor.opacity(0.8))
                                                .frame(width: geo.size.width * ratio)
                                        }
                                    }
                                    .frame(height: 6)
                                }
                            }
                        }
                    }

                    Divider().background(Color.white.opacity(0.08))
                    HStack {
                        Text("24-Hour Listening Clock")
                            .font(.system(size: 15, weight: .bold))
                            .foregroundColor(.white)
                        Spacer()
                        Text("0h – 23h")
                            .font(.system(size: 11))
                            .foregroundColor(.gray)
                    }

                    HStack(alignment: .bottom, spacing: 3) {
                        ForEach(0..<24, id: \.self) { hour in
                            let count = hour < app.recap.hourlyClock.count ? Int(app.recap.hourlyClock[hour]) : 0
                            let frac = max(0.08, Double(count) / Double(maxHour))
                            RoundedRectangle(cornerRadius: 3)
                                .fill(count > 0 ? accent : Color.white.opacity(0.08))
                                .frame(height: 54.0 * frac)
                        }
                    }
                    .frame(height: 56, alignment: .bottom)
                }
                .padding(18)
                .obsidianCard(cornerRadius: 24, highlight: accent, fill: cardFill)

                // Quick shortcuts
                Button {
                    showSourcesSheet = true
                } label: {
                    shortcutRow(
                        icon: "cloud.fill",
                        title: "Accounts, Sources & Servers",
                        subtitle: "YouTube Music, Spotify, Last.fm, ListenBrainz, Kouzu, Subsonic/Jellyfin/WebDAV & Radio",
                        accent: accent
                    )
                }
                .buttonStyle(.plain)

                Button(action: onOpenDevices) {
                    shortcutRow(
                        icon: "hifispeaker.2.fill",
                        title: "Devices & Lokal Link",
                        subtitle: app.remoteState.connected ? "Connected to \(app.remoteState.deviceName)" : "Discover desktop peers on your Wi-Fi",
                        accent: accent
                    )
                }
                .buttonStyle(.plain)

                Button(action: onOpenSettings) {
                    shortcutRow(
                        icon: "slider.horizontal.3",
                        title: "Settings & Appearance",
                        subtitle: "Themes, artwork style, lyrics, speed & sleep timer",
                        accent: accent
                    )
                }
                .buttonStyle(.plain)
            }
            .padding(.horizontal, 16)
            .padding(.top, 12)
            .padding(.bottom, 165)
        }
        .background(app.accentTheme.backgroundColor.ignoresSafeArea())
        .sheet(isPresented: $showSourcesSheet) {
            SourcesAndAccountsView()
                .environmentObject(app)
                .preferredColorScheme(.dark)
        }
    }

    private func metric(_ label: String, _ value: String) -> some View {
        VStack(spacing: 2) {
            Text(value)
                .font(.system(size: 20, weight: .bold).monospacedDigit())
                .foregroundColor(.white)
            Text(label)
                .font(.system(size: 11))
                .foregroundColor(.gray)
        }
    }

    private func shortcutRow(icon: String, title: String, subtitle: String, accent: Color) -> some View {
        HStack(spacing: 12) {
            ZStack {
                RoundedRectangle(cornerRadius: 12, style: .continuous)
                    .fill(accent.opacity(0.14))
                    .frame(width: 40, height: 40)
                Image(systemName: icon)
                    .foregroundColor(accent)
            }
            VStack(alignment: .leading, spacing: 2) {
                Text(title)
                    .font(.system(size: 15, weight: .semibold))
                    .foregroundColor(.white)
                Text(subtitle)
                    .font(.system(size: 12))
                    .foregroundColor(.gray)
                    .lineLimit(1)
            }
            Spacer()
            Image(systemName: "chevron.right")
                .font(.system(size: 13, weight: .semibold))
                .foregroundColor(.gray)
        }
        .padding(14)
        .obsidianCard(cornerRadius: 20, fill: app.accentTheme.cardColor)
    }
}
