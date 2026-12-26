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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import coil.size.Size
import com.lokal.music.nativeapp.model.RenderingBudget
import com.lokal.music.nativeapp.ui.theme.ambientColorForSeed

/**
 * Luminous High-Chroma Multi-Layer Atmospheric Blur Backdrop with smooth track-to-track crossfade:
 * - Downsamples blurred background artwork to 128×128 (visually identical after 68dp/92dp blur, ~60× lower GPU cost)
 * - Places `.blur(...)` BEFORE `.graphicsLayer` so RenderThread caches the blurred texture once and drifts via free GPU transforms
 * - Reads `driftAState.value` / `driftBState.value` ONLY inside `graphicsLayer` (zero 120Hz recompositions!)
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
    val context = LocalContext.current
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
    val driftAState = if (shouldDrift) {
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
    val driftBState = if (shouldDrift) {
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
                val smallBlurRequest = remember(currentUri) {
                    currentUri?.takeIf { it.isNotBlank() }?.let { uri ->
                        ImageRequest.Builder(context)
                            .data(uri)
                            .size(Size(128, 128))
                            .crossfade(false)
                            .memoryCacheKey("blur128:$uri")
                            .build()
                    }
                }
                Box(modifier = Modifier.fillMaxSize()) {
                    if (smallBlurRequest != null) {
                        // Layer 1: Primary high-chroma artwork wash (.blur BEFORE .graphicsLayer caches blur once!)
                        AsyncImage(
                            model = smallBlurRequest,
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            colorFilter = ColorFilter.colorMatrix(satPrimary),
                            modifier = Modifier
                                .fillMaxSize()
                                .let { base ->
                                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                                        base.blur(if (isPerf) 54.dp else 68.dp)
                                            .alpha((0.68f + clampedIntensity * 0.26f).coerceIn(0f, 0.96f))
                                    } else {
                                        base.alpha((0.34f + clampedIntensity * 0.20f).coerceIn(0f, 0.56f))
                                    }
                                }
                                .graphicsLayer {
                                    val d = driftAState.value
                                    val s = 1.26f + d * 0.10f
                                    scaleX = s
                                    scaleY = s
                                    translationX = -24f + d * 48f
                                    translationY = -14f + d * 28f
                                    rotationZ = d * 6f
                                }
                        )

                        // Layer 2: Counter-drifting inverted chromatic pool
                        if (!isPerf) {
                            AsyncImage(
                                model = smallBlurRequest,
                                contentDescription = null,
                                contentScale = ContentScale.Crop,
                                colorFilter = ColorFilter.colorMatrix(satSecondary),
                                modifier = Modifier
                                    .fillMaxSize()
                                    .let { base ->
                                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                                            base.blur(92.dp)
                                                .alpha((0.28f + clampedIntensity * 0.22f).coerceIn(0f, 0.54f))
                                        } else {
                                            base.alpha(0.18f)
                                        }
                                    }
                                    .graphicsLayer {
                                        val d = driftBState.value
                                        val s = 1.32f + d * 0.10f
                                        scaleX = s
                                        scaleY = s
                                        translationX = 26f - d * 52f
                                        translationY = 20f - d * 40f
                                        rotationZ = 180f - d * 8f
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
