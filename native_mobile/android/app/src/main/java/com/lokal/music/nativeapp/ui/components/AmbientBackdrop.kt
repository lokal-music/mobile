package com.lokal.music.nativeapp.ui.components

import android.os.Build
import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.blur
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.lokal.music.nativeapp.model.RenderingBudget
import com.lokal.music.nativeapp.ui.theme.ambientColorForSeed

/**
 * Luminous High-Chroma Multi-Layer Atmospheric Blur Backdrop with smooth track-to-track crossfade:
 * - Animated fallback colors (`animateColorAsState`, 650ms)
 * - Crossfading blurred artwork layers (`Crossfade`, 650ms) while keeping drift continuous
 */
@Composable
fun AmbientMeshBackdrop(
    artworkUri: String?,
    seed: String?,
    blurIntensity: Int = 78,
    renderingBudget: RenderingBudget = RenderingBudget.FULL,
    animate: Boolean = true,
    modifier: Modifier = Modifier
) {
    val targetFallback = remember(seed) { ambientColorForSeed(seed, Color(0xFF26222C)) }
    val targetSecondary = remember(seed) { ambientColorForSeed("${seed ?: ""}_alt", Color(0xFF1F2B3A)) }
    val fallbackHue by animateColorAsState(
        targetValue = targetFallback,
        animationSpec = tween(durationMillis = 650, easing = FastOutSlowInEasing),
        label = "backdropPrimaryHue"
    )
    val secondaryHue by animateColorAsState(
        targetValue = targetSecondary,
        animationSpec = tween(durationMillis = 650, easing = FastOutSlowInEasing),
        label = "backdropSecondaryHue"
    )

    val clampedIntensity = (blurIntensity / 100f).coerceIn(0.20f, 1.0f)
    val isUltra = renderingBudget == RenderingBudget.ULTRA
    val isPerf = renderingBudget == RenderingBudget.PERFORMANCE
    val shouldDrift = animate && renderingBudget == RenderingBudget.FULL

    val transition = rememberInfiniteTransition(label = "ambientMeshDrift")
    val driftA by if (shouldDrift) {
        transition.animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 22_000, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Reverse
            ),
            label = "driftA"
        )
    } else {
        remember { androidx.compose.runtime.mutableFloatStateOf(0.35f) }
    }
    val driftB by if (shouldDrift) {
        transition.animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 28_000, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Reverse
            ),
            label = "driftB"
        )
    } else {
        remember { androidx.compose.runtime.mutableFloatStateOf(0.35f) }
    }

    val satPrimary = remember(isPerf) {
        ColorMatrix().apply { setToSaturation(if (isPerf) 1.75f else 2.15f) }
    }
    val satSecondary = remember {
        ColorMatrix().apply { setToSaturation(2.4f) }
    }

    // Keep drift coordinates continuous — NEVER jump back to 0f on play/pause.
    val scaleA = 1.26f + driftA * 0.10f
    val txA = -24f + driftA * 48f
    val tyA = -14f + driftA * 28f
    val rotA = driftA * 6f
    val scaleB = 1.32f + driftB * 0.10f
    val txB = 26f - driftB * 52f
    val tyB = 20f - driftB * 40f
    val rotB = 180f - driftB * 8f

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Color(0xFF0A090C))
    ) {
        if (!isUltra) {
            Crossfade(
                targetState = artworkUri,
                animationSpec = tween(durationMillis = 650, easing = FastOutSlowInEasing),
                label = "backdropArtworkCrossfade",
                modifier = Modifier.fillMaxSize()
            ) { currentUri ->
                Box(modifier = Modifier.fillMaxSize()) {
                    if (!currentUri.isNullOrBlank()) {
                        // Layer 1: Primary high-chroma artwork wash
                        AsyncImage(
                            model = currentUri,
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            colorFilter = ColorFilter.colorMatrix(satPrimary),
                            modifier = Modifier
                                .fillMaxSize()
                                .graphicsLayer {
                                    scaleX = scaleA
                                    scaleY = scaleA
                                    translationX = txA
                                    translationY = tyA
                                    rotationZ = rotA
                                }
                                .let { base ->
                                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                                        base.blur(if (isPerf) 54.dp else 68.dp)
                                            .alpha((0.68f + clampedIntensity * 0.26f).coerceIn(0f, 0.96f))
                                    } else {
                                        base.alpha((0.34f + clampedIntensity * 0.20f).coerceIn(0f, 0.56f))
                                    }
                                }
                        )

                        // Layer 2: Counter-drifting inverted chromatic pool
                        if (!isPerf) {
                            AsyncImage(
                                model = currentUri,
                                contentDescription = null,
                                contentScale = ContentScale.Crop,
                                colorFilter = ColorFilter.colorMatrix(satSecondary),
                                modifier = Modifier
                                    .fillMaxSize()
                                    .graphicsLayer {
                                        scaleX = scaleB
                                        scaleY = scaleB
                                        translationX = txB
                                        translationY = tyB
                                        rotationZ = rotB
                                    }
                                    .let { base ->
                                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                                            base.blur(92.dp)
                                                .alpha((0.28f + clampedIntensity * 0.22f).coerceIn(0f, 0.54f))
                                        } else {
                                            base.alpha(0.18f)
                                        }
                                    }
                            )
                        }
                    } else {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(
                                    Brush.radialGradient(
                                        0.0f to fallbackHue.copy(alpha = 0.85f * clampedIntensity),
                                        0.55f to secondaryHue.copy(alpha = 0.55f),
                                        1.0f to Color(0xFF08080A),
                                        center = Offset(280f, 340f),
                                        radius = 1250f
                                    )
                                )
                        )
                    }
                }
            }

            // Layer 3: Subtle smooth radial luminance lift behind artwork center
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.radialGradient(
                            colors = listOf(
                                fallbackHue.copy(alpha = 0.16f * clampedIntensity),
                                Color.White.copy(alpha = 0.06f * clampedIntensity),
                                Color.Transparent
                            ),
                            center = Offset(320f, 440f),
                            radius = 900f
                        )
                    )
            )
        } else {
            // Ultra zero-blur smooth gradient
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.radialGradient(
                            0.0f to fallbackHue.copy(alpha = 0.85f * clampedIntensity),
                            0.55f to secondaryHue.copy(alpha = 0.55f),
                            1.0f to Color(0xFF08080A),
                            center = Offset(280f, 340f),
                            radius = 1250f
                        )
                    )
            )
        }

        // Clean contrast scrim
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        0.00f to Color(0xFF060609).copy(alpha = 0.34f),
                        0.36f to Color(0xFF060609).copy(alpha = 0.14f),
                        0.72f to Color(0xFF060609).copy(alpha = 0.44f),
                        1.00f to Color(0xFF060609).copy(alpha = 0.74f)
                    )
                )
        )
    }
}
