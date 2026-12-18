package com.lokal.music.nativeapp.ui.components

import com.lokal.music.nativeapp.ui.theme.LokalType
import com.lokal.music.nativeapp.ui.theme.LokalRadius
import android.os.Build
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import coil.compose.AsyncImage
import com.lokal.music.nativeapp.model.CoverFlowAlbum
import com.lokal.music.nativeapp.model.Track
import com.lokal.music.nativeapp.ui.theme.CoverFlowEasing
import com.lokal.music.nativeapp.ui.theme.DMMonoFontFamily
import com.lokal.music.nativeapp.ui.theme.LocalLokalPalette
import com.lokal.music.nativeapp.ui.theme.ambientColorForSeed
import kotlin.math.abs

/**
 * 1:1 Apple iTunes / iPod Cover Flow (exact port of AI Studio `CoverFlow.tsx`):
 * - Completely unboxed on the canvas (no outer card frame)
 * - Steep ±68° angled side sleeves with logarithmic shingle spacing
 * - Authentic glossy mirror reflection directly beneath EVERY sleeve
 * - Center cover tap-to-flip 180° revealing interactive tracklist; double-tap or title tap plays/opens album
 * - ONLY the centered album title + artist/year/spec caption beneath (NO Play/Scrubber/Shuffle buttons)
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun AppleCoverFlow(
    albums: List<CoverFlowAlbum>,
    onPlayAlbum: (CoverFlowAlbum) -> Unit,
    onPlayTrackFromAlbum: (Track, List<Track>, String) -> Unit,
    onSelectAlbum: (CoverFlowAlbum) -> Unit,
    compact: Boolean = false,
    modifier: Modifier = Modifier
) {
    if (albums.isEmpty()) return

    val palette = LocalLokalPalette.current
    val density = LocalDensity.current
    var activeIndex by remember(albums.size) { mutableIntStateOf(0) }
    val safeIndex = activeIndex.coerceIn(0, albums.lastIndex)
    val active = albums[safeIndex]
    var flipped by remember { mutableStateOf(false) }
    var dragAccum by remember { mutableFloatStateOf(0f) }

    LaunchedEffect(safeIndex) {
        flipped = false
    }

    val sleeveDp = if (compact) 178.dp else 206.dp
    val sleevePx = with(density) { sleeveDp.toPx() }
    val reflectionDp = sleeveDp * 0.34f
    val stageHeight = if (compact) 268.dp else 302.dp

    Column(
        modifier = modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        // Unboxed Edge-to-Edge 3D Cover Flow Stage
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(stageHeight)
                .pointerInput(albums.size) {
                    detectHorizontalDragGestures(
                        onDragStart = { dragAccum = 0f },
                        onHorizontalDrag = { _, dragAmount ->
                            dragAccum += dragAmount
                            val threshold = 64f
                            if (dragAccum < -threshold && activeIndex < albums.lastIndex) {
                                activeIndex += 1
                                dragAccum = 0f
                            } else if (dragAccum > threshold && activeIndex > 0) {
                                activeIndex -= 1
                                dragAccum = 0f
                            }
                        }
                    )
                },
            contentAlignment = Alignment.TopCenter
        ) {
            // Subtle studio horizon line behind sleeves — zero box border
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 58.dp)
                    .fillMaxWidth()
                    .height(1.dp)
                    .background(
                        Brush.horizontalGradient(
                            0.00f to Color.Transparent,
                            0.25f to palette.border2.copy(alpha = 0.45f),
                            0.75f to palette.border2.copy(alpha = 0.45f),
                            1.00f to Color.Transparent
                        )
                    )
            )

            // Ambient artwork luminescence floating naturally on canvas
            if (!active.artworkUri.isNullOrBlank() && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                AsyncImage(
                    model = active.artworkUri,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .size(280.dp)
                        .blur(90.dp)
                        .alpha(if (palette.isLight) 0.14f else 0.24f)
                )
            } else {
                val glow = remember(active.key) { ambientColorForSeed(active.key, palette.accent) }
                Box(
                    modifier = Modifier
                        .size(260.dp)
                        .background(
                            Brush.radialGradient(
                                listOf(glow.copy(alpha = if (palette.isLight) 0.12f else 0.20f), Color.Transparent)
                            )
                        )
                )
            }

            // Render visible window (-4..+4) sorted back-to-front so center sleeve is always on top
            val visibleIndices = ((safeIndex - 4).coerceAtLeast(0)..(safeIndex + 4).coerceAtMost(albums.lastIndex))
                .sortedByDescending { abs(it - safeIndex) }

            visibleIndices.forEach { idx ->
                val album = albums[idx]
                val offset = idx - safeIndex
                val absOff = abs(offset)
                val isCenter = offset == 0
                val sign = if (offset > 0) 1f else -1f

                val targetTx = if (isCenter) 0f else sign * (sleevePx * 0.68f + (absOff - 1) * (sleevePx * 0.24f))
                val targetRotY = if (isCenter) (if (flipped) 180f else 0f) else sign * -64f
                val targetScale = if (isCenter) 1f else (0.86f - (absOff - 1) * 0.04f).coerceAtLeast(0.72f)
                val targetAlpha = if (isCenter) 1f else (0.86f - (absOff - 1) * 0.18f).coerceAtLeast(0.20f)

                val animTx by animateFloatAsState(
                    targetValue = targetTx,
                    animationSpec = tween(durationMillis = 440, easing = CoverFlowEasing),
                    label = "cfTx_$idx"
                )
                val animRotY by animateFloatAsState(
                    targetValue = targetRotY,
                    animationSpec = tween(durationMillis = 460, easing = CoverFlowEasing),
                    label = "cfRot_$idx"
                )
                val animScale by animateFloatAsState(
                    targetValue = targetScale,
                    animationSpec = tween(durationMillis = 440, easing = CoverFlowEasing),
                    label = "cfScale_$idx"
                )
                val animAlpha by animateFloatAsState(
                    targetValue = targetAlpha,
                    animationSpec = tween(durationMillis = 340),
                    label = "cfAlpha_$idx"
                )

                val showBack = isCenter && abs(animRotY) > 90f

                Column(
                    modifier = Modifier
                        .padding(top = if (compact) 16.dp else 20.dp)
                        .width(sleeveDp)
                        .zIndex((50 - absOff).toFloat())
                        .graphicsLayer {
                            translationX = animTx
                            rotationY = animRotY
                            scaleX = animScale
                            scaleY = animScale
                            alpha = animAlpha
                            cameraDistance = 14f * density.density
                        }
                        .combinedClickable(
                            onClick = {
                                if (isCenter) flipped = !flipped else activeIndex = idx
                            },
                            onDoubleClick = {
                                if (isCenter) onPlayAlbum(album)
                            }
                        ),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    // Sleeve jacket (crisp 5dp Apple LP/CD jacket radius)
                    val sleeveShape = RoundedCornerShape(LokalRadius.Xs)
                    Box(
                        modifier = Modifier
                            .size(sleeveDp)
                            .shadow(
                                elevation = if (isCenter) 22.dp else 10.dp,
                                shape = sleeveShape,
                                ambientColor = Color.Black.copy(alpha = 0.65f),
                                spotColor = Color.Black.copy(alpha = 0.65f)
                            )
                            .clip(sleeveShape)
                            .border(
                                width = 1.dp,
                                color = Color.White.copy(alpha = if (isCenter) 0.16f else 0.08f),
                                shape = sleeveShape
                            )
                    ) {
                        if (!showBack) {
                            CoverSleeveArtwork(album = album, modifier = Modifier.fillMaxSize())
                            if (!isCenter) {
                                // Subtle side-angle depth dimming
                                Box(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .background(Color.Black.copy(alpha = (0.18f + (absOff - 1) * 0.10f).coerceAtMost(0.52f)))
                                )
                            }
                        } else {
                            // Back of center sleeve (un-mirrored via rotationY = 180f)
                            Column(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .graphicsLayer { rotationY = 180f }
                                    .background(palette.surfaceCard)
                                    .border(1.dp, palette.border2, sleeveShape)
                                    .padding(11.dp),
                                verticalArrangement = Arrangement.SpaceBetween
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f).padding(end = 6.dp)) {
                                        Text(
                                            text = album.album,
                                            style = MaterialTheme.typography.titleMedium,
                                            fontSize = LokalType.Body,
                                            color = palette.textPrimary,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = buildString {
                                                append(album.artist)
                                                if (album.year > 0) append(" · ${album.year}")
                                            },
                                            fontSize = LokalType.Caption,
                                            color = palette.textSecondary,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    Text(
                                        text = "Flip",
                                        fontFamily = DMMonoFontFamily,
                                        fontSize = LokalType.Micro,
                                        color = palette.accent,
                                        modifier = Modifier.clickable { flipped = false }
                                    )
                                }
                                HorizontalDivider(color = palette.border, modifier = Modifier.padding(vertical = 5.dp))
                                LazyColumn(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(2.dp)
                                ) {
                                    itemsIndexed(album.tracks) { tIdx, tr ->
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clip(RoundedCornerShape(LokalRadius.Xs))
                                                .clickable { onPlayTrackFromAlbum(tr, album.tracks, album.album) }
                                                .padding(horizontal = 4.dp, vertical = 3.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Text(
                                                text = "${tIdx + 1}. ",
                                                fontFamily = DMMonoFontFamily,
                                                fontSize = LokalType.Micro,
                                                color = palette.textMuted
                                            )
                                            Text(
                                                text = tr.title,
                                                fontSize = LokalType.Caption,
                                                color = palette.textPrimary,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier.weight(1f)
                                            )
                                            Icon(
                                                imageVector = Icons.Default.PlayArrow,
                                                contentDescription = null,
                                                tint = palette.textSecondary,
                                                modifier = Modifier.size(12.dp)
                                            )
                                        }
                                    }
                                }
                                Spacer(Modifier.height(5.dp))
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(26.dp)
                                        .clip(RoundedCornerShape(LokalRadius.Xs))
                                        .background(palette.accent)
                                        .clickable { onPlayAlbum(album) },
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = "Play Full Album",
                                        fontSize = LokalType.Caption,
                                        fontWeight = FontWeight.SemiBold,
                                        color = palette.onAccent
                                    )
                                }
                            }
                        }
                    }

                    Spacer(Modifier.height(2.dp))

                    // Authentic Glossy Floor Reflection beneath EVERY sleeve
                    Box(
                        modifier = Modifier
                            .width(sleeveDp)
                            .height(reflectionDp)
                            .clip(sleeveShape)
                            .graphicsLayer {
                                compositingStrategy = CompositingStrategy.Offscreen
                            }
                            .drawWithContent {
                                drawContent()
                                drawRect(
                                    brush = Brush.verticalGradient(
                                        0.00f to Color.Black.copy(alpha = if (palette.isLight) 0.22f else 0.42f),
                                        0.38f to Color.Black.copy(alpha = if (palette.isLight) 0.06f else 0.12f),
                                        0.72f to Color.Transparent
                                    ),
                                    blendMode = BlendMode.DstIn
                                )
                            }
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .graphicsLayer { scaleY = -1f }
                        ) {
                            CoverSleeveArtwork(album = album, modifier = Modifier.fillMaxSize())
                        }
                    }
                }
            }
        }

        // Centered Classic Apple Cover Flow Caption ONLY (no Play/Scrubber/Shuffle buttons)
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = active.album,
                style = MaterialTheme.typography.headlineMedium,
                fontSize = LokalType.Heading,
                color = palette.textPrimary,
                textAlign = TextAlign.Center,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .clip(RoundedCornerShape(LokalRadius.Sm))
                    .clickable { onSelectAlbum(active) }
                    .padding(horizontal = 6.dp, vertical = 1.dp)
            )
            Spacer(Modifier.height(2.dp))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center
            ) {
                Text(
                    text = buildString {
                        append(active.artist)
                        if (active.year > 0) append(" · ${active.year}")
                        append(" · ")
                    },
                    fontSize = LokalType.Body,
                    color = palette.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = active.specSummary,
                    fontFamily = DMMonoFontFamily,
                    fontSize = LokalType.Small,
                    color = palette.textSecondary,
                    maxLines = 1
                )
            }
        }
    }
}

@Composable
private fun CoverSleeveArtwork(
    album: CoverFlowAlbum,
    modifier: Modifier = Modifier
) {
    val palette = LocalLokalPalette.current
    val fallback = remember(album.key) { ambientColorForSeed(album.key, palette.accent) }
    Box(
        modifier = modifier.background(
            Brush.linearGradient(listOf(fallback.copy(alpha = 0.45f), palette.surfaceElevated))
        ),
        contentAlignment = Alignment.Center
    ) {
        if (!album.artworkUri.isNullOrBlank()) {
            AsyncImage(
                model = album.artworkUri,
                contentDescription = "${album.album} by ${album.artist}",
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        } else {
            Text(
                text = album.album,
                style = MaterialTheme.typography.titleMedium,
                color = palette.textPrimary,
                textAlign = TextAlign.Center,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(14.dp)
            )
        }
    }
}
