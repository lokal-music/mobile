package com.lokal.music.nativeapp.ui.components

import android.os.SystemClock
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import com.lokal.music.nativeapp.model.LyricsLine
import com.lokal.music.nativeapp.model.LyricsWord
import kotlinx.coroutines.isActive
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

private val JOINED_SCRIPT_REGEX = Regex(
    "[\\u0590-\\u0DFF\\u0E00-\\u0E7F\\u3040-\\u30FF\\u3400-\\u9FFF\\uAC00-\\uD7AF]"
)

private data class LyricRun(
    val startOffset: Int,
    val endOffset: Int,
    val word: LyricsWord?,
    val letterIndex: Int = 0,
    val letterCount: Int = 0
)

private fun smoothStep(x: Float): Float {
    val v = x.coerceIn(0f, 1f)
    return v * v * (3f - 2f * v)
}

/**
 * Uncapped native display VSync clock (120Hz / 144Hz / 90Hz / 60Hz) — zero artificial 60fps cap.
 * Extrapolates smoothly from the last player position snapshot up to 600ms ahead.
 */
@Composable
fun rememberVsyncPositionMsState(
    positionMs: Long,
    anchorUptimeMs: Long,
    isPlaying: Boolean,
    playbackSpeed: Float,
    enabled: Boolean
): androidx.compose.runtime.State<Long> {
    val vsyncPos = remember { mutableLongStateOf(positionMs) }
    LaunchedEffect(positionMs, anchorUptimeMs, isPlaying, playbackSpeed, enabled) {
        if (!isPlaying || !enabled || anchorUptimeMs <= 0L) {
            vsyncPos.longValue = positionMs
            return@LaunchedEffect
        }
        while (isActive) {
            withFrameNanos {
                val elapsed = (SystemClock.uptimeMillis() - anchorUptimeMs).coerceIn(0L, 600L)
                vsyncPos.longValue = positionMs + (elapsed * playbackSpeed).toLong()
            }
        }
    }
    return vsyncPos
}

@Composable
fun rememberVsyncPositionMs(
    positionMs: Long,
    anchorUptimeMs: Long,
    isPlaying: Boolean,
    playbackSpeed: Float,
    enabled: Boolean
): Long = rememberVsyncPositionMsState(positionMs, anchorUptimeMs, isPlaying, playbackSpeed, enabled).value

/**
 * 1:1 port of Flutter's `LyricMotionLine` (`lib/features/player/widgets/lyric_motion_line.dart`)
 * rendered directly in Compose `Canvas` at full native display refresh rate:
 * - Single shaped paragraph measurement for both lit & dim passes (never shifts wrapping)
 * - Feathered `BlendMode.DstIn` horizontal gradient sweep across each word
 * - Smoothstep vertical glyph lift while active
 * - Per-character staggered wave swell on held short words matching Flutter's exact thresholds
 */
