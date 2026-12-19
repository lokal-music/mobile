package com.lokal.music.nativeapp.ui.screens

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.clickable
import com.lokal.music.nativeapp.LokalNativeApplication
import com.lokal.music.nativeapp.audio.PlayerController
import com.lokal.music.nativeapp.model.Track
import com.lokal.music.nativeapp.morneye.MorneyeResult
import com.lokal.music.nativeapp.ui.theme.LocalLokalPalette
import com.lokal.music.nativeapp.ui.theme.LokalRadius
import com.lokal.music.nativeapp.ui.theme.LokalType
import com.lokal.music.nativeapp.ui.theme.lokalSurface
import kotlinx.coroutines.launch

/** Morneye add-ons: install, enable, remove, and a search that proves an add-on runs. */
@Composable
fun MorneyeSection(controller: PlayerController) {
    val palette = LocalLokalPalette.current
    val context = LocalContext.current
    val packages = remember { (context.applicationContext as LokalNativeApplication).morneye }
    val addons by packages.addons.collectAsState()
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    var status by remember { mutableStateOf<String?>(null) }
    var results by remember { mutableStateOf<List<MorneyeResult>?>(null) }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            busy = true
            try {
                val a = packages.install(uri)
                Toast.makeText(context, "Installed ${a.displayName}", Toast.LENGTH_SHORT).show()
            } catch (e: Throwable) {
                Toast.makeText(context, e.message ?: "Install failed", Toast.LENGTH_LONG).show()
            }
            busy = false
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Column(
            modifier = Modifier.fillMaxWidth().lokalSurface(cornerRadius = LokalRadius.Lg).padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Text("Morneye add-ons", style = MaterialTheme.typography.titleMedium, color = palette.textPrimary)
            Text(
                "Add-ons run in a sandbox and can only reach the sites listed in their manifest. " +
                    "This build can search through them; downloads, sign-in and ffmpeg steps are not supported yet.",
                fontSize = LokalType.Small, color = palette.textSecondary
            )
            Spacer(Modifier.height(6.dp))
            Button(
                enabled = !busy,
                onClick = { picker.launch(arrayOf("application/zip", "application/octet-stream", "*/*")) }
            ) {
                Icon(Icons.Default.Add, null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(if (busy) "Working…" else "Install add-on")
            }
        }

        if (addons.isEmpty()) {
            Text("No add-ons installed.", fontSize = LokalType.Body, color = palette.textSecondary)
        }
        addons.forEach { a ->
            Column(
                modifier = Modifier.fillMaxWidth().lokalSurface(cornerRadius = LokalRadius.Lg).padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(a.displayName, style = MaterialTheme.typography.titleSmall, color = palette.textPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text("v${a.version} · ${a.types.joinToString()}", fontSize = LokalType.Caption, color = palette.textSecondary)
                    }
                    Switch(checked = a.enabled, onCheckedChange = { packages.setEnabled(a.key, it) })
                    IconButton(onClick = { scope.launch { packages.uninstall(a.key) } }) {
                        Icon(Icons.Default.Delete, "Remove", tint = palette.textSecondary)
                    }
                }
                if (a.description.isNotBlank()) {
                    Text(a.description, fontSize = LokalType.Small, color = palette.textSecondary, maxLines = 3, overflow = TextOverflow.Ellipsis)
                }
                if (a.domains.isNotEmpty()) {
                    Text("Network: ${a.domains.joinToString()}", fontSize = LokalType.Caption, color = palette.textSecondary, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            }
        }

        if (addons.any { it.enabled }) {
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                singleLine = true,
                label = { Text("Test search (or paste a link)") },
                modifier = Modifier.fillMaxWidth(),
                trailingIcon = {
                    IconButton(onClick = {
                        if (query.isBlank()) return@IconButton
                        scope.launch {
                            busy = true
                            results = try { packages.search(query.trim(), 20) } catch (_: Throwable) { emptyList() }
                            busy = false
                        }
                    }) { Icon(Icons.Default.Search, "Search") }
                }
            )
            status?.let { Text(it, fontSize = LokalType.Small, color = palette.textSecondary) }
            results?.let { list ->
                if (list.isEmpty()) {
                    Text("Nothing found.", fontSize = LokalType.Body, color = palette.textSecondary)
                }
                list.forEach { r ->
                    Column(
                        Modifier.fillMaxWidth().clickable(enabled = !busy) {
                            scope.launch {
                                busy = true
                                status = "Preparing ${r.title}…"
                                try {
                                    val file = packages.fetch(r) { done, total ->
                                        status = if (total > 0) "Downloading ${r.title}: ${done * 100 / total}%" else "Downloading ${r.title}: ${done / 1024} KB"
                                    }
                                    controller.playQueue(
                                        listOf(
                                            Track(
                                                id = "morneye:${r.addonKey}:${r.id}",
                                                title = r.title,
                                                artist = r.artist,
                                                album = r.album ?: "",
                                                durationMs = r.durationMs ?: 0L,
                                                uri = android.net.Uri.fromFile(file).toString(),
                                                artworkUri = r.artworkUrl,
                                                isRemoteStream = false
                                            )
                                        ),
                                        source = r.addonName
                                    )
                                    status = null
                                } catch (e: Throwable) {
                                    status = e.message ?: "Could not play this track"
                                }
                                busy = false
                            }
                        }.padding(vertical = 8.dp)
                    ) {
                        Text(r.title, fontSize = LokalType.BodyLarge, color = palette.textPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text("${r.artist} · ${r.addonName}", fontSize = LokalType.Small, color = palette.textSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
    }
}
