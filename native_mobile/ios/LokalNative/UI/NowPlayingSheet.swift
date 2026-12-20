import AVKit
import SwiftUI
import UIKit

/// Floating liquid-glass mini player bar with sideways swipe to skip and upward drag to open.
struct MiniPlayerBar: View {
    @EnvironmentObject var app: AppState
    var onOpenTap: () -> Void = {}
    var onOpenDrag: (CGFloat) -> Void = { _ in }
    var onOpenDragEnd: (CGFloat) -> Void = { _ in }

    @State private var horizontalDrag: CGFloat = 0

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
                    Button {
                        UIImpactFeedbackGenerator(style: .light).impactOccurred()
                        app.togglePlayPause()
                    } label: {
                        Image(systemName: app.isPlaying ? "pause.fill" : "play.fill")
                            .font(.system(size: 19, weight: .bold))
                            .foregroundColor(accent)
                            .frame(width: 34, height: 34)
                    }
                    .buttonStyle(.plain)

                    Button {
                        UIImpactFeedbackGenerator(style: .light).impactOccurred()
                        app.nextTrack()
                    } label: {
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
            .offset(x: horizontalDrag * 0.45)
            .clipShape(RoundedRectangle(cornerRadius: 20, style: .continuous))
            .liquidGlass(cornerRadius: 20, highlight: app.isPlaying ? ambient : nil)
            .contentShape(Rectangle())
            .onTapGesture(perform: onOpenTap)
            .gesture(
                DragGesture(minimumDistance: 12)
                    .onChanged { value in
                        if abs(value.translation.width) > abs(value.translation.height) {
                            horizontalDrag = value.translation.width
                        } else if value.translation.height < 0 {
                            onOpenDrag(-value.translation.height)
                        }
                    }
                    .onEnded { value in
                        if abs(horizontalDrag) > 64 {
                            UISelectionFeedbackGenerator().selectionChanged()
                            if horizontalDrag < 0 { app.nextTrack() } else { app.previousTrack() }
                        } else if value.translation.height < 0 {
                            let estVelUp = -(value.predictedEndTranslation.height - value.translation.height) * 4.0
                            onOpenDragEnd(estVelUp)
                        }
                        withAnimation(.spring(response: 0.28, dampingFraction: 0.8)) {
                            horizontalDrag = 0
                        }
                    }
            )
        }
    }
}

private enum NowPlayingSubSheet: Identifiable {
    case more
    case eq
    case signalPath
    case speed
    case sleepTimer
    case output

    var id: String {
        switch self {
        case .more: return "more"
        case .eq: return "eq"
        case .signalPath: return "signal"
        case .speed: return "speed"
        case .sleepTimer: return "sleep"
        case .output: return "output"
        }
    }
}

private enum PlayerOverlayPanel {
    case none, lyrics, queue
}

private struct AirPlayRoutePickerView: UIViewRepresentable {
    func makeUIView(context: Context) -> AVRoutePickerView {
        let picker = AVRoutePickerView()
        picker.tintColor = .white
        picker.activeTintColor = UIColor.systemGreen
        picker.prioritizesVideoDevices = false
        return picker
    }
    func updateUIView(_ uiView: AVRoutePickerView, context: Context) {}
}

struct NowPlayingSheet: View {
    @EnvironmentObject var app: AppState
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    var onCollapse: () -> Void = {}
    var onDragDismissStart: () -> Void = {}
    var onDragDismissDelta: (CGFloat) -> Void = { _ in }
    var onDragDismissEnd: (CGFloat) -> Void = { _ in }
    var onOpenDevices: () -> Void = {}

    @State private var overlayPanel: PlayerOverlayPanel = .none
    @State private var spaceModeOpen = false
    @State private var isDraggingSlider = false
    @State private var dragFraction: Double = 0
    @State private var activeSubSheet: NowPlayingSubSheet? = nil
    @State private var lastNonZeroVol: Float = 0.85
    @State private var artworkDragX: CGFloat = 0
    @State private var showLikeBurst = false
    @State private var cdAngle: Double = 0
    @State private var clearViewHidden = false
    @State private var isPullingDown = false

    private var activeDeviceLabel: String {
        if let cast = app.activeCastDevice { return cast.name }
        if app.remoteState.connected || app.currentTrack?.isRemoteStream == true {
            return app.remoteState.deviceName.isEmpty ? "Remote Desktop" : app.remoteState.deviceName
        }
        return app.activeOutputDeviceName
    }

