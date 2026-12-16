package com.lokal.music.nativeapp.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lokal.music.nativeapp.audio.LokalUiState
import com.lokal.music.nativeapp.audio.PlayerController
import com.lokal.music.nativeapp.core.LokalCoreBridge
import com.lokal.music.nativeapp.model.AccentTheme
import com.lokal.music.nativeapp.ui.theme.LocalLokalPalette
import com.lokal.music.nativeapp.ui.theme.obsidianGlassCard

@Composable
fun SettingsScreen(
    state: LokalUiState,
    controller: PlayerController
) {
    val palette = LocalLokalPalette.current
    val recap = state.recap
    val maxHour = (recap.hourlyClock.maxOrNull() ?: 1).coerceAtLeast(1)

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(palette.obsidianBg),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 156.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        item {
            Text("Settings & Recap", style = MaterialTheme.typography.headlineLarge, color = palette.textPrimary)
        }

        // Listening Recap Card (computed in Rust SQLite)
        item {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .obsidianGlassCard(cornerRadius = 22.dp, highlightAccent = true)
                    .padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text("LISTENING RECAP", style = MaterialTheme.typography.labelMedium, color = palette.accent)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    RecapMetric(label = "Plays", value = "${recap.totalPlays}")
                    RecapMetric(label = "Minutes", value = "%.1f".format(recap.totalListeningMinutes))
                    RecapMetric(label = "Artists", value = "${recap.uniqueArtists}")
                    RecapMetric(label = "Tracks", value = "${recap.uniqueTracks}")
                }

                // 24-Hour Listening Clock
                Text("24-Hour Listening Clock", style = MaterialTheme.typography.bodyMedium, color = palette.textSecondary)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(54.dp),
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

                if (recap.topArtists.isNotEmpty()) {
                    Text("Top Artists", style = MaterialTheme.typography.titleMedium, color = palette.textPrimary)
                    recap.topArtists.take(3).forEachIndexed { idx, a ->
                        Text(
                            "${idx + 1}. ${a.artist} — ${a.playCount} plays (${"%.1f".format(a.listeningMinutes)} min)",
                            style = MaterialTheme.typography.bodyMedium,
                            color = palette.textSecondary
                        )
                    }
                }
            }
        }

        // Accent Theme Switcher
        item {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .obsidianGlassCard(cornerRadius = 20.dp)
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text("Obsidian Accent Theme", style = MaterialTheme.typography.titleMedium, color = palette.textPrimary)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    AccentTheme.entries.forEach { theme ->
                        val selected = state.accentTheme == theme
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            modifier = Modifier
                                .clip(RoundedCornerShape(12.dp))
                                .clickable { controller.setAccentTheme(theme) }
                                .padding(6.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(34.dp)
                                    .clip(CircleShape)
                                    .background(Color(theme.hex))
                                    .border(
                                        width = if (selected) 3.dp else 1.dp,
                                        color = if (selected) Color.White else Color.White.copy(alpha = 0.25f),
                                        shape = CircleShape
                                    )
                            )
                            Spacer(Modifier.height(4.dp))
                            Text(
                                theme.label.split(" ").last(),
                                fontSize = 10.sp,
                                color = if (selected) palette.accent else palette.textSecondary
                            )
                        }
                    }
                }
            }
        }

        // Playback Speed & Sleep Timer
        item {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .obsidianGlassCard(cornerRadius = 20.dp)
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text("Playback Speed (${"%.2fx".format(state.playbackSpeed)})", style = MaterialTheme.typography.titleMedium, color = palette.textPrimary)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(0.75f, 1.0f, 1.25f, 1.5f, 2.0f).forEach { spd ->
                        FilterChip(
                            selected = kotlin.math.abs(state.playbackSpeed - spd) < 0.01f,
                            onClick = { controller.setPlaybackSpeed(spd) },
                            label = { Text("${spd}x") }
                        )
                    }
                }

                HorizontalDivider(color = Color.White.copy(alpha = 0.08f))

                val timerLabel = state.sleepTimerRemainingSec?.let { "${it / 60}m ${it % 60}s remaining" } ?: "Off"
                Text("Sleep Timer ($timerLabel)", style = MaterialTheme.typography.titleMedium, color = palette.textPrimary)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(null to "Off", 15 to "15m", 30 to "30m", 60 to "60m").forEach { (mins, label) ->
                        FilterChip(
                            selected = (mins == null && state.sleepTimerRemainingSec == null),
                            onClick = { controller.setSleepTimerMinutes(mins) },
                            label = { Text(label) }
                        )
                    }
                }
            }
        }

        // Opt-In Online Lyrics & Honest Audio Policy
        item {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .obsidianGlassCard(cornerRadius = 20.dp)
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Opt-In Online Lyrics Auto-Fetch", style = MaterialTheme.typography.titleMedium, color = palette.textPrimary)
                        Text(
                            "Query BetterLyrics TTML / LyricsPlus / LRCLIB when not in SQLite cache",
                            style = MaterialTheme.typography.bodyMedium,
                            color = palette.textSecondary
                        )
                    }
                    Switch(
                        checked = state.lyricsAutoFetch,
                        onCheckedChange = { controller.setLyricsAutoFetch(it) }
                    )
                }

                HorizontalDivider(color = Color.White.copy(alpha = 0.08f))

                Text("Honest Audio Signal Path Policy", style = MaterialTheme.typography.titleMedium, color = palette.warning)
                Text(
                    "Lokal Native Android uses Media3 ExoPlayer routed through the Android OS audio mixer (AudioFlinger). OS-mixed and EQ/speed-processed playback is honestly labeled Non-Bit-Perfect. USB UAC2 exclusive DAC transport is never mocked.",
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
                    .obsidianGlassCard(cornerRadius = 20.dp)
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text("Lokal Native 1.0.0", style = MaterialTheme.typography.titleLarge, color = palette.accent)
                Text(
                    "Rust Core ${if (LokalCoreBridge.isNativeLoaded) LokalCoreBridge.nativeVersion() else "unavailable"} • Jetpack Compose + Media3 • 16 KB Page Aligned",
                    style = MaterialTheme.typography.bodyMedium,
                    color = palette.textSecondary
                )
                Text("License: GPL-3.0 • Side-by-side ID: com.lokal.music.native", style = MaterialTheme.typography.bodyMedium, color = palette.textSecondary)
            }
        }
    }
}

@Composable
private fun RecapMetric(label: String, value: String) {
    val palette = LocalLokalPalette.current
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(value, style = MaterialTheme.typography.titleLarge, color = palette.textPrimary, fontWeight = FontWeight.Bold)
        Text(label, style = MaterialTheme.typography.bodyMedium, color = palette.textSecondary)
    }
}
