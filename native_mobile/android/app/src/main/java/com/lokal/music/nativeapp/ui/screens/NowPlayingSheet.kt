package com.lokal.music.nativeapp.ui.screens

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lokal.music.nativeapp.audio.LokalUiState
import com.lokal.music.nativeapp.audio.PlayerController
import com.lokal.music.nativeapp.audio.formatTimeMs
import com.lokal.music.nativeapp.model.RepeatMode
import com.lokal.music.nativeapp.model.SignalPathVerdict
import com.lokal.music.nativeapp.ui.components.QualityBadge
import com.lokal.music.nativeapp.ui.components.TrackArtwork
import com.lokal.music.nativeapp.ui.theme.LocalLokalPalette
import com.lokal.music.nativeapp.ui.theme.obsidianGlassCard

@Composable
fun FloatingMiniPlayer(
    state: LokalUiState,
    onExpand: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onNext: () -> Unit,
    modifier: Modifier = Modifier
) {
    val track = state.currentTrack ?: return
    val palette = LocalLokalPalette.current
    val progress = if (state.durationMs > 0L) {
        (state.positionMs.toFloat() / state.durationMs.toFloat()).coerceIn(0f, 1f)
    } else 0f

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp)
            .obsidianGlassCard(cornerRadius = 20.dp, highlightAccent = state.isPlaying)
            .clickable(onClick = onExpand)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            TrackArtwork(track.artworkUri, size = 44.dp, cornerRadius = 10.dp)
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = track.title,
                    color = palette.textPrimary,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "${track.artist} • ${track.qualityTier}",
                    color = palette.textSecondary,
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            IconButton(onClick = onTogglePlayPause) {
                Icon(
                    imageVector = if (state.isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                    contentDescription = "Play/Pause",
                    tint = palette.accent,
                    modifier = Modifier.size(28.dp)
                )
            }
            IconButton(onClick = onNext) {
                Icon(
                    imageVector = Icons.Default.SkipNext,
                    contentDescription = "Next",
                    tint = palette.textPrimary,
                    modifier = Modifier.size(24.dp)
                )
            }
        }
        LinearProgressIndicator(
            progress = { progress },
            modifier = Modifier
                .fillMaxWidth()
                .height(2.5.dp),
            color = palette.accent,
            trackColor = Color.White.copy(alpha = 0.08f)
        )
    }
}

@Composable
fun NowPlayingFullSheet(
    state: LokalUiState,
    controller: PlayerController,
    onCollapse: () -> Unit,
    onOpenDevices: () -> Unit
) {
    val palette = LocalLokalPalette.current
    val track = state.currentTrack
    var activeTab by remember { mutableIntStateOf(0) } // 0 = Player, 1 = Lyrics, 2 = Queue, 3 = Signal Path
    var showEqDialog by remember { mutableStateOf(false) }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    listOf(
                        palette.accent.copy(alpha = 0.16f),
                        palette.obsidianBg,
                        palette.obsidianBg
                    )
                )
            )
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 20.dp)
        ) {
            // Top Bar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 10.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onCollapse) {
                    Icon(Icons.Default.KeyboardArrowDown, contentDescription = "Collapse", tint = palette.textPrimary, modifier = Modifier.size(30.dp))
                }
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("NOW PLAYING", style = MaterialTheme.typography.labelMedium, color = palette.accent)
                    Text(
                        text = if (track?.isRemoteStream == true) "Lokal Link Handoff Stream" else "Local Device",
                        style = MaterialTheme.typography.bodyMedium,
                        color = palette.textSecondary
                    )
                }
                Row {
                    IconButton(onClick = { showEqDialog = true }) {
                        Icon(
                            Icons.Default.GraphicEq,
                            contentDescription = "10-Band EQ",
                            tint = if (state.eqEnabled) palette.accent else palette.textSecondary
                        )
                    }
                    IconButton(onClick = {
                        onCollapse()
                        onOpenDevices()
                    }) {
                        Icon(
                            Icons.Default.Devices,
                            contentDescription = "Devices & Handoff",
                            tint = if (state.remoteState.connected) palette.success else palette.textSecondary
                        )
                    }
                }
            }

            // Tab Pills
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally)
            ) {
                listOf("Player", "Lyrics", "Queue", "Signal").forEachIndexed { idx, label ->
                    FilterChip(
                        selected = activeTab == idx,
                        onClick = { activeTab = idx },
                        label = { Text(label, fontSize = 12.sp, fontWeight = FontWeight.SemiBold) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = palette.accent,
                            selectedLabelColor = Color(0xFF0D0D12),
                            containerColor = palette.surfaceElevated,
                            labelColor = palette.textSecondary
                        )
                    )
                }
            }

            Spacer(Modifier.height(12.dp))

            if (track == null) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text("No track playing", color = palette.textSecondary)
                }
            } else {
                when (activeTab) {
                    0 -> PlayerMainTab(state = state, controller = controller)
                    1 -> SyncedLyricsTab(state = state, controller = controller)
                    2 -> UpNextQueueTab(state = state, controller = controller)
                    else -> SignalPathTab(verdict = state.signalPath)
                }
            }
        }
    }

    if (showEqDialog) {
        EqBottomDialog(
            state = state,
            controller = controller,
            onDismiss = { showEqDialog = false }
        )
    }
}

