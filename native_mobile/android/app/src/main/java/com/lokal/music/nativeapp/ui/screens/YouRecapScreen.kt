package com.lokal.music.nativeapp.ui.screens

import com.lokal.music.nativeapp.ui.theme.LokalType
import com.lokal.music.nativeapp.ui.theme.LokalRadius
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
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
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.lokal.music.nativeapp.audio.LokalUiState
import com.lokal.music.nativeapp.audio.PlayerController
import com.lokal.music.nativeapp.model.MilestoneRecord
import com.lokal.music.nativeapp.ui.components.TrackArtwork
import com.lokal.music.nativeapp.ui.theme.CalSansFontFamily
import com.lokal.music.nativeapp.ui.theme.DMMonoFontFamily
import com.lokal.music.nativeapp.ui.theme.LocalLokalPalette
import com.lokal.music.nativeapp.ui.theme.lokalSurface

private enum class YouSubTab(val label: String) {
    RECAP("Listening Recap"),
    MILESTONES("Milestones"),
    DESKTOP_LINK("Lokal Link v2")
}

private enum class RecapPeriodTab(val label: String) {
    WEEKLY("Weekly"),
    MONTHLY("Monthly"),
    YEARLY("Yearly")
}

@Composable
fun YouRecapScreen(
    state: LokalUiState,
    controller: PlayerController,
    onOpenSettings: () -> Unit
) {
    val palette = LocalLokalPalette.current
    var subTab by remember { mutableStateOf(YouSubTab.RECAP) }
    var period by remember { mutableStateOf(RecapPeriodTab.MONTHLY) }
    var editingName by remember { mutableStateOf(false) }
    var draftName by remember(state.profileName) { mutableStateOf(state.profileName) }
    var storyOpen by remember { mutableStateOf(false) }
    var storySlide by remember { mutableIntStateOf(0) }

    val recap = state.recap
    val maxHour = (recap.hourlyClock.maxOrNull() ?: 1).coerceAtLeast(1)
    val losslessCount = remember(state.tracks) {
        state.tracks.count { it.qualityTier.contains("Lossless", ignoreCase = true) }
    }
    val personality = remember(recap, losslessCount, state.tracks.size) {
        when {
            losslessCount >= 20 -> "Lossless Archivist"
            recap.hourlyClock.slice(21..23).sum() > recap.hourlyClock.slice(6..11).sum() -> "Midnight Audiophile"
            recap.uniqueArtists >= 15 -> "Genre Explorer"
            else -> "Studio Listener"
        }
    }

    val milestones = remember(state.tracks, recap, losslessCount) {
        listOf(
            MilestoneRecord(
                id = "lossless",
                title = "Lossless Vault",
                detail = "Index 25 or more FLAC / ALAC / Hi-Res local tracks",
                unlocked = losslessCount >= 25,
                progressText = "$losslessCount / 25"
            ),
            MilestoneRecord(
                id = "plays",
                title = "Studio Rotation",
                detail = "Reach 50 recorded plays in local SQLite history",
                unlocked = recap.totalPlays >= 50,
                progressText = "${recap.totalPlays} / 50"
            ),
            MilestoneRecord(
                id = "artists",
                title = "Wide Soundstage",
                detail = "Listen to 10 distinct artists across your library",
                unlocked = recap.uniqueArtists >= 10,
                progressText = "${recap.uniqueArtists} / 10"
            ),
            MilestoneRecord(
                id = "curator",
                title = "Playlist Curator",
                detail = "Create at least 1 custom playlist stored locally",
                unlocked = state.playlists.isNotEmpty(),
                progressText = "${state.playlists.size} / 1"
            )
        )
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(palette.obsidianBg)
    ) {
        // Clean Unified Profile Header + Sub-Tab Strip (matching Home & Library top-right Settings rhythm)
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
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Box(
                        modifier = Modifier
                            .size(46.dp)
                            .clip(CircleShape)
                            .background(palette.accent.copy(alpha = 0.16f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = state.profileName.trim().take(1).uppercase().ifBlank { "L" },
                            fontFamily = CalSansFontFamily,
                            fontSize = LokalType.Heading,
                            color = palette.accent
                        )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        if (editingName) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                OutlinedTextField(
                                    value = draftName,
                                    onValueChange = { draftName = it },
                                    singleLine = true,
                                    modifier = Modifier.weight(1f).height(48.dp)
                                )
                                IconButton(onClick = {
                                    controller.setProfileName(draftName)
                                    editingName = false
                                }) {
                                    Icon(Icons.Default.Check, "Save", tint = palette.accent)
                                }
                            }
                        } else {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(
                                    text = state.profileName,
                                    style = MaterialTheme.typography.headlineMedium,
                                    fontSize = LokalType.Display,
                                    color = palette.textPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                IconButton(onClick = { editingName = true }, modifier = Modifier.size(26.dp)) {
                                    Icon(Icons.Default.Edit, "Edit name", tint = palette.textMuted, modifier = Modifier.size(14.dp))
                                }
                            }
                            Text(personality, fontSize = LokalType.Small, color = palette.textSecondary)
                        }
                    }
                }

                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .background(palette.accent)
                            .clickable {
                                storySlide = 0
                                storyOpen = true
                            }
                            .padding(horizontal = 12.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(Icons.Default.AutoAwesome, null, tint = palette.onAccent, modifier = Modifier.size(14.dp))
                        Text("Replay", fontSize = LokalType.Small, fontWeight = FontWeight.SemiBold, color = palette.onAccent)
                    }
                    IconButton(onClick = onOpenSettings, modifier = Modifier.size(38.dp)) {
                        Icon(Icons.Default.Settings, "Settings", tint = palette.textSecondary, modifier = Modifier.size(19.dp))
                    }
                }
            }

            Spacer(Modifier.height(14.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(22.dp)
            ) {
                YouSubTab.entries.forEach { tab ->
                    val active = subTab == tab
                    val label = if (tab == YouSubTab.DESKTOP_LINK && state.remoteState.connected) {
                        "Link (${state.remoteState.deviceName.take(10)})"
                    } else tab.label
                    Column(
                        modifier = Modifier.clickable { subTab = tab },
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(
                            text = label,
                            fontSize = LokalType.BodyLarge,
                            fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
                            color = if (active) palette.textPrimary else palette.textSecondary
                        )
                        Spacer(Modifier.height(10.dp))
                        Box(
                            modifier = Modifier
                                .width(if (active) 44.dp else 0.dp)
                                .height(2.dp)
                                .clip(CircleShape)
                                .background(if (active) palette.accent else Color.Transparent)
                        )
                    }
                }
            }
            HorizontalDivider(color = palette.border)
        }

        // Tab Body
        when (subTab) {
            YouSubTab.RECAP -> {
                LazyColumn(
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    contentPadding = PaddingValues(start = 18.dp, end = 18.dp, top = 16.dp, bottom = 175.dp),
                    verticalArrangement = Arrangement.spacedBy(20.dp)
                ) {
                    // Inline Unboxed KPI Strip + Period Switcher
                    item {
                        Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                KpiBlock("Minutes", "${recap.totalListeningMinutes.toInt()}")
                                KpiBlock("Plays", "${recap.totalPlays}")
                                KpiBlock("Artists", "${recap.uniqueArtists}")
                                KpiBlock("Tracks", "${recap.uniqueTracks}")
                            }

                            Row(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(50))
                                    .background(palette.surfaceElevated)
                                    .padding(3.dp),
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                RecapPeriodTab.entries.forEach { p ->
                                    val active = period == p
                                    Box(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(50))
                                            .background(if (active) palette.accent else Color.Transparent)
                                            .clickable { period = p }
                                            .padding(horizontal = 14.dp, vertical = 6.dp)
                                    ) {
                                        Text(
                                            p.label,
                                            fontSize = LokalType.Small,
                                            fontWeight = FontWeight.Medium,
                                            color = if (active) palette.onAccent else palette.textSecondary
                                        )
                                    }
                                }
                            }
                        }
                    }

                    // 24-Hour Rhythm Bar Chart
                    item {
                        HorizontalDivider(color = palette.border)
                        Spacer(Modifier.height(14.dp))
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Text("24-Hour Rhythm", style = MaterialTheme.typography.titleLarge, fontSize = LokalType.Title, color = palette.textPrimary)
                            Row(
                                modifier = Modifier.fillMaxWidth().height(92.dp),
                                horizontalArrangement = Arrangement.spacedBy(3.dp),
                                verticalAlignment = Alignment.Bottom
                            ) {
                                recap.hourlyClock.forEach { count ->
                                    val frac = (count.toFloat() / maxHour.toFloat()).coerceIn(0.08f, 1f)
                                    Box(
                                        modifier = Modifier
                                            .weight(1f)
                                            .fillMaxHeight(frac)
                                            .clip(RoundedCornerShape(topStart = 3.dp, topEnd = 3.dp))
                                            .background(if (count > 0) palette.accent else palette.border)
                                    )
                                }
                            }
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                listOf("00h", "06h", "12h", "18h", "23h").forEach { lbl ->
                                    Text(lbl, fontFamily = DMMonoFontFamily, fontSize = LokalType.Caption, color = palette.textMuted)
                                }
                            }
                        }
                    }

                    // Top Artists
                    if (recap.topArtists.isNotEmpty()) {
                        item {
                            HorizontalDivider(color = palette.border)
                            Spacer(Modifier.height(14.dp))
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text("Top Artists", style = MaterialTheme.typography.titleLarge, fontSize = LokalType.Title, color = palette.textPrimary)
                                recap.topArtists.take(5).forEachIndexed { idx, artist ->
                                    Row(
                                        modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                                            Text("0${idx + 1}", fontFamily = DMMonoFontFamily, fontSize = LokalType.Small, color = palette.textMuted, modifier = Modifier.width(26.dp))
                                            Text(artist.artist, fontSize = LokalType.BodyLarge, color = palette.textPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        }
                                        Text("${artist.playCount}×", fontFamily = DMMonoFontFamily, fontSize = LokalType.Small, color = palette.textSecondary)
                                    }
                                    HorizontalDivider(color = palette.border)
                                }
                            }
                        }
                    }

                    // Top Tracks
                    if (recap.topTracks.isNotEmpty()) {
                        item {
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text("Top Tracks", style = MaterialTheme.typography.titleLarge, fontSize = LokalType.Title, color = palette.textPrimary)
                                recap.topTracks.take(5).forEach { top ->
                                    val foundTrack = state.tracks.firstOrNull { it.id == top.trackId }
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clickable(enabled = foundTrack != null) {
                                                foundTrack?.let { controller.playQueue(listOf(it), 0, source = "Top Tracks") }
                                            }
                                            .padding(vertical = 8.dp),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.weight(1f)) {
                                            TrackArtwork(artworkUri = foundTrack?.artworkUri, size = 36.dp, cornerRadius = LokalRadius.Sm, seed = top.title)
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(top.title, fontSize = LokalType.BodyLarge, fontWeight = FontWeight.Medium, color = palette.textPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                                Text(top.artist, fontSize = LokalType.Small, color = palette.textSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                            }
                                        }
                                        Text("${top.playCount}×", fontFamily = DMMonoFontFamily, fontSize = LokalType.Small, color = palette.textSecondary)
                                    }
                                    HorizontalDivider(color = palette.border)
                                }
                            }
                        }
                    }
                }
            }

            YouSubTab.MILESTONES -> {
                LazyColumn(
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    contentPadding = PaddingValues(start = 18.dp, end = 18.dp, top = 16.dp, bottom = 175.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    milestones.forEach { m ->
                        item(key = m.id) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .lokalSurface(cornerRadius = LokalRadius.Lg, highlightAccent = m.unlocked)
                                    .padding(16.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.Top
                            ) {
                                Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                                        Icon(
                                            Icons.Default.EmojiEvents,
                                            null,
                                            tint = if (m.unlocked) palette.accent else palette.textMuted,
                                            modifier = Modifier.size(16.dp)
                                        )
                                        Text(m.title, style = MaterialTheme.typography.titleLarge, fontSize = LokalType.Title, color = palette.textPrimary)
                                    }
                                    Spacer(Modifier.height(4.dp))
                                    Text(m.detail, fontSize = LokalType.Body, color = palette.textSecondary)
                                }
                                Text(
                                    m.progressText,
                                    fontFamily = DMMonoFontFamily,
                                    fontSize = LokalType.Small,
                                    color = if (m.unlocked) palette.accent else palette.textMuted
                                )
                            }
                        }
                    }
                }
            }

            YouSubTab.DESKTOP_LINK -> {
                // Embeds the full real Lokal Link v2 LAN discovery, remote deck & 1-Tap Seamless Handoff!
                Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                    LinkDevicesScreen(state = state, controller = controller)
                }
            }
        }
    }

    // Tap-through Replay Story Modal
    if (storyOpen) {
        val slides = listOf(
            Triple("${period.label.uppercase()} REPLAY", "${recap.totalListeningMinutes.toInt()} minutes in lossless space.", "Across ${recap.totalPlays} plays, ${recap.uniqueArtists} artists, and ${recap.uniqueTracks} tracks."),
            Triple("LISTENING ARCHETYPE", personality, "100% private local SQLite analytics on your device."),
            Triple("TOP ARTIST", recap.topArtists.firstOrNull()?.artist ?: "Start listening", "${recap.topArtists.firstOrNull()?.playCount ?: 0} plays logged locally."),
            Triple("MOST PLAYED TRACK", recap.topTracks.firstOrNull()?.title ?: "Play your library", recap.topTracks.firstOrNull()?.artist ?: "Your top track will appear here.")
        )
        val cur = slides[storySlide.coerceIn(0, slides.lastIndex)]
        Dialog(
            onDismissRequest = { storyOpen = false },
            properties = DialogProperties(usePlatformDefaultWidth = false)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.85f))
                    .clickable { storyOpen = false }
                    .padding(24.dp),
                contentAlignment = Alignment.Center
            ) {
                Column(
                    modifier = Modifier
                        .widthIn(max = 380.dp)
                        .fillMaxWidth()
                        .height(540.dp)
                        .clip(RoundedCornerShape(LokalRadius.Sheet))
                        .background(Brush.linearGradient(listOf(Color(0xFF1B1824), Color(0xFF0E0E12), Color(0xFF08080A))))
                        .border(1.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(LokalRadius.Sheet))
                        .clickable {
                            if (storySlide < slides.lastIndex) storySlide += 1 else storyOpen = false
                        }
                        .padding(24.dp),
                    verticalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                        Row(horizontalArrangement = Arrangement.spacedBy(5.dp), modifier = Modifier.fillMaxWidth()) {
                            slides.indices.forEach { idx ->
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(3.dp)
                                        .clip(CircleShape)
                                        .background(if (idx <= storySlide) palette.accent else Color.White.copy(alpha = 0.20f))
                                )
                            }
                        }
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Text(cur.first, fontFamily = DMMonoFontFamily, fontSize = LokalType.Caption, color = Color.White.copy(alpha = 0.65f))
                            IconButton(onClick = { storyOpen = false }, modifier = Modifier.size(30.dp)) {
                                Icon(Icons.Default.Close, "Close", tint = Color.White, modifier = Modifier.size(16.dp))
                            }
                        }
                    }

                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text(cur.second, fontFamily = CalSansFontFamily, fontSize = LokalType.DisplayLarge, lineHeight = 34.sp, color = Color.White)
                        Text(cur.third, fontSize = LokalType.BodyLarge, color = Color.White.copy(alpha = 0.74f))
                    }

                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("Lokal Replay", fontSize = LokalType.Small, color = Color.White.copy(alpha = 0.55f))
                        Text(if (storySlide < slides.lastIndex) "Tap for next →" else "Done", fontSize = LokalType.Small, fontWeight = FontWeight.Medium, color = Color.White)
                    }
                }
            }
        }
    }
}

@Composable
private fun KpiBlock(label: String, value: String) {
    val palette = LocalLokalPalette.current
    Column {
        Text(value, fontFamily = CalSansFontFamily, fontSize = LokalType.DisplayLarge, color = palette.textPrimary)
        Text(label, fontSize = LokalType.Small, color = palette.textSecondary)
    }
}
