package com.lokal.music.nativeapp.ui.components

import com.lokal.music.nativeapp.ui.theme.LokalType
import com.lokal.music.nativeapp.ui.theme.LokalRadius
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitVerticalTouchSlopOrCancellation
import androidx.compose.foundation.gestures.verticalDrag
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lokal.music.nativeapp.R
import com.lokal.music.nativeapp.audio.LokalUiState
import com.lokal.music.nativeapp.model.PrimaryTab
import com.lokal.music.nativeapp.model.RenderingBudget
import com.lokal.music.nativeapp.model.formatTrackSpec
import com.lokal.music.nativeapp.ui.theme.DMMonoFontFamily
import com.lokal.music.nativeapp.ui.theme.LocalLokalPalette
import com.lokal.music.nativeapp.ui.theme.LokalSpringEasing
import com.lokal.music.nativeapp.ui.theme.lokalGlass
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.HazeStyle
import dev.chrisbanes.haze.HazeTint
import dev.chrisbanes.haze.hazeEffect

/**
 * 1:1 Flutter `KonnektedDock` + `konnektedDockGlass` visual parity:
 * - Capsule shapes (`999.dp`), `58.dp` miniplayer, `58.dp` tab capsule, `58.dp` search circle
 * - Circular `40.dp` cover art, `13.sp` bold marquee title, `11.sp` artist-only subtitle
 * - Play/Pause (`29.dp`), Next (`24.dp`), Queue (`22.dp`), `2.dp` inset progress bar
 * - Sliding `50.dp` `14%` accent capsule indicator across Home · Library · You
 * - Keeps `swipeToSkip` and finger-driven upward drag to open the full player
 */
private fun Modifier.konnektedDockGlass(
    isLight: Boolean,
    isUltra: Boolean,
    isPerf: Boolean,
    hazeState: HazeState?
): Modifier {
    val fillAlpha = when {
        isPerf -> if (isLight) 0.40f else 0.28f
        else -> if (isLight) 0.16f else 0.12f
    }
    val baseFill = (if (isLight) Color(0xFFFAFAFA) else Color(0xFF121212)).copy(alpha = fillAlpha)
    val rimStrength = if (isPerf) 0.82f * 0.6f else 0.82f
    val primaryRim = Brush.linearGradient(
        0.0f to Color.White.copy(alpha = (if (isLight) 0.90f else 0.50f) * rimStrength),
        0.5f to Color.White.copy(alpha = 0.08f * rimStrength),
        1.0f to Color.White.copy(alpha = (if (isLight) 0.60f else 0.30f) * rimStrength)
    )
    val glintRim = Brush.linearGradient(
        0.0f to Color.White.copy(alpha = (if (isLight) 0.46f else 0.55f) * rimStrength),
        0.38f to Color.White.copy(alpha = 0.08f * rimStrength),
        1.0f to Color.White.copy(alpha = (if (isLight) 0.20f else 0.30f) * rimStrength)
    )
    val shadowColor = Color.Black.copy(alpha = if (isLight) 0.10f else 0.30f)
    return this
        .then(
            if (isUltra) Modifier
            else Modifier.shadow(
                elevation = 16.dp,
                shape = CircleShape,
                ambientColor = shadowColor,
                spotColor = shadowColor
            )
        )
        .clip(CircleShape)
        .then(
            if (hazeState != null && !isUltra) {
                Modifier.hazeEffect(
                    state = hazeState,
                    style = HazeStyle(
                        backgroundColor = if (isLight) Color.White else Color(0xFF121212),
                        tint = HazeTint(baseFill),
                        blurRadius = 18.dp,
                        noiseFactor = 0f
                    )
                )
            } else {
                Modifier.background(baseFill, CircleShape)
            }
        )
        .border(width = 1.dp, brush = primaryRim, shape = CircleShape)
        .border(width = 0.85.dp, brush = glintRim, shape = CircleShape)
        .border(
            width = 0.5.dp,
            color = (if (isLight) Color.Black else Color.White).copy(alpha = (if (isLight) 0.06f else 0.10f) * rimStrength),
            shape = CircleShape
        )
}

