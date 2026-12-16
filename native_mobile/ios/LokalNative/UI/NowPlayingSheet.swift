import SwiftUI

struct MiniPlayerBar: View {
    @EnvironmentObject var app: AppState

    var body: some View {
        if let track = app.currentTrack {
            let accent = app.accentTheme.primaryColor
            let ambient = ambientColorForSeed("\(track.artist):\(track.album)", fallback: accent)
            let progress = app.durationMs > 0 ? min(1.0, max(0.0, Double(app.positionMs) / Double(app.durationMs))) : 0.0

            VStack(spacing: 0) {
                HStack(spacing: 11) {
                    TrackArtworkView(
                        urlString: track.artworkUri,
                        size: 42,
                        cornerRadius: 10,
                        accent: accent,
                        seed: "\(track.artist):\(track.album)"
                    )
                    VStack(alignment: .leading, spacing: 2) {
                        Text(track.title)
                            .font(.system(size: 14, weight: .semibold))
                            .foregroundColor(.white)
                            .lineLimit(1)
                        Text("\(track.artist) · \(track.qualityTier)")
                            .font(.system(size: 11))
                            .foregroundColor(Color(red: 0.62, green: 0.64, blue: 0.72))
                            .lineLimit(1)
                    }
                    Spacer()
                    Button { app.togglePlayPause() } label: {
                        Image(systemName: app.isPlaying ? "pause.fill" : "play.fill")
                            .font(.system(size: 19, weight: .bold))
                            .foregroundColor(accent)
                            .frame(width: 34, height: 34)
                    }
                    .buttonStyle(.plain)

                    Button { app.nextTrack() } label: {
                        Image(systemName: "forward.fill")
                            .font(.system(size: 16, weight: .semibold))
                            .foregroundColor(.white)
                            .frame(width: 32, height: 34)
                    }
                    .buttonStyle(.plain)
                }
                .padding(.horizontal, 11)
                .padding(.vertical, 8)

                GeometryReader { geo in
                    ZStack(alignment: .leading) {
                        Color.white.opacity(0.08)
                        accent.frame(width: geo.size.width * progress)
                    }
                }
                .frame(height: 2.5)
            }
            .clipShape(RoundedRectangle(cornerRadius: 20, style: .continuous))
            .liquidGlass(cornerRadius: 20, highlight: app.isPlaying ? ambient : nil)
            .onTapGesture {
                withAnimation(.spring(response: 0.38, dampingFraction: 0.84)) {
                    app.showNowPlayingSheet = true
                }
            }
        }
    }
}

private enum NowPlayingSubSheet: Identifiable {
    case eq
    case signalPath
    case speed
    case sleepTimer

    var id: String {
        switch self {
        case .eq: return "eq"
        case .signalPath: return "signal"
        case .speed: return "speed"
        case .sleepTimer: return "sleep"
        }
    }
}

struct NowPlayingSheet: View {
    @EnvironmentObject var app: AppState
    @Environment(\.dismiss) private var dismiss
    var onOpenDevices: () -> Void = {}

    @State private var stageMode = 0 // 0 = Cover, 1 = Lyrics, 2 = Up Next
    @State private var immersiveCover = false
    @State private var isDraggingSlider = false
    @State private var dragFraction: Double = 0
    @State private var activeSubSheet: NowPlayingSubSheet? = nil

    private let modes = ["Cover", "Lyrics", "Up Next"]

