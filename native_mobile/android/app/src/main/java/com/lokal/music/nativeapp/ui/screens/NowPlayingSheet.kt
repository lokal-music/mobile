package com.lokal.music.nativeapp.ui.screens

import com.lokal.music.nativeapp.ui.theme.LokalType
import com.lokal.music.nativeapp.ui.theme.LokalRadius
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.zIndex
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.lokal.music.nativeapp.audio.LokalUiState
import com.lokal.music.nativeapp.audio.OutputRouteType
import com.lokal.music.nativeapp.audio.PlayerController
import com.lokal.music.nativeapp.audio.formatTimeMs
import com.lokal.music.nativeapp.model.*
import com.lokal.music.nativeapp.ui.components.AmbientMeshBackdrop
import com.lokal.music.nativeapp.ui.components.rememberSwipeToSkipState
import com.lokal.music.nativeapp.ui.components.sheetPullDown
import com.lokal.music.nativeapp.ui.components.swipeToSkip
import com.lokal.music.nativeapp.ui.components.ResponsiveTrackArtwork
import com.lokal.music.nativeapp.ui.components.RotatingCd
import com.lokal.music.nativeapp.ui.components.TrackArtwork
import com.lokal.music.nativeapp.ui.theme.CalSansFontFamily
import com.lokal.music.nativeapp.ui.theme.DMMonoFontFamily
import com.lokal.music.nativeapp.ui.theme.LocalLokalPalette
import com.lokal.music.nativeapp.ui.theme.LocalReducedMotion
import com.lokal.music.nativeapp.ui.theme.LokalSpringEasing
import com.lokal.music.nativeapp.ui.theme.TabularNumStyle
import com.lokal.music.nativeapp.ui.theme.ambientColorForSeed
import kotlin.math.abs
import kotlinx.coroutines.delay

