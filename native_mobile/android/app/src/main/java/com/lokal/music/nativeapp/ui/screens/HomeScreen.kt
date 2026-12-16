package com.lokal.music.nativeapp.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Devices
import androidx.compose.material.icons.filled.LibraryMusic
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.lokal.music.nativeapp.audio.LokalUiState
import com.lokal.music.nativeapp.model.SmartMix
import com.lokal.music.nativeapp.model.Track
import com.lokal.music.nativeapp.ui.components.TrackArtwork
import com.lokal.music.nativeapp.ui.components.TrackRow
import com.lokal.music.nativeapp.ui.theme.LocalLokalPalette
import com.lokal.music.nativeapp.ui.theme.obsidianGlassCard
import java.util.Calendar

@Composable
fun HomeScreen(
    state: LokalUiState,
    onScanLibrary: () -> Unit,
    onOpenDevices: () -> Unit,
    onPlayTracks: (List<Track>, Int) -> Unit,
    onToggleLike: (String) -> Unit,
    onPlayNext: (Track) -> Unit,
    onAddToQueue: (Track) -> Unit
) {
    val palette = LocalLokalPalette.current
    val greeting = remember {
        when (Calendar.getInstance().get(Calendar.HOUR_OF_DAY)) {
            in 5..11 -> "Good Morning"
            in 12..16 -> "Good Afternoon"
            in 17..21 -> "Good Evening"
            else -> "Late Night Session"
        }
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(palette.obsidianBg),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 156.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp)
    ) {
        // Header + Quick Link Chip
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text(
                        text = greeting,
                        style = MaterialTheme.typography.headlineLarge,
                        color = palette.textPrimary
                    )
                    Text(
                        text = "${state.tracks.size} local tracks • Rust SQLite WAL",
                        style = MaterialTheme.typography.bodyMedium,
                        color = palette.textSecondary
                    )
                }

                Row(
                    modifier = Modifier
                        .obsidianGlassCard(cornerRadius = 50.dp, highlightAccent = state.remoteState.connected)
                        .clickable(onClick = onOpenDevices)
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(8.dp)
                            .clip(CircleShape)
                            .background(if (state.remoteState.connected) palette.success else palette.secondaryAccent)
                    )
                    Icon(
                        imageVector = Icons.Default.Devices,
                        contentDescription = "Devices",
                        tint = palette.textPrimary,
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = if (state.remoteState.connected) state.remoteState.deviceName.take(12) else "Link",
                        style = MaterialTheme.typography.labelMedium,
                        color = palette.textPrimary
                    )
                }
            }
        }

        // Empty Library Onboarding Card
        if (state.tracks.isEmpty()) {
            item {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .obsidianGlassCard(cornerRadius = 24.dp, highlightAccent = true)
                        .padding(20.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.LibraryMusic,
                        contentDescription = null,
                        tint = palette.accent,
                        modifier = Modifier.size(34.dp)
                    )
                    Text(
                        text = "Index Your Device Music",
                        style = MaterialTheme.typography.titleLarge,
                        color = palette.textPrimary
                    )
                    Text(
                        text = "Scan local FLAC, ALAC, WAV, MP3, and AAC files directly via Android MediaStore into the zero-GC Rust SQLite database, or connect to Lokal Desktop over LAN.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = palette.textSecondary
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Button(
                            onClick = onScanLibrary,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = palette.accent,
                                contentColor = Color(0xFF0D0D12)
                            ),
                            shape = RoundedCornerShape(14.dp)
                        ) {
                            Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(if (state.isScanning) "Scanning…" else "Scan Library", fontWeight = FontWeight.Bold)
                        }
                        OutlinedButton(
                            onClick = onOpenDevices,
                            shape = RoundedCornerShape(14.dp)
                        ) {
                            Text("Lokal Link", color = palette.textPrimary)
                        }
                    }
                    state.scanStatus?.let {
                        Text(text = it, style = MaterialTheme.typography.bodyMedium, color = palette.secondaryAccent)
                    }
                }
            }
        }

        // Personal Mixes
        if (state.smartMixes.isNotEmpty()) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(
                        text = "Personal Mixes",
                        style = MaterialTheme.typography.titleLarge,
                        color = palette.textPrimary
                    )
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        items(state.smartMixes, key = { it.id }) { mix ->
                            SmartMixCard(
                                mix = mix,
                                onPlay = { onPlayTracks(mix.tracks, 0) }
                            )
                        }
                    }
                }
            }
        }

        // Continue Listening
        if (state.recentlyPlayed.isNotEmpty()) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "Continue Listening",
                        style = MaterialTheme.typography.titleLarge,
                        color = palette.textPrimary
                    )
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        items(state.recentlyPlayed.take(10), key = { it.id }) { track ->
                            Column(
                                modifier = Modifier
                                    .width(132.dp)
                                    .obsidianGlassCard(cornerRadius = 18.dp)
                                    .clickable {
                                        val idx = state.recentlyPlayed.indexOf(track).coerceAtLeast(0)
                                        onPlayTracks(state.recentlyPlayed, idx)
                                    }
                                    .padding(10.dp)
                            ) {
                                TrackArtwork(
                                    artworkUri = track.artworkUri,
                                    size = 112.dp,
                                    cornerRadius = 14.dp
                                )
                                Spacer(Modifier.height(8.dp))
                                Text(
                                    text = track.title,
                                    color = palette.textPrimary,
                                    style = MaterialTheme.typography.bodyLarge,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = track.artist,
                                    color = palette.textSecondary,
                                    style = MaterialTheme.typography.bodyMedium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            }
        }

        // Recently Added
        if (state.tracks.isNotEmpty()) {
            item {
                Text(
                    text = "Recently Added",
                    style = MaterialTheme.typography.titleLarge,
                    color = palette.textPrimary
                )
            }
            items(state.tracks.take(15), key = { it.id }) { track ->
                val idx = state.tracks.indexOf(track).coerceAtLeast(0)
                TrackRow(
                    track = track,
                    isActive = state.currentTrack?.id == track.id,
                    onClick = { onPlayTracks(state.tracks, idx) },
                    onToggleLike = { onToggleLike(track.id) },
                    onPlayNext = { onPlayNext(track) },
                    onAddToQueue = { onAddToQueue(track) }
                )
            }
        }
    }
}

@Composable
private fun SmartMixCard(
    mix: SmartMix,
    onPlay: () -> Unit
) {
    val palette = LocalLokalPalette.current
    Box(
        modifier = Modifier
            .width(208.dp)
            .height(136.dp)
            .obsidianGlassCard(cornerRadius = 22.dp, highlightAccent = mix.id == "mix_lossless")
            .clickable(onClick = onPlay)
            .background(
                Brush.linearGradient(
                    listOf(
                        palette.accent.copy(alpha = 0.14f),
                        palette.secondaryAccent.copy(alpha = 0.08f),
                        Color.Transparent
                    )
                )
            )
            .padding(16.dp)
    ) {
        Column(
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Column {
                Text(
                    text = mix.title,
                    style = MaterialTheme.typography.titleMedium,
                    color = palette.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = mix.subtitle,
                    style = MaterialTheme.typography.bodyMedium,
                    color = palette.textSecondary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "${mix.tracks.size} tracks",
                    style = MaterialTheme.typography.labelMedium,
                    color = palette.accent
                )
                Box(
                    modifier = Modifier
                        .size(34.dp)
                        .clip(CircleShape)
                        .background(palette.accent),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.PlayArrow,
                        contentDescription = "Play mix",
                        tint = Color(0xFF0D0D12),
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
        }
    }
}
