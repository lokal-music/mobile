package com.lokal.music.nativeapp.ui.screens

import com.lokal.music.nativeapp.ui.theme.LokalType
import com.lokal.music.nativeapp.ui.theme.LokalRadius
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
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
import com.lokal.music.nativeapp.model.CoverFlowAlbum
import com.lokal.music.nativeapp.model.Playlist
import com.lokal.music.nativeapp.model.Track
import com.lokal.music.nativeapp.model.formatTrackSpec
import com.lokal.music.nativeapp.ui.components.AppleCoverFlow
import com.lokal.music.nativeapp.ui.components.TrackArtwork
import com.lokal.music.nativeapp.ui.components.TrackRow
import com.lokal.music.nativeapp.ui.theme.DMMonoFontFamily
import com.lokal.music.nativeapp.ui.theme.LocalLokalPalette
import com.lokal.music.nativeapp.ui.theme.ambientColorForSeed
import com.lokal.music.nativeapp.ui.theme.lokalSurface
import com.lokal.music.nativeapp.ui.theme.lokalSurface2

private enum class LibrarySectionTab(val label: String) {
    ALBUMS("Albums"),
    SONGS("Songs"),
    ARTISTS("Artists"),
    GENRES("Genres"),
    FOLDERS("Folders"),
    PLAYLISTS("Playlists")
}

private enum class QualityFilter(val label: String) {
    ALL("All"),
    HI_RES("Hi-Res"),
    LOSSLESS("Lossless"),
    HIGH("High"),
    STANDARD("Standard")
}

