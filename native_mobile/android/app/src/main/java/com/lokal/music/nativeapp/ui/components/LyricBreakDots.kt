package com.lokal.music.nativeapp.ui.components

import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.RenderEffect
import android.graphics.Shader
import android.os.Build
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.round

// Exact 1:1 constants from Desktop Electron `src/lyrics/breakDots.js` and `src/components/LyricBreakDots.jsx`
private const val BD_DOTS = 3
private const val BD_R0 = 10f
private const val BD_S0 = 30f
private const val BD_PAD = 22f
private const val BD_WIDTH = BD_PAD * 2f + (BD_DOTS - 1) * BD_S0 // 104f
private const val BD_HEIGHT = 56f
private const val BD_CY = BD_HEIGHT / 2f + 2f // 30f
private const val BD_ENTER_S = 0.7f
private const val BD_ANTICIPATE_S = 0.75f
private const val BD_OUTRO_S = 0.3f
private const val BD_RELEASE_LEAD_S = 0.06f
private const val BD_MAX_SCALE = 1.75f
private const val BD_Y_MIN = -13f
private const val BD_Y_MAX = 9f
private const val BD_STEP_S = 1f / 120f
private const val BD_JUMP_S = 0.45f
private const val BD_GOO_BLUR = 4.6f
private const val BD_FIELD_R = 26f

private fun bdClamp(v: Float, lo: Float, hi: Float): Float = min(hi, max(lo, v))

private fun bdSmooth(x: Float): Float {
    val c = bdClamp(x, 0f, 1f)
    return c * c * (3f - 2f * c)
}

private fun bdWavePeriod(dur: Float): Float {
    val count = max(1f, round(dur / 2.4f))
    return dur / count
}

private fun bdWaveAt(u: Float, period: Float, i: Int): Float {
    val phase = (((u / period) % 1f) + 1f) % 1f
    val sigma = 0.2f
    val front = phase * (1f + 2f * sigma) - sigma
    val d = (front - (i + 0.5f) / BD_DOTS) / sigma
    return exp(-d * d)
}

private class BreakDotsTarget {
    val s = FloatArray(BD_DOTS)
    val y = FloatArray(BD_DOTS)
    val x = FloatArray(BD_DOTS)
    val b = FloatArray(BD_DOTS)
    var alpha = 0f
    var progress = 0f
    var grip = 0f
    var release = 0f
    var outro = 0f
}

private class BreakDotsSim {
    val s = FloatArray(BD_DOTS) { 0.78f }
    val sv = FloatArray(BD_DOTS)
    val y = FloatArray(BD_DOTS)
    val yv = FloatArray(BD_DOTS)
    val x = FloatArray(BD_DOTS)
    val xv = FloatArray(BD_DOTS)
    val b = FloatArray(BD_DOTS) { 0.3f }
    var lastT: Float = Float.NaN
    var popped: Boolean = false
    val tg = BreakDotsTarget()

    var visible: Boolean = false
    var alpha: Float = 0f
    var glow: Float = 0f
    val outX = FloatArray(BD_DOTS)
    val outY = FloatArray(BD_DOTS)
    val outR = FloatArray(BD_DOTS)
    val outB = FloatArray(BD_DOTS)

    private fun computeTargets(t: Float, start: Float, end: Float, calm: Boolean) {
        val dur = max(0.001f, end - start)
        val u = t - start
        val rem = end - t
        val outro = min(BD_OUTRO_S, dur * 0.2f)
        val anticipate = min(BD_ANTICIPATE_S, dur * 0.25f)

        val alpha = bdSmooth(u / 0.22f)
        val enter = bdSmooth(u / BD_ENTER_S)
        val fillFrom = BD_ENTER_S * 0.5f
        val fillTo = max(fillFrom + 0.2f, dur - outro - anticipate * 0.6f)
        val progress = bdClamp((u - fillFrom) / (fillTo - fillFrom), 0f, 1f)
        val energy = 0.4f + 0.6f * bdSmooth(progress)
        val grip = if (calm) 0f else bdSmooth((outro + BD_RELEASE_LEAD_S + anticipate - rem) / anticipate)
        val release = if (calm) 0f else bdClamp(1f - (rem - BD_RELEASE_LEAD_S) / outro, 0f, 1f)
        val period = bdWavePeriod(dur)

        tg.alpha = alpha
        tg.progress = progress
        tg.grip = grip
        tg.release = release
        tg.outro = outro

        for (i in 0 until BD_DOTS) {
            val lit = bdSmooth(progress * BD_DOTS - i)
            val leaving = if (calm) 0f else bdSmooth(bdClamp(release * 1.25f - i * 0.08f, 0f, 1f))
            val pulse = if (calm) 0f else bdWaveAt(u, period, i) * energy * (1f - grip) * enter
            val spread = (0.15f + 0.85f * enter) * (1f - 0.92f * grip) * (1f + 0.6f * leaving)
            tg.s[i] = (0.78f + 0.22f * lit + 0.42f * pulse) * (1f + 0.3f * grip) * (1f - leaving)
            tg.y[i] = -9f * pulse + 4f * grip - 13f * leaving
            tg.x[i] = (i - 1) * BD_S0 * spread
            val glowing = 0.3f + 0.7f * lit
            tg.b[i] = (glowing + (1f - glowing) * grip) * (1f - leaving)
        }
    }

