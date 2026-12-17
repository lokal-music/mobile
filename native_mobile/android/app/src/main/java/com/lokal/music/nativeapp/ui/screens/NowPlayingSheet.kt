package com.lokal.music.nativeapp.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.*
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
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
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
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
import com.lokal.music.nativeapp.ui.components.FullBleedBlurredBackdrop
import com.lokal.music.nativeapp.ui.components.QualityBadge
import com.lokal.music.nativeapp.ui.components.ResponsiveTrackArtwork
import com.lokal.music.nativeapp.ui.components.RotatingCd
import com.lokal.music.nativeapp.ui.components.TrackArtwork
import com.lokal.music.nativeapp.ui.theme.*
import kotlin.math.abs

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
    val ambient = remember(track.id, palette.accent) {
        ambientColorForSeed("${track.artist}:${track.album}", palette.accent)
    }
    val progress = if (state.durationMs > 0L) {
        (state.positionMs.toFloat() / state.durationMs.toFloat()).coerceIn(0f, 1f)
    } else 0f

    Column(
        modifier = modifier
            .fillMaxWidth()
            .liquidGlass(cornerRadius = 22.dp, highlightColor = if (state.isPlaying) ambient else null)
            .clickable(onClick = onExpand)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 10.dp, end = 6.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            TrackArtwork(
                artworkUri = track.artworkUri,
                size = 44.dp,
                cornerRadius = 11.dp,
                seed = "${track.artist}:${track.album}"
            )
            Spacer(Modifier.width(11.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = track.title,
                    color = palette.textPrimary,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "${track.artist} · ${track.qualityTier}",
                    color = palette.textSecondary,
                    fontSize = 12.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            IconButton(onClick = onTogglePlayPause, modifier = Modifier.size(40.dp)) {
                Icon(
                    imageVector = if (state.isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                    contentDescription = "Play/Pause",
                    tint = palette.accent,
                    modifier = Modifier.size(26.dp)
                )
            }
            IconButton(onClick = onNext, modifier = Modifier.size(38.dp)) {
                Icon(
                    imageVector = Icons.Default.SkipNext,
                    contentDescription = "Next",
                    tint = palette.textPrimary,
                    modifier = Modifier.size(22.dp)
                )
            }
        }
        // Thin live progress bar along bottom edge
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(2.5.dp)
                .background(Color.White.copy(alpha = 0.08f))
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(progress)
                    .fillMaxHeight()
                    .background(palette.accent)
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NowPlayingFullSheet(
    state: LokalUiState,
    controller: PlayerController,
    onCollapse: () -> Unit,
    onOpenDevices: () -> Unit
) {
    val palette = LocalLokalPalette.current
    val track = state.currentTrack
    var stageMode by remember { mutableIntStateOf(0) } // 0 = Cover, 1 = Lyrics, 2 = Up Next
    var immersiveCover by remember { mutableStateOf(false) }
    var showEqSheet by remember { mutableStateOf(false) }
    var showSignalSheet by remember { mutableStateOf(false) }
    var showSpeedSheet by remember { mutableStateOf(false) }
    var showSleepSheet by remember { mutableStateOf(false) }
    var showMoreMenu by remember { mutableStateOf(false) }
    var spaceMode by remember { mutableStateOf(false) }

    val ambientColor = remember(track?.id, palette.accent) {
        ambientColorForSeed(track?.let { "${it.artist}:${it.album}" }, palette.accent)
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(palette.obsidianBg)
    ) {
        // Continuous edge-to-edge blurred artwork backdrop (never squeezed in the center)
        FullBleedBlurredBackdrop(
            artworkUri = track?.artworkUri,
            ambientColor = ambientColor,
            isPlaying = state.isPlaying,
            modifier = Modifier.fillMaxSize()
        )

        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
        ) {
            // Drag Handle
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 8.dp, bottom = 4.dp),
                contentAlignment = Alignment.Center
            ) {
                Box(
                    modifier = Modifier
                        .width(38.dp)
                        .height(4.dp)
                        .clip(CircleShape)
                        .background(Color.White.copy(alpha = 0.24f))
                        .clickable(onClick = onCollapse)
                )
            }

            // Clean Top Header: Collapse · Playing From + Honest Signal Pill · More Menu
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onCollapse, modifier = Modifier.size(40.dp)) {
                    Icon(
                        Icons.Default.KeyboardArrowDown,
                        contentDescription = "Collapse",
                        tint = palette.textPrimary,
                        modifier = Modifier.size(30.dp)
                    )
                }

                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier.weight(1f)
                ) {
                    Text(
                        text = if (track?.isRemoteStream == true) "PLAYING FROM REMOTE DESKTOP"
                        else if (track != null && track.album.isNotBlank()) "PLAYING FROM ALBUM"
                        else "PLAYING FROM ${state.playingFrom.uppercase()}",
                        fontSize = 10.sp,
                        fontWeight = FontWeight.ExtraBold,
                        letterSpacing = 1.1.sp,
                        color = palette.textSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (track != null) {
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = if (track.album.isNotBlank() && track.isRemoteStream != true) track.album else state.playingFrom,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Bold,
                            color = palette.textPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                IconButton(onClick = onOpenDevices, modifier = Modifier.size(40.dp)) {
                    Icon(
                        Icons.Default.Cast,
                        contentDescription = "Output / Devices",
                        tint = if (state.remoteState.connected) palette.accent else palette.textPrimary,
                        modifier = Modifier.size(22.dp)
                    )
                }

                Box {
                    IconButton(onClick = { showMoreMenu = true }, modifier = Modifier.size(40.dp)) {
                        Icon(
                            Icons.Default.MoreHoriz,
                            contentDescription = "More",
                            tint = palette.textPrimary,
                            modifier = Modifier.size(24.dp)
                        )
                    }
                    DropdownMenu(
                        expanded = showMoreMenu,
                        onDismissRequest = { showMoreMenu = false },
                        containerColor = Color(0xFF1A1A26)
                    ) {
                        DropdownMenuItem(
                            leadingIcon = {
                                Icon(
                                    if (immersiveCover) Icons.Default.CropSquare else Icons.Default.Fullscreen,
                                    null,
                                    tint = palette.accent,
                                    modifier = Modifier.size(18.dp)
                                )
                            },
                            text = {
                                Text(
                                    if (immersiveCover) "Framed Cover Mode" else "Immersive Full-Width Cover",
                                    color = palette.textPrimary
                                )
                            },
                            onClick = {
                                showMoreMenu = false
                                stageMode = 0
                                immersiveCover = !immersiveCover
                            }
                        )
                        DropdownMenuItem(
                            leadingIcon = { Icon(Icons.Default.Album, null, tint = palette.accent, modifier = Modifier.size(18.dp)) },
                            text = {
                                Text(
                                    if (state.rotatingCd) "Rotating CD cover: On" else "Rotating CD cover: Off",
                                    color = palette.textPrimary
                                )
                            },
                            onClick = {
                                showMoreMenu = false
                                stageMode = 0
                                immersiveCover = false
                                controller.setRotatingCd(!state.rotatingCd)
                            }
                        )
                        DropdownMenuItem(
                            leadingIcon = { Icon(Icons.Default.GraphicEq, null, tint = palette.warning, modifier = Modifier.size(18.dp)) },
                            text = { Text("Honest Signal Path Inspector", color = palette.textPrimary) },
                            onClick = {
                                showMoreMenu = false
                                showSignalSheet = true
                            }
                        )
                        DropdownMenuItem(
                            leadingIcon = { Icon(Icons.Default.Lyrics, null, tint = palette.accent, modifier = Modifier.size(18.dp)) },
                            text = { Text("Fetch Online Lyrics", color = palette.textPrimary) },
                            onClick = {
                                showMoreMenu = false
                                stageMode = 1
                                track?.let { controller.loadLyricsForTrack(it, forceNetwork = true) }
                            }
                        )
                        if (state.remoteState.connected && track != null) {
                            DropdownMenuItem(
                                leadingIcon = { Icon(Icons.Default.DesktopMac, null, tint = palette.secondaryAccent, modifier = Modifier.size(18.dp)) },
                                text = { Text("Send to ${state.remoteState.deviceName}", color = palette.textPrimary) },
                                onClick = {
                                    showMoreMenu = false
                                    controller.handoffPushToDesktop()
                                }
                            )
                        }
                    }
                }
            }

            Spacer(Modifier.height(6.dp))

            // 3-Mode Integrated Stage Switcher (Cover · Lyrics · Up Next)
            Row(
                modifier = Modifier
                    .align(Alignment.CenterHorizontally)
                    .liquidGlass(cornerRadius = 50.dp)
                    .padding(4.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                listOf("Cover", "Lyrics", "Up Next").forEachIndexed { idx, label ->
                    val selected = stageMode == idx
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .background(if (selected) palette.accent else Color.Transparent)
                            .clickable { stageMode = idx }
                            .padding(horizontal = 18.dp, vertical = 7.dp)
                    ) {
                        Text(
                            text = label,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            color = if (selected) Color(0xFF0A0A0F) else palette.textSecondary
                        )
                    }
                }
            }

            Spacer(Modifier.height(8.dp))

            if (track == null) {
                Box(modifier = Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                    Text("No track playing", color = palette.textSecondary)
                }
            } else {
                // Active Stage (Cover spans full width; Lyrics & Up Next keep 18.dp side gutters)
                Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                    when (stageMode) {
                        0 -> CoverStageContent(
                            state = state,
                            controller = controller,
                            ambientColor = ambientColor,
                            immersiveCover = immersiveCover,
                            onToggleImmersive = { immersiveCover = !immersiveCover }
                        )
                        1 -> Box(modifier = Modifier.fillMaxSize().padding(horizontal = 18.dp)) {
                            KaraokeLyricsStage(state = state, controller = controller)
                        }
                        else -> Box(modifier = Modifier.fillMaxSize().padding(horizontal = 18.dp)) {
                            UpNextStage(state = state, controller = controller)
                        }
                    }
                }

                // Persistent Transport Deck (Scrubber + Smart Shuffle / Prev / Play / Next / Repeat)
                Box(modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp)) {
                    TransportDeck(state = state, controller = controller)
                }

                Spacer(Modifier.height(10.dp))

                // Pill strip footer: scrollable, fully-rounded pills
                val activeDeviceLabel = if (state.remoteState.connected) {
                    state.remoteState.deviceName.take(10)
                } else {
                    "Output"
                }
                val sleepBadge = state.sleepTimerRemainingSec?.let { "${(it + 59) / 60}m" }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 18.dp)
                        .padding(bottom = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    QuickActionPill(
                        icon = Icons.Default.Lyrics,
                        label = "Lyrics",
                        active = stageMode == 1,
                        onClick = {
                            stageMode = if (stageMode == 1) 0 else 1
                            if (stageMode == 1 && state.lyricsDocument == null) {
                                track?.let { controller.loadLyricsForTrack(it) }
                            }
                        }
                    )
                    QuickActionPill(
                        icon = Icons.Default.Fullscreen,
                        label = "Space",
                        active = spaceMode,
                        onClick = {
                            if (state.lyricsDocument == null) {
                                track?.let { controller.loadLyricsForTrack(it) }
                            }
                            spaceMode = true
                        }
                    )
                    QuickActionPill(
                        icon = Icons.Default.QueueMusic,
                        label = "Queue",
                        badge = state.queue.size.takeIf { it > 0 }?.toString(),
                        active = stageMode == 2,
                        onClick = { stageMode = if (stageMode == 2) 0 else 2 }
                    )
                    QuickActionPill(
                        icon = Icons.Default.GraphicEq,
                        label = if (state.eqEnabled) "EQ On" else "EQ",
                        active = state.eqEnabled,
                        onClick = { showEqSheet = true }
                    )
                    QuickActionPill(
                        icon = Icons.Default.Speed,
                        label = "${"%.2g".format(state.playbackSpeed)}×",
                        active = abs(state.playbackSpeed - 1.0f) > 0.01f,
                        onClick = { showSpeedSheet = true }
                    )
                    QuickActionPill(
                        icon = Icons.Default.Bedtime,
                        label = sleepBadge ?: "Sleep",
                        active = sleepBadge != null,
                        onClick = { showSleepSheet = true }
                    )
                    QuickActionPill(
                        icon = Icons.Default.Insights,
                        label = "Signal",
                        active = state.signalPath?.isBitPerfect == true,
                        onClick = { showSignalSheet = true }
                    )
                    QuickActionPill(
                        icon = Icons.Default.Devices,
                        label = activeDeviceLabel,
                        active = state.remoteState.connected,
                        onClick = onOpenDevices
                    )
                }
            }
        }

        // Space Mode: immersive cinema-subtitle lyrics layer
        if (spaceMode && track != null) {
            SpaceModeOverlay(
                state = state,
                controller = controller,
                ambientColor = ambientColor,
                onExit = { spaceMode = false }
            )
        }
    }

    // 10-Band Visual Graphic EQ Modal Sheet
    if (showEqSheet) {
        ModalBottomSheet(
            onDismissRequest = { showEqSheet = false },
            containerColor = Color(0xFF101018),
            dragHandle = { BottomSheetDefaults.DragHandle(color = Color.White.copy(alpha = 0.25f)) }
        ) {
            GraphicEqSheetContent(state = state, controller = controller)
        }
    }

    // Honest Signal Path Inspector Modal Sheet
    if (showSignalSheet) {
        ModalBottomSheet(
            onDismissRequest = { showSignalSheet = false },
            containerColor = Color(0xFF101018),
            dragHandle = { BottomSheetDefaults.DragHandle(color = Color.White.copy(alpha = 0.25f)) }
        ) {
            SignalPathInspectorContent(verdict = state.signalPath)
        }
    }

    // Playback Speed Selector Sheet
    if (showSpeedSheet) {
        ModalBottomSheet(
            onDismissRequest = { showSpeedSheet = false },
            containerColor = Color(0xFF101018),
            dragHandle = { BottomSheetDefaults.DragHandle(color = Color.White.copy(alpha = 0.25f)) }
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Text("Playback Speed", style = MaterialTheme.typography.titleLarge, color = palette.textPrimary)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    listOf(0.5f, 0.75f, 1.0f, 1.25f, 1.5f, 2.0f).forEach { spd ->
                        val selected = abs(state.playbackSpeed - spd) < 0.01f
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(14.dp))
                                .background(if (selected) palette.accent else palette.surfaceCard)
                                .border(1.dp, if (selected) palette.accent else palette.cardBorderTop, RoundedCornerShape(14.dp))
                                .clickable {
                                    controller.setPlaybackSpeed(spd)
                                    showSpeedSheet = false
                                }
                                .padding(vertical = 12.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                "${"%.2g".format(spd)}×",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                color = if (selected) Color(0xFF0A0A0F) else palette.textPrimary
                            )
                        }
                    }
                }
                Spacer(Modifier.height(16.dp))
            }
        }
    }

    // Sleep Timer Selector Sheet
    if (showSleepSheet) {
        ModalBottomSheet(
            onDismissRequest = { showSleepSheet = false },
            containerColor = Color(0xFF101018),
            dragHandle = { BottomSheetDefaults.DragHandle(color = Color.White.copy(alpha = 0.25f)) }
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                val activeText = state.sleepTimerRemainingSec?.let { "Active: ${it / 60}m ${it % 60}s left" } ?: "Timer Off"
                Text("Sleep Timer", style = MaterialTheme.typography.titleLarge, color = palette.textPrimary)
                Text(activeText, style = MaterialTheme.typography.bodyMedium, color = palette.secondaryAccent)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    listOf(null to "Off", 15 to "15m", 30 to "30m", 60 to "60m").forEach { (mins, label) ->
                        val selected = (mins == null && state.sleepTimerRemainingSec == null)
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(14.dp))
                                .background(if (selected) palette.accent else palette.surfaceCard)
                                .border(1.dp, if (selected) palette.accent else palette.cardBorderTop, RoundedCornerShape(14.dp))
                                .clickable {
                                    controller.setSleepTimerMinutes(mins)
                                    showSleepSheet = false
                                }
                                .padding(vertical = 13.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                label,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Bold,
                                color = if (selected) Color(0xFF0A0A0F) else palette.textPrimary
                            )
                        }
                    }
                }
                Spacer(Modifier.height(16.dp))
            }
        }
    }
}

