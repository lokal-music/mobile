package com.lokal.music.nativeapp.ui.screens

import com.lokal.music.nativeapp.ui.theme.LokalType
import com.lokal.music.nativeapp.ui.theme.LokalRadius
import android.content.Intent
import android.net.Uri
import android.webkit.CookieManager
import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.PasswordVisualTransformation
import com.lokal.music.nativeapp.ui.components.YouTubeMusicSignInDialog
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lokal.music.nativeapp.R
import com.lokal.music.nativeapp.audio.LokalUiState
import com.lokal.music.nativeapp.audio.PlayerController
import com.lokal.music.nativeapp.core.LokalCoreBridge
import com.lokal.music.nativeapp.model.*
import com.lokal.music.nativeapp.ui.theme.DMMonoFontFamily
import com.lokal.music.nativeapp.ui.theme.LocalLokalPalette
import com.lokal.music.nativeapp.ui.theme.lokalSurface
import com.lokal.music.nativeapp.ui.theme.lokalSurface2
import kotlin.math.abs

enum class SettingsCategory(
    val label: String,
    val subtitle: String,
    val icon: ImageVector,
    val keywords: String
) {
    APPEARANCE(
        "Appearance & Now Playing",
        "6 themes, 12 accents, Rotating CD, seekbar, blur & budget",
        Icons.Default.Palette,
        "theme dark oled light midnight warm ocean accent rotating cd canvas waveform hairline blur budget video layout tablet"
    ),
    PLAYBACK(
        "Playback & Lyrics",
        "Crossfade, gapless, speed, sleep timer, Smart Shuffle & lyrics",
        Icons.Default.Tune,
        "playback crossfade gapless skip silence replaygain shuffle cooldown speed sleep lyrics syllable"
    ),
    AUDIO(
        "Audio, Atmos & Signal Path",
        "Dolby Atmos (LokalAtmos), quality ceiling & honest signal policy",
        Icons.Default.SpatialAudio,
        "audio atmos dolby spatial binaural signal path bit perfect quality ceiling eco"
    ),
    LIBRARY(
        "Library & Storage",
        "Unbounded MediaStore scan & verified lossless audit",
        Icons.Default.Storage,
        "library storage scan mediastore lossless flac"
    ),
    SOURCES(
        "Online Sources, Servers & Radio",
        "Kouzu, Monochrome, SoundCloud, HTTP Add-ons, Subsonic/Jellyfin/WebDAV & Radio",
        Icons.Default.CloudQueue,
        "sources kouzu muzo monochrome soundcloud http addon subsonic navidrome jellyfin webdav radio"
    ),
    ACCOUNTS(
        "Accounts & YouTube Music",
        "YouTube Music, Spotify, Last.fm, ListenBrainz & Lokal Link",
        Icons.Default.Link,
        "accounts youtube music innertubex spotify lastfm listenbrainz scrobble link udp"
    ),
    ADDONS(
        "Morneye add-ons",
        "Sandboxed add-ons that find music from other sources",
        Icons.Default.Extension,
        "morneye addon add-on extension plugin sflx provider source"
    ),
    ABOUT(
        "About Lokal",
        "Version 3.3.0, Rust Core & GPL-3.0 license",
        Icons.Default.Info,
        "about version rust license gpl"
    )
}