@Composable
private fun PlayerMainTab(
    state: LokalUiState,
    controller: PlayerController
) {
    val palette = LocalLokalPalette.current
    val track = state.currentTrack ?: return
    var draggingPos by remember(track.id) { mutableStateOf<Float?>(null) }
    val duration = state.durationMs.coerceAtLeast(1L)
    val sliderVal = draggingPos ?: (state.positionMs.toFloat() / duration.toFloat()).coerceIn(0f, 1f)

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState()),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Spacer(Modifier.height(10.dp))
        // Artwork with ambient radial halo
        Box(
            modifier = Modifier
                .size(292.dp)
                .background(
                    Brush.radialGradient(
                        listOf(palette.accent.copy(alpha = 0.25f), Color.Transparent)
                    )
                ),
            contentAlignment = Alignment.Center
        ) {
            TrackArtwork(track.artworkUri, size = 264.dp, cornerRadius = 26.dp)
        }

        Spacer(Modifier.height(22.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = track.title,
                    style = MaterialTheme.typography.headlineMedium,
                    color = palette.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = "${track.artist} • ${track.album}",
                    style = MaterialTheme.typography.bodyLarge,
                    color = palette.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            IconButton(onClick = { controller.toggleLike(track.id) }) {
                Icon(
                    imageVector = if (track.liked) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
                    contentDescription = "Like",
                    tint = if (track.liked) palette.accent else palette.textSecondary,
                    modifier = Modifier.size(26.dp)
                )
            }
        }

        Spacer(Modifier.height(10.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            QualityBadge(track.qualityTier)
            state.signalPath?.let { sp ->
                Text(
                    text = sp.verdictTitle,
                    style = MaterialTheme.typography.labelMedium,
                    color = palette.warning
                )
            }
        }

        Spacer(Modifier.height(14.dp))
        Slider(
            value = sliderVal,
            onValueChange = { draggingPos = it },
            onValueChangeFinished = {
                draggingPos?.let { controller.seekTo((it * duration).toLong()) }
                draggingPos = null
            },
            colors = SliderDefaults.colors(
                thumbColor = palette.accent,
                activeTrackColor = palette.accent,
                inactiveTrackColor = Color.White.copy(alpha = 0.16f)
            )
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(formatTimeMs((sliderVal * duration).toLong()), style = MaterialTheme.typography.bodyMedium, color = palette.textSecondary)
            Text(formatTimeMs(state.durationMs), style = MaterialTheme.typography.bodyMedium, color = palette.textSecondary)
        }

        Spacer(Modifier.height(14.dp))
        // Transport controls
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = { controller.toggleShuffle() }) {
                Icon(
                    Icons.Default.Shuffle,
                    contentDescription = "Shuffle",
                    tint = if (state.shuffleEnabled) palette.accent else palette.textSecondary
                )
            }
            IconButton(onClick = { controller.previousTrack() }, modifier = Modifier.size(48.dp)) {
                Icon(Icons.Default.SkipPrevious, contentDescription = "Previous", tint = palette.textPrimary, modifier = Modifier.size(34.dp))
            }
            Box(
                modifier = Modifier
                    .size(68.dp)
                    .clip(CircleShape)
                    .background(palette.accent)
                    .clickable { controller.togglePlayPause() },
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = if (state.isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                    contentDescription = "Play/Pause",
                    tint = Color(0xFF0D0D12),
                    modifier = Modifier.size(38.dp)
                )
            }
            IconButton(onClick = { controller.nextTrack() }, modifier = Modifier.size(48.dp)) {
                Icon(Icons.Default.SkipNext, contentDescription = "Next", tint = palette.textPrimary, modifier = Modifier.size(34.dp))
            }
            IconButton(onClick = { controller.cycleRepeat() }) {
                Icon(
                    imageVector = if (state.repeatMode == RepeatMode.ONE) Icons.Default.RepeatOne else Icons.Default.Repeat,
                    contentDescription = "Repeat",
                    tint = if (state.repeatMode != RepeatMode.OFF) palette.accent else palette.textSecondary
                )
            }
        }

        // Quick Handoff Send button if connected to Desktop
        if (state.remoteState.connected) {
            Spacer(Modifier.height(18.dp))
            OutlinedButton(
                onClick = { controller.handoffPushToDesktop() },
                enabled = !state.isHandoffBusy,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(Icons.Default.DesktopMac, contentDescription = null, tint = palette.secondaryAccent, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("Send Playback to ${state.remoteState.deviceName}", color = palette.textPrimary)
            }
        }
        Spacer(Modifier.height(24.dp))
    }
}

