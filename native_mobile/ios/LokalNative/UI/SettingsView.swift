import SwiftUI
import UIKit

private struct ExportedLogFile: Identifiable {
    let id = UUID()
    let url: URL
}

private struct LogShareSheet: UIViewControllerRepresentable {
    let url: URL

    func makeUIViewController(context: Context) -> UIActivityViewController {
        UIActivityViewController(activityItems: [url], applicationActivities: nil)
    }

    func updateUIViewController(_ uiViewController: UIActivityViewController, context: Context) {}
}

struct SettingsView: View {
    @EnvironmentObject var app: AppState
    @Environment(\.dismiss) private var dismiss
    @State private var showSourcesSheet: Bool = false
    @State private var hasCrashReport: Bool = DiagnosticsLogger.shared.hasCrashReport
    @State private var exportedLogItem: ExportedLogFile? = nil
    @State private var logsStatusNote: String? = nil

    var body: some View {
        let accent = app.accentTheme.primaryColor
        let cardFill = app.accentTheme.cardColor
        let maxHour = max(1, Int(app.recap.hourlyClock.max() ?? 1))
        let maxArtistPlays = max(UInt64(1), app.recap.topArtists.map { $0.playCount }.max() ?? 1)

        VStack(spacing: 0) {
            HStack(spacing: 12) {
                LokalGlassCircleButton(systemName: "chevron.down", iconSize: 17) {
                    dismiss()
                }
                Text("Settings")
                    .font(.system(size: 22, weight: .bold))
                    .foregroundColor(.white)
                Spacer()
            }
            .frame(height: 44)
            .padding(.horizontal, 16)
            .padding(.top, 12)
            .padding(.bottom, 6)

            ScrollView(showsIndicators: false) {
                VStack(alignment: .leading, spacing: 16) {

                // Visual Listening Recap Card (Total Plays, Minutes, Artists, Ranked Bars & 24h Clock)
                VStack(alignment: .leading, spacing: 14) {
                    HStack {
                        Text("LISTENING RECAP")
                            .font(.system(size: 10, weight: .heavy))
                            .tracking(1.1)
                            .foregroundColor(accent)
                        Spacer()
                        Text("RUST SQLITE")
                            .font(.system(size: 10, weight: .bold))
                            .foregroundColor(Color(red: 0.45, green: 0.47, blue: 0.56))
                    }

                    HStack {
                        recapMetric("Plays", "\(app.recap.totalPlays)")
                        Spacer()
                        recapMetric("Minutes", String(format: "%.1f", app.recap.totalListeningMinutes))
                        Spacer()
                        recapMetric("Artists", "\(app.recap.uniqueArtists)")
                        Spacer()
                        recapMetric("Tracks", "\(app.recap.uniqueTracks)")
                    }

                    if !app.recap.topArtists.isEmpty {
                        Divider().background(Color.white.opacity(0.08))
                        Text("Top Artists")
                            .font(.system(size: 14, weight: .bold))
                            .foregroundColor(.white)

                        VStack(spacing: 10) {
                            ForEach(Array(app.recap.topArtists.prefix(4).enumerated()), id: \.offset) { idx, artist in
                                let ratio = max(0.12, Double(artist.playCount) / Double(maxArtistPlays))
                                VStack(alignment: .leading, spacing: 4) {
                                    HStack {
                                        Text("\(idx + 1). \(artist.artist)")
                                            .font(.system(size: 13, weight: .semibold))
                                            .foregroundColor(.white)
                                            .lineLimit(1)
                                        Spacer()
                                        Text("\(artist.playCount) plays · \(Int(artist.listeningMinutes))m")
                                            .font(.system(size: 11).monospacedDigit())
                                            .foregroundColor(.gray)
                                    }
                                    GeometryReader { geo in
                                        ZStack(alignment: .leading) {
                                            Capsule().fill(Color.white.opacity(0.07))
                                            Capsule()
                                                .fill(idx == 0 ? accent : app.accentTheme.secondaryColor.opacity(0.78))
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
                            .font(.system(size: 14, weight: .bold))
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

                // Visual Theme & Accent Swatch Picker
                VStack(alignment: .leading, spacing: 12) {
                    Text("Accent Theme")
                        .font(.system(size: 16, weight: .bold))
                        .foregroundColor(.white)
                    HStack(spacing: 6) {
                        ForEach(AccentTheme.allCases) { theme in
                            let selected = app.accentTheme == theme
                            VStack(spacing: 6) {
                                Circle()
                                    .fill(theme.primaryColor)
                                    .frame(width: 34, height: 34)
                                    .overlay(
                                        Circle().stroke(Color.white, lineWidth: selected ? 3 : 0.6)
                                    )
                                Text(theme.shortLabel)
                                    .font(.system(size: 10, weight: selected ? .bold : .medium))
                                    .foregroundColor(selected ? accent : .gray)
                            }
                            .frame(maxWidth: .infinity)
                            .padding(.vertical, 8)
                            .background(selected ? Color.white.opacity(0.06) : Color.clear)
                            .cornerRadius(12)
                            .onTapGesture { app.setAccentTheme(theme) }
                        }
                    }
                }
                .padding(16)
                .obsidianCard(cornerRadius: 20, fill: cardFill)

                // Now Playing Appearance (clean parity with Flutter, no Moving Canvas)
                VStack(alignment: .leading, spacing: 12) {
                    Text("Now Playing")
                        .font(.system(size: 16, weight: .bold))
                        .foregroundColor(.white)

                    Toggle(isOn: Binding(
                        get: { app.artworkStyle == .fullscreenCover },
                        set: { app.setArtworkStyle($0 ? .fullscreenCover : .cover) }
                    )) {
                        VStack(alignment: .leading, spacing: 2) {
                            Text("Fullscreen Cover Mode")
                                .font(.system(size: 15, weight: .semibold))
                                .foregroundColor(.white)
                            Text("Edge-to-edge poster art with mirror blur behind controls")
                                .font(.system(size: 11))
                                .foregroundColor(.gray)
                        }
                    }
                    .tint(accent)

                    Divider().background(Color.white.opacity(0.08))

                    Toggle(isOn: Binding(
                        get: { app.artworkStyle == .rotatingCD },
                        set: { app.setArtworkStyle($0 ? .rotatingCD : .cover) }
                    )) {
                        VStack(alignment: .leading, spacing: 2) {
                            Text("Rotating CD Artwork")
                                .font(.system(size: 15, weight: .semibold))
                                .foregroundColor(.white)
                            Text("Lokal Desktop-style spinning disc during playback")
                                .font(.system(size: 11))
                                .foregroundColor(.gray)
                        }
                    }
                    .tint(accent)
                }
                .padding(16)
                .obsidianCard(cornerRadius: 20, fill: cardFill)

                // Smart Shuffle Engine & Cooldown Reset
                VStack(alignment: .leading, spacing: 10) {
                    HStack(spacing: 8) {
                        Image(systemName: "shuffle")
                            .foregroundColor(accent)
                        Text("Smart Continuous Shuffle")
                            .font(.system(size: 16, weight: .bold))
                            .foregroundColor(.white)
                    }
                    Text("Adaptive exponential-race weighting scales cooldown to your library size (up to 60 songs) with O(N) artist de-clumping and instant skip cooldown.")
                        .font(.system(size: 12))
                        .foregroundColor(Color(red: 0.58, green: 0.60, blue: 0.68))
                    HStack {
                        Text(app.shuffleStatusMessage ?? (app.shuffleEnabled ? "Status: Active" : "Status: Ready"))
                            .font(.system(size: 12, weight: .semibold))
                            .foregroundColor(.cyan)
                        Spacer()
                        Button {
                            app.resetShuffleCooldown()
                        } label: {
                            Label("Reset Cooldown", systemImage: "arrow.counterclockwise")
                                .font(.system(size: 12, weight: .semibold))
                                .foregroundColor(.white)
                                .padding(.horizontal, 12)
                                .padding(.vertical, 7)
                                .background(Color.white.opacity(0.08))
                                .overlay(Capsule().stroke(Color.white.opacity(0.16), lineWidth: 1))
                                .clipShape(Capsule())
                        }
                        .buttonStyle(.plain)
                    }
                }
                .padding(16)
                .obsidianCard(cornerRadius: 20, fill: cardFill)

                // Playback Speed & Sleep Timer
                VStack(alignment: .leading, spacing: 12) {
                    Text(String(format: "Playback Speed (%.2fx)", app.playbackSpeed))
                        .font(.system(size: 16, weight: .bold))
                        .foregroundColor(.white)
                    HStack(spacing: 6) {
                        ForEach([Float(0.5), 0.75, 1.0, 1.25, 1.5, 2.0], id: \.self) { spd in
                            let selected = abs(app.playbackSpeed - spd) < 0.01
                            Button {
                                app.setPlaybackSpeed(spd)
                            } label: {
                                Text(String(format: "%.2g×", spd))
                                    .font(.system(size: 11, weight: .bold))
                                    .foregroundColor(selected ? Color(red: 0.04, green: 0.04, blue: 0.06) : .white)
                                    .frame(maxWidth: .infinity)
                                    .padding(.vertical, 8)
                                    .background(selected ? accent : app.accentTheme.elevatedColor)
                                    .cornerRadius(10)
                            }
                            .buttonStyle(.plain)
                        }
                    }

                    Divider().background(Color.white.opacity(0.08))

                    let timerText = app.sleepTimerRemainingSec.map { "\($0 / 60)m \($0 % 60)s remaining" } ?? "Off"
                    Text("Sleep Timer (\(timerText))")
                        .font(.system(size: 15, weight: .bold))
                        .foregroundColor(.white)
                    let sleepOpts: [(label: String, mins: Int?)] = [("Off", nil), ("15m", 15), ("30m", 30), ("60m", 60)]
                    HStack(spacing: 8) {
                        ForEach(sleepOpts, id: \.label) { opt in
                            let selected = (opt.mins == nil && app.sleepTimerRemainingSec == nil)
                            Button {
                                app.setSleepTimerMinutes(opt.mins)
                            } label: {
                                Text(opt.label)
                                    .font(.system(size: 12, weight: .bold))
                                    .foregroundColor(selected ? Color(red: 0.04, green: 0.04, blue: 0.06) : .white)
                                    .frame(maxWidth: .infinity)
                                    .padding(.vertical, 8)
                                    .background(selected ? accent : app.accentTheme.elevatedColor)
                                    .cornerRadius(10)
                            }
                            .buttonStyle(.plain)
                        }
                    }
                }
                .padding(16)
                .obsidianCard(cornerRadius: 20, fill: cardFill)

                // Opt-in Online Lyrics, Lokal Link Auto-Discovery & Honest Signal Path Policy
                VStack(alignment: .leading, spacing: 12) {
                    Button {
                        showSourcesSheet = true
                    } label: {
                        HStack {
                            VStack(alignment: .leading, spacing: 2) {
                                Text("Accounts, Sources & Servers")
                                    .font(.system(size: 15, weight: .semibold))
                                    .foregroundColor(.white)
                                Text("ListenBrainz, Last.fm, Spotify, YouTube Music, Kouzu, Subsonic/Jellyfin/WebDAV & Radio")
                                    .font(.system(size: 11))
                                    .foregroundColor(.gray)
                            }
                            Spacer()
                            Image(systemName: "chevron.right")
                                .font(.system(size: 13, weight: .semibold))
                                .foregroundColor(.gray)
                        }
                    }
                    .buttonStyle(.plain)

                    Divider().background(Color.white.opacity(0.08))

                    Toggle(isOn: Binding(get: { app.lyricsAutoFetch }, set: { app.setLyricsAutoFetch($0) })) {
                        VStack(alignment: .leading, spacing: 2) {
                            Text("Auto-Fetch Synced Lyrics")
                                .font(.system(size: 15, weight: .semibold))
                                .foregroundColor(.white)
                            Text("Opt-in lookup via BetterLyrics TTML / LyricsPlus / LRCLIB")
                                .font(.system(size: 11))
                                .foregroundColor(.gray)
                        }
                    }
                    .tint(accent)

                    Divider().background(Color.white.opacity(0.08))

                    Toggle(isOn: Binding(get: { app.linkAutoDiscovery }, set: { app.setLinkAutoDiscovery($0) })) {
                        VStack(alignment: .leading, spacing: 2) {
                            Text("Lokal Link LAN Auto-Discovery")
                                .font(.system(size: 15, weight: .semibold))
                                .foregroundColor(.white)
                            Text("Listen for Lokal Desktop UDP beacons on port 47832")
                                .font(.system(size: 11))
                                .foregroundColor(.gray)
                        }
                    }
                    .tint(accent)

                    Divider().background(Color.white.opacity(0.08))

                    Toggle(isOn: Binding(get: { app.invertTrackSwipe }, set: { app.setInvertTrackSwipe($0) })) {
                        VStack(alignment: .leading, spacing: 2) {
                            Text("Invert Track Swipe Actions")
                                .font(.system(size: 15, weight: .semibold))
                                .foregroundColor(.white)
                            Text("Default: swipe left to Add to Queue, right to Play Next")
                                .font(.system(size: 11))
                                .foregroundColor(.gray)
                        }
                    }
                    .tint(accent)

                    Divider().background(Color.white.opacity(0.08))

                    Text("Honest Signal Path Policy")
                        .font(.system(size: 14, weight: .bold))
                        .foregroundColor(.orange)
                    Text("Lokal Native iOS plays through AVFoundation & the iOS CoreAudio AVAudioSession mixer. OS-mixed or DSP/speed-processed output is always honestly labeled Non-Bit-Perfect. Exclusive hardware USB DAC transport is never mocked.")
                        .font(.system(size: 12))
                        .foregroundColor(.gray)
                }
                .padding(16)
                .obsidianCard(cornerRadius: 20, fill: cardFill)

                // About & Diagnostics
                VStack(alignment: .leading, spacing: 8) {
                    Text("Lokal Native 3.11.1")
                        .font(.system(size: 18, weight: .bold))
                        .foregroundColor(accent)
                    Text("Rust Core \(LokalCoreBridge.shared.version()) · Native SwiftUI + AVFoundation")
                        .font(.system(size: 12))
                        .foregroundColor(.gray)
                    Text("License: GPL-3.0 · Bundle ID: app.lokal.mobile.native")
                        .font(.system(size: 12))
                        .foregroundColor(.gray)

                    Divider().background(Color.white.opacity(0.08)).padding(.vertical, 4)

                    HStack(spacing: 6) {
                        Image(systemName: "ladybug.fill")
                            .font(.system(size: 13))
                            .foregroundColor(accent)
                        Text("Diagnostics & Crash Logs")
                            .font(.system(size: 14, weight: .semibold))
                            .foregroundColor(.white)
                    }

                    if hasCrashReport {
                        HStack(spacing: 6) {
                            Image(systemName: "exclamationmark.triangle.fill")
                                .font(.system(size: 12))
                                .foregroundColor(.orange)
                            Text("Previous crash report captured")
                                .font(.system(size: 12, weight: .medium))
                                .foregroundColor(.orange)
                        }
                        .padding(.horizontal, 10)
                        .padding(.vertical, 6)
                        .background(Color.orange.opacity(0.14))
                        .overlay(RoundedRectangle(cornerRadius: 8, style: .continuous).stroke(Color.orange.opacity(0.45), lineWidth: 1))
                        .cornerRadius(8)
                    }

                    VStack(spacing: 8) {
                        Button {
                            if let url = DiagnosticsLogger.shared.exportToTempFile(stateSummary: buildStateSummary()) {
                                exportedLogItem = ExportedLogFile(url: url)
                            } else {
                                logsStatusNote = "Failed to export logs"
                            }
                        } label: {
                            Text("Export Logs (.txt)")
                                .font(.system(size: 13, weight: .bold))
                                .foregroundColor(.black)
                                .frame(maxWidth: .infinity)
                                .padding(.vertical, 10)
                                .background(accent)
                                .clipShape(Capsule())
                        }
                        .buttonStyle(.plain)

                        HStack(spacing: 8) {
                            Button {
                                let report = DiagnosticsLogger.shared.buildExportReport(stateSummary: buildStateSummary())
                                UIPasteboard.general.string = String(report.suffix(120_000))
                                logsStatusNote = "Copied to clipboard"
                            } label: {
                                Text("Copy Logs")
                                    .font(.system(size: 13, weight: .semibold))
                                    .foregroundColor(.white)
                                    .frame(maxWidth: .infinity)
                                    .padding(.vertical, 9)
                                    .background(Color.white.opacity(0.08))
                                    .overlay(Capsule().stroke(Color.white.opacity(0.16), lineWidth: 1))
                                    .clipShape(Capsule())
                            }
                            .buttonStyle(.plain)

                            Button {
                                DiagnosticsLogger.shared.clearLogs()
                                hasCrashReport = false
                                logsStatusNote = "Logs cleared"
                            } label: {
                                Text("Clear")
                                    .font(.system(size: 13, weight: .medium))
                                    .foregroundColor(.gray)
                                    .frame(maxWidth: .infinity)
                                    .padding(.vertical, 9)
                                    .background(Color.white.opacity(0.05))
                                    .overlay(Capsule().stroke(Color.white.opacity(0.12), lineWidth: 1))
                                    .clipShape(Capsule())
                            }
                            .buttonStyle(.plain)
                        }
                    }

                    if let note = logsStatusNote {
                        Text(note)
                            .font(.system(size: 11))
                            .foregroundColor(accent)
                    }
                }
                .padding(16)
                .frame(maxWidth: .infinity, alignment: .leading)
                .obsidianCard(cornerRadius: 20, fill: cardFill)
            }
            .padding(.horizontal, 16)
            .padding(.top, 8)
            .padding(.bottom, 165)
            }
        }
        .background(app.accentTheme.backgroundColor.ignoresSafeArea())
        .sheet(isPresented: $showSourcesSheet) {
            SourcesAndAccountsView()
                .environmentObject(app)
                .preferredColorScheme(.dark)
        }
        .sheet(item: $exportedLogItem) { item in
            LogShareSheet(url: item.url)
        }
    }

    private func buildStateSummary() -> String {
        var lines: [String] = [
            "Playing: \(app.isPlaying) | Queue: \(app.queue.count) | Index: \(app.currentIndex)",
            "Output: \(app.activeOutputDeviceName)"
        ]
        if let t = app.currentTrack {
            lines.append("Track: \(t.title) — \(t.artist) | codec=\(t.codec) quality=\(t.qualityTier) remote=\(t.isRemoteStream)")
            lines.append("Artwork: \(DiagnosticsLogger.shared.redactUri(t.artworkUri))")
        } else {
            lines.append("Track: <none>")
        }
        if let err = app.playbackError, !err.isEmpty {
            lines.append("Last playbackError: \(err)")
        }
        return lines.joined(separator: "\n")
    }

    private func recapMetric(_ label: String, _ value: String) -> some View {
        VStack(spacing: 2) {
            Text(value)
                .font(.system(size: 18, weight: .bold).monospacedDigit())
                .foregroundColor(.white)
            Text(label)
                .font(.system(size: 11))
                .foregroundColor(.gray)
        }
    }
}