private enum class RightStageMode {
    LYRICS, QUEUE, DSP, SIGNAL, OUTPUT, SLEEP, SHARE, INFO
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun NowPlayingFullSheet(
    state: LokalUiState,
    controller: PlayerController,
    isTablet: Boolean,
    onCollapse: () -> Unit,
    onDragDismissStart: () -> Unit = {},
    onDragDismissDelta: (Float) -> Unit = {},
    onDragDismissEnd: (Float) -> Unit = {},
    onNavigateToAlbum: (String) -> Unit,
    onNavigateToArtist: (String) -> Unit,
    onAddToPlaylist: (Track) -> Unit,
    onOpenLinkTab: () -> Unit
) {
    val context = LocalContext.current
    val palette = LocalLokalPalette.current
    val reducedMotion = LocalReducedMotion.current
    val track = state.currentTrack

    val isCastActive = state.activeCastDevice != null
    val isRemoteActive = isCastActive || state.remoteState.connected || track?.isRemoteStream == true
    val activeDeviceLabel = when {
        state.activeCastDevice != null -> state.activeCastDevice.name
        state.remoteState.connected -> state.remoteState.deviceName.ifBlank { "Remote Desktop" }
        else -> state.activeOutputDeviceName
    }
    val activeDeviceIcon = when {
        state.activeCastDevice?.isSonos == true -> Icons.Default.Speaker
        isRemoteActive -> Icons.Default.Cast
        else -> when (state.activeOutputRouteType) {
            OutputRouteType.USB_DAC -> Icons.Default.Usb
            OutputRouteType.BLUETOOTH_SPEAKER -> Icons.Default.Speaker
            OutputRouteType.BLUETOOTH_HEADPHONES -> Icons.Default.Headphones
            OutputRouteType.WIRED_HEADPHONES -> Icons.Default.Headphones
            OutputRouteType.CAST_REMOTE -> Icons.Default.Cast
            OutputRouteType.SPEAKER -> Icons.Default.Speaker
        }
    }

    var rightMode by remember { mutableStateOf(RightStageMode.LYRICS) }
    var mobileOverlayOpen by remember { mutableStateOf(false) }
    var videoStageOpen by remember { mutableStateOf(false) }
    var videoFillMode by remember { mutableStateOf(true) }
    var spaceModeOpen by remember { mutableStateOf(false) }
    var clearViewHidden by remember { mutableStateOf(false) }
    var moreMenuOpen by remember { mutableStateOf(false) }
    var appearanceSheetOpen by remember { mutableStateOf(false) }
    var lastNonZeroVol by remember { mutableFloatStateOf(0.85f) }
    val skipState = rememberSwipeToSkipState()
    val haptic = LocalHapticFeedback.current
    var likeBurst by remember { mutableStateOf(false) }
    LaunchedEffect(likeBurst) {
        if (likeBurst) {
            delay(650)
            likeBurst = false
        }
    }
    val heartAlpha by animateFloatAsState(
        targetValue = if (likeBurst) 1f else 0f,
        animationSpec = tween(if (likeBurst) 80 else 220),
        label = "likeHeartAlpha"
    )
    val heartScale by animateFloatAsState(
        targetValue = if (likeBurst) 1f else 0.4f,
        animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy),
        label = "likeHeartScale"
    )
    val likeFromArtwork = {
        state.currentTrack?.let { t ->
            if (!t.liked) likeBurst = true
            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
            controller.toggleLike(t.id)
        }
        Unit
    }
    val swipeModifier = Modifier.swipeToSkip(
        state = skipState,
        onNext = { controller.nextTrack() },
        onPrevious = { controller.previousTrack() },
        onCommitted = { haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove) }
    )

    val lyricsPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            try {
                val text = context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
                if (!text.isNullOrBlank()) {
                    controller.importLocalLyrics(text, "Local File")
                    rightMode = RightStageMode.LYRICS
                    if (!isTablet) mobileOverlayOpen = true
                }
            } catch (_: Throwable) {
            }
        }
    }

    val hasSyncedLyrics = remember(state.lyricsDocument) {
        val doc = state.lyricsDocument
        doc != null && doc.synced && doc.lines.isNotEmpty()
    }
    val canShowVideo = track != null && state.musicVideosEnabled && track.hasMusicVideo
    val motionDisabledForTrack = track != null && (
        state.renderingBudget == RenderingBudget.ULTRA ||
            track.id in state.perSongDisabledMotionIds
        )
    val effectiveArtworkStyle = if (motionDisabledForTrack && state.playerArtworkStyle == PlayerArtworkStyle.CANVAS) {
        PlayerArtworkStyle.COVER
    } else {
        state.playerArtworkStyle
    }
    val isFullscreenCover = state.fullscreenCoverMode && !videoStageOpen && !spaceModeOpen && track != null

    LaunchedEffect(track?.id) {
        clearViewHidden = false
        if (track == null || !track.hasMusicVideo || !state.musicVideosEnabled) {
            videoStageOpen = false
        }
    }
    LaunchedEffect(hasSyncedLyrics) {
        if (!hasSyncedLyrics) spaceModeOpen = false
    }

    BackHandler {
        when {
            spaceModeOpen -> spaceModeOpen = false
            appearanceSheetOpen -> appearanceSheetOpen = false
            moreMenuOpen -> moreMenuOpen = false
            !isTablet && mobileOverlayOpen -> mobileOverlayOpen = false
            else -> onCollapse()
        }
    }

    fun openPanel(mode: RightStageMode) {
        videoStageOpen = false
        spaceModeOpen = false
        if (!isTablet && mobileOverlayOpen && rightMode == mode) {
            mobileOverlayOpen = false
        } else {
            rightMode = mode
            if (!isTablet) mobileOverlayOpen = true
        }
        if (mode == RightStageMode.LYRICS && state.lyricsDocument == null && track != null) {
            controller.loadLyricsForTrack(track)
        }
    }

    fun toggleFullscreenCover() {
        clearViewHidden = false
        controller.setFullscreenCoverMode(!state.fullscreenCoverMode)
    }

    val targetAmbientColor = remember(track?.id, palette.accent) {
        ambientColorForSeed(track?.let { "${it.artist}:${it.album}" }, palette.accent)
    }
    val ambientColor by animateColorAsState(
        targetValue = targetAmbientColor,
        animationSpec = tween(durationMillis = 550),
        label = "playerAmbientColor"
    )

    // Space Mode (Fullscreen Cinema-Subtitle Lyrics Overlay)
    if (spaceModeOpen && hasSyncedLyrics && track != null) {
        SpaceModeOverlay(
            state = state,
            controller = controller,
            onExit = { spaceModeOpen = false }
        )
        return
    }

    val chromeAlpha by animateFloatAsState(
        targetValue = if (isFullscreenCover && clearViewHidden) 0f else 1f,
        animationSpec = tween(260),
        label = "clearViewChrome"
    )

    Box(
        modifier = Modifier
            .fillMaxSize()
            .sheetPullDown(
                enabled = !mobileOverlayOpen && !spaceModeOpen && !moreMenuOpen && !appearanceSheetOpen,
                onStart = onDragDismissStart,
                onDragDown = onDragDismissDelta,
                onEnd = onDragDismissEnd
            )
            .background(Color(0xFF0A090C))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null
            ) {
                if (isFullscreenCover && clearViewHidden) clearViewHidden = false
            }
    ) {
        // Luminous High-Chroma Multi-Layer Atmospheric Backdrop
        AmbientMeshBackdrop(
            artworkUri = track?.artworkUri,
            seed = track?.album,
            blurIntensity = state.backgroundBlurIntensity,
            renderingBudget = state.renderingBudget,
            animate = state.isPlaying && !reducedMotion
        )

        // Fullscreen Cover Mode: Full-Bleed Editorial Poster with Tap-for-Clear-View & Double-Tap Exit
        if (isFullscreenCover && track != null) {
            val posterScale by animateFloatAsState(
                targetValue = if (state.isPlaying && !motionDisabledForTrack) 1.05f else 1.0f,
                animationSpec = tween(3200, easing = LokalSpringEasing),
                label = "fullscreenPosterScale"
            )
            val scrimAlpha by animateFloatAsState(
                targetValue = if (clearViewHidden) 0.12f else 1f,
                animationSpec = tween(420),
                label = "fullscreenScrim"
            )
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .then(swipeModifier)
                    .combinedClickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = { clearViewHidden = !clearViewHidden },
                        onDoubleClick = { toggleFullscreenCover() }
                    )
            ) {
                Crossfade(
                    targetState = track.artworkUri,
                    animationSpec = tween(durationMillis = 550),
                    label = "fullscreenPosterCrossfade",
                    modifier = Modifier.fillMaxSize()
                ) { uri ->
                    if (!uri.isNullOrBlank()) {
                        AsyncImage(
                            model = uri,
                            contentDescription = track.title,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .fillMaxSize()
                                .scale(posterScale)
                        )
                    }
                }
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .alpha(scrimAlpha)
                        .background(
                            Brush.verticalGradient(
                                0.00f to Color(0xFF060609).copy(alpha = 0.52f),
                                0.26f to Color(0xFF060609).copy(alpha = 0.08f),
                                0.56f to Color(0xFF060609).copy(alpha = 0.36f),
                                0.82f to Color(0xFF060609).copy(alpha = 0.86f),
                                1.00f to Color(0xFF060609).copy(alpha = 0.96f)
                            )
                        )
                )
            }
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
        ) {
            // Centered header: Minimize left · Device playing name pill dead-center · More (•••) right (Cast lives under •••)
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(56.dp)
                    .padding(horizontal = 16.dp)
                    .alpha(chromeAlpha)
            ) {
                Box(modifier = Modifier.align(Alignment.CenterStart)) {
                    PlayerHeaderCircleButton(
                        icon = Icons.Default.KeyboardArrowDown,
                        contentDescription = "Minimize player",
                        iconSize = 24.dp,
                        onClick = onCollapse
                    )
                }

                Box(
                    modifier = Modifier
                        .align(Alignment.Center)
                        .padding(horizontal = 56.dp)
                        .widthIn(max = 220.dp)
                        .heightIn(min = 38.dp)
                        .clip(RoundedCornerShape(50))
                        .background(Color.White.copy(alpha = 0.12f))
                        .border(0.75.dp, Color.White.copy(alpha = 0.21f), RoundedCornerShape(50))
                        .clickable { openPanel(RightStageMode.OUTPUT) }
                        .padding(horizontal = 14.dp, vertical = 8.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(7.dp)
                    ) {
                        Icon(
                            imageVector = activeDeviceIcon,
                            contentDescription = activeDeviceLabel,
                            tint = if (isRemoteActive) palette.accent else Color.White,
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = activeDeviceLabel,
                            fontFamily = CalSansFontFamily,
                            fontSize = LokalType.Body,
                            fontWeight = FontWeight.SemiBold,
                            color = Color.White,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                Box(modifier = Modifier.align(Alignment.CenterEnd)) {
                    PlayerHeaderCircleButton(
                        icon = Icons.Default.MoreHoriz,
                        contentDescription = "More options",
                        iconSize = 20.dp,
                        onClick = {
                            appearanceSheetOpen = false
                            moreMenuOpen = true
                        }
                    )
                }
            }

            // MAIN STAGE (Tablet Split-Stage · Mobile Single Viewport)
            if (track == null) {
                Box(
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    contentAlignment = Alignment.Center
                ) {
                    Text("No track playing", color = Color.White.copy(alpha = 0.65f))
                }
            } else {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .padding(horizontal = if (isTablet) 32.dp else 20.dp)
                        .alpha(chromeAlpha),
                    contentAlignment = if (isFullscreenCover) Alignment.BottomCenter else Alignment.Center
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxSize()
                            .widthIn(max = 1200.dp),
                        horizontalArrangement = if (isTablet && !isFullscreenCover) Arrangement.spacedBy(36.dp) else Arrangement.Center,
                        verticalAlignment = if (isFullscreenCover) Alignment.Bottom else Alignment.CenterVertically
                    ) {
                        // LEFT STAGE (Artwork + Identity + Scrubber + Sculpted 3-Pad Transport + Translucent Volume)
                        val showLeftStage = isTablet || isFullscreenCover || !mobileOverlayOpen
                        if (showLeftStage) {
                            Column(
                                modifier = Modifier
                                    .then(
                                        when {
                                            isFullscreenCover -> Modifier.widthIn(max = 520.dp).fillMaxWidth().padding(bottom = 8.dp)
                                            isTablet -> Modifier.weight(0.46f).widthIn(max = 430.dp)
                                            else -> Modifier.fillMaxSize().widthIn(max = 410.dp)
                                        }
                                    ),
                                verticalArrangement = if (isFullscreenCover) Arrangement.spacedBy(12.dp) else Arrangement.SpaceBetween,
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                // Artwork Stage (Hidden in Fullscreen Cover Mode because full-bleed poster IS the stage)
                                if (!isFullscreenCover) {
                                    Box(
                                        modifier = Modifier
                                            .weight(1f)
                                            .fillMaxWidth()
                                            .padding(vertical = 8.dp),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        if (videoStageOpen && canShowVideo) {
                                            VideoStageBox(
                                                track = track,
                                                isPlaying = state.isPlaying,
                                                progressRatio = if (state.durationMs > 0L) (state.positionMs.toFloat() / state.durationMs).coerceIn(0f, 1f) else 0f,
                                                fillMode = videoFillMode,
                                                onToggleFill = { videoFillMode = !videoFillMode },
                                                onClose = { videoStageOpen = false }
                                            )
                                        } else if (effectiveArtworkStyle == PlayerArtworkStyle.ROTATING_CD) {
                                            Box(
                                                modifier = Modifier
                                                    .fillMaxHeight(0.92f)
                                                    .aspectRatio(1f)
                                                    .widthIn(max = 316.dp)
                                                    .then(swipeModifier)
                                                    .combinedClickable(
                                                        interactionSource = remember { MutableInteractionSource() },
                                                        indication = null,
                                                        onClick = {},
                                                        onDoubleClick = likeFromArtwork
                                                    ),
                                                contentAlignment = Alignment.Center
                                            ) {
                                                RotatingCd(
                                                    spinning = state.isPlaying && state.renderingBudget != RenderingBudget.ULTRA,
                                                    holeColor = Color(0xFF0A090C),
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
                                            }
                                        } else {
                                            val coverScale by animateFloatAsState(
                                                targetValue = if (state.isPlaying) 1.0f else 0.93f,
                                                animationSpec = spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessLow),
                                                label = "coverScale"
                                            )
                                            val canvasZoom by animateFloatAsState(
                                                targetValue = if (effectiveArtworkStyle == PlayerArtworkStyle.CANVAS && state.isPlaying) 1.09f else 1.0f,
                                                animationSpec = tween(5000, easing = LokalSpringEasing),
                                                label = "canvasZoom"
                                            )
                                            Box(
                                                modifier = Modifier
                                                    .fillMaxHeight(0.92f)
                                                    .aspectRatio(1f)
                                                    .widthIn(max = 344.dp)
                                                    .then(swipeModifier)
                                                    .scale(coverScale)
                                                    .shadow(
                                                        elevation = if (state.isPlaying) 28.dp else 14.dp,
                                                        shape = RoundedCornerShape(LokalRadius.Lg),
                                                        ambientColor = ambientColor,
                                                        spotColor = Color.Black.copy(alpha = 0.65f)
                                                    )
                                                    .clip(RoundedCornerShape(LokalRadius.Lg))
                                                    .combinedClickable(
                                                        interactionSource = remember { MutableInteractionSource() },
                                                        indication = null,
                                                        onClick = {},
                                                        onDoubleClick = likeFromArtwork
                                                    )
                                            ) {
                                                if (heartAlpha > 0f) {
                                                    Icon(
                                                        imageVector = Icons.Default.Favorite,
                                                        contentDescription = null,
                                                        tint = Color.White,
                                                        modifier = Modifier
                                                            .align(Alignment.Center)
                                                            .zIndex(1f)
                                                            .size(92.dp)
                                                            .graphicsLayer {
                                                                alpha = heartAlpha
                                                                scaleX = heartScale
                                                                scaleY = heartScale
                                                            }
                                                    )
                                                }
                                                ResponsiveTrackArtwork(
                                                    artworkUri = track.artworkUri,
                                                    cornerRadius = LokalRadius.Lg,
                                                    seed = "${track.artist}:${track.album}",
                                                    showBorder = true,
                                                    modifier = Modifier
                                                        .fillMaxSize()
                                                        .scale(canvasZoom)
                                                )
                                                if (effectiveArtworkStyle == PlayerArtworkStyle.CANVAS) {
                                                    Box(
                                                        modifier = Modifier
                                                            .fillMaxSize()
                                                            .background(
                                                                Brush.verticalGradient(
                                                                    0.0f to Color.Transparent,
                                                                    0.66f to Color.Transparent,
                                                                    1.0f to Color.Black.copy(alpha = 0.56f)
                                                                )
                                                            )
                                                    )
                                                    Row(
                                                        modifier = Modifier
                                                            .align(Alignment.BottomStart)
                                                            .padding(12.dp),
                                                        verticalAlignment = Alignment.CenterVertically,
                                                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                                                    ) {
                                                        Icon(Icons.Default.AutoAwesome, null, tint = palette.accent, modifier = Modifier.size(13.dp))
                                                        Text(
                                                            "Canvas · ${state.movingCoverProvider}",
                                                            fontSize = LokalType.Caption,
                                                            fontWeight = FontWeight.Medium,
                                                            color = Color.White.copy(alpha = 0.9f)
                                                        )
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }

                                // Track Identity Row
                                Column(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
                                            Text(
                                                text = track.title,
                                                fontFamily = CalSansFontFamily,
                                                fontSize = LokalType.Display,
                                                lineHeight = 29.sp,
                                                fontWeight = FontWeight.SemiBold,
                                                color = Color.White,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            Spacer(Modifier.height(3.dp))
                                            Row(verticalAlignment = Alignment.CenterVertically) {
                                                Text(
                                                    text = track.artist,
                                                    fontSize = LokalType.BodyLarge,
                                                    color = Color.White.copy(alpha = 0.74f),
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                    modifier = Modifier
                                                        .weight(1f, fill = false)
                                                        .clickable { onNavigateToArtist(track.artist) }
                                                )
                                                Text(" · ", color = Color.White.copy(alpha = 0.45f), fontSize = LokalType.BodyLarge)
                                                Box(
                                                    modifier = Modifier
                                                        .clip(RoundedCornerShape(5.dp))
                                                        .border(
                                                            0.75.dp,
                                                            if (track.hasAtmos) palette.accent.copy(alpha = 0.7f) else Color.White.copy(alpha = 0.35f),
                                                            RoundedCornerShape(5.dp)
                                                        )
                                                        .clickable { openPanel(RightStageMode.SIGNAL) }
                                                        .padding(horizontal = 6.dp, vertical = 2.dp)
                                                ) {
                                                    Text(
                                                        text = if (track.hasAtmos) "DOLBY ATMOS" else formatTrackSpec(track),
                                                        fontFamily = DMMonoFontFamily,
                                                        fontSize = LokalType.Micro,
                                                        fontWeight = FontWeight.SemiBold,
                                                        color = if (track.hasAtmos) palette.accent else Color.White.copy(alpha = 0.88f),
                                                        maxLines = 1
                                                    )
                                                }
                                            }
                                        }

                                        val heartScale by animateFloatAsState(
                                            targetValue = if (track.liked) 1.15f else 1.0f,
                                            animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy),
                                            label = "playerHeartScale"
                                        )
                                        Box(
                                            modifier = Modifier
                                                .size(40.dp)
                                                .clip(CircleShape)
                                                .background(Color.White.copy(alpha = 0.09f))
                                                .border(1.dp, Color.White.copy(alpha = 0.12f), CircleShape)
                                                .clickable {
                                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                    controller.toggleLike(track.id)
                                                },
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Icon(
                                                imageVector = if (track.liked) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
                                                contentDescription = "Favorite",
                                                tint = if (track.liked) palette.accent else Color.White.copy(alpha = 0.85f),
                                                modifier = Modifier.size(20.dp).scale(heartScale)
                                            )
                                        }
                                    }

                                    // Clean Scrubber (Waveform OR Hairline driven strictly by Appearance setting — ZERO toggle here!)
                                    PlayerTimeline(state = state, track = track, onSeek = { controller.seekTo(it) })

                                    // Sculpted 3-Pad Morphing Transport + Shuffle / Repeat
                                    SculptedTransportRow(state = state, controller = controller)

                                    // Slimmer, manageable unboxed volume bar (1:1 Flutter _buildOptionsStrip cues)
                                    CompactVolumeBar(
                                        volume = state.volume,
                                        onVolumeChange = { v ->
                                            if (v > 0.01f) lastNonZeroVol = v
                                            controller.setVolume(v)
                                        },
                                        onToggleMute = {
                                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                            if (state.volume > 0.01f) {
                                                lastNonZeroVol = state.volume
                                                controller.setVolume(0f)
                                            } else {
                                                controller.setVolume(lastNonZeroVol.coerceAtLeast(0.5f))
                                            }
                                        }
                                    )

                                    Spacer(Modifier.height(4.dp))
                                }
                            }
                        }

                        // RIGHT STAGE (Persistent Split-Stage on Tablet; Full Panel Overlay on Mobile when pill tapped)
                        if (!isFullscreenCover && (isTablet || mobileOverlayOpen)) {
                            Column(
                                modifier = Modifier
                                    .weight(if (isTablet) 0.54f else 1f)
                                    .fillMaxHeight()
                                    .padding(vertical = 8.dp)
                            ) {
                                if (!isTablet) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(bottom = 10.dp),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                                            modifier = Modifier.weight(1f)
                                        ) {
                                            TrackArtwork(
                                                artworkUri = track.artworkUri,
                                                size = 36.dp,
                                                cornerRadius = 7.dp,
                                                seed = "${track.artist}:${track.album}"
                                            )
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(track.title, fontSize = LokalType.BodyLarge, fontWeight = FontWeight.SemiBold, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                                Text(track.artist, fontSize = LokalType.Small, color = Color.White.copy(alpha = 0.62f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                            }
                                        }
                                        Box(
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(50))
                                                .background(Color.White.copy(alpha = 0.14f))
                                                .clickable { mobileOverlayOpen = false }
                                                .padding(horizontal = 13.dp, vertical = 6.dp)
                                        ) {
                                            Text("Player", fontSize = LokalType.Small, fontWeight = FontWeight.Medium, color = Color.White)
                                        }
                                    }
                                    HorizontalDivider(color = Color.White.copy(alpha = 0.12f))
                                    Spacer(Modifier.height(10.dp))
                                }

                                Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                                    when (rightMode) {
                                        RightStageMode.LYRICS -> LyricsStagePanel(
                                            state = state,
                                            controller = controller,
                                            hasSyncedLyrics = hasSyncedLyrics,
                                            onOpenSpace = { spaceModeOpen = true },
                                            onImportLyrics = { lyricsPicker.launch(arrayOf("text/*", "*/*")) }
                                        )
                                        RightStageMode.QUEUE -> QueueStagePanel(state = state, controller = controller)
                                        RightStageMode.DSP -> EqStagePanel(state = state, controller = controller)
                                        RightStageMode.SIGNAL -> SignalStagePanel(verdict = state.signalPath)
                                        RightStageMode.OUTPUT -> OutputStagePanel(
                                            state = state,
                                            controller = controller,
                                            onOpenLinkTab = onOpenLinkTab
                                        )
                                        RightStageMode.SLEEP -> SleepAndSpeedStagePanel(
                                            state = state,
                                            controller = controller
                                        )
                                        RightStageMode.INFO -> TrackInfoStagePanel(track = track, state = state)
                                        RightStageMode.SHARE -> ShareStudioStagePanel(track = track, state = state)
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Exact 4-pill visible footer (1:1 Flutter _chipRow): Signal & Atmos removed, 5th button never clipped mid-screen
            val sleepLabel = state.sleepTimerRemainingSec?.let { "${(it + 59) / 60}m" } ?: "Sleep"
            val panelActive = isTablet || mobileOverlayOpen
            BoxWithConstraints(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 10.dp)
                    .alpha(chromeAlpha)
            ) {
                val chipWidth = ((maxWidth - 24.dp) / 4f).coerceAtLeast(68.dp)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    FooterPillChip(
                        icon = Icons.AutoMirrored.Filled.QueueMusic,
                        label = "Queue",
                        active = !videoStageOpen && panelActive && rightMode == RightStageMode.QUEUE,
                        modifier = Modifier.width(chipWidth),
                        onClick = { openPanel(RightStageMode.QUEUE) }
                    )
                    FooterPillChip(
                        icon = Icons.Default.Lyrics,
                        label = "Lyrics",
                        active = !videoStageOpen && panelActive && rightMode == RightStageMode.LYRICS,
                        modifier = Modifier.width(chipWidth),
                        onClick = { openPanel(RightStageMode.LYRICS) }
                    )
                    FooterPillChip(
                        icon = Icons.Default.Tune,
                        label = if (state.eqEnabled) "EQ*" else "EQ",
                        active = !videoStageOpen && panelActive && rightMode == RightStageMode.DSP,
                        modifier = Modifier.width(chipWidth),
                        onClick = { openPanel(RightStageMode.DSP) }
                    )
                    FooterPillChip(
                        icon = Icons.Default.Bedtime,
                        label = sleepLabel,
                        active = !videoStageOpen && panelActive && rightMode == RightStageMode.SLEEP,
                        modifier = Modifier.width(chipWidth),
                        onClick = { openPanel(RightStageMode.SLEEP) }
                    )
                    if (hasSyncedLyrics) {
                        FooterPillChip(
                            icon = Icons.Default.OpenInFull,
                            label = "Space",
                            active = spaceModeOpen,
                            modifier = Modifier.width(chipWidth),
                            onClick = {
                                videoStageOpen = false
                                spaceModeOpen = true
                            }
                        )
                    }
                    if (canShowVideo) {
                        FooterPillChip(
                            icon = Icons.Default.Movie,
                            label = "Video",
                            active = videoStageOpen,
                            modifier = Modifier.width(chipWidth),
                            onClick = {
                                mobileOverlayOpen = false
                                videoStageOpen = !videoStageOpen
                            }
                        )
                    }
                    FooterPillChip(
                        icon = Icons.Default.Cast,
                        label = "Output",
                        active = !videoStageOpen && panelActive && rightMode == RightStageMode.OUTPUT,
                        modifier = Modifier.width(chipWidth),
                        onClick = { openPanel(RightStageMode.OUTPUT) }
                    )
                    FooterPillChip(
                        icon = Icons.Default.Share,
                        label = "Share",
                        active = !videoStageOpen && panelActive && rightMode == RightStageMode.SHARE,
                        modifier = Modifier.width(chipWidth),
                        onClick = { openPanel(RightStageMode.SHARE) }
                    )
                }
            }
        }
    }

    // MORE (•••) ACTION SHEET (1:1 port of FullPlayerModal.tsx)
    if (moreMenuOpen && track != null) {
        ModalBottomSheet(
            onDismissRequest = { moreMenuOpen = false },
            containerColor = Color(0xF2141418),
            dragHandle = { BottomSheetDefaults.DragHandle(color = Color.White.copy(alpha = 0.24f)) }
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    TrackArtwork(artworkUri = track.artworkUri, size = 46.dp, cornerRadius = LokalRadius.Sm, seed = track.album)
                    Column(modifier = Modifier.weight(1f)) {
                        Text(track.title, fontFamily = CalSansFontFamily, fontSize = LokalType.Title, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text("${track.artist} · ${track.album}", fontSize = LokalType.Small, color = Color.White.copy(alpha = 0.62f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
                HorizontalDivider(color = Color.White.copy(alpha = 0.10f))

                MoreMenuItem(Icons.Default.Cast, "Cast & Audio Output · $activeDeviceLabel") {
                    moreMenuOpen = false
                    openPanel(RightStageMode.OUTPUT)
                }
                MoreMenuItem(Icons.Default.Bedtime, "Playback Speed & Sleep Timer") {
                    moreMenuOpen = false
                    openPanel(RightStageMode.SLEEP)
                }
                MoreMenuItem(Icons.Default.Radio, "Start Radio from Track") {
                    controller.startRadioFromTrack(track)
                    moreMenuOpen = false
                }
                MoreMenuItem(Icons.Default.PlaylistAdd, "Add to Playlist") {
                    moreMenuOpen = false
                    onAddToPlaylist(track)
                }
                MoreMenuItem(Icons.Default.QueuePlayNext, "Play Next in Queue") {
                    controller.playNext(track)
                    moreMenuOpen = false
                }
                MoreMenuItem(Icons.Default.Album, "Go to Album · ${track.album}") {
                    moreMenuOpen = false
                    onNavigateToAlbum(track.album)
                }
                MoreMenuItem(Icons.Default.Person, "Go to Artist · ${track.artist}") {
                    moreMenuOpen = false
                    onNavigateToArtist(track.artist)
                }
                MoreMenuItem(
                    Icons.Default.Fullscreen,
                    if (state.fullscreenCoverMode) "Exit Fullscreen Cover Mode" else "Enter Fullscreen Cover Mode"
                ) {
                    toggleFullscreenCover()
                    moreMenuOpen = false
                }
                MoreMenuItem(Icons.Default.Palette, "Player Appearance Settings") {
                    moreMenuOpen = false
                    appearanceSheetOpen = true
                }
                MoreMenuItem(
                    Icons.Default.AutoAwesome,
                    if (track.id in state.perSongDisabledMotionIds) "Enable Motion Art for This Song" else "Disable Motion Art for This Song"
                ) {
                    controller.togglePerSongMotion(track.id)
                    moreMenuOpen = false
                }
                MoreMenuItem(Icons.Default.Info, "Song Metadata & File Info") {
                    moreMenuOpen = false
                    openPanel(RightStageMode.INFO)
                }
                MoreMenuItem(Icons.Default.UploadFile, "Import .lrc / .ttml Lyrics") {
                    moreMenuOpen = false
                    lyricsPicker.launch(arrayOf("text/*", "*/*"))
                }
            }
        }
    }

    // PLAYER APPEARANCE QUICK-SHEET (1:1 port of FullPlayerModal.tsx)
    if (appearanceSheetOpen) {
        ModalBottomSheet(
            onDismissRequest = { appearanceSheetOpen = false },
            containerColor = Color(0xF5121216),
            dragHandle = { BottomSheetDefaults.DragHandle(color = Color.White.copy(alpha = 0.24f)) }
        ) {
            PlayerAppearanceQuickSheet(
                state = state,
                controller = controller
            )
        }
    }
}

@Composable
private fun PlayerHeaderCircleButton(
    icon: ImageVector,
    contentDescription: String,
    tint: Color = Color.White,
    iconSize: Dp = 20.dp,
    onClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .size(38.dp)
            .clip(CircleShape)
            .background(Color.White.copy(alpha = 0.09f))
            .border(1.dp, Color.White.copy(alpha = 0.13f), CircleShape)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Icon(icon, contentDescription = contentDescription, tint = tint, modifier = Modifier.size(iconSize))
    }
}

@Composable
private fun PlayerTimeline(
    state: LokalUiState,
    track: Track,
    onSeek: (Long) -> Unit
) {
    val duration = state.durationMs.coerceAtLeast(1L)
    var dragRatio by remember(track.id) { mutableStateOf<Float?>(null) }
    val progressRatio = dragRatio ?: (state.positionMs.toFloat() / duration.toFloat()).coerceIn(0f, 1f)
    val displayPosMs = (progressRatio * duration).toLong()
    val remainingMs = (duration - displayPosMs).coerceAtLeast(0L)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .height(54.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        if (state.seekbarStyle == SeekbarStyle.WAVEFORM) {
            val peaks = remember(track.id) { deterministicWaveformPeaks("${track.id}:${track.title}", 48) }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(34.dp)
                    .pointerInput(track.id, duration) {
                        detectTapGestures { offset ->
                            val r = (offset.x / size.width.coerceAtLeast(1)).coerceIn(0f, 1f)
                            onSeek((r * duration).toLong())
                        }
                    }
                    .pointerInput(track.id, duration) {
                        detectHorizontalDragGestures(
                            onDragEnd = {
                                dragRatio?.let { onSeek((it * duration).toLong()) }
                                dragRatio = null
                            },
                            onDragCancel = { dragRatio = null },
                            onHorizontalDrag = { change, _ ->
                                val r = (change.position.x / size.width.coerceAtLeast(1)).coerceIn(0f, 1f)
                                dragRatio = r
                            }
                        )
                    },
                horizontalArrangement = Arrangement.spacedBy(2.5.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                peaks.forEachIndexed { idx, pk ->
                    val pct = idx.toFloat() / peaks.size.toFloat()
                    val played = pct <= progressRatio
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight(pk.coerceIn(0.16f, 1.0f))
                            .clip(CircleShape)
                            .background(if (played) Color.White else Color.White.copy(alpha = 0.24f))
                    )
                }
            }
        } else {
            // Fixed-height custom hairline scrubber so tapping/dragging NEVER shifts sibling UI elements
            var dragging by remember(track.id) { mutableStateOf(false) }
            val thumbSize by animateDpAsState(if (dragging) 13.dp else 10.dp, label = "seekThumb")
            BoxWithConstraints(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(34.dp)
                    .pointerInput(track.id, duration) {
                        detectTapGestures { offset ->
                            val r = (offset.x / size.width.coerceAtLeast(1)).coerceIn(0f, 1f)
                            onSeek((r * duration).toLong())
                        }
                    }
                    .pointerInput(track.id, duration) {
                        detectHorizontalDragGestures(
                            onDragStart = { dragging = true },
                            onDragEnd = {
                                dragging = false
                                dragRatio?.let { onSeek((it * duration).toLong()) }
                                dragRatio = null
                            },
                            onDragCancel = {
                                dragging = false
                                dragRatio = null
                            },
                            onHorizontalDrag = { change, _ ->
                                change.consume()
                                dragRatio = (change.position.x / size.width.coerceAtLeast(1)).coerceIn(0f, 1f)
                            }
                        )
                    },
                contentAlignment = Alignment.CenterStart
            ) {
                val trackW = maxWidth
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(3.dp)
                        .clip(CircleShape)
                        .background(Color.White.copy(alpha = 0.24f))
                )
                Box(
                    modifier = Modifier
                        .fillMaxWidth(progressRatio)
                        .height(3.dp)
                        .clip(CircleShape)
                        .background(Color.White)
                )
                Box(
                    modifier = Modifier
                        .offset(x = ((trackW - thumbSize) * progressRatio).coerceAtLeast(0.dp))
                        .size(thumbSize)
                        .clip(CircleShape)
                        .background(Color.White)
                )
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = formatTimeMs(displayPosMs),
                style = TabularNumStyle,
                color = Color.White.copy(alpha = 0.68f)
            )
            Text(
                text = "-${formatTimeMs(remainingMs)}",
                style = TabularNumStyle,
                color = Color.White.copy(alpha = 0.68f)
            )
        }
    }
}

@Composable
private fun SculptedTransportRow(
    state: LokalUiState,
    controller: PlayerController
) {
    val palette = LocalLokalPalette.current
    val haptic = LocalHapticFeedback.current
    val playWidth by animateDpAsState(
        targetValue = if (state.isPlaying) 118.dp else 90.dp,
        animationSpec = tween(300, easing = LokalSpringEasing),
        label = "playPadWidth"
    )
    val playRadius by animateDpAsState(
        targetValue = if (state.isPlaying) 32.dp else 20.dp,
        animationSpec = tween(300, easing = LokalSpringEasing),
        label = "playPadRadius"
    )
    val playInteraction = remember { MutableInteractionSource() }
    val playPressed by playInteraction.collectIsPressedAsState()
    val playScale by animateFloatAsState(
        targetValue = if (playPressed) 0.91f else 1.0f,
        animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMedium),
        label = "playPadPressScale"
    )

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        IconButton(
            onClick = {
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                controller.toggleShuffle()
            },
            modifier = Modifier.size(40.dp)
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Icon(
                    Icons.Default.Shuffle,
                    "Smart Shuffle",
                    tint = if (state.shuffleEnabled) palette.accent else Color.White.copy(alpha = 0.65f),
                    modifier = Modifier.size(19.dp)
                )
                if (state.shuffleEnabled) {
                    Spacer(Modifier.height(2.dp))
                    Box(Modifier.size(4.dp).clip(CircleShape).background(palette.accent))
                }
            }
        }

        Row(
            modifier = Modifier.weight(1f).padding(horizontal = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally),
            verticalAlignment = Alignment.CenterVertically
        ) {
            SpringTransportPad(
                modifier = Modifier.weight(1f).widthIn(max = 82.dp).height(54.dp),
                onClick = {
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    controller.previousTrack()
                }
            ) {
                Icon(Icons.Default.SkipPrevious, "Previous", tint = Color.White, modifier = Modifier.size(26.dp))
            }

            // Morphing Play/Pause Central Pad
            Box(
                modifier = Modifier
                    .width(playWidth)
                    .height(58.dp)
                    .scale(playScale)
                    .shadow(
                        elevation = if (state.isPlaying) 18.dp else 10.dp,
                        shape = RoundedCornerShape(playRadius),
                        ambientColor = palette.accent,
                        spotColor = palette.accent
                    )
                    .clip(RoundedCornerShape(playRadius))
                    .background(palette.accent)
                    .clickable(
                        interactionSource = playInteraction,
                        indication = null,
                        onClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            controller.togglePlayPause()
                        }
                    ),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = if (state.isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                    contentDescription = "Play/Pause",
                    tint = palette.onAccent,
                    modifier = Modifier.size(28.dp)
                )
            }

            SpringTransportPad(
                modifier = Modifier.weight(1f).widthIn(max = 82.dp).height(54.dp),
                onClick = {
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    controller.nextTrack()
                }
            ) {
                Icon(Icons.Default.SkipNext, "Next", tint = Color.White, modifier = Modifier.size(26.dp))
            }
        }

        IconButton(
            onClick = {
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                controller.cycleRepeat()
            },
            modifier = Modifier.size(40.dp)
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Icon(
                    imageVector = if (state.repeatMode == RepeatMode.ONE) Icons.Default.RepeatOne else Icons.Default.Repeat,
                    contentDescription = "Repeat",
                    tint = if (state.repeatMode != RepeatMode.OFF) palette.accent else Color.White.copy(alpha = 0.65f),
                    modifier = Modifier.size(19.dp)
                )
                if (state.repeatMode != RepeatMode.OFF) {
                    Spacer(Modifier.height(2.dp))
                    Box(Modifier.size(4.dp).clip(CircleShape).background(palette.accent))
                }
            }
        }
    }
}