@Composable
private fun CoverStageContent(
    state: LokalUiState,
    controller: PlayerController,
    ambientColor: Color,
    immersiveCover: Boolean,
    onToggleImmersive: () -> Unit
) {
    val palette = LocalLokalPalette.current
    val track = state.currentTrack ?: return
    val artScale by animateFloatAsState(
        targetValue = if (immersiveCover) 1.0f else if (state.isPlaying) 1.0f else 0.94f,
        animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessLow),
        label = "artSpringScale"
    )
    val heartScale by animateFloatAsState(
        targetValue = if (track.liked) 1.16f else 1.0f,
        animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMedium),
        label = "npHeartScale"
    )

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val reservedMetadataHeight = 82.dp
        val maxArtHeight = (maxHeight - reservedMetadataHeight).coerceAtLeast(180.dp)
        // Tight 14.dp side margins in Normal (Framed) mode; full screen width in Immersive mode (never over-zoomed!)
        val framedSide = minOf(maxWidth - 28.dp, maxArtHeight).coerceAtLeast(180.dp)
        val immersiveSide = minOf(maxWidth, maxArtHeight + 10.dp).coerceAtLeast(190.dp)

        Column(
            modifier = Modifier.fillMaxSize(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentAlignment = Alignment.Center
            ) {
                if (immersiveCover) {
                    // Full-width un-cropped 1:1 cover with soft bottom dissolve into the edge-to-edge blurred backdrop
                    ResponsiveTrackArtwork(
                        artworkUri = track.artworkUri,
                        cornerRadius = 0.dp,
                        seed = "${track.artist}:${track.album}",
                        showBorder = false,
                        modifier = Modifier
                            .size(immersiveSide)
                            .clickable(onClick = onToggleImmersive)
                            .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
                            .drawWithContent {
                                drawContent()
                                drawRect(
                                    brush = Brush.verticalGradient(
                                        0.00f to Color.Black,
                                        0.72f to Color.Black,
                                        1.00f to Color.Transparent
                                    ),
                                    blendMode = BlendMode.DstIn
                                )
                            }
                    )
                } else {
                    // Balanced Normal Cover: tight 14.dp side margins, 100% of cover visible, soft colored depth
                    Box(
                        modifier = Modifier
                            .size(framedSide)
                            .scale(artScale)
                            .then(
                                if (state.rotatingCd) Modifier else Modifier.shadow(
                                    elevation = if (state.isPlaying) 26.dp else 10.dp,
                                    shape = RoundedCornerShape(22.dp),
                                    ambientColor = ambientColor,
                                    spotColor = ambientColor
                                )
                            )
                            .clickable(onClick = onToggleImmersive),
                        contentAlignment = Alignment.Center
                    ) {
                        if (state.rotatingCd) {
                            RotatingCd(
                                spinning = state.isPlaying,
                                holeColor = palette.obsidianBg,
                                shadowColor = ambientColor,
                                modifier = Modifier.fillMaxSize()
                            ) {
                                ResponsiveTrackArtwork(
                                    artworkUri = track.artworkUri,
                                    cornerRadius = 0.dp,
                                    seed = "${track.artist}:${track.album}",
                                    showBorder = false,
                                    modifier = Modifier.fillMaxSize()
                                )
                            }
                        } else {
                            ResponsiveTrackArtwork(
                                artworkUri = track.artworkUri,
                                cornerRadius = 22.dp,
                                seed = "${track.artist}:${track.album}",
                                showBorder = true,
                                modifier = Modifier.fillMaxSize()
                            )
                        }
                    }
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 18.dp)
                    .padding(top = 6.dp, bottom = 4.dp),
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
                    Spacer(Modifier.height(3.dp))
                    Text(
                        text = if (track.album.isNotBlank()) "${track.artist} · ${track.album}" else track.artist,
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
                        modifier = Modifier
                            .size(27.dp)
                            .scale(heartScale)
                    )
                }
            }
        }
    }
}