    private var activeDeviceIcon: String {
        if let cast = app.activeCastDevice { return cast.isSonos ? "hifispeaker.fill" : "airplayaudio" }
        if app.remoteState.connected || app.currentTrack?.isRemoteStream == true {
            return "airplayaudio"
        }
        return app.activeOutputIconName
    }

    var body: some View {
        let accent = app.accentTheme.primaryColor
        let track = app.currentTrack
        let ambient = ambientColorForSeed(track.map { "\($0.artist):\($0.album)" }, fallback: accent)
        let isFullscreenCover = app.artworkStyle == .fullscreenCover && overlayPanel == .none

        ZStack(alignment: .top) {
            // Edge-to-edge continuous blurred artwork backdrop
            FullBleedBlurredBackdropView(
                urlString: track?.artworkUri,
                ambient: ambient,
                background: app.accentTheme.backgroundColor,
                isPlaying: app.isPlaying && !reduceMotion
            )

            // Fullscreen Cover Poster Layer
            if isFullscreenCover, let track = track {
                GeometryReader { geo in
                    ZStack {
                        if let urlStr = track.artworkUri, let url = URL(string: urlStr) {
                            AsyncImage(url: url) { phase in
                                if case .success(let image) = phase {
                                    image
                                        .resizable()
                                        .scaledToFill()
                                        .frame(width: geo.size.width, height: geo.size.height)
                                        .clipped()
                                }
                            }
                        }
                        LinearGradient(
                            stops: [
                                .init(color: Color.black.opacity(0.50), location: 0.0),
                                .init(color: Color.black.opacity(0.08), location: 0.28),
                                .init(color: Color.black.opacity(0.45), location: 0.58),
                                .init(color: Color.black.opacity(0.92), location: 0.85),
                                .init(color: Color.black.opacity(0.98), location: 1.0)
                            ],
                            startPoint: .top,
                            endPoint: .bottom
                        )
                        .opacity(clearViewHidden ? 0.15 : 1.0)
                    }
                    .ignoresSafeArea()
                    .onTapGesture {
                        withAnimation(.easeInOut(duration: 0.25)) { clearViewHidden.toggle() }
                    }
                    .onTapGesture(count: 2) {
                        app.setArtworkStyle(.cover)
                        clearViewHidden = false
                    }
                }
                .ignoresSafeArea()
            }

            if spaceModeOpen && app.hasSyncedLyrics, let track = track {
                spaceModeOverlay(track: track, accent: accent)
            } else {
                VStack(spacing: 10) {
                    // Centered Header: Minimize left · Dead-center device name pill · ONLY ••• right (Cast lives under •••)
                    ZStack {
                        HStack {
                            headerCircleButton(symbol: "chevron.down") {
                                onCollapse()
                            }
                            Spacer()
                            headerCircleButton(symbol: "ellipsis") {
                                activeSubSheet = .more
                            }
                        }

                        Button {
                            activeSubSheet = .output
                        } label: {
                            HStack(spacing: 6) {
                                Image(systemName: activeDeviceIcon)
                                    .font(.system(size: 13, weight: .semibold))
                                    .foregroundColor(app.remoteState.connected ? accent : .white)
                                Text(activeDeviceLabel)
                                    .font(.system(size: 13, weight: .semibold))
                                    .foregroundColor(.white)
                                    .lineLimit(1)
                            }
                            .padding(.horizontal, 14)
                            .padding(.vertical, 8)
                            .background(Color.white.opacity(0.12))
                            .overlay(Capsule().stroke(Color.white.opacity(0.21), lineWidth: 0.75))
                            .clipShape(Capsule())
                            .frame(maxWidth: 210)
                        }
                        .buttonStyle(.plain)
                    }
                    .padding(.horizontal, 18)
                    .padding(.top, 10)
                    .opacity(clearViewHidden && isFullscreenCover ? 0 : 1)

                    if let track = track {
                        if overlayPanel == .lyrics {
                            overlayHeader(track: track, accent: accent)
                            karaokeLyricsStage(track: track, accent: accent)
                                .frame(maxHeight: .infinity)
                        } else if overlayPanel == .queue {
                            overlayHeader(track: track, accent: accent)
                            upNextStage(accent: accent)
                                .frame(maxHeight: .infinity)
                        } else {
                            if !isFullscreenCover {
                                coverStage(track: track, accent: accent, ambient: ambient)
                                    .frame(maxHeight: .infinity)
                            } else {
                                Spacer()
                            }

                            // Track Identity + Heart
                            HStack(alignment: .center) {
                                VStack(alignment: .leading, spacing: 3) {
                                    Text(track.title)
                                        .font(.system(size: 23, weight: .bold))
                                        .foregroundColor(.white)
                                        .lineLimit(1)
                                    HStack(spacing: 6) {
                                        Text(track.artist)
                                            .font(.system(size: 14))
                                            .foregroundColor(Color.white.opacity(0.72))
                                            .lineLimit(1)
                                        Text("·")
                                            .foregroundColor(Color.white.opacity(0.45))
                                        Button {
                                            activeSubSheet = .signalPath
                                        } label: {
                                            Text(track.hasAtmos ? "DOLBY ATMOS" : track.qualityTier.uppercased())
                                                .font(.system(size: 9, weight: .bold))
                                                .foregroundColor(track.hasAtmos ? accent : Color.white.opacity(0.90))
                                                .padding(.horizontal, 6)
                                                .padding(.vertical, 2)
                                                .overlay(
                                                    RoundedRectangle(cornerRadius: 4)
                                                        .stroke(track.hasAtmos ? accent.opacity(0.7) : Color.white.opacity(0.35), lineWidth: 0.75)
                                                )
                                        }
                                        .buttonStyle(.plain)
                                    }
                                }
                                Spacer()
                                Button {
                                    UIImpactFeedbackGenerator(style: .light).impactOccurred()
                                    withAnimation(.spring(response: 0.28, dampingFraction: 0.6)) {
                                        app.toggleLike(track.id)
                                    }
                                } label: {
                                    Image(systemName: track.liked ? "heart.fill" : "heart")
                                        .font(.system(size: 21))
                                        .foregroundColor(track.liked ? accent : Color.white.opacity(0.85))
                                        .frame(width: 40, height: 40)
                                        .background(Color.white.opacity(0.09))
                                        .overlay(Circle().stroke(Color.white.opacity(0.12), lineWidth: 1))
                                        .clipShape(Circle())
                                }
                                .buttonStyle(.plain)
                            }
                            .padding(.horizontal, 22)
                            .opacity(clearViewHidden && isFullscreenCover ? 0 : 1)

                            // Transport Deck + Unboxed Volume Slider
                            VStack(spacing: 10) {
                                transportDeck(accent: accent)
                                unboxedVolumeBar()
                            }
                            .padding(.horizontal, 22)
                            .opacity(clearViewHidden && isFullscreenCover ? 0 : 1)
                        }

                        // Unboxed horizontal scrollable pill-strip footer (NO outer background box)
                        footerPillStrip(accent: accent)
                            .opacity(clearViewHidden && isFullscreenCover ? 0 : 1)
                            .padding(.bottom, 10)
                    } else {
                        Spacer()
                        Text("No track playing")
                            .foregroundColor(Color.white.opacity(0.65))
                        Spacer()
                    }
                }
                .padding(.top, 44)
                .padding(.bottom, 14)
            }
        }
        .simultaneousGesture(
            DragGesture(minimumDistance: 16)
                .onChanged { value in
                    guard overlayPanel == .none, !spaceModeOpen, activeSubSheet == nil else { return }
                    if value.translation.height > abs(value.translation.width) && value.translation.height > 0 {
                        if !isPullingDown {
                            isPullingDown = true
                            onDragDismissStart()
                        }
                        onDragDismissDelta(value.translation.height)
                    }
                }
                .onEnded { value in
                    if isPullingDown {
                        isPullingDown = false
                        let estVelDown = (value.predictedEndTranslation.height - value.translation.height) * 4.0
                        onDragDismissEnd(estVelDown)
                    }
                }
        )
        .sheet(item: $activeSubSheet) { sheet in
            switch sheet {
            case .more:
                moreOptionsSheet(accent: accent)
            case .eq:
                graphicEqSheet(accent: accent)
            case .signalPath:
                signalPathSheet(accent: accent)
            case .speed:
                speedSheet(accent: accent)
            case .sleepTimer:
                sleepTimerSheet(accent: accent)
            case .output:
                outputAndCastSheet(accent: accent)
            }
        }
        .onAppear { app.refreshOutputRoute() }
        .onChange(of: app.isPlaying) { playing in
            guard playing, app.artworkStyle == .rotatingCD, !reduceMotion else { return }
            withAnimation(.linear(duration: 11).repeatForever(autoreverses: false)) {
                cdAngle += 360
            }
        }
    }