@Composable
fun MobileGlassDock(
    activeTab: PrimaryTab,
    settingsOpen: Boolean,
    state: LokalUiState,
    nowPlayingExpanded: Boolean,
    onSelectTab: (PrimaryTab) -> Unit,
    onTogglePlayPause: () -> Unit,
    onNext: () -> Unit,
    onOpenFullPlayer: () -> Unit,
    modifier: Modifier = Modifier,
    onPrevious: () -> Unit = {},
    onOpenQueue: () -> Unit = onOpenFullPlayer,
    hazeState: HazeState? = null,
    sheetProgress: Float = 0f,
    onMiniPlayerTopChanged: (Float) -> Unit = {},
    onOpenDrag: (Float) -> Unit = {},
    onOpenDragEnd: (Float) -> Unit = {}
) {
    val palette = LocalLokalPalette.current
    val isUltra = palette.renderingBudget == RenderingBudget.ULTRA
    val isPerf = palette.renderingBudget == RenderingBudget.PERFORMANCE
    val miniAlpha = (1f - sheetProgress * 3.5f).coerceIn(0f, 1f)

    val mainTabs = remember {
        listOf(
            Triple(PrimaryTab.HOME, "Home", Icons.Default.Home),
            Triple(PrimaryTab.LIBRARY, "Library", Icons.Default.LibraryMusic),
            Triple(PrimaryTab.YOU, "You", Icons.Default.Person)
        )
    }
    val selectedTabIdx = mainTabs.indexOfFirst { !settingsOpen && it.first == activeTab }
    val indicatorAlpha by animateFloatAsState(
        targetValue = if (selectedTabIdx >= 0) 1f else 0f,
        animationSpec = tween(durationMillis = 200),
        label = "dockIndicatorAlpha"
    )
    val lastValidIdx = remember { androidx.compose.runtime.mutableIntStateOf(0) }
    if (selectedTabIdx >= 0) lastValidIdx.intValue = selectedTabIdx

    Column(
        modifier = modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(start = 14.dp, end = 14.dp, top = 6.dp, bottom = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        if (state.currentTrack != null) {
            MobileFloatingMiniPlayer(
                state = state,
                onExpand = { if (sheetProgress < 0.2f) onOpenFullPlayer() },
                onTogglePlayPause = onTogglePlayPause,
                onNext = onNext,
                onPrevious = onPrevious,
                onOpenQueue = { if (sheetProgress < 0.2f) onOpenQueue() },
                hazeState = hazeState,
                onOpenDrag = onOpenDrag,
                onOpenDragEnd = onOpenDragEnd,
                modifier = Modifier
                    .widthIn(max = 560.dp)
                    .onGloballyPositioned { coords ->
                        onMiniPlayerTopChanged(coords.positionInRoot().y)
                    }
                    .graphicsLayer {
                        alpha = miniAlpha
                        translationY = (1f - miniAlpha) * 14f
                    }
            )
        }

        // `Home · Library · You` 58dp capsule + 8dp gap + separate 58x58dp circular Search button
        Row(
            modifier = Modifier
                .widthIn(max = 560.dp)
                .fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            BoxWithConstraints(
                modifier = Modifier
                    .weight(1f)
                    .height(58.dp)
                    .konnektedDockGlass(palette.isLight, isUltra, isPerf, hazeState)
                    .padding(4.dp)
            ) {
                val slotWidth = maxWidth / 3f
                val indicatorOffset by animateDpAsState(
                    targetValue = slotWidth * lastValidIdx.intValue,
                    animationSpec = tween(durationMillis = 160, easing = LokalSpringEasing),
                    label = "dockIndicatorOffset"
                )
                // Sliding 50dp capsule active indicator pill (14% accent tint)
                Box(
                    modifier = Modifier
                        .offset(x = indicatorOffset)
                        .width(slotWidth)
                        .height(50.dp)
                        .alpha(indicatorAlpha)
                        .clip(CircleShape)
                        .background(palette.accent.copy(alpha = 0.14f))
                )
                Row(
                    modifier = Modifier.fillMaxSize(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    mainTabs.forEach { (tab, label, icon) ->
                        val active = !settingsOpen && activeTab == tab
                        val interaction = remember { MutableInteractionSource() }
                        val textShadow = remember(palette.isLight) {
                            Shadow(
                                color = (if (palette.isLight) Color.White else Color.Black).copy(alpha = if (palette.isLight) 0.85f else 0.88f),
                                offset = Offset.Zero,
                                blurRadius = 4f
                            )
                        }
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight()
                                .clickable(
                                    interactionSource = interaction,
                                    indication = null,
                                    onClick = { onSelectTab(tab) }
                                ),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center
                        ) {
                            Icon(
                                imageVector = icon,
                                contentDescription = label,
                                tint = if (active) palette.accent else palette.textPrimary,
                                modifier = Modifier.size(22.dp)
                            )
                            Spacer(Modifier.height(2.dp))
                            Text(
                                text = label,
                                style = TextStyle(
                                    fontSize = 11.sp,
                                    fontWeight = if (active) FontWeight.Bold else FontWeight.SemiBold,
                                    color = if (active) palette.accent else palette.textPrimary,
                                    shadow = textShadow
                                ),
                                maxLines = 1
                            )
                        }
                    }
                }
            }

            // Separate 58x58dp Circular Search Glass Button
            val searchActive = !settingsOpen && activeTab == PrimaryTab.SEARCH
            Box(
                modifier = Modifier
                    .size(58.dp)
                    .konnektedDockGlass(palette.isLight, isUltra, isPerf, hazeState)
                    .clickable { onSelectTab(PrimaryTab.SEARCH) },
                contentAlignment = Alignment.Center
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(4.dp)
                        .clip(CircleShape)
                        .background(if (searchActive) palette.accent.copy(alpha = 0.14f) else Color.Transparent),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.Search,
                        contentDescription = "Search",
                        tint = if (searchActive) palette.accent else palette.textPrimary,
                        modifier = Modifier.size(26.dp)
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun MobileFloatingMiniPlayer(
    state: LokalUiState,
    onExpand: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onNext: () -> Unit,
    modifier: Modifier = Modifier,
    onPrevious: () -> Unit = {},
    onOpenQueue: () -> Unit = onExpand,
    hazeState: HazeState? = null,
    /** Upward finger travel in px while dragging the mini player open. */
    onOpenDrag: (Float) -> Unit = {},
    /** Release; argument is the upward velocity in px/s (0 if the gesture was cancelled). */
    onOpenDragEnd: (Float) -> Unit = {}
) {
    val track = state.currentTrack ?: return
    val palette = LocalLokalPalette.current
    val isUltra = palette.renderingBudget == RenderingBudget.ULTRA
    val isPerf = palette.renderingBudget == RenderingBudget.PERFORMANCE
    val progress = if (state.durationMs > 0L) {
        (state.positionMs.toFloat() / state.durationMs.toFloat()).coerceIn(0f, 1f)
    } else 0f

    val skipState = rememberSwipeToSkipState()
    val haptic = LocalHapticFeedback.current
    val legibilityColor = if (palette.isLight) Color.White else Color.Black
    val titleShadow = remember(palette.isLight) {
        Shadow(
            color = legibilityColor.copy(alpha = if (palette.isLight) 0.85f else 0.80f),
            offset = Offset.Zero,
            blurRadius = 5f
        )
    }
    val subShadow = remember(palette.isLight) {
        Shadow(
            color = legibilityColor.copy(alpha = 0.80f),
            offset = Offset.Zero,
            blurRadius = 4f
        )
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(58.dp)
            .swipeToSkip(
                state = skipState,
                onNext = onNext,
                onPrevious = onPrevious,
                onCommitted = { haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove) }
            )
            .pointerInput(onOpenDrag, onOpenDragEnd) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    var total = 0f
                    val slopped = awaitVerticalTouchSlopOrCancellation(down.id) { change, over ->
                        if (over < 0f) {
                            change.consume()
                            total = over
                        }
                    }
                    if (slopped != null) {
                        val tracker = VelocityTracker()
                        tracker.addPosition(slopped.uptimeMillis, slopped.position)
                        onOpenDrag(-total)
                        val completed = verticalDrag(slopped.id) { change ->
                            total = (total + change.positionChange().y).coerceAtMost(0f)
                            tracker.addPosition(change.uptimeMillis, change.position)
                            change.consume()
                            onOpenDrag(-total)
                        }
                        onOpenDragEnd(if (completed) -tracker.calculateVelocity().y else 0f)
                    }
                }
            }
            .konnektedDockGlass(palette.isLight, isUltra, isPerf, hazeState)
            .clickable(onClick = onExpand)
    ) {
        // Horizontal legibility scrim (1:1 Flutter stops: 0, 0.17, 0.55, 1.0)
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.horizontalGradient(
                        0.00f to Color.Transparent,
                        0.17f to legibilityColor.copy(alpha = 0.31f),
                        0.55f to legibilityColor.copy(alpha = 0.38f),
                        1.00f to legibilityColor.copy(alpha = 0.23f)
                    )
                )
        )

        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(start = 12.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            // Circular 40dp cover art (1:1 Flutter KonnektedArtwork radius 21)
            TrackArtwork(
                artworkUri = track.artworkUri,
                size = 40.dp,
                cornerRadius = 20.dp,
                seed = "${track.artist}:${track.album}"
            )
            Spacer(Modifier.width(10.dp))
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.Center
            ) {
                Text(
                    text = track.title,
                    style = TextStyle(
                        color = palette.textPrimary,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        shadow = titleShadow
                    ),
                    maxLines = 1,
                    modifier = Modifier.basicMarquee(iterations = Int.MAX_VALUE)
                )
                Spacer(Modifier.height(2.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = track.artist,
                        style = TextStyle(
                            color = palette.textPrimary.copy(alpha = 0.78f),
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Normal,
                            shadow = subShadow
                        ),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    if (state.remoteState.connected) {
                        Spacer(Modifier.width(6.dp))
                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(20.dp))
                                .background(palette.accent.copy(alpha = 0.15f))
                                .padding(horizontal = 8.dp, vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.DesktopWindows,
                                contentDescription = null,
                                tint = palette.accent,
                                modifier = Modifier.size(11.dp)
                            )
                            Text(
                                text = state.remoteState.deviceName.ifBlank { "Desktop" },
                                color = palette.accent,
                                fontSize = 10.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
            // Exact action order: Play/Pause (29dp), Next (24dp), Queue (22dp)
            IconButton(onClick = onTogglePlayPause, modifier = Modifier.size(38.dp)) {
                Icon(
                    imageVector = if (state.isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                    contentDescription = "Play/Pause",
                    tint = palette.textPrimary,
                    modifier = Modifier.size(29.dp)
                )
            }
            IconButton(onClick = onNext, modifier = Modifier.size(36.dp)) {
                Icon(
                    imageVector = Icons.Default.SkipNext,
                    contentDescription = "Next",
                    tint = palette.textPrimary,
                    modifier = Modifier.size(24.dp)
                )
            }
            IconButton(onClick = onOpenQueue, modifier = Modifier.size(36.dp)) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.QueueMusic,
                    contentDescription = "Queue",
                    tint = palette.textPrimary,
                    modifier = Modifier.size(22.dp)
                )
            }
        }

        // Bottom 2dp progress bar inset 24dp from capsule edges
        Box(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .padding(horizontal = 24.dp)
                .height(2.dp)
                .background(if (palette.isLight) Color.Black.copy(alpha = 0.06f) else Color.White.copy(alpha = 0.06f))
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

/**
 * 1:1 Dedicated Tablet Compact Navigation Rail (`DesktopWorkspaceChrome.tsx` `TabletNavRail`, 76dp wide).
 */
@Composable
fun TabletNavRail(
    activeTab: PrimaryTab,
    settingsOpen: Boolean,
    hasLinkActivity: Boolean,
    onSelectTab: (PrimaryTab) -> Unit,
    onSmartShuffle: () -> Unit,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = LocalLokalPalette.current

    Column(
        modifier = modifier
            .width(76.dp)
            .fillMaxHeight()
            .background(palette.surfaceCard)
            .border(width = 1.dp, color = palette.border)
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(vertical = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.SpaceBetween
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Image(
                painter = painterResource(id = R.drawable.lokal_icon),
                contentDescription = "Lokal",
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .size(34.dp)
                    .clip(RoundedCornerShape(LokalRadius.Sm))
            )

            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                RailButton(
                    active = !settingsOpen && activeTab == PrimaryTab.HOME,
                    icon = Icons.Default.Home,
                    label = "Home",
                    onClick = { onSelectTab(PrimaryTab.HOME) }
                )
                RailButton(
                    active = !settingsOpen && activeTab == PrimaryTab.LIBRARY,
                    icon = Icons.Default.LibraryMusic,
                    label = "Library",
                    onClick = { onSelectTab(PrimaryTab.LIBRARY) }
                )
                RailButton(
                    active = !settingsOpen && activeTab == PrimaryTab.SEARCH,
                    icon = Icons.Default.Search,
                    label = "Search",
                    onClick = { onSelectTab(PrimaryTab.SEARCH) }
                )
                RailButton(
                    active = !settingsOpen && activeTab == PrimaryTab.YOU,
                    icon = Icons.Default.Person,
                    label = "You",
                    showDot = hasLinkActivity,
                    onClick = { onSelectTab(PrimaryTab.YOU) }
                )
            }
        }

        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            HorizontalDivider(
                color = palette.border,
                modifier = Modifier.width(42.dp).padding(bottom = 6.dp)
            )
            RailButton(
                active = false,
                icon = Icons.Default.Shuffle,
                label = "Shuffle",
                onClick = onSmartShuffle
            )
            RailButton(
                active = settingsOpen,
                icon = Icons.Default.Settings,
                label = "Settings",
                onClick = onOpenSettings
            )
        }
    }
}

@Composable
private fun RailButton(
    active: Boolean,
    icon: ImageVector,
    label: String,
    showDot: Boolean = false,
    onClick: () -> Unit
) {
    val palette = LocalLokalPalette.current
    Column(
        modifier = Modifier
            .width(56.dp)
            .clip(RoundedCornerShape(LokalRadius.Lg))
            .background(if (active) palette.accent.copy(alpha = 0.15f) else Color.Transparent)
            .clickable(onClick = onClick)
            .padding(vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        Box {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = if (active) palette.accent else palette.textSecondary,
                modifier = Modifier.size(20.dp)
            )
            if (showDot && !active) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .offset(x = 3.dp, y = (-2).dp)
                        .size(6.dp)
                        .clip(CircleShape)
                        .background(palette.accent)
                )
            }
        }
        Text(
            text = label,
            fontSize = LokalType.Micro,
            fontWeight = FontWeight.Medium,
            color = if (active) palette.accent else palette.textSecondary,
            maxLines = 1
        )
    }
}

/**
 * 1:1 Dedicated Tablet Floating Optical Glass Transport Bar (`FloatingChrome.tsx` `TabletFloatingPlayerBar`).
 */
@Composable
fun TabletFloatingPlayerBar(
    state: LokalUiState,
    onTogglePlayPause: () -> Unit,
    onPrev: () -> Unit,
    onNext: () -> Unit,
    onToggleLike: (String) -> Unit,
    onOpenFullPlayer: () -> Unit,
    modifier: Modifier = Modifier
) {
    val track = state.currentTrack ?: return
    val palette = LocalLokalPalette.current
    val progress = if (state.durationMs > 0L) {
        (state.positionMs.toFloat() / state.durationMs.toFloat()).coerceIn(0f, 1f)
    } else 0f

    Box(
        modifier = modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(horizontal = 24.dp, vertical = 14.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = 700.dp)
                .fillMaxWidth()
                .lokalGlass(cornerRadius = 22.dp, strong = true)
                .clickable(onClick = onOpenFullPlayer)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(64.dp)
                    .padding(horizontal = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    TrackArtwork(
                        artworkUri = track.artworkUri,
                        size = 44.dp,
                        cornerRadius = LokalRadius.Md,
                        seed = "${track.artist}:${track.album}"
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = track.title,
                            fontSize = LokalType.BodyLarge,
                            fontWeight = FontWeight.SemiBold,
                            color = palette.textPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = "${track.artist} · ",
                                fontSize = LokalType.Small,
                                color = palette.textSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = formatTrackSpec(track),
                                fontFamily = DMMonoFontFamily,
                                fontSize = LokalType.Caption,
                                color = palette.textSecondary,
                                maxLines = 1
                            )
                        }
                    }
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    IconButton(onClick = { onToggleLike(track.id) }, modifier = Modifier.size(38.dp)) {
                        Icon(
                            imageVector = if (track.liked) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
                            contentDescription = "Like",
                            tint = if (track.liked) palette.accent else palette.textSecondary,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                    IconButton(onClick = onPrev, modifier = Modifier.size(38.dp)) {
                        Icon(Icons.Default.SkipPrevious, "Previous", tint = palette.textPrimary, modifier = Modifier.size(22.dp))
                    }
                    Box(
                        modifier = Modifier
                            .size(44.dp)
                            .clip(CircleShape)
                            .background(palette.accent)
                            .clickable(onClick = onTogglePlayPause),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = if (state.isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                            contentDescription = "Play/Pause",
                            tint = palette.onAccent,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                    IconButton(onClick = onNext, modifier = Modifier.size(38.dp)) {
                        Icon(Icons.Default.SkipNext, "Next", tint = palette.textPrimary, modifier = Modifier.size(22.dp))
                    }
                    IconButton(onClick = onOpenFullPlayer, modifier = Modifier.size(38.dp)) {
                        Icon(Icons.Default.OpenInFull, "Expand", tint = palette.textSecondary, modifier = Modifier.size(17.dp))
                    }
                }
            }
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
                    .height(2.dp)
                    .clip(CircleShape)
                    .background(if (palette.isLight) Color.Black.copy(alpha = 0.08f) else Color.White.copy(alpha = 0.10f))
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
}