@Composable
private fun SpringTransportPad(
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
    content: @Composable BoxScope.() -> Unit
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.91f else 1.0f,
        animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMedium),
        label = "padScale"
    )
    val shape = RoundedCornerShape(LokalRadius.Xl)
    Box(
        modifier = modifier
            .scale(scale)
            .clip(shape)
            .background(Color.White.copy(alpha = 0.12f))
            .border(1.dp, Color.White.copy(alpha = 0.15f), shape)
            .clickable(interactionSource = interaction, indication = null, onClick = onClick),
        contentAlignment = Alignment.Center,
        content = content
    )
}

@Composable
private fun CompactVolumeBar(
    volume: Float,
    onVolumeChange: (Float) -> Unit,
    onToggleMute: () -> Unit
) {
    var dragging by remember { mutableStateOf(false) }
    val thumbSize by animateDpAsState(if (dragging) 11.dp else 9.dp, label = "volThumb")
    val clamped = volume.coerceIn(0f, 1f)

    Box(
        modifier = Modifier.fillMaxWidth(),
        contentAlignment = Alignment.Center
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth(0.62f)
                .widthIn(min = 164.dp, max = 212.dp)
                .height(24.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            BoxWithConstraints(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .pointerInput(Unit) {
                        detectTapGestures { offset ->
                            val frac = (offset.x / size.width.coerceAtLeast(1)).coerceIn(0f, 1f)
                            onVolumeChange(frac)
                        }
                    }
                    .pointerInput(Unit) {
                        detectHorizontalDragGestures(
                            onDragStart = { dragging = true },
                            onDragEnd = { dragging = false },
                            onDragCancel = { dragging = false },
                            onHorizontalDrag = { change, _ ->
                                change.consume()
                                val frac = (change.position.x / size.width.coerceAtLeast(1)).coerceIn(0f, 1f)
                                onVolumeChange(frac)
                            }
                        )
                    },
                contentAlignment = Alignment.CenterStart
            ) {
                val trackW = maxWidth
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(3.dp)
                        .clip(CircleShape)
                        .background(Color.White.copy(alpha = 0.22f))
                )
                Box(
                    modifier = Modifier
                        .fillMaxWidth(clamped)
                        .height(3.dp)
                        .clip(CircleShape)
                        .background(Color.White.copy(alpha = 0.92f))
                )
                Box(
                    modifier = Modifier
                        .offset(x = ((trackW - thumbSize) * clamped).coerceAtLeast(0.dp))
                        .size(thumbSize)
                        .clip(CircleShape)
                        .background(Color.White)
                )
            }
            Icon(
                imageVector = if (clamped <= 0.01f) Icons.AutoMirrored.Filled.VolumeOff else Icons.AutoMirrored.Filled.VolumeUp,
                contentDescription = "Mute/Unmute",
                tint = Color.White.copy(alpha = 0.78f),
                modifier = Modifier
                    .size(16.dp)
                    .clickable(onClick = onToggleMute)
            )
        }
    }
}