@Composable
private fun TransportDeck(
    state: LokalUiState,
    controller: PlayerController
) {
    val palette = LocalLokalPalette.current
    val track = state.currentTrack ?: return
    var draggingPos by remember(track.id) { mutableStateOf<Float?>(null) }
    val duration = state.durationMs.coerceAtLeast(1L)
    val sliderVal = draggingPos ?: (state.positionMs.toFloat() / duration.toFloat()).coerceIn(0f, 1f)

    Column(modifier = Modifier.fillMaxWidth()) {
        Slider(
            value = sliderVal,
            onValueChange = { draggingPos = it },
            onValueChangeFinished = {
                draggingPos?.let { controller.seekTo((it * duration).toLong()) }
                draggingPos = null
            },
            colors = SliderDefaults.colors(
                thumbColor = palette.textPrimary,
                activeTrackColor = palette.accent,
                inactiveTrackColor = Color.White.copy(alpha = 0.14f)
            )
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .offset(y = (-6).dp),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = formatTimeMs((sliderVal * duration).toLong()),
                style = TabularNumStyle,
                color = palette.textSecondary
            )
            Text(
                text = formatTimeMs(state.durationMs),
                style = TabularNumStyle,
                color = palette.textSecondary
            )
        }

        Spacer(Modifier.height(4.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            // Smart Shuffle toggle with active dot badge
            IconButton(onClick = { controller.toggleShuffle() }) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(
                        Icons.Default.Shuffle,
                        contentDescription = "Smart Shuffle",
                        tint = if (state.shuffleEnabled) palette.accent else palette.textSecondary,
                        modifier = Modifier.size(22.dp)
                    )
                    if (state.shuffleEnabled) {
                        Spacer(Modifier.height(2.dp))
                        Box(Modifier.size(4.dp).clip(CircleShape).background(palette.accent))
                    }
                }
            }

            IconButton(onClick = { controller.previousTrack() }, modifier = Modifier.size(50.dp)) {
                Icon(Icons.Default.SkipPrevious, contentDescription = "Previous", tint = palette.textPrimary, modifier = Modifier.size(34.dp))
            }

            Box(
                modifier = Modifier
                    .size(68.dp)
                    .shadow(14.dp, CircleShape, ambientColor = palette.accent, spotColor = palette.accent)
                    .clip(CircleShape)
                    .background(palette.accent)
                    .clickable { controller.togglePlayPause() },
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = if (state.isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                    contentDescription = "Play/Pause",
                    tint = Color(0xFF0A0A0F),
                    modifier = Modifier.size(36.dp)
                )
            }

            IconButton(onClick = { controller.nextTrack() }, modifier = Modifier.size(50.dp)) {
                Icon(Icons.Default.SkipNext, contentDescription = "Next", tint = palette.textPrimary, modifier = Modifier.size(34.dp))
            }

            IconButton(onClick = { controller.cycleRepeat() }) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(
                        imageVector = if (state.repeatMode == RepeatMode.ONE) Icons.Default.RepeatOne else Icons.Default.Repeat,
                        contentDescription = "Repeat",
                        tint = if (state.repeatMode != RepeatMode.OFF) palette.accent else palette.textSecondary,
                        modifier = Modifier.size(22.dp)
                    )
                    if (state.repeatMode != RepeatMode.OFF) {
                        Spacer(Modifier.height(2.dp))
                        Box(Modifier.size(4.dp).clip(CircleShape).background(palette.accent))
                    }
                }
            }
        }
    }
}

