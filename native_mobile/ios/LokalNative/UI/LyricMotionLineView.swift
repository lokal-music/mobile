import SwiftUI

/// Extrapolates playback position smoothly at native ProMotion display refresh rate (120Hz)
/// up to 600ms ahead of the last engine snapshot.
func extrapolatedPositionMs(
    baseMs: Int64,
    anchorDate: Date,
    isPlaying: Bool,
    speed: Float,
    now: Date
) -> Double {
    guard isPlaying else { return Double(baseMs) }
    let elapsedMs = max(0.0, min(600.0, now.timeIntervalSince(anchorDate) * 1000.0))
    return Double(baseMs) + elapsedMs * Double(speed)
}

private func lyricSmoothStep(_ x: Double) -> Double {
    let v = max(0.0, min(1.0, x))
    return v * v * (3.0 - 2.0 * v)
}

private struct LyricMotionPiece: Identifiable {
    let id: Int
    let text: String
    let word: LyricsWord?
    let letterIndex: Int
    let letterCount: Int
    let trailingSpace: Bool
}

private func containsJoinedScript(_ s: String) -> Bool {
    for scalar in s.unicodeScalars {
        let v = scalar.value
        if (v >= 0x0590 && v <= 0x0DFF) ||
            (v >= 0x0E00 && v <= 0x0E7F) ||
            (v >= 0x3040 && v <= 0x30FF) ||
            (v >= 0x3400 && v <= 0x9FFF) ||
            (v >= 0xAC00 && v <= 0xD7AF) {
            return true
        }
    }
    return false
}

private func shouldGrowWordLetters(text: String, heldSec: Double) -> Bool {
    let n = text.count
    if n < 1 || n > 9 { return false }
    if text.contains("-") || containsJoinedScript(text) { return false }
    if n == 1 { return heldSec >= 0.75 }
    if n <= 3 { return heldSec >= 0.85 + Double(n - 2) * 0.12 }
    if n <= 5 { return heldSec >= 0.75 }
    return heldSec >= max(0.75, Double(n) * 0.14)
}

private func buildMotionPieces(line: LyricsLine, timing: Bool) -> [LyricMotionPiece] {
    guard timing, !line.words.isEmpty else {
        return [LyricMotionPiece(id: 0, text: line.text, word: nil, letterIndex: 0, letterCount: 0, trailingSpace: false)]
    }
    var out: [LyricMotionPiece] = []
    var nextId = 0
    for (idx, word) in line.words.enumerated() {
        let trimmed = word.text.trimmingCharacters(in: .whitespacesAndNewlines)
        if trimmed.isEmpty { continue }
        let endMs = word.endMs ?? line.endMs ?? (word.startMs + 350)
        let heldSec = Double(max(0, endMs - word.startMs)) / 1000.0
        let needsSpace = idx < line.words.count - 1 && !word.text.hasSuffix(" ")
        if shouldGrowWordLetters(text: trimmed, heldSec: heldSec) {
            let chars = Array(trimmed)
            for (ci, ch) in chars.enumerated() {
                out.append(
                    LyricMotionPiece(
                        id: nextId,
                        text: String(ch),
                        word: word,
                        letterIndex: ci,
                        letterCount: chars.count,
                        trailingSpace: needsSpace && ci == chars.count - 1
                    )
                )
                nextId += 1
            }
        } else {
            out.append(
                LyricMotionPiece(
                    id: nextId,
                    text: trimmed,
                    word: word,
                    letterIndex: 0,
                    letterCount: 0,
                    trailingSpace: needsSpace
                )
            )
            nextId += 1
        }
    }
    if out.isEmpty {
        return [LyricMotionPiece(id: 0, text: line.text, word: nil, letterIndex: 0, letterCount: 0, trailingSpace: false)]
    }
    return out
}

/// iOS 16+ wrapping flow layout for word/character lyric pieces.
struct LyricFlowLayout: Layout {
    var lineSpacing: CGFloat = 4
    var alignment: HorizontalAlignment = .leading

    func sizeThatFits(proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) -> CGSize {
        let maxWidth = proposal.width ?? .infinity
        let rows = computeRows(maxWidth: maxWidth, subviews: subviews)
        let totalHeight = rows.reduce(CGFloat(0)) { $0 + $1.height } + max(0, CGFloat(rows.count - 1)) * lineSpacing
        let maxRowWidth = rows.map(\.width).max() ?? 0
        return CGSize(width: proposal.width ?? maxRowWidth, height: totalHeight)
    }

    func placeSubviews(in bounds: CGRect, proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) {
        let rows = computeRows(maxWidth: bounds.width, subviews: subviews)
        var y = bounds.minY
        for row in rows {
            var x: CGFloat
            if alignment == .center {
                x = bounds.minX + (bounds.width - row.width) / 2.0
            } else if alignment == .trailing {
                x = bounds.maxX - row.width
            } else {
                x = bounds.minX
            }
            for item in row.items {
                subviews[item.index].place(
                    at: CGPoint(x: x, y: y + (row.height - item.size.height) / 2.0),
                    proposal: ProposedViewSize(item.size)
                )
                x += item.size.width
            }
            y += row.height + lineSpacing
        }
    }

    private struct RowItem {
        let index: Int
        let size: CGSize
    }

    private struct Row {
        var items: [RowItem] = []
        var width: CGFloat = 0
        var height: CGFloat = 0
    }

