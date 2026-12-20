import SwiftUI

/// Deterministic rich saturated ambient color derived from a track or album seed string.
func ambientColorForSeed(_ seed: String?, fallback: Color) -> Color {
    guard let s = seed, !s.isEmpty else { return fallback }
    var hash: UInt64 = 2166136261
    for scalar in s.unicodeScalars {
        hash = (hash ^ UInt64(scalar.value)) &* 16777619
    }
    let hue = Double(hash % 360) / 360.0
    return Color(hue: hue, saturation: 0.72, brightness: 0.84)
}

/// Crisp solid Spatial Obsidian content card with subtle 1px top-edge light catch.
/// Keeps text and artwork razor-sharp (never muddy glass-on-glass).
struct ObsidianCardModifier: ViewModifier {
    var cornerRadius: CGFloat = 20
    var highlightColor: Color? = nil
    var cardFill: Color = Color(red: 0.075, green: 0.075, blue: 0.106)

    func body(content: Content) -> some View {
        content
            .background(
                RoundedRectangle(cornerRadius: cornerRadius, style: .continuous)
                    .fill(cardFill)
            )
            .overlay(
                RoundedRectangle(cornerRadius: cornerRadius, style: .continuous)
                    .stroke(
                        LinearGradient(
                            colors: [
                                (highlightColor ?? .white).opacity(highlightColor == nil ? 0.10 : 0.55),
                                Color.white.opacity(0.02)
                            ],
                            startPoint: .top,
                            endPoint: .bottom
                        ),
                        lineWidth: 1
                    )
            )
    }
}

/// Translucent Frosted Liquid Glass surface — strictly reserved for floating chrome:
/// floating pill navigation dock, floating mini-player capsule, and floating action pills.
struct LiquidGlassModifier: ViewModifier {
    var cornerRadius: CGFloat = 28
    var highlightColor: Color? = nil

    func body(content: Content) -> some View {
        content
            .background(
                RoundedRectangle(cornerRadius: cornerRadius, style: .continuous)
                    .fill(.ultraThinMaterial)
                    .overlay(
                        RoundedRectangle(cornerRadius: cornerRadius, style: .continuous)
                            .fill(Color(red: 0.07, green: 0.07, blue: 0.11).opacity(0.76))
                    )
            )
            .overlay(
                RoundedRectangle(cornerRadius: cornerRadius, style: .continuous)
                    .stroke(
                        LinearGradient(
                            colors: [
                                (highlightColor ?? .white).opacity(highlightColor == nil ? 0.22 : 0.58),
                                Color.white.opacity(0.05)
                            ],
                            startPoint: .topLeading,
                            endPoint: .bottomTrailing
                        ),
                        lineWidth: 1
                    )
            )
    }
}

extension View {
    func obsidianCard(
        cornerRadius: CGFloat = 20,
        highlight: Color? = nil,
        fill: Color = Color(red: 0.075, green: 0.075, blue: 0.106)
    ) -> some View {
        modifier(ObsidianCardModifier(cornerRadius: cornerRadius, highlightColor: highlight, cardFill: fill))
    }

    func liquidGlass(cornerRadius: CGFloat = 28, highlight: Color? = nil) -> some View {
        modifier(LiquidGlassModifier(cornerRadius: cornerRadius, highlightColor: highlight))
    }

    func obsidianGlass(cornerRadius: CGFloat = 20, highlight: Color? = nil) -> some View {
        obsidianCard(cornerRadius: cornerRadius, highlight: highlight)
    }
}

struct QualityPillView: View {
    let tier: String
    let accent: Color

    var body: some View {
        let lower = tier.lowercased()
        let isHiRes = lower.contains("hi-res")
        let isLossless = lower.contains("lossless")
        let label = isHiRes ? "HI-RES" : (isLossless ? "LOSSLESS" : (lower.contains("high") ? "HIGH" : String(tier.uppercased().prefix(8))))
        let tint: Color = isHiRes
            ? Color(red: 1.0, green: 0.82, blue: 0.40)
            : (isLossless ? Color(red: 0.0, green: 0.90, blue: 1.0) : Color(red: 0.58, green: 0.60, blue: 0.68))

        Text(label)
            .font(.system(size: 9, weight: .heavy))
            .tracking(0.6)
            .foregroundColor(tint)
            .padding(.horizontal, 6)
            .padding(.vertical, 2)
            .background(tint.opacity(0.14))
            .overlay(RoundedRectangle(cornerRadius: 6, style: .continuous).stroke(tint.opacity(0.42), lineWidth: 0.75))
            .cornerRadius(6)
    }
}