@Composable
private fun KaraokeLyricsStage(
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
            Icon(Icons.Default.Lyrics, contentDescription = null, tint = palette.textMuted, modifier = Modifier.size(46.dp))
            Spacer(Modifier.height(12.dp))
            Text("No lyrics cached yet", style = MaterialTheme.typography.titleLarge, color = palette.textPrimary)
            Spacer(Modifier.height(6.dp))
            Text(
                "Opt-in online lookup checks BetterLyrics TTML, LyricsPlus & LRCLIB and saves locally in Rust SQLite.",
                style = MaterialTheme.typography.bodyMedium,
                color = palette.textSecondary,
                textAlign = TextAlign.Center
            )
            Spacer(Modifier.height(18.dp))
            Button(
                onClick = { state.currentTrack?.let { controller.loadLyricsForTrack(it, forceNetwork = true) } },
                colors = ButtonDefaults.buttonColors(containerColor = palette.accent, contentColor = Color(0xFF0A0A0F)),
                shape = RoundedCornerShape(50)
            ) {
                Text("Fetch Online Lyrics", fontWeight = FontWeight.Bold)
            }
        }
        return
    }

    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "${doc.provider.uppercase()} · ${if (doc.wordSynced) "WORD-SYNCED" else if (doc.synced) "SYNCED" else "PLAIN"}",
                fontSize = 10.sp,
                fontWeight = FontWeight.ExtraBold,
                letterSpacing = 1.sp,
                color = palette.secondaryAccent
            )
            Text(
                text = "Tap any line to seek",
                fontSize = 11.sp,
                color = palette.textMuted
            )
        }

        if (doc.lines.isNotEmpty()) {
            LazyColumn(
                state = listState,
                contentPadding = PaddingValues(vertical = 32.dp),
                verticalArrangement = Arrangement.spacedBy(18.dp)
            ) {
                itemsIndexed(doc.lines) { idx, line ->
                    val isCurrent = idx == state.activeLyricLineIndex
                    val color by animateColorAsState(
                        if (isCurrent) palette.textPrimary else palette.textPrimary.copy(alpha = 0.38f),
                        label = "karaokeColor"
                    )
                    Text(
                        text = line.text,
                        color = color,
                        fontSize = if (isCurrent) 24.sp else 18.sp,
                        lineHeight = if (isCurrent) 31.sp else 24.sp,
                        fontWeight = if (isCurrent) FontWeight.ExtraBold else FontWeight.SemiBold,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .clickable { controller.seekTo(line.startMs) }
                            .padding(vertical = 4.dp, horizontal = 4.dp)
                    )
                }
            }
        } else {
            Text(
                text = doc.plainText,
                color = palette.textPrimary.copy(alpha = 0.9f),
                fontSize = 17.sp,
                lineHeight = 26.sp,
                modifier = Modifier.verticalScroll(rememberScrollState())
            )
        }
    }
}

