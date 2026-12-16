import SwiftUI

struct ObsidianGlassCardModifier: ViewModifier {
    var cornerRadius: CGFloat = 20
    var highlightColor: Color? = nil

    func body(content: Content) -> some View {
        content
            .background(
                RoundedRectangle(cornerRadius: cornerRadius, style: .continuous)
                    .fill(.ultraThinMaterial)
                    .overlay(
                        RoundedRectangle(cornerRadius: cornerRadius, style: .continuous)
                            .fill(Color(red: 0.09, green: 0.09, blue: 0.14).opacity(0.75))
                    )
            )
            .overlay(
                RoundedRectangle(cornerRadius: cornerRadius, style: .continuous)
                    .stroke(
                        LinearGradient(
                            colors: [
                                (highlightColor ?? .white).opacity(highlightColor == nil ? 0.22 : 0.65),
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
    func obsidianGlass(cornerRadius: CGFloat = 20, highlight: Color? = nil) -> some View {
        modifier(ObsidianGlassCardModifier(cornerRadius: cornerRadius, highlightColor: highlight))
    }
}

struct QualityPillView: View {
    let tier: String
    let accent: Color

    var body: some View {
        let isHiRes = tier.lowercased().contains("hi-res")
        let isLossless = tier.lowercased().contains("lossless")
        let tint: Color = isHiRes ? accent : (isLossless ? Color(red: 0.0, green: 0.94, blue: 1.0) : .gray)
        Text(tier.uppercased())
            .font(.system(size: 9, weight: .bold))
            .tracking(0.5)
            .foregroundColor(tint)
            .padding(.horizontal, 6)
            .padding(.vertical, 2)
            .background(tint.opacity(0.15))
            .overlay(RoundedRectangle(cornerRadius: 6).stroke(tint.opacity(0.45), lineWidth: 0.75))
            .cornerRadius(6)
    }
}

struct TrackArtworkView: View {
    let urlString: String?
    let size: CGFloat
    var cornerRadius: CGFloat = 12
    let accent: Color

    var body: some View {
        ZStack {
            LinearGradient(
                colors: [accent.opacity(0.24), Color(red: 0.12, green: 0.12, blue: 0.18)],
                startPoint: .topLeading,
                endPoint: .bottomTrailing
            )
            Image(systemName: "music.note")
                .font(.system(size: size * 0.36, weight: .semibold))
                .foregroundColor(accent.opacity(0.8))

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
                .stroke(Color.white.opacity(0.14), lineWidth: 1)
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

    var body: some View {
        HStack(spacing: 12) {
            TrackArtworkView(urlString: track.artworkUri, size: 48, cornerRadius: 10, accent: accent)
            VStack(alignment: .leading, spacing: 3) {
                Text(track.title)
                    .font(.system(size: 15, weight: .semibold))
                    .foregroundColor(isActive ? accent : .white)
                    .lineLimit(1)
                HStack(spacing: 6) {
                    QualityPillView(tier: track.qualityTier, accent: accent)
                    Text("\(track.artist) • \(formatTimeMs(track.durationMs))")
                        .font(.system(size: 12))
                        .foregroundColor(.gray)
                        .lineLimit(1)
                }
            }
            Spacer()
            Button(action: onLike) {
                Image(systemName: track.liked ? "heart.fill" : "heart")
                    .foregroundColor(track.liked ? accent : .gray)
            }
            .buttonStyle(.plain)

            Menu {
                Button("Play Next", action: onPlayNext)
                Button("Add to Queue", action: onAddQueue)
            } label: {
                Image(systemName: "ellipsis")
                    .foregroundColor(.gray)
                    .padding(6)
            }
        }
        .padding(.horizontal, 12)
        .padding(.vertical, 8)
        .background(isActive ? accent.opacity(0.10) : Color.clear)
        .cornerRadius(14)
        .contentShape(Rectangle())
        .onTapGesture(perform: onTap)
    }
}