struct TrackArtworkView: View {
    let urlString: String?
    let size: CGFloat
    var cornerRadius: CGFloat = 12
    let accent: Color
    var seed: String? = nil

    var body: some View {
        let tint = ambientColorForSeed(seed, fallback: accent)
        ZStack {
            LinearGradient(
                colors: [tint.opacity(0.36), Color(red: 0.11, green: 0.11, blue: 0.17), Color(red: 0.06, green: 0.06, blue: 0.09)],
                startPoint: .topLeading,
                endPoint: .bottomTrailing
            )
            Image(systemName: "music.note")
                .font(.system(size: size * 0.36, weight: .semibold))
                .foregroundColor(tint.opacity(0.85))

            if let urlStr = urlString, let url = URL(string: urlStr) {
                AsyncImage(url: url) { phase in
                    if case .success(let image) = phase {
                        image.resizable().scaledToFill()
                    }
                }
            }
        }
        .frame(width: size, height: size)
        .clipShape(RoundedRectangle(cornerRadius: cornerRadius, style: .continuous))
        .overlay(
            RoundedRectangle(cornerRadius: cornerRadius, style: .continuous)
                .stroke(Color.white.opacity(0.11), lineWidth: 1)
        )
    }
}

/// Edge-to-edge continuous blurred album-cover backdrop with smooth crossfade on track change.
struct FullBleedBlurredBackdropView: View {
    let urlString: String?
    let ambient: Color
    let background: Color
    let isPlaying: Bool

    @State private var activeUrl: String? = nil
    @State private var previousUrl: String? = nil

    var body: some View {
        GeometryReader { geo in
            ZStack {
                background

                if let prev = previousUrl, prev != activeUrl, let url = URL(string: prev) {
                    AsyncImage(url: url) { phase in
                        if case .success(let image) = phase {
                            image
                                .resizable()
                                .scaledToFill()
                                .frame(width: geo.size.width * 1.24, height: geo.size.height * 1.24)
                                .blur(radius: 56)
                                .saturation(1.32)
                                .opacity(isPlaying ? 0.56 : 0.40)
                        }
                    }
                    .frame(width: geo.size.width, height: geo.size.height)
                    .clipped()
                }

                if let urlStr = activeUrl ?? urlString, let url = URL(string: urlStr) {
                    AsyncImage(url: url) { phase in
                        if case .success(let image) = phase {
                            image
                                .resizable()
                                .scaledToFill()
                                .frame(width: geo.size.width * 1.24, height: geo.size.height * 1.24)
                                .blur(radius: 56)
                                .saturation(1.32)
                                .opacity(isPlaying ? 0.62 : 0.44)
                        }
                    }
                    .id(urlStr)
                    .transition(.opacity)
                    .frame(width: geo.size.width, height: geo.size.height)
                    .clipped()
                }

                // Seamless full-width color wash & obsidian vertical transition
                LinearGradient(
                    stops: [
                        .init(color: Color(red: 0.03, green: 0.03, blue: 0.05).opacity(0.42), location: 0.00),
                        .init(color: ambient.opacity(isPlaying ? 0.22 : 0.14), location: 0.28),
                        .init(color: Color(red: 0.04, green: 0.04, blue: 0.06).opacity(0.74), location: 0.62),
                        .init(color: background.opacity(0.97), location: 1.00)
                    ],
                    startPoint: .top,
                    endPoint: .bottom
                )
                .animation(.easeInOut(duration: 0.6), value: ambient)
            }
            .frame(width: geo.size.width, height: geo.size.height)
            .onAppear { activeUrl = urlString }
            .onChange(of: urlString) { newVal in
                previousUrl = activeUrl
                withAnimation(.easeInOut(duration: 0.6)) {
                    activeUrl = newVal
                }
            }
        }
        .ignoresSafeArea()
    }
}

/// Full-cover artwork container that always preserves the complete cover without over-zooming.
struct ResponsiveTrackArtworkView: View {
    let urlString: String?
    var cornerRadius: CGFloat = 22
    let accent: Color
    var seed: String? = nil
    var showBorder: Bool = true