@Composable
private fun UpNextStage(
    state: LokalUiState,
    controller: PlayerController
) {
    val palette = LocalLokalPalette.current
    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Up Next (${state.queue.size})${if (state.shuffleEnabled) " · Smart Shuffled" else ""}",
                style = MaterialTheme.typography.titleMedium,
                color = palette.textPrimary
            )
            TextButton(onClick = { controller.clearQueue() }) {
                Text("Clear Queue", color = palette.danger, fontWeight = FontWeight.SemiBold)
            }
        }
        LazyColumn(
            contentPadding = PaddingValues(bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            itemsIndexed(state.queue) { idx, track ->
                val isCurrent = idx == state.currentIndex
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .obsidianCard(cornerRadius = 15.dp, highlightAccent = isCurrent)
                        .clickable { controller.jumpToQueueIndex(idx) }
                        .padding(horizontal = 10.dp, vertical = 9.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TrackArtwork(
                        artworkUri = track.artworkUri,
                        size = 42.dp,
                        cornerRadius = 10.dp,
                        seed = "${track.artist}:${track.album}"
                    )
                    Spacer(Modifier.width(10.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            track.title,
                            color = if (isCurrent) palette.accent else palette.textPrimary,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            track.artist,
                            color = palette.textSecondary,
                            fontSize = 12.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    IconButton(onClick = { controller.removeFromQueue(idx) }, modifier = Modifier.size(34.dp)) {
                        Icon(Icons.Default.Close, contentDescription = "Remove", tint = palette.textMuted, modifier = Modifier.size(17.dp))
                    }
                }
            }
        }
    }
}

@Composable
private fun QuickActionPill(
    icon: ImageVector,
    label: String,
    active: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    badge: String? = null
) {
    val palette = LocalLokalPalette.current
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(50))
            .background(if (active) palette.accent.copy(alpha = 0.16f) else Color.White.copy(alpha = 0.06f))
            .border(
                1.dp,
                if (active) palette.accent.copy(alpha = 0.45f) else Color.White.copy(alpha = 0.10f),
                RoundedCornerShape(50)
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 9.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = if (active) palette.accent else palette.textSecondary,
            modifier = Modifier.size(15.dp)
        )
        Spacer(Modifier.width(4.dp))
        Text(
            text = label,
            fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold,
            color = if (active) palette.accent else palette.textPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        if (badge != null) {
            Spacer(Modifier.width(6.dp))
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .background(palette.accent)
                    .padding(horizontal = 6.dp, vertical = 1.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(badge, fontSize = 10.sp, fontWeight = FontWeight.ExtraBold, color = Color(0xFF0A0A0F), maxLines = 1)
            }
        }
    }
}