    var body: some View {
        let accent = app.accentTheme.primaryColor
        let track = app.currentTrack
        let ambient = ambientColorForSeed(track.map { "\($0.artist):\($0.album)" }, fallback: accent)

        ZStack(alignment: .top) {
            // Edge-to-edge continuous blurred artwork backdrop (never squeezed in the center)
            FullBleedBlurredBackdropView(
                urlString: track?.artworkUri,
                ambient: ambient,
                background: app.accentTheme.backgroundColor,
                isPlaying: app.isPlaying
            )

            VStack(spacing: 10) {
                // Drag Handle
                Capsule()
                    .fill(Color.white.opacity(0.24))
                    .frame(width: 38, height: 4)
                    .padding(.top, 10)

                // Clean Top Header
                HStack(alignment: .center) {
                    Button { dismiss() } label: {
                        Image(systemName: "chevron.down")
                            .font(.system(size: 19, weight: .semibold))
                            .foregroundColor(.white)
                            .frame(width: 36, height: 36)
                    }

                    Spacer()

                    VStack(spacing: 4) {
                        Text(track?.isRemoteStream == true ? "PLAYING FROM REMOTE DESKTOP" : "PLAYING FROM \(app.playingFrom.uppercased())")
                            .font(.system(size: 10, weight: .heavy))
                            .tracking(1.0)
                            .foregroundColor(Color(red: 0.62, green: 0.64, blue: 0.72))
                            .lineLimit(1)

                        if let t = track {
                            Button {
                                activeSubSheet = .signalPath
                            } label: {
                                HStack(spacing: 6) {
                                    QualityPillView(tier: t.qualityTier, accent: accent)
                                    Text((app.signalPath?.isBitPerfect ?? false) ? "Exclusive" : "OS Mixed · Non-BP")
                                        .font(.system(size: 10, weight: .semibold))
                                        .foregroundColor(.orange)
                                }
                                .padding(.horizontal, 10)
                                .padding(.vertical, 4)
                                .background(Color.white.opacity(0.08))
                                .overlay(Capsule().stroke(Color.white.opacity(0.14), lineWidth: 1))
                                .clipShape(Capsule())
                            }
                            .buttonStyle(.plain)
                        }
                    }

                    Spacer()

                    Menu {
                        Button {
                            withAnimation(.spring(response: 0.34, dampingFraction: 0.82)) {
                                stageMode = 0
                                immersiveCover.toggle()
                            }
                        } label: {
                            Label(
                                immersiveCover ? "Framed Cover Mode" : "Immersive Full-Width Cover",
                                systemImage: immersiveCover ? "rectangle.inset.filled" : "arrow.up.left.and.arrow.down.right"
                            )
                        }
                        Button {
                            activeSubSheet = .signalPath
                        } label: {
                            Label("Honest Signal Path Inspector", systemImage: "waveform.path.ecg")
                        }
                        if let t = track {
                            Button {
                                stageMode = 1
                                app.loadLyrics(for: t, forceNetwork: true)
                            } label: {
                                Label("Fetch Online Lyrics", systemImage: "quote.bubble")
                            }
                        }
                        if app.remoteState.connected && track != nil {
                            Button {
                                app.handoffPushToDesktop()
                            } label: {
                                Label("Send to \(app.remoteState.deviceName)", systemImage: "desktopcomputer")
                            }
                        }
                    } label: {
                        Image(systemName: "ellipsis")
                            .font(.system(size: 18, weight: .semibold))
                            .foregroundColor(.white)
                            .frame(width: 36, height: 36)
                    }
                }
                .padding(.horizontal, 16)

                // 3-Mode Integrated Stage Switcher (Cover · Lyrics · Up Next)
                HStack(spacing: 4) {
                    ForEach(0..<modes.count, id: \.self) { idx in
                        let selected = stageMode == idx
                        Button {
                            withAnimation(.spring(response: 0.30, dampingFraction: 0.82)) {
                                stageMode = idx
                            }
                        } label: {
                            Text(modes[idx])
                                .font(.system(size: 12, weight: .bold))
                                .foregroundColor(selected ? Color(red: 0.04, green: 0.04, blue: 0.06) : Color(red: 0.62, green: 0.64, blue: 0.72))
                                .padding(.horizontal, 18)
                                .padding(.vertical, 7)
                                .background(Capsule().fill(selected ? accent : Color.clear))
                        }
                        .buttonStyle(.plain)
                    }
                }
                .padding(4)
                .liquidGlass(cornerRadius: 24)

                if let t = track {
                    Group {
                        if stageMode == 0 {
                            coverStage(track: t, accent: accent, ambient: ambient)
                        } else if stageMode == 1 {
                            karaokeLyricsStage(track: t, accent: accent)
                        } else {
                            upNextStage(accent: accent)
                        }
                    }
                    .frame(maxWidth: .infinity, maxHeight: .infinity)

                    // Transport Deck
                    transportDeck(accent: accent)
                        .padding(.horizontal, 18)

                    // Bottom Quick-Action Bar (EQ · Speed · Sleep · Devices)
                    bottomQuickActionBar(accent: accent)
                        .padding(.horizontal, 18)
                        .padding(.bottom, 14)
                } else {
                    Spacer()
                    Text("No track playing").foregroundColor(.gray)
                    Spacer()
                }
            }
        }
        .sheet(item: $activeSubSheet) { sub in
            switch sub {
            case .eq:
                graphicEqSheet(accent: accent)
            case .signalPath:
                signalPathSheet(accent: accent)
            case .speed:
                speedSheet(accent: accent)
            case .sleepTimer:
                sleepTimerSheet(accent: accent)
            }
        }
    }

