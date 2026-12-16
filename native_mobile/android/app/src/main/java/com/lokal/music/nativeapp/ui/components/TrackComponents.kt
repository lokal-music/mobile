package com.lokal.music.nativeapp.ui.components

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.PlaylistAdd
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.lokal.music.nativeapp.audio.formatTimeMs
import com.lokal.music.nativeapp.model.Track
import com.lokal.music.nativeapp.ui.theme.LocalLokalPalette
import com.lokal.music.nativeapp.ui.theme.ambientColorForSeed

@Composable
fun TrackArtwork(
    artworkUri: String?,
    size: Dp,
    cornerRadius: Dp = 14.dp,
    seed: String? = null,
    modifier: Modifier = Modifier
) {
    val palette = LocalLokalPalette.current
    val tint = remember(seed, palette.accent) { ambientColorForSeed(seed, palette.accent) }
    val shape = RoundedCornerShape(cornerRadius)
    Box(
        modifier = modifier
            .size(size)
            .clip(shape)
            .background(
                Brush.linearGradient(
                    listOf(
                        tint.copy(alpha = 0.34f),
                        palette.surfaceElevated,
                        Color(0xFF101018)
                    )
                )
            )
            .border(1.dp, Color.White.copy(alpha = 0.10f), shape),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = Icons.Default.MusicNote,
            contentDescription = null,
            tint = tint.copy(alpha = 0.85f),
            modifier = Modifier.size(size * 0.40f)
        )
        if (!artworkUri.isNullOrBlank()) {
            AsyncImage(
                model = artworkUri,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        }
    }
}

/**
 * Full-bleed edge-to-edge blurred artwork backdrop that flows continuously across the entire
 * viewport (never squeezed in the center), with a gentle vertical scrim for control legibility.
 */
@Composable
fun FullBleedBlurredBackdrop(
    artworkUri: String?,
    ambientColor: Color,
    isPlaying: Boolean,
    modifier: Modifier = Modifier
) {
    val palette = LocalLokalPalette.current
    Box(
        modifier = modifier
            .fillMaxSize()
            .background(palette.obsidianBg)
    ) {
        // Edge-to-edge blurred album cover continuation (overscaled 1.24x so blur never vignettes inward)
        if (!artworkUri.isNullOrBlank()) {
            val artModifier = Modifier
                .fillMaxSize()
                .scale(1.24f)
                .let { base ->
                    if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.S) {
                        base.blur(58.dp).alpha(if (isPlaying) 0.72f else 0.54f)
                    } else {
                        base.alpha(if (isPlaying) 0.30f else 0.20f)
                    }
                }
            AsyncImage(
                model = artworkUri,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = artModifier
            )
        }
        // Seamless full-width color wash + vertical obsidian scrim so the cover melts into the controls
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        0.00f to Color(0xFF08080D).copy(alpha = 0.38f),
                        0.28f to ambientColor.copy(alpha = if (isPlaying) 0.24f else 0.16f),
                        0.60f to Color(0xFF0A0A10).copy(alpha = 0.72f),
                        1.00f to palette.obsidianBg.copy(alpha = 0.96f)
                    )
                )
        )
    }
}

/**
 * Responsive full-width square artwork that shows the ENTIRE album cover (ContentScale.Fit)
 * without over-zooming or leaving wide side gaps.
 */
@Composable
fun ResponsiveTrackArtwork(
    artworkUri: String?,
    cornerRadius: Dp,
    seed: String? = null,
    showBorder: Boolean = true,
    modifier: Modifier = Modifier
) {
    val palette = LocalLokalPalette.current
    val tint = remember(seed, palette.accent) { ambientColorForSeed(seed, palette.accent) }
    val shape = RoundedCornerShape(cornerRadius)
    Box(
        modifier = modifier
            .clip(shape)
            .background(
                Brush.linearGradient(
                    listOf(
                        tint.copy(alpha = 0.36f),
                        palette.surfaceElevated,
                        Color(0xFF101018)
                    )
                )
            )
            .let { m -> if (showBorder) m.border(1.dp, Color.White.copy(alpha = 0.12f), shape) else m },
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = Icons.Default.MusicNote,
            contentDescription = null,
            tint = tint.copy(alpha = 0.85f),
            modifier = Modifier.fillMaxSize(0.34f)
        )
        if (!artworkUri.isNullOrBlank()) {
            AsyncImage(
                model = artworkUri,
                contentDescription = null,
                contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxSize()
            )
        }
    }
}

