package com.lokal.music.nativeapp.ui.screens

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.lokal.music.nativeapp.audio.LokalUiState
import com.lokal.music.nativeapp.audio.PlayerController
import com.lokal.music.nativeapp.ui.theme.DMMonoFontFamily
import com.lokal.music.nativeapp.ui.theme.LocalLokalPalette
import com.lokal.music.nativeapp.ui.theme.LokalRadius
import com.lokal.music.nativeapp.ui.theme.LokalType
import com.lokal.music.nativeapp.ui.theme.lokalSurface

/**
 * Online Sources, HTTP Add-ons, Network Music Servers (Subsonic / Jellyfin / WebDAV),
 * and Internet Radio browser wired directly to the shared Rust core.
 */
@Composable
fun SourcesSection(state: LokalUiState, controller: PlayerController) {
    val palette = LocalLokalPalette.current
    val context = LocalContext.current
    val cfg = state.onlineSourceConfig

    var kouzuKeyDraft by remember { mutableStateOf("") }
    var kouzuUsageStatus by remember { mutableStateOf<String?>(null) }

    var addonUrlDraft by remember { mutableStateOf("") }
    var addonKeyDraft by remember { mutableStateOf("") }

    var srvProtocol by remember { mutableStateOf("subsonic") }
    var srvLabel by remember { mutableStateOf("") }
    var srvUrl by remember { mutableStateOf("") }
    var srvUser by remember { mutableStateOf("") }
    var srvPass by remember { mutableStateOf("") }

    var radioQuery by remember { mutableStateOf("") }
    var busyServerId by remember { mutableStateOf<String?>(null) }

    fun sourceLabel(id: String): String = when (id) {
        "kouzu" -> "Kouzu (Muzo Data)"
        "monochrome" -> "Monochrome (Lossless)"
        "soundcloud" -> "SoundCloud"
        "ytm" -> "YouTube Music Catalogue"
        else -> id
    }

    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        // --- Kouzu (Muzo Data) ---
        Column(
            modifier = Modifier.fillMaxWidth().lokalSurface(cornerRadius = LokalRadius.Lg).padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Kouzu (Muzo Data)", style = MaterialTheme.typography.titleMedium, color = palette.textPrimary)
                    Text(
                        if (cfg.kouzuHasKey) "API key saved · Bearer auth injected on stream" else "Requires a Kouzu API key to stream",
                        fontSize = LokalType.Small,
                        color = palette.textSecondary
                    )
                }
                Switch(
                    checked = cfg.kouzuEnabled,
                    enabled = cfg.kouzuHasKey,
                    onCheckedChange = { controller.updateOnlineSourceConfig(kouzuEnabled = it) }
                )
            }
            OutlinedTextField(
                value = kouzuKeyDraft,
                onValueChange = { kouzuKeyDraft = it },
                singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
                label = { Text(if (cfg.kouzuHasKey) "Replace API key (leave blank to clear)" else "Kouzu API key") },
                modifier = Modifier.fillMaxWidth()
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = {
                        controller.setKouzuKey(kouzuKeyDraft.trim()) { res ->
                            res.onSuccess { hasKey ->
                                kouzuKeyDraft = ""
                                kouzuUsageStatus = null
                                Toast.makeText(context, if (hasKey) "Kouzu key saved" else "Kouzu key cleared", Toast.LENGTH_SHORT).show()
                            }.onFailure { err ->
                                Toast.makeText(context, err.message ?: "Failed to save key", Toast.LENGTH_LONG).show()
                            }
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = palette.accent, contentColor = palette.onAccent)
                ) { Text(if (kouzuKeyDraft.isBlank() && cfg.kouzuHasKey) "Clear Key" else "Save Key") }
                if (cfg.kouzuHasKey) {
                    OutlinedButton(onClick = {
                        kouzuUsageStatus = "Checking usage…"
                        controller.checkKouzuUsage { res ->
                            kouzuUsageStatus = res.getOrElse { it.message ?: "Usage check failed" }
                        }
                    }) { Text("Check Usage") }
                }
            }
            kouzuUsageStatus?.let {
                Text(it, fontSize = LokalType.Small, color = palette.accent)
            }
        }

        // --- Built-in Streaming Sources ---
        Column(
            modifier = Modifier.fillMaxWidth().lokalSurface(cornerRadius = LokalRadius.Lg).padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text("Online Sources", style = MaterialTheme.typography.titleMedium, color = palette.textPrimary)
            SettingsToggleRow(
                title = "Monochrome (Lossless)",
                subtitle = "Free lossless catalogue · May return HTTP 401 when gated by Cloudflare Turnstile",
                checked = cfg.monochromeEnabled,
                onCheckedChange = { controller.updateOnlineSourceConfig(monochromeEnabled = it) }
            )
            HorizontalDivider(color = palette.border)
            SettingsToggleRow(
                title = "SoundCloud",
                subtitle = "Public SoundCloud search & transcoding stream resolution",
                checked = cfg.soundcloudEnabled,
                onCheckedChange = { controller.updateOnlineSourceConfig(soundcloudEnabled = it) }
            )
            HorizontalDivider(color = palette.border)
            SettingsToggleRow(
                title = "YouTube Music Catalogue",
                subtitle = "Guest InnerTube search for tracks and albums",
                checked = cfg.ytmCatalogueEnabled,
                onCheckedChange = { controller.updateOnlineSourceConfig(ytmCatalogueEnabled = it) }
            )
        }

        // --- Source Priority ---
        Column(
            modifier = Modifier.fillMaxWidth().lokalSurface(cornerRadius = LokalRadius.Lg).padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text("Source Priority", style = MaterialTheme.typography.titleMedium, color = palette.textPrimary)
            Text("Order in which online sources are searched and displayed.", fontSize = LokalType.Small, color = palette.textSecondary)
            cfg.sourcePriority.forEachIndexed { idx, srcId ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(LokalRadius.Md))
                        .background(palette.surfaceElevated)
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("${idx + 1}.", fontFamily = DMMonoFontFamily, fontSize = LokalType.Small, color = palette.accent, modifier = Modifier.width(24.dp))
                    Text(sourceLabel(srcId), fontSize = LokalType.Body, color = palette.textPrimary, modifier = Modifier.weight(1f))
                    IconButton(
                        enabled = idx > 0,
                        onClick = {
                            val next = cfg.sourcePriority.toMutableList()
                            val tmp = next[idx - 1]; next[idx - 1] = next[idx]; next[idx] = tmp
                            controller.updateOnlineSourceConfig(sourcePriority = next)
                        }
                    ) { Icon(Icons.Default.ArrowUpward, "Move up", modifier = Modifier.size(18.dp)) }
                    IconButton(
                        enabled = idx < cfg.sourcePriority.lastIndex,
                        onClick = {
                            val next = cfg.sourcePriority.toMutableList()
                            val tmp = next[idx + 1]; next[idx + 1] = next[idx]; next[idx] = tmp
                            controller.updateOnlineSourceConfig(sourcePriority = next)
                        }
                    ) { Icon(Icons.Default.ArrowDownward, "Move down", modifier = Modifier.size(18.dp)) }
                }
            }
        }

        // --- HTTP Music Add-ons ---
        Column(
            modifier = Modifier.fillMaxWidth().lokalSurface(cornerRadius = LokalRadius.Lg).padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text("HTTP Music Add-ons", style = MaterialTheme.typography.titleMedium, color = palette.textPrimary)
            Text("Add compatible HTTPS JSON endpoints with optional HMAC-SHA256 signing key.", fontSize = LokalType.Small, color = palette.textSecondary)
            OutlinedTextField(
                value = addonUrlDraft,
                onValueChange = { addonUrlDraft = it },
                singleLine = true,
                label = { Text("HTTPS add-on URL") },
                modifier = Modifier.fillMaxWidth()
            )
            OutlinedTextField(
                value = addonKeyDraft,
                onValueChange = { addonKeyDraft = it },
                singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
                label = { Text("Optional HMAC signing key") },
                modifier = Modifier.fillMaxWidth()
            )
            Button(
                enabled = addonUrlDraft.trim().startsWith("https://"),
                onClick = {
                    controller.addHttpAddon(addonUrlDraft.trim(), addonKeyDraft.trim()) { res ->
                        res.onSuccess { added ->
                            addonUrlDraft = ""
                            addonKeyDraft = ""
                            Toast.makeText(context, "Added ${added.label}", Toast.LENGTH_SHORT).show()
                        }.onFailure { err ->
                            Toast.makeText(context, err.message ?: "Failed to add HTTP add-on", Toast.LENGTH_LONG).show()
                        }
                    }
                },
                colors = ButtonDefaults.buttonColors(containerColor = palette.accent, contentColor = palette.onAccent)
            ) { Text("Verify & Add") }

            state.httpAddons.forEach { addon ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(LokalRadius.Md))
                        .background(palette.surfaceElevated)
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(addon.label, fontSize = LokalType.Body, fontWeight = FontWeight.SemiBold, color = palette.textPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(addon.endpoint, fontSize = LokalType.Caption, color = palette.textSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    Switch(checked = addon.enabled, onCheckedChange = { controller.toggleHttpAddon(addon.id, it) })
                    IconButton(onClick = { controller.deleteHttpAddon(addon.id) }) {
                        Icon(Icons.Default.DeleteOutline, "Remove", tint = palette.danger)
                    }
                }
            }
        }

        // --- Network Music Servers (Subsonic / Jellyfin / WebDAV) ---
        Column(
            modifier = Modifier.fillMaxWidth().lokalSurface(cornerRadius = LokalRadius.Lg).padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text("Network Music Servers", style = MaterialTheme.typography.titleMedium, color = palette.textPrimary)
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                listOf("subsonic" to "Subsonic / Navidrome", "jellyfin" to "Jellyfin", "webdav" to "WebDAV").forEach { (id, label) ->
                    FilterChip(
                        selected = srvProtocol == id,
                        onClick = { srvProtocol = id },
                        label = { Text(label, fontSize = LokalType.Caption) }
                    )
                }
            }
            OutlinedTextField(value = srvLabel, onValueChange = { srvLabel = it }, singleLine = true, label = { Text("Server label") }, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(value = srvUrl, onValueChange = { srvUrl = it }, singleLine = true, label = { Text("Base URL (https://…)") }, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(value = srvUser, onValueChange = { srvUser = it }, singleLine = true, label = { Text(if (srvProtocol == "jellyfin") "User ID (optional)" else "Username") }, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(
                value = srvPass,
                onValueChange = { srvPass = it },
                singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
                label = { Text(if (srvProtocol == "jellyfin") "API Key / Access Token" else "Password") },
                modifier = Modifier.fillMaxWidth()
            )
            Button(
                enabled = srvLabel.isNotBlank() && srvUrl.isNotBlank(),
                onClick = {
                    controller.saveNetworkServer(
                        label = srvLabel.trim(),
                        protocol = srvProtocol,
                        baseUrl = srvUrl.trim(),
                        username = srvUser.trim(),
                        password = srvPass
                    ) { res ->
                        res.onSuccess {
                            srvLabel = ""; srvUrl = ""; srvUser = ""; srvPass = ""
                            Toast.makeText(context, "Saved ${it.label}", Toast.LENGTH_SHORT).show()
                        }.onFailure { err ->
                            Toast.makeText(context, err.message ?: "Failed to save server", Toast.LENGTH_LONG).show()
                        }
                    }
                },
                colors = ButtonDefaults.buttonColors(containerColor = palette.accent, contentColor = palette.onAccent)
            ) { Text("Save Server") }

            state.networkServers.forEach { server ->
                val isBusy = busyServerId == server.id
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(LokalRadius.Md))
                        .background(palette.surfaceElevated)
                        .padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(server.label, fontSize = LokalType.BodyLarge, fontWeight = FontWeight.SemiBold, color = palette.textPrimary, modifier = Modifier.weight(1f))
                        Text(
                            server.protocol.uppercase(),
                            fontFamily = DMMonoFontFamily,
                            fontSize = LokalType.Micro,
                            color = palette.accent
                        )
                    }
                    Text("${server.baseUrl} · ${server.trackCount} synced tracks", fontSize = LokalType.Caption, color = palette.textSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            enabled = !isBusy,
                            onClick = {
                                busyServerId = server.id
                                controller.testNetworkServer(server.id) { res ->
                                    busyServerId = null
                                    res.onSuccess { ok ->
                                        Toast.makeText(context, if (ok) "${server.label}: connection OK" else "${server.label}: check failed", Toast.LENGTH_SHORT).show()
                                    }.onFailure { err ->
                                        Toast.makeText(context, err.message ?: "Test failed", Toast.LENGTH_LONG).show()
                                    }
                                }
                            }
                        ) { Text("Test", fontSize = LokalType.Caption) }
                        Button(
                            enabled = !isBusy,
                            onClick = {
                                busyServerId = server.id
                                controller.syncNetworkServer(server.id) { res ->
                                    busyServerId = null
                                    res.onSuccess { count ->
                                        Toast.makeText(context, "Synced $count tracks from ${server.label}", Toast.LENGTH_SHORT).show()
                                    }.onFailure { err ->
                                        Toast.makeText(context, err.message ?: "Sync failed", Toast.LENGTH_LONG).show()
                                    }
                                }
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = palette.accent, contentColor = palette.onAccent)
                        ) { Text(if (isBusy) "Syncing…" else "Sync", fontSize = LokalType.Caption) }
                        Spacer(Modifier.weight(1f))
                        IconButton(enabled = !isBusy, onClick = { controller.deleteNetworkServer(server.id) }) {
                            Icon(Icons.Default.DeleteOutline, "Delete server", tint = palette.danger)
                        }
                    }
                }
            }
        }

        // --- Internet Radio Browser ---
        Column(
            modifier = Modifier.fillMaxWidth().lokalSurface(cornerRadius = LokalRadius.Lg).padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text("Internet Radio", style = MaterialTheme.typography.titleMedium, color = palette.textPrimary)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = radioQuery,
                    onValueChange = { radioQuery = it },
                    singleLine = true,
                    label = { Text("Search stations (jazz, ambient, flac…)") },
                    modifier = Modifier.weight(1f)
                )
                Button(
                    enabled = !state.radioLoading,
                    onClick = { controller.searchRadio(radioQuery) },
                    colors = ButtonDefaults.buttonColors(containerColor = palette.accent, contentColor = palette.onAccent)
                ) { Text("Search") }
            }
            if (state.radioLoading) {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth(), color = palette.accent)
            }
            state.radioStations.forEach { st ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(LokalRadius.Md))
                        .background(palette.surfaceElevated)
                        .clickable { controller.playRadioStation(st) }
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(Icons.Default.Radio, null, tint = palette.accent, modifier = Modifier.size(20.dp))
                    Column(Modifier.weight(1f)) {
                        Text(st.name, fontSize = LokalType.Body, fontWeight = FontWeight.SemiBold, color = palette.textPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(
                            listOfNotNull(
                                st.codec.uppercase().takeIf { it.isNotBlank() },
                                st.bitrateKbps.takeIf { it > 0 }?.let { "$it kbps" },
                                st.country.takeIf { it.isNotBlank() }
                            ).joinToString(" · "),
                            fontSize = LokalType.Caption,
                            color = palette.textSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Icon(Icons.Default.PlayArrow, "Play station", tint = palette.accent)
                }
            }
        }
    }
}
