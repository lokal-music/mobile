package com.lokal.music.nativeapp

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.*
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Devices
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.LibraryMusic
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.lokal.music.nativeapp.audio.PlayerController
import com.lokal.music.nativeapp.ui.screens.*
import com.lokal.music.nativeapp.ui.theme.LocalLokalPalette
import com.lokal.music.nativeapp.ui.theme.LokalNativeTheme
import com.lokal.music.nativeapp.ui.theme.liquidGlass

private enum class NavDestination(val label: String, val icon: ImageVector) {
    HOME("Home", Icons.Default.Home),
    LIBRARY("Library", Icons.Default.LibraryMusic),
    DEVICES("Devices", Icons.Default.Devices),
    SETTINGS("Recap", Icons.Default.Settings)
}

class MainActivity : ComponentActivity() {
    private lateinit var controller: PlayerController

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val app = application as LokalNativeApplication
        controller = PlayerController(applicationContext, app.core)

        setContent {
            val state by controller.state.collectAsStateWithLifecycle()
            LokalNativeTheme(accentTheme = state.accentTheme) {
                LokalNativeRoot(controller = controller)
            }
        }
    }

    override fun onDestroy() {
        if (::controller.isInitialized) {
            controller.release()
        }
        super.onDestroy()
    }
}

@Composable
private fun LokalNativeRoot(controller: PlayerController) {
    val context = LocalContext.current
    val state by controller.state.collectAsStateWithLifecycle()
    val palette = LocalLokalPalette.current

    var currentTab by remember { mutableStateOf(NavDestination.HOME) }
    var nowPlayingExpanded by remember { mutableStateOf(false) }

    val audioPermission = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        Manifest.permission.READ_MEDIA_AUDIO
    } else {
        Manifest.permission.READ_EXTERNAL_STORAGE
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            controller.scanDeviceLibrary()
        }
    }

    fun requestScanWithPermission() {
        val granted = ContextCompat.checkSelfPermission(context, audioPermission) == PackageManager.PERMISSION_GRANTED
        if (granted) {
            controller.scanDeviceLibrary()
        } else {
            permissionLauncher.launch(audioPermission)
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(palette.obsidianBg)
    ) {
        // Active Tab Canvas (edge-to-edge, scrolls cleanly behind floating glass chrome)
        Box(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
        ) {
            AnimatedContent(
                targetState = currentTab,
                transitionSpec = {
                    val direction = if (targetState.ordinal > initialState.ordinal) 1 else -1
                    val easing = CubicBezierEasing(0.65f, 0f, 0.35f, 1f)
                    (slideInHorizontally(
                        animationSpec = tween(durationMillis = 330, easing = easing)
                    ) { width -> direction * width } + fadeIn(tween(220))) togetherWith
                        (slideOutHorizontally(
                            animationSpec = tween(durationMillis = 330, easing = easing)
                        ) { width -> -direction * width } + fadeOut(tween(170)))
                },
                label = "directionalTabTransition"
            ) { tab ->
                when (tab) {
                    NavDestination.HOME -> HomeScreen(
                        state = state,
                        onScanLibrary = { requestScanWithPermission() },
                        onOpenDevices = { currentTab = NavDestination.DEVICES },
                        onOpenRecap = { currentTab = NavDestination.SETTINGS },
                        onResumeOrPlay = {
                            if (state.currentTrack != null) {
                                controller.togglePlayPause()
                            } else if (state.recentlyPlayed.isNotEmpty()) {
                                controller.playQueue(state.recentlyPlayed, 0, source = "Recently Played")
                            } else if (state.tracks.isNotEmpty()) {
                                controller.playQueue(state.tracks, 0, source = "Library")
                            }
                        },
                        onSmartShuffleAll = {
                            if (state.tracks.isNotEmpty()) {
                                controller.playSmartShuffled(state.tracks, source = "Smart Shuffle All")
                            }
                        },
                        onPlayTracks = { list, idx, src -> controller.playQueue(list, idx, source = src) },
                        onToggleLike = { controller.toggleLike(it) },
                        onPlayNext = { controller.playNext(it) },
                        onAddToQueue = { controller.addToQueue(it) },
                        onSetShelfVisible = { id, visible -> controller.setShelfVisible(id, visible) }
                    )
                    NavDestination.LIBRARY -> LibraryScreen(
                        state = state,
                        controller = controller,
                        onScanLibrary = { requestScanWithPermission() }
                    )
                    NavDestination.DEVICES -> LinkDevicesScreen(
                        state = state,
                        controller = controller
                    )
                    NavDestination.SETTINGS -> SettingsScreen(
                        state = state,
                        controller = controller
                    )
                }
            }
        }

        // Floating Liquid Glass Chrome Stack (Mini-Player Capsule + Pill Navigation Dock)
        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            AnimatedVisibility(
                visible = state.currentTrack != null && !nowPlayingExpanded,
                enter = slideInVertically(initialOffsetY = { it / 2 }) + fadeIn(),
                exit = slideOutVertically(targetOffsetY = { it / 2 }) + fadeOut()
            ) {
                FloatingMiniPlayer(
                    state = state,
                    onExpand = { nowPlayingExpanded = true },
                    onTogglePlayPause = { controller.togglePlayPause() },
                    onNext = { controller.nextTrack() }
                )
            }

            // Floating Pill Bottom Navigation Dock (Liquid Glass)
            FloatingPillNavDock(
                currentTab = currentTab,
                hasDiscoveredOrConnectedDesktop = state.remoteState.connected || state.discoveredDevices.isNotEmpty(),
                isDesktopConnected = state.remoteState.connected,
                onSelect = { currentTab = it }
            )
        }

        // Full-Screen Spring Now Playing Stage Overlay
        AnimatedVisibility(
            visible = nowPlayingExpanded,
            enter = slideInVertically(
                animationSpec = spring(
                    dampingRatio = Spring.DampingRatioNoBouncy,
                    stiffness = Spring.StiffnessMediumLow
                ),
                initialOffsetY = { it }
            ) + fadeIn(),
            exit = slideOutVertically(
                animationSpec = spring(stiffness = Spring.StiffnessMedium),
                targetOffsetY = { it }
            ) + fadeOut()
        ) {
            NowPlayingFullSheet(
                state = state,
                controller = controller,
                onCollapse = { nowPlayingExpanded = false },
                onOpenDevices = {
                    nowPlayingExpanded = false
                    currentTab = NavDestination.DEVICES
                }
            )
        }
    }
}