    private func headerCircleButton(symbol: String, action: @escaping () -> Void) -> some View {
        Button(action: action) {
            Image(systemName: symbol)
                .font(.system(size: 16, weight: .semibold))
                .foregroundColor(.white)
                .frame(width: 38, height: 38)
                .background(Color.white.opacity(0.10))
                .overlay(Circle().stroke(Color.white.opacity(0.14), lineWidth: 1))
                .clipShape(Circle())
        }
        .buttonStyle(.plain)
    }

    private func overlayHeader(track: Track, accent: Color) -> some View {
        HStack(spacing: 10) {
            TrackArtworkView(
                urlString: track.artworkUri,
                size: 36,
                cornerRadius: 7,
                accent: accent,
                seed: "\(track.artist):\(track.album)"
            )
            VStack(alignment: .leading, spacing: 1) {
                Text(track.title)
                    .font(.system(size: 14, weight: .semibold))
                    .foregroundColor(.white)
                    .lineLimit(1)
                Text(track.artist)
                    .font(.system(size: 12))
                    .foregroundColor(Color.white.opacity(0.62))
                    .lineLimit(1)
            }
            Spacer()
            Button("Player") {
                overlayPanel = .none
            }
            .font(.system(size: 12, weight: .semibold))
            .foregroundColor(.white)
            .padding(.horizontal, 13)
            .padding(.vertical, 6)
            .background(Color.white.opacity(0.14))
            .clipShape(Capsule())
            .buttonStyle(.plain)
        }
        .padding(.horizontal, 20)
    }