@Composable
fun QualityBadge(tier: String, modifier: Modifier = Modifier) {
    val palette = LocalLokalPalette.current
    val lower = tier.lowercase()
    val (label, tint) = when {
        lower.contains("hi-res") -> "HI-RES" to palette.hiResGold
        lower.contains("lossless") -> "LOSSLESS" to palette.losslessCyan
        lower.contains("high") -> "HIGH" to palette.textSecondary
        else -> tier.uppercase().take(10) to palette.textMuted
    }
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(6.dp))
            .background(tint.copy(alpha = 0.14f))
            .border(0.75.dp, tint.copy(alpha = 0.42f), RoundedCornerShape(6.dp))
            .padding(horizontal = 6.dp, vertical = 2.dp)
    ) {
        Text(
            text = label,
            color = tint,
            fontSize = 9.sp,
            fontWeight = FontWeight.ExtraBold,
            letterSpacing = 0.6.sp,
            maxLines = 1
        )
    }
}

@Composable
fun TrackRow(
    track: Track,
    isActive: Boolean,
    onClick: () -> Unit,
    onToggleLike: () -> Unit,
    onPlayNext: () -> Unit,
    onAddToQueue: () -> Unit,
    onViewAlbum: ((String) -> Unit)? = null
) {
    val palette = LocalLokalPalette.current
    var menuExpanded by remember { mutableStateOf(false) }
    val heartScale by animateFloatAsState(
        targetValue = if (track.liked) 1.12f else 1.0f,
        animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMedium),
        label = "heartScale"
    )

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(if (isActive) palette.accent.copy(alpha = 0.10f) else Color.Transparent)
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(contentAlignment = Alignment.Center) {
            TrackArtwork(
                artworkUri = track.artworkUri,
                size = 50.dp,
                cornerRadius = 12.dp,
                seed = "${track.artist}:${track.album}"
            )
            if (isActive) {
                Box(
                    modifier = Modifier
                        .size(50.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(Color.Black.copy(alpha = 0.45f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.Equalizer,
                        contentDescription = "Playing",
                        tint = palette.accent,
                        modifier = Modifier.size(22.dp)
                    )
                }
            }
        }
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = track.title,
                color = if (isActive) palette.accent else palette.textPrimary,
                style = MaterialTheme.typography.titleMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.height(3.dp))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                QualityBadge(tier = track.qualityTier)
                val subtitle = buildString {
                    append(track.artist)
                    if (track.album.isNotBlank()) {
                        append(" · ")
                        append(track.album)
                    }
                    if (track.durationMs > 0L) {
                        append(" · ")
                        append(formatTimeMs(track.durationMs))
                    }
                }
                Text(
                    text = subtitle,
                    color = palette.textSecondary,
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        IconButton(onClick = onToggleLike, modifier = Modifier.size(36.dp)) {
            Icon(
                imageVector = if (track.liked) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
                contentDescription = "Like",
                tint = if (track.liked) palette.accent else palette.textSecondary,
                modifier = Modifier
                    .size(19.dp)
                    .scale(heartScale)
            )
        }
        Box {
            IconButton(onClick = { menuExpanded = true }, modifier = Modifier.size(34.dp)) {
                Icon(
                    imageVector = Icons.Default.MoreHoriz,
                    contentDescription = "More actions",
                    tint = palette.textSecondary,
                    modifier = Modifier.size(20.dp)
                )
            }
            DropdownMenu(
                expanded = menuExpanded,
                onDismissRequest = { menuExpanded = false },
                containerColor = Color(0xFF1A1A26)
            ) {
                DropdownMenuItem(
                    leadingIcon = { Icon(Icons.Default.QueuePlayNext, contentDescription = null, tint = palette.accent, modifier = Modifier.size(18.dp)) },
                    text = { Text("Play Next", color = palette.textPrimary) },
                    onClick = {
                        menuExpanded = false
                        onPlayNext()
                    }
                )
                DropdownMenuItem(
                    leadingIcon = { Icon(Icons.AutoMirrored.Filled.PlaylistAdd, contentDescription = null, tint = palette.textSecondary, modifier = Modifier.size(18.dp)) },
                    text = { Text("Add to Queue", color = palette.textPrimary) },
                    onClick = {
                        menuExpanded = false
                        onAddToQueue()
                    }
                )
                if (onViewAlbum != null && track.album.isNotBlank()) {
                    DropdownMenuItem(
                        leadingIcon = { Icon(Icons.Default.Album, contentDescription = null, tint = palette.secondaryAccent, modifier = Modifier.size(18.dp)) },
                        text = { Text("View Album", color = palette.textPrimary) },
                        onClick = {
                            menuExpanded = false
                            onViewAlbum(track.album)
                        }
                    )
                }
            }
        }
    }
}