    var body: some View {
        let tint = ambientColorForSeed(seed, fallback: accent)
        ZStack {
            LinearGradient(
                colors: [tint.opacity(0.36), Color(red: 0.11, green: 0.11, blue: 0.17), Color(red: 0.06, green: 0.06, blue: 0.09)],
                startPoint: .topLeading,
                endPoint: .bottomTrailing
            )
            Image(systemName: "music.note")
                .font(.system(size: 64, weight: .semibold))
                .foregroundColor(tint.opacity(0.85))

            if let urlStr = urlString, let url = URL(string: urlStr) {
                AsyncImage(url: url) { phase in
                    if case .success(let image) = phase {
                        image
                            .resizable()
                            .scaledToFit()
                            .frame(maxWidth: .infinity, maxHeight: .infinity)
                    }
                }
            }
        }
        .aspectRatio(1, contentMode: .fit)
        .clipShape(RoundedRectangle(cornerRadius: cornerRadius, style: .continuous))
        .overlay(
            RoundedRectangle(cornerRadius: cornerRadius, style: .continuous)
                .stroke(Color.white.opacity(showBorder ? 0.12 : 0.0), lineWidth: 1)
        )
    }
}

struct TrackRowView: View {
    let track: Track
    let isActive: Bool
    let accent: Color
    let onTap: () -> Void
    let onLike: () -> Void
    let onPlayNext: () -> Void
    let onAddQueue: () -> Void
    var onViewAlbum: ((String) -> Void)? = nil

    var body: some View {
        HStack(spacing: 12) {
            ZStack {
                TrackArtworkView(
                    urlString: track.artworkUri,
                    size: 48,
                    cornerRadius: 11,
                    accent: accent,
                    seed: "\(track.artist):\(track.album)"
                )
                if isActive {
                    RoundedRectangle(cornerRadius: 11, style: .continuous)
                        .fill(Color.black.opacity(0.45))
                        .frame(width: 48, height: 48)
                    Image(systemName: "waveform")
                        .font(.system(size: 16, weight: .bold))
                        .foregroundColor(accent)
                }
            }

            VStack(alignment: .leading, spacing: 3) {
                Text(track.title)
                    .font(.system(size: 15, weight: .semibold))
                    .foregroundColor(isActive ? accent : .white)
                    .lineLimit(1)
                HStack(spacing: 6) {
                    QualityPillView(tier: track.qualityTier, accent: accent)
                    Text(subtitleText)
                        .font(.system(size: 12))
                        .foregroundColor(Color(red: 0.58, green: 0.60, blue: 0.68))
                        .lineLimit(1)
                }
            }

            Spacer()

            Button {
                withAnimation(.spring(response: 0.28, dampingFraction: 0.62)) {
                    onLike()
                }
            } label: {
                Image(systemName: track.liked ? "heart.fill" : "heart")
                    .font(.system(size: 16))
                    .foregroundColor(track.liked ? accent : Color(red: 0.55, green: 0.57, blue: 0.65))
                    .scaleEffect(track.liked ? 1.12 : 1.0)
            }
            .buttonStyle(.plain)

            Menu {
                Button {
                    onPlayNext()
                } label: {
                    Label("Play Next", systemImage: "text.insert")
                }
                Button {
                    onAddQueue()
                } label: {
                    Label("Add to Queue", systemImage: "text.append")
                }
                if let viewAlbum = onViewAlbum, !track.album.isEmpty {
                    Button {
                        viewAlbum(track.album)
                    } label: {
                        Label("View Album", systemImage: "square.stack")
                    }
                }
            } label: {
                Image(systemName: "ellipsis")
                    .foregroundColor(Color(red: 0.55, green: 0.57, blue: 0.65))
                    .frame(width: 28, height: 28)
            }
        }
        .padding(.horizontal, 10)
        .padding(.vertical, 8)
        .background(isActive ? accent.opacity(0.10) : Color.clear)
        .cornerRadius(15)
        .contentShape(Rectangle())
        .onTapGesture(perform: onTap)
    }

    private var subtitleText: String {
        var parts = [track.artist]
        if !track.album.isEmpty { parts.append(track.album) }
        if track.durationMs > 0 { parts.append(formatTimeMs(track.durationMs)) }
        return parts.joined(separator: " · ")
    }
}

/// Unified 44pt circular glass header button matching Flutter's `LokalGlassButton`.
struct LokalGlassCircleButton: View {
    let systemName: String
    var tint: Color = .white
    var size: CGFloat = 44
    var iconSize: CGFloat = 19
    let action: () -> Void

    var body: some View {
        Button(action: action) {
            Image(systemName: systemName)
                .font(.system(size: iconSize, weight: .semibold))
                .foregroundColor(tint)
                .frame(width: size, height: size)
                .background(Color.white.opacity(0.08))
                .overlay(Circle().stroke(Color.white.opacity(0.14), lineWidth: 1))
                .clipShape(Circle())
        }
        .buttonStyle(.plain)
    }
}