    fun step(t: Float, start: Float, end: Float, calm: Boolean) {
        if (!(end > start) || t < start - 0.05f || (end - t) < -0.05f) {
            visible = false
            alpha = 0f
            glow = 0f
            lastT = Float.NaN
            popped = false
            return
        }
        computeTargets(t, start, end, calm)
        val rem = end - t
        val popAt = tg.outro * 0.9f + BD_RELEASE_LEAD_S

        if (lastT.isNaN() || abs(t - lastT) > BD_JUMP_S || t < lastT - 0.05f) {
            for (i in 0 until BD_DOTS) {
                s[i] = tg.s[i]; sv[i] = 0f
                y[i] = tg.y[i]; yv[i] = 0f
                x[i] = tg.x[i]; xv[i] = 0f
                b[i] = tg.b[i]
            }
            popped = rem <= popAt
            lastT = t
        } else {
            val span = bdClamp(t - lastT, 0f, 0.1f)
            if (!calm && !popped && rem <= popAt) {
                popped = true
                for (i in 0 until BD_DOTS) {
                    sv[i] += 5f + i * 1.2f
                    yv[i] -= 90f
                    xv[i] += (i - 1) * 60f
                }
            }
            val steps = max(1, ceil(span / BD_STEP_S).toInt())
            val h = span / steps
            for (stepIdx in 0 until steps) {
                for (i in 0 until BD_DOTS) {
                    val sl = s[max(0, i - 1)]
                    val sr = s[min(BD_DOTS - 1, i + 1)]
                    val yl = y[max(0, i - 1)]
                    val yr = y[min(BD_DOTS - 1, i + 1)]
                    sv[i] = bdClamp(sv[i] + (-220f * (s[i] - tg.s[i]) - 8.9f * sv[i] + 60f * (sl + sr - 2f * s[i])) * h, -60f, 60f)
                    yv[i] = bdClamp(yv[i] + (-150f * (y[i] - tg.y[i]) - 9.3f * yv[i] + 40f * (yl + yr - 2f * y[i])) * h, -400f, 400f)
                    xv[i] = bdClamp(xv[i] + (-130f * (x[i] - tg.x[i]) - 13.7f * xv[i]) * h, -400f, 400f)
                }
                for (i in 0 until BD_DOTS) {
                    s[i] = bdClamp(s[i] + sv[i] * h, -0.2f, BD_MAX_SCALE + 0.4f)
                    y[i] = bdClamp(y[i] + yv[i] * h, BD_Y_MIN - 6f, BD_Y_MAX + 6f)
                    x[i] += xv[i] * h
                }
            }
            val ease = 1f - exp(-span * 16f)
            for (i in 0 until BD_DOTS) {
                b[i] += (tg.b[i] - b[i]) * ease
            }
            lastT = t
        }

        visible = true
        alpha = tg.alpha
        glow = bdClamp(0.1f + 0.25f * tg.progress + 0.45f * tg.grip, 0f, 1f) * (1f - tg.release)
        for (i in 0 until BD_DOTS) {
            outX[i] = BD_WIDTH / 2f + x[i]
            outY[i] = BD_CY + bdClamp(y[i], BD_Y_MIN, BD_Y_MAX)
            outR[i] = BD_R0 * bdClamp(s[i], 0f, BD_MAX_SCALE)
            outB[i] = bdClamp(b[i], 0f, 1f)
        }
    }
}

/**
 * 1:1 port of Desktop Electron's `LyricBreakDots` (`breakDots.js` + `LyricBreakDots.jsx`):
 * 3 coupled-spring liquid metaball droplets with progressive left-to-right fill,
 * 2.4s traveling Gaussian wave, anticipation drip merge, pop impulse, and staggered evaporation.
 */