    @ViewBuilder
    private func coverStage(track: Track, accent: Color, ambient: Color) -> some View {
        GeometryReader { geo in
            let maxArtHeight = max(180, geo.size.height - 80)
            // Tight 14pt side margins in Normal (Framed) mode; full-width un-cropped 1:1 in Immersive mode
            let framedSide = max(180, min(geo.size.width - 28, maxArtHeight))
            let immersiveSide = max(190, min(geo.size.width, maxArtHeight + 10))

            VStack(spacing: 10) {
                Spacer(minLength: 2)

                if immersiveCover {
                    ResponsiveTrackArtworkView(
                        urlString: track.artworkUri,
                        cornerRadius: 0,
                        accent: accent,
                        seed: "\(track.artist):\(track.album)",
                        showBorder: false
                    )
                    .frame(width: immersiveSide, height: immersiveSide)
                    .mask(
                        LinearGradient(
                            stops: [
                                .init(color: .black, location: 0.00),
                                .init(color: .black, location: 0.72),
                                .init(color: .clear, location: 1.00)
                            ],
                            startPoint: .top,
                            endPoint: .bottom
                        )
                    )
                    .onTapGesture {
                        withAnimation(.spring(response: 0.36, dampingFraction: 0.82)) {
                            immersiveCover.toggle()
                        }
                    }
                } else {
                    ResponsiveTrackArtworkView(
                        urlString: track.artworkUri,
                        cornerRadius: 22,
                        accent: accent,
                        seed: "\(track.artist):\(track.album)",
                        showBorder: true
                    )
                    .frame(width: framedSide, height: framedSide)
                    .shadow(color: ambient.opacity(app.isPlaying ? 0.42 : 0.16), radius: app.isPlaying ? 26 : 12, x: 0, y: 12)
                    .scaleEffect(app.isPlaying ? 1.0 : 0.94)
                    .animation(.spring(response: 0.42, dampingFraction: 0.74), value: app.isPlaying)
                    .onTapGesture {
                        withAnimation(.spring(response: 0.36, dampingFraction: 0.82)) {
                            immersiveCover.toggle()
                        }
                    }
                }

                Spacer(minLength: 2)

                HStack(alignment: .center) {
                    VStack(alignment: .leading, spacing: 4) {
                        Text(track.title)
                            .font(.system(size: 22, weight: .bold))
                            .foregroundColor(.white)
                            .lineLimit(1)
                        Text(track.album.isEmpty ? track.artist : "\(track.artist) · \(track.album)")
                            .font(.system(size: 15))
                            .foregroundColor(Color(red: 0.62, green: 0.64, blue: 0.72))
                            .lineLimit(1)
                    }
                    Spacer()
                    Button {
                        withAnimation(.spring(response: 0.28, dampingFraction: 0.6)) {
                            app.toggleLike(track.id)
                        }
                    } label: {
                        Image(systemName: track.liked ? "heart.fill" : "heart")
                            .font(.system(size: 24))
                            .foregroundColor(track.liked ? accent : Color(red: 0.60, green: 0.62, blue: 0.70))
                            .scaleEffect(track.liked ? 1.15 : 1.0)
                    }
                    .buttonStyle(.plain)
                }
                .padding(.horizontal, 18)
            }
            .frame(width: geo.size.width, height: geo.size.height)
        }
    }