@Composable
private fun FooterPillChip(
    icon: ImageVector,
    label: String,
    active: Boolean,
    badge: String? = null,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val palette = LocalLokalPalette.current
    val shape = RoundedCornerShape(50)
    Row(
        modifier = modifier
            .height(38.dp)
            .clip(shape)
            .background(if (active) Color.White.copy(alpha = 0.22f) else Color.White.copy(alpha = 0.08f))
            .border(
                1.dp,
                if (active) Color.White.copy(alpha = 0.45f) else Color.White.copy(alpha = 0.16f),
                shape
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterHorizontally)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = if (active) Color.White else Color.White.copy(alpha = 0.82f),
            modifier = Modifier.size(14.dp)
        )
        Text(
            text = label,
            fontSize = LokalType.Caption,
            fontWeight = FontWeight.Medium,
            color = if (active) Color.White else Color.White.copy(alpha = 0.85f),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        if (badge != null) {
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .background(palette.accent.copy(alpha = 0.24f))
                    .padding(horizontal = 6.dp, vertical = 1.dp)
            ) {
                Text(
                    text = badge,
                    fontFamily = DMMonoFontFamily,
                    fontSize = LokalType.Micro,
                    color = palette.accent,
                    maxLines = 1
                )
            }
        }
    }
}

