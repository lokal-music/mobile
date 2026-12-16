import SwiftUI

struct MiniPlayerBar: View {
    @EnvironmentObject var app: AppState

    var body: some View {
        if let track = app.currentTrack {
            let accent = app.accentTheme.primaryColor
            let progress = app.durationMs > 0 ? min(1.0, max(0.0, Double(app.positionMs) / Double(app.durationMs))) : 0.0

            VStack(spacing: 0) {
                HStack(spacing: 12) {
                    TrackArtworkView(urlString: track.artworkUri, size: 42, cornerRadius: 10, accent: accent)
                    VStack(alignment: .leading, spacing: 2) {
                        Text(track.title)
                            .font(.system(size: 14, weight: .semibold))
                            .foregroundColor(.white)
                            .lineLimit(1)
                        Text("\(track.artist) • \(track.qualityTier)")
                            .font(.system(size: 11))
                            .foregroundColor(.gray)
                            .lineLimit(1)
                    }
                    Spacer()
                    Button { app.togglePlayPause() } label: {
                        Image(systemName: app.isPlaying ? "pause.fill" : "play.fill")
                            .font(.system(size: 20))
                            .foregroundColor(accent)
                    }
                    Button { app.nextTrack() } label: {
                        Image(systemName: "forward.fill")
                            .font(.system(size: 18))
                            .foregroundColor(.white)
                    }
                }
                .padding(.horizontal, 12)
                .padding(.vertical, 10)

                GeometryReader { geo in
                    ZStack(alignment: .leading) {
                        Color.white.opacity(0.08)
                        accent.frame(width: geo.size.width * progress)
                    }
                }
                .frame(height: 2.5)
            }
            .obsidianGlass(cornerRadius: 18, highlight: app.isPlaying ? accent : nil)
            .padding(.horizontal, 12)
            .onTapGesture {
                withAnimation(.spring(response: 0.38, dampingFraction: 0.84)) {
                    app.showNowPlayingSheet = true
                }
            }
        }
    }
}

struct NowPlayingSheet: View {
    @EnvironmentObject var app: AppState
    @Environment(\.dismiss) private var dismiss
    @State private var activeTab = 0
    @State private var isDraggingSlider = false
    @State private var dragFraction: Double = 0

    var body: some View {
        let accent = app.accentTheme.primaryColor
        ZStack {
            LinearGradient(
                colors: [accent.opacity(0.18), app.accentTheme.backgroundColor, app.accentTheme.backgroundColor],
                startPoint: .top,
                endPoint: .bottom
            )
            .ignoresSafeArea()

            VStack(spacing: 12) {
                HStack {
                    Button { dismiss() } label: {
                        Image(systemName: "chevron.down")
                            .font(.system(size: 20, weight: .semibold))
                            .foregroundColor(.white)
                    }
                    Spacer()
                    VStack(spacing: 2) {
                        Text("NOW PLAYING")
                            .font(.system(size: 11, weight: .bold))
                            .foregroundColor(accent)
                        Text(app.currentTrack?.isRemoteStream == true ? "Lokal Link Handoff Stream" : "iOS AVFoundation")
                            .font(.system(size: 11))
                            .foregroundColor(.gray)
                    }
                    Spacer()
                    Image(systemName: "waveform")
                        .foregroundColor(app.eqEnabled ? accent : .gray)
                }
                .padding(.horizontal, 20)
                .padding(.top, 14)

                Picker("Section", selection: $activeTab) {
                    Text("Player").tag(0)
                    Text("Lyrics").tag(1)
                    Text("Queue").tag(2)
                    Text("EQ & Path").tag(3)
                }
                .pickerStyle(.segmented)
                .padding(.horizontal, 20)

                if let track = app.currentTrack {
                    if activeTab == 0 {
                        playerTab(track: track, accent: accent)
                    } else if activeTab == 1 {
                        lyricsTab(track: track, accent: accent)
                    } else if activeTab == 2 {
                        queueTab(accent: accent)
                    } else {
                        eqAndSignalTab(accent: accent)
                    }
                } else {
                    Spacer()
                    Text("No track playing").foregroundColor(.gray)
                    Spacer()
                }
            }
        }
    }

