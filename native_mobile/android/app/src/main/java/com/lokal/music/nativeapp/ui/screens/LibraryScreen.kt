package com.lokal.music.nativeapp.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.lokal.music.nativeapp.audio.LokalUiState
import com.lokal.music.nativeapp.model.Track
import com.lokal.music.nativeapp.ui.components.TrackArtwork
import com.lokal.music.nativeapp.ui.components.TrackRow
import com.lokal.music.nativeapp.ui.theme.LocalLokalPalette
import com.lokal.music.nativeapp.ui.theme.obsidianGlassCard

@Composable
fun LibraryScreen(
    state: LokalUiState,
    onSearchChange: (String) -> Unit,
    onScanLibrary: () -> Unit,
    onPlayTracks: (List<Track>, Int) -> Unit,
    onToggleLike: (String) -> Unit,
    onPlayNext: (Track) -> Unit,
    onAddToQueue: (Track) -> Unit,
    onCreatePlaylist: (String) -> Unit,
    onPlayPlaylist: (String) -> Unit
) {
    val palette = LocalLokalPalette.current
    var selectedTab by remember { mutableIntStateOf(0) }
    var showCreatePlaylist by remember { mutableStateOf(false) }
    var newPlaylistName by remember { mutableStateOf("") }
    val tabs = listOf("Tracks", "Albums", "Artists", "Playlists")

    val albums = remember(state.filteredTracks) {
        state.filteredTracks.groupBy { it.album }.entries.sortedBy { it.key.lowercase() }
    }
    val artists = remember(state.filteredTracks) {
        state.filteredTracks.groupBy { it.artist }.entries.sortedBy { it.key.lowercase() }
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
            Text("Library", style = MaterialTheme.typography.headlineLarge, color = palette.textPrimary)
            FilledTonalButton(
                onClick = onScanLibrary,
                colors = ButtonDefaults.filledTonalButtonColors(
                    containerColor = palette.accent.copy(alpha = 0.16f),
                    contentColor = palette.accent
                ),
                shape = RoundedCornerShape(14.dp)
            ) {
                Icon(Icons.Default.Refresh, contentDescription = "Scan", modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text(if (state.isScanning) "Scanning…" else "MediaStore Scan", fontWeight = FontWeight.SemiBold)
            }
        }

        state.scanStatus?.let {
            Spacer(Modifier.height(6.dp))
            Text(it, style = MaterialTheme.typography.bodyMedium, color = palette.secondaryAccent)
        }

        Spacer(Modifier.height(12.dp))
        OutlinedTextField(
            value = state.searchQuery,
            onValueChange = onSearchChange,
            modifier = Modifier.fillMaxWidth(),
            placeholder = { Text("Instant Rust search (tracks, artists, albums)…", color = palette.textSecondary) },
            leadingIcon = { Icon(Icons.Default.Search, contentDescription = null, tint = palette.accent) },
            trailingIcon = {
                if (state.searchQuery.isNotEmpty()) {
                    IconButton(onClick = { onSearchChange("") }) {
                        Icon(Icons.Default.Close, contentDescription = "Clear", tint = palette.textSecondary)
                    }
                }
            },
            singleLine = true,
            shape = RoundedCornerShape(16.dp),
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = palette.accent,
                unfocusedBorderColor = Color.White.copy(alpha = 0.14f),
                focusedContainerColor = palette.surfaceElevated,
                unfocusedContainerColor = palette.surfaceElevated,
                focusedTextColor = palette.textPrimary,
                unfocusedTextColor = palette.textPrimary
            )
        )

        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            tabs.forEachIndexed { idx, title ->
                FilterChip(
                    selected = selectedTab == idx,
                    onClick = { selectedTab = idx },
                    label = { Text(title, fontWeight = FontWeight.SemiBold) },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = palette.accent,
                        selectedLabelColor = Color(0xFF0D0D12),
                        containerColor = palette.surfaceElevated,
                        labelColor = palette.textSecondary
                    )
                )
            }
        }

        Spacer(Modifier.height(8.dp))
        when (selectedTab) {
            0 -> LazyColumn(
                contentPadding = PaddingValues(bottom = 156.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                itemsIndexed(state.filteredTracks, key = { _, t -> t.id }) { idx, track ->
                    TrackRow(
                        track = track,
                        isActive = state.currentTrack?.id == track.id,
                        onClick = { onPlayTracks(state.filteredTracks, idx) },
                        onToggleLike = { onToggleLike(track.id) },
                        onPlayNext = { onPlayNext(track) },
                        onAddToQueue = { onAddToQueue(track) }
                    )
                }
            }

            1 -> LazyColumn(
                contentPadding = PaddingValues(bottom = 156.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                items(albums, key = { it.key }) { (albumName, albumTracks) ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .obsidianGlassCard(cornerRadius = 16.dp)
                            .clickable { onPlayTracks(albumTracks, 0) }
                            .padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        TrackArtwork(albumTracks.firstOrNull()?.artworkUri, size = 56.dp, cornerRadius = 12.dp)
                        Spacer(Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(albumName, color = palette.textPrimary, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text("${albumTracks.firstOrNull()?.artist ?: ""} • ${albumTracks.size} tracks", color = palette.textSecondary, style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
            }

            2 -> LazyColumn(
                contentPadding = PaddingValues(bottom = 156.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                items(artists, key = { it.key }) { (artistName, artistTracks) ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .obsidianGlassCard(cornerRadius = 16.dp)
                            .clickable { onPlayTracks(artistTracks, 0) }
                            .padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(artistName, color = palette.textPrimary, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text("${artistTracks.size} tracks", color = palette.textSecondary, style = MaterialTheme.typography.bodyMedium)
                        }
                        Text("PLAY", color = palette.accent, style = MaterialTheme.typography.labelMedium)
                    }
                }
            }

            else -> LazyColumn(
                contentPadding = PaddingValues(bottom = 156.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                item {
                    Button(
                        onClick = { showCreatePlaylist = true },
                        colors = ButtonDefaults.buttonColors(containerColor = palette.accent, contentColor = Color(0xFF0D0D12)),
                        shape = RoundedCornerShape(14.dp)
                    ) {
                        Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("New Playlist", fontWeight = FontWeight.Bold)
                    }
                }
                items(state.playlists, key = { it.id }) { pl ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .obsidianGlassCard(cornerRadius = 16.dp)
                            .clickable { onPlayPlaylist(pl.id) }
                            .padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.AutoMirrored.Filled.QueueMusic, contentDescription = null, tint = palette.accent, modifier = Modifier.size(28.dp))
                        Spacer(Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(pl.name, color = palette.textPrimary, style = MaterialTheme.typography.titleMedium)
                            Text("${pl.trackCount} tracks", color = palette.textSecondary, style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
            }
        }
    }

    if (showCreatePlaylist) {
        AlertDialog(
            onDismissRequest = { showCreatePlaylist = false },
            containerColor = Color(0xFF171722),
            title = { Text("Create Playlist", color = palette.textPrimary) },
            text = {
                OutlinedTextField(
                    value = newPlaylistName,
                    onValueChange = { newPlaylistName = it },
                    placeholder = { Text("Playlist name") },
                    singleLine = true
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    onCreatePlaylist(newPlaylistName)
                    newPlaylistName = ""
                    showCreatePlaylist = false
                }) { Text("Create", color = palette.accent) }
            },
            dismissButton = {
                TextButton(onClick = { showCreatePlaylist = false }) { Text("Cancel", color = palette.textSecondary) }
            }
        )
    }
}