    @ViewBuilder
    private func karaokeLyricsStage(track: Track, accent: Color) -> some View {
        if app.lyricsLoading {
            VStack {
                Spacer()
                ProgressView().tint(accent)
                Spacer()
            }
        } else if let doc = app.lyricsDocument, (!doc.lines.isEmpty || !doc.plainText.isEmpty) {
            VStack(alignment: .leading, spacing: 8) {
                HStack {
                    Text("\(doc.provider.uppercased()) · \(doc.wordSynced ? "WORD-SYNCED" : doc.synced ? "SYNCED" : "PLAIN")")
                        .font(.system(size: 10, weight: .heavy))
                        .tracking(1)
                        .foregroundColor(.cyan)
                    Spacer()
                    Text("Tap line to seek")
                        .font(.system(size: 11))
                        .foregroundColor(Color(red: 0.48, green: 0.50, blue: 0.58))
                }
                .padding(.horizontal, 22)

                if !doc.lines.isEmpty {
                    ScrollViewReader { proxy in
                        ScrollView(showsIndicators: false) {
                            LazyVStack(alignment: .leading, spacing: 18) {
                                ForEach(Array(doc.lines.enumerated()), id: \.offset) { idx, line in
                                    let isCur = idx == app.activeLyricLineIndex
                                    Text(line.text)
                                        .font(.system(size: isCur ? 24 : 18, weight: isCur ? .heavy : .semibold))
                                        .foregroundColor(isCur ? .white : Color.white.opacity(0.38))
                                        .id(idx)
                                        .onTapGesture { app.seek(to: line.startMs) }
                                }
                            }
                            .padding(.horizontal, 22)
                            .padding(.vertical, 28)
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
                        Text(doc.plainText)
                            .font(.system(size: 17))
                            .foregroundColor(.white.opacity(0.9))
                            .padding(22)
                    }
                }
            }
        } else {
            VStack(spacing: 12) {
                Spacer()
                Image(systemName: "quote.bubble")
                    .font(.system(size: 40))
                    .foregroundColor(Color(red: 0.48, green: 0.50, blue: 0.58))
                Text("No lyrics cached yet")
                    .font(.system(size: 18, weight: .bold))
                    .foregroundColor(.white)
                Text("Opt-in online lookup checks BetterLyrics TTML, LyricsPlus & LRCLIB and caches locally in Rust SQLite.")
                    .font(.system(size: 13))
                    .foregroundColor(Color(red: 0.58, green: 0.60, blue: 0.68))
                    .multilineTextAlignment(.center)
                    .padding(.horizontal, 30)
                Button {
                    app.loadLyrics(for: track, forceNetwork: true)
                } label: {
                    Text("Fetch Online Lyrics")
                        .font(.system(size: 14, weight: .bold))
                        .foregroundColor(Color(red: 0.04, green: 0.04, blue: 0.06))
                        .padding(.horizontal, 20)
                        .padding(.vertical, 11)
                        .background(accent)
                        .clipShape(Capsule())
                }
                Spacer()
            }
        }
    }

    @ViewBuilder
    private func upNextStage(accent: Color) -> some View {
        VStack(spacing: 8) {
            HStack {
                Text("Up Next (\(app.queue.count))\(app.shuffleEnabled ? " · Smart Shuffled" : "")")
                    .font(.system(size: 15, weight: .bold))
                    .foregroundColor(.white)
                Spacer()
                Button("Clear Queue") { app.clearQueue() }
                    .font(.system(size: 12, weight: .semibold))
                    .foregroundColor(.red)
            }
            .padding(.horizontal, 22)

            ScrollView(showsIndicators: false) {
                LazyVStack(spacing: 6) {
                    ForEach(Array(app.queue.enumerated()), id: \.offset) { idx, item in
                        let isCur = idx == app.currentIndex
                        HStack(spacing: 10) {
                            TrackArtworkView(
                                urlString: item.artworkUri,
                                size: 40,
                                cornerRadius: 9,
                                accent: accent,
                                seed: "\(item.artist):\(item.album)"
                            )
                            VStack(alignment: .leading, spacing: 2) {
                                Text(item.title)
                                    .foregroundColor(isCur ? accent : .white)
                                    .font(.system(size: 14, weight: .semibold))
                                    .lineLimit(1)
                                Text(item.artist)
                                    .foregroundColor(Color(red: 0.58, green: 0.60, blue: 0.68))
                                    .font(.system(size: 12))
                                    .lineLimit(1)
                            }
                            Spacer()
                            Button { app.removeFromQueue(idx) } label: {
                                Image(systemName: "xmark")
                                    .font(.system(size: 13))
                                    .foregroundColor(.gray)
                                    .padding(6)
                            }
                            .buttonStyle(.plain)
                        }
                        .padding(10)
                        .obsidianCard(cornerRadius: 14, highlight: isCur ? accent : nil, fill: app.accentTheme.cardColor)
                        .onTapGesture { app.jumpToQueueIndex(idx) }
                    }
                }
                .padding(.horizontal, 20)
                .padding(.bottom, 12)
            }
        }
    }

    @ViewBuilder
    private func transportDeck(accent: Color) -> some View {
        let dur = max(1, app.durationMs)
        let currentFrac = isDraggingSlider ? dragFraction : min(1.0, max(0.0, Double(app.positionMs) / Double(dur)))

        VStack(spacing: 6) {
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
                Text(formatTimeMs(Int64(currentFrac * Double(dur))))
                    .font(.system(size: 12, weight: .medium).monospacedDigit())
                    .foregroundColor(Color(red: 0.58, green: 0.60, blue: 0.68))
                Spacer()
                Text(formatTimeMs(app.durationMs))
                    .font(.system(size: 12, weight: .medium).monospacedDigit())
                    .foregroundColor(Color(red: 0.58, green: 0.60, blue: 0.68))
            }

            HStack {
                Button { app.toggleShuffle() } label: {
                    VStack(spacing: 3) {
                        Image(systemName: "shuffle")
                            .font(.system(size: 18, weight: .semibold))
                            .foregroundColor(app.shuffleEnabled ? accent : Color(red: 0.58, green: 0.60, blue: 0.68))
                        Circle()
                            .fill(app.shuffleEnabled ? accent : Color.clear)
                            .frame(width: 4, height: 4)
                    }
                }
                Spacer()
                Button { app.previousTrack() } label: {
                    Image(systemName: "backward.fill")
                        .font(.system(size: 26))
                        .foregroundColor(.white)
                }
                Spacer()
                Button { app.togglePlayPause() } label: {
                    ZStack {
                        Circle()
                            .fill(accent)
                            .frame(width: 66, height: 66)
                            .shadow(color: accent.opacity(0.35), radius: 12)
                        Image(systemName: app.isPlaying ? "pause.fill" : "play.fill")
                            .font(.system(size: 28, weight: .bold))
                            .foregroundColor(Color(red: 0.04, green: 0.04, blue: 0.06))
                    }
                }
                Spacer()
                Button { app.nextTrack() } label: {
                    Image(systemName: "forward.fill")
                        .font(.system(size: 26))
                        .foregroundColor(.white)
                }
                Spacer()
                Button { app.cycleRepeat() } label: {
                    VStack(spacing: 3) {
                        Image(systemName: app.repeatMode == .one ? "repeat.1" : "repeat")
                            .font(.system(size: 18, weight: .semibold))
                            .foregroundColor(app.repeatMode != .off ? accent : Color(red: 0.58, green: 0.60, blue: 0.68))
                        Circle()
                            .fill(app.repeatMode != .off ? accent : Color.clear)
                            .frame(width: 4, height: 4)
                    }
                }
            }
            .padding(.top, 4)
        }
    }

