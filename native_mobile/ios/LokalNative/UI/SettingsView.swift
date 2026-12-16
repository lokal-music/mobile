import SwiftUI

struct SettingsView: View {
    @EnvironmentObject var app: AppState

    var body: some View {
        let accent = app.accentTheme.primaryColor
        let maxHour = max(1, Int(app.recap.hourlyClock.max() ?? 1))

        ScrollView {
            VStack(alignment: .leading, spacing: 16) {
                Text("Settings & Recap")
                    .font(.system(size: 28, weight: .bold))
                    .foregroundColor(.white)

                // Listening Recap (Rust SQLite)
                VStack(alignment: .leading, spacing: 12) {
                    Text("LISTENING RECAP")
                        .font(.system(size: 11, weight: .bold))
                        .foregroundColor(accent)
                    HStack {
                        recapMetric("Plays", "\(app.recap.totalPlays)")
                        Spacer()
                        recapMetric("Minutes", String(format: "%.1f", app.recap.totalListeningMinutes))
                        Spacer()
                        recapMetric("Artists", "\(app.recap.uniqueArtists)")
                        Spacer()
                        recapMetric("Tracks", "\(app.recap.uniqueTracks)")
                    }

                    Text("24-Hour Listening Clock")
                        .font(.system(size: 12))
                        .foregroundColor(.gray)

                    HStack(alignment: .bottom, spacing: 3) {
                        ForEach(0..<24, id: \.self) { hour in
                            let count = hour < app.recap.hourlyClock.count ? Int(app.recap.hourlyClock[hour]) : 0
                            let frac = max(0.08, Double(count) / Double(maxHour))
                            RoundedRectangle(cornerRadius: 3)
                                .fill(count > 0 ? accent : Color.white.opacity(0.08))
                                .frame(height: 52.0 * frac)
                        }
                    }
                    .frame(height: 54, alignment: .bottom)

                    if !app.recap.topArtists.isEmpty {
                        Text("Top Artists")
                            .font(.system(size: 14, weight: .semibold))
                            .foregroundColor(.white)
                        ForEach(Array(app.recap.topArtists.prefix(3).enumerated()), id: \.offset) { idx, artist in
                            Text("\(idx + 1). \(artist.artist) — \(artist.playCount) plays")
                                .font(.system(size: 12))
                                .foregroundColor(.gray)
                        }
                    }
                }
                .padding(16)
                .obsidianGlass(cornerRadius: 22, highlight: accent)

                // Theme Switcher
                VStack(alignment: .leading, spacing: 12) {
                    Text("Obsidian Accent Theme")
                        .font(.system(size: 16, weight: .bold))
                        .foregroundColor(.white)
                    HStack {
                        ForEach(AccentTheme.allCases) { theme in
                            VStack(spacing: 5) {
                                Circle()
                                    .fill(theme.primaryColor)
                                    .frame(width: 32, height: 32)
                                    .overlay(
                                        Circle().stroke(Color.white, lineWidth: app.accentTheme == theme ? 3 : 0.5)
                                    )
                                Text(theme.label.components(separatedBy: " ").last ?? theme.label)
                                    .font(.system(size: 10))
                                    .foregroundColor(app.accentTheme == theme ? accent : .gray)
                            }
                            .frame(maxWidth: .infinity)
                            .onTapGesture { app.setAccentTheme(theme) }
                        }
                    }
                }
                .padding(16)
                .obsidianGlass(cornerRadius: 20)

                // Playback Speed
                VStack(alignment: .leading, spacing: 10) {
                    Text(String(format: "Playback Speed (%.2fx)", app.playbackSpeed))
                        .font(.system(size: 16, weight: .bold))
                        .foregroundColor(.white)
                    HStack(spacing: 8) {
                        ForEach([Float(0.75), 1.0, 1.25, 1.5, 2.0], id: \.self) { spd in
                            Button {
                                app.setPlaybackSpeed(spd)
                            } label: {
                                Text("\(spd, specifier: "%.2g")x")
                                    .font(.system(size: 12, weight: .bold))
                                    .foregroundColor(abs(app.playbackSpeed - spd) < 0.01 ? .black : .white)
                                    .frame(maxWidth: .infinity)
                                    .padding(.vertical, 8)
                                    .background(abs(app.playbackSpeed - spd) < 0.01 ? accent : Color.white.opacity(0.08))
                                    .cornerRadius(10)
                            }
                        }
                    }
                }
                .padding(16)
                .obsidianGlass(cornerRadius: 20)

                // Opt-in Lyrics & Honest Audio Signal Path
                VStack(alignment: .leading, spacing: 12) {
                    Toggle("Opt-In Online Lyrics Auto-Fetch", isOn: Binding(
                        get: { app.lyricsAutoFetch },
                        set: { app.setLyricsAutoFetch($0) }
                    ))
                    .tint(accent)
                    .foregroundColor(.white)

                    Divider().background(Color.white.opacity(0.1))

                    Text("Honest Audio Signal Path Policy")
                        .font(.system(size: 14, weight: .bold))
                        .foregroundColor(.orange)
                    Text("Lokal Native iOS plays through AVFoundation & the iOS CoreAudio AVAudioSession mixer. OS-mixed or DSP/speed-processed output is honestly labeled Non-Bit-Perfect. Exclusive hardware USB DAC transport is never mocked.")
                        .font(.system(size: 12))
                        .foregroundColor(.gray)
                }
                .padding(16)
                .obsidianGlass(cornerRadius: 20)

                // About
                VStack(alignment: .leading, spacing: 4) {
                    Text("Lokal Native 1.0.0")
                        .font(.system(size: 17, weight: .bold))
                        .foregroundColor(accent)
                    Text("Rust Core \(LokalCoreBridge.shared.version()) • Native SwiftUI + AVFoundation")
                        .font(.system(size: 12))
                        .foregroundColor(.gray)
                    Text("License: GPL-3.0 • Bundle ID: app.lokal.mobile.native")
                        .font(.system(size: 12))
                        .foregroundColor(.gray)
                }
                .padding(16)
                .frame(maxWidth: .infinity, alignment: .leading)
                .obsidianGlass(cornerRadius: 20)
            }
            .padding(.horizontal, 16)
            .padding(.top, 12)
            .padding(.bottom, 130)
        }
        .background(app.accentTheme.backgroundColor.ignoresSafeArea())
    }

    private func recapMetric(_ label: String, _ value: String) -> some View {
        VStack(spacing: 2) {
            Text(value).font(.system(size: 18, weight: .bold)).foregroundColor(.white)
            Text(label).font(.system(size: 11)).foregroundColor(.gray)
        }
    }
}
