package com.lokal.music.nativeapp.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp

private const val CD_PERIOD_SECONDS = 11f

/**
 * Round "disc" cover: artwork clipped to a circle with an iridescent sweep sheen, track rings,
 * clamp ring, hub collar and spindle hole. Spins one turn every 11s while [spinning]; the angle
 * is kept when paused so it resumes smoothly.
 */
@Composable
fun RotatingCd(
    spinning: Boolean,
    holeColor: Color,
    shadowColor: Color,
    modifier: Modifier = Modifier,
    artwork: @Composable BoxScope.() -> Unit
) {
    var angle by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(spinning) {
        if (!spinning) return@LaunchedEffect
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
                elevation = if (spinning) 24.dp else 10.dp,
                shape = CircleShape,
                ambientColor = shadowColor,
                spotColor = shadowColor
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
            Canvas(modifier = Modifier.fillMaxSize()) {
                val r = size.minDimension / 2f
                val c = Offset(size.width / 2f, size.height / 2f)

                // Iridescent conic sheen
                drawCircle(
                    brush = Brush.sweepGradient(
                        0.00f to Color.Transparent,
                        0.12f to Color.White.copy(alpha = 0.20f),
                        0.25f to Color.Transparent,
                        0.42f to Color(0xFF6AE3FF).copy(alpha = 0.12f),
                        0.50f to Color.Transparent,
                        0.62f to Color(0xFFFF7AD9).copy(alpha = 0.14f),
                        0.75f to Color.Transparent,
                        0.88f to Color.White.copy(alpha = 0.16f),
                        1.00f to Color.Transparent,
                        center = c
                    ),
                    radius = r,
                    center = c
                )
                // Track rings
                listOf(0.93f, 0.86f, 0.79f, 0.72f, 0.65f, 0.58f, 0.51f, 0.44f).forEach { f ->
                    drawCircle(
                        color = Color.Black.copy(alpha = 0.10f),
                        radius = r * f,
                        center = c,
                        style = Stroke(width = 1.dp.toPx())
                    )
                }
                // Edge vignette
                drawCircle(
                    brush = Brush.radialGradient(
                        0.70f to Color.Transparent,
                        1.00f to Color.Black.copy(alpha = 0.28f),
                        center = c,
                        radius = r
                    ),
                    radius = r,
                    center = c
                )
                // Rim highlight
                drawCircle(
                    color = Color.White.copy(alpha = 0.18f),
                    radius = r - 0.75.dp.toPx(),
                    center = c,
                    style = Stroke(width = 1.5.dp.toPx())
                )
                // Clamp ring (transparent plastic hub area)
                drawCircle(
                    brush = Brush.radialGradient(
                        0.0f to Color.Black.copy(alpha = 0.45f),
                        1.0f to Color.White.copy(alpha = 0.10f),
                        center = c,
                        radius = r * 0.31f
                    ),
                    radius = r * 0.31f,
                    center = c
                )
                drawCircle(
                    color = Color.White.copy(alpha = 0.30f),
                    radius = r * 0.31f,
                    center = c,
                    style = Stroke(width = 1.dp.toPx())
                )
                // Hub collar
                drawCircle(color = Color.Black.copy(alpha = 0.55f), radius = r * 0.17f, center = c)
                drawCircle(
                    color = Color.White.copy(alpha = 0.35f),
                    radius = r * 0.17f,
                    center = c,
                    style = Stroke(width = 1.dp.toPx())
                )
                // Spindle hole
                drawCircle(color = holeColor, radius = r * 0.06f, center = c)
                drawCircle(
                    color = Color.White.copy(alpha = 0.45f),
                    radius = r * 0.06f,
                    center = c,
                    style = Stroke(width = 1.dp.toPx())
                )
            }
        }
    }
}