    @ViewBuilder
    private func bottomQuickActionBar(accent: Color) -> some View {
        let sleepLabel = app.sleepTimerRemainingSec.map { "\(($0 + 59) / 60)m" } ?? "Sleep"
        let deviceLabel = app.remoteState.connected ? String(app.remoteState.deviceName.prefix(10)) : "This iPhone"

        HStack(spacing: 8) {
            quickPill(icon: "slider.vertical.3", label: app.eqEnabled ? "EQ On" : "EQ", active: app.eqEnabled, accent: accent) {
                activeSubSheet = .eq
            }
            quickPill(icon: "speedometer", label: String(format: "%.2g×", app.playbackSpeed), active: abs(app.playbackSpeed - 1.0) > 0.01, accent: accent) {
                activeSubSheet = .speed
            }
            quickPill(icon: "moon.zzz.fill", label: sleepLabel, active: app.sleepTimerRemainingSec != nil, accent: accent) {
                activeSubSheet = .sleepTimer
            }
            quickPill(icon: "hifispeaker.2.fill", label: deviceLabel, active: app.remoteState.connected, accent: accent) {
                onOpenDevices()
            }
        }
    }

    @ViewBuilder
    private func quickPill(icon: String, label: String, active: Bool, accent: Color, action: @escaping () -> Void) -> some View {
        Button(action: action) {
            HStack(spacing: 4) {
                Image(systemName: icon)
                    .font(.system(size: 11, weight: .semibold))
                Text(label)
                    .font(.system(size: 11, weight: .semibold))
                    .lineLimit(1)
            }
            .foregroundColor(active ? accent : .white)
            .frame(maxWidth: .infinity)
            .padding(.vertical, 9)
            .padding(.horizontal, 6)
            .background(active ? accent.opacity(0.16) : Color.white.opacity(0.06))
            .overlay(Capsule().stroke(active ? accent.opacity(0.45) : Color.white.opacity(0.10), lineWidth: 1))
            .clipShape(Capsule())
        }
        .buttonStyle(.plain)
    }

