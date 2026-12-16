package com.lokal.music.nativeapp.ui.screens

import android.os.SystemClock
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.lokal.music.nativeapp.audio.LokalUiState
import com.lokal.music.nativeapp.audio.PlayerController
import com.lokal.music.nativeapp.audio.formatTimeMs
import com.lokal.music.nativeapp.ui.components.TrackArtwork
import com.lokal.music.nativeapp.ui.theme.LocalLokalPalette
import com.lokal.music.nativeapp.ui.theme.obsidianGlassCard
import org.json.JSONObject

@Composable
fun LinkDevicesScreen(
    state: LokalUiState,
    controller: PlayerController
) {
    val palette = LocalLokalPalette.current
    var manualHost by remember { mutableStateOf("") }
    var desktopSearch by remember { mutableStateOf("") }
    var remoteSection by remember { mutableIntStateOf(0) } // 0 = Remote, 1 = Desktop Queue, 2 = Desktop Library

    // 60fps smooth position interpolation when Desktop is playing
    var interpolatedPosMs by remember { mutableLongStateOf(state.remoteState.positionMs) }
    LaunchedEffect(
        state.remoteState.connected,
        state.remoteState.playing,
        state.remoteState.positionMs,
        state.remoteState.syncedAtElapsedMs,
        state.remoteState.durationMs
    ) {
        val rs = state.remoteState
        if (!rs.connected || !rs.playing) {
            interpolatedPosMs = rs.positionMs
            return@LaunchedEffect
        }
        while (true) {
            withFrameMillis {
                val elapsed = (SystemClock.elapsedRealtime() - rs.syncedAtElapsedMs).coerceAtLeast(0L)
                val next = (rs.positionMs + (elapsed * rs.speed).toLong())
                    .coerceIn(0L, rs.durationMs.coerceAtLeast(rs.positionMs))
                interpolatedPosMs = next
            }
        }
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(palette.obsidianBg),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 156.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text("Devices & Handoff", style = MaterialTheme.typography.headlineLarge, color = palette.textPrimary)
                    Text("Lokal Link v2 • Opt-in LAN Discovery & Remote", style = MaterialTheme.typography.bodyMedium, color = palette.textSecondary)
                }
                FilledTonalButton(
                    onClick = {
                        if (state.linkDiscoveryRunning) controller.stopLinkDiscovery()
                        else controller.startLinkDiscovery()
                    },
                    colors = ButtonDefaults.filledTonalButtonColors(
                        containerColor = if (state.linkDiscoveryRunning) palette.success.copy(alpha = 0.2f) else palette.accent.copy(alpha = 0.16f),
                        contentColor = if (state.linkDiscoveryRunning) palette.success else palette.accent
                    ),
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Icon(Icons.Default.WifiTethering, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(if (state.linkDiscoveryRunning) "Listening" else "Discover")
                }
            }
        }

        state.linkStatusMessage?.let { msg ->
            item {
                Text(msg, style = MaterialTheme.typography.bodyMedium, color = palette.secondaryAccent)
            }
        }

        // Connected Desktop Remote & 1-Tap Morneye Handoff
        if (state.remoteState.connected) {
            val rs = state.remoteState
            item {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .obsidianGlassCard(cornerRadius = 24.dp, highlightAccent = true)
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Box(Modifier.size(10.dp).clip(CircleShape).background(palette.success))
                            Column {
                                Text(rs.deviceName, style = MaterialTheme.typography.titleMedium, color = palette.textPrimary)
                                Text(rs.baseUrl, style = MaterialTheme.typography.bodyMedium, color = palette.textSecondary)
                            }
                        }
                        TextButton(onClick = { controller.disconnectDesktop() }) {
                            Text("Disconnect", color = palette.danger)
                        }
                    }

                    // 1-Tap Seamless Handoff Action Bar
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Button(
                            onClick = { controller.handoffPullToPhone() },
                            enabled = !state.isHandoffBusy,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = palette.accent,
                                contentColor = Color(0xFF0D0D12)
                            ),
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Default.Smartphone, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Play on This Phone", fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        OutlinedButton(
                            onClick = { controller.handoffPushToDesktop() },
                            enabled = !state.isHandoffBusy && state.currentTrack != null,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Default.DesktopMac, contentDescription = null, tint = palette.secondaryAccent, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Send to Desktop", color = palette.textPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }

                    // Active Desktop Track + 60fps Scrubber
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        TrackArtwork(rs.artworkUrl, size = 60.dp, cornerRadius = 14.dp)
                        Spacer(Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = rs.title.ifBlank { "Idle on Desktop" },
                                style = MaterialTheme.typography.titleMedium,
                                color = palette.textPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = rs.artist.ifBlank { rs.album },
                                style = MaterialTheme.typography.bodyMedium,
                                color = palette.textSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        IconButton(onClick = { controller.sendDesktopCommand("toggle_like") }) {
                            Icon(
                                if (rs.liked) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
                                contentDescription = "Like on Desktop",
                                tint = if (rs.liked) palette.accent else palette.textSecondary
                            )
                        }
                    }

                    val dur = rs.durationMs.coerceAtLeast(1L)
                    Slider(
                        value = (interpolatedPosMs.toFloat() / dur.toFloat()).coerceIn(0f, 1f),
                        onValueChange = { frac ->
                            val targetMs = (frac * dur).toLong()
                            interpolatedPosMs = targetMs
                            controller.sendDesktopCommand("seek", JSONObject().put("position_ms", targetMs))
                        },
                        colors = SliderDefaults.colors(thumbColor = palette.accent, activeTrackColor = palette.accent)
                    )
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(formatTimeMs(interpolatedPosMs), style = MaterialTheme.typography.bodyMedium, color = palette.textSecondary)
                        Text(formatTimeMs(rs.durationMs), style = MaterialTheme.typography.bodyMedium, color = palette.textSecondary)
                    }

                    // Transport Controls
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceEvenly,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(onClick = { controller.sendDesktopCommand("toggle_shuffle") }) {
                            Icon(Icons.Default.Shuffle, contentDescription = "Shuffle", tint = if (rs.shuffle) palette.accent else palette.textSecondary)
                        }
                        IconButton(onClick = { controller.sendDesktopCommand("previous") }) {
                            Icon(Icons.Default.SkipPrevious, contentDescription = "Previous", tint = palette.textPrimary, modifier = Modifier.size(30.dp))
                        }
                        Box(
                            modifier = Modifier
                                .size(54.dp)
                                .clip(CircleShape)
                                .background(palette.accent)
                                .clickable { controller.sendDesktopCommand("toggle") },
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                if (rs.playing) Icons.Default.Pause else Icons.Default.PlayArrow,
                                contentDescription = "Toggle Desktop Play",
                                tint = Color(0xFF0D0D12),
                                modifier = Modifier.size(30.dp)
                            )
                        }
                        IconButton(onClick = { controller.sendDesktopCommand("next") }) {
                            Icon(Icons.Default.SkipNext, contentDescription = "Next", tint = palette.textPrimary, modifier = Modifier.size(30.dp))
                        }
                        IconButton(onClick = { controller.sendDesktopCommand("cycle_repeat") }) {
                            Icon(Icons.Default.Repeat, contentDescription = "Repeat", tint = if (rs.repeatMode != "off") palette.accent else palette.textSecondary)
                        }
                    }

                    // Volume Slider
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.AutoMirrored.Filled.VolumeUp, contentDescription = null, tint = palette.textSecondary, modifier = Modifier.size(20.dp))
                        Slider(
                            value = rs.volume.coerceIn(0f, 1f),
                            onValueChange = { v -> controller.sendDesktopCommand("volume", JSONObject().put("volume", v.toDouble())) },
                            modifier = Modifier.weight(1f)
                        )
                        Text("${(rs.volume * 100).toInt()}%", style = MaterialTheme.typography.labelMedium, color = palette.textSecondary)
                    }

                    // Remote Queue / Remote Library Toggle
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(selected = remoteSection == 0, onClick = { remoteSection = 0 }, label = { Text("Remote") })
                        FilterChip(selected = remoteSection == 1, onClick = { remoteSection = 1 }, label = { Text("Desktop Queue (${state.remoteQueue.size})") })
                        FilterChip(selected = remoteSection == 2, onClick = { remoteSection = 2 }, label = { Text("Desktop Library") })
                    }
                }
            }

            if (remoteSection == 1) {
                itemsIndexed(state.remoteQueue) { idx, item ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .obsidianGlassCard(cornerRadius = 14.dp, highlightAccent = item.isCurrent)
                            .clickable { controller.sendDesktopCommand("queue_jump", JSONObject().put("index", idx)) }
                            .padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(item.title, color = if (item.isCurrent) palette.accent else palette.textPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(item.artist, color = palette.textSecondary, style = MaterialTheme.typography.bodyMedium, maxLines = 1)
                        }
                        IconButton(onClick = { controller.sendDesktopCommand("queue_remove", JSONObject().put("index", idx)) }) {
                            Icon(Icons.Default.Close, contentDescription = "Remove", tint = palette.textSecondary, modifier = Modifier.size(18.dp))
                        }
                    }
                }
            } else if (remoteSection == 2) {
                item {
                    OutlinedTextField(
                        value = desktopSearch,
                        onValueChange = {
                            desktopSearch = it
                            controller.searchDesktopLibrary(it)
                        },
                        modifier = Modifier.fillMaxWidth(),
                        placeholder = { Text("Search Desktop library…") },
                        singleLine = true,
                        shape = RoundedCornerShape(14.dp)
                    )
                }
                itemsIndexed(state.remoteLibraryResults) { _, item ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .obsidianGlassCard(cornerRadius = 14.dp)
                            .clickable { controller.sendDesktopCommand("play_track_id", JSONObject().put("track_id", item.id)) }
                            .padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(item.title, color = palette.textPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text("${item.artist} • ${item.album}", color = palette.textSecondary, style = MaterialTheme.typography.bodyMedium, maxLines = 1)
                        }
                        Icon(Icons.Default.PlayArrow, contentDescription = "Play on Desktop", tint = palette.accent)
                    }
                }
            }
        }

        // Discovered LAN Devices
        item {
            Text("Discovered on LAN (UDP 47832)", style = MaterialTheme.typography.titleMedium, color = palette.textPrimary)
        }
        if (state.discoveredDevices.isEmpty()) {
            item {
                Text(
                    "Tap Discover to listen for Lokal Desktop 1.1.0 beacons on your Wi-Fi network, or connect manually below.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = palette.textSecondary
                )
            }
        } else {
            itemsIndexed(state.discoveredDevices) { _, dev ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .obsidianGlassCard(cornerRadius = 18.dp)
                        .clickable { controller.connectDesktop(dev.baseUrl) }
                        .padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Default.Computer, contentDescription = null, tint = palette.accent, modifier = Modifier.size(30.dp))
                    Spacer(Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(dev.name, style = MaterialTheme.typography.titleMedium, color = palette.textPrimary)
                        Text(
                            "${dev.host}:${dev.port} • ${dev.title ?: "Ready"}${if (dev.pinRequired) " • PIN" else ""}",
                            style = MaterialTheme.typography.bodyMedium,
                            color = palette.textSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Text("CONNECT", style = MaterialTheme.typography.labelMedium, color = palette.accent)
                }
            }
        }

        // Manual IP / Host + Optional 6-Digit PIN
        item {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .obsidianGlassCard(cornerRadius = 20.dp)
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text("Manual Desktop Connection", style = MaterialTheme.typography.titleMedium, color = palette.textPrimary)
                OutlinedTextField(
                    value = manualHost,
                    onValueChange = { manualHost = it },
                    modifier = Modifier.fillMaxWidth(),
                    placeholder = { Text("192.168.1.42 or 192.168.1.42:47831") },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp)
                )
                OutlinedTextField(
                    value = state.remotePin,
                    onValueChange = { controller.setRemotePin(it) },
                    modifier = Modifier.fillMaxWidth(),
                    placeholder = { Text("Optional 6-digit PIN") },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp)
                )
                Button(
                    onClick = { controller.connectDesktop(manualHost, state.remotePin) },
                    colors = ButtonDefaults.buttonColors(containerColor = palette.accent, contentColor = Color(0xFF0D0D12)),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Connect to Desktop", fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}
