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
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Devices
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.LibraryMusic
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.lokal.music.nativeapp.audio.PlayerController
import com.lokal.music.nativeapp.ui.screens.*
import com.lokal.music.nativeapp.ui.theme.LocalLokalPalette
import com.lokal.music.nativeapp.ui.theme.LokalNativeTheme

private enum class NavDestination(val label: String, val icon: ImageVector) {
    HOME("Home", Icons.Default.Home),
    LIBRARY("Library", Icons.Default.LibraryMusic),
    DEVICES("Devices", Icons.Default.Devices),
    SETTINGS("Settings", Icons.Default.Settings)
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
        Scaffold(
            containerColor = palette.obsidianBg,
            bottomBar = {
                NavigationBar(
                    containerColor = Color(0xEE12121A),
                    tonalElevation = 0.dp
                ) {
                    NavDestination.entries.forEach { dest ->
                        val selected = currentTab == dest
                        NavigationBarItem(
                            selected = selected,
                            onClick = { currentTab = dest },
                            icon = { Icon(dest.icon, contentDescription = dest.label) },
                            label = { Text(dest.label) },
                            colors = NavigationBarItemDefaults.colors(
                                selectedIconColor = Color(0xFF0D0D12),
                                selectedTextColor = palette.accent,
                                indicatorColor = palette.accent,
                                unselectedIconColor = palette.textSecondary,
                                unselectedTextColor = palette.textSecondary
                            )
                        )
                    }
                }
            }
        ) { innerPadding ->
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                Crossfade(targetState = currentTab, label = "tabCrossfade") { tab ->
                    when (tab) {
                        NavDestination.HOME -> HomeScreen(
                            state = state,
                            onScanLibrary = { requestScanWithPermission() },
                            onOpenDevices = { currentTab = NavDestination.DEVICES },
                            onPlayTracks = { list, idx -> controller.playQueue(list, idx) },
                            onToggleLike = { controller.toggleLike(it) },
                            onPlayNext = { controller.playNext(it) },
                            onAddToQueue = { controller.addToQueue(it) }
                        )
                        NavDestination.LIBRARY -> LibraryScreen(
                            state = state,
                            onSearchChange = { controller.updateSearchQuery(it) },
                            onScanLibrary = { requestScanWithPermission() },
                            onPlayTracks = { list, idx -> controller.playQueue(list, idx) },
                            onToggleLike = { controller.toggleLike(it) },
                            onPlayNext = { controller.playNext(it) },
                            onAddToQueue = { controller.addToQueue(it) },
                            onCreatePlaylist = { controller.createPlaylist(it) },
                            onPlayPlaylist = { controller.playPlaylist(it) }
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

                // Floating Glass Mini Player above Bottom Navigation
                AnimatedVisibility(
                    visible = state.currentTrack != null && !nowPlayingExpanded,
                    enter = slideInVertically(initialOffsetY = { it }) + fadeIn(),
                    exit = slideOutVertically(targetOffsetY = { it }) + fadeOut(),
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(bottom = 10.dp)
                ) {
                    FloatingMiniPlayer(
                        state = state,
                        onExpand = { nowPlayingExpanded = true },
                        onTogglePlayPause = { controller.togglePlayPause() },
                        onNext = { controller.nextTrack() }
                    )
                }
            }
        }

        // Full-Screen Spring Now Playing Overlay
        AnimatedVisibility(
            visible = nowPlayingExpanded,
            enter = slideInVertically(
                animationSpec = spring(
                    dampingRatio = Spring.DampingRatioLowBouncy,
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
                onOpenDevices = { currentTab = NavDestination.DEVICES }
            )
        }
    }
}