private sealed interface LibraryDetail {
    data class Album(val name: String, val artist: String, val year: Int, val tracks: List<Track>) : LibraryDetail
    data class Artist(val name: String, val tracks: List<Track>) : LibraryDetail
    data class PlaylistItem(val playlist: Playlist) : LibraryDetail
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LibraryScreen(
    state: LokalUiState,
    controller: PlayerController,
    isTablet: Boolean,
    initialAlbumName: String?,
    initialArtistName: String?,
    onConsumeInitialNav: () -> Unit,
    onScanLibrary: () -> Unit,
    onOpenSettings: () -> Unit,
    onAddToPlaylist: (Track) -> Unit
) {
    val palette = LocalLokalPalette.current
    var section by remember { mutableStateOf(LibrarySectionTab.ALBUMS) }
    var albumViewCoverFlow by remember { mutableStateOf(false) }
    var qualityFilter by remember { mutableStateOf(QualityFilter.ALL) }
    var localFilter by remember { mutableStateOf("") }
    var showCreatePlaylist by remember { mutableStateOf(false) }
    var newPlaylistName by remember { mutableStateOf("") }
    var activeDetail by remember { mutableStateOf<LibraryDetail?>(null) }

    val albums = remember(state.tracks) {
        val map = LinkedHashMap<String, MutableList<Track>>()
        state.tracks.forEach { t ->
            val key = "${t.album.ifBlank { "Unknown Album" }}__${t.artist.ifBlank { "Unknown Artist" }}"
            map.getOrPut(key) { mutableListOf() }.add(t)
        }
        map.entries.map { (key, list) ->
            val first = list.first()
            CoverFlowAlbum(
                key = key,
                album = first.album.ifBlank { "Unknown Album" },
                artist = first.artist.ifBlank { "Unknown Artist" },
                year = first.year,
                artworkUri = list.firstOrNull { !it.artworkUri.isNullOrBlank() }?.artworkUri,
                tracks = list,
                specSummary = formatTrackSpec(first)
            )
        }.sortedBy { it.album.lowercase() }
    }

    val artists = remember(state.tracks) {
        state.tracks
            .groupBy { it.artist.ifBlank { "Unknown Artist" } }
            .entries
            .sortedBy { it.key.lowercase() }
    }

    val genres = remember(state.tracks) {
        state.tracks
            .groupBy { it.genre.ifBlank { "Uncategorized" } }
            .entries
            .sortedByDescending { it.value.size }
    }

    val folders = remember(state.tracks) {
        state.tracks
            .groupBy { it.folderPath.ifBlank { "Music" } }
            .entries
            .sortedBy { it.key.lowercase() }
    }

    // Handle external navigation from Cover Flow / Full Player ("Go to Album" / "Go to Artist")
    LaunchedEffect(initialAlbumName, initialArtistName, state.tracks.size) {
        if (!initialAlbumName.isNullOrBlank()) {
            val match = state.tracks.filter { it.album.equals(initialAlbumName, ignoreCase = true) }
            if (match.isNotEmpty()) {
                section = LibrarySectionTab.ALBUMS
                activeDetail = LibraryDetail.Album(
                    name = match.first().album,
                    artist = match.first().artist,
                    year = match.first().year,
                    tracks = match
                )
            }
            onConsumeInitialNav()
        } else if (!initialArtistName.isNullOrBlank()) {
            val match = state.tracks.filter { it.artist.equals(initialArtistName, ignoreCase = true) }
            if (match.isNotEmpty()) {
                section = LibrarySectionTab.ARTISTS
                activeDetail = LibraryDetail.Artist(match.first().artist, match)
            }
            onConsumeInitialNav()
        }
    }

    val filteredSongs = remember(state.tracks, qualityFilter, localFilter) {
        val q = localFilter.trim().lowercase()
        state.tracks.filter { t ->
            val matchesQuality = when (qualityFilter) {
                QualityFilter.ALL -> true
                QualityFilter.HI_RES -> t.qualityTier.contains("Hi-Res", ignoreCase = true)
                QualityFilter.LOSSLESS -> t.qualityTier.equals("Lossless", ignoreCase = true)
                QualityFilter.HIGH -> t.qualityTier.equals("High", ignoreCase = true)
                QualityFilter.STANDARD -> t.qualityTier.equals("Standard", ignoreCase = true)
            }
            val matchesQuery = q.isBlank() ||
                t.title.lowercase().contains(q) ||
                t.artist.lowercase().contains(q) ||
                t.album.lowercase().contains(q)
            matchesQuality && matchesQuery
        }
    }

    val qualityCounts = remember(state.tracks) {
        mapOf(
            QualityFilter.ALL to state.tracks.size,
            QualityFilter.HI_RES to state.tracks.count { it.qualityTier.contains("Hi-Res", ignoreCase = true) },
            QualityFilter.LOSSLESS to state.tracks.count { it.qualityTier.equals("Lossless", ignoreCase = true) },
            QualityFilter.HIGH to state.tracks.count { it.qualityTier.equals("High", ignoreCase = true) },
            QualityFilter.STANDARD to state.tracks.count { it.qualityTier.equals("Standard", ignoreCase = true) }
        )
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(palette.obsidianBg)
    ) {
        // Clean Unified Header matching HomeScreen (NO Appearance icon!)
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 18.dp)
                .padding(top = 14.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.Bottom,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Text(
                        text = "Library",
                        style = MaterialTheme.typography.headlineLarge,
                        color = palette.textPrimary
                    )
                    Text(
                        text = "${state.tracks.size} songs · ${albums.size} albums",
                        fontFamily = DMMonoFontFamily,
                        fontSize = LokalType.Small,
                        color = palette.textSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(bottom = 3.dp)
                    )
                }

                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .clickable(onClick = onScanLibrary)
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Icon(
                            Icons.Default.CreateNewFolder,
                            contentDescription = "Scan Folder",
                            tint = if (state.isScanning) palette.accent else palette.textPrimary,
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            if (state.isScanning) "Scanning…" else "Scan",
                            fontSize = LokalType.Small,
                            fontWeight = FontWeight.Medium,
                            color = if (state.isScanning) palette.accent else palette.textPrimary
                        )
                    }
                    IconButton(onClick = onOpenSettings, modifier = Modifier.size(38.dp)) {
                        Icon(Icons.Default.Settings, "Settings", tint = palette.textSecondary, modifier = Modifier.size(19.dp))
                    }
                }
            }

            state.scanStatus?.let {
                Spacer(Modifier.height(4.dp))
                Text(it, fontFamily = DMMonoFontFamily, fontSize = LokalType.Caption, color = palette.accent)
            }

            Spacer(Modifier.height(10.dp))

            // Clean Underlined Section Bar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(20.dp)
            ) {
                LibrarySectionTab.entries.forEach { tab ->
                    val active = section == tab
                    Column(
                        modifier = Modifier
                            .clickable {
                                section = tab
                                activeDetail = null
                            }
                            .padding(top = 4.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(
                            text = tab.label,
                            fontSize = LokalType.BodyLarge,
                            fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
                            color = if (active) palette.textPrimary else palette.textSecondary
                        )
                        Spacer(Modifier.height(10.dp))
                        Box(
                            modifier = Modifier
                                .width(if (active) 34.dp else 0.dp)
                                .height(2.dp)
                                .clip(CircleShape)
                                .background(if (active) palette.accent else Color.Transparent)
                        )
                    }
                }
            }
            HorizontalDivider(color = palette.border)
        }

        // Body
        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
            when (section) {
                LibrarySectionTab.ALBUMS -> {
                    Column(modifier = Modifier.fillMaxSize()) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 18.dp, vertical = 10.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("${albums.size} Albums", fontSize = LokalType.Body, color = palette.textSecondary)
                            Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                                Text(
                                    "Grid",
                                    fontSize = LokalType.Small,
                                    fontWeight = FontWeight.Medium,
                                    color = if (!albumViewCoverFlow) palette.accent else palette.textSecondary,
                                    modifier = Modifier.clickable { albumViewCoverFlow = false }
                                )
                                Text(
                                    "Cover Flow",
                                    fontSize = LokalType.Small,
                                    fontWeight = FontWeight.Medium,
                                    color = if (albumViewCoverFlow) palette.accent else palette.textSecondary,
                                    modifier = Modifier.clickable { albumViewCoverFlow = true }
                                )
                            }
                        }

                        if (albumViewCoverFlow) {
                            Box(modifier = Modifier.fillMaxSize().padding(top = 12.dp)) {
                                AppleCoverFlow(
                                    albums = albums,
                                    onPlayAlbum = { controller.playQueue(it.tracks, 0, source = it.album) },
                                    onPlayTrackFromAlbum = { tr, list, name ->
                                        val idx = list.indexOfFirst { it.id == tr.id }.coerceAtLeast(0)
                                        controller.playQueue(list, idx, source = name)
                                    },
                                    onSelectAlbum = {
                                        activeDetail = LibraryDetail.Album(it.album, it.artist, it.year, it.tracks)
                                    }
                                )
                            }
                        } else {
                            LazyVerticalGrid(
                                columns = GridCells.Fixed(if (isTablet) 4 else 2),
                                contentPadding = PaddingValues(start = 18.dp, end = 18.dp, bottom = 175.dp),
                                verticalArrangement = Arrangement.spacedBy(16.dp),
                                horizontalArrangement = Arrangement.spacedBy(14.dp)
                            ) {
                                items(albums, key = { it.key }) { album ->
                                    Column(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clickable {
                                                activeDetail = LibraryDetail.Album(album.album, album.artist, album.year, album.tracks)
                                            },
                                        verticalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Box(modifier = Modifier.fillMaxWidth().aspectRatio(1f)) {
                                            TrackArtwork(
                                                artworkUri = album.artworkUri,
                                                size = 180.dp,
                                                cornerRadius = LokalRadius.Sm,
                                                seed = album.key,
                                                modifier = Modifier.fillMaxSize()
                                            )
                                            Box(
                                                modifier = Modifier
                                                    .align(Alignment.BottomEnd)
                                                    .padding(8.dp)
                                                    .size(34.dp)
                                                    .clip(CircleShape)
                                                    .background(palette.accent)
                                                    .clickable { controller.playQueue(album.tracks, 0, source = album.album) },
                                                contentAlignment = Alignment.Center
                                            ) {
                                                Icon(Icons.Default.PlayArrow, "Play Album", tint = palette.onAccent, modifier = Modifier.size(18.dp))
                                            }
                                        }
                                        Text(
                                            album.album,
                                            style = MaterialTheme.typography.titleMedium,
                                            color = palette.textPrimary,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            buildString {
                                                append(album.artist)
                                                if (album.year > 0) append(" · ${album.year}")
                                            },
                                            fontSize = LokalType.Small,
                                            color = palette.textSecondary,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                // UNBOUNDED SONGS LIST (Zero 500-song cap!)
                LibrarySectionTab.SONGS -> {
                    Column(modifier = Modifier.fillMaxSize()) {
                        Column(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 10.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                QualityFilter.entries.forEach { qf ->
                                    val active = qualityFilter == qf
                                    val cnt = qualityCounts[qf] ?: 0
                                    Box(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(50))
                                            .background(if (active) palette.accent else palette.surfaceElevated)
                                            .clickable { qualityFilter = qf }
                                            .padding(horizontal = 12.dp, vertical = 6.dp)
                                    ) {
                                        Text(
                                            "${qf.label} ($cnt)",
                                            fontSize = LokalType.Small,
                                            fontWeight = FontWeight.Medium,
                                            color = if (active) palette.onAccent else palette.textSecondary
                                        )
                                    }
                                }
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                OutlinedTextField(
                                    value = localFilter,
                                    onValueChange = { localFilter = it },
                                    placeholder = { Text("Filter all ${state.tracks.size} songs…", fontSize = LokalType.Body, color = palette.textMuted) },
                                    singleLine = true,
                                    shape = RoundedCornerShape(50),
                                    modifier = Modifier.weight(1f),
                                    colors = OutlinedTextFieldDefaults.colors(
                                        focusedBorderColor = palette.accent,
                                        unfocusedBorderColor = palette.border,
                                        focusedContainerColor = palette.surfaceElevated,
                                        unfocusedContainerColor = palette.surfaceElevated,
                                        focusedTextColor = palette.textPrimary,
                                        unfocusedTextColor = palette.textPrimary
                                    )
                                )
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(50))
                                        .background(palette.accent)
                                        .clickable {
                                            if (filteredSongs.isNotEmpty()) {
                                                controller.playQueue(filteredSongs, 0, source = "Songs")
                                            }
                                        }
                                        .padding(horizontal = 14.dp, vertical = 10.dp)
                                ) {
                                    Text("Play", fontSize = LokalType.Small, fontWeight = FontWeight.SemiBold, color = palette.onAccent)
                                }
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(50))
                                        .background(palette.surfaceElevated)
                                        .clickable {
                                            if (filteredSongs.isNotEmpty()) {
                                                controller.playSmartShuffled(filteredSongs, source = "Library Shuffle")
                                            }
                                        }
                                        .padding(horizontal = 12.dp, vertical = 10.dp)
                                ) {
                                    Icon(Icons.Default.Shuffle, "Shuffle", tint = palette.textPrimary, modifier = Modifier.size(16.dp))
                                }
                            }
                        }

                        HorizontalDivider(color = palette.border)

                        LazyColumn(
                            contentPadding = PaddingValues(start = 10.dp, end = 10.dp, top = 4.dp, bottom = 175.dp),
                            verticalArrangement = Arrangement.spacedBy(1.dp)
                        ) {
                            itemsIndexed(filteredSongs, key = { _, t -> t.id }) { idx, track ->
                                TrackRow(
                                    track = track,
                                    index = idx,
                                    isActive = state.currentTrack?.id == track.id,
                                    isPlaying = state.isPlaying,
                                    onClick = { controller.playQueue(filteredSongs, idx, source = "Library") },
                                    onToggleLike = { controller.toggleLike(track.id) },
                                    onPlayNext = { controller.playNext(track) },
                                    onAddToQueue = { controller.addToQueue(track) },
                                    onAddToPlaylist = { onAddToPlaylist(track) },
                                    onViewAlbum = { albumName ->
                                        val match = state.tracks.filter { it.album.equals(albumName, ignoreCase = true) }
                                        if (match.isNotEmpty()) {
                                            activeDetail = LibraryDetail.Album(match.first().album, match.first().artist, match.first().year, match)
                                        }
                                    }
                                )
                            }
                        }
                    }
                }

                LibrarySectionTab.ARTISTS -> {
                    LazyColumn(
                        contentPadding = PaddingValues(start = 18.dp, end = 18.dp, top = 10.dp, bottom = 175.dp)
                    ) {
                        items(artists, key = { it.key }) { (artistName, artistTracks) ->
                            val albumCount = remember(artistTracks) { artistTracks.map { it.album }.distinct().size }
                            val artUri = artistTracks.firstOrNull { !it.artworkUri.isNullOrBlank() }?.artworkUri
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { activeDetail = LibraryDetail.Artist(artistName, artistTracks) }
                                    .padding(vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                TrackArtwork(artworkUri = artUri, size = 46.dp, cornerRadius = 50.dp, seed = artistName)
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(artistName, style = MaterialTheme.typography.titleMedium, color = palette.textPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text("$albumCount album${if (albumCount == 1) "" else "s"} · ${artistTracks.size} tracks", fontSize = LokalType.Small, color = palette.textSecondary)
                                }
                                Icon(Icons.Default.ChevronRight, null, tint = palette.textMuted, modifier = Modifier.size(18.dp))
                            }
                            HorizontalDivider(color = palette.border)
                        }
                    }
                }

                LibrarySectionTab.GENRES -> {
                    LazyColumn(
                        contentPadding = PaddingValues(start = 18.dp, end = 18.dp, top = 10.dp, bottom = 175.dp)
                    ) {
                        items(genres, key = { it.key }) { (genreName, genreTracks) ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { controller.playQueue(genreTracks, 0, source = genreName) }
                                    .padding(vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.weight(1f)) {
                                    TrackArtwork(artworkUri = genreTracks.firstOrNull()?.artworkUri, size = 46.dp, cornerRadius = LokalRadius.Sm, seed = genreName)
                                    Column {
                                        Text(genreName, style = MaterialTheme.typography.titleMedium, color = palette.textPrimary)
                                        Text("${genreTracks.size} tracks", fontSize = LokalType.Small, color = palette.textSecondary)
                                    }
                                }
                                Box(
                                    modifier = Modifier
                                        .size(34.dp)
                                        .clip(CircleShape)
                                        .background(palette.accent),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(Icons.Default.PlayArrow, "Play", tint = palette.onAccent, modifier = Modifier.size(18.dp))
                                }
                            }
                            HorizontalDivider(color = palette.border)
                        }
                    }
                }

                LibrarySectionTab.FOLDERS -> {
                    LazyColumn(
                        contentPadding = PaddingValues(start = 18.dp, end = 18.dp, top = 10.dp, bottom = 175.dp)
                    ) {
                        items(folders, key = { it.key }) { (folderPath, folderTracks) ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { controller.playQueue(folderTracks, 0, source = folderPath) }
                                    .padding(vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.weight(1f)) {
                                    Icon(Icons.Default.Folder, null, tint = palette.accent, modifier = Modifier.size(20.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(folderPath, fontFamily = DMMonoFontFamily, fontSize = LokalType.Body, color = palette.textPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        Text("${folderTracks.size} files · ${formatTrackSpec(folderTracks.first())}", fontSize = LokalType.Small, color = palette.textSecondary)
                                    }
                                }
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(50))
                                        .background(palette.accent)
                                        .padding(horizontal = 12.dp, vertical = 6.dp)
                                ) {
                                    Text("Play", fontSize = LokalType.Small, fontWeight = FontWeight.SemiBold, color = palette.onAccent)
                                }
                            }
                            HorizontalDivider(color = palette.border)
                        }
                    }
                }

                LibrarySectionTab.PLAYLISTS -> {
                    LazyColumn(
                        contentPadding = PaddingValues(start = 18.dp, end = 18.dp, top = 12.dp, bottom = 175.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        item {
                            Button(
                                onClick = { showCreatePlaylist = true },
                                colors = ButtonDefaults.buttonColors(containerColor = palette.accent, contentColor = palette.onAccent),
                                shape = RoundedCornerShape(50),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Icon(Icons.Default.Add, null, modifier = Modifier.size(17.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("New Playlist", fontWeight = FontWeight.SemiBold)
                            }
                        }

                        // Smart Playlists (Liked & Lossless)
                        item {
                            val likedTracks = remember(state.tracks) { state.tracks.filter { it.liked } }
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .lokalSurface(cornerRadius = LokalRadius.Lg)
                                    .clickable {
                                        if (likedTracks.isNotEmpty()) controller.playQueue(likedTracks, 0, source = "Liked Songs")
                                    }
                                    .padding(14.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                    Box(
                                        modifier = Modifier.size(42.dp).clip(RoundedCornerShape(LokalRadius.Md)).background(palette.accent.copy(alpha = 0.16f)),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(Icons.Default.Favorite, null, tint = palette.accent, modifier = Modifier.size(20.dp))
                                    }
                                    Column {
                                        Text("Liked Songs", style = MaterialTheme.typography.titleMedium, color = palette.textPrimary)
                                        Text("${likedTracks.size} favorites", fontSize = LokalType.Small, color = palette.textSecondary)
                                    }
                                }
                                Icon(Icons.Default.PlayArrow, null, tint = palette.accent)
                            }
                        }

                        items(state.playlists, key = { it.id }) { pl ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .lokalSurface(cornerRadius = LokalRadius.Lg)
                                    .clickable { activeDetail = LibraryDetail.PlaylistItem(pl) }
                                    .padding(14.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.weight(1f)) {
                                    Box(
                                        modifier = Modifier.size(42.dp).clip(RoundedCornerShape(LokalRadius.Md)).background(palette.surfaceElevated),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(Icons.AutoMirrored.Filled.QueueMusic, null, tint = palette.textPrimary, modifier = Modifier.size(20.dp))
                                    }
                                    Column {
                                        Text(pl.name, style = MaterialTheme.typography.titleMedium, color = palette.textPrimary)
                                        Text("${pl.trackCount} songs", fontSize = LokalType.Small, color = palette.textSecondary)
                                    }
                                }
                                Icon(Icons.Default.ChevronRight, null, tint = palette.textMuted)
                            }
                        }
                    }
                }
            }
        }
    }

    // Detail Sheet (Album / Artist / Playlist)
    activeDetail?.let { detail ->
        ModalBottomSheet(
            onDismissRequest = { activeDetail = null },
            containerColor = palette.surfaceCard,
            dragHandle = { BottomSheetDefaults.DragHandle(color = palette.border2) }
        ) {
            when (detail) {
                is LibraryDetail.Album -> CollectionDetailSheet(
                    eyebrow = "ALBUM",
                    title = detail.name,
                    subtitle = buildString {
                        append(detail.artist)
                        if (detail.year > 0) append(" · ${detail.year}")
                        append(" · ${detail.tracks.size} songs")
                    },
                    artworkUri = detail.tracks.firstOrNull { !it.artworkUri.isNullOrBlank() }?.artworkUri,
                    seed = "${detail.artist}:${detail.name}",
                    tracks = detail.tracks,
                    activeTrackId = state.currentTrack?.id,
                    isPlaying = state.isPlaying,
                    onPlayAll = {
                        controller.playQueue(detail.tracks, 0, source = detail.name)
                        activeDetail = null
                    },
                    onShuffle = {
                        controller.playSmartShuffled(detail.tracks, source = detail.name)
                        activeDetail = null
                    },
                    onPlayTrack = { idx -> controller.playQueue(detail.tracks, idx, source = detail.name) },
                    onToggleLike = { controller.toggleLike(it) },
                    onPlayNext = { controller.playNext(it) },
                    onAddToQueue = { controller.addToQueue(it) },
                    onAddToPlaylist = onAddToPlaylist
                )
                is LibraryDetail.Artist -> CollectionDetailSheet(
                    eyebrow = "ARTIST",
                    title = detail.name,
                    subtitle = "${detail.tracks.map { it.album }.distinct().size} albums · ${detail.tracks.size} songs",
                    artworkUri = detail.tracks.firstOrNull { !it.artworkUri.isNullOrBlank() }?.artworkUri,
                    seed = detail.name,
                    tracks = detail.tracks,
                    activeTrackId = state.currentTrack?.id,
                    isPlaying = state.isPlaying,
                    onPlayAll = {
                        controller.playQueue(detail.tracks, 0, source = detail.name)
                        activeDetail = null
                    },
                    onShuffle = {
                        controller.playSmartShuffled(detail.tracks, source = detail.name)
                        activeDetail = null
                    },
                    onPlayTrack = { idx -> controller.playQueue(detail.tracks, idx, source = detail.name) },
                    onToggleLike = { controller.toggleLike(it) },
                    onPlayNext = { controller.playNext(it) },
                    onAddToQueue = { controller.addToQueue(it) },
                    onAddToPlaylist = onAddToPlaylist
                )
                is LibraryDetail.PlaylistItem -> {
                    var plTracks by remember(detail.playlist.id) { mutableStateOf<List<Track>>(emptyList()) }
                    LaunchedEffect(detail.playlist.id) {
                        controller.loadPlaylistTracks(detail.playlist.id) { plTracks = it }
                    }
                    CollectionDetailSheet(
                        eyebrow = "PLAYLIST",
                        title = detail.playlist.name,
                        subtitle = "${plTracks.size} songs",
                        artworkUri = plTracks.firstOrNull { !it.artworkUri.isNullOrBlank() }?.artworkUri,
                        seed = detail.playlist.name,
                        tracks = plTracks,
                        activeTrackId = state.currentTrack?.id,
                        isPlaying = state.isPlaying,
                        onPlayAll = {
                            controller.playPlaylist(detail.playlist.id, detail.playlist.name)
                            activeDetail = null
                        },
                        onShuffle = {
                            controller.playPlaylistShuffled(detail.playlist.id, detail.playlist.name)
                            activeDetail = null
                        },
                        onPlayTrack = { idx -> controller.playQueue(plTracks, idx, source = detail.playlist.name) },
                        onToggleLike = { controller.toggleLike(it) },
                        onPlayNext = { controller.playNext(it) },
                        onAddToQueue = { controller.addToQueue(it) },
                        onAddToPlaylist = onAddToPlaylist
                    )
                }
            }
        }
    }

    if (showCreatePlaylist) {
        AlertDialog(
            onDismissRequest = { showCreatePlaylist = false },
            containerColor = palette.surfaceElevated,
            title = { Text("Create Playlist", color = palette.textPrimary) },
            text = {
                OutlinedTextField(
                    value = newPlaylistName,
                    onValueChange = { newPlaylistName = it },
                    placeholder = { Text("Playlist name") },
                    singleLine = true,
                    shape = RoundedCornerShape(LokalRadius.Md)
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
private fun CollectionDetailSheet(
    eyebrow: String,
    title: String,
    subtitle: String,
    artworkUri: String?,
    seed: String,
    tracks: List<Track>,
    activeTrackId: String?,
    isPlaying: Boolean,
    onPlayAll: () -> Unit,
    onShuffle: () -> Unit,
    onPlayTrack: (Int) -> Unit,
    onToggleLike: (String) -> Unit,
    onPlayNext: (Track) -> Unit,
    onAddToQueue: (Track) -> Unit,
    onAddToPlaylist: (Track) -> Unit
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
                .lokalSurface(cornerRadius = LokalRadius.Xl, highlightAccent = true, accentOverride = ambient)
                .background(Brush.radialGradient(listOf(ambient.copy(alpha = 0.20f), Color.Transparent), radius = 600f))
                .padding(16.dp)
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    TrackArtwork(artworkUri = artworkUri, size = 76.dp, cornerRadius = LokalRadius.Md, seed = seed)
                    Column(modifier = Modifier.weight(1f)) {
                        Text(eyebrow, fontFamily = DMMonoFontFamily, fontSize = LokalType.Micro, color = palette.accent)
                        Text(title, style = MaterialTheme.typography.headlineMedium, color = palette.textPrimary, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = palette.textSecondary)
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                    Button(
                        onClick = onPlayAll,
                        enabled = tracks.isNotEmpty(),
                        colors = ButtonDefaults.buttonColors(containerColor = palette.accent, contentColor = palette.onAccent),
                        shape = RoundedCornerShape(50),
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Default.PlayArrow, null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Play", fontWeight = FontWeight.SemiBold)
                    }
                    OutlinedButton(
                        onClick = onShuffle,
                        enabled = tracks.isNotEmpty(),
                        shape = RoundedCornerShape(50),
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Default.Shuffle, null, tint = palette.accent, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(5.dp))
                        Text("Shuffle", color = palette.textPrimary)
                    }
                }
            }
        }
        Spacer(Modifier.height(10.dp))
        LazyColumn(contentPadding = PaddingValues(bottom = 32.dp)) {
            itemsIndexed(tracks, key = { idx, t -> "${t.id}_$idx" }) { idx, track ->
                TrackRow(
                    track = track,
                    index = idx,
                    isActive = activeTrackId == track.id,
                    isPlaying = isPlaying,
                    onClick = { onPlayTrack(idx) },
                    onToggleLike = { onToggleLike(track.id) },
                    onPlayNext = { onPlayNext(track) },
                    onAddToQueue = { onAddToQueue(track) },
                    onAddToPlaylist = { onAddToPlaylist(track) }
                )
            }
        }
    }
}
