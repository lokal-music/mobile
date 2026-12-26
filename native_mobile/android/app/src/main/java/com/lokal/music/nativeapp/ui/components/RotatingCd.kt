package com.lokal.music.nativeapp.ui.components

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import com.lokal.music.nativeapp.ui.theme.LocalReducedMotion

private const val CD_PERIOD_SECONDS = 11f

/**
 * Authentic Lokal Desktop Rotating CD (1:1 port of AI Studio `FullPlayerModal.tsx` optical disc):
 * - Glossy polycarbonate optical disc with silkscreened cover art
 * - Continuous 11s rotation pausing cleanly when paused (preserves angle)
 * - Iridescent rainbow conic SweepGradient sheen with BlendMode.Screen
 * - Fine concentric optical data rings, 31% brushed metallic clamp ring, clear collar, spindle hole
 */
@Composable
fun RotatingCd(
    spinning: Boolean,
    holeColor: Color,
    shadowColor: Color,
    resetRotation: Boolean = false,
    modifier: Modifier = Modifier,
    artwork: @Composable BoxScope.() -> Unit
) {
    val reducedMotion = LocalReducedMotion.current
    var angle by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(resetRotation) {
        if (resetRotation) angle = 0f
    }
    LaunchedEffect(spinning, reducedMotion, resetRotation) {
        if (!spinning || reducedMotion || resetRotation) return@LaunchedEffect
        var last = withFrameNanos { it }
        while (true) {
            val now = withFrameNanos { it }
            val dt = (now - last) / 1_000_000_000f
            last = now
            angle = (angle + dt * 360f / CD_PERIOD_SECONDS) % 360f
        }
    }

    Box(
        modifier = modifier
            .aspectRatio(1f)
            .shadow(
                elevation = 20.dp,
                shape = CircleShape,
                ambientColor = shadowColor,
                spotColor = Color.Black.copy(alpha = 0.65f)
            )
            .clip(CircleShape),
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer { rotationZ = angle }
        ) {
            artwork()
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .drawWithCache {
                        val r = size.minDimension / 2f
                        val c = Offset(size.width / 2f, size.height / 2f)
                        val sweep = Brush.sweepGradient(
                            0.00f to Color.White.copy(alpha = 0.22f),
                            0.11f to Color(0xFF82D2FF).copy(alpha = 0.16f),
                            0.20f to Color(0xFFFF82DC).copy(alpha = 0.14f),
                            0.32f to Color.White.copy(alpha = 0.02f),
                            0.50f to Color.White.copy(alpha = 0.24f),
                            0.62f to Color(0xFF8CFFD2).copy(alpha = 0.16f),
                            0.73f to Color(0xFFFFDC8C).copy(alpha = 0.14f),
                            0.88f to Color.White.copy(alpha = 0.03f),
                            1.00f to Color.White.copy(alpha = 0.22f),
                            center = c
                        )
                        val bevel = Brush.radialGradient(
                            0.72f to Color.Transparent,
                            1.00f to Color.Black.copy(alpha = 0.34f),
                            center = c,
                            radius = r
                        )
                        val clampBrush = Brush.radialGradient(
                            0.00f to Color.White.copy(alpha = 0.42f),
                            0.55f to Color(0xFFBEC4D2).copy(alpha = 0.34f),
                            0.72f to Color.White.copy(alpha = 0.14f),
                            1.00f to Color.Black.copy(alpha = 0.42f),
                            center = c,
                            radius = r * 0.31f
                        )
                        val ringFractions = floatArrayOf(0.94f, 0.88f, 0.82f, 0.76f, 0.70f, 0.64f, 0.58f, 0.52f, 0.46f, 0.40f)
                        val ringStroke = Stroke(width = 0.8.dp.toPx())
                        val edgeStroke = Stroke(width = 2.dp.toPx())
                        val clampStroke = Stroke(width = 1.5.dp.toPx())
                        val collarStroke = Stroke(width = 1.8.dp.toPx())
                        val holeStroke = Stroke(width = 1.dp.toPx())
                        val ringColor = Color.White.copy(alpha = 0.07f)
                        val edgeColor = Color.White.copy(alpha = 0.24f)
                        val clampEdge = Color.White.copy(alpha = 0.45f)
                        val collarColor = Color.White.copy(alpha = 0.32f)
                        val holeBg = holeColor.copy(alpha = 0.94f)
                        onDrawBehind {
                            drawCircle(brush = sweep, radius = r, center = c, blendMode = BlendMode.Screen)
                            for (f in ringFractions) {
                                drawCircle(color = ringColor, radius = r * f, center = c, style = ringStroke)
                            }
                            drawCircle(brush = bevel, radius = r, center = c)
                            drawCircle(color = edgeColor, radius = r - 1.dp.toPx(), center = c, style = edgeStroke)
                            drawCircle(brush = clampBrush, radius = r * 0.31f, center = c)
                            drawCircle(color = clampEdge, radius = r * 0.31f, center = c, style = clampStroke)
                            drawCircle(color = Color(0x8C121216), radius = r * 0.175f, center = c)
                            drawCircle(color = collarColor, radius = r * 0.175f, center = c, style = collarStroke)
                            drawCircle(color = holeBg, radius = r * 0.11f, center = c)
                            drawCircle(color = edgeColor, radius = r * 0.11f, center = c, style = holeStroke)
                        }
                    }
            )
        }
    }
}