@Composable
private fun SpaceModeOverlay(
    state: LokalUiState,
    controller: PlayerController,
    ambientColor: Color,
    onExit: () -> Unit
) {
    val palette = LocalLokalPalette.current
    val track = state.currentTrack ?: return
    var controlsVisible by remember { mutableStateOf(true) }
    BackHandler(onBack = onExit)

    val coverScale by animateFloatAsState(
        targetValue = if (state.isPlaying) 1.0f else 0.92f,
        animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessLow),
        label = "spaceCoverScale"
    )
    val playPadWidth by animateDpAsState(
        targetValue = if (state.isPlaying) 104.dp else 78.dp,
        animationSpec = spring(stiffness = Spring.StiffnessMedium),
        label = "spacePlayPadWidth"
    )
    val playPadRadius by animateDpAsState(
        targetValue = if (state.isPlaying) 30.dp else 39.dp,
        label = "spacePlayPadRadius"
    )

    val doc = state.lyricsDocument
    val lines = doc?.lines.orEmpty()
    val activeIdx = state.activeLyricLineIndex?.takeIf { it in lines.indices }
    val activeText = when {
        state.lyricsLoading -> "Loading lyrics…"
        activeIdx != null -> lines[activeIdx].text
        lines.isNotEmpty() -> ""
        else -> track.title
    }
    val nextText = when {
        activeIdx != null -> lines.getOrNull(activeIdx + 1)?.text.orEmpty()
        lines.isNotEmpty() -> lines.firstOrNull()?.text.orEmpty()
        else -> track.artist
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(palette.obsidianBg)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null
            ) { controlsVisible = !controlsVisible }
    ) {
        FullBleedBlurredBackdrop(
            artworkUri = track.artworkUri,
            ambientColor = ambientColor,
            isPlaying = state.isPlaying,
            modifier = Modifier.fillMaxSize()
        )
        Box(modifier = Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.55f)))

        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Box(modifier = Modifier.fillMaxWidth().height(52.dp)) {
                androidx.compose.animation.AnimatedVisibility(
                    visible = controlsVisible,
                    modifier = Modifier.align(Alignment.CenterStart)
                ) {
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .background(Color.White.copy(alpha = 0.10f))
                            .border(1.dp, Color.White.copy(alpha = 0.16f), RoundedCornerShape(50))
                            .clickable(onClick = onExit)
                            .padding(horizontal = 14.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Default.Close, null, tint = palette.textPrimary, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Exit Space", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = palette.textPrimary)
                    }
                }
            }

            Column(
                modifier = Modifier.weight(1f).fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                ResponsiveTrackArtwork(
                    artworkUri = track.artworkUri,
                    cornerRadius = 22.dp,
                    seed = "${track.artist}:${track.album}",
                    showBorder = true,
                    modifier = Modifier
                        .size(168.dp)
                        .scale(coverScale)
                        .shadow(22.dp, RoundedCornerShape(22.dp), ambientColor = ambientColor, spotColor = ambientColor)
                )
                Spacer(Modifier.height(34.dp))
                Text(
                    text = activeText,
                    color = palette.textPrimary,
                    fontSize = 28.sp,
                    lineHeight = 36.sp,
                    fontWeight = FontWeight.ExtraBold,
                    textAlign = TextAlign.Center,
                    maxLines = 4,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(14.dp))
                Text(
                    text = nextText,
                    color = palette.textPrimary.copy(alpha = 0.42f),
                    fontSize = 18.sp,
                    lineHeight = 24.sp,
                    fontWeight = FontWeight.SemiBold,
                    textAlign = TextAlign.Center,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                if (lines.isEmpty() && !state.lyricsLoading) {
                    Spacer(Modifier.height(12.dp))
                    Text(
                        text = "No synced lyrics for this track",
                        color = palette.textMuted,
                        fontSize = 12.sp
                    )
                }
            }

            AnimatedVisibility(visible = controlsVisible) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    val duration = state.durationMs.coerceAtLeast(1L)
                    var dragging by remember(track.id) { mutableStateOf<Float?>(null) }
                    val value = dragging ?: (state.positionMs.toFloat() / duration.toFloat()).coerceIn(0f, 1f)
                    Slider(
                        value = value,
                        onValueChange = { dragging = it },
                        onValueChangeFinished = {
                            dragging?.let { controller.seekTo((it * duration).toLong()) }
                            dragging = null
                        },
                        colors = SliderDefaults.colors(
                            thumbColor = palette.textPrimary,
                            activeTrackColor = palette.accent,
                            inactiveTrackColor = Color.White.copy(alpha = 0.14f)
                        )
                    )
                    Spacer(Modifier.height(6.dp))
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        SpacePad(width = 78.dp, radius = 26.dp, onClick = { controller.previousTrack() }) {
                            Icon(Icons.Default.SkipPrevious, "Previous", tint = palette.textPrimary, modifier = Modifier.size(30.dp))
                        }
                        Box(
                            modifier = Modifier
                                .width(playPadWidth)
                                .height(78.dp)
                                .clip(RoundedCornerShape(playPadRadius))
                                .background(palette.accent)
                                .clickable { controller.togglePlayPause() },
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                if (state.isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                                "Play/Pause",
                                tint = Color(0xFF0A0A0F),
                                modifier = Modifier.size(38.dp)
                            )
                        }
                        SpacePad(width = 78.dp, radius = 26.dp, onClick = { controller.nextTrack() }) {
                            Icon(Icons.Default.SkipNext, "Next", tint = palette.textPrimary, modifier = Modifier.size(30.dp))
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                }
            }
            Text(
                text = "Tap anywhere to hide or reveal controls",
                fontSize = 11.sp,
                color = palette.textMuted,
                modifier = Modifier.padding(bottom = 14.dp)
            )
        }
    }
}