@Composable
private fun SyncedLyricsTab(
    state: LokalUiState,
    controller: PlayerController
) {
    val palette = LocalLokalPalette.current
    val doc = state.lyricsDocument
    val listState = rememberLazyListState()

    LaunchedEffect(state.activeLyricLineIndex) {
        val idx = state.activeLyricLineIndex
        if (idx != null && idx >= 0 && doc != null && idx < doc.lines.size) {
            listState.animateScrollToItem((idx - 2).coerceAtLeast(0))
        }
    }

    if (state.lyricsLoading) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            CircularProgressIndicator(color = palette.accent)
        }
        return
    }

    if (doc == null || (doc.lines.isEmpty() && doc.plainText.isBlank())) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(24.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Icon(Icons.Default.Lyrics, contentDescription = null, tint = palette.textSecondary, modifier = Modifier.size(44.dp))
            Spacer(Modifier.height(12.dp))
            Text("No cached lyrics for this track", style = MaterialTheme.typography.titleMedium, color = palette.textPrimary)
            Spacer(Modifier.height(6.dp))
            Text(
                "Online lyrics lookup (BetterLyrics TTML / LyricsPlus / LRCLIB) is opt-in and cached locally in Rust SQLite.",
                style = MaterialTheme.typography.bodyMedium,
                color = palette.textSecondary,
                textAlign = TextAlign.Center
            )
            Spacer(Modifier.height(16.dp))
            Button(
                onClick = { state.currentTrack?.let { controller.loadLyricsForTrack(it, forceNetwork = true) } },
                colors = ButtonDefaults.buttonColors(containerColor = palette.accent, contentColor = Color(0xFF0D0D12)),
                shape = RoundedCornerShape(14.dp)
            ) {
                Text("Fetch Synced Lyrics Now", fontWeight = FontWeight.Bold)
            }
        }
        return
    }

    Column(modifier = Modifier.fillMaxSize()) {
        Text(
            text = "Provider: ${doc.provider} • ${if (doc.wordSynced) "Word-Synced" else if (doc.synced) "Line-Synced" else "Plain"}",
            style = MaterialTheme.typography.labelMedium,
            color = palette.secondaryAccent,
            modifier = Modifier.padding(bottom = 8.dp)
        )
        if (doc.lines.isNotEmpty()) {
            LazyColumn(
                state = listState,
                contentPadding = PaddingValues(vertical = 28.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                itemsIndexed(doc.lines) { idx, line ->
                    val isCurrent = idx == state.activeLyricLineIndex
                    val color by animateColorAsState(
                        if (isCurrent) palette.accent else palette.textSecondary.copy(alpha = 0.65f),
                        label = "lyricColor"
                    )
                    Text(
                        text = line.text,
                        color = color,
                        fontSize = if (isCurrent) 22.sp else 17.sp,
                        fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Medium,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .clickable { controller.seekTo(line.startMs) }
                            .padding(vertical = 4.dp)
                    )
                }
            }
        } else {
            Text(
                text = doc.plainText,
                color = palette.textPrimary,
                style = MaterialTheme.typography.bodyLarge,
                modifier = Modifier.verticalScroll(rememberScrollState())
            )
        }
    }
}

