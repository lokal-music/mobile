import SwiftUI

struct HomeView: View {
    @EnvironmentObject var app: AppState
    let onOpenDevices: () -> Void
    @State private var showImporter = false

    private var greeting: String {
        let hour = Calendar.current.component(.hour, from: Date())
        switch hour {
        case 5..<12: return "Good Morning"
        case 12..<17: return "Good Afternoon"
        case 17..<22: return "Good Evening"
        default: return "Late Night Session"
        }
    }

    var body: some View {
        let accent = app.accentTheme.primaryColor
        ScrollView {
            VStack(alignment: .leading, spacing: 20) {
                // Header
                HStack {
                    VStack(alignment: .leading, spacing: 2) {
                        Text(greeting)
                            .font(.system(size: 28, weight: .bold))
                            .foregroundColor(.white)
                        Text("\(app.tracks.count) local tracks • Rust SQLite WAL")
                            .font(.system(size: 13))
                            .foregroundColor(.gray)
                    }
                    Spacer()
                    Button(action: onOpenDevices) {
                        HStack(spacing: 6) {
                            Circle()
                                .fill(app.remoteState.connected ? Color.green : Color.cyan)
                                .frame(width: 8, height: 8)
                            Image(systemName: "hifispeaker.2")
                                .font(.system(size: 13, weight: .semibold))
                            Text(app.remoteState.connected ? String(app.remoteState.deviceName.prefix(10)) : "Link")
                                .font(.system(size: 12, weight: .bold))
                        }
                        .foregroundColor(.white)
                        .padding(.horizontal, 12)
                        .padding(.vertical, 8)
                        .obsidianGlass(cornerRadius: 20, highlight: app.remoteState.connected ? accent : nil)
                    }
                }

                // Empty library onboarding
                if app.tracks.isEmpty {
                    VStack(alignment: .leading, spacing: 12) {
                        Image(systemName: "waveform.circle.fill")
                            .font(.system(size: 36))
                            .foregroundColor(accent)
                        Text("Import or Scan Local Audio")
                            .font(.system(size: 19, weight: .bold))
                            .foregroundColor(.white)
                        Text("Drop FLAC, ALAC, WAV, or MP3 files into Files → Lokal Native, import from Files app, or connect to Lokal Desktop over LAN for instant Handoff.")
                            .font(.system(size: 13))
                            .foregroundColor(.gray)
                        HStack(spacing: 10) {
                            Button {
                                showImporter = true
                            } label: {
                                Label("Import Files", systemImage: "folder.badge.plus")
                                    .font(.system(size: 14, weight: .bold))
                                    .foregroundColor(.black)
                                    .padding(.horizontal, 16)
                                    .padding(.vertical, 10)
                                    .background(accent)
                                    .cornerRadius(12)
                            }
                            Button {
                                app.scanDocumentsLibrary()
                            } label: {
                                Text("Scan Docs")
                                    .font(.system(size: 14, weight: .semibold))
                                    .foregroundColor(.white)
                                    .padding(.horizontal, 14)
                                    .padding(.vertical, 10)
                                    .obsidianGlass(cornerRadius: 12)
                            }
                        }
                        if let status = app.scanStatus {
                            Text(status)
                                .font(.system(size: 12))
                                .foregroundColor(.cyan)
                        }
                    }
                    .padding(18)
                    .obsidianGlass(cornerRadius: 22, highlight: accent)
                }

                // Personal Mixes
                if !app.smartMixes.isEmpty {
                    VStack(alignment: .leading, spacing: 12) {
                        Text("Personal Mixes")
                            .font(.system(size: 19, weight: .bold))
                            .foregroundColor(.white)
                        ScrollView(.horizontal, showsIndicators: false) {
                            HStack(spacing: 12) {
                                ForEach(app.smartMixes) { mix in
                                    VStack(alignment: .leading, spacing: 8) {
                                        Text(mix.title)
                                            .font(.system(size: 16, weight: .bold))
                                            .foregroundColor(.white)
                                        Text(mix.subtitle)
                                            .font(.system(size: 12))
                                            .foregroundColor(.gray)
                                            .lineLimit(2)
                                        Spacer()
                                        HStack {
                                            Text("\(mix.tracks.count) tracks")
                                                .font(.system(size: 11, weight: .bold))
                                                .foregroundColor(accent)
                                            Spacer()
                                            Image(systemName: "play.circle.fill")
                                                .font(.system(size: 28))
                                                .foregroundColor(accent)
                                        }
                                    }
                                    .padding(14)
                                    .frame(width: 196, height: 132)
                                    .obsidianGlass(cornerRadius: 20, highlight: mix.id == "mix_lossless" ? accent : nil)
                                    .onTapGesture { app.playQueue(mix.tracks, startIndex: 0) }
                                }
                            }
                        }
                    }
                }

                // Continue Listening
                if !app.recentlyPlayed.isEmpty {
                    VStack(alignment: .leading, spacing: 12) {
                        Text("Continue Listening")
                            .font(.system(size: 19, weight: .bold))
                            .foregroundColor(.white)
                        ScrollView(.horizontal, showsIndicators: false) {
                            HStack(spacing: 12) {
                                ForEach(Array(app.recentlyPlayed.prefix(10).enumerated()), id: \.element.id) { idx, track in
                                    VStack(alignment: .leading, spacing: 6) {
                                        TrackArtworkView(urlString: track.artworkUri, size: 112, cornerRadius: 14, accent: accent)
                                        Text(track.title)
                                            .font(.system(size: 14, weight: .semibold))
                                            .foregroundColor(.white)
                                            .lineLimit(1)
                                        Text(track.artist)
                                            .font(.system(size: 12))
                                            .foregroundColor(.gray)
                                            .lineLimit(1)
                                    }
                                    .frame(width: 116)
                                    .padding(10)
                                    .obsidianGlass(cornerRadius: 18)
                                    .onTapGesture { app.playQueue(app.recentlyPlayed, startIndex: idx) }
                                }
                            }
                        }
                    }
                }

                // Recently Added
                if !app.tracks.isEmpty {
                    VStack(alignment: .leading, spacing: 8) {
                        Text("Recently Added")
                            .font(.system(size: 19, weight: .bold))
                            .foregroundColor(.white)
                        ForEach(Array(app.tracks.prefix(15).enumerated()), id: \.element.id) { idx, track in
                            TrackRowView(
                                track: track,
                                isActive: app.currentTrack?.id == track.id,
                                accent: accent,
                                onTap: { app.playQueue(app.tracks, startIndex: idx) },
                                onLike: { app.toggleLike(track.id) },
                                onPlayNext: { app.playNext(track) },
                                onAddQueue: { app.addToQueue(track) }
                            )
                        }
                    }
                }
            }
            .padding(.horizontal, 16)
            .padding(.top, 12)
            .padding(.bottom, 130)
        }
        .background(app.accentTheme.backgroundColor.ignoresSafeArea())
        .sheet(isPresented: $showImporter) {
            AudioDocumentPicker { urls in
                app.importAudioFiles(urls)
            }
        }
    }
}
