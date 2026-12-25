import SwiftUI
import UIKit

/// 1:1 SwiftUI port of Flutter's `LokalCoverFlow`:
/// - Continuous fractional `position` with momentum glide & rubber-band ends
/// - Clean 6pt rounded sleeves with soft shadow (NO reflection, horizon line, or dimming box)
/// - Tap any cover to glide it forward and play immediately
/// - Long-press the facing cover to flip 180° revealing its track list & PLAY button
struct CoverFlowView: View {
    let albums: [CoverFlowAlbum]
    let accent: Color
    let cardColor: Color
    let onPlayAlbum: (CoverFlowAlbum) -> Void
    let onPlayTrack: (Track, [Track], String) -> Void
    let onSelectAlbum: (CoverFlowAlbum) -> Void
    var initialIndex: Int? = nil
    var onActiveIndexChanged: (Int) -> Void = { _ in }

    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @Environment(\.horizontalSizeClass) private var hSizeClass

    @State private var position: CGFloat = 0
    @State private var dragStartPosition: CGFloat? = nil
    @State private var activeIndex: Int = 0
    @State private var flipProgress: Double = 0
    @State private var flipped: Bool = false

    // Reference-calibrated Flutter/iTunes geometry constants
    private let firstCenter: CGFloat = 0.91
    private let farStep: CGFloat = 0.18
    private let sideDepth: CGFloat = 0.60
    private let focalLength: CGFloat = 1.92
    private let startSlope: CGFloat = 0.70
    private let fanAngleDeg: Double = 60.0
    private let maxGlideSpeed: CGFloat = 14.0
    private let maxFlingVelocity: CGFloat = 18.0
    private let flingProjection: CGFloat = 0.30

    private var firstScreenCenter: CGFloat { firstCenter / (1 + sideDepth / focalLength) }
    private var farScreenStep: CGFloat { farStep / (1 + sideDepth / focalLength) }
    private var lastIndex: Int { max(0, albums.count - 1) }

    private func depthDistance(_ d: CGFloat) -> CGFloat {
        let a = abs(d)
        if a >= 1 { return sideDepth }
        return sideDepth * a * a * (3 - 2 * a)
    }

    private func projectedCenterDistance(_ d: CGFloat) -> CGFloat {
        let a = abs(d)
        if a >= 1 { return firstScreenCenter + (a - 1) * farScreenStep }
        let c2 = 3 * firstScreenCenter - 2 * startSlope - farScreenStep
        let c3 = startSlope + farScreenStep - 2 * firstScreenCenter
        return startSlope * a + c2 * a * a + c3 * a * a * a
    }

    private func glide(to targetRaw: CGFloat) {
        let target = min(CGFloat(lastIndex), max(0, targetRaw))
        let distance = abs(target - position)
        if reduceMotion || distance < 0.001 {
            position = target
            updateActiveIndex(from: target)
            return
        }
        let duration = min(6.0, max(0.22, Double(3.0 * distance / maxGlideSpeed)))
        withAnimation(.timingCurve(0.33, 1.0, 0.68, 1.0, duration: duration)) {
            position = target
        }
        updateActiveIndex(from: target)
    }

    private func updateActiveIndex(from pos: CGFloat) {
        let idx = min(lastIndex, max(0, Int(pos.rounded())))
        if idx != activeIndex {
            activeIndex = idx
            onActiveIndexChanged(idx)
            UISelectionFeedbackGenerator().selectionChanged()
            if flipped {
                flipped = false
                withAnimation(.easeOut(duration: 0.25)) {
                    flipProgress = 0
                }
            }
        }
    }

    private func toggleFlip() {
        UIImpactFeedbackGenerator(style: .medium).impactOccurred()
        flipped.toggle()
        if reduceMotion {
            flipProgress = flipped ? 1 : 0
        } else {
            withAnimation(.timingCurve(0.33, 1.0, 0.68, 1.0, duration: 0.45)) {
                flipProgress = flipped ? 1 : 0
            }
        }
    }

    private func selectAndPlay(_ index: Int) {
        guard albums.indices.contains(index) else { return }
        UIImpactFeedbackGenerator(style: .light).impactOccurred()
        if flipped {
            flipped = false
            withAnimation(.easeOut(duration: 0.22)) {
                flipProgress = 0
            }
        }
        if index != activeIndex {
            glide(to: CGFloat(index))
        }
        onPlayAlbum(albums[index])
    }