@Composable
private fun VideoStageBox(
    track: Track,
    isPlaying: Boolean,
    progressRatio: Float,
    fillMode: Boolean,
    onToggleFill: () -> Unit,
    onClose: () -> Unit
) {
    val palette = LocalLokalPalette.current
    val peaks = remember(track.id) { deterministicWaveformPeaks(track.id, 32) }
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .aspectRatio(16f / 9f)
            .clip(RoundedCornerShape(LokalRadius.Lg))
            .background(Color.Black)
            .border(1.dp, Color.White.copy(alpha = 0.16f), RoundedCornerShape(LokalRadius.Lg))
    ) {
        if (!track.artworkUri.isNullOrBlank()) {
            AsyncImage(
                model = track.artworkUri,
                contentDescription = track.title,
                contentScale = if (fillMode) ContentScale.Crop else ContentScale.Fit,
                modifier = Modifier.fillMaxSize()
            )
        }
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        listOf(Color.Black.copy(alpha = 0.35f), Color.Transparent, Color.Black.copy(alpha = 0.72f))
                    )
                )
        )
        Row(
            modifier = Modifier.fillMaxWidth().padding(10.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .background(Color.Black.copy(alpha = 0.58f))
                    .padding(horizontal = 10.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                Icon(Icons.Default.Movie, null, tint = palette.accent, modifier = Modifier.size(12.dp))
                Text("Matched Music Video · InnerTubeX", fontSize = LokalType.Caption, color = Color.White)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(Color.Black.copy(alpha = 0.58f))
                        .clickable(onClick = onToggleFill)
                        .padding(horizontal = 9.dp, vertical = 4.dp)
                ) {
                    Text(if (fillMode) "Fill" else "Fit", fontSize = LokalType.Caption, color = Color.White)
                }
                Box(
                    modifier = Modifier
                        .size(26.dp)
                        .clip(CircleShape)
                        .background(Color.Black.copy(alpha = 0.58f))
                        .clickable(onClick = onClose),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.Default.Close, "Close video", tint = Color.White, modifier = Modifier.size(14.dp))
                }
            }
        }
        Row(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .height(28.dp)
                .padding(horizontal = 14.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(3.dp),
            verticalAlignment = Alignment.Bottom
        ) {
            peaks.forEachIndexed { idx, pk ->
                val h = if (isPlaying) pk else (pk * 0.3f).coerceAtLeast(0.14f)
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight(h)
                        .clip(CircleShape)
                        .background(if (idx / 32f <= progressRatio) palette.accent else Color.White.copy(alpha = 0.30f))
                )
            }
        }
    }
}

// ===================== SPACE MODE (Fullscreen Cinema-Subtitle Lyrics) =====================