    @ViewBuilder
    private func coverStage(track: Track, accent: Color, ambient: Color) -> some View {
        GeometryReader { geo in
            let side = min(geo.size.width - 44, geo.size.height - 16, 350)
            ZStack {
                if app.artworkStyle == .rotatingCD {
                    ZStack {
                        ResponsiveTrackArtworkView(
                            urlString: track.artworkUri,
                            cornerRadius: side / 2,
                            accent: accent,
                            seed: "\(track.artist):\(track.album)",
                            showBorder: false
                        )
                        .frame(width: side, height: side)
                        .clipShape(Circle())
                        .overlay(
                            Circle()
                                .stroke(Color.white.opacity(0.24), lineWidth: 2)
                        )
                        Circle()
                            .fill(Color.white.opacity(0.18))
                            .frame(width: side * 0.31, height: side * 0.31)
                            .overlay(Circle().stroke(Color.white.opacity(0.4), lineWidth: 1.5))
                        Circle()
                            .fill(app.accentTheme.backgroundColor)
                            .frame(width: side * 0.11, height: side * 0.11)
                    }
                    .rotationEffect(.degrees(cdAngle))
                    .shadow(color: ambient.opacity(app.isPlaying ? 0.42 : 0.18), radius: 24, x: 0, y: 12)
                } else {
                    ResponsiveTrackArtworkView(
                        urlString: track.artworkUri,
                        cornerRadius: 18,
                        accent: accent,
                        seed: "\(track.artist):\(track.album)",
                        showBorder: true
                    )
                    .frame(width: side, height: side)
                    .scaleEffect(app.isPlaying || reduceMotion ? 1.0 : 0.93)
                    .shadow(color: ambient.opacity(app.isPlaying ? 0.42 : 0.16), radius: app.isPlaying ? 26 : 12, x: 0, y: 12)
                    .animation(reduceMotion ? nil : .spring(response: 0.42, dampingFraction: 0.78), value: app.isPlaying)
                }

                if showLikeBurst {
                    Image(systemName: "heart.fill")
                        .font(.system(size: 86))
                        .foregroundColor(.white)
                        .shadow(color: .black.opacity(0.4), radius: 12)
                        .transition(.scale.combined(with: .opacity))
                }
            }
            .offset(x: artworkDragX * 0.45)
            .frame(width: geo.size.width, height: geo.size.height)
            .contentShape(Rectangle())
            .onTapGesture(count: 2) {
                UIImpactFeedbackGenerator(style: .medium).impactOccurred()
                if !track.liked {
                    withAnimation(.spring(response: 0.25, dampingFraction: 0.6)) {
                        showLikeBurst = true
                    }
                    DispatchQueue.main.asyncAfter(deadline: .now() + 0.65) {
                        withAnimation(.easeOut(duration: 0.22)) { showLikeBurst = false }
                    }
                }
                app.toggleLike(track.id)
            }
            .gesture(
                DragGesture(minimumDistance: 14)
                    .onChanged { value in
                        if abs(value.translation.width) > abs(value.translation.height) {
                            isPullingDown = false
                            artworkDragX = value.translation.width
                        }
                    }
                    .onEnded { value in
                        if abs(artworkDragX) > 64 {
                            UISelectionFeedbackGenerator().selectionChanged()
                            if artworkDragX < 0 { app.nextTrack() } else { app.previousTrack() }
                        }
                        withAnimation(.spring(response: 0.28, dampingFraction: 0.8)) {
                            artworkDragX = 0
                        }
                    }
            )
        }
    }