    private func computeRows(maxWidth: CGFloat, subviews: Subviews) -> [Row] {
        var rows: [Row] = []
        var current = Row()
        for (idx, view) in subviews.enumerated() {
            let size = view.sizeThatFits(.unspecified)
            if !current.items.isEmpty && current.width + size.width > maxWidth {
                rows.append(current)
                current = Row()
            }
            current.items.append(RowItem(index: idx, size: size))
            current.width += size.width
            current.height = max(current.height, size.height)
        }
        if !current.items.isEmpty {
            rows.append(current)
        }
        return rows
    }
}

/// 1:1 port of Flutter's `LyricMotionLine` for iOS 16+ ProMotion (120Hz):
/// - Feathered horizontal wipe mask across each active word/character
/// - Smoothstep vertical lift while sung
/// - Per-character staggered wave swell on held short words
struct LyricMotionLineView: View {
    let line: LyricsLine
    let positionMs: Double
    let fontSize: CGFloat
    let fontWeight: Font.Weight
    let sungColor: Color
    let unsungColor: Color
    let alignment: HorizontalAlignment
    let timing: Bool
    let reduceMotion: Bool

    init(
        line: LyricsLine,
        positionMs: Double,
        fontSize: CGFloat = 31,
        fontWeight: Font.Weight = .heavy,
        sungColor: Color = .white,
        unsungColor: Color = Color.white.opacity(0.42),
        alignment: HorizontalAlignment = .leading,
        timing: Bool = true,
        reduceMotion: Bool = false
    ) {
        self.line = line
        self.positionMs = positionMs
        self.fontSize = fontSize
        self.fontWeight = fontWeight
        self.sungColor = sungColor
        self.unsungColor = unsungColor
        self.alignment = alignment
        self.timing = timing
        self.reduceMotion = reduceMotion
    }

    var body: some View {
        let pieces = buildMotionPieces(line: line, timing: timing)
        let hasTimedWords = pieces.contains { $0.word != nil }

        if !hasTimedWords {
            Text(line.text)
                .font(.system(size: fontSize, weight: fontWeight))
                .foregroundColor(sungColor)
                .multilineTextAlignment(alignment == .center ? .center : .leading)
        } else {
            LyricFlowLayout(lineSpacing: 4, alignment: alignment) {
                ForEach(pieces) { piece in
                    pieceView(piece: piece)
                }
            }
            .padding(.vertical, 4)
        }
    }

    @ViewBuilder
    private func pieceView(piece: LyricMotionPiece) -> some View {
        let displayText = piece.trailingSpace ? "\(piece.text) " : piece.text
        if let word = piece.word {
            let endMs = word.endMs ?? line.endMs ?? (word.startMs + 350)
            let span = max(1.0, Double(endMs - word.startMs))
            let elapsed = positionMs - Double(word.startMs)
            let baseP = max(0.0, min(1.0, elapsed / span))
            let p: Double = piece.letterCount > 0
                ? max(0.0, min(1.0, baseP * Double(piece.letterCount) - Double(piece.letterIndex)))
                : baseP

            let baseLift: Double = reduceMotion ? 0.0 :
                0.08 * lyricSmoothStep(min(elapsed / 520.0, 1.0 - (elapsed - span) / 620.0))

            let wave: (scale: CGFloat, extraLift: Double) = {
                if piece.letterCount <= 0 || reduceMotion { return (1.0, 0.0) }
                let phase = max(0.0, min(1.0, (elapsed - Double(piece.letterIndex) * span * 0.08) / (span * 1.45)))
                let k: Double
                if phase < 0.24 {
                    k = lyricSmoothStep(phase / 0.24)
                } else if phase < 0.32 {
                    k = 1.0
                } else if phase < 0.78 {
                    k = 1.0 - lyricSmoothStep((phase - 0.32) / 0.46)
                } else {
                    k = 0.0
                }
                let earnedBase = max(0.0, min(1.0, (span / 1000.0 - 0.28) / 2.2))
                let earned = pow(earnedBase, 1.7)
                let swell = 0.055 + earned * 0.095
                return (CGFloat(1.0 + swell * k), swell * k * 1.05)
            }()

            let totalLift = baseLift + wave.extraLift

            ZStack(alignment: .leading) {
                Text(displayText)
                    .font(.system(size: fontSize, weight: fontWeight))
                    .foregroundColor(unsungColor)

                if p >= 1.0 {
                    Text(displayText)
                        .font(.system(size: fontSize, weight: fontWeight))
                        .foregroundColor(sungColor)
                } else if p > 0.0 {
                    Text(displayText)
                        .font(.system(size: fontSize, weight: fontWeight))
                        .foregroundColor(sungColor)
                        .mask(
                            GeometryReader { geo in
                                let feather = min(0.45, Double(fontSize) * 0.6 / max(1.0, Double(geo.size.width)))
                                let edge = p * (1.0 + feather * 2.0) - feather
                                let s0 = max(0.0, min(1.0, edge - feather))
                                let s1 = max(s0 + 0.001, min(1.0, edge + feather))
                                LinearGradient(
                                    stops: [
                                        .init(color: .white, location: CGFloat(s0)),
                                        .init(color: .clear, location: CGFloat(s1))
                                    ],
                                    startPoint: .leading,
                                    endPoint: .trailing
                                )
                            }
                        )
                }
            }
            .scaleEffect(wave.scale, anchor: .center)
            .offset(y: -fontSize * CGFloat(totalLift))
        } else {
            Text(displayText)
                .font(.system(size: fontSize, weight: fontWeight))
                .foregroundColor(unsungColor)
        }
    }
}
