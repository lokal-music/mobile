package com.lokal.music.nativeapp.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.lokal.music.nativeapp.audio.LokalUiState
import com.lokal.music.nativeapp.model.SmartMix
import com.lokal.music.nativeapp.model.Track
import com.lokal.music.nativeapp.ui.components.QualityBadge
import com.lokal.music.nativeapp.ui.components.TrackArtwork
import com.lokal.music.nativeapp.ui.theme.LocalLokalPalette
import com.lokal.music.nativeapp.ui.theme.ambientColorForSeed
import com.lokal.music.nativeapp.ui.theme.liquidGlass
import com.lokal.music.nativeapp.ui.theme.obsidianCard
import java.util.Calendar

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    state: LokalUiState,
    onScanLibrary: () -> Unit,
    onOpenDevices: () -> Unit,
    onOpenRecap: () -> Unit,
    onResumeOrPlay: () -> Unit,
    onSmartShuffleAll: () -> Unit,
    onPlayTracks: (List<Track>, Int, String) -> Unit,
    onToggleLike: (String) -> Unit,
    onPlayNext: (Track) -> Unit,
    onAddToQueue: (Track) -> Unit,
    onSetShelfVisible: (String, Boolean) -> Unit = { _, _ -> }
) {
    val palette = LocalLokalPalette.current
    var showShelfSheet by remember { mutableStateOf(false) }
    val greeting = remember {
        when (Calendar.getInstance().get(Calendar.HOUR_OF_DAY)) {
            in 5..11 -> "Good morning"
            in 12..16 -> "Good afternoon"
            in 17..21 -> "Good evening"
            else -> "Late night"
        }
    }
    val losslessCount = remember(state.tracks) {
        state.tracks.count { it.qualityTier.contains("Lossless", ignoreCase = true) }
    }
    val heroTrack = state.currentTrack ?: state.recentlyPlayed.firstOrNull() ?: state.tracks.firstOrNull()
    val heroAmbient = remember(heroTrack?.id, palette.accent) {
        ambientColorForSeed(heroTrack?.let { "${it.artist}:${it.album}" }, palette.accent)
    }
    val desktopDiscovered = state.discoveredDevices.isNotEmpty()
    val desktopConnected = state.remoteState.connected

    if (showShelfSheet) {
        val shelves = listOf(
            "mixes" to "Personal Mixes",
            "recent" to "Recently Played",
            "recap" to "Listening Recap strip"
        )
        ModalBottomSheet(
            onDismissRequest = { showShelfSheet = false },
            containerColor = Color(0xFF101018),
            dragHandle = { BottomSheetDefaults.DragHandle(color = Color.White.copy(alpha = 0.25f)) }
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 28.dp)
            ) {
                Text("Customize shelves", style = MaterialTheme.typography.titleLarge, color = palette.textPrimary)
                Spacer(Modifier.height(4.dp))
                Text("Choose which shelves show on Home. At least one stays on.", fontSize = 12.sp, color = palette.textSecondary)
                Spacer(Modifier.height(10.dp))
                val visibleCount = shelves.count { it.first !in state.hiddenShelves }
                shelves.forEach { (id, label) ->
                    val visible = id !in state.hiddenShelves
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(label, color = palette.textPrimary, modifier = Modifier.weight(1f))
                        Switch(
                            checked = visible,
                            enabled = !(visible && visibleCount <= 1),
                            onCheckedChange = { onSetShelfVisible(id, it) },
                            colors = SwitchDefaults.colors(checkedTrackColor = palette.accent)
                        )
                    }
                }
            }
        }
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(palette.obsidianBg),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 180.dp),
        verticalArrangement = Arrangement.spacedBy(22.dp)
    ) {
        // Editorial Header + Quick Scan + Live Lokal Link Pill
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = greeting,
                        style = MaterialTheme.typography.headlineLarge,
                        color = palette.textPrimary
                    )
                    Spacer(Modifier.height(4.dp))
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .background(palette.surfaceCard)
                                .border(1.dp, palette.cardBorderTop, RoundedCornerShape(50))
                                .padding(horizontal = 10.dp, vertical = 4.dp)
                        ) {
                            Text(
                                text = if (losslessCount > 0) "${state.tracks.size} songs · $losslessCount lossless"
                                else "${state.tracks.size} local songs",
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = palette.textSecondary
                            )
                        }
                    }
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    // Customize shelves
                    Box(
                        modifier = Modifier
                            .size(38.dp)
                            .clip(CircleShape)
                            .background(palette.surfaceCard)
                            .border(1.dp, palette.cardBorderTop, CircleShape)
                            .clickable { showShelfSheet = true },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.Tune,
                            contentDescription = "Customize shelves",
                            tint = palette.textSecondary,
                            modifier = Modifier.size(18.dp)
                        )
                    }

                    // Quick Scan button
                    Box(
                        modifier = Modifier
                            .size(38.dp)
                            .clip(CircleShape)
                            .background(palette.surfaceCard)
                            .border(1.dp, palette.cardBorderTop, CircleShape)
                            .clickable(onClick = onScanLibrary),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.Refresh,
                            contentDescription = "Quick Scan",
                            tint = if (state.isScanning) palette.accent else palette.textSecondary,
                            modifier = Modifier.size(18.dp)
                        )
                    }

                    // Live Lokal Link Pill (glows when Desktop is discovered or connected)
                    Row(
                        modifier = Modifier
                            .liquidGlass(
                                cornerRadius = 50.dp,
                                highlightColor = when {
                                    desktopConnected -> palette.success
                                    desktopDiscovered -> palette.accent
                                    else -> null
                                }
                            )
                            .clickable(onClick = onOpenDevices)
                            .padding(horizontal = 12.dp, vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(8.dp)
                                .clip(CircleShape)
                                .background(
                                    when {
                                        desktopConnected -> palette.success
                                        desktopDiscovered -> palette.accent
                                        else -> palette.textMuted
                                    }
                                )
                        )
                        Icon(
                            imageVector = Icons.Default.Devices,
                            contentDescription = "Lokal Link",
                            tint = if (desktopConnected || desktopDiscovered) palette.textPrimary else palette.textSecondary,
                            modifier = Modifier.size(15.dp)
                        )
                        Text(
                            text = when {
                                desktopConnected -> state.remoteState.deviceName.take(10)
                                desktopDiscovered -> "${state.discoveredDevices.size} LAN"
                                else -> "Link"
                            },
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            color = palette.textPrimary,
                            maxLines = 1
                        )
                    }
                }
            }
        }

        // Empty Library Onboarding Card OR Hero "Continue Listening / Smart Shuffle All" Banner
        if (state.tracks.isEmpty()) {
            item {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .obsidianCard(cornerRadius = 26.dp, highlightAccent = true)
                        .background(
                            Brush.radialGradient(
                                colors = listOf(palette.accent.copy(alpha = 0.16f), Color.Transparent),
                                radius = 700f
                            )
                        )
                        .padding(22.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(46.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(palette.accent.copy(alpha = 0.16f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.LibraryMusic,
                            contentDescription = null,
                            tint = palette.accent,
                            modifier = Modifier.size(26.dp)
                        )
                    }
                    Text(
                        text = "Index Your Local Library",
                        style = MaterialTheme.typography.headlineMedium,
                        color = palette.textPrimary
                    )
                    Text(
                        text = "Scan FLAC, ALAC, WAV, MP3 & AAC tracks into the zero-GC Rust SQLite library, or pair with Lokal Desktop over Wi-Fi.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = palette.textSecondary
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Button(
                            onClick = onScanLibrary,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = palette.accent,
                                contentColor = Color(0xFF0A0A0F)
                            ),
                            shape = RoundedCornerShape(50)
                        ) {
                            Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(17.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(if (state.isScanning) "Scanning…" else "Scan Music", fontWeight = FontWeight.Bold)
                        }
                        OutlinedButton(
                            onClick = onOpenDevices,
                            shape = RoundedCornerShape(50)
                        ) {
                            Text("Lokal Link", color = palette.textPrimary)
                        }
                    }
                    state.scanStatus?.let {
                        Text(text = it, style = MaterialTheme.typography.bodyMedium, color = palette.secondaryAccent)
                    }
                }
            }
        } else {
            // Hero Banner Card with Adaptive Ambient Glow Backdrop
            item {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .obsidianCard(cornerRadius = 26.dp, highlightAccent = true, accentOverride = heroAmbient)
                ) {
                    // Full-bleed blurred/dimmed artwork backdrop + ambient radial halo
                    if (!heroTrack?.artworkUri.isNullOrBlank()) {
                        AsyncImage(
                            model = heroTrack?.artworkUri,
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            alpha = 0.24f,
                            modifier = Modifier.matchParentSize()
                        )
                    }
                    Box(
                        modifier = Modifier
                            .matchParentSize()
                            .background(
                                Brush.radialGradient(
                                    colors = listOf(heroAmbient.copy(alpha = 0.32f), Color.Transparent),
                                    radius = 750f
                                )
                            )
                    )
                    Box(
                        modifier = Modifier
                            .matchParentSize()
                            .background(
                                Brush.verticalGradient(
                                    listOf(
                                        Color(0x330A0A0F),
                                        Color(0xE60A0A0F)
                                    )
                                )
                            )
                    )

                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(20.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(14.dp)
                        ) {
                            TrackArtwork(
                                artworkUri = heroTrack?.artworkUri,
                                size = 76.dp,
                                cornerRadius = 18.dp,
                                seed = heroTrack?.let { "${it.artist}:${it.album}" }
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = if (state.currentTrack != null) "NOW LISTENING" else "CONTINUE LISTENING",
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.ExtraBold,
                                    letterSpacing = 1.2.sp,
                                    color = palette.accent
                                )
                                Spacer(Modifier.height(3.dp))
                                Text(
                                    text = heroTrack?.title ?: "Your Music",
                                    style = MaterialTheme.typography.headlineMedium,
                                    color = palette.textPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = heroTrack?.let { "${it.artist} · ${it.album}" } ?: "${state.tracks.size} tracks ready",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = palette.textSecondary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Button(
                                onClick = onResumeOrPlay,
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = palette.accent,
                                    contentColor = Color(0xFF0A0A0F)
                                ),
                                shape = RoundedCornerShape(50),
                                contentPadding = PaddingValues(horizontal = 18.dp, vertical = 11.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(
                                    imageVector = if (state.isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                                    contentDescription = null,
                                    modifier = Modifier.size(19.dp)
                                )
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    text = if (state.isPlaying) "Pause" else "Resume",
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 14.sp
                                )
                            }
                            Box(
                                modifier = Modifier
                                    .weight(1.15f)
                                    .clip(RoundedCornerShape(50))
                                    .background(Color.White.copy(alpha = 0.09f))
                                    .border(1.dp, Color.White.copy(alpha = 0.16f), RoundedCornerShape(50))
                                    .clickable(onClick = onSmartShuffleAll)
                                    .padding(horizontal = 16.dp, vertical = 11.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Shuffle,
                                        contentDescription = null,
                                        tint = palette.accent,
                                        modifier = Modifier.size(17.dp)
                                    )
                                    Text(
                                        text = "Smart Shuffle",
                                        color = palette.textPrimary,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 14.sp,
                                        maxLines = 1
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // Personal Mixes Horizontal Carousel
        if (state.smartMixes.isNotEmpty() && "mixes" !in state.hiddenShelves) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Personal Mixes",
                            style = MaterialTheme.typography.titleLarge,
                            color = palette.textPrimary
                        )
                        Text(
                            text = "CURATED LOCALLY",
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 1.sp,
                            color = palette.textMuted
                        )
                    }
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        items(state.smartMixes, key = { it.id }) { mix ->
                            EditorialMixCard(
                                mix = mix,
                                onPlay = { onPlayTracks(mix.tracks, 0, mix.title) }
                            )
                        }
                    }
                }
            }
        }

        // Recently Played Horizontal Shelf
        if (state.recentlyPlayed.isNotEmpty() && "recent" !in state.hiddenShelves) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(
                        text = "Recently Played",
                        style = MaterialTheme.typography.titleLarge,
                        color = palette.textPrimary
                    )
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        items(state.recentlyPlayed.take(12), key = { it.id }) { track ->
                            val idx = state.recentlyPlayed.indexOf(track).coerceAtLeast(0)
                            Column(
                                modifier = Modifier
                                    .width(138.dp)
                                    .obsidianCard(cornerRadius = 18.dp)
                                    .clickable { onPlayTracks(state.recentlyPlayed, idx, "Recently Played") }
                                    .padding(10.dp)
                            ) {
                                TrackArtwork(
                                    artworkUri = track.artworkUri,
                                    size = 118.dp,
                                    cornerRadius = 14.dp,
                                    seed = "${track.artist}:${track.album}"
                                )
                                Spacer(Modifier.height(9.dp))
                                Text(
                                    text = track.title,
                                    color = palette.textPrimary,
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = track.artist,
                                    color = palette.textSecondary,
                                    fontSize = 12.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Spacer(Modifier.height(5.dp))
                                QualityBadge(tier = track.qualityTier)
                            }
                        }
                    }
                }
            }
        }

        // Quick Stats Strip (tap opens Recap)
        if ("recap" !in state.hiddenShelves) item {
            val recap = state.recap
            val topArtist = recap.topArtists.firstOrNull()?.artist ?: "Start listening"
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .obsidianCard(cornerRadius = 20.dp)
                    .clickable(onClick = onOpenRecap)
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(palette.accent.copy(alpha = 0.14f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.Insights,
                            contentDescription = null,
                            tint = palette.accent,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "${"%.0f".format(recap.totalListeningMinutes)} min listened · ${recap.totalPlays} plays",
                            style = MaterialTheme.typography.titleMedium,
                            color = palette.textPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "Top artist: $topArtist",
                            style = MaterialTheme.typography.bodyMedium,
                            color = palette.textSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                Icon(
                    imageVector = Icons.Default.ChevronRight,
                    contentDescription = "Open Recap",
                    tint = palette.textSecondary
                )
            }
        }
    }
}