    private func unboxedVolumeBar() -> some View {
        let clamped = max(0.0, min(1.0, Double(app.volume)))
        return HStack(spacing: 8) {
            GeometryReader { geo in
                let w = max(1, geo.size.width)
                let thumb: CGFloat = 9
                ZStack(alignment: .leading) {
                    Capsule()
                        .fill(Color.white.opacity(0.22))
                        .frame(height: 3)
                    Capsule()
                        .fill(Color.white.opacity(0.92))
                        .frame(width: w * clamped, height: 3)
                    Circle()
                        .fill(Color.white)
                        .frame(width: thumb, height: thumb)
                        .offset(x: max(0, (w - thumb) * clamped))
                }
                .frame(height: 24)
                .contentShape(Rectangle())
                .gesture(
                    DragGesture(minimumDistance: 0)
                        .onChanged { value in
                            let frac = max(0.0, min(1.0, Double(value.location.x / w)))
                            let fv = Float(frac)
                            if fv > 0.01 { lastNonZeroVol = fv }
                            app.setVolume(fv)
                        }
                )
            }
            .frame(height: 24)

            Button {
                UIImpactFeedbackGenerator(style: .light).impactOccurred()
                if app.volume > 0.01 {
                    lastNonZeroVol = app.volume
                    app.setVolume(0)
                } else {
                    app.setVolume(max(0.5, lastNonZeroVol))
                }
            } label: {
                Image(systemName: app.volume <= 0.01 ? "speaker.slash.fill" : "speaker.wave.2.fill")
                    .font(.system(size: 13))
                    .foregroundColor(Color.white.opacity(0.80))
                    .frame(width: 22, height: 22)
            }
            .buttonStyle(.plain)
        }
        .frame(maxWidth: 205)
        .frame(maxWidth: .infinity, alignment: .center)
    }

    private func footerPillStrip(accent: Color) -> some View {
        let sleepLabel = app.sleepTimerRemainingSec.map { "\(($0 + 59) / 60)m" } ?? "Sleep"
        return GeometryReader { geo in
            let chipWidth = max(68, (geo.size.width - 36 - 24) / 4)
            ScrollView(.horizontal, showsIndicators: false) {
                HStack(spacing: 8) {
                    footerPill(icon: "list.bullet", label: "Queue", active: overlayPanel == .queue, accent: accent, width: chipWidth) {
                        overlayPanel = overlayPanel == .queue ? .none : .queue
                    }
                    footerPill(icon: "quote.bubble", label: "Lyrics", active: overlayPanel == .lyrics, accent: accent, width: chipWidth) {
                        overlayPanel = overlayPanel == .lyrics ? .none : .lyrics
                        if overlayPanel == .lyrics, app.lyricsDocument == nil, let t = app.currentTrack {
                            app.loadLyrics(for: t)
                        }
                    }
                    footerPill(icon: "slider.vertical.3", label: app.eqEnabled ? "EQ*" : "EQ", active: app.eqEnabled, accent: accent, width: chipWidth) {
                        activeSubSheet = .eq
                    }
                    footerPill(icon: "moon.zzz.fill", label: sleepLabel, active: app.sleepTimerRemainingSec != nil, accent: accent, width: chipWidth) {
                        activeSubSheet = .sleepTimer
                    }
                    if app.hasSyncedLyrics {
                        footerPill(icon: "arrow.up.left.and.arrow.down.right", label: "Space", active: spaceModeOpen, accent: accent, width: chipWidth) {
                            spaceModeOpen = true
                        }
                    }
                    footerPill(icon: "speedometer", label: String(format: "%.2g×", app.playbackSpeed), active: abs(app.playbackSpeed - 1.0) > 0.01, accent: accent, width: chipWidth) {
                        activeSubSheet = .speed
                    }
                    footerPill(icon: "airplayaudio", label: "Output", active: app.activeCastDevice != nil || app.remoteState.connected, accent: accent, width: chipWidth) {
                        activeSubSheet = .output
                    }
                }
                .padding(.horizontal, 18)
                .padding(.vertical, 4)
            }
        }
        .frame(height: 46)
    }

