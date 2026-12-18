package com.lokal.music.nativeapp.ui.screens

import com.lokal.music.nativeapp.ui.theme.LokalType
import com.lokal.music.nativeapp.ui.theme.LokalRadius
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lokal.music.nativeapp.audio.LokalUiState
import com.lokal.music.nativeapp.audio.PlayerController
import com.lokal.music.nativeapp.model.Track
import com.lokal.music.nativeapp.ui.components.TrackArtwork
import com.lokal.music.nativeapp.ui.components.TrackRow
import com.lokal.music.nativeapp.ui.theme.LocalLokalPalette
import com.lokal.music.nativeapp.ui.theme.lokalSurface

private enum class SearchScopeTab(val label: String) {
    ALL("All Sources"),
    LIBRARY("Local Library"),
    ALBUMS("Albums"),
    ARTISTS("Artists")
}

@Composable
fun SearchScreen(
    state: LokalUiState,
    controller: PlayerController,
    onOpenSettings: () -> Unit,
    onAddToPlaylist: (Track) -> Unit,
    onViewAlbum: (String) -> Unit
) {
    val palette = LocalLokalPalette.current
    var scope by remember { mutableStateOf(SearchScopeTab.ALL) }

    val q = state.searchQuery.trim().lowercase()
    val matchedTracks = remember(state.filteredTracks, state.tracks, q) {
        if (q.isBlank()) state.tracks.take(10) else state.filteredTracks
    }
    val matchedAlbums = remember(state.tracks, q) {
        state.tracks
            .groupBy { it.album.ifBlank { "Unknown Album" } }
            .entries
            .filter { (album, list) ->
                q.isBlank() || album.lowercase().contains(q) || list.any { it.artist.lowercase().contains(q) }
            }
            .take(12)
    }
    val matchedArtists = remember(state.tracks, q) {
        state.tracks
            .groupBy { it.artist.ifBlank { "Unknown Artist" } }
            .entries
            .filter { (artist, _) -> q.isBlank() || artist.lowercase().contains(q) }
            .take(12)
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(palette.obsidianBg),
        contentPadding = PaddingValues(start = 18.dp, end = 18.dp, top = 14.dp, bottom = 175.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        // Header
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text("Unified Local Index", fontSize = LokalType.Small, color = palette.textSecondary)
                    Text("Search", style = MaterialTheme.typography.headlineLarge, color = palette.textPrimary)
                }
                IconButton(onClick = onOpenSettings, modifier = Modifier.size(38.dp)) {
                    Icon(Icons.Default.Settings, "Settings", tint = palette.textSecondary, modifier = Modifier.size(19.dp))
                }
            }
        }

        // Main Search Input
        item {
            OutlinedTextField(
                value = state.searchQuery,
                onValueChange = { controller.updateSearchQuery(it) },
                modifier = Modifier.fillMaxWidth(),
                placeholder = { Text("Search tracks, artists, albums, genres…", color = palette.textMuted, fontSize = LokalType.BodyLarge) },
                leadingIcon = { Icon(Icons.Default.Search, null, tint = palette.textSecondary, modifier = Modifier.size(20.dp)) },
                trailingIcon = {
                    if (state.searchQuery.isNotEmpty()) {
                        IconButton(onClick = { controller.updateSearchQuery("") }) {
                            Icon(Icons.Default.Close, "Clear", tint = palette.textSecondary, modifier = Modifier.size(18.dp))
                        }
                    }
                },
                singleLine = true,
                shape = RoundedCornerShape(LokalRadius.Lg),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = palette.accent,
                    unfocusedBorderColor = palette.border2,
                    focusedContainerColor = palette.surfaceCard,
                    unfocusedContainerColor = palette.surfaceCard,
                    focusedTextColor = palette.textPrimary,
                    unfocusedTextColor = palette.textPrimary
                )
            )
        }

        // Scope Pills
        item {
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                SearchScopeTab.entries.forEach { tab ->
                    val active = scope == tab
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .background(if (active) palette.accent else palette.surfaceCard)
                            .clickable { scope = tab }
                            .padding(horizontal = 14.dp, vertical = 8.dp)
                    ) {
                        Text(
                            tab.label,
                            fontSize = LokalType.Body,
                            fontWeight = FontWeight.Medium,
                            color = if (active) palette.onAccent else palette.textSecondary
                        )
                    }
                }
            }
        }

        // Tracks Section
        if (scope == SearchScopeTab.ALL || scope == SearchScopeTab.LIBRARY) {
            item {
                Text(
                    "Local Library (${matchedTracks.size})",
                    style = MaterialTheme.typography.titleLarge,
                    color = palette.textPrimary
                )
            }
            if (matchedTracks.isEmpty()) {
                item {
                    Text(
                        if (q.isBlank()) "Scan your library to search all local tracks." else "No local matches for “${state.searchQuery}”.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = palette.textSecondary
                    )
                }
            } else {
                itemsIndexed(matchedTracks, key = { _, t -> "search_${t.id}" }) { idx, track ->
                    TrackRow(
                        track = track,
                        isActive = state.currentTrack?.id == track.id,
                        isPlaying = state.isPlaying,
                        onClick = { controller.playQueue(matchedTracks, idx, source = "Search") },
                        onToggleLike = { controller.toggleLike(track.id) },
                        onPlayNext = { controller.playNext(track) },
                        onAddToQueue = { controller.addToQueue(track) },
                        onAddToPlaylist = { onAddToPlaylist(track) },
                        onViewAlbum = onViewAlbum
                    )
                }
            }
        }

        // Albums Section
        if ((scope == SearchScopeTab.ALL || scope == SearchScopeTab.ALBUMS) && matchedAlbums.isNotEmpty()) {
            item {
                Text("Albums (${matchedAlbums.size})", style = MaterialTheme.typography.titleLarge, color = palette.textPrimary)
            }
            items(matchedAlbums, key = { "alb_${it.key}" }) { (albumName, list) ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .lokalSurface(cornerRadius = LokalRadius.Lg)
                        .clickable { onViewAlbum(albumName) }
                        .padding(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    TrackArtwork(artworkUri = list.firstOrNull()?.artworkUri, size = 48.dp, cornerRadius = LokalRadius.Sm, seed = albumName)
                    Column(modifier = Modifier.weight(1f)) {
                        Text(albumName, style = MaterialTheme.typography.titleMedium, color = palette.textPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text("${list.first().artist} · ${list.size} tracks", fontSize = LokalType.Small, color = palette.textSecondary, maxLines = 1)
                    }
                    Icon(Icons.Default.ChevronRight, null, tint = palette.textMuted)
                }
            }
        }

        // Artists Section
        if ((scope == SearchScopeTab.ALL || scope == SearchScopeTab.ARTISTS) && matchedArtists.isNotEmpty()) {
            item {
                Text("Artists (${matchedArtists.size})", style = MaterialTheme.typography.titleLarge, color = palette.textPrimary)
            }
            items(matchedArtists, key = { "art_${it.key}" }) { (artistName, list) ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .lokalSurface(cornerRadius = LokalRadius.Lg)
                        .clickable { controller.playQueue(list, 0, source = artistName) }
                        .padding(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    TrackArtwork(artworkUri = list.firstOrNull()?.artworkUri, size = 44.dp, cornerRadius = 50.dp, seed = artistName)
                    Column(modifier = Modifier.weight(1f)) {
                        Text(artistName, style = MaterialTheme.typography.titleMedium, color = palette.textPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text("${list.size} local tracks", fontSize = LokalType.Small, color = palette.textSecondary)
                    }
                    Icon(Icons.Default.PlayArrow, "Play", tint = palette.accent)
                }
            }
        }
    }
}