    @ViewBuilder
    private func playerTab(track: Track, accent: Color) -> some View {
        let dur = max(1, app.durationMs)
        let currentFrac = isDraggingSlider ? dragFraction : min(1.0, max(0.0, Double(app.positionMs) / Double(dur)))

        ScrollView {
            VStack(spacing: 18) {
                ZStack {
                    Circle()
                        .fill(RadialGradient(colors: [accent.opacity(0.30), .clear], center: .center, startRadius: 20, endRadius: 150))
                        .frame(width: 280, height: 280)
                    TrackArtworkView(urlString: track.artworkUri, size: 248, cornerRadius: 24, accent: accent)
                }
                .padding(.top, 6)

                HStack {
                    VStack(alignment: .leading, spacing: 4) {
                        Text(track.title)
                            .font(.system(size: 22, weight: .bold))
                            .foregroundColor(.white)
                            .lineLimit(1)
                        Text("\(track.artist) • \(track.album)")
                            .font(.system(size: 14))
                            .foregroundColor(.gray)
                            .lineLimit(1)
                    }
                    Spacer()
                    Button { app.toggleLike(track.id) } label: {
                        Image(systemName: track.liked ? "heart.fill" : "heart")
                            .font(.system(size: 22))
                            .foregroundColor(track.liked ? accent : .gray)
                    }
                }

                HStack(spacing: 8) {
                    QualityPillView(tier: track.qualityTier, accent: accent)
                    if let sp = app.signalPath {
                        Text(sp.verdictTitle)
                            .font(.system(size: 11, weight: .semibold))
                            .foregroundColor(.orange)
                    }
                    Spacer()
                }

                VStack(spacing: 4) {
                    Slider(
                        value: Binding(
                            get: { currentFrac },
                            set: { newVal in
                                isDraggingSlider = true
                                dragFraction = newVal
                            }
                        ),
                        in: 0...1,
                        onEditingChanged: { editing in
                            if !editing {
                                app.seek(to: Int64(dragFraction * Double(dur)))
                                isDraggingSlider = false
                            }
                        }
                    )
                    .tint(accent)

                    HStack {
                        Text(formatTimeMs(Int64(currentFrac * Double(dur)))).font(.system(size: 12)).foregroundColor(.gray)
                        Spacer()
                        Text(formatTimeMs(app.durationMs)).font(.system(size: 12)).foregroundColor(.gray)
                    }
                }

                HStack(spacing: 28) {
                    Button { app.toggleShuffle() } label: {
                        Image(systemName: "shuffle")
                            .foregroundColor(app.shuffleEnabled ? accent : .gray)
                    }
                    Button { app.previousTrack() } label: {
                        Image(systemName: "backward.fill")
                            .font(.system(size: 26))
                            .foregroundColor(.white)
                    }
                    Button { app.togglePlayPause() } label: {
                        Image(systemName: app.isPlaying ? "pause.circle.fill" : "play.circle.fill")
                            .font(.system(size: 62))
                            .foregroundColor(accent)
                    }
                    Button { app.nextTrack() } label: {
                        Image(systemName: "forward.fill")
                            .font(.system(size: 26))
                            .foregroundColor(.white)
                    }
                    Button { app.cycleRepeat() } label: {
                        Image(systemName: app.repeatMode == .one ? "repeat.1" : "repeat")
                            .foregroundColor(app.repeatMode != .off ? accent : .gray)
                    }
                }

                if app.remoteState.connected {
                    Button {
                        app.handoffPushToDesktop()
                    } label: {
                        Label("Send Playback to \(app.remoteState.deviceName)", systemImage: "desktopcomputer")
                            .font(.system(size: 14, weight: .semibold))
                            .foregroundColor(.white)
                            .frame(maxWidth: .infinity)
                            .padding(12)
                            .obsidianGlass(cornerRadius: 14, highlight: .cyan)
                    }
                }
            }
            .padding(.horizontal, 22)
            .padding(.bottom, 30)
        }
    }

    @ViewBuilder
    private func lyricsTab(track: Track, accent: Color) -> some View {
        if app.lyricsLoading {
            Spacer()
            ProgressView().tint(accent)
            Spacer()
        } else if let doc = app.lyricsDocument, (!doc.lines.isEmpty || !doc.plainText.isEmpty) {
            VStack(alignment: .leading, spacing: 8) {
                Text("Provider: \(doc.provider) • \(doc.wordSynced ? "Word-Synced" : doc.synced ? "Line-Synced" : "Plain")")
                    .font(.system(size: 11, weight: .bold))
                    .foregroundColor(.cyan)
                    .padding(.horizontal, 20)
                if !doc.lines.isEmpty {
                    ScrollViewReader { proxy in
                        ScrollView {
                            LazyVStack(alignment: .leading, spacing: 16) {
                                ForEach(Array(doc.lines.enumerated()), id: \.offset) { idx, line in
                                    let isCur = idx == app.activeLyricLineIndex
                                    Text(line.text)
                                        .font(.system(size: isCur ? 22 : 17, weight: isCur ? .bold : .medium))
                                        .foregroundColor(isCur ? accent : .gray.opacity(0.75))
                                        .id(idx)
                                        .onTapGesture { app.seek(to: line.startMs) }
                                }
                            }
                            .padding(20)
                        }
                        .onChange(of: app.activeLyricLineIndex) { newIdx in
                            if let idx = newIdx {
                                withAnimation(.spring(response: 0.35, dampingFraction: 0.85)) {
                                    proxy.scrollTo(idx, anchor: .center)
                                }
                            }
                        }
                    }
                } else {
                    ScrollView {
                        Text(doc.plainText).foregroundColor(.white).padding(20)
                    }
                }
            }
        } else {
            Spacer()
            VStack(spacing: 12) {
                Image(systemName: "quote.bubble").font(.system(size: 36)).foregroundColor(.gray)
                Text("No cached lyrics").font(.headline).foregroundColor(.white)
                Text("Online lyrics fetch (BetterLyrics TTML / LyricsPlus / LRCLIB) is opt-in and cached locally in Rust SQLite.")
                    .font(.caption)
                    .foregroundColor(.gray)
                    .multilineTextAlignment(.center)
                    .padding(.horizontal, 32)
                Button {
                    app.loadLyrics(for: track, forceNetwork: true)
                } label: {
                    Text("Fetch Synced Lyrics Now")
                        .font(.system(size: 14, weight: .bold))
                        .foregroundColor(.black)
                        .padding(.horizontal, 18)
                        .padding(.vertical, 10)
                        .background(accent)
                        .cornerRadius(14)
                }
            }
            Spacer()
        }
    }