@Composable
private fun SpaceModeOverlay(
    state: LokalUiState,
    controller: PlayerController,
    onExit: () -> Unit
) {
    val palette = LocalLokalPalette.current
    val track = state.currentTrack ?: return
    var controlsVisible by remember { mutableStateOf(true) }
    BackHandler(onBack = onExit)

    val coverScale by animateFloatAsState(
        targetValue = if (state.isPlaying) 1.0f else 0.92f,
        animationSpec = spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessLow),
        label = "spaceCover"
    )
    val playWidth by animateDpAsState(
        targetValue = if (state.isPlaying) 104.dp else 78.dp,
        animationSpec = tween(280, easing = LokalSpringEasing),
        label = "spacePlayWidth"
    )
    val playRadius by animateDpAsState(
        targetValue = if (state.isPlaying) 30.dp else 18.dp,
        animationSpec = tween(280, easing = LokalSpringEasing),
        label = "spacePlayRadius"
    )

    val lines = state.lyricsDocument?.lines.orEmpty()
    val activeIdx = state.activeLyricLineIndex?.takeIf { it in lines.indices } ?: 0
    val activeLine = lines.getOrNull(activeIdx)
    val nextLine = lines.getOrNull(activeIdx + 1)

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF0A090C))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null
            ) { controlsVisible = !controlsVisible }
    ) {
        AmbientMeshBackdrop(
            artworkUri = track.artworkUri,
            seed = track.album,
            blurIntensity = state.backgroundBlurIntensity.coerceAtLeast(85),
            renderingBudget = state.renderingBudget,
            animate = state.isPlaying
        )

        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(horizontal = 22.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            // Short-lived Space Header
            Box(modifier = Modifier.fillMaxWidth().height(56.dp)) {
                androidx.compose.animation.AnimatedVisibility(
                    visible = controlsVisible,
                    enter = fadeIn(tween(220)),
                    exit = fadeOut(tween(220)),
                    modifier = Modifier.fillMaxSize()
                ) {
                    Row(
                        modifier = Modifier.fillMaxSize(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .background(Color.White.copy(alpha = 0.12f))
                                .border(1.dp, Color.White.copy(alpha = 0.18f), RoundedCornerShape(50))
                                .clickable(onClick = onExit)
                                .padding(horizontal = 14.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            Icon(Icons.Default.CloseFullscreen, null, tint = Color.White, modifier = Modifier.size(14.dp))
                            Text("Exit Space", fontSize = LokalType.Small, fontWeight = FontWeight.Medium, color = Color.White)
                        }

                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            SpaceToggleChip(
                                label = "Translate",
                                active = state.showLyricsTranslation,
                                onClick = {
                                    controller.setLyricsDisplayPrefs(
                                        showTranslation = !state.showLyricsTranslation,
                                        showRomanization = false
                                    )
                                }
                            )
                            SpaceToggleChip(
                                label = "Romaji",
                                active = state.showLyricsRomanization,
                                onClick = {
                                    controller.setLyricsDisplayPrefs(
                                        showRomanization = !state.showLyricsRomanization,
                                        showTranslation = false
                                    )
                                }
                            )
                        }
                    }
                }
            }

            // Centered Floating Cover + Cinema Subtitles
            Column(
                modifier = Modifier.weight(1f).fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                ResponsiveTrackArtwork(
                    artworkUri = track.artworkUri,
                    cornerRadius = LokalRadius.Xl,
                    seed = "${track.artist}:${track.album}",
                    showBorder = true,
                    modifier = Modifier
                        .size(180.dp)
                        .scale(coverScale)
                        .shadow(28.dp, RoundedCornerShape(LokalRadius.Xl), ambientColor = Color.Black, spotColor = Color.Black)
                )

                Spacer(Modifier.height(34.dp))

                if (activeLine != null) {
                    val annotated = buildAnnotatedString {
                        if (activeLine.words.isNotEmpty() && state.prioritizeSyllableLyrics) {
                            activeLine.words.forEachIndexed { wi, word ->
                                val sung = state.positionMs >= word.startMs
                                withStyle(
                                    SpanStyle(
                                        color = if (sung) Color.White else Color.White.copy(alpha = 0.34f),
                                        shadow = if (sung) Shadow(color = Color.White.copy(alpha = 0.45f), blurRadius = 24f) else null
                                    )
                                ) {
                                    append(word.text)
                                }
                                if (wi < activeLine.words.lastIndex && !word.text.endsWith(" ")) append(" ")
                            }
                        } else {
                            withStyle(
                                SpanStyle(
                                    color = Color.White,
                                    shadow = Shadow(color = Color.White.copy(alpha = 0.35f), blurRadius = 20f)
                                )
                            ) {
                                append(activeLine.text)
                            }
                        }
                    }
                    Text(
                        text = annotated,
                        fontFamily = CalSansFontFamily,
                        fontSize = LokalType.Hero,
                        lineHeight = 38.sp,
                        fontWeight = FontWeight.SemiBold,
                        textAlign = TextAlign.Center,
                        maxLines = 4,
                        overflow = TextOverflow.Ellipsis
                    )

                    if (state.showLyricsTranslation && !activeLine.translation.isNullOrBlank()) {
                        Spacer(Modifier.height(10.dp))
                        Text(
                            text = activeLine.translation,
                            fontSize = LokalType.Title,
                            color = Color.White.copy(alpha = 0.76f),
                            textAlign = TextAlign.Center
                        )
                    }
                    if (state.showLyricsRomanization && !activeLine.romanization.isNullOrBlank()) {
                        Spacer(Modifier.height(8.dp))
                        Text(
                            text = activeLine.romanization,
                            fontFamily = DMMonoFontFamily,
                            fontSize = LokalType.Body,
                            color = Color.White.copy(alpha = 0.62f),
                            textAlign = TextAlign.Center
                        )
                    }
                }

                if (nextLine != null) {
                    Spacer(Modifier.height(16.dp))
                    Text(
                        text = nextLine.text,
                        fontFamily = CalSansFontFamily,
                        fontSize = LokalType.TitleLarge,
                        lineHeight = 25.sp,
                        color = Color.White.copy(alpha = 0.36f),
                        textAlign = TextAlign.Center,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            // Tap-to-Hide Transport
            AnimatedVisibility(visible = controlsVisible, enter = fadeIn(tween(220)), exit = fadeOut(tween(220))) {
                Column(
                    modifier = Modifier.widthIn(max = 460.dp).fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    val dur = state.durationMs.coerceAtLeast(1L)
                    var drag by remember(track.id) { mutableStateOf<Float?>(null) }
                    Slider(
                        value = drag ?: (state.positionMs.toFloat() / dur.toFloat()).coerceIn(0f, 1f),
                        onValueChange = { drag = it },
                        onValueChangeFinished = {
                            drag?.let { controller.seekTo((it * dur).toLong()) }
                            drag = null
                        },
                        colors = SliderDefaults.colors(
                            thumbColor = Color.White,
                            activeTrackColor = Color.White,
                            inactiveTrackColor = Color.White.copy(alpha = 0.22f)
                        )
                    )
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        SpringTransportPad(modifier = Modifier.size(width = 56.dp, height = 46.dp), onClick = { controller.previousTrack() }) {
                            Icon(Icons.Default.SkipPrevious, "Previous", tint = Color.White, modifier = Modifier.size(22.dp))
                        }
                        Box(
                            modifier = Modifier
                                .width(playWidth)
                                .height(50.dp)
                                .clip(RoundedCornerShape(playRadius))
                                .background(Color.White)
                                .clickable { controller.togglePlayPause() },
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                if (state.isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                                "Play/Pause",
                                tint = Color(0xFF0A0A0C),
                                modifier = Modifier.size(24.dp)
                            )
                        }
                        SpringTransportPad(modifier = Modifier.size(width = 56.dp, height = 46.dp), onClick = { controller.nextTrack() }) {
                            Icon(Icons.Default.SkipNext, "Next", tint = Color.White, modifier = Modifier.size(22.dp))
                        }
                    }
                    Text(
                        text = "Tap anywhere to hide or reveal controls",
                        fontSize = LokalType.Caption,
                        color = Color.White.copy(alpha = 0.42f),
                        modifier = Modifier.padding(bottom = 10.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun SpaceToggleChip(label: String, active: Boolean, onClick: () -> Unit) {
    val palette = LocalLokalPalette.current
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(if (active) palette.accent else Color.White.copy(alpha = 0.10f))
            .border(1.dp, if (active) Color.Transparent else Color.White.copy(alpha = 0.16f), RoundedCornerShape(50))
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 7.dp)
    ) {
        Text(
            text = label,
            fontSize = LokalType.Small,
            fontWeight = FontWeight.Medium,
            color = if (active) palette.onAccent else Color.White
        )
    }
}

// ===================== RIGHT STAGE PANELS =====================

@Composable
private fun LyricsStagePanel(
    state: LokalUiState,
    controller: PlayerController,
    hasSyncedLyrics: Boolean,
    onOpenSpace: () -> Unit,
    onImportLyrics: () -> Unit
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
            modifier = Modifier.fillMaxSize().padding(20.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Icon(Icons.Default.FormatQuote, null, tint = Color.White.copy(alpha = 0.35f), modifier = Modifier.size(34.dp))
            Spacer(Modifier.height(10.dp))
            Text("Instrumental / No Synced Lyrics", fontFamily = CalSansFontFamily, fontSize = LokalType.Heading, color = Color.White, textAlign = TextAlign.Center)
            Spacer(Modifier.height(6.dp))
            Text(
                "Import a local .lrc or .ttml file or fetch synced lyrics from BetterLyrics / LRCLIB.",
                fontSize = LokalType.Body,
                color = Color.White.copy(alpha = 0.62f),
                textAlign = TextAlign.Center
            )
            Spacer(Modifier.height(16.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = { state.currentTrack?.let { controller.loadLyricsForTrack(it, forceNetwork = true) } },
                    colors = ButtonDefaults.buttonColors(containerColor = palette.accent, contentColor = palette.onAccent),
                    shape = RoundedCornerShape(50)
                ) {
                    Text("Fetch Online", fontWeight = FontWeight.SemiBold)
                }
                OutlinedButton(
                    onClick = onImportLyrics,
                    shape = RoundedCornerShape(50)
                ) {
                    Text("Import .lrc / .ttml", color = Color.White)
                }
            }
        }
        return
    }

    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(bottom = 10.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "${doc.provider} · ${if (doc.wordSynced) "Syllable" else if (doc.synced) "Synced" else "Plain"}",
                fontFamily = DMMonoFontFamily,
                fontSize = LokalType.Caption,
                color = Color.White.copy(alpha = 0.72f)
            )
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "Import .lrc",
                    fontSize = LokalType.Small,
                    color = Color.White.copy(alpha = 0.65f),
                    modifier = Modifier.clickable(onClick = onImportLyrics)
                )
                if (hasSyncedLyrics) {
                    Text(
                        "Space",
                        fontSize = LokalType.Small,
                        fontWeight = FontWeight.SemiBold,
                        color = palette.accent,
                        modifier = Modifier.clickable(onClick = onOpenSpace)
                    )
                }
            }
        }
        HorizontalDivider(color = Color.White.copy(alpha = 0.12f))

        if (doc.lines.isNotEmpty()) {
            LazyColumn(
                state = listState,
                contentPadding = PaddingValues(vertical = 24.dp),
                verticalArrangement = Arrangement.spacedBy(18.dp)
            ) {
                itemsIndexed(doc.lines) { idx, line ->
                    val isCurrent = idx == state.activeLyricLineIndex
                    val color by animateColorAsState(
                        if (isCurrent) Color.White else Color.White.copy(alpha = 0.36f),
                        label = "lyricLineColor"
                    )
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(LokalRadius.Md))
                            .clickable { controller.seekTo(line.startMs) }
                            .padding(vertical = 3.dp)
                    ) {
                        if (isCurrent && line.words.isNotEmpty() && state.prioritizeSyllableLyrics) {
                            val wordText = buildAnnotatedString {
                                line.words.forEachIndexed { wi, w ->
                                    val sung = state.positionMs >= w.startMs
                                    withStyle(
                                        SpanStyle(
                                            color = if (sung) Color.White else Color.White.copy(alpha = 0.40f),
                                            shadow = if (sung) Shadow(color = Color.White.copy(alpha = 0.42f), blurRadius = 18f) else null
                                        )
                                    ) {
                                        append(w.text)
                                    }
                                    if (wi < line.words.lastIndex && !w.text.endsWith(" ")) append(" ")
                                }
                            }
                            Text(
                                text = wordText,
                                fontFamily = CalSansFontFamily,
                                fontSize = LokalType.DisplayLarge,
                                lineHeight = 33.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        } else {
                            Text(
                                text = line.text,
                                fontFamily = CalSansFontFamily,
                                color = color,
                                fontSize = if (isCurrent) LokalType.DisplayLarge else LokalType.Heading,
                                lineHeight = if (isCurrent) 33.sp else 27.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                        if (state.showLyricsTranslation && !line.translation.isNullOrBlank()) {
                            Text(line.translation, fontSize = LokalType.BodyLarge, color = Color.White.copy(alpha = 0.65f))
                        }
                        if (state.showLyricsRomanization && !line.romanization.isNullOrBlank()) {
                            Text(line.romanization, fontFamily = DMMonoFontFamily, fontSize = LokalType.Small, color = Color.White.copy(alpha = 0.50f))
                        }
                    }
                }
            }
        } else {
            Text(
                text = doc.plainText,
                color = Color.White.copy(alpha = 0.88f),
                fontSize = LokalType.Title,
                lineHeight = 25.sp,
                modifier = Modifier.verticalScroll(rememberScrollState()).padding(vertical = 14.dp)
            )
        }
    }
}

@Composable
private fun QueueStagePanel(state: LokalUiState, controller: PlayerController) {
    val palette = LocalLokalPalette.current
    val listState = rememberLazyListState()
    val haptic = LocalHapticFeedback.current
    var draggingIdx by remember { mutableIntStateOf(-1) }
    var dragOffset by remember { mutableFloatStateOf(0f) }
    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(bottom = 10.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("Up Next", fontFamily = CalSansFontFamily, fontSize = LokalType.TitleLarge, color = Color.White)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    "${(state.currentIndex + 1).coerceAtLeast(0)} / ${state.queue.size}",
                    fontFamily = DMMonoFontFamily,
                    fontSize = LokalType.Small,
                    color = Color.White.copy(alpha = 0.62f)
                )
                Text(
                    "Clear",
                    fontSize = LokalType.Small,
                    color = palette.danger,
                    modifier = Modifier.clickable { controller.clearQueue() }
                )
            }
        }
        HorizontalDivider(color = Color.White.copy(alpha = 0.12f))
        LazyColumn(
            state = listState,
            contentPadding = PaddingValues(vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            itemsIndexed(state.queue) { idx, item ->
                val isCur = idx == state.currentIndex
                val lifted = idx == draggingIdx
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .zIndex(if (lifted) 1f else 0f)
                        .graphicsLayer {
                            translationY = if (lifted) dragOffset else 0f
                            val lift = if (lifted) 1.03f else 1f
                            scaleX = lift
                            scaleY = lift
                            shadowElevation = if (lifted) 16.dp.toPx() else 0f
                            shape = RoundedCornerShape(LokalRadius.Md)
                            clip = false
                        }
                        .clip(RoundedCornerShape(LokalRadius.Md))
                        .background(
                            when {
                                lifted -> Color(0xFF26242B)
                                isCur -> Color.White.copy(alpha = 0.09f)
                                else -> Color.Transparent
                            }
                        )
                        .clickable { controller.jumpToQueueIndex(idx) }
                        .padding(horizontal = 8.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        "${idx + 1}",
                        fontFamily = DMMonoFontFamily,
                        fontSize = LokalType.Caption,
                        color = if (isCur) palette.accent else Color.White.copy(alpha = 0.45f),
                        modifier = Modifier.width(20.dp),
                        textAlign = TextAlign.Center
                    )
                    TrackArtwork(artworkUri = item.artworkUri, size = 38.dp, cornerRadius = LokalRadius.Sm, seed = item.album)
                    Column(modifier = Modifier.weight(1f)) {
                        Text(item.title, fontSize = LokalType.BodyLarge, fontWeight = FontWeight.Medium, color = if (isCur) palette.accent else Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text("${item.artist} · ${formatTrackSpec(item)}", fontSize = LokalType.Small, color = Color.White.copy(alpha = 0.60f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    IconButton(onClick = { controller.removeFromQueue(idx) }, modifier = Modifier.size(30.dp)) {
                        Icon(Icons.Default.Close, "Remove", tint = Color.White.copy(alpha = 0.45f), modifier = Modifier.size(16.dp))
                    }
                    Icon(
                        imageVector = Icons.Default.DragHandle,
                        contentDescription = "Hold and drag to reorder",
                        tint = Color.White.copy(alpha = if (lifted) 0.9f else 0.45f),
                        modifier = Modifier
                            .size(30.dp)
                            .padding(4.dp)
                            .pointerInput(Unit) {
                                detectDragGesturesAfterLongPress(
                                    onDragStart = {
                                        draggingIdx = idx
                                        dragOffset = 0f
                                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                    },
                                    onDrag = { change, amount ->
                                        change.consume()
                                        dragOffset += amount.y
                                        val items = listState.layoutInfo.visibleItemsInfo
                                        val cur = items.firstOrNull { it.index == draggingIdx }
                                        if (cur != null) {
                                            val center = cur.offset + cur.size / 2f + dragOffset
                                            val target = items.firstOrNull {
                                                it.index != draggingIdx && center >= it.offset && center <= it.offset + it.size
                                            }
                                            if (target != null) {
                                                controller.moveQueueItem(draggingIdx, target.index)
                                                dragOffset += (cur.offset - target.offset).toFloat()
                                                draggingIdx = target.index
                                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                            }
                                        }
                                    },
                                    onDragEnd = { draggingIdx = -1; dragOffset = 0f },
                                    onDragCancel = { draggingIdx = -1; dragOffset = 0f }
                                )
                            }
                    )
                }
                HorizontalDivider(color = Color.White.copy(alpha = 0.06f))
            }
        }
    }
}

@Composable
private fun EqStagePanel(state: LokalUiState, controller: PlayerController) {
    val palette = LocalLokalPalette.current
    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text("10-Band EQ & AutoEQ", fontFamily = CalSansFontFamily, fontSize = LokalType.TitleLarge, color = Color.White)
                Text("Android DSP · Honestly reported as Non-Bit-Perfect", fontSize = LokalType.Small, color = Color.White.copy(alpha = 0.60f))
            }
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .background(if (state.eqEnabled) palette.accent else Color.White.copy(alpha = 0.14f))
                    .clickable { controller.setEqEnabled(!state.eqEnabled) }
                    .padding(horizontal = 14.dp, vertical = 7.dp)
            ) {
                Text(
                    if (state.eqEnabled) "Active" else "Bypassed",
                    fontSize = LokalType.Small,
                    fontWeight = FontWeight.SemiBold,
                    color = if (state.eqEnabled) palette.onAccent else Color.White
                )
            }
        }

        // Presets
        Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            state.eqCatalog.presets.forEach { preset ->
                val active = state.eqEnabled && state.activeEqPresetId == preset.id
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(if (active) palette.accent else Color.White.copy(alpha = 0.10f))
                        .clickable { controller.selectEqPreset(preset) }
                        .padding(horizontal = 12.dp, vertical = 7.dp)
                ) {
                    Text(preset.name, fontSize = LokalType.Small, fontWeight = FontWeight.Medium, color = if (active) palette.onAccent else Color.White)
                }
            }
        }

        // 10 Band Sliders
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            state.eqCatalog.bands.forEach { band ->
                val gain = state.customEqGainsDb.getOrElse(band.index) { 0f }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(band.label, fontFamily = DMMonoFontFamily, fontSize = LokalType.Caption, color = Color.White.copy(alpha = 0.72f), modifier = Modifier.width(38.dp))
                    Slider(
                        value = gain,
                        onValueChange = { controller.setEqBandGain(band.index, it) },
                        valueRange = -12f..12f,
                        modifier = Modifier.weight(1f),
                        colors = SliderDefaults.colors(
                            thumbColor = palette.accent,
                            activeTrackColor = palette.accent,
                            inactiveTrackColor = Color.White.copy(alpha = 0.16f)
                        )
                    )
                    Text("%+.1f".format(gain), fontFamily = DMMonoFontFamily, fontSize = LokalType.Caption, color = palette.accent, modifier = Modifier.width(40.dp), textAlign = TextAlign.End)
                }
            }
        }

        // AutoEQ Headphone Profiles
        Text("AutoEQ Headphone Compensation", fontSize = LokalType.Small, fontWeight = FontWeight.Medium, color = Color.White.copy(alpha = 0.62f))
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            LOKAL_AUTO_EQ_PROFILES.chunked(2).forEach { pair ->
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    pair.forEach { hp ->
                        val active = state.eqEnabled && state.activeEqPresetId == "autoeq_${hp.id}"
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(LokalRadius.Md))
                                .background(if (active) palette.accent else Color.White.copy(alpha = 0.09f))
                                .clickable { controller.applyAutoEqProfile(hp) }
                                .padding(horizontal = 12.dp, vertical = 9.dp)
                        ) {
                            Text("${hp.brand} ${hp.model}", fontSize = LokalType.Small, fontWeight = FontWeight.SemiBold, color = if (active) palette.onAccent else Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(hp.formFactor, fontSize = LokalType.Caption, color = if (active) palette.onAccent.copy(alpha = 0.75f) else Color.White.copy(alpha = 0.60f))
                        }
                    }
                    if (pair.size == 1) Spacer(Modifier.weight(1f))
                }
            }
        }
    }
}

