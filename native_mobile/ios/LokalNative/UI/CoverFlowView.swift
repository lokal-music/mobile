import SwiftUI
import UIKit
import simd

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

    /// Position is driven per frame (like Flutter's AnimationController), so every pose is computed from the real
    /// value instead of SwiftUI interpolating between the two end poses.
    @StateObject private var driver = CoverFlowDriver()
    private var position: CGFloat { driver.position }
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
            driver.set(target)
            updateActiveIndex(from: target)
            return
        }
        let duration = min(6.0, max(0.22, Double(3.0 * distance / maxGlideSpeed)))
        driver.glide(to: target, duration: duration) { pos in
            updateActiveIndex(from: pos)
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

                    ZStack(alignment: .top) {
                        ForEach(visible, id: \.self) { i in
                            let album = albums[i]
                            let d = CGFloat(i) - position
                            let ad = abs(d)
                            let isCenter = i == activeIndex
                            let flip = isCenter ? flipProgress : 0
                            let showBack = flip > 0.5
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
                            .modifier(CoverFlowEffect(d: d, flip: flip, size: sleeveSize, reduced: reduceMotion))
                            .padding(.top, sleeveSize * 0.06)
                            .opacity(alpha)
                            .zIndex(Double(100 - ad))
                            .allowsHitTesting(showBack && isCenter)
                        }
                    }
                    .frame(width: geo.size.width, height: stageHeight, alignment: .top)
                    .contentShape(Rectangle())
                    .simultaneousGesture(
                        SpatialTapGesture().onEnded { value in
                            if flipped { return }
                            let idx = coverIndex(at: value.location, size: sleeveSize, stageWidth: geo.size.width)
                            selectAndPlay(idx)
                        }
                    )
                    .simultaneousGesture(
                        LongPressGesture(minimumDuration: 0.42).onEnded { _ in
                            if abs(position - CGFloat(activeIndex)) < 0.05 { toggleFlip() }
                        }
                    )
                    .gesture(
                        DragGesture(minimumDistance: 12)
                            .onChanged { value in
                                if dragStartPosition == nil {
                                    dragStartPosition = position
                                    driver.stop()
                                }
                                let start = dragStartPosition ?? position
                                var next = start - value.translation.width / albumWidth
                                if next < 0 { next = next / 3 }
                                if next > CGFloat(lastIndex) {
                                    next = CGFloat(lastIndex) + (next - CGFloat(lastIndex)) / 3
                                }
                                driver.set(next)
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
                    driver.set(CGFloat(saved))
                    activeIndex = saved
                } else if albums.count > 1 && position == 0 {
                    let mid = albums.count / 2
                    driver.set(CGFloat(mid))
                    activeIndex = mid
                    onActiveIndexChanged(mid)
                }
            }
            .onChange(of: albums.count) { newCount in
                let maxIdx = CGFloat(max(0, newCount - 1))
                if position > maxIdx {
                    driver.set(maxIdx)
                    activeIndex = Int(maxIdx)
                }
            }
        }
    }

    /// Which cover a tap at [point] (stage coordinates) lands on: the nearest-to-front projected quad that
    /// contains it, else the cover whose rail slot is closest (Flutter's `_indexAt`).
    private func coverIndex(at point: CGPoint, size: CGFloat, stageWidth: CGFloat) -> Int {
        let radius = reduceMotion ? 2 : 5
        let first = max(0, Int(floor(position)) - radius)
        let last = min(lastIndex, Int(ceil(position)) + radius)
        var best: Int? = nil
        var bestDistance = CGFloat.greatestFiniteMagnitude
        for i in first...last {
            let d = CGFloat(i) - position
            let quad = CoverFlowGeometry.quad(d: d, flip: i == activeIndex ? flipProgress : 0, size: size, reduced: reduceMotion)
                .map { CGPoint(x: $0.x + stageWidth / 2 - size / 2, y: $0.y + size * 0.06) }
            if CoverFlowGeometry.contains(point, in: quad), abs(d) < bestDistance {
                best = i
                bestDistance = abs(d)
            }
        }
        if let best { return best }
        let guess = position + (point.x - stageWidth / 2) / (size * 1.06)
        return min(lastIndex, max(0, Int(guess.rounded())))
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
        .shadow(color: Color.black.opacity(0.45), radius: 20, x: 0, y: 18)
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


// MARK: - Exact port of Flutter's cover transform

enum CoverFlowGeometry {
    static let firstCenter = 0.91
    static let farStep = 0.18
    static let sideDepth = 0.60
    static let focalLength = 1.92
    static let startSlope = 0.70
    static let fanAngleDeg = 60.0
    static let vanishY = 0.16

    static var firstScreenCenter: Double { firstCenter / (1 + sideDepth / focalLength) }
    static var farScreenStep: Double { farStep / (1 + sideDepth / focalLength) }

    static func depthDistance(_ distance: Double) -> Double {
        let a = abs(distance)
        if a >= 1 { return sideDepth }
        return sideDepth * a * a * (3 - 2 * a)
    }

    static func projectedCenterDistance(_ distance: Double) -> Double {
        let a = abs(distance)
        if a >= 1 { return firstScreenCenter + (a - 1) * farScreenStep }
        let c2 = 3 * firstScreenCenter - 2 * startSlope - farScreenStep
        let c3 = startSlope + farScreenStep - 2 * firstScreenCenter
        return startSlope * a + c2 * a * a + c3 * a * a * a
    }

    /// World-space x translation: solves the perspective divide so the projected centre stays on its rail.
    static func centerDistance(_ distance: Double) -> Double {
        projectedCenterDistance(distance) * (1 + depthDistance(distance) / focalLength)
    }

    private static func translation(_ x: Double, _ y: Double, _ z: Double) -> simd_double4x4 {
        var m = matrix_identity_double4x4
        m.columns.3 = SIMD4<Double>(x, y, z, 1)
        return m
    }

    /// Flutter's `Matrix4` column-vector convention:
    /// T(origin) · T(0,vanish) · P · T(dx,-vanish,depth) · Ry(angle) · T(-origin).
    static func matrix(d: CGFloat, flip: Double, size: CGFloat, reduced: Bool) -> simd_double4x4 {
        let size = Double(size)
        let d = Double(d)
        let ad = abs(d)
        let side: Double = d > 0 ? 1 : (d < 0 ? -1 : 0)
        let near = min(1, ad)
        let dx = reduced ? d * size * 1.06 : side * size * centerDistance(ad)
        let angle = (reduced ? 0 : -side * (2 * near - near * near) * fanAngleDeg * .pi / 180) + flip * .pi
        let depth = reduced ? 0 : -size * depthDistance(ad)
        let vanish = size * vanishY

        var perspective = matrix_identity_double4x4
        perspective.columns.2.w = -1 / (focalLength * size)

        let c = cos(angle), s = sin(angle)
        let rotY = simd_double4x4(columns: (
            SIMD4<Double>(c, 0, -s, 0),
            SIMD4<Double>(0, 1, 0, 0),
            SIMD4<Double>(s, 0, c, 0),
            SIMD4<Double>(0, 0, 0, 1)
        ))

        let half = size / 2
        let inner = perspective * translation(dx, -vanish, depth) * rotY
        return translation(half, half, 0) * translation(0, vanish, 0) * inner * translation(-half, -half, 0)
    }

    /// The projected corners (TL, TR, BR, BL) in the cover's own frame.
    static func quad(d: CGFloat, flip: Double, size: CGFloat, reduced: Bool) -> [CGPoint] {
        let m = matrix(d: d, flip: flip, size: size, reduced: reduced)
        let s = Double(size)
        return [(0.0, 0.0), (s, 0.0), (s, s), (0.0, s)].map { corner in
            let v = m * SIMD4<Double>(corner.0, corner.1, 0, 1)
            let w = v.w == 0 ? 1 : v.w
            return CGPoint(x: v.x / w, y: v.y / w)
        }
    }

    static func contains(_ p: CGPoint, in poly: [CGPoint]) -> Bool {
        var inside = false
        var j = poly.count - 1
        for i in 0..<poly.count {
            let a = poly[i], b = poly[j]
            if (a.y > p.y) != (b.y > p.y), p.x < (b.x - a.x) * (p.y - a.y) / (b.y - a.y) + a.x {
                inside.toggle()
            }
            j = i
        }
        return inside
    }
}

struct CoverFlowEffect: GeometryEffect {
    var d: CGFloat
    var flip: Double
    var size: CGFloat
    var reduced: Bool

    func effectValue(size _: CGSize) -> ProjectionTransform {
        let a = CoverFlowGeometry.matrix(d: d, flip: flip, size: size, reduced: reduced)
        // Column-vector matrix -> CATransform3D (row-vector): transpose.
        let t = CATransform3D(
            m11: a.columns.0.x, m12: a.columns.0.y, m13: a.columns.0.z, m14: a.columns.0.w,
            m21: a.columns.1.x, m22: a.columns.1.y, m23: a.columns.1.z, m24: a.columns.1.w,
            m31: a.columns.2.x, m32: a.columns.2.y, m33: a.columns.2.z, m34: a.columns.2.w,
            m41: a.columns.3.x, m42: a.columns.3.y, m43: a.columns.3.z, m44: a.columns.3.w
        )
        return ProjectionTransform(t)
    }
}

/// Frame-by-frame position, eased with Flutter's `Curves.easeOutCubic` equivalent cubic-bezier(0.33, 1, 0.68, 1).
final class CoverFlowDriver: ObservableObject {
    @Published var position: CGFloat = 0
    private var link: CADisplayLink?
    private var from: CGFloat = 0
    private var to: CGFloat = 0
    private var start: CFTimeInterval = 0
    private var duration: Double = 0
    private var onTick: ((CGFloat) -> Void)?

    func set(_ value: CGFloat) {
        stop()
        position = value
    }

    func stop() {
        link?.invalidate()
        link = nil
        onTick = nil
    }

    func glide(to target: CGFloat, duration: Double, onTick: @escaping (CGFloat) -> Void) {
        stop()
        from = position
        to = target
        self.duration = max(0.01, duration)
        self.onTick = onTick
        start = CACurrentMediaTime()
        let l = CADisplayLink(target: self, selector: #selector(step))
        l.add(to: .main, forMode: .common)
        link = l
    }

    @objc private func step() {
        let t = min(1, (CACurrentMediaTime() - start) / duration)
        let eased = CoverFlowDriver.ease(t)
        position = from + (to - from) * CGFloat(eased)
        onTick?(position)
        if t >= 1 {
            position = to
            stop()
        }
    }

    /// cubic-bezier(0.33, 1, 0.68, 1): solve x(u) = t by bisection, return y(u).
    private static func ease(_ t: Double) -> Double {
        func bez(_ u: Double, _ a: Double, _ b: Double) -> Double {
            let v = 1 - u
            return 3 * v * v * u * a + 3 * v * u * u * b + u * u * u
        }
        var lo = 0.0, hi = 1.0
        for _ in 0..<24 {
            let mid = (lo + hi) / 2
            if bez(mid, 0.33, 0.68) < t { lo = mid } else { hi = mid }
        }
        return bez((lo + hi) / 2, 1.0, 1.0)
    }
}