    @ViewBuilder
    private func graphicEqSheet(accent: Color) -> some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 14) {
                HStack {
                    VStack(alignment: .leading, spacing: 2) {
                        Text("10-Band Graphic EQ")
                            .font(.system(size: 20, weight: .bold))
                            .foregroundColor(.white)
                        Text("DSP-processed · Non-Bit-Perfect")
                            .font(.system(size: 12))
                            .foregroundColor(.orange)
                    }
                    Spacer()
                    Toggle("", isOn: Binding(get: { app.eqEnabled }, set: { app.setEqEnabled($0) }))
                        .labelsHidden()
                        .tint(accent)
                }

                LazyVGrid(columns: [GridItem(.flexible()), GridItem(.flexible()), GridItem(.flexible())], spacing: 8) {
                    ForEach(app.eqCatalog.presets) { preset in
                        let selected = app.activeEqPresetId == preset.id
                        Button {
                            app.selectEqPreset(preset)
                        } label: {
                            Text(preset.name)
                                .font(.system(size: 11, weight: .bold))
                                .foregroundColor(selected ? .black : .white)
                                .lineLimit(1)
                                .frame(maxWidth: .infinity)
                                .padding(.vertical, 8)
                                .background(selected ? accent : app.accentTheme.cardColor)
                                .clipShape(Capsule())
                        }
                        .buttonStyle(.plain)
                    }
                }

                VStack(spacing: 8) {
                    ForEach(app.eqCatalog.bands) { band in
                        let val = band.index < app.customEqGainsDb.count ? app.customEqGainsDb[band.index] : 0
                        HStack(spacing: 10) {
                            Text(band.label)
                                .font(.system(size: 11, weight: .semibold))
                                .foregroundColor(.gray)
                                .frame(width: 38, alignment: .leading)
                            Slider(
                                value: Binding(
                                    get: { Double(val) },
                                    set: { app.setEqBandGain(index: band.index, gainDb: Float($0)) }
                                ),
                                in: -12...12
                            )
                            .tint(accent)
                            Text(String(format: "%+.1f", val))
                                .font(.system(size: 11, weight: .medium).monospacedDigit())
                                .foregroundColor(accent)
                                .frame(width: 40, alignment: .trailing)
                        }
                    }
                }
                .padding(14)
                .obsidianCard(cornerRadius: 18, fill: app.accentTheme.cardColor)
            }
            .padding(20)
        }
        .background(app.accentTheme.backgroundColor.ignoresSafeArea())
        .preferredColorScheme(.dark)
    }

    @ViewBuilder
    private func signalPathSheet(accent: Color) -> some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 12) {
                Text("Honest Signal Path Inspector")
                    .font(.system(size: 20, weight: .bold))
                    .foregroundColor(.white)

                if let sp = app.signalPath {
                    VStack(alignment: .leading, spacing: 6) {
                        Text(sp.verdictTitle)
                            .font(.system(size: 16, weight: .bold))
                            .foregroundColor(sp.isBitPerfect ? .green : .orange)
                        Text(sp.verdictDetail)
                            .font(.system(size: 13))
                            .foregroundColor(.gray)
                        Text("Bit-Perfect: \(sp.isBitPerfect ? "Verified Exclusive" : "NO — iOS CoreAudio AVAudioSession Mixer")")
                            .font(.system(size: 12, weight: .bold))
                            .foregroundColor(.white)
                    }
                    .padding(16)
                    .frame(maxWidth: .infinity, alignment: .leading)
                    .obsidianCard(cornerRadius: 18, highlight: sp.isBitPerfect ? .green : .orange, fill: app.accentTheme.cardColor)

                    ForEach(Array(sp.stages.enumerated()), id: \.offset) { idx, stage in
                        HStack(spacing: 12) {
                            Text("\(idx + 1)")
                                .font(.system(size: 12, weight: .bold))
                                .foregroundColor(stage.altersSignal ? .orange : accent)
                                .frame(width: 28, height: 28)
                                .background((stage.altersSignal ? Color.orange : accent).opacity(0.18))
                                .clipShape(Circle())
                            VStack(alignment: .leading, spacing: 2) {
                                Text(stage.title)
                                    .font(.system(size: 14, weight: .semibold))
                                    .foregroundColor(.white)
                                Text(stage.detail)
                                    .font(.system(size: 12))
                                    .foregroundColor(stage.altersSignal ? .orange : .gray)
                            }
                        }
                        .padding(12)
                        .frame(maxWidth: .infinity, alignment: .leading)
                        .obsidianCard(cornerRadius: 14, fill: app.accentTheme.cardColor)
                    }
                } else {
                    Text("Play a track to inspect the active audio signal path.")
                        .foregroundColor(.gray)
                }
            }
            .padding(20)
        }
        .background(app.accentTheme.backgroundColor.ignoresSafeArea())
        .preferredColorScheme(.dark)
    }

    @ViewBuilder
    private func speedSheet(accent: Color) -> some View {
        VStack(alignment: .leading, spacing: 14) {
            Text("Playback Speed")
                .font(.system(size: 20, weight: .bold))
                .foregroundColor(.white)
            HStack(spacing: 8) {
                ForEach([Float(0.5), 0.75, 1.0, 1.25, 1.5, 2.0], id: \.self) { spd in
                    let selected = abs(app.playbackSpeed - spd) < 0.01
                    Button {
                        app.setPlaybackSpeed(spd)
                        activeSubSheet = nil
                    } label: {
                        Text(String(format: "%.2g×", spd))
                            .font(.system(size: 12, weight: .bold))
                            .foregroundColor(selected ? .black : .white)
                            .frame(maxWidth: .infinity)
                            .padding(.vertical, 12)
                            .background(selected ? accent : app.accentTheme.cardColor)
                            .cornerRadius(12)
                    }
                    .buttonStyle(.plain)
                }
            }
            Spacer()
        }
        .padding(20)
        .background(app.accentTheme.backgroundColor.ignoresSafeArea())
        .preferredColorScheme(.dark)
        .presentationDetents([.height(190)])
    }

    @ViewBuilder
    private func sleepTimerSheet(accent: Color) -> some View {
        let timerOptions: [(label: String, mins: Int?)] = [
            ("Off", nil),
            ("15m", 15),
            ("30m", 30),
            ("60m", 60)
        ]
        VStack(alignment: .leading, spacing: 12) {
            Text("Sleep Timer")
                .font(.system(size: 20, weight: .bold))
                .foregroundColor(.white)
            if let rem = app.sleepTimerRemainingSec {
                Text("Active: \(rem / 60)m \(rem % 60)s remaining")
                    .font(.system(size: 13))
                    .foregroundColor(.cyan)
            } else {
                Text("Timer Off")
                    .font(.system(size: 13))
                    .foregroundColor(.gray)
            }
            HStack(spacing: 10) {
                ForEach(timerOptions, id: \.label) { opt in
                    let selected = (opt.mins == nil && app.sleepTimerRemainingSec == nil)
                    Button {
                        app.setSleepTimerMinutes(opt.mins)
                        activeSubSheet = nil
                    } label: {
                        Text(opt.label)
                            .font(.system(size: 13, weight: .bold))
                            .foregroundColor(selected ? .black : .white)
                            .frame(maxWidth: .infinity)
                            .padding(.vertical, 12)
                            .background(selected ? accent : app.accentTheme.cardColor)
                            .cornerRadius(12)
                    }
                    .buttonStyle(.plain)
                }
            }
            Spacer()
        }
        .padding(20)
        .background(app.accentTheme.backgroundColor.ignoresSafeArea())
        .preferredColorScheme(.dark)
        .presentationDetents([.height(210)])
    }
}