@Composable
private fun SignalStagePanel(verdict: SignalPathVerdict?) {
    val palette = LocalLokalPalette.current
    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text("HONEST SIGNAL TELEMETRY", fontFamily = DMMonoFontFamily, fontSize = LokalType.Caption, color = palette.accent)
        if (verdict == null) {
            Text("Play any track to inspect the active audio signal path.", color = Color.White.copy(alpha = 0.65f))
            return
        }
        Text(verdict.verdictTitle, fontFamily = CalSansFontFamily, fontSize = LokalType.Heading, color = Color.White)
        Text(verdict.verdictDetail, fontSize = LokalType.Body, color = Color.White.copy(alpha = 0.70f))
        HorizontalDivider(color = Color.White.copy(alpha = 0.12f))

        verdict.stages.forEachIndexed { idx, st ->
            Row(
                modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Top
            ) {
                Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
                    Text("0${idx + 1}  ${st.title}", fontSize = LokalType.BodyLarge, fontWeight = FontWeight.Medium, color = Color.White)
                    Text(st.detail, fontSize = LokalType.Small, color = Color.White.copy(alpha = 0.65f))
                }
                Text(
                    text = if (st.altersSignal) "Modified" else "Pass",
                    fontFamily = DMMonoFontFamily,
                    fontSize = LokalType.Caption,
                    color = if (st.altersSignal) palette.warning else palette.success
                )
            }
            HorizontalDivider(color = Color.White.copy(alpha = 0.08f))
        }

        verdict.warnings.forEach { warn ->
            Text("• $warn", fontSize = LokalType.Small, color = palette.warning)
        }
    }
}

@Composable
private fun OutputStagePanel(
    state: LokalUiState,
    controller: PlayerController,
    onOpenLinkTab: () -> Unit
) {
    val palette = LocalLokalPalette.current
    LaunchedEffect(Unit) {
        if (state.castDevices.isEmpty() && !state.isDiscoveringCast) {
            controller.discoverCastDevices()
        }
    }

    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("Audio Output", fontFamily = CalSansFontFamily, fontSize = LokalType.TitleLarge, color = Color.White)
            if (state.isDiscoveringCast) {
                CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp, color = palette.accent)
            } else {
                IconButton(onClick = { controller.discoverCastDevices() }) {
                    Icon(Icons.Default.Refresh, "Scan for speakers", tint = palette.accent)
                }
            }
        }
        state.castError?.let {
            Text(it, fontSize = LokalType.Small, color = palette.danger)
        }
        HorizontalDivider(color = Color.White.copy(alpha = 0.12f))

        // This device / Phone speaker
        val isLocal = state.activeCastDevice == null
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(LokalRadius.Md))
                .background(if (isLocal) Color.White.copy(alpha = 0.12f) else Color.White.copy(alpha = 0.05f))
                .clickable { controller.selectLocalOutputRoute("__phone__") }
                .padding(12.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Icon(Icons.Default.Smartphone, null, tint = if (isLocal) palette.accent else Color.White.copy(alpha = 0.78f), modifier = Modifier.size(18.dp))
                Column {
                    Text("This Device (${state.activeOutputDeviceName.takeIf { isLocal } ?: "Phone Speaker"})", fontSize = LokalType.BodyLarge, fontWeight = FontWeight.Medium, color = Color.White)
                    Text("Android OS Mixer · Media3 ExoPlayer", fontSize = LokalType.Caption, color = Color.White.copy(alpha = 0.58f))
                }
            }
            if (isLocal) Icon(Icons.Default.Check, null, tint = palette.accent, modifier = Modifier.size(18.dp))
        }

        // Local MediaRouter Bluetooth/USB routes
        state.localOutputRoutes.forEach { route ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(LokalRadius.Md))
                    .background(if (isLocal && route.selected) Color.White.copy(alpha = 0.12f) else Color.White.copy(alpha = 0.05f))
                    .clickable { controller.selectLocalOutputRoute(route.id) }
                    .padding(12.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Icon(Icons.Default.Headphones, null, tint = if (isLocal && route.selected) palette.accent else Color.White.copy(alpha = 0.78f), modifier = Modifier.size(18.dp))
                    Column {
                        Text(route.name, fontSize = LokalType.BodyLarge, fontWeight = FontWeight.Medium, color = Color.White)
                        Text(route.type, fontSize = LokalType.Caption, color = Color.White.copy(alpha = 0.58f))
                    }
                }
                if (isLocal && route.selected) Icon(Icons.Default.Check, null, tint = palette.accent, modifier = Modifier.size(18.dp))
            }
        }

        // Google Home / Chromecast & Sonos / DLNA Speakers
        Text("CAST, SONOS & GOOGLE HOME", fontFamily = DMMonoFontFamily, fontSize = LokalType.Micro, color = palette.accent, modifier = Modifier.padding(top = 4.dp))
        if (state.castDevices.isEmpty() && !state.isDiscoveringCast) {
            Text(
                "No Google Home, Chromecast, Sonos, or DLNA speakers found yet. Ensure you're on the same Wi-Fi and tap refresh.",
                fontSize = LokalType.Small,
                color = Color.White.copy(alpha = 0.60f)
            )
        }
        state.castDevices.forEach { dev ->
            val selected = state.activeCastDevice?.id == dev.id && state.activeCastDevice.backend == dev.backend
            val badge = when {
                dev.backend == "chromecast" -> "Google Cast"
                dev.isSonos -> "Sonos"
                else -> "DLNA"
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(LokalRadius.Md))
                    .background(if (selected) Color.White.copy(alpha = 0.14f) else Color.White.copy(alpha = 0.06f))
                    .border(
                        if (selected) 1.dp else 0.dp,
                        if (selected) palette.accent else Color.Transparent,
                        RoundedCornerShape(LokalRadius.Md)
                    )
                    .clickable(enabled = !state.castBusy) {
                        if (selected) controller.disconnectCastDevice() else controller.connectCastDevice(dev)
                    }
                    .padding(12.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.weight(1f)) {
                    Icon(
                        if (dev.isSonos) Icons.Default.Speaker else Icons.Default.Cast,
                        null,
                        tint = if (selected) palette.accent else Color.White.copy(alpha = 0.85f),
                        modifier = Modifier.size(18.dp)
                    )
                    Column {
                        Text(dev.name, fontSize = LokalType.BodyLarge, fontWeight = FontWeight.Medium, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(badge, fontSize = LokalType.Caption, color = Color.White.copy(alpha = 0.60f))
                    }
                }
                if (selected) {
                    Text("Disconnect", fontSize = LokalType.Caption, fontWeight = FontWeight.SemiBold, color = palette.accent)
                }
            }
        }

        HorizontalDivider(color = Color.White.copy(alpha = 0.12f))

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(LokalRadius.Md))
                .background(Color.White.copy(alpha = 0.07f))
                .clickable {
                    if (state.remoteState.connected) controller.handoffPushToDesktop() else onOpenLinkTab()
                }
                .padding(12.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.weight(1f)) {
                Icon(Icons.Default.Laptop, null, tint = Color.White.copy(alpha = 0.85f), modifier = Modifier.size(18.dp))
                Column {
                    Text(
                        if (state.remoteState.connected) state.remoteState.deviceName else "Lokal Link v2 · Pair Desktop",
                        fontSize = LokalType.BodyLarge,
                        fontWeight = FontWeight.Medium,
                        color = Color.White
                    )
                    Text(
                        if (state.remoteState.connected) "Handoff at ${formatTimeMs(state.positionMs)}" else "Discover desktop peers on LAN",
                        fontSize = LokalType.Small,
                        color = Color.White.copy(alpha = 0.60f)
                    )
                }
            }
            Text(
                if (state.remoteState.connected) "Handoff →" else "Open →",
                fontSize = LokalType.Small,
                fontWeight = FontWeight.SemiBold,
                color = palette.accent
            )
        }
    }
}

@Composable
private fun SleepAndSpeedStagePanel(
    state: LokalUiState,
    controller: PlayerController
) {
    val palette = LocalLokalPalette.current
    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Text("Sleep Timer & Playback Speed", fontFamily = CalSansFontFamily, fontSize = LokalType.TitleLarge, color = Color.White)
        HorizontalDivider(color = Color.White.copy(alpha = 0.12f))

        val sleepText = state.sleepTimerRemainingSec?.let { "${it / 60}m ${it % 60}s" } ?: "Off"
        Text("Sleep Timer ($sleepText)", fontSize = LokalType.Body, color = Color.White.copy(alpha = 0.72f))
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
            listOf(null to "Off", 15 to "15m", 30 to "30m", 45 to "45m", 60 to "60m").forEach { (mins, label) ->
                val active = (mins == null && state.sleepTimerRemainingSec == null)
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(50))
                        .background(if (active) palette.accent else Color.White.copy(alpha = 0.10f))
                        .clickable { controller.setSleepTimerMinutes(mins) }
                        .padding(vertical = 8.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(label, fontFamily = DMMonoFontFamily, fontSize = LokalType.Small, color = if (active) palette.onAccent else Color.White)
                }
            }
        }

        HorizontalDivider(color = Color.White.copy(alpha = 0.12f))

        Text("Playback Speed (${"%.2f×".format(state.playbackSpeed)})", fontSize = LokalType.Body, color = Color.White.copy(alpha = 0.72f))
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
            listOf(0.75f, 1.0f, 1.25f, 1.5f, 2.0f).forEach { spd ->
                val active = abs(state.playbackSpeed - spd) < 0.01f
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(50))
                        .background(if (active) palette.accent else Color.White.copy(alpha = 0.10f))
                        .clickable { controller.setPlaybackSpeed(spd) }
                        .padding(vertical = 8.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text("${"%.2g".format(spd)}×", fontFamily = DMMonoFontFamily, fontSize = LokalType.Small, color = if (active) palette.onAccent else Color.White)
                }
            }
        }
    }
}