@Composable
fun LyricBreakDots(
    startMs: Long,
    endMs: Long,
    positionMs: Long,
    dotDiameter: Dp = 14.dp,
    centered: Boolean = false,
    calm: Boolean = false,
    tint: Color = Color.White,
    modifier: Modifier = Modifier
) {
    val sim = remember(startMs, endMs) { BreakDotsSim() }
    val scale = dotDiameter / (BD_R0 * 2f)
    val widthDp = scale * BD_WIDTH
    val heightDp = scale * BD_HEIGHT
    val trimDp = if (centered) 0.dp else -(scale * (BD_PAD - BD_R0))

    val density = LocalDensity.current
    val blurPx = with(density) { (scale * BD_GOO_BLUR).toPx() }.coerceAtLeast(1f)

    // API 31+ hardware GPU metaball goo filter: GaussianBlur(4.6 * scale) -> alpha ColorMatrix(22, -10*255)
    val metaballEffect = remember(blurPx) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val blur = RenderEffect.createBlurEffect(blurPx, blurPx, Shader.TileMode.DECAL)
            val matrix = ColorMatrix(
                floatArrayOf(
                    1f, 0f, 0f, 0f, 0f,
                    0f, 1f, 0f, 0f, 0f,
                    0f, 0f, 1f, 0f, 0f,
                    0f, 0f, 0f, 22f, -10f * 255f
                )
            )
            val threshold = RenderEffect.createColorFilterEffect(ColorMatrixColorFilter(matrix), blur)
            threshold.asComposeRenderEffect()
        } else null
    }

    sim.step(
        t = positionMs / 1000f,
        start = startMs / 1000f,
        end = endMs / 1000f,
        calm = calm
    )

    Box(
        modifier = modifier
            .offset(x = trimDp)
            .width(widthDp)
            .height(heightDp)
    ) {
        if (sim.visible && sim.alpha > 0.002f) {
            // Soft outer halo glow matching `drop-shadow(0 0 (0.25 + 0.9*glow)rem rgba(255,255,255, 0.5*glow))`
            if (sim.glow > 0.02f) {
                Canvas(
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer { alpha = sim.alpha }
                ) {
                    val sx = size.width / BD_WIDTH
                    val sy = size.height / BD_HEIGHT
                    for (i in 0 until BD_DOTS) {
                        val r = sim.outR[i] * sx
                        if (r <= 0.2f) continue
                        val cx = sim.outX[i] * sx
                        val cy = sim.outY[i] * sy
                        val glowR = (BD_FIELD_R * 0.95f + 10f * sim.glow) * sx
                        drawCircle(
                            brush = Brush.radialGradient(
                                0.0f to tint.copy(alpha = (0.34f * sim.glow * sim.outB[i]).coerceIn(0f, 0.45f)),
                                1.0f to Color.Transparent,
                                center = Offset(cx, cy),
                                radius = glowR
                            ),
                            radius = glowR,
                            center = Offset(cx, cy)
                        )
                    }
                }
            }

            // Liquid metaball droplets layer
            Canvas(
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        alpha = sim.alpha
                        if (metaballEffect != null) {
                            renderEffect = metaballEffect
                        }
                    }
            ) {
                val sx = size.width / BD_WIDTH
                val sy = size.height / BD_HEIGHT
                for (i in 0 until BD_DOTS) {
                    val r = sim.outR[i] * sx
                    if (r <= 0.15f) continue
                    val cx = sim.outX[i] * sx
                    val cy = sim.outY[i] * sy
                    // Under alpha-threshold goo filter, keep core alpha high so droplets bridge cleanly,
                    // then modulate visual brightness via tint luminance so unlit dots stay subtle (0.30 -> 1.00).
                    val brightness = sim.outB[i].coerceIn(0f, 1f)
                    val dotColor = if (metaballEffect != null) {
                        Color(
                            red = tint.red * (0.42f + 0.58f * brightness),
                            green = tint.green * (0.42f + 0.58f * brightness),
                            blue = tint.blue * (0.42f + 0.58f * brightness),
                            alpha = (0.55f + 0.45f * brightness).coerceIn(0f, 1f)
                        )
                    } else {
                        tint.copy(alpha = brightness)
                    }
                    drawCircle(
                        color = dotColor,
                        radius = r,
                        center = Offset(cx, cy)
                    )
                }
            }
        }
    }
}
