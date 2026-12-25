import SwiftUI
import Foundation

// Exact 1:1 port of Desktop Electron `src/lyrics/breakDots.js` and `src/components/LyricBreakDots.jsx`
private let bdDots = 3
private let bdR0: Double = 10.0
private let bdS0: Double = 30.0
private let bdPad: Double = 22.0
private let bdWidth: Double = bdPad * 2.0 + Double(bdDots - 1) * bdS0 // 104
private let bdHeight: Double = 56.0
private let bdCy: Double = bdHeight / 2.0 + 2.0 // 30
private let bdEnterS: Double = 0.7
private let bdAnticipateS: Double = 0.75
private let bdOutroS: Double = 0.3
private let bdReleaseLeadS: Double = 0.06
private let bdMaxScale: Double = 1.75
private let bdYMin: Double = -13.0
private let bdYMax: Double = 9.0
private let bdStepS: Double = 1.0 / 120.0
private let bdJumpS: Double = 0.45
private let bdGooBlur: Double = 4.6

private func bdClamp(_ v: Double, _ lo: Double, _ hi: Double) -> Double {
    min(hi, max(lo, v))
}

private func bdSmooth(_ x: Double) -> Double {
    let c = bdClamp(x, 0.0, 1.0)
    return c * c * (3.0 - 2.0 * c)
}

private func bdWavePeriod(_ dur: Double) -> Double {
    let count = max(1.0, (dur / 2.4).rounded())
    return dur / count
}

private func bdWaveAt(_ u: Double, _ period: Double, _ i: Int) -> Double {
    let phase = ((u / period).truncatingRemainder(dividingBy: 1.0) + 1.0).truncatingRemainder(dividingBy: 1.0)
    let sigma = 0.2
    let front = phase * (1.0 + 2.0 * sigma) - sigma
    let d = (front - (Double(i) + 0.5) / Double(bdDots)) / sigma
    return exp(-d * d)
}

private final class BreakDotsSim {
    var s: [Double] = [0.78, 0.78, 0.78]
    var sv: [Double] = [0, 0, 0]
    var y: [Double] = [0, 0, 0]
    var yv: [Double] = [0, 0, 0]
    var x: [Double] = [0, 0, 0]
    var xv: [Double] = [0, 0, 0]
    var b: [Double] = [0.3, 0.3, 0.3]
    var lastT: Double? = nil
    var popped: Bool = false

    struct Frame {
        let visible: Bool
        let alpha: Double
        let glow: Double
        let cx: [Double]
        let cy: [Double]
        let r: [Double]
        let b: [Double]
    }