    private func footerPill(icon: String, label: String, active: Bool, accent: Color, width: CGFloat, action: @escaping () -> Void) -> some View {
        Button(action: action) {
            HStack(spacing: 4) {
                Image(systemName: icon)
                    .font(.system(size: 12, weight: .semibold))
                Text(label)
                    .font(.system(size: 11, weight: .semibold))
                    .lineLimit(1)
            }
            .foregroundColor(active ? accent : .white)
            .frame(width: width, height: 36)
            .background(active ? accent.opacity(0.20) : Color.white.opacity(0.08))
            .overlay(Capsule().stroke(active ? accent.opacity(0.55) : Color.white.opacity(0.14), lineWidth: 0.75))
            .clipShape(Capsule())
        }
        .buttonStyle(.plain)
    }

    @ViewBuilder
    private func spaceModeOverlay(track: Track, accent: Color) -> some View {
        VStack(spacing: 16) {
            HStack {
                VStack(alignment: .leading, spacing: 2) {
                    Text(track.title)
                        .font(.system(size: 16, weight: .bold))
                        .foregroundColor(.white)
                    Text(track.artist)
                        .font(.system(size: 13))
                        .foregroundColor(Color.white.opacity(0.65))
                }
                Spacer()
                Button("Exit Space") {
                    spaceModeOpen = false
                }
                .font(.system(size: 13, weight: .semibold))
                .foregroundColor(.white)
                .padding(.horizontal, 14)
                .padding(.vertical, 8)
                .background(Color.white.opacity(0.14))
                .clipShape(Capsule())
                .buttonStyle(.plain)
            }
            .padding(.horizontal, 22)
            .padding(.top, 56)

            karaokeLyricsStage(track: track, accent: accent)
            Spacer(minLength: 24)
        }
    }