@Composable
private fun FloatingPillNavDock(
    currentTab: NavDestination,
    hasDiscoveredOrConnectedDesktop: Boolean,
    isDesktopConnected: Boolean,
    onSelect: (NavDestination) -> Unit
) {
    val palette = LocalLokalPalette.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .liquidGlass(cornerRadius = 32.dp)
            .padding(horizontal = 6.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        NavDestination.entries.forEach { dest ->
            val selected = currentTab == dest
            val interactionSource = remember { MutableInteractionSource() }
            Row(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(26.dp))
                    .background(if (selected) palette.accent else Color.Transparent)
                    .clickable(
                        interactionSource = interactionSource,
                        indication = null,
                        onClick = { onSelect(dest) }
                    )
                    .padding(vertical = 10.dp),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box {
                    Icon(
                        imageVector = dest.icon,
                        contentDescription = dest.label,
                        tint = if (selected) Color(0xFF0A0A0F) else palette.textSecondary,
                        modifier = Modifier.size(20.dp)
                    )
                    if (dest == NavDestination.DEVICES && hasDiscoveredOrConnectedDesktop && !selected) {
                        Box(
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .offset(x = 3.dp, y = (-2).dp)
                                .size(7.dp)
                                .clip(CircleShape)
                                .background(if (isDesktopConnected) palette.success else palette.accent)
                        )
                    }
                }
                if (selected) {
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = dest.label,
                        color = Color(0xFF0A0A0F),
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1
                    )
                }
            }
        }
    }
}