@Composable
private fun SpacePad(
    width: androidx.compose.ui.unit.Dp,
    radius: androidx.compose.ui.unit.Dp,
    onClick: () -> Unit,
    content: @Composable () -> Unit
) {
    Box(
        modifier = Modifier
            .width(width)
            .height(78.dp)
            .clip(RoundedCornerShape(radius))
            .background(Color.White.copy(alpha = 0.10f))
            .border(1.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(radius))
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) { content() }
}

@Composable
private fun GraphicEqSheetContent(
    state: LokalUiState,
    controller: PlayerController
) {
    val palette = LocalLokalPalette.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column {
                Text("10-Band Graphic EQ", style = MaterialTheme.typography.titleLarge, color = palette.textPrimary)
                Text("DSP-processed · Non-Bit-Perfect", fontSize = 12.sp, color = palette.warning)
            }
            Switch(checked = state.eqEnabled, onCheckedChange = { controller.setEqEnabled(it) })
        }

        // Preset chips
        state.eqCatalog.presets.chunked(3).forEach { rowPresets ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                rowPresets.forEach { preset ->
                    val selected = state.activeEqPresetId == preset.id
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(50))
                            .background(if (selected) palette.accent else palette.surfaceCard)
                            .border(1.dp, if (selected) palette.accent else palette.cardBorderTop, RoundedCornerShape(50))
                            .clickable { controller.selectEqPreset(preset) }
                            .padding(vertical = 8.dp, horizontal = 6.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            preset.name,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            color = if (selected) Color(0xFF0A0A0F) else palette.textPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }

        // 10 Band Sliders
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .obsidianCard(cornerRadius = 18.dp)
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            state.eqCatalog.bands.forEach { band ->
                val gain = state.customEqGainsDb.getOrElse(band.index) { 0f }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(band.label, color = palette.textSecondary, modifier = Modifier.width(38.dp), fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                    Slider(
                        value = gain,
                        onValueChange = { controller.setEqBandGain(band.index, it) },
                        valueRange = -12f..12f,
                        modifier = Modifier.weight(1f),
                        colors = SliderDefaults.colors(
                            thumbColor = palette.accent,
                            activeTrackColor = palette.accent,
                            inactiveTrackColor = Color.White.copy(alpha = 0.12f)
                        )
                    )
                    Text(
                        "%+.1f".format(gain),
                        style = TabularNumStyle,
                        color = palette.accent,
                        modifier = Modifier.width(42.dp),
                        textAlign = TextAlign.End
                    )
                }
            }
        }
        Spacer(Modifier.height(20.dp))
    }
}

