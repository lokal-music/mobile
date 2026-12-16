package com.lokal.music.nativeapp.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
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
import com.lokal.music.nativeapp.core.LokalCoreBridge
import com.lokal.music.nativeapp.model.AccentTheme
import com.lokal.music.nativeapp.ui.theme.LocalLokalPalette
import com.lokal.music.nativeapp.ui.theme.TabularNumStyle
import com.lokal.music.nativeapp.ui.theme.obsidianCard
import kotlin.math.abs

@Composable
fun SettingsScreen(
    state: LokalUiState,
    controller: PlayerController
) {
    val palette = LocalLokalPalette.current
    val recap = state.recap
    val maxHour = (recap.hourlyClock.maxOrNull() ?: 1).coerceAtLeast(1)
    val maxArtistPlays = (recap.topArtists.maxOfOrNull { it.playCount } ?: 1L).coerceAtLeast(1L)

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(palette.obsidianBg),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 180.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        item {
            Column {
                Text("Recap & Settings", style = MaterialTheme.typography.headlineLarge, color = palette.textPrimary)
                Text("Local SQLite Analytics · Visual Theme · Audio", style = MaterialTheme.typography.bodyMedium, color = palette.textSecondary)
            }
        }

        // Visual Listening Recap Card (Total Plays, Minutes, Unique Artists, Ranked Top Artist Bars & 24h Clock)
        item {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .obsidianCard(cornerRadius = 24.dp, highlightAccent = true)
                    .background(
                        Brush.radialGradient(
                            colors = listOf(palette.accent.copy(alpha = 0.14f), Color.Transparent),
                            radius = 700f
                        )
                    )
                    .padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("LISTENING RECAP", fontSize = 10.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = 1.2.sp, color = palette.accent)
                    Text("RUST SQLITE", fontSize = 10.sp, fontWeight = FontWeight.Bold, color = palette.textMuted)
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    RecapMetric(label = "Plays", value = "${recap.totalPlays}")
                    RecapMetric(label = "Minutes", value = "%.1f".format(recap.totalListeningMinutes))
                    RecapMetric(label = "Artists", value = "${recap.uniqueArtists}")
                    RecapMetric(label = "Tracks", value = "${recap.uniqueTracks}")
                }

                // Top Artists Ranked Progress Bars
                if (recap.topArtists.isNotEmpty()) {
                    HorizontalDivider(color = Color.White.copy(alpha = 0.07f))
                    Text("Top Artists", style = MaterialTheme.typography.titleMedium, color = palette.textPrimary)
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        recap.topArtists.take(4).forEachIndexed { idx, a ->
                            val ratio = (a.playCount.toFloat() / maxArtistPlays.toFloat()).coerceIn(0.12f, 1f)
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text(
                                        "${idx + 1}. ${a.artist}",
                                        color = palette.textPrimary,
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f)
                                    )
                                    Text(
                                        "${a.playCount} plays · ${"%.0f".format(a.listeningMinutes)}m",
                                        style = TabularNumStyle,
                                        color = palette.textSecondary
                                    )
                                }
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(6.dp)
                                        .clip(CircleShape)
                                        .background(Color.White.copy(alpha = 0.07f))
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth(ratio)
                                            .fillMaxHeight()
                                            .clip(CircleShape)
                                            .background(if (idx == 0) palette.accent else palette.secondaryAccent.copy(alpha = 0.78f))
                                    )
                                }
                            }
                        }
                    }
                }

                // 24-Hour Listening Clock Mini Bar Chart
                HorizontalDivider(color = Color.White.copy(alpha = 0.07f))
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("24-Hour Listening Clock", style = MaterialTheme.typography.titleMedium, color = palette.textPrimary)
                        Text("0h – 23h", fontSize = 11.sp, color = palette.textMuted)
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(56.dp),
                        horizontalArrangement = Arrangement.spacedBy(3.dp),
                        verticalAlignment = Alignment.Bottom
                    ) {
                        recap.hourlyClock.forEach { count ->
                            val frac = (count.toFloat() / maxHour.toFloat()).coerceIn(0.08f, 1f)
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxHeight(frac)
                                    .clip(RoundedCornerShape(topStart = 4.dp, topEnd = 4.dp))
                                    .background(if (count > 0) palette.accent else Color.White.copy(alpha = 0.08f))
                            )
                        }
                    }
                }
            }
        }

        // Visual Theme & Accent Swatch Picker
        item {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .obsidianCard(cornerRadius = 20.dp)
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text("Accent Theme", style = MaterialTheme.typography.titleMedium, color = palette.textPrimary)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    AccentTheme.entries.forEach { theme ->
                        val selected = state.accentTheme == theme
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(14.dp))
                                .background(if (selected) Color.White.copy(alpha = 0.06f) else Color.Transparent)
                                .clickable { controller.setAccentTheme(theme) }
                                .padding(vertical = 8.dp, horizontal = 4.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(34.dp)
                                    .clip(CircleShape)
                                    .background(Color(theme.hex))
                                    .border(
                                        width = if (selected) 3.dp else 1.dp,
                                        color = if (selected) Color.White else Color.White.copy(alpha = 0.22f),
                                        shape = CircleShape
                                    )
                            )
                            Spacer(Modifier.height(5.dp))
                            Text(
                                theme.label.split(" ").last(),
                                fontSize = 10.sp,
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                color = if (selected) palette.accent else palette.textSecondary,
                                maxLines = 1
                            )
                        }
                    }
                }
            }
        }

        // Smart Shuffle Engine & Cooldown Reset
        item {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .obsidianCard(cornerRadius = 20.dp)
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(Icons.Default.Shuffle, contentDescription = null, tint = palette.accent, modifier = Modifier.size(18.dp))
                    Text("Smart Continuous Shuffle", style = MaterialTheme.typography.titleMedium, color = palette.textPrimary)
                }
                Text(
                    "Adaptive exponential-race weighting scales cooldown to your library size (up to 60 songs) with O(N) artist de-clumping and instant skip cooldown.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = palette.textSecondary
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = state.shuffleStatusMessage ?: if (state.shuffleEnabled) "Status: Active" else "Status: Ready",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = palette.secondaryAccent
                    )
                    OutlinedButton(
                        onClick = { controller.resetShuffleCooldown() },
                        shape = RoundedCornerShape(50),
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp)
                    ) {
                        Icon(Icons.Default.Refresh, contentDescription = null, tint = palette.accent, modifier = Modifier.size(15.dp))
                        Spacer(Modifier.width(5.dp))
                        Text("Reset Shuffle Cooldown", color = palette.textPrimary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }

        // Playback Speed & Sleep Timer
        item {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .obsidianCard(cornerRadius = 20.dp)
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text("Playback Speed (${"%.2fx".format(state.playbackSpeed)})", style = MaterialTheme.typography.titleMedium, color = palette.textPrimary)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                    listOf(0.5f, 0.75f, 1.0f, 1.25f, 1.5f, 2.0f).forEach { spd ->
                        val selected = abs(state.playbackSpeed - spd) < 0.01f
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(12.dp))
                                .background(if (selected) palette.accent else palette.surfaceElevated)
                                .clickable { controller.setPlaybackSpeed(spd) }
                                .padding(vertical = 8.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                "${"%.2g".format(spd)}×",
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                color = if (selected) Color(0xFF0A0A0F) else palette.textSecondary
                            )
                        }
                    }
                }

                HorizontalDivider(color = Color.White.copy(alpha = 0.07f))

                val timerLabel = state.sleepTimerRemainingSec?.let { "${it / 60}m ${it % 60}s remaining" } ?: "Off"
                Text("Sleep Timer ($timerLabel)", style = MaterialTheme.typography.titleMedium, color = palette.textPrimary)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    listOf(null to "Off", 15 to "15m", 30 to "30m", 60 to "60m").forEach { (mins, label) ->
                        val selected = (mins == null && state.sleepTimerRemainingSec == null)
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(12.dp))
                                .background(if (selected) palette.accent else palette.surfaceElevated)
                                .clickable { controller.setSleepTimerMinutes(mins) }
                                .padding(vertical = 8.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                label,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                color = if (selected) Color(0xFF0A0A0F) else palette.textSecondary
                            )
                        }
                    }
                }
            }
        }

        // Opt-In Online Lyrics, Lokal Link Auto-Discovery & Honest Signal Path Policy
        item {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .obsidianCard(cornerRadius = 20.dp)
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
                        Text("Auto-Fetch Synced Lyrics", style = MaterialTheme.typography.titleMedium, color = palette.textPrimary)
                        Text(
                            "Opt-in lookup via BetterLyrics TTML / LyricsPlus / LRCLIB (cached in SQLite)",
                            style = MaterialTheme.typography.bodyMedium,
                            color = palette.textSecondary
                        )
                    }
                    Switch(checked = state.lyricsAutoFetch, onCheckedChange = { controller.setLyricsAutoFetch(it) })
                }

                HorizontalDivider(color = Color.White.copy(alpha = 0.07f))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
                        Text("Lokal Link LAN Auto-Discovery", style = MaterialTheme.typography.titleMedium, color = palette.textPrimary)
                        Text(
                            "Listen for Lokal Desktop UDP beacons on port 47832 at startup",
                            style = MaterialTheme.typography.bodyMedium,
                            color = palette.textSecondary
                        )
                    }
                    Switch(checked = state.linkAutoDiscovery, onCheckedChange = { controller.setLinkAutoDiscovery(it) })
                }

                HorizontalDivider(color = Color.White.copy(alpha = 0.07f))

                Text("Honest Signal Path Policy", style = MaterialTheme.typography.titleMedium, color = palette.warning)
                Text(
                    "Lokal Native Android plays through Media3 ExoPlayer routed via the Android OS audio mixer (AudioFlinger). OS-mixed and EQ/speed-processed playback is always honestly labeled Non-Bit-Perfect. USB UAC2 exclusive DAC transport is never mocked.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = palette.textSecondary
                )
            }
        }

        // About
        item {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .obsidianCard(cornerRadius = 20.dp)
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text("Lokal Native 1.1.0", style = MaterialTheme.typography.titleLarge, color = palette.accent)
                Text(
                    "Rust Core ${if (LokalCoreBridge.isNativeLoaded) LokalCoreBridge.nativeVersion() else "unavailable"} · Jetpack Compose + Media3 · 16 KB Page Aligned",
                    style = MaterialTheme.typography.bodyMedium,
                    color = palette.textSecondary
                )
                Text("License: GPL-3.0 · Side-by-side ID: com.lokal.music.native", style = MaterialTheme.typography.bodyMedium, color = palette.textSecondary)
            }
        }
    }
}

@Composable
private fun RecapMetric(label: String, value: String) {
    val palette = LocalLokalPalette.current
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(value, style = MaterialTheme.typography.titleLarge, color = palette.textPrimary, fontWeight = FontWeight.Bold)
        Text(label, fontSize = 11.sp, color = palette.textSecondary)
    }
}