@Composable
fun LyricMotionLine(
    line: LyricsLine,
    positionMsProvider: () -> Long,
    style: TextStyle,
    sungColor: Color = Color.White,
    unsungColor: Color = Color(0x6BFFFFFF),
    textAlign: TextAlign = TextAlign.Start,
    timing: Boolean = true,
    lightweight: Boolean = false,
    modifier: Modifier = Modifier
) {
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val fontSizePx = with(density) { style.fontSize.toPx() }.coerceAtLeast(12f)
    val headroomPx = with(density) { 4.dp.toPx() }
    val layerPaint = remember { Paint() }

    val runs = remember(line.text, line.words, timing) {
        buildRuns(line, timing)
    }

    BoxWithConstraints(modifier = modifier.fillMaxWidth()) {
        val maxWidthPx = with(density) { maxWidth.toPx() }.toInt().coerceAtLeast(1)
        val litLayout = remember(line.text, style, sungColor, textAlign, maxWidthPx) {
            measurer.measure(
                text = AnnotatedString(line.text),
                style = style.copy(color = sungColor, textAlign = textAlign),
                constraints = Constraints(minWidth = maxWidthPx, maxWidth = maxWidthPx)
            )
        }
        val dimLayout = remember(line.text, style, unsungColor, textAlign, maxWidthPx) {
            measurer.measure(
                text = AnnotatedString(line.text),
                style = style.copy(color = unsungColor, textAlign = textAlign),
                constraints = Constraints(minWidth = maxWidthPx, maxWidth = maxWidthPx)
            )
        }

        val totalHeightDp = with(density) { ceil(litLayout.size.height.toFloat()).toDp() } + 8.dp
        val hasTimedWords = remember(runs) { runs.any { it.word != null } }
        val cachedRunRects = remember(litLayout, runs) {
            runs.map { run -> computeLineSegmentRects(litLayout, run.startOffset, run.endOffset) }
        }

        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(totalHeightDp)
        ) {
            val baseOffset = Offset(0f, headroomPx)
            if (!hasTimedWords) {
                drawText(litLayout, topLeft = baseOffset)
                return@Canvas
            }

            val currentPosMs = positionMsProvider()
            withTransform({
                translate(left = 0f, top = headroomPx)
            }) {
                runs.forEachIndexed { runIdx, run ->
                    val word = run.word
                    val span = if (word == null) {
                        1f
                    } else {
                        val endMs = word.endMs ?: line.endMs ?: (word.startMs + 350L)
                        max(1L, endMs - word.startMs).toFloat()
                    }
                    val elapsed = if (word == null) -1f else (currentPosMs - word.startMs).toFloat()
                    var p = (elapsed / span).coerceIn(0f, 1f)
                    var lift = if (word == null || lightweight) {
                        0f
                    } else {
                        0.08f * smoothStep(min(elapsed / 520f, 1f - (elapsed - span) / 620f))
                    }
                    var scale = 1f
                    if (run.letterCount > 0 && word != null) {
                        p = (p * run.letterCount - run.letterIndex).coerceIn(0f, 1f)
                        if (!lightweight) {
                            val phase = ((elapsed - run.letterIndex * span * 0.08f) / (span * 1.45f)).coerceIn(0f, 1f)
                            val k = when {
                                phase < 0.24f -> smoothStep(phase / 0.24f)
                                phase < 0.32f -> 1f
                                phase < 0.78f -> 1f - smoothStep((phase - 0.32f) / 0.46f)
                                else -> 0f
                            }
                            val earned = ((span / 1000f - 0.28f) / 2.2f).coerceIn(0f, 1f).pow(1.7f)
                            val swell = 0.055f + earned * 0.095f
                            scale += swell * k
                            lift += swell * k * 1.05f
                        }
                    }

                    val rects = cachedRunRects[runIdx]
                    for (rect in rects) {
                        val padded = rect.inflate(0.5f)
                        withTransform({
                            translate(left = 0f, top = -fontSizePx * lift)
                            if (scale != 1f) {
                                scale(scaleX = scale, scaleY = scale, pivot = padded.center)
                            }
                        }) {
                            clipRect(padded.left, padded.top, padded.right, padded.bottom) {
                                drawText(dimLayout, topLeft = Offset.Zero)
                                if (word != null && p > 0f) {
                                    if (p >= 1f) {
                                        drawText(litLayout, topLeft = Offset.Zero)
                                    } else if (lightweight) {
                                        val sweepRight = padded.left + padded.width * p
                                        clipRect(padded.left, padded.top, sweepRight, padded.bottom) {
                                            drawText(litLayout, topLeft = Offset.Zero)
                                        }
                                    } else {
                                        val feather = min(0.45f, fontSizePx * 0.6f / max(1f, padded.width))
                                        val edge = p * (1f + feather * 2f) - feather
                                        val stopStart = (edge - feather).coerceIn(0f, 1f)
                                        val stopEnd = (edge + feather).coerceIn(0f, 1f)
                                        val maskBrush = Brush.horizontalGradient(
                                            colorStops = arrayOf(
                                                stopStart to Color.White,
                                                max(stopStart + 0.001f, stopEnd) to Color.Transparent
                                            ),
                                            startX = padded.left,
                                            endX = padded.right
                                        )
                                        drawIntoCanvas { canvas ->
                                            canvas.saveLayer(padded, layerPaint)
                                            drawText(litLayout, topLeft = Offset.Zero)
                                            drawRect(
                                                brush = maskBrush,
                                                topLeft = Offset(padded.left, padded.top),
                                                size = padded.size,
                                                blendMode = BlendMode.DstIn
                                            )
                                            canvas.restore()
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun buildRuns(line: LyricsLine, timing: Boolean): List<LyricRun> {
    val full = line.text
    if (!timing || line.words.isEmpty() || full.isEmpty()) {
        return listOf(LyricRun(0, full.length, null))
    }
    val out = mutableListOf<LyricRun>()
    var cursor = 0
    for (wIdx in line.words.indices) {
        val word = line.words[wIdx]
        val normalized = word.text.replace(Regex("\\s+"), " ").trim()
        if (normalized.isEmpty()) continue
        val start = full.indexOf(normalized, cursor)
        if (start < 0) continue
        if (start > cursor) {
            out.add(LyricRun(cursor, start, null))
        }
        val end = start + normalized.length
        val endMs = word.endMs ?: line.endMs ?: (word.startMs + 350L)
        val heldSec = max(0L, endMs - word.startMs) / 1000f
        val n = normalized.length
        val grow = n in 1..9 &&
            !normalized.contains('-') &&
            !JOINED_SCRIPT_REGEX.containsMatchIn(normalized) &&
            when {
                n == 1 -> heldSec >= 0.75f
                n <= 3 -> heldSec >= 0.85f + (n - 2) * 0.12f
                n <= 5 -> heldSec >= 0.75f
                else -> heldSec >= max(0.75f, n * 0.14f)
            }
        if (grow) {
            for (i in 0 until n) {
                out.add(LyricRun(start + i, start + i + 1, word, letterIndex = i, letterCount = n))
            }
        } else {
            out.add(LyricRun(start, end, word))
        }
        cursor = end
    }
    if (cursor < full.length) {
        out.add(LyricRun(cursor, full.length, null))
    }
    return out
}

private fun computeLineSegmentRects(
    layout: androidx.compose.ui.text.TextLayoutResult,
    startOffset: Int,
    endOffset: Int
): List<Rect> {
    val maxIdx = layout.layoutInput.text.length
    val safeStart = startOffset.coerceIn(0, maxIdx)
    val safeEnd = endOffset.coerceIn(safeStart, maxIdx)
    if (safeStart >= safeEnd) return emptyList()

    val byLine = linkedMapOf<Int, Rect>()
    for (idx in safeStart until safeEnd) {
        val lineIdx = layout.getLineForOffset(idx)
        val box = layout.getBoundingBox(idx)
        val prev = byLine[lineIdx]
        byLine[lineIdx] = if (prev == null) {
            box
        } else {
            Rect(
                left = min(prev.left, box.left),
                top = min(prev.top, box.top),
                right = max(prev.right, box.right),
                bottom = max(prev.bottom, box.bottom)
            )
        }
    }
    return byLine.values.toList()
}