@Composable
private fun SignalPathInspectorContent(verdict: SignalPathVerdict?) {
    val palette = LocalLokalPalette.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text("Honest Signal Path Inspector", style = MaterialTheme.typography.titleLarge, color = palette.textPrimary)
        if (verdict == null) {
            Text("Play any track to inspect the active audio signal path.", color = palette.textSecondary)
        } else {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .obsidianCard(cornerRadius = 18.dp, highlightAccent = true, accentOverride = if (verdict.isBitPerfect) palette.success else palette.warning)
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = verdict.verdictTitle,
                    style = MaterialTheme.typography.titleMedium,
                    color = if (verdict.isBitPerfect) palette.success else palette.warning
                )
                Text(verdict.verdictDetail, style = MaterialTheme.typography.bodyMedium, color = palette.textSecondary)
                Text(
                    text = "Bit-Perfect: ${if (verdict.isBitPerfect) "Verified Exclusive" else "NO — Android Media3 OS Mixer / DSP"}",
                    style = MaterialTheme.typography.labelMedium,
                    color = palette.textPrimary
                )
            }

            verdict.stages.forEachIndexed { idx, stage ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .obsidianCard(cornerRadius = 15.dp)
                        .padding(13.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(28.dp)
                            .clip(CircleShape)
                            .background(if (stage.altersSignal) palette.warning.copy(alpha = 0.2f) else palette.accent.copy(alpha = 0.2f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Text("${idx + 1}", color = if (stage.altersSignal) palette.warning else palette.accent, fontWeight = FontWeight.Bold, fontSize = 12.sp)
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
        Spacer(Modifier.height(20.dp))
    }
}