    @ViewBuilder
    private func queueTab(accent: Color) -> some View {
        VStack {
            HStack {
                Text("Up Next (\(app.queue.count))").font(.headline).foregroundColor(.white)
                Spacer()
                Button("Clear") { app.clearQueue() }.foregroundColor(.red)
            }
            .padding(.horizontal, 20)

            ScrollView {
                LazyVStack(spacing: 8) {
                    ForEach(Array(app.queue.enumerated()), id: \.offset) { idx, item in
                        let isCur = idx == app.currentIndex
                        HStack {
                            VStack(alignment: .leading) {
                                Text(item.title)
                                    .foregroundColor(isCur ? accent : .white)
                                    .font(.system(size: 14, weight: .semibold))
                                    .lineLimit(1)
                                Text(item.artist)
                                    .foregroundColor(.gray)
                                    .font(.system(size: 12))
                                    .lineLimit(1)
                            }
                            Spacer()
                            Button { app.removeFromQueue(idx) } label: {
                                Image(systemName: "xmark").foregroundColor(.gray)
                            }
                        }
                        .padding(12)
                        .obsidianGlass(cornerRadius: 14, highlight: isCur ? accent : nil)
                        .onTapGesture { app.jumpToQueueIndex(idx) }
                    }
                }
                .padding(.horizontal, 20)
            }
        }
    }

    @ViewBuilder
    private func eqAndSignalTab(accent: Color) -> some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 14) {
                if let sp = app.signalPath {
                    VStack(alignment: .leading, spacing: 6) {
                        Text(sp.verdictTitle)
                            .font(.system(size: 17, weight: .bold))
                            .foregroundColor(sp.isBitPerfect ? .green : .orange)
                        Text(sp.verdictDetail)
                            .font(.system(size: 12))
                            .foregroundColor(.gray)
                        Text("Bit-Perfect: \(sp.isBitPerfect ? "Yes" : "NO — Honest OS Mixer / DSP Path")")
                            .font(.system(size: 12, weight: .semibold))
                            .foregroundColor(.white)
                    }
                    .padding(14)
                    .frame(maxWidth: .infinity, alignment: .leading)
                    .obsidianGlass(cornerRadius: 18)

                    ForEach(sp.stages) { stage in
                        VStack(alignment: .leading, spacing: 2) {
                            Text(stage.title).font(.system(size: 14, weight: .semibold)).foregroundColor(.white)
                            Text(stage.detail).font(.system(size: 12)).foregroundColor(stage.altersSignal ? .orange : .gray)
                        }
                        .padding(12)
                        .frame(maxWidth: .infinity, alignment: .leading)
                        .obsidianGlass(cornerRadius: 14)
                    }
                }

                VStack(alignment: .leading, spacing: 10) {
                    Toggle("10-Band EQ Presets (DSP)", isOn: Binding(
                        get: { app.eqEnabled },
                        set: { app.setEqEnabled($0) }
                    ))
                    .tint(accent)
                    .foregroundColor(.white)

                    LazyVGrid(columns: [GridItem(.flexible()), GridItem(.flexible())], spacing: 8) {
                        ForEach(app.eqCatalog.presets) { preset in
                            Button {
                                app.selectEqPreset(preset)
                            } label: {
                                Text(preset.name)
                                    .font(.system(size: 13, weight: .semibold))
                                    .foregroundColor(app.activeEqPresetId == preset.id ? .black : .white)
                                    .frame(maxWidth: .infinity)
                                    .padding(.vertical, 8)
                                    .background(app.activeEqPresetId == preset.id ? accent : Color.white.opacity(0.08))
                                    .cornerRadius(10)
                            }
                        }
                    }
                }
                .padding(14)
                .obsidianGlass(cornerRadius: 18)
            }
            .padding(.horizontal, 20)
            .padding(.bottom, 30)
        }
    }
}