    var body: some View {
        if albums.isEmpty {
            EmptyView()
        } else {
            let isTablet = hSizeClass == .regular
            let active = albums[min(lastIndex, max(0, activeIndex))]

            VStack(spacing: 8) {
                GeometryReader { geo in
                    let maxCap: CGFloat = isTablet ? 360 : 250
                    let sleeveSize = min(maxCap, min(geo.size.width * (isTablet ? 0.46 : 0.60), UIScreen.main.bounds.height * (isTablet ? 0.44 : 0.30)))
                    let albumWidth = sleeveSize * 0.55
                    let stageHeight = sleeveSize * 1.18
                    let radius = reduceMotion ? 2 : 5
                    let first = max(0, Int(floor(position)) - radius)
                    let last = min(lastIndex, Int(ceil(position)) + radius)
                    let visible = Array(first...last).sorted { abs(CGFloat($0) - position) > abs(CGFloat($1) - position) }

                    ZStack {
                        ForEach(visible, id: \.self) { i in
                            let album = albums[i]
                            let d = CGFloat(i) - position
                            let ad = abs(d)
                            let s: CGFloat = d < 0 ? -1 : (d > 0 ? 1 : 0)
                            let near = min(1, ad)
                            let isCenter = i == activeIndex
                            let flip = isCenter ? flipProgress : 0
                            let showBack = flip > 0.5

                            let depth = reduceMotion ? 0 : depthDistance(ad)
                            let scale = reduceMotion ? 1 : (1 / (1 + depth / focalLength))
                            let tx = reduceMotion ? d * sleeveSize * 1.06 : s * sleeveSize * projectedCenterDistance(ad)
                            let angle = (reduceMotion ? 0 : Double(-s * (2 * near - near * near)) * fanAngleDeg) + (flip * 180.0)
                            let alpha = Double(max(0, 1 - max(0, ad - 4)))

                            Group {
                                if showBack {
                                    coverBackView(album: album, size: sleeveSize)
                                        .rotation3DEffect(.degrees(180), axis: (x: 0, y: 1, z: 0))
                                } else {
                                    coverFrontView(album: album, size: sleeveSize, isCenter: isCenter)
                                }
                            }
                            .frame(width: sleeveSize, height: sleeveSize)
                            .scaleEffect(scale)
                            .rotation3DEffect(
                                .degrees(angle),
                                axis: (x: 0, y: 1, z: 0),
                                perspective: 1.0 / Double(focalLength)
                            )
                            .offset(x: tx, y: 0)
                            .opacity(alpha)
                            .zIndex(Double(100 - ad))
                            .contentShape(Rectangle())
                            .onTapGesture {
                                if showBack { return }
                                selectAndPlay(i)
                            }
                            .onLongPressGesture(minimumDuration: 0.42) {
                                if isCenter {
                                    toggleFlip()
                                } else {
                                    glide(to: CGFloat(i))
                                }
                            }
                        }
                    }
                    .frame(width: geo.size.width, height: stageHeight)
                    .contentShape(Rectangle())
                    .gesture(
                        DragGesture(minimumDistance: 12)
                            .onChanged { value in
                                if dragStartPosition == nil {
                                    dragStartPosition = position
                                }
                                let start = dragStartPosition ?? position
                                var next = start - value.translation.width / albumWidth
                                if next < 0 { next = next / 3 }
                                if next > CGFloat(lastIndex) {
                                    next = CGFloat(lastIndex) + (next - CGFloat(lastIndex)) / 3
                                }
                                position = next
                                updateActiveIndex(from: next)
                            }
                            .onEnded { value in
                                dragStartPosition = nil
                                // iOS 16-compatible velocity estimate from predicted deceleration.
                                let estVelWidth = (value.predictedEndTranslation.width - value.translation.width) * 4.0
                                let rawVel = -estVelWidth / albumWidth
                                let safeVel = min(maxFlingVelocity, max(-maxFlingVelocity, rawVel))
                                let projected = position + safeVel * flingProjection
                                glide(to: projected.rounded())
                            }
                    )
                }
                .frame(height: (isTablet ? 360 : min(250, UIScreen.main.bounds.height * 0.30)) * 1.18)

                // Clean centered caption (album title + artist)
                VStack(spacing: 2) {
                    Text(active.album)
                        .font(.system(size: 17, weight: .semibold))
                        .foregroundColor(.white)
                        .lineLimit(1)
                        .onTapGesture { onSelectAlbum(active) }
                    Text(active.artist)
                        .font(.system(size: 14))
                        .foregroundColor(Color(red: 0.62, green: 0.64, blue: 0.72))
                        .lineLimit(1)
                }
                .padding(.horizontal, 24)
            }
            .onAppear {
                if let saved = initialIndex, albums.indices.contains(saved) {
                    position = CGFloat(saved)
                    activeIndex = saved
                } else if albums.count > 1 && position == 0 {
                    let mid = albums.count / 2
                    position = CGFloat(mid)
                    activeIndex = mid
                    onActiveIndexChanged(mid)
                }
            }
            .onChange(of: albums.count) { newCount in
                let maxIdx = CGFloat(max(0, newCount - 1))
                if position > maxIdx {
                    position = maxIdx
                    activeIndex = Int(maxIdx)
                }
            }
        }
    }