@Composable
private fun EditorialMixCard(
    mix: SmartMix,
    onPlay: () -> Unit
) {
    val palette = LocalLokalPalette.current
    val mixAccent = when (mix.id) {
        "mix_lossless" -> palette.losslessCyan
        "mix_favorites" -> palette.accent
        "mix_rediscover" -> Color(0xFFFF7EB3)
        else -> Color(0xFF9B6DFF)
    }
    val coverUri = mix.tracks.firstOrNull { !it.artworkUri.isNullOrBlank() }?.artworkUri

    Box(
        modifier = Modifier
            .width(194.dp)
            .height(210.dp)
            .obsidianCard(cornerRadius = 22.dp, highlightAccent = mix.id == "mix_lossless", accentOverride = mixAccent)
            .clickable(onClick = onPlay)
    ) {
        if (!coverUri.isNullOrBlank()) {
            AsyncImage(
                model = coverUri,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                alpha = 0.35f,
                modifier = Modifier.matchParentSize()
            )
        }
        Box(
            modifier = Modifier
                .matchParentSize()
                .background(
                    Brush.linearGradient(
                        listOf(
                            mixAccent.copy(alpha = 0.28f),
                            Color(0xBB101018),
                            Color(0xF50A0A0F)
                        )
                    )
                )
        )
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(16.dp),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(mixAccent.copy(alpha = 0.18f))
                        .border(0.75.dp, mixAccent.copy(alpha = 0.45f), RoundedCornerShape(50))
                        .padding(horizontal = 8.dp, vertical = 3.dp)
                ) {
                    Text(
                        text = "${mix.tracks.size} TRACKS",
                        fontSize = 9.sp,
                        fontWeight = FontWeight.ExtraBold,
                        letterSpacing = 0.7.sp,
                        color = mixAccent
                    )
                }
                Icon(
                    imageVector = when (mix.id) {
                        "mix_lossless" -> Icons.Default.HighQuality
                        "mix_favorites" -> Icons.Default.LocalFireDepartment
                        "mix_rediscover" -> Icons.Default.AutoAwesome
                        else -> Icons.Default.NewReleases
                    },
                    contentDescription = null,
                    tint = mixAccent,
                    modifier = Modifier.size(18.dp)
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Bottom
            ) {
                Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                    Text(
                        text = mix.title,
                        style = MaterialTheme.typography.titleLarge,
                        color = palette.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = mix.subtitle,
                        fontSize = 11.sp,
                        color = palette.textSecondary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Box(
                    modifier = Modifier
                        .size(38.dp)
                        .clip(CircleShape)
                        .background(palette.accent),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.PlayArrow,
                        contentDescription = "Play mix",
                        tint = Color(0xFF0A0A0F),
                        modifier = Modifier.size(22.dp)
                    )
                }
            }
        }
    }
}
