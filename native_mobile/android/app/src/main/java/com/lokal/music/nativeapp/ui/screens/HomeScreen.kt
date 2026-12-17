package com.lokal.music.nativeapp.ui.screens

import androidx.compose.animation.*
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import coil.compose.AsyncImage
import com.lokal.music.nativeapp.audio.LokalUiState
import com.lokal.music.nativeapp.model.SmartMix
import com.lokal.music.nativeapp.model.Track
import com.lokal.music.nativeapp.ui.components.TrackArtwork
import com.lokal.music.nativeapp.ui.theme.LocalLokalPalette
import com.lokal.music.nativeapp.ui.theme.ambientColorForSeed
import com.lokal.music.nativeapp.ui.theme.liquidGlass
import com.lokal.music.nativeapp.ui.theme.obsidianCard
import java.util.Calendar
import kotlin.math.abs

internal data class HomeAlbumGroup(
    val key: String,
    val title: String,
    val artist: String,
    val tracks: List<Track>,
    val artworkUri: String?
)

internal fun groupTracksIntoHomeAlbums(tracks: List<Track>): List<HomeAlbumGroup> =
    tracks
        .groupBy { track ->
            val album = track.album.trim().ifBlank { track.title.trim().ifBlank { track.id } }
            "$album\u0000${track.artist.trim().lowercase()}"
        }
        .map { (key, albumTracks) ->
            val orderedTracks = albumTracks.sortedBy { it.title.lowercase() }
            val first = orderedTracks.first()
            HomeAlbumGroup(
                key = key,
                title = first.album.trim().ifBlank { first.title },
                artist = first.artist,
                tracks = orderedTracks,
                artworkUri = orderedTracks.firstNotNullOfOrNull { it.artworkUri?.takeIf(String::isNotBlank) }
            )
        }
        .sortedWith(
            compareByDescending<HomeAlbumGroup> { album ->
                album.tracks.maxOfOrNull { it.lastPlayedAt ?: it.addedAt } ?: 0L
            }.thenBy { it.title.lowercase() }
        )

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
    val albumGroups = remember(state.tracks) { groupTracksIntoHomeAlbums(state.tracks) }
    val favoriteTracks = remember(state.tracks) {
        state.tracks.filter { it.liked }.sortedByDescending { it.lastPlayedAt ?: it.addedAt }
    }

    if (showShelfSheet) {
        val shelves = listOf(
            "mixes" to "Your Mixes",
            "recent" to "On repeat, lately",
            "favorites" to "Close to your heart",
            "recap" to "Listening Recap strip"
        )
        ModalBottomSheet(
            onDismissRequest = { showShelfSheet = false },
            containerColor = palette.surfaceElevated,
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
        item {
            HomeTopBar(
                state = state,
                greeting = greeting,
                losslessCount = losslessCount,
                onCustomizeShelves = { showShelfSheet = true },
                onScanLibrary = onScanLibrary,
                onOpenDevices = onOpenDevices
            )
        }

        // Empty library onboarding remains the first local action.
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
                                contentColor = palette.obsidianBg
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
            item {
                HomeCoverFlowSection(
                    albums = albumGroups,
                    state = state,
                    onPlayAlbum = { album -> onPlayTracks(album.tracks, 0, album.title) },
                    onResumeOrPlay = onResumeOrPlay,
                    onSmartShuffleAll = onSmartShuffleAll
                )
            }
        }

        val mixes = state.smartMixes.filter { it.tracks.isNotEmpty() }
        if (mixes.isNotEmpty() && "mixes" !in state.hiddenShelves) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(Icons.Default.Radio, contentDescription = null, tint = palette.accent, modifier = Modifier.size(19.dp))
                        Text(
                            text = "Your Mixes",
                            style = MaterialTheme.typography.titleLarge,
                            color = palette.textPrimary
                        )
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                        mixes.take(6).chunked(2).forEach { rowMixes ->
                            Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                                rowMixes.forEach { mix ->
                                    EditorialMixCard(
                                        mix = mix,
                                        onPlay = { onPlayTracks(mix.tracks, 0, mix.title) },
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                                if (rowMixes.size == 1) Spacer(Modifier.weight(1f))
                            }
                        }
                    }
                }
            }
        }

        if ("recent" !in state.hiddenShelves) {
            item {
                HomeTrackShelf(
                    title = "On repeat, lately",
                    icon = Icons.Default.History,
                    tracks = state.recentlyPlayed.take(12),
                    queue = state.recentlyPlayed,
                    source = "Recently Played",
                    emptyTitle = "Your next listen starts a story",
                    emptyMessage = "The music you play will appear here. Pick something from your library to begin.",
                    onPlayTracks = onPlayTracks
                )
            }
        }

        if ("favorites" !in state.hiddenShelves) {
            item {
                HomeTrackShelf(
                    title = "Close to your heart",
                    icon = Icons.Default.Favorite,
                    tracks = favoriteTracks.take(12),
                    queue = favoriteTracks,
                    source = "Favorites",
                    emptyTitle = "Keep the songs you love close",
                    emptyMessage = "Tap the heart in the player to build your favorites.",
                    onPlayTracks = onPlayTracks
                )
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
private fun HomeTopBar(
    state: LokalUiState,
    greeting: String,
    losslessCount: Int,
    onCustomizeShelves: () -> Unit,
    onScanLibrary: () -> Unit,
    onOpenDevices: () -> Unit
) {
    val palette = LocalLokalPalette.current
    val desktopDiscovered = state.discoveredDevices.isNotEmpty()
    val desktopConnected = state.remoteState.connected
    val subtitle = when {
        state.tracks.isEmpty() -> "Your next listen starts a story."
        state.recentlyPlayed.size >= 5 -> "Your recent rotation is ready when you are."
        state.recentlyPlayed.isNotEmpty() -> "Good to have you back in your local library."
        else -> "A fresh record for whatever comes next."
    }

    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(38.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(palette.accent.copy(alpha = 0.14f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.Default.MusicNote, contentDescription = null, tint = palette.accent)
                }
                Column {
                    Text("Konnekted", color = palette.textPrimary, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                    Text("LOCAL LISTENING", color = palette.textMuted, fontSize = 9.sp, letterSpacing = 1.sp)
                }
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                IconButton(onClick = onCustomizeShelves, modifier = Modifier.size(38.dp)) {
                    Icon(Icons.Default.Tune, contentDescription = "Customize shelves", tint = palette.textSecondary)
                }
                IconButton(onClick = onScanLibrary, modifier = Modifier.size(38.dp)) {
                    Icon(
                        Icons.Default.Refresh,
                        contentDescription = if (state.isScanning) "Scanning library" else "Scan library",
                        tint = if (state.isScanning) palette.accent else palette.textSecondary
                    )
                }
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
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Box(
                        Modifier
                            .size(7.dp)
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
                        Icons.Default.Devices,
                        contentDescription = "Lokal Link",
                        tint = palette.textSecondary,
                        modifier = Modifier.size(15.dp)
                    )
                    Text(
                        text = when {
                            desktopConnected -> state.remoteState.deviceName.take(9)
                            desktopDiscovered -> "${state.discoveredDevices.size} LAN"
                            else -> "Link"
                        },
                        color = palette.textPrimary,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1
                    )
                }
            }
        }

        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                text = greeting,
                style = MaterialTheme.typography.headlineLarge,
                color = palette.textPrimary
            )
            AnimatedContent(
                targetState = subtitle,
                transitionSpec = {
                    (fadeIn(tween(180)) + slideInVertically(tween(180)) { it / 6 }) togetherWith
                        fadeOut(tween(120))
                },
                label = "homeGreeting"
            ) {
                Text(it, color = palette.textSecondary, style = MaterialTheme.typography.bodyMedium)
            }
            if (state.tracks.isNotEmpty()) {
                Box(
                    modifier = Modifier
                        .padding(top = 5.dp)
                        .clip(RoundedCornerShape(50))
                        .background(palette.surfaceCard)
                        .border(1.dp, palette.cardBorderTop, RoundedCornerShape(50))
                        .padding(horizontal = 10.dp, vertical = 4.dp)
                ) {
                    Text(
                        text = if (losslessCount > 0) "${state.tracks.size} songs · $losslessCount lossless" else "${state.tracks.size} local songs",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = palette.textSecondary
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun HomeCoverFlowSection(
    albums: List<HomeAlbumGroup>,
    state: LokalUiState,
    onPlayAlbum: (HomeAlbumGroup) -> Unit,
    onResumeOrPlay: () -> Unit,
    onSmartShuffleAll: () -> Unit
) {
    if (albums.isEmpty()) return
    val palette = LocalLokalPalette.current
    val listState = rememberLazyListState(initialFirstVisibleItemIndex = albums.size / 2)
    val selectedIndex by remember(listState, albums.size) {
        derivedStateOf {
            val layout = listState.layoutInfo
            layout.visibleItemsInfo
                .minByOrNull { item -> abs(item.offset + item.size / 2f - layout.viewportSize.width / 2f) }
                ?.index
                ?.coerceIn(albums.indices)
                ?: listState.firstVisibleItemIndex.coerceIn(albums.indices)
        }
    }
    val selectedAlbum = albums[selectedIndex]

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Icon(Icons.Default.Album, contentDescription = null, tint = palette.accent, modifier = Modifier.size(18.dp))
            Text("COVER FLOW", color = palette.accent, fontSize = 10.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = 1.2.sp)
            Spacer(Modifier.weight(1f))
            Text("${albums.size} ALBUMS", color = palette.textMuted, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.8.sp)
        }

        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val coverSize = minOf(maxWidth * 0.62f, 260.dp)
            val sidePadding = ((maxWidth - coverSize) / 2).coerceAtLeast(0.dp)
            val flingBehavior = rememberSnapFlingBehavior(lazyListState = listState)
            val localDensity = LocalDensity.current
            val centerX = with(localDensity) { maxWidth.toPx() / 2f }
            val stridePx = with(localDensity) { (coverSize + 14.dp).toPx() }

            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                LazyRow(
                    state = listState,
                    flingBehavior = flingBehavior,
                    modifier = Modifier.fillMaxWidth().height(coverSize * 1.18f),
                    contentPadding = PaddingValues(horizontal = sidePadding),
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    itemsIndexed(albums, key = { _, album -> album.key }) { index, album ->
                        val visibleItem = listState.layoutInfo.visibleItemsInfo.firstOrNull { it.index == index }
                        val distance = visibleItem?.let {
                            ((it.offset + it.size / 2f - centerX) / stridePx).coerceIn(-1.4f, 1.4f)
                        } ?: (index - selectedIndex).toFloat()
                        val depth = abs(distance).coerceIn(0f, 1.25f)
                        val ambient = remember(album.key, palette.accent) {
                            ambientColorForSeed("${album.artist}:${album.title}", palette.accent)
                        }

                        Box(
                            modifier = Modifier
                                .width(coverSize)
                                .height(coverSize * 1.12f)
                                .graphicsLayer {
                                    rotationY = -distance * 36f
                                    cameraDistance = 18f * localDensity.density
                                    scaleX = 1f - depth * 0.14f
                                    scaleY = 1f - depth * 0.14f
                                }
                                .zIndex(1f - depth)
                                .clickable { onPlayAlbum(album) },
                            contentAlignment = Alignment.Center
                        ) {
                            TrackArtwork(
                                artworkUri = album.artworkUri,
                                size = coverSize,
                                cornerRadius = 8.dp,
                                seed = "${album.artist}:${album.title}",
                                modifier = Modifier.shadow(
                                    elevation = if (depth < 0.2f) 28.dp else 12.dp,
                                    shape = RoundedCornerShape(8.dp),
                                    ambientColor = ambient.copy(alpha = 0.50f),
                                    spotColor = ambient.copy(alpha = 0.50f)
                                )
                            )
                        }
                    }
                }

                AnimatedContent(
                    targetState = selectedAlbum,
                    transitionSpec = {
                        (fadeIn(tween(180)) + slideInVertically(tween(180)) { it / 8 }) togetherWith
                            fadeOut(tween(120))
                    },
                    label = "coverFlowSelection"
                ) { album ->
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(
                            text = album.title,
                            color = palette.textPrimary,
                            style = MaterialTheme.typography.titleLarge,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "${album.artist} · ${album.tracks.size} tracks",
                            color = palette.textSecondary,
                            style = MaterialTheme.typography.bodyMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Button(
                onClick = { onPlayAlbum(selectedAlbum) },
                modifier = Modifier.weight(1.15f),
                colors = ButtonDefaults.buttonColors(containerColor = palette.accent, contentColor = palette.obsidianBg),
                shape = RoundedCornerShape(50)
            ) {
                Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(19.dp))
                Spacer(Modifier.width(5.dp))
                Text("Play album", fontWeight = FontWeight.Bold, maxLines = 1)
            }
            if (state.currentTrack != null || state.recentlyPlayed.isNotEmpty()) {
                OutlinedButton(
                    onClick = onResumeOrPlay,
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(50)
                ) {
                    Text("Continue", color = palette.textPrimary, maxLines = 1)
                }
            }
            IconButton(onClick = onSmartShuffleAll, modifier = Modifier.size(44.dp)) {
                Icon(Icons.Default.Shuffle, contentDescription = "Smart shuffle all", tint = palette.accent)
            }
        }
        Text(
            text = "Swipe to browse · tap a cover to play its album",
            color = palette.textMuted,
            fontSize = 11.sp,
            modifier = Modifier.align(Alignment.CenterHorizontally)
        )
    }
}

@Composable
private fun HomeTrackShelf(
    title: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    tracks: List<Track>,
    queue: List<Track>,
    source: String,
    emptyTitle: String,
    emptyMessage: String,
    onPlayTracks: (List<Track>, Int, String) -> Unit
) {
    val palette = LocalLokalPalette.current
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Icon(icon, contentDescription = null, tint = palette.accent, modifier = Modifier.size(18.dp))
            Text(title, color = palette.textPrimary, style = MaterialTheme.typography.titleLarge)
        }
        if (tracks.isEmpty()) {
            Column(
                modifier = Modifier.fillMaxWidth().obsidianCard(cornerRadius = 20.dp).padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(emptyTitle, color = palette.textPrimary, fontWeight = FontWeight.SemiBold)
                Text(emptyMessage, color = palette.textSecondary, style = MaterialTheme.typography.bodyMedium)
            }
        } else {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                itemsIndexed(tracks, key = { _, track -> track.id }) { _, track ->
                    val index = queue.indexOfFirst { it.id == track.id }.coerceAtLeast(0)
                    Column(
                        modifier = Modifier
                            .width(164.dp)
                            .clickable { onPlayTracks(queue, index, source) }
                    ) {
                        TrackArtwork(
                            artworkUri = track.artworkUri,
                            size = 164.dp,
                            cornerRadius = 16.dp,
                            seed = "${track.artist}:${track.album}"
                        )
                        Spacer(Modifier.height(10.dp))
                        Text(
                            text = track.title,
                            color = palette.textPrimary,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        Spacer(Modifier.height(3.dp))
                        Text(
                            text = track.artist,
                            color = palette.textSecondary,
                            fontSize = 12.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun EditorialMixCard(
    mix: SmartMix,
    onPlay: () -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = LocalLokalPalette.current
    val mixAccent = when (mix.id) {
        "mix_lossless" -> palette.losslessCyan
        "mix_favorites" -> palette.accent
        "mix_rediscover" -> palette.secondaryAccent
        else -> palette.accent
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .obsidianCard(cornerRadius = 18.dp, accentOverride = mixAccent)
            .clickable(onClick = onPlay)
            .padding(10.dp)
    ) {
        MixCoverCollage(tracks = mix.tracks, accent = mixAccent, modifier = Modifier.fillMaxWidth().aspectRatio(1f))
        Spacer(Modifier.height(9.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = mix.title,
                    color = palette.textPrimary,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "${mix.tracks.size} songs",
                    color = palette.textSecondary,
                    fontSize = 12.sp,
                    maxLines = 1
                )
            }
            Box(
                modifier = Modifier.size(34.dp).clip(CircleShape).background(mixAccent),
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.Default.PlayArrow, contentDescription = "Play mix", tint = palette.obsidianBg, modifier = Modifier.size(20.dp))
            }
        }
    }
}

@Composable
private fun MixCoverCollage(
    tracks: List<Track>,
    accent: Color,
    modifier: Modifier = Modifier
) {
    val covers = remember(tracks) {
        tracks.distinctBy { it.artworkUri?.takeIf(String::isNotBlank) ?: "${it.album}|${it.artist}" }.take(4)
    }
    Box(modifier = modifier.clip(RoundedCornerShape(14.dp)).background(accent.copy(alpha = 0.14f))) {
        if (covers.size >= 4) {
            Column(Modifier.fillMaxSize()) {
                for (row in 0..1) {
                    Row(Modifier.weight(1f)) {
                        for (column in 0..1) {
                            MixCoverTile(covers[row * 2 + column], accent, Modifier.weight(1f).fillMaxHeight())
                        }
                    }
                }
            }
        } else if (covers.isNotEmpty()) {
            MixCoverTile(covers.first(), accent, Modifier.fillMaxSize())
        } else {
            Icon(Icons.Default.Radio, contentDescription = null, tint = accent, modifier = Modifier.align(Alignment.Center).size(34.dp))
        }
    }
}

@Composable
private fun MixCoverTile(track: Track, accent: Color, modifier: Modifier = Modifier) {
    val palette = LocalLokalPalette.current
    Box(
        modifier = modifier.background(
            Brush.linearGradient(listOf(accent.copy(alpha = 0.24f), palette.surfaceElevated))
        ),
        contentAlignment = Alignment.Center
    ) {
        if (!track.artworkUri.isNullOrBlank()) {
            AsyncImage(
                model = track.artworkUri,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        } else {
            Icon(Icons.Default.MusicNote, contentDescription = null, tint = accent, modifier = Modifier.size(28.dp))
        }
    }
}