@Composable
private fun UpNextQueueTab(
    state: LokalUiState,
    controller: PlayerController
) {
    val palette = LocalLokalPalette.current
    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("Up Next (${state.queue.size})", style = MaterialTheme.typography.titleMedium, color = palette.textPrimary)
            TextButton(onClick = { controller.clearQueue() }) {
                Text("Clear", color = palette.danger)
            }
        }
        LazyColumn(
            contentPadding = PaddingValues(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            itemsIndexed(state.queue) { idx, track ->
                val isCurrent = idx == state.currentIndex
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .obsidianGlassCard(cornerRadius = 14.dp, highlightAccent = isCurrent)
                        .clickable { controller.jumpToQueueIndex(idx) }
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TrackArtwork(track.artworkUri, size = 40.dp, cornerRadius = 8.dp)
                    Spacer(Modifier.width(10.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            track.title,
                            color = if (isCurrent) palette.accent else palette.textPrimary,
                            style = MaterialTheme.typography.bodyLarge,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            track.artist,
                            color = palette.textSecondary,
                            style = MaterialTheme.typography.bodyMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    IconButton(onClick = { controller.removeFromQueue(idx) }) {
                        Icon(Icons.Default.Close, contentDescription = "Remove", tint = palette.textSecondary, modifier = Modifier.size(18.dp))
                    }
                }
            }
        }
    }
}

@Composable
private fun SignalPathTab(verdict: SignalPathVerdict?) {
    val palette = LocalLokalPalette.current
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        if (verdict == null) {
            Text("Play a track to inspect the honest audio signal path.", color = palette.textSecondary)
            return
        }
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .obsidianGlassCard(cornerRadius = 20.dp, highlightAccent = false)
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Text(
                text = verdict.verdictTitle,
                style = MaterialTheme.typography.titleLarge,
                color = if (verdict.isBitPerfect) palette.success else palette.warning
            )
            Text(verdict.verdictDetail, style = MaterialTheme.typography.bodyMedium, color = palette.textSecondary)
            Text(
                text = "Bit-Perfect Claim: ${if (verdict.isBitPerfect) "Verified Exclusive" else "NO — Honest OS Mixer / DSP Path"}",
                style = MaterialTheme.typography.labelMedium,
                color = palette.textPrimary
            )
        }

        verdict.stages.forEachIndexed { idx, stage ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .obsidianGlassCard(cornerRadius = 16.dp)
                    .padding(14.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(28.dp)
                        .clip(CircleShape)
                        .background(if (stage.altersSignal) palette.warning.copy(alpha = 0.2f) else palette.accent.copy(alpha = 0.2f)),
                    contentAlignment = Alignment.Center
                ) {
                    Text("${idx + 1}", color = if (stage.altersSignal) palette.warning else palette.accent, fontWeight = FontWeight.Bold)
                }
                Spacer(Modifier.width(12.dp))
                Column {
                    Text(stage.title, style = MaterialTheme.typography.titleMedium, color = palette.textPrimary)
                    Text(stage.detail, style = MaterialTheme.typography.bodyMedium, color = palette.textSecondary)
                }
            }
        }

        verdict.warnings.forEach { warn ->
            Text("• $warn", style = MaterialTheme.typography.bodyMedium, color = palette.warning)
        }
    }
}

@Composable
private fun EqBottomDialog(
    state: LokalUiState,
    controller: PlayerController,
    onDismiss: () -> Unit
) {
    val palette = LocalLokalPalette.current
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Color(0xFF14141E),
        title = {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("10-Band EQ (DSP)", color = palette.textPrimary)
                Switch(checked = state.eqEnabled, onCheckedChange = { controller.setEqEnabled(it) })
            }
        },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    "Note: Enabling EQ processes audio via Android DSP (non-bit-perfect).",
                    style = MaterialTheme.typography.bodyMedium,
                    color = palette.warning
                )
                // Presets
                state.eqCatalog.presets.chunked(2).forEach { rowPresets ->
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        rowPresets.forEach { preset ->
                            FilterChip(
                                selected = state.activeEqPresetId == preset.id,
                                onClick = { controller.selectEqPreset(preset) },
                                label = { Text(preset.name, maxLines = 1) },
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }
                // 10 Band sliders
                state.eqCatalog.bands.forEach { band ->
                    val gain = state.customEqGainsDb.getOrElse(band.index) { 0f }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(band.label, color = palette.textSecondary, modifier = Modifier.width(38.dp), fontSize = 11.sp)
                        Slider(
                            value = gain,
                            onValueChange = { controller.setEqBandGain(band.index, it) },
                            valueRange = -12f..12f,
                            modifier = Modifier.weight(1f)
                        )
                        Text("%+.1f".format(gain), color = palette.accent, modifier = Modifier.width(42.dp), fontSize = 11.sp)
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Done", color = palette.accent) }
        }
    )
}