@Composable
fun SettingsScreen(
    state: LokalUiState,
    controller: PlayerController,
    isTablet: Boolean,
    initialCategory: SettingsCategory = SettingsCategory.APPEARANCE,
    onScanLibrary: () -> Unit,
    onClose: () -> Unit
) {
    val palette = LocalLokalPalette.current
    var activeCategory by remember(initialCategory) { mutableStateOf(initialCategory) }
    var mobileDrillOpen by remember(initialCategory) { mutableStateOf(initialCategory != SettingsCategory.APPEARANCE) }
    var searchQuery by remember { mutableStateOf("") }

    val q = searchQuery.trim().lowercase()
    val visibleCategories = remember(q) {
        if (q.isBlank()) SettingsCategory.entries
        else SettingsCategory.entries.filter {
            it.label.lowercase().contains(q) || it.subtitle.lowercase().contains(q) || it.keywords.contains(q)
        }
    }
    val effectiveCategory = if (activeCategory in visibleCategories) activeCategory else visibleCategories.firstOrNull() ?: SettingsCategory.APPEARANCE

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(palette.obsidianBg)
    ) {
        // Compact Top Bar
        Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp).padding(top = 14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.weight(1f)) {
                    if (!isTablet && mobileDrillOpen) {
                        IconButton(onClick = { mobileDrillOpen = false }, modifier = Modifier.size(34.dp)) {
                            Icon(Icons.Default.ChevronLeft, "Back", tint = palette.textPrimary, modifier = Modifier.size(24.dp))
                        }
                    }
                    Text(
                        text = if (!isTablet && mobileDrillOpen) effectiveCategory.label else "Settings",
                        style = MaterialTheme.typography.headlineLarge,
                        fontSize = LokalType.Display,
                        color = palette.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(palette.accent)
                        .clickable(onClick = onClose)
                        .padding(horizontal = 16.dp, vertical = 8.dp)
                ) {
                    Text("Done", fontSize = LokalType.Body, fontWeight = FontWeight.SemiBold, color = palette.onAccent)
                }
            }

            Spacer(Modifier.height(10.dp))
            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                modifier = Modifier.fillMaxWidth(),
                placeholder = { Text("Filter settings…", fontSize = LokalType.Body, color = palette.textMuted) },
                leadingIcon = { Icon(Icons.Default.Search, null, tint = palette.textSecondary, modifier = Modifier.size(18.dp)) },
                trailingIcon = {
                    if (searchQuery.isNotEmpty()) {
                        IconButton(onClick = { searchQuery = "" }) {
                            Icon(Icons.Default.Close, "Clear", tint = palette.textSecondary, modifier = Modifier.size(16.dp))
                        }
                    }
                },
                singleLine = true,
                shape = RoundedCornerShape(50),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = palette.accent,
                    unfocusedBorderColor = palette.border,
                    focusedContainerColor = palette.surfaceCard,
                    unfocusedContainerColor = palette.surfaceCard,
                    focusedTextColor = palette.textPrimary,
                    unfocusedTextColor = palette.textPrimary
                )
            )
            Spacer(Modifier.height(10.dp))
            HorizontalDivider(color = palette.border)
        }

        // Master-Detail Split Preferences (Tablet side-by-side; Mobile clean drill-down)
        Row(modifier = Modifier.weight(1f).fillMaxWidth()) {
            if (isTablet || !mobileDrillOpen) {
                LazyColumn(
                    modifier = Modifier
                        .weight(if (isTablet) 0.36f else 1f)
                        .fillMaxHeight(),
                    contentPadding = PaddingValues(start = 14.dp, end = 14.dp, top = 12.dp, bottom = 175.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    visibleCategories.forEach { cat ->
                        item(key = cat.name) {
                            val active = effectiveCategory == cat && (isTablet || mobileDrillOpen)
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(LokalRadius.Lg))
                                    .background(if (active) palette.accent.copy(alpha = 0.14f) else Color.Transparent)
                                    .clickable {
                                        activeCategory = cat
                                        mobileDrillOpen = true
                                    }
                                    .padding(horizontal = 12.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.weight(1f)) {
                                    Icon(cat.icon, null, tint = if (active) palette.accent else palette.textPrimary, modifier = Modifier.size(19.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(cat.label, fontSize = LokalType.BodyLarge, fontWeight = FontWeight.Medium, color = if (active) palette.accent else palette.textPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        Text(cat.subtitle, fontSize = LokalType.Small, color = palette.textSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    }
                                }
                                if (!isTablet) {
                                    Icon(Icons.Default.ChevronRight, null, tint = palette.textMuted, modifier = Modifier.size(18.dp))
                                }
                            }
                        }
                    }
                }
            }

            if (isTablet) {
                VerticalDivider(color = palette.border)
            }

            if (isTablet || mobileDrillOpen) {
                LazyColumn(
                    modifier = Modifier
                        .weight(if (isTablet) 0.64f else 1f)
                        .fillMaxHeight(),
                    contentPadding = PaddingValues(start = 18.dp, end = 18.dp, top = 14.dp, bottom = 175.dp),
                    verticalArrangement = Arrangement.spacedBy(18.dp)
                ) {
                    when (effectiveCategory) {
                        SettingsCategory.APPEARANCE -> {
                            // 6 Themes
                            item {
                                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                    SectionEyebrow("THEME")
                                    LokalThemeId.entries.chunked(3).forEach { row ->
                                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                            row.forEach { t ->
                                                val active = state.themeId == t
                                                Column(
                                                    modifier = Modifier
                                                        .weight(1f)
                                                        .clip(RoundedCornerShape(LokalRadius.Lg))
                                                        .background(Color(t.bgHex))
                                                        .border(if (active) 2.dp else 1.dp, if (active) palette.accent else Color(t.border2Hex), RoundedCornerShape(LokalRadius.Lg))
                                                        .clickable { controller.setThemeId(t) }
                                                        .padding(10.dp),
                                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                                ) {
                                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                                        Box(Modifier.size(14.dp).clip(CircleShape).background(Color(t.defaultAccentHex)))
                                                        if (active) Icon(Icons.Default.Check, null, tint = Color(t.textHex), modifier = Modifier.size(14.dp))
                                                    }
                                                    Text(t.label, fontSize = LokalType.Small, fontWeight = FontWeight.SemiBold, color = Color(t.textHex), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                                }
                                            }
                                        }
                                    }
                                }
                            }

                            // 12 Accent Presets
                            item {
                                HorizontalDivider(color = palette.border)
                                Spacer(Modifier.height(14.dp))
                                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                    SectionEyebrow("ACCENT COLOR (12 PRESETS)")
                                    Row(
                                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        LOKAL_ACCENT_PRESETS.forEach { preset ->
                                            val active = state.accentHex == preset.hex
                                            Row(
                                                modifier = Modifier
                                                    .clip(RoundedCornerShape(50))
                                                    .background(palette.surfaceElevated)
                                                    .border(if (active) 1.5.dp else 1.dp, if (active) Color(preset.hex) else palette.border, RoundedCornerShape(50))
                                                    .clickable { controller.setAccentHex(preset.hex) }
                                                    .padding(horizontal = 10.dp, vertical = 7.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                                            ) {
                                                Box(Modifier.size(12.dp).clip(CircleShape).background(Color(preset.hex)))
                                                Text(preset.name, fontSize = LokalType.Small, fontWeight = FontWeight.Medium, color = palette.textPrimary)
                                            }
                                        }
                                    }
                                }
                            }

                            // Layout Mode
                            item {
                                HorizontalDivider(color = palette.border)
                                Spacer(Modifier.height(14.dp))
                                SettingsPillChoiceRow(
                                    title = "Device Layout Mode",
                                    subtitle = "Adaptive switches automatically at ≥ 768dp for Tablet Rail + Split Player",
                                    options = LayoutMode.entries.map { it to it.label },
                                    selected = state.layoutMode,
                                    onSelect = { controller.setLayoutMode(it) }
                                )
                            }

                            // NOW PLAYING APPEARANCE SECTION
                            item {
                                HorizontalDivider(color = palette.border)
                                Spacer(Modifier.height(14.dp))
                                Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                                    SectionEyebrow("NOW PLAYING")

                                    SettingsPillChoiceRow(
                                        title = "Now Playing Artwork Style",
                                        subtitle = "Album Cover, Lokal Desktop Rotating CD, or Moving Canvas",
                                        options = PlayerArtworkStyle.entries.map { it to it.label },
                                        selected = state.playerArtworkStyle,
                                        onSelect = { controller.setPlayerArtworkStyle(it) }
                                    )

                                    SettingsToggleRow(
                                        title = "Fullscreen Cover Mode",
                                        subtitle = "Edge-to-edge poster art behind player controls (or double-tap artwork)",
                                        checked = state.fullscreenCoverMode,
                                        onCheckedChange = { controller.setFullscreenCoverMode(it) }
                                    )

                                    SettingsPillChoiceRow(
                                        title = "Seekbar Style",
                                        subtitle = "Waveform peaks vs sleek hairline scrubber",
                                        options = SeekbarStyle.entries.map { it to it.label },
                                        selected = state.seekbarStyle,
                                        onSelect = { controller.setSeekbarStyle(it) }
                                    )

                                    SettingsPillChoiceRow(
                                        title = "Moving Cover Provider",
                                        subtitle = "Preferred source when Moving Canvas style is active",
                                        options = listOf("Apple Music", "Tidal", "Spotify Canvas", "Community").map { it to it },
                                        selected = state.movingCoverProvider,
                                        onSelect = { controller.setMovingCoverProvider(it) }
                                    )

                                    // Chromatic Background Blur Intensity
                                    Column {
                                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                            Text("Chromatic Background Blur Intensity", fontSize = LokalType.BodyLarge, fontWeight = FontWeight.Medium, color = palette.textPrimary)
                                            Text("${state.backgroundBlurIntensity}%", fontFamily = DMMonoFontFamily, fontSize = LokalType.Small, color = palette.accent)
                                        }
                                        Slider(
                                            value = state.backgroundBlurIntensity.toFloat(),
                                            onValueChange = { controller.setBackgroundBlurIntensity(it.toInt()) },
                                            valueRange = 20f..100f,
                                            colors = SliderDefaults.colors(
                                                thumbColor = palette.accent,
                                                activeTrackColor = palette.accent,
                                                inactiveTrackColor = palette.border2
                                            )
                                        )
                                    }

                                    SettingsPillChoiceRow(
                                        title = "Rendering Budget",
                                        subtitle = "Full (dual-layer chromatic drift) · Performance (reduced blur) · Ultra (solid gradient)",
                                        options = RenderingBudget.entries.map { it to it.label },
                                        selected = state.renderingBudget,
                                        onSelect = { controller.setRenderingBudget(it) }
                                    )

                                    SettingsToggleRow(
                                        title = "Contextual Music Videos in Player",
                                        subtitle = "Show Video pill in player footer only when a track has a verified video match",
                                        checked = state.musicVideosEnabled,
                                        onCheckedChange = { controller.setMusicVideosEnabled(it) }
                                    )
                                }
                            }
                        }

                        SettingsCategory.PLAYBACK -> {
                            item {
                                Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                        Text("Crossfade Duration", fontSize = LokalType.BodyLarge, fontWeight = FontWeight.Medium, color = palette.textPrimary)
                                        Text(if (state.crossfadeSec == 0) "Off" else "${state.crossfadeSec}s", fontFamily = DMMonoFontFamily, fontSize = LokalType.Small, color = palette.accent)
                                    }
                                    Slider(
                                        value = state.crossfadeSec.toFloat(),
                                        onValueChange = { controller.setPlaybackPref(crossfadeSec = it.toInt()) },
                                        valueRange = 0f..12f,
                                        colors = SliderDefaults.colors(thumbColor = palette.accent, activeTrackColor = palette.accent, inactiveTrackColor = palette.border2)
                                    )
                                    SettingsToggleRow("Gapless Playback", "Seamless album & live set transitions", state.gapless) { controller.setPlaybackPref(gapless = it) }
                                    SettingsToggleRow("Skip Silence", "Trim dead air automatically between tracks", state.skipSilence) { controller.setPlaybackPref(skipSilence = it) }
                                    SettingsToggleRow("ReplayGain Normalization", "Consistent perceived volume (Non-Bit-Perfect DSP)", state.replayGain) { controller.setPlaybackPref(replayGain = it) }
                                    SettingsToggleRow("Auto-Fetch Synced Lyrics", "Opt-in lookup via BetterLyrics TTML / LyricsPlus / LRCLIB", state.lyricsAutoFetch) { controller.setLyricsAutoFetch(it) }
                                    SettingsToggleRow("Prioritize Syllable-Synced Lyrics", "Highlight word-by-word karaoke timing when available", state.prioritizeSyllableLyrics) { controller.setLyricsDisplayPrefs(prioritizeSyllable = it) }

                                    HorizontalDivider(color = palette.border)
                                    SettingsPillChoiceRow(
                                        title = "Playback Speed",
                                        subtitle = "Current: ${"%.2fx".format(state.playbackSpeed)}",
                                        options = listOf(0.5f, 0.75f, 1.0f, 1.25f, 1.5f, 2.0f).map { it to "${"%.2g".format(it)}×" },
                                        selected = listOf(0.5f, 0.75f, 1.0f, 1.25f, 1.5f, 2.0f).minBy { abs(it - state.playbackSpeed) },
                                        onSelect = { controller.setPlaybackSpeed(it) }
                                    )

                                    HorizontalDivider(color = palette.border)
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
                                            Text("Smart Shuffle Cooldown Memory", fontSize = LokalType.BodyLarge, fontWeight = FontWeight.Medium, color = palette.textPrimary)
                                            Text(state.shuffleStatusMessage ?: "Adaptive exponential-race weighting + O(N) artist de-clumping", fontSize = LokalType.Small, color = palette.textSecondary)
                                        }
                                        OutlinedButton(onClick = { controller.resetShuffleCooldown() }, shape = RoundedCornerShape(50)) {
                                            Text("Reset", color = palette.accent, fontSize = LokalType.Small)
                                        }
                                    }
                                }
                            }
                        }

                        SettingsCategory.AUDIO -> {
                            item {
                                Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                                    SettingsPillChoiceRow(
                                        title = "Streaming Quality Ceiling",
                                        subtitle = "Cap bandwidth for remote streams",
                                        options = listOf("Hi-Res", "Lossless", "High", "Eco").map { it to it },
                                        selected = state.qualityCeiling,
                                        onSelect = { controller.setPlaybackPref(qualityCeiling = it) }
                                    )
                                    SettingsToggleRow(
                                        title = "Eco Data Mode on Cellular",
                                        subtitle = "Step down remote streams when away from Wi-Fi",
                                        checked = state.ecoDataMode,
                                        onCheckedChange = { controller.setPlaybackPref(ecoDataMode = it) }
                                    )
                                    HorizontalDivider(color = palette.border)

                                    // Real Dolby Atmos Streaming (Tidal & Amazon Music — E-AC-3 JOC / AC-4)
                                    val caps = state.atmosCapabilities
                                    Column(
                                        modifier = Modifier.fillMaxWidth().lokalSurface(cornerRadius = LokalRadius.Lg).padding(14.dp),
                                        verticalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Text("Dolby Atmos Streaming (Tidal & Amazon Music)", style = MaterialTheme.typography.titleMedium, color = palette.textPrimary)
                                        Text(
                                            "Streams native E-AC-3 JOC / AC-4 Dolby Atmos tracks from compatible Tidal and Amazon Music add-ons without transcoding or fake DSP virtualization.",
                                            fontSize = LokalType.Small,
                                            color = palette.textSecondary
                                        )
                                        Text(
                                            buildString {
                                                append("Device E-AC-3 JOC: ")
                                                append(if (caps.jocDecoder || caps.passthrough) "Supported" else "Unavailable")
                                                if (caps.passthrough) append(" (direct passthrough)")
                                                append(" · AC-4: ")
                                                append(if (caps.ac4Decoder || caps.ac4Passthrough) "Supported" else "Unavailable")
                                            },
                                            fontFamily = DMMonoFontFamily,
                                            fontSize = LokalType.Caption,
                                            color = if (caps.available) palette.accent else palette.textSecondary
                                        )
                                        SettingsToggleRow(
                                            title = "Prefer Dolby Atmos streams when available",
                                            subtitle = "Requests Atmos versions from Tidal/Amazon add-ons when this device decodes them",
                                            checked = state.preferDolbyAtmos,
                                            onCheckedChange = { controller.setPreferDolbyAtmos(it) }
                                        )
                                    }

                                    Column(
                                        modifier = Modifier.fillMaxWidth().lokalSurface2(cornerRadius = LokalRadius.Lg).padding(14.dp),
                                        verticalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        Text("Honest Signal Path Policy", fontSize = LokalType.BodyLarge, fontWeight = FontWeight.SemiBold, color = palette.warning)
                                        Text(
                                            "Lokal Native Android plays through Media3 ExoPlayer routed via the Android OS mixer (AudioFlinger). OS-mixed, EQ, AutoEQ, LokalAtmos spatial DSP, ReplayGain, and speed-adjusted audio are always honestly labeled Non-Bit-Perfect. Exclusive USB UAC2 DAC transport is never mocked.",
                                            fontSize = LokalType.Small,
                                            color = palette.textSecondary
                                        )
                                    }
                                }
                            }
                        }

                        SettingsCategory.LIBRARY -> {
                            item {
                                val lossless = state.tracks.count { it.qualityTier.contains("Lossless", ignoreCase = true) }
                                Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                                    Row(horizontalArrangement = Arrangement.spacedBy(28.dp)) {
                                        Column {
                                            Text("${state.tracks.size}", style = MaterialTheme.typography.headlineMedium, color = palette.textPrimary)
                                            Text("Indexed Tracks", fontSize = LokalType.Small, color = palette.textSecondary)
                                        }
                                        Column {
                                            Text("$lossless", style = MaterialTheme.typography.headlineMedium, color = palette.accent)
                                            Text("Verified Lossless", fontSize = LokalType.Small, color = palette.textSecondary)
                                        }
                                    }
                                    Button(
                                        onClick = onScanLibrary,
                                        colors = ButtonDefaults.buttonColors(containerColor = palette.accent, contentColor = palette.onAccent),
                                        shape = RoundedCornerShape(50)
                                    ) {
                                        Icon(Icons.Default.Refresh, null, modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text(if (state.isScanning) "Scanning…" else "Rescan Full Device Library (No Limit)", fontWeight = FontWeight.SemiBold)
                                    }
                                    state.scanStatus?.let {
                                        Text(it, fontFamily = DMMonoFontFamily, fontSize = LokalType.Small, color = palette.secondaryAccent)
                                    }
                                }
                            }
                        }

                        SettingsCategory.SOURCES -> {
                            item { SourcesSection(state = state, controller = controller) }
                        }

                        SettingsCategory.ACCOUNTS -> {
                            item {
                                val context = LocalContext.current
                                val acc = state.accountsStatus
                                var showYtmDialog by remember { mutableStateOf(false) }

                                var lbTokenDraft by remember { mutableStateOf("") }
                                var lbBusy by remember { mutableStateOf(false) }

                                var lfKeyDraft by remember { mutableStateOf("") }
                                var lfSecretDraft by remember { mutableStateOf("") }
                                var lfBusy by remember { mutableStateOf(false) }
                                var lfPendingAuth by remember { mutableStateOf(false) }

                                var spCookieDraft by remember { mutableStateOf("") }
                                var spUserDraft by remember { mutableStateOf("") }
                                var spBusy by remember { mutableStateOf(false) }

                                Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                                    // YouTube Music (Real In-App WebView Sign-In)
                                    Column(
                                        modifier = Modifier.fillMaxWidth().lokalSurface(cornerRadius = LokalRadius.Lg).padding(14.dp),
                                        verticalArrangement = Arrangement.spacedBy(12.dp)
                                    ) {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Column(Modifier.weight(1f)) {
                                                Text("YouTube Music", style = MaterialTheme.typography.titleMedium, color = palette.textPrimary)
                                                Text(
                                                    if (acc.ytmConnected) "Signed in${acc.ytmUsername.takeIf { it.isNotBlank() }?.let { " ($it)" } ?: ""}"
                                                    else "Not signed in · Tap below to authenticate via Google",
                                                    fontSize = LokalType.Small,
                                                    color = if (acc.ytmConnected) palette.accent else palette.textSecondary
                                                )
                                            }
                                            if (acc.ytmConnected) {
                                                OutlinedButton(onClick = {
                                                    CookieManager.getInstance().removeAllCookies(null)
                                                    controller.disconnectYtm {
                                                        Toast.makeText(context, "Signed out of YouTube Music", Toast.LENGTH_SHORT).show()
                                                    }
                                                }) { Text("Sign out", fontSize = LokalType.Small) }
                                            }
                                        }
                                        if (!acc.ytmConnected) {
                                            Button(
                                                onClick = { showYtmDialog = true },
                                                colors = ButtonDefaults.buttonColors(containerColor = palette.accent, contentColor = palette.onAccent),
                                                shape = RoundedCornerShape(50)
                                            ) {
                                                Icon(Icons.Default.Login, null, modifier = Modifier.size(16.dp))
                                                Spacer(Modifier.width(6.dp))
                                                Text("Sign in with YouTube Music", fontWeight = FontWeight.SemiBold, fontSize = LokalType.Small)
                                            }
                                        }
                                        SettingsPillChoiceRow(
                                            title = "InnerTube Resolver Client",
                                            subtitle = "Client profile for stream & video resolution",
                                            options = listOf("InnerTubeX", "WEB_REMIX", "IOS_MUSIC", "TV_EMBEDDED").map { it to it },
                                            selected = state.youtubeMusicResolverClient,
                                            onSelect = { controller.updateAccountSettings(youtubeMusicResolverClient = it) }
                                        )
                                        SettingsToggleRow(
                                            title = "PO-Token / EJS Cipher Solver",
                                            subtitle = "Enable stream signature & PO-Token recovery pipeline",
                                            checked = state.youtubeMusicPoTokenSolver,
                                            onCheckedChange = { controller.updateAccountSettings(youtubeMusicPoTokenSolver = it) }
                                        )
                                        SettingsToggleRow(
                                            title = "Match Official Music Videos",
                                            subtitle = "Enable contextual Video pill in Full Player for matched tracks",
                                            checked = state.youtubeMusicMatchVideos,
                                            onCheckedChange = { controller.updateAccountSettings(youtubeMusicMatchVideos = it) }
                                        )
                                    }

                                    // ListenBrainz (Real Token Validation + Scrobbling)
                                    Column(
                                        modifier = Modifier.fillMaxWidth().lokalSurface(cornerRadius = LokalRadius.Lg).padding(14.dp),
                                        verticalArrangement = Arrangement.spacedBy(10.dp)
                                    ) {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Column(Modifier.weight(1f)) {
                                                Text("ListenBrainz", style = MaterialTheme.typography.titleMedium, color = palette.textPrimary)
                                                Text(
                                                    if (acc.listenbrainzConnected) "Connected as ${acc.listenbrainzUsername.ifBlank { "verified user" }} · Scrobbling active"
                                                    else "Not linked · Paste your ListenBrainz user token",
                                                    fontSize = LokalType.Small,
                                                    color = if (acc.listenbrainzConnected) palette.accent else palette.textSecondary
                                                )
                                            }
                                            if (acc.listenbrainzConnected) {
                                                OutlinedButton(onClick = {
                                                    controller.disconnectListenBrainz {
                                                        Toast.makeText(context, "Disconnected ListenBrainz", Toast.LENGTH_SHORT).show()
                                                    }
                                                }) { Text("Disconnect", fontSize = LokalType.Small) }
                                            }
                                        }
                                        if (!acc.listenbrainzConnected) {
                                            OutlinedTextField(
                                                value = lbTokenDraft,
                                                onValueChange = { lbTokenDraft = it },
                                                singleLine = true,
                                                visualTransformation = PasswordVisualTransformation(),
                                                label = { Text("ListenBrainz user token") },
                                                modifier = Modifier.fillMaxWidth()
                                            )
                                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                                Button(
                                                    enabled = !lbBusy && lbTokenDraft.isNotBlank(),
                                                    onClick = {
                                                        lbBusy = true
                                                        controller.connectListenBrainz(lbTokenDraft.trim()) { res ->
                                                            lbBusy = false
                                                            res.onSuccess { user ->
                                                                lbTokenDraft = ""
                                                                Toast.makeText(context, "Connected ListenBrainz ($user)", Toast.LENGTH_SHORT).show()
                                                            }.onFailure { err ->
                                                                Toast.makeText(context, err.message ?: "Validation failed", Toast.LENGTH_LONG).show()
                                                            }
                                                        }
                                                    },
                                                    colors = ButtonDefaults.buttonColors(containerColor = palette.accent, contentColor = palette.onAccent)
                                                ) { Text(if (lbBusy) "Validating…" else "Validate & Connect", fontSize = LokalType.Small) }
                                                OutlinedButton(onClick = {
                                                    context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://listenbrainz.org/settings/")))
                                                }) { Text("Get Token", fontSize = LokalType.Small) }
                                            }
                                        }
                                    }

                                    // Last.fm (Real API Keys + Browser OAuth + Session Exchange)
                                    Column(
                                        modifier = Modifier.fillMaxWidth().lokalSurface(cornerRadius = LokalRadius.Lg).padding(14.dp),
                                        verticalArrangement = Arrangement.spacedBy(10.dp)
                                    ) {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Column(Modifier.weight(1f)) {
                                                Text("Last.fm Scrobbling", style = MaterialTheme.typography.titleMedium, color = palette.textPrimary)
                                                Text(
                                                    when {
                                                        acc.lastfmConnected -> "Connected as ${acc.lastfmUsername.ifBlank { "verified user" }} · Scrobbling active"
                                                        acc.lastfmHasApiKeys -> "API keys saved · Authorize in browser to finish"
                                                        else -> "Enter your Last.fm API key & shared secret"
                                                    },
                                                    fontSize = LokalType.Small,
                                                    color = if (acc.lastfmConnected) palette.accent else palette.textSecondary
                                                )
                                            }
                                            if (acc.lastfmConnected) {
                                                OutlinedButton(onClick = {
                                                    controller.disconnectLastFm {
                                                        lfPendingAuth = false
                                                        Toast.makeText(context, "Disconnected Last.fm", Toast.LENGTH_SHORT).show()
                                                    }
                                                }) { Text("Disconnect", fontSize = LokalType.Small) }
                                            }
                                        }
                                        if (!acc.lastfmConnected) {
                                            OutlinedTextField(
                                                value = lfKeyDraft,
                                                onValueChange = { lfKeyDraft = it },
                                                singleLine = true,
                                                label = { Text(if (acc.lastfmHasApiKeys) "Replace API key" else "Last.fm API key") },
                                                modifier = Modifier.fillMaxWidth()
                                            )
                                            OutlinedTextField(
                                                value = lfSecretDraft,
                                                onValueChange = { lfSecretDraft = it },
                                                singleLine = true,
                                                visualTransformation = PasswordVisualTransformation(),
                                                label = { Text(if (acc.lastfmHasApiKeys) "Replace shared secret" else "Last.fm shared secret") },
                                                modifier = Modifier.fillMaxWidth()
                                            )
                                            Row(
                                                modifier = Modifier.horizontalScroll(rememberScrollState()),
                                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                                            ) {
                                                OutlinedButton(
                                                    enabled = !lfBusy && lfKeyDraft.isNotBlank() && lfSecretDraft.isNotBlank(),
                                                    onClick = {
                                                        lfBusy = true
                                                        controller.saveLastFmKeys(lfKeyDraft.trim(), lfSecretDraft.trim()) { res ->
                                                            lfBusy = false
                                                            res.onSuccess {
                                                                lfKeyDraft = ""; lfSecretDraft = ""
                                                                Toast.makeText(context, "Saved Last.fm API keys", Toast.LENGTH_SHORT).show()
                                                            }.onFailure { err ->
                                                                Toast.makeText(context, err.message ?: "Save failed", Toast.LENGTH_LONG).show()
                                                            }
                                                        }
                                                    }
                                                ) { Text("Save Keys", fontSize = LokalType.Small) }

                                                Button(
                                                    enabled = !lfBusy && acc.lastfmHasApiKeys,
                                                    onClick = {
                                                        lfBusy = true
                                                        controller.requestLastFmAuth { res ->
                                                            lfBusy = false
                                                            res.onSuccess { (_, authUrl) ->
                                                                lfPendingAuth = true
                                                                context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(authUrl)))
                                                            }.onFailure { err ->
                                                                Toast.makeText(context, err.message ?: "Auth request failed", Toast.LENGTH_LONG).show()
                                                            }
                                                        }
                                                    },
                                                    colors = ButtonDefaults.buttonColors(containerColor = palette.accent, contentColor = palette.onAccent)
                                                ) { Text("Authorize in Browser", fontSize = LokalType.Small) }

                                                if (lfPendingAuth || acc.lastfmHasApiKeys) {
                                                    OutlinedButton(
                                                        enabled = !lfBusy,
                                                        onClick = {
                                                            lfBusy = true
                                                            controller.completeLastFmAuth { res ->
                                                                lfBusy = false
                                                                res.onSuccess { user ->
                                                                    lfPendingAuth = false
                                                                    Toast.makeText(context, "Connected Last.fm ($user)", Toast.LENGTH_SHORT).show()
                                                                }.onFailure { err ->
                                                                    Toast.makeText(context, err.message ?: "Complete authorization after approving in browser", Toast.LENGTH_LONG).show()
                                                                }
                                                            }
                                                        }
                                                    ) { Text("Complete Authorization", fontSize = LokalType.Small) }
                                                }
                                            }
                                        }
                                    }

                                    // Spotify (Real Cookie Session + Playlist/Likes Sync Flags)
                                    Column(
                                        modifier = Modifier.fillMaxWidth().lokalSurface(cornerRadius = LokalRadius.Lg).padding(14.dp),
                                        verticalArrangement = Arrangement.spacedBy(10.dp)
                                    ) {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Column(Modifier.weight(1f)) {
                                                Text("Spotify", style = MaterialTheme.typography.titleMedium, color = palette.textPrimary)
                                                Text(
                                                    if (acc.spotifyConnected) "Session saved${acc.spotifyUsername.takeIf { it.isNotBlank() }?.let { " ($it)" } ?: ""}"
                                                    else "Not linked · Paste your sp_dc cookie",
                                                    fontSize = LokalType.Small,
                                                    color = if (acc.spotifyConnected) palette.accent else palette.textSecondary
                                                )
                                            }
                                            if (acc.spotifyConnected) {
                                                OutlinedButton(onClick = {
                                                    controller.disconnectSpotify {
                                                        Toast.makeText(context, "Disconnected Spotify", Toast.LENGTH_SHORT).show()
                                                    }
                                                }) { Text("Disconnect", fontSize = LokalType.Small) }
                                            }
                                        }
                                        if (!acc.spotifyConnected) {
                                            OutlinedTextField(
                                                value = spCookieDraft,
                                                onValueChange = { spCookieDraft = it },
                                                singleLine = true,
                                                visualTransformation = PasswordVisualTransformation(),
                                                label = { Text("Spotify sp_dc cookie") },
                                                modifier = Modifier.fillMaxWidth()
                                            )
                                            OutlinedTextField(
                                                value = spUserDraft,
                                                onValueChange = { spUserDraft = it },
                                                singleLine = true,
                                                label = { Text("Display name (optional)") },
                                                modifier = Modifier.fillMaxWidth()
                                            )
                                            Button(
                                                enabled = !spBusy && spCookieDraft.isNotBlank(),
                                                onClick = {
                                                    spBusy = true
                                                    controller.saveSpotifySession(
                                                        cookie = spCookieDraft.trim(),
                                                        username = spUserDraft.trim().ifBlank { null },
                                                        autoUpdatePlaylists = acc.spotifyAutoUpdatePlaylists,
                                                        syncLikes = acc.spotifySyncLikes
                                                    ) { res ->
                                                        spBusy = false
                                                        res.onSuccess {
                                                            spCookieDraft = ""; spUserDraft = ""
                                                            Toast.makeText(context, "Spotify session saved", Toast.LENGTH_SHORT).show()
                                                        }.onFailure { err ->
                                                            Toast.makeText(context, err.message ?: "Failed to save session", Toast.LENGTH_LONG).show()
                                                        }
                                                    }
                                                },
                                                colors = ButtonDefaults.buttonColors(containerColor = palette.accent, contentColor = palette.onAccent)
                                            ) { Text(if (spBusy) "Saving…" else "Save Session", fontSize = LokalType.Small) }
                                        }
                                        SettingsToggleRow(
                                            title = "Auto-update imported playlists",
                                            subtitle = "Keep synced Spotify playlists fresh when connected",
                                            checked = acc.spotifyAutoUpdatePlaylists,
                                            onCheckedChange = { controller.updateSpotifyFlags(autoUpdatePlaylists = it, syncLikes = null) }
                                        )
                                        SettingsToggleRow(
                                            title = "Sync liked tracks",
                                            subtitle = "Mirror Spotify Liked Songs into your library",
                                            checked = acc.spotifySyncLikes,
                                            onCheckedChange = { controller.updateSpotifyFlags(autoUpdatePlaylists = null, syncLikes = it) }
                                        )
                                    }

                                    HorizontalDivider(color = palette.border)
                                    SettingsToggleRow(
                                        title = "Lokal Link LAN Auto-Discovery",
                                        subtitle = "Listen for Lokal Desktop UDP beacons on port 47832 at startup",
                                        checked = state.linkAutoDiscovery,
                                        onCheckedChange = { controller.setLinkAutoDiscovery(it) }
                                    )
                                }

                                if (showYtmDialog) {
                                    YouTubeMusicSignInDialog(
                                        onCaptured = { captured ->
                                            showYtmDialog = false
                                            controller.saveYtmSession(
                                                cookiesJson = captured.cookiesJson,
                                                visitorData = captured.visitorData,
                                                clientVersion = captured.clientVersion,
                                                username = captured.username
                                            ) { res ->
                                                res.onSuccess {
                                                    Toast.makeText(context, "Signed in to YouTube Music", Toast.LENGTH_SHORT).show()
                                                }.onFailure { err ->
                                                    Toast.makeText(context, err.message ?: "Failed to save YTM session", Toast.LENGTH_LONG).show()
                                                }
                                            }
                                        },
                                        onDismiss = { showYtmDialog = false }
                                    )
                                }
                            }
                        }

                        SettingsCategory.ADDONS -> {
                            item { MorneyeSection(controller) }
                        }

                        SettingsCategory.ABOUT -> {
                            item {
                                Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                                        Image(
                                            painter = painterResource(id = R.drawable.lokal_icon),
                                            contentDescription = "Lokal",
                                            contentScale = ContentScale.Crop,
                                            modifier = Modifier.size(50.dp).clip(RoundedCornerShape(LokalRadius.Md))
                                        )
                                        Column {
                                            Text("Lokal Native 3.3.0", style = MaterialTheme.typography.titleLarge, color = palette.textPrimary)
                                            Text(
                                                "Rust Core ${if (LokalCoreBridge.isNativeLoaded) LokalCoreBridge.nativeVersion() else "ready"} · Jetpack Compose + Media3",
                                                fontSize = LokalType.Small,
                                                color = palette.textSecondary
                                            )
                                        }
                                    }
                                    Text(
                                        "1:1 Lokal Studio Acoustic Design System: Cal Sans + DM Mono typography, 6 themes, Apple Cover Flow, Tablet Split-Stage, High-Chroma Atmospheric Blur, Rotating CD, Space Mode lyrics, unbounded Rust SQLite library, and honest signal path transparency.",
                                        fontSize = LokalType.Body,
                                        color = palette.textSecondary
                                    )
                                    Text("License: GPL-3.0 · Package: com.lokal.music.native", fontFamily = DMMonoFontFamily, fontSize = LokalType.Small, color = palette.textMuted)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SectionEyebrow(label: String) {
    val palette = LocalLokalPalette.current
    Text(
        text = label,
        fontFamily = DMMonoFontFamily,
        fontSize = LokalType.Caption,
        fontWeight = FontWeight.Medium,
        color = palette.textSecondary
    )
}

@Composable
internal fun SettingsToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    val palette = LocalLokalPalette.current
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
            Text(title, fontSize = LokalType.BodyLarge, fontWeight = FontWeight.Medium, color = palette.textPrimary)
            Text(subtitle, fontSize = LokalType.Small, color = palette.textSecondary)
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedTrackColor = palette.accent,
                checkedThumbColor = palette.onAccent
            )
        )
    }
}

@Composable
private fun <T> SettingsPillChoiceRow(
    title: String,
    subtitle: String,
    options: List<Pair<T, String>>,
    selected: T,
    onSelect: (T) -> Unit
) {
    val palette = LocalLokalPalette.current
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Column {
            Text(title, fontSize = LokalType.BodyLarge, fontWeight = FontWeight.Medium, color = palette.textPrimary)
            Text(subtitle, fontSize = LokalType.Small, color = palette.textSecondary)
        }
        Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            options.forEach { (value, label) ->
                val active = value == selected
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(if (active) palette.accent else palette.surfaceElevated)
                        .clickable { onSelect(value) }
                        .padding(horizontal = 13.dp, vertical = 7.dp)
                ) {
                    Text(
                        label,
                        fontSize = LokalType.Small,
                        fontWeight = FontWeight.Medium,
                        color = if (active) palette.onAccent else palette.textSecondary
                    )
                }
            }
        }
    }
}