    @ViewBuilder
    private func karaokeLyricsStage(track: Track, accent: Color) -> some View {
        if app.lyricsLoading {
            VStack { Spacer(); ProgressView().tint(accent); Spacer() }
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
                        .foregroundColor(Color.white.opacity(0.48))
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
                                withAnimation(reduceMotion ? nil : .spring(response: 0.35, dampingFraction: 0.85)) {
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
                    .foregroundColor(.gray)
                Text("No lyrics cached yet")
                    .font(.system(size: 18, weight: .bold))
                    .foregroundColor(.white)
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
                EditButton()
                    .font(.system(size: 12, weight: .semibold))
                    .foregroundColor(accent)
                Button("Clear") { app.clearQueue() }
                    .font(.system(size: 12, weight: .semibold))
                    .foregroundColor(.red)
            }
            .padding(.horizontal, 22)

            List {
                ForEach(Array(app.queue.enumerated()), id: \.element.id) { idx, item in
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
                                .foregroundColor(Color.white.opacity(0.62))
                                .font(.system(size: 12))
                                .lineLimit(1)
                        }
                        Spacer()
                    }
                    .listRowBackground(isCur ? accent.opacity(0.14) : Color.clear)
                    .contentShape(Rectangle())
                    .onTapGesture { app.jumpToQueueIndex(idx) }
                }
                .onDelete { offsets in
                    for idx in offsets.sorted(by: >) {
                        app.removeFromQueue(idx)
                    }
                }
                .onMove { from, to in
                    UIImpactFeedbackGenerator(style: .light).impactOccurred()
                    app.moveQueueItem(from: from, to: to)
                }
            }
            .listStyle(.plain)
            .scrollContentBackground(.hidden)
        }
    }

    @ViewBuilder
    private func transportDeck(accent: Color) -> some View {
        let dur = max(1, app.durationMs)
        let currentFrac = isDraggingSlider ? dragFraction : min(1.0, max(0.0, Double(app.positionMs) / Double(dur)))

        VStack(spacing: 6) {
            // Fixed-height custom scrubber so tapping/dragging NEVER shifts UI elements
            GeometryReader { geo in
                let w = max(1, geo.size.width)
                let thumb: CGFloat = isDraggingSlider ? 13 : 10
                ZStack(alignment: .leading) {
                    Capsule()
                        .fill(Color.white.opacity(0.24))
                        .frame(height: 3)
                    Capsule()
                        .fill(Color.white)
                        .frame(width: w * currentFrac, height: 3)
                    Circle()
                        .fill(Color.white)
                        .frame(width: thumb, height: thumb)
                        .offset(x: max(0, (w - thumb) * currentFrac))
                }
                .frame(height: 30)
                .contentShape(Rectangle())
                .gesture(
                    DragGesture(minimumDistance: 0)
                        .onChanged { value in
                            let frac = max(0.0, min(1.0, Double(value.location.x / w)))
                            isDraggingSlider = true
                            dragFraction = frac
                        }
                        .onEnded { value in
                            let frac = max(0.0, min(1.0, Double(value.location.x / w)))
                            app.seek(to: Int64(frac * Double(dur)))
                            isDraggingSlider = false
                        }
                )
            }
            .frame(height: 30)

            HStack {
                Text(formatTimeMs(Int64(currentFrac * Double(dur))))
                    .font(.system(size: 12, weight: .medium).monospacedDigit())
                    .foregroundColor(Color.white.opacity(0.68))
                Spacer()
                Text("-\(formatTimeMs(max(0, app.durationMs - Int64(currentFrac * Double(dur)))))")
                    .font(.system(size: 12, weight: .medium).monospacedDigit())
                    .foregroundColor(Color.white.opacity(0.68))
            }

            HStack {
                Button {
                    UISelectionFeedbackGenerator().selectionChanged()
                    app.toggleShuffle()
                } label: {
                    VStack(spacing: 3) {
                        Image(systemName: "shuffle")
                            .font(.system(size: 18, weight: .semibold))
                            .foregroundColor(app.shuffleEnabled ? accent : Color.white.opacity(0.65))
                        Circle()
                            .fill(app.shuffleEnabled ? accent : Color.clear)
                            .frame(width: 4, height: 4)
                    }
                }
                Spacer()
                Button {
                    UIImpactFeedbackGenerator(style: .light).impactOccurred()
                    app.previousTrack()
                } label: {
                    Image(systemName: "backward.fill")
                        .font(.system(size: 26))
                        .foregroundColor(.white)
                }
                Spacer()
                Button {
                    UIImpactFeedbackGenerator(style: .light).impactOccurred()
                    app.togglePlayPause()
                } label: {
                    ZStack {
                        RoundedRectangle(cornerRadius: app.isPlaying ? 32 : 20, style: .continuous)
                            .fill(accent)
                            .frame(width: app.isPlaying ? 104 : 84, height: 58)
                            .shadow(color: accent.opacity(0.35), radius: 14)
                        Image(systemName: app.isPlaying ? "pause.fill" : "play.fill")
                            .font(.system(size: 26, weight: .bold))
                            .foregroundColor(Color(red: 0.04, green: 0.04, blue: 0.06))
                    }
                }
                .animation(reduceMotion ? nil : .spring(response: 0.30, dampingFraction: 0.78), value: app.isPlaying)
                Spacer()
                Button {
                    UIImpactFeedbackGenerator(style: .light).impactOccurred()
                    app.nextTrack()
                } label: {
                    Image(systemName: "forward.fill")
                        .font(.system(size: 26))
                        .foregroundColor(.white)
                }
                Spacer()
                Button {
                    UISelectionFeedbackGenerator().selectionChanged()
                    app.cycleRepeat()
                } label: {
                    VStack(spacing: 3) {
                        Image(systemName: app.repeatMode == .one ? "repeat.1" : "repeat")
                            .font(.system(size: 18, weight: .semibold))
                            .foregroundColor(app.repeatMode != .off ? accent : Color.white.opacity(0.65))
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
    private func moreOptionsSheet(accent: Color) -> some View {
        NavigationView {
            List {
                Section {
                    Button {
                        activeSubSheet = .output
                    } label: {
                        Label("Cast & Audio Output · \(activeDeviceLabel)", systemImage: "airplayaudio")
                    }
                    Button {
                        activeSubSheet = .signalPath
                    } label: {
                        Label("Signal Path Telemetry", systemImage: "waveform.path.ecg")
                    }
                    Button {
                        activeSubSheet = .eq
                    } label: {
                        Label("10-Band Graphic EQ", systemImage: "slider.vertical.3")
                    }
                }

                Section("Appearance") {
                    ForEach(PlayerArtworkStyle.allCases) { style in
                        Button {
                            app.setArtworkStyle(style)
                            activeSubSheet = nil
                        } label: {
                            HStack {
                                Text(style.label)
                                Spacer()
                                if app.artworkStyle == style {
                                    Image(systemName: "checkmark").foregroundColor(accent)
                                }
                            }
                        }
                    }
                }

                if let track = app.currentTrack {
                    Section("Playback") {
                        Button {
                            app.playSmartShuffled(app.tracks, source: "Radio: \(track.title)")
                            activeSubSheet = nil
                        } label: {
                            Label("Start Local Radio", systemImage: "dot.radiowaves.left.and.right")
                        }
                        Button {
                            app.addToQueue(track)
                            activeSubSheet = nil
                        } label: {
                            Label("Add to Queue", systemImage: "text.append")
                        }
                    }
                }
            }
            .navigationTitle("More Options")
            .navigationBarTitleDisplayMode(.inline)
        }
        .preferredColorScheme(.dark)
        .presentationDetents([.medium, .large])
    }

    @ViewBuilder
    private func outputAndCastSheet(accent: Color) -> some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 14) {
                HStack {
                    Text("Audio Output & Cast")
                        .font(.system(size: 20, weight: .bold))
                        .foregroundColor(.white)
                    Spacer()
                    if app.isDiscoveringCast {
                        ProgressView().tint(accent)
                    } else {
                        Button {
                            app.discoverCastDevices()
                        } label: {
                            Image(systemName: "arrow.clockwise")
                                .foregroundColor(accent)
                        }
                    }
                }

                if let err = app.castError {
                    Text(err)
                        .font(.system(size: 12))
                        .foregroundColor(.red)
                }

                // This Device & AirPlay
                HStack {
                    Image(systemName: activeDeviceIcon)
                        .font(.system(size: 18))
                        .foregroundColor(accent)
                    VStack(alignment: .leading, spacing: 2) {
                        Text(activeDeviceLabel)
                            .font(.system(size: 15, weight: .semibold))
                            .foregroundColor(.white)
                        Text(app.activeCastDevice != nil ? "Casting · Tap below to return to phone" : "iOS CoreAudio / AirPlay")
                            .font(.system(size: 12))
                            .foregroundColor(.gray)
                    }
                    Spacer()
                    if app.activeCastDevice != nil {
                        Button("Return") {
                            app.disconnectCastDevice()
                        }
                        .font(.system(size: 12, weight: .semibold))
                        .foregroundColor(accent)
                    } else {
                        AirPlayRoutePickerView()
                            .frame(width: 36, height: 36)
                    }
                }
                .padding(14)
                .obsidianCard(cornerRadius: 16, fill: app.accentTheme.cardColor)

                // Sonos & DLNA Speakers
                Text("SONOS & DLNA SPEAKERS")
                    .font(.system(size: 10, weight: .heavy))
                    .foregroundColor(accent)

                if app.castDevices.isEmpty && !app.isDiscoveringCast {
                    Text("No Sonos or DLNA speakers found yet. Ensure you are on the same Wi-Fi and tap refresh.")
                        .font(.system(size: 12))
                        .foregroundColor(.gray)
                }

                ForEach(app.castDevices) { dev in
                    let selected = app.activeCastDevice?.id == dev.id
                    HStack {
                        Image(systemName: dev.isSonos ? "hifispeaker.fill" : "airplayaudio")
                            .foregroundColor(selected ? accent : .white)
                        VStack(alignment: .leading, spacing: 2) {
                            Text(dev.name)
                                .font(.system(size: 14, weight: .semibold))
                                .foregroundColor(.white)
                            Text(dev.isSonos ? "Sonos" : "DLNA")
                                .font(.system(size: 11))
                                .foregroundColor(.gray)
                        }
                        Spacer()
                        Text(selected ? "Disconnect" : "Connect")
                            .font(.system(size: 12, weight: .semibold))
                            .foregroundColor(accent)
                    }
                    .padding(12)
                    .obsidianCard(cornerRadius: 14, fill: app.accentTheme.cardColor)
                    .onTapGesture {
                        if selected { app.disconnectCastDevice() } else { app.connectCastDevice(dev) }
                    }
                }

                Text("Note: Google Home / Chromecast SDK discovery is Android-only on native builds; iOS uses AirPlay, Sonos, and DLNA.")
                    .font(.system(size: 11))
                    .foregroundColor(.gray)

                Button {
                    activeSubSheet = nil
                    onCollapse()
                    onOpenDevices()
                } label: {
                    Label("Open Devices & Lokal Link", systemImage: "hifispeaker.2.fill")
                        .font(.system(size: 14, weight: .semibold))
                        .foregroundColor(Color(red: 0.04, green: 0.04, blue: 0.06))
                        .frame(maxWidth: .infinity)
                        .padding(.vertical, 12)
                        .background(accent)
                        .clipShape(Capsule())
                }
                .buttonStyle(.plain)
            }
            .padding(20)
        }
        .background(app.accentTheme.backgroundColor.ignoresSafeArea())
        .preferredColorScheme(.dark)
        .presentationDetents([.medium, .large])
        .onAppear {
            if app.castDevices.isEmpty && !app.isDiscoveringCast {
                app.discoverCastDevices()
            }
        }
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
            ("Off", nil), ("15m", 15), ("30m", 30), ("60m", 60)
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
