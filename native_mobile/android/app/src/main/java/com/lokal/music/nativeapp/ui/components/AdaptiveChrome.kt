package com.lokal.music.nativeapp.ui.components

import com.lokal.music.nativeapp.ui.theme.LokalType
import com.lokal.music.nativeapp.ui.theme.LokalRadius
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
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
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lokal.music.nativeapp.R
import com.lokal.music.nativeapp.audio.LokalUiState
import com.lokal.music.nativeapp.model.PrimaryTab
import com.lokal.music.nativeapp.model.formatTrackSpec
import com.lokal.music.nativeapp.ui.theme.DMMonoFontFamily
import com.lokal.music.nativeapp.ui.theme.LocalLokalPalette
import com.lokal.music.nativeapp.ui.theme.lokalGlass
import dev.chrisbanes.haze.HazeState

/**
 * 1:1 Apple Music iOS 26 Optical Liquid Glass Mobile Dock (`FloatingChrome.tsx`):
 * Floating Glass Mini-Player + `Home · Library · You` glass capsule + separate circular `Search` glass button.
 */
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
    hazeState: HazeState? = null,
    sheetProgress: Float = 0f,
    onMiniPlayerTopChanged: (Float) -> Unit = {},
    onOpenDrag: (Float) -> Unit = {},
    onOpenDragEnd: (Float) -> Unit = {}
) {
    val palette = LocalLokalPalette.current
    val miniAlpha = (1f - sheetProgress * 3.5f).coerceIn(0f, 1f)

    Column(
        modifier = modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(horizontal = 16.dp, vertical = 12.dp),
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
                hazeState = hazeState,
                onOpenDrag = onOpenDrag,
                onOpenDragEnd = onOpenDragEnd,
                modifier = Modifier
                    .widthIn(max = 440.dp)
                    .onGloballyPositioned { coords ->
                        onMiniPlayerTopChanged(coords.positionInRoot().y)
                    }
                    .graphicsLayer {
                        alpha = miniAlpha
                        translationY = (1f - miniAlpha) * 14f
                    }
            )
        }

        // `Home · Library · You` capsule + separate circular `Search` glass button
        Row(
            modifier = Modifier
                .widthIn(max = 440.dp)
                .fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                modifier = Modifier
                    .weight(1f)
                    .height(54.dp)
                    .lokalGlass(cornerRadius = 50.dp, strong = true, hazeState = hazeState)
                    .padding(horizontal = 6.dp),
                horizontalArrangement = Arrangement.SpaceAround,
                verticalAlignment = Alignment.CenterVertically
            ) {
                val mainTabs = listOf(
                    Triple(PrimaryTab.HOME, "Home", Icons.Default.Home),
                    Triple(PrimaryTab.LIBRARY, "Library", Icons.Default.LibraryMusic),
                    Triple(PrimaryTab.YOU, "You", Icons.Default.Person)
                )
                mainTabs.forEach { (tab, label, icon) ->
                    val active = !settingsOpen && activeTab == tab
                    val interaction = remember { MutableInteractionSource() }
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .height(42.dp)
                            .clip(RoundedCornerShape(50))
                            .background(if (active) palette.accent.copy(alpha = 0.16f) else Color.Transparent)
                            .clickable(
                                interactionSource = interaction,
                                indication = null,
                                onClick = { onSelectTab(tab) }
                            ),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center
                    ) {
                        Box {
                            Icon(
                                imageVector = icon,
                                contentDescription = label,
                                tint = if (active) palette.accent else palette.textSecondary,
                                modifier = Modifier.size(18.dp)
                            )
                            if (tab == PrimaryTab.YOU && (state.remoteState.connected || state.discoveredDevices.isNotEmpty()) && !active) {
                                Box(
                                    modifier = Modifier
                                        .align(Alignment.TopEnd)
                                        .offset(x = 3.dp, y = (-2).dp)
                                        .size(6.dp)
                                        .clip(CircleShape)
                                        .background(if (state.remoteState.connected) palette.success else palette.accent)
                                )
                            }
                        }
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = label,
                            fontSize = LokalType.Micro,
                            fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
                            color = if (active) palette.accent else palette.textSecondary,
                            maxLines = 1
                        )
                    }
                }
            }

            // Separate Circular Search Optical-Glass Button
            val searchActive = !settingsOpen && activeTab == PrimaryTab.SEARCH
            Box(
                modifier = Modifier
                    .size(54.dp)
                    .lokalGlass(
                        cornerRadius = 50.dp,
                        strong = true,
                        highlightColor = if (searchActive) palette.accent else null,
                        hazeState = hazeState
                    )
                    .clickable { onSelectTab(PrimaryTab.SEARCH) },
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Default.Search,
                    contentDescription = "Search",
                    tint = if (searchActive) palette.accent else palette.textPrimary,
                    modifier = Modifier.size(21.dp)
                )
            }
        }
    }
}

@Composable
fun MobileFloatingMiniPlayer(
    state: LokalUiState,
    onExpand: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onNext: () -> Unit,
    modifier: Modifier = Modifier,
    onPrevious: () -> Unit = {},
    hazeState: HazeState? = null,
    /** Upward finger travel in px while dragging the mini player open. */
    onOpenDrag: (Float) -> Unit = {},
    /** Release; argument is the upward velocity in px/s (0 if the gesture was cancelled). */
    onOpenDragEnd: (Float) -> Unit = {}
) {
    val track = state.currentTrack ?: return
    val palette = LocalLokalPalette.current
    val progress = if (state.durationMs > 0L) {
        (state.positionMs.toFloat() / state.durationMs.toFloat()).coerceIn(0f, 1f)
    } else 0f

    val skipState = rememberSwipeToSkipState()
    val haptic = LocalHapticFeedback.current

    Column(
        modifier = modifier
            .fillMaxWidth()
            // Swipe left/right to skip, swipe up to open the full player.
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
            .lokalGlass(cornerRadius = LokalRadius.Xl, strong = false, hazeState = hazeState)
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
                size = 40.dp,
                cornerRadius = LokalRadius.Md,
                seed = "${track.artist}:${track.album}"
            )
            Spacer(Modifier.width(11.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = track.title,
                    color = palette.textPrimary,
                    fontSize = LokalType.BodyLarge,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "${track.artist} · ${track.codec.uppercase()}",
                    color = palette.textSecondary,
                    fontSize = LokalType.Small,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            IconButton(onClick = onTogglePlayPause, modifier = Modifier.size(38.dp)) {
                Icon(
                    imageVector = if (state.isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                    contentDescription = "Play/Pause",
                    tint = palette.textPrimary,
                    modifier = Modifier.size(23.dp)
                )
            }
            IconButton(onClick = onNext, modifier = Modifier.size(38.dp)) {
                Icon(
                    imageVector = Icons.Default.SkipNext,
                    contentDescription = "Next",
                    tint = palette.textPrimary,
                    modifier = Modifier.size(21.dp)
                )
            }
        }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp)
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