@Composable
private fun TrackInfoStagePanel(track: Track, state: LokalUiState) {
    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Text("Song Metadata & Audio File", fontFamily = CalSansFontFamily, fontSize = LokalType.TitleLarge, color = Color.White)
        Text("Verified tag & decoder record for this recording", fontSize = LokalType.Small, color = Color.White.copy(alpha = 0.60f))
        Spacer(Modifier.height(6.dp))
        HorizontalDivider(color = Color.White.copy(alpha = 0.12f))

        val rows = listOf(
            "Title" to track.title,
            "Artist" to track.artist,
            "Album" to if (track.year > 0) "${track.album} (${track.year})" else track.album,
            "Genre" to track.genre.ifBlank { "—" },
            "Format & Spec" to "${formatTrackSpec(track)} · ${track.qualityTier}",
            "Dolby Atmos" to if (track.hasAtmos) "Verified Atmos stream (E-AC-3 JOC / AC-4)" else "Stereo",
            "Folder" to track.folderPath.ifBlank { "Device Storage" },
            "Local Plays" to track.playCount.toString()
        )
        rows.forEach { (k, v) ->
            Row(
                modifier = Modifier.fillMaxWidth().padding(vertical = 10.dp),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(k, fontSize = LokalType.Body, color = Color.White.copy(alpha = 0.56f))
                Text(v, fontSize = LokalType.Body, fontWeight = FontWeight.Medium, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(start = 16.dp))
            }
            HorizontalDivider(color = Color.White.copy(alpha = 0.08f))
        }
    }
}

@Composable
private fun ShareStudioStagePanel(track: Track, state: LokalUiState) {
    val context = LocalContext.current
    val palette = LocalLokalPalette.current
    val lines = state.lyricsDocument?.lines.orEmpty()
    var quoteIdx by remember(track.id) { mutableIntStateOf(0) }
    var copied by remember { mutableStateOf(false) }
    val quoteText = lines.getOrNull(quoteIdx)?.text ?: "${track.title} — ${track.album}"

    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(LokalRadius.Xl))
                .background(Brush.linearGradient(listOf(Color.White.copy(alpha = 0.12f), Color.Black.copy(alpha = 0.45f))))
                .border(1.dp, Color.White.copy(alpha = 0.16f), RoundedCornerShape(LokalRadius.Xl))
                .padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                TrackArtwork(artworkUri = track.artworkUri, size = 50.dp, cornerRadius = LokalRadius.Sm, seed = track.album)
                Column(modifier = Modifier.weight(1f)) {
                    Text(track.title, fontFamily = CalSansFontFamily, fontSize = LokalType.Title, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(track.artist, fontSize = LokalType.Body, color = Color.White.copy(alpha = 0.70f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            Text("“$quoteText”", fontFamily = CalSansFontFamily, fontSize = LokalType.Heading, lineHeight = 27.sp, color = Color.White)
            HorizontalDivider(color = Color.White.copy(alpha = 0.12f))
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("LOKAL STUDIO", fontFamily = DMMonoFontFamily, fontSize = LokalType.Caption, color = Color.White.copy(alpha = 0.55f))
                Text(formatTrackSpec(track), fontFamily = DMMonoFontFamily, fontSize = LokalType.Caption, color = Color.White.copy(alpha = 0.55f))
            }
        }

        if (lines.size > 1) {
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                lines.take(5).forEachIndexed { idx, line ->
                    val active = idx == quoteIdx
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .background(if (active) palette.accent else Color.White.copy(alpha = 0.12f))
                            .clickable { quoteIdx = idx }
                            .padding(horizontal = 12.dp, vertical = 6.dp)
                    ) {
                        Text(line.text.take(26), fontSize = LokalType.Small, color = if (active) palette.onAccent else Color.White, maxLines = 1)
                    }
                }
            }
        }

        Button(
            onClick = {
                val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                cm?.setPrimaryClip(ClipData.newPlainText("Lokal Share Quote", "“$quoteText” — ${track.title} by ${track.artist} (via Lokal)"))
                copied = true
            },
            colors = ButtonDefaults.buttonColors(containerColor = palette.accent, contentColor = palette.onAccent),
            shape = RoundedCornerShape(50)
        ) {
            Text(if (copied) "Copied Quote" else "Copy Share Card Quote", fontWeight = FontWeight.SemiBold)
        }
    }
}

@Composable
private fun MoreMenuItem(icon: ImageVector, label: String, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(LokalRadius.Md))
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Icon(icon, null, tint = Color.White.copy(alpha = 0.68f), modifier = Modifier.size(18.dp))
        Text(label, fontSize = LokalType.BodyLarge, color = Color.White.copy(alpha = 0.92f), maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
    HorizontalDivider(color = Color.White.copy(alpha = 0.07f))
}

@Composable
private fun PlayerAppearanceQuickSheet(
    state: LokalUiState,
    controller: PlayerController
) {
    val palette = LocalLokalPalette.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp)
            .padding(bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Column {
            Text("Player Appearance", fontFamily = CalSansFontFamily, fontSize = LokalType.Heading, color = Color.White)
            Text("Now Playing artwork style, seekbar, chromatic blur & theme", fontSize = LokalType.Small, color = Color.White.copy(alpha = 0.60f))
        }
        HorizontalDivider(color = Color.White.copy(alpha = 0.10f))

        // Artwork Style (Album Cover | Rotating CD | Moving Canvas)
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Artwork Style", fontSize = LokalType.Small, color = Color.White.copy(alpha = 0.60f))
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PlayerArtworkStyle.entries.forEach { style ->
                    val active = state.playerArtworkStyle == style
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(50))
                            .background(if (active) palette.accent else Color.White.copy(alpha = 0.10f))
                            .clickable { controller.setPlayerArtworkStyle(style) }
                            .padding(vertical = 9.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(style.label, fontSize = LokalType.Small, fontWeight = FontWeight.SemiBold, color = if (active) palette.onAccent else Color.White, maxLines = 1)
                    }
                }
            }
        }

        // Fullscreen Cover + Seekbar Style
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(LokalRadius.Lg))
                    .background(if (state.fullscreenCoverMode) Color.White.copy(alpha = 0.16f) else Color.White.copy(alpha = 0.06f))
                    .border(1.dp, if (state.fullscreenCoverMode) palette.accent else Color.White.copy(alpha = 0.12f), RoundedCornerShape(LokalRadius.Lg))
                    .clickable { controller.setFullscreenCoverMode(!state.fullscreenCoverMode) }
                    .padding(12.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Fullscreen Cover", fontSize = LokalType.Body, fontWeight = FontWeight.SemiBold, color = Color.White)
                    Text("Double-tap art", fontSize = LokalType.Caption, color = Color.White.copy(alpha = 0.55f))
                }
                Text(
                    if (state.fullscreenCoverMode) "ON" else "OFF",
                    fontFamily = DMMonoFontFamily,
                    fontSize = LokalType.Caption,
                    color = if (state.fullscreenCoverMode) palette.accent else Color.White.copy(alpha = 0.5f)
                )
            }

            Column(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(LokalRadius.Lg))
                    .background(Color.White.copy(alpha = 0.06f))
                    .border(1.dp, Color.White.copy(alpha = 0.12f), RoundedCornerShape(LokalRadius.Lg))
                    .padding(10.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text("Seekbar Style", fontSize = LokalType.Small, fontWeight = FontWeight.SemiBold, color = Color.White)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    SeekbarStyle.entries.forEach { st ->
                        val active = state.seekbarStyle == st
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(50))
                                .background(if (active) palette.accent else Color.White.copy(alpha = 0.10f))
                                .clickable { controller.setSeekbarStyle(st) }
                                .padding(vertical = 5.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(st.shortLabel, fontSize = LokalType.Caption, fontWeight = FontWeight.Medium, color = if (active) palette.onAccent else Color.White)
                        }
                    }
                }
            }
        }

        // Chromatic Backdrop Intensity + Rendering Budget
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("Chromatic Backdrop Intensity", fontSize = LokalType.Small, color = Color.White.copy(alpha = 0.72f))
                Text("${state.backgroundBlurIntensity}%", fontFamily = DMMonoFontFamily, fontSize = LokalType.Small, color = palette.accent)
            }
            Slider(
                value = state.backgroundBlurIntensity.toFloat(),
                onValueChange = { controller.setBackgroundBlurIntensity(it.toInt()) },
                valueRange = 20f..100f,
                colors = SliderDefaults.colors(
                    thumbColor = palette.accent,
                    activeTrackColor = palette.accent,
                    inactiveTrackColor = Color.White.copy(alpha = 0.20f)
                )
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Rendering Budget", fontSize = LokalType.Small, color = Color.White.copy(alpha = 0.72f))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    RenderingBudget.entries.forEach { b ->
                        val active = state.renderingBudget == b
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .background(if (active) palette.accent else Color.White.copy(alpha = 0.10f))
                                .clickable { controller.setRenderingBudget(b) }
                                .padding(horizontal = 11.dp, vertical = 6.dp)
                        ) {
                            Text(b.label, fontSize = LokalType.Caption, fontWeight = FontWeight.Medium, color = if (active) palette.onAccent else Color.White)
                        }
                    }
                }
            }
        }

        // Quick Theme & Accent Swatches
        HorizontalDivider(color = Color.White.copy(alpha = 0.10f))
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Theme & Accent", fontSize = LokalType.Small, color = Color.White.copy(alpha = 0.60f))
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                LokalThemeId.entries.forEach { t ->
                    val active = state.themeId == t
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .background(Color(t.bgHex))
                            .border(if (active) 1.5.dp else 1.dp, if (active) palette.accent else Color(t.border2Hex), RoundedCornerShape(50))
                            .clickable { controller.setThemeId(t) }
                            .padding(horizontal = 11.dp, vertical = 6.dp)
                    ) {
                        Text(t.label, fontSize = LokalType.Small, fontWeight = FontWeight.Medium, color = Color(t.textHex))
                    }
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                LOKAL_ACCENT_PRESETS.forEach { preset ->
                    val active = state.accentHex == preset.hex
                    Box(
                        modifier = Modifier
                            .size(28.dp)
                            .clip(CircleShape)
                            .background(Color(preset.hex))
                            .border(if (active) 2.5.dp else 1.dp, if (active) Color.White else Color.Black.copy(alpha = 0.25f), CircleShape)
                            .clickable { controller.setAccentHex(preset.hex) }
                    )
                }
            }
        }
    }
}
