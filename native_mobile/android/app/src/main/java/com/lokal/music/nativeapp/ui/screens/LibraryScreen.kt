package com.lokal.music.nativeapp.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lokal.music.nativeapp.audio.LokalUiState
import com.lokal.music.nativeapp.audio.PlayerController
import com.lokal.music.nativeapp.model.Playlist
import com.lokal.music.nativeapp.model.Track
import com.lokal.music.nativeapp.ui.components.TrackArtwork
import com.lokal.music.nativeapp.ui.components.TrackRow
import com.lokal.music.nativeapp.ui.theme.LocalLokalPalette
import com.lokal.music.nativeapp.ui.theme.ambientColorForSeed
import com.lokal.music.nativeapp.ui.theme.obsidianCard

private sealed interface LibraryDetailSheet {
    data class AlbumDetail(val album: String, val artist: String, val tracks: List<Track>) : LibraryDetailSheet
    data class ArtistDetail(val artist: String, val tracks: List<Track>) : LibraryDetailSheet
    data class PlaylistDetail(val playlist: Playlist) : LibraryDetailSheet
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LibraryScreen(
    state: LokalUiState,
    controller: PlayerController,
    onScanLibrary: () -> Unit
) {
    val palette = LocalLokalPalette.current
    var selectedTab by remember { mutableIntStateOf(0) }
    var showCreatePlaylist by remember { mutableStateOf(false) }
    var newPlaylistName by remember { mutableStateOf("") }
    var activeDetail by remember { mutableStateOf<LibraryDetailSheet?>(null) }
    val tabs = listOf("Songs", "Albums", "Artists", "Playlists")

    val albums = remember(state.filteredTracks) {
        state.filteredTracks
            .groupBy { it.album.ifBlank { "Unknown Album" } }
            .entries
            .sortedBy { it.key.lowercase() }
    }
    val artists = remember(state.filteredTracks) {
        state.filteredTracks
            .groupBy { it.artist.ifBlank { "Unknown Artist" } }
            .entries
            .sortedBy { it.key.lowercase() }
    }

    fun openAlbumByName(albumName: String) {
        val matching = state.tracks.filter { it.album.equals(albumName, ignoreCase = true) }
        if (matching.isNotEmpty()) {
            activeDetail = LibraryDetailSheet.AlbumDetail(
                album = matching.first().album,
                artist = matching.first().artist,
                tracks = matching
            )
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(palette.obsidianBg)
            .padding(horizontal = 16.dp)
    ) {
        Spacer(Modifier.height(14.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column {
                Text("Library", style = MaterialTheme.typography.headlineLarge, color = palette.textPrimary)
                Text(
                    "${state.tracks.size} songs · ${albums.size} albums · ${artists.size} artists",
                    style = MaterialTheme.typography.bodyMedium,
                    color = palette.textSecondary
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (state.tracks.isNotEmpty()) {
                    Box(
                        modifier = Modifier
                            .size(38.dp)
                            .clip(CircleShape)
                            .background(palette.accent.copy(alpha = 0.16f))
                            .border(1.dp, palette.accent.copy(alpha = 0.4f), CircleShape)
                            .clickable { controller.playSmartShuffled(state.filteredTracks.ifEmpty { state.tracks }, "Library Shuffle") },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(Icons.Default.Shuffle, contentDescription = "Smart Shuffle", tint = palette.accent, modifier = Modifier.size(18.dp))
                    }
                }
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
                        Icons.Default.Refresh,
                        contentDescription = "Scan MediaStore",
                        tint = if (state.isScanning) palette.accent else palette.textSecondary,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }

        state.scanStatus?.let {
            Spacer(Modifier.height(6.dp))
            Text(it, fontSize = 12.sp, color = palette.secondaryAccent)
        }

        // Floating Search Capsule
        Spacer(Modifier.height(12.dp))
        OutlinedTextField(
            value = state.searchQuery,
            onValueChange = { controller.updateSearchQuery(it) },
            modifier = Modifier.fillMaxWidth(),
            placeholder = { Text("Search songs, albums, artists…", color = palette.textMuted, fontSize = 14.sp) },
            leadingIcon = { Icon(Icons.Default.Search, contentDescription = null, tint = palette.accent, modifier = Modifier.size(20.dp)) },
            trailingIcon = {
                if (state.searchQuery.isNotEmpty()) {
                    IconButton(onClick = { controller.updateSearchQuery("") }) {
                        Icon(Icons.Default.Close, contentDescription = "Clear", tint = palette.textSecondary, modifier = Modifier.size(18.dp))
                    }
                }
            },
            singleLine = true,
            shape = RoundedCornerShape(50),
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = palette.accent.copy(alpha = 0.7f),
                unfocusedBorderColor = palette.cardBorderTop,
                focusedContainerColor = palette.surfaceCard,
                unfocusedContainerColor = palette.surfaceCard,
                focusedTextColor = palette.textPrimary,
                unfocusedTextColor = palette.textPrimary
            )
        )

        // Segmented Pill Bar
        Spacer(Modifier.height(12.dp))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(50))
                .background(palette.surfaceCard)
                .border(1.dp, palette.cardBorderTop, RoundedCornerShape(50))
                .padding(4.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            tabs.forEachIndexed { idx, title ->
                val selected = selectedTab == idx
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(50))
                        .background(if (selected) palette.accent else Color.Transparent)
                        .clickable { selectedTab = idx }
                        .padding(vertical = 8.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = title,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        color = if (selected) Color(0xFF0A0A0F) else palette.textSecondary,
                        maxLines = 1
                    )
                }
            }
        }

        Spacer(Modifier.height(10.dp))
        when (selectedTab) {
            // Songs
            0 -> LazyColumn(
                contentPadding = PaddingValues(bottom = 180.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                itemsIndexed(state.filteredTracks, key = { _, t -> t.id }) { idx, track ->
                    TrackRow(
                        track = track,
                        isActive = state.currentTrack?.id == track.id,
                        onClick = { controller.playQueue(state.filteredTracks, idx, source = "Library") },
                        onToggleLike = { controller.toggleLike(track.id) },
                        onPlayNext = { controller.playNext(track) },
                        onAddToQueue = { controller.addToQueue(track) },
                        onViewAlbum = { openAlbumByName(it) }
                    )
                }
            }

            // Albums — Clean 2-Column Visual Grid
            1 -> LazyVerticalGrid(
                columns = GridCells.Fixed(2),
                contentPadding = PaddingValues(bottom = 180.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                items(albums, key = { it.key }) { (albumName, albumTracks) ->
                    val artistName = albumTracks.firstOrNull()?.artist ?: "Unknown Artist"
                    val artUri = albumTracks.firstOrNull { !it.artworkUri.isNullOrBlank() }?.artworkUri
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .obsidianCard(cornerRadius = 18.dp)
                            .clickable {
                                activeDetail = LibraryDetailSheet.AlbumDetail(albumName, artistName, albumTracks)
                            }
                            .padding(10.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .aspectRatio(1f)
                        ) {
                            TrackArtwork(
                                artworkUri = artUri,
                                size = 160.dp,
                                cornerRadius = 14.dp,
                                seed = "$artistName:$albumName",
                                modifier = Modifier.fillMaxSize()
                            )
                            Box(
                                modifier = Modifier
                                    .align(Alignment.BottomEnd)
                                    .padding(8.dp)
                                    .clip(RoundedCornerShape(50))
                                    .background(Color(0xCC0A0A0F))
                                    .padding(horizontal = 7.dp, vertical = 3.dp)
                            ) {
                                Text(
                                    "${albumTracks.size}",
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = palette.accent
                                )
                            }
                        }
                        Spacer(Modifier.height(9.dp))
                        Text(
                            text = albumName,
                            color = palette.textPrimary,
                            style = MaterialTheme.typography.titleMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = artistName,
                            color = palette.textSecondary,
                            style = MaterialTheme.typography.bodyMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            // Artists — Clean Artist Cards with Monogram / Artwork Avatar
            2 -> LazyColumn(
                contentPadding = PaddingValues(bottom = 180.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                items(artists, key = { it.key }) { (artistName, artistTracks) ->
                    val albumCount = remember(artistTracks) {
                        artistTracks.map { it.album }.distinct().size
                    }
                    val artistTint = remember(artistName, palette.accent) {
                        ambientColorForSeed(artistName, palette.accent)
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .obsidianCard(cornerRadius = 18.dp)
                            .clickable {
                                activeDetail = LibraryDetailSheet.ArtistDetail(artistName, artistTracks)
                            }
                            .padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .size(48.dp)
                                .clip(CircleShape)
                                .background(
                                    Brush.linearGradient(
                                        listOf(artistTint.copy(alpha = 0.35f), palette.surfaceElevated)
                                    )
                                )
                                .border(1.dp, artistTint.copy(alpha = 0.45f), CircleShape),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = artistName.trim().take(1).uppercase(),
                                color = palette.textPrimary,
                                fontSize = 18.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                        Spacer(Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                artistName,
                                color = palette.textPrimary,
                                style = MaterialTheme.typography.titleMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                "$albumCount album${if (albumCount == 1) "" else "s"} · ${artistTracks.size} songs",
                                color = palette.textSecondary,
                                style = MaterialTheme.typography.bodyMedium
                            )
                        }
                        Icon(
                            imageVector = Icons.Default.ChevronRight,
                            contentDescription = null,
                            tint = palette.textMuted
                        )
                    }
                }
            }

            // Playlists
            else -> LazyColumn(
                contentPadding = PaddingValues(bottom = 180.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                item {
                    Button(
                        onClick = { showCreatePlaylist = true },
                        colors = ButtonDefaults.buttonColors(containerColor = palette.accent, contentColor = Color(0xFF0A0A0F)),
                        shape = RoundedCornerShape(50),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("New Playlist", fontWeight = FontWeight.Bold)
                    }
                }
                if (state.playlists.isEmpty()) {
                    item {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .obsidianCard(cornerRadius = 18.dp)
                                .padding(20.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(Icons.AutoMirrored.Filled.QueueMusic, contentDescription = null, tint = palette.textMuted, modifier = Modifier.size(32.dp))
                            Text("No playlists yet", color = palette.textPrimary, style = MaterialTheme.typography.titleMedium)
                            Text("Create a playlist stored in Rust SQLite WAL.", color = palette.textSecondary, style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
                items(state.playlists, key = { it.id }) { pl ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .obsidianCard(cornerRadius = 18.dp)
                            .clickable { activeDetail = LibraryDetailSheet.PlaylistDetail(pl) }
                            .padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .size(46.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(palette.accent.copy(alpha = 0.14f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(Icons.AutoMirrored.Filled.QueueMusic, contentDescription = null, tint = palette.accent, modifier = Modifier.size(24.dp))
                        }
                        Spacer(Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(pl.name, color = palette.textPrimary, style = MaterialTheme.typography.titleMedium)
                            Text("${pl.trackCount} songs", color = palette.textSecondary, style = MaterialTheme.typography.bodyMedium)
                        }
                        Icon(Icons.Default.ChevronRight, contentDescription = null, tint = palette.textMuted)
                    }
                }
            }
        }
    }

    // Detail Modal Sheet (Album / Artist / Playlist)
    activeDetail?.let { detail ->
        ModalBottomSheet(
            onDismissRequest = { activeDetail = null },
            containerColor = Color(0xFF101018),
            dragHandle = { BottomSheetDefaults.DragHandle(color = Color.White.copy(alpha = 0.25f)) }
        ) {
            when (detail) {
                is LibraryDetailSheet.AlbumDetail -> {
                    CollectionDetailContent(
                        eyebrow = "ALBUM",
                        title = detail.album,
                        subtitle = "${detail.artist} · ${detail.tracks.size} songs",
                        artworkUri = detail.tracks.firstOrNull { !it.artworkUri.isNullOrBlank() }?.artworkUri,
                        seed = "${detail.artist}:${detail.album}",
                        tracks = detail.tracks,
                        activeTrackId = state.currentTrack?.id,
                        onPlayAll = {
                            controller.playQueue(detail.tracks, 0, source = detail.album)
                            activeDetail = null
                        },
                        onSmartShuffle = {
                            controller.playSmartShuffled(detail.tracks, source = detail.album)
                            activeDetail = null
                        },
                        onPlayTrack = { idx -> controller.playQueue(detail.tracks, idx, source = detail.album) },
                        onToggleLike = { controller.toggleLike(it) },
                        onPlayNext = { controller.playNext(it) },
                        onAddToQueue = { controller.addToQueue(it) }
                    )
                }

                is LibraryDetailSheet.ArtistDetail -> {
                    val albumCount = detail.tracks.map { it.album }.distinct().size
                    CollectionDetailContent(
                        eyebrow = "ARTIST",
                        title = detail.artist,
                        subtitle = "$albumCount album${if (albumCount == 1) "" else "s"} · ${detail.tracks.size} songs",
                        artworkUri = detail.tracks.firstOrNull { !it.artworkUri.isNullOrBlank() }?.artworkUri,
                        seed = detail.artist,
                        tracks = detail.tracks,
                        activeTrackId = state.currentTrack?.id,
                        onPlayAll = {
                            controller.playQueue(detail.tracks, 0, source = detail.artist)
                            activeDetail = null
                        },
                        onSmartShuffle = {
                            controller.playSmartShuffled(detail.tracks, source = detail.artist)
                            activeDetail = null
                        },
                        onPlayTrack = { idx -> controller.playQueue(detail.tracks, idx, source = detail.artist) },
                        onToggleLike = { controller.toggleLike(it) },
                        onPlayNext = { controller.playNext(it) },
                        onAddToQueue = { controller.addToQueue(it) }
                    )
                }

                is LibraryDetailSheet.PlaylistDetail -> {
                    var plTracks by remember(detail.playlist.id) { mutableStateOf<List<Track>>(emptyList()) }
                    LaunchedEffect(detail.playlist.id) {
                        controller.loadPlaylistTracks(detail.playlist.id) { plTracks = it }
                    }
                    CollectionDetailContent(
                        eyebrow = "PLAYLIST",
                        title = detail.playlist.name,
                        subtitle = "${plTracks.size} songs",
                        artworkUri = plTracks.firstOrNull { !it.artworkUri.isNullOrBlank() }?.artworkUri,
                        seed = detail.playlist.name,
                        tracks = plTracks,
                        activeTrackId = state.currentTrack?.id,
                        onPlayAll = {
                            controller.playPlaylist(detail.playlist.id, detail.playlist.name)
                            activeDetail = null
                        },
                        onSmartShuffle = {
                            controller.playPlaylistShuffled(detail.playlist.id, detail.playlist.name)
                            activeDetail = null
                        },
                        onPlayTrack = { idx -> controller.playQueue(plTracks, idx, source = detail.playlist.name) },
                        onToggleLike = { controller.toggleLike(it) },
                        onPlayNext = { controller.playNext(it) },
                        onAddToQueue = { controller.addToQueue(it) }
                    )
                }
            }
        }
    }

    if (showCreatePlaylist) {
        AlertDialog(
            onDismissRequest = { showCreatePlaylist = false },
            containerColor = Color(0xFF151520),
            title = { Text("Create Playlist", color = palette.textPrimary, fontWeight = FontWeight.Bold) },
            text = {
                OutlinedTextField(
                    value = newPlaylistName,
                    onValueChange = { newPlaylistName = it },
                    placeholder = { Text("Playlist name") },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp)
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    controller.createPlaylist(newPlaylistName)
                    newPlaylistName = ""
                    showCreatePlaylist = false
                }) { Text("Create", color = palette.accent, fontWeight = FontWeight.Bold) }
            },
            dismissButton = {
                TextButton(onClick = { showCreatePlaylist = false }) { Text("Cancel", color = palette.textSecondary) }
            }
        )
    }
}

@Composable
private fun CollectionDetailContent(
    eyebrow: String,
    title: String,
    subtitle: String,
    artworkUri: String?,
    seed: String,
    tracks: List<Track>,
    activeTrackId: String?,
    onPlayAll: () -> Unit,
    onSmartShuffle: () -> Unit,
    onPlayTrack: (Int) -> Unit,
    onToggleLike: (String) -> Unit,
    onPlayNext: (Track) -> Unit,
    onAddToQueue: (Track) -> Unit
) {
    val palette = LocalLokalPalette.current
    val ambient = remember(seed, palette.accent) { ambientColorForSeed(seed, palette.accent) }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .fillMaxHeight(0.84f)
            .padding(horizontal = 16.dp)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .obsidianCard(cornerRadius = 22.dp, highlightAccent = true, accentOverride = ambient)
                .background(
                    Brush.radialGradient(
                        colors = listOf(ambient.copy(alpha = 0.25f), Color.Transparent),
                        radius = 650f
                    )
                )
                .padding(16.dp)
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    TrackArtwork(artworkUri = artworkUri, size = 76.dp, cornerRadius = 16.dp, seed = seed)
                    Column(modifier = Modifier.weight(1f)) {
                        Text(eyebrow, fontSize = 10.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = 1.2.sp, color = palette.accent)
                        Text(title, style = MaterialTheme.typography.headlineMedium, color = palette.textPrimary, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = palette.textSecondary)
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                    Button(
                        onClick = onPlayAll,
                        enabled = tracks.isNotEmpty(),
                        colors = ButtonDefaults.buttonColors(containerColor = palette.accent, contentColor = Color(0xFF0A0A0F)),
                        shape = RoundedCornerShape(50),
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Play All", fontWeight = FontWeight.Bold)
                    }
                    OutlinedButton(
                        onClick = onSmartShuffle,
                        enabled = tracks.isNotEmpty(),
                        shape = RoundedCornerShape(50),
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Default.Shuffle, contentDescription = null, tint = palette.accent, modifier = Modifier.size(17.dp))
                        Spacer(Modifier.width(5.dp))
                        Text("Smart Shuffle", color = palette.textPrimary, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }

        Spacer(Modifier.height(12.dp))
        if (tracks.isEmpty()) {
            Box(modifier = Modifier.fillMaxWidth().padding(28.dp), contentAlignment = Alignment.Center) {
                Text("No tracks in this collection yet.", color = palette.textSecondary)
            }
        } else {
            LazyColumn(
                contentPadding = PaddingValues(bottom = 32.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                itemsIndexed(tracks, key = { idx, t -> "${t.id}_$idx" }) { idx, track ->
                    TrackRow(
                        track = track,
                        isActive = activeTrackId == track.id,
                        onClick = { onPlayTrack(idx) },
                        onToggleLike = { onToggleLike(track.id) },
                        onPlayNext = { onPlayNext(track) },
                        onAddToQueue = { onAddToQueue(track) }
                    )
                }
            }
        }
    }
}