    @ViewBuilder
    private func coverFrontView(album: CoverFlowAlbum, size: CGFloat, isCenter: Bool) -> some View {
        let tint = ambientColorForSeed(album.key, fallback: accent)
        ZStack {
            LinearGradient(
                colors: [tint.opacity(0.45), cardColor],
                startPoint: .topLeading,
                endPoint: .bottomTrailing
            )
            Text(album.album)
                .font(.system(size: 14, weight: .semibold))
                .foregroundColor(.white.opacity(0.9))
                .multilineTextAlignment(.center)
                .lineLimit(3)
                .padding(14)

            if let urlStr = album.artworkUri, let url = URL(string: urlStr) {
                AsyncImage(url: url) { phase in
                    if case .success(let image) = phase {
                        image.resizable().scaledToFill()
                    }
                }
            }
        }
        .frame(width: size, height: size)
        .clipShape(RoundedRectangle(cornerRadius: 6, style: .continuous))
        .shadow(color: Color.black.opacity(isCenter ? 0.55 : 0.35), radius: isCenter ? 20 : 10, x: 0, y: isCenter ? 14 : 8)
    }

    @ViewBuilder
    private func coverBackView(album: CoverFlowAlbum, size: CGFloat) -> some View {
        VStack(alignment: .leading, spacing: 6) {
            HStack {
                Text(album.album)
                    .font(.system(size: 13, weight: .semibold))
                    .foregroundColor(.white)
                    .lineLimit(1)
                Spacer()
                Button("Cover") { toggleFlip() }
                    .font(.system(size: 11, weight: .semibold))
                    .foregroundColor(accent)
                    .buttonStyle(.plain)
            }

            ScrollView(showsIndicators: false) {
                LazyVStack(alignment: .leading, spacing: 4) {
                    ForEach(Array(album.tracks.enumerated()), id: \.offset) { idx, tr in
                        Button {
                            onPlayTrack(tr, album.tracks, album.album)
                        } label: {
                            HStack(spacing: 6) {
                                Text("\(idx + 1)")
                                    .font(.system(size: 10).monospacedDigit())
                                    .foregroundColor(.gray)
                                    .frame(width: 18, alignment: .leading)
                                Text(tr.title)
                                    .font(.system(size: 11.5))
                                    .foregroundColor(Color(red: 0.72, green: 0.74, blue: 0.80))
                                    .lineLimit(1)
                                Spacer()
                            }
                            .padding(.vertical, 2)
                        }
                        .buttonStyle(.plain)
                    }
                }
            }

            Button {
                onPlayAlbum(album)
            } label: {
                Text("PLAY")
                    .font(.system(size: 10, weight: .bold))
                    .tracking(0.8)
                    .foregroundColor(Color(red: 0.04, green: 0.04, blue: 0.06))
                    .padding(.horizontal, 12)
                    .padding(.vertical, 6)
                    .background(accent)
                    .clipShape(Capsule())
            }
            .buttonStyle(.plain)
        }
        .padding(14)
        .frame(width: size, height: size)
        .background(cardColor)
        .overlay(RoundedRectangle(cornerRadius: 6, style: .continuous).stroke(Color.white.opacity(0.14), lineWidth: 1))
        .clipShape(RoundedRectangle(cornerRadius: 6, style: .continuous))
    }
}