    func step(t: Double, start: Double, end: Double, calm: Bool) -> Frame {
        guard end > start, t >= start - 0.05, (end - t) >= -0.05 else {
            lastT = nil
            popped = false
            return Frame(visible: false, alpha: 0, glow: 0, cx: [0, 0, 0], cy: [0, 0, 0], r: [0, 0, 0], b: [0, 0, 0])
        }

        let dur = max(0.001, end - start)
        let u = t - start
        let rem = end - t
        let outro = min(bdOutroS, dur * 0.2)
        let anticipate = min(bdAnticipateS, dur * 0.25)

        let alpha = bdSmooth(u / 0.22)
        let enter = bdSmooth(u / bdEnterS)
        let fillFrom = bdEnterS * 0.5
        let fillTo = max(fillFrom + 0.2, dur - outro - anticipate * 0.6)
        let progress = bdClamp((u - fillFrom) / (fillTo - fillFrom), 0.0, 1.0)
        let energy = 0.4 + 0.6 * bdSmooth(progress)
        let grip = calm ? 0.0 : bdSmooth((outro + bdReleaseLeadS + anticipate - rem) / anticipate)
        let release = calm ? 0.0 : bdClamp(1.0 - (rem - bdReleaseLeadS) / outro, 0.0, 1.0)
        let period = bdWavePeriod(dur)

        var tgS = [Double](repeating: 0, count: bdDots)
        var tgY = [Double](repeating: 0, count: bdDots)
        var tgX = [Double](repeating: 0, count: bdDots)
        var tgB = [Double](repeating: 0, count: bdDots)

        for i in 0..<bdDots {
            let lit = bdSmooth(progress * Double(bdDots) - Double(i))
            let leaving = calm ? 0.0 : bdSmooth(bdClamp(release * 1.25 - Double(i) * 0.08, 0.0, 1.0))
            let pulse = calm ? 0.0 : bdWaveAt(u, period, i) * energy * (1.0 - grip) * enter
            let spread = (0.15 + 0.85 * enter) * (1.0 - 0.92 * grip) * (1.0 + 0.6 * leaving)
            tgS[i] = (0.78 + 0.22 * lit + 0.42 * pulse) * (1.0 + 0.3 * grip) * (1.0 - leaving)
            tgY[i] = -9.0 * pulse + 4.0 * grip - 13.0 * leaving
            tgX[i] = Double(i - 1) * bdS0 * spread
            let glowing = 0.3 + 0.7 * lit
            tgB[i] = (glowing + (1.0 - glowing) * grip) * (1.0 - leaving)
        }

        let popAt = outro * 0.9 + bdReleaseLeadS
        if let prevT = lastT, abs(t - prevT) <= bdJumpS, t >= prevT - 0.05 {
            let span = bdClamp(t - prevT, 0.0, 0.1)
            if !calm && !popped && rem <= popAt {
                popped = true
                for i in 0..<bdDots {
                    sv[i] += 5.0 + Double(i) * 1.2
                    yv[i] -= 90.0
                    xv[i] += Double(i - 1) * 60.0
                }
            }
            let steps = max(1, Int(ceil(span / bdStepS)))
            let h = span / Double(steps)
            for _ in 0..<steps {
                for i in 0..<bdDots {
                    let sl = s[max(0, i - 1)]
                    let sr = s[min(bdDots - 1, i + 1)]
                    let yl = y[max(0, i - 1)]
                    let yr = y[min(bdDots - 1, i + 1)]
                    sv[i] = bdClamp(sv[i] + (-220.0 * (s[i] - tgS[i]) - 8.9 * sv[i] + 60.0 * (sl + sr - 2.0 * s[i])) * h, -60.0, 60.0)
                    yv[i] = bdClamp(yv[i] + (-150.0 * (y[i] - tgY[i]) - 9.3 * yv[i] + 40.0 * (yl + yr - 2.0 * y[i])) * h, -400.0, 400.0)
                    xv[i] = bdClamp(xv[i] + (-130.0 * (x[i] - tgX[i]) - 13.7 * xv[i]) * h, -400.0, 400.0)
                }
                for i in 0..<bdDots {
                    s[i] = bdClamp(s[i] + sv[i] * h, -0.2, bdMaxScale + 0.4)
                    y[i] = bdClamp(y[i] + yv[i] * h, bdYMin - 6.0, bdYMax + 6.0)
                    x[i] += xv[i] * h
                }
            }
            let ease = 1.0 - exp(-span * 16.0)
            for i in 0..<bdDots {
                b[i] += (tgB[i] - b[i]) * ease
            }
            lastT = t
        } else {
            for i in 0..<bdDots {
                s[i] = tgS[i]; sv[i] = 0
                y[i] = tgY[i]; yv[i] = 0
                x[i] = tgX[i]; xv[i] = 0
                b[i] = tgB[i]
            }
            popped = rem <= popAt
            lastT = t
        }

        let glow = bdClamp(0.1 + 0.25 * progress + 0.45 * grip, 0.0, 1.0) * (1.0 - release)
        var outX = [Double](repeating: 0, count: bdDots)
        var outY = [Double](repeating: 0, count: bdDots)
        var outR = [Double](repeating: 0, count: bdDots)
        var outB = [Double](repeating: 0, count: bdDots)
        for i in 0..<bdDots {
            outX[i] = bdWidth / 2.0 + x[i]
            outY[i] = bdCy + bdClamp(y[i], bdYMin, bdYMax)
            outR[i] = bdR0 * bdClamp(s[i], 0.0, bdMaxScale)
            outB[i] = bdClamp(b[i], 0.0, 1.0)
        }
        return Frame(visible: true, alpha: alpha, glow: glow, cx: outX, cy: outY, r: outR, b: outB)
    }
}

/// 1:1 SwiftUI GPU metaball port of Desktop Electron's `LyricBreakDots`:
/// uses `Canvas` alpha-threshold + blur filters for true liquid droplet merging.
struct LyricBreakDotsView: View {
    let startMs: Int64
    let endMs: Int64
    let positionMs: Double
    var dotDiameter: CGFloat = 14
    var centered: Bool = false
    var calm: Bool = false
    var tint: Color = .white

    @State private var sim = BreakDotsSim()

    var body: some View {
        let scale = dotDiameter / CGFloat(bdR0 * 2.0)
        let widthPt = scale * CGFloat(bdWidth)
        let heightPt = scale * CGFloat(bdHeight)
        let trimPt: CGFloat = centered ? 0 : -(scale * CGFloat(bdPad - bdR0))
        let frame = sim.step(
            t: positionMs / 1000.0,
            start: Double(startMs) / 1000.0,
            end: Double(endMs) / 1000.0,
            calm: calm
        )

        Canvas { context, size in
            guard frame.visible, frame.alpha > 0.002 else { return }
            let sx = size.width / CGFloat(bdWidth)
            let sy = size.height / CGFloat(bdHeight)

            // Liquid metaball goo layer (exact 10/22 = 0.4545 alpha threshold + 4.6*scale Gaussian blur)
            context.drawLayer { layer in
                layer.opacity = frame.alpha
                layer.addFilter(.alphaThreshold(min: 0.4545, color: tint))
                layer.addFilter(.blur(radius: CGFloat(bdGooBlur) * sx))
                for i in 0..<bdDots {
                    let r = CGFloat(frame.r[i]) * sx
                    guard r > 0.15 else { continue }
                    let rect = CGRect(
                        x: CGFloat(frame.cx[i]) * sx - r,
                        y: CGFloat(frame.cy[i]) * sy - r,
                        width: r * 2,
                        height: r * 2
                    )
                    let bright = max(0.30, min(1.0, frame.b[i]))
                    layer.fill(Path(ellipseIn: rect), with: .color(tint.opacity(0.55 + 0.45 * bright)))
                }
            }
        }
        .frame(width: widthPt, height: heightPt)
        .shadow(
            color: frame.glow > 0.02 ? tint.opacity(0.50 * frame.glow) : .clear,
            radius: frame.glow > 0.02 ? CGFloat(4.0 + 14.0 * frame.glow) : 0
        )
        .offset(x: trimPt)
        .opacity(frame.visible ? max(0.35, min(1.0, frame.b.max() ?? 0.35)) : 0)
    }
}
