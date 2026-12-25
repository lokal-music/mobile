package com.lokal.music.nativeapp.ui.screens

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.lokal.music.nativeapp.audio.LokalUiState
import com.lokal.music.nativeapp.audio.PlayerController
import com.lokal.music.nativeapp.model.MilestoneRecord
import com.lokal.music.nativeapp.model.RecapStats
import com.lokal.music.nativeapp.model.splitArtistCredits
import com.lokal.music.nativeapp.ui.components.LokalGlassCircleButton
import com.lokal.music.nativeapp.ui.components.TrackArtwork
import com.lokal.music.nativeapp.ui.components.TrackRow
import com.lokal.music.nativeapp.ui.theme.DMMonoFontFamily
import com.lokal.music.nativeapp.ui.theme.LocalLokalPalette
import com.lokal.music.nativeapp.ui.theme.LokalRadius
import com.lokal.music.nativeapp.ui.theme.LokalType
import com.lokal.music.nativeapp.ui.theme.lokalSurface
import java.io.File
import java.text.NumberFormat
import kotlin.math.roundToInt

private enum class YouPeriod(val label: String) {
    WEEK("Week"),
    MONTH("Month"),
    YEAR("Year")
}

private fun formatCount(n: Long): String = NumberFormat.getIntegerInstance().format(n)

private fun safeMinutes(v: Double): Long = if (v.isFinite()) v.roundToInt().toLong() else 0L

private fun formatHour(hour: Int?): String {
    if (hour == null) return "—"
    val h12 = when {
        hour == 0 -> 12
        hour > 12 -> hour - 12
        else -> hour
    }
    val suffix = if (hour < 12) "AM" else "PM"
    return "$h12 $suffix"
}

/**
 * 1:1 port of Flutter's `KonnektedYou` (`konnekted_you.dart`), keeping the top-right
 * Settings wheel and omitting Flutter's bottom More/Settings links as requested.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun YouRecapScreen(
    state: LokalUiState,
    controller: PlayerController,
    onOpenSettings: () -> Unit,
    onOpenAccounts: () -> Unit = onOpenSettings
) {
    val palette = LocalLokalPalette.current
    val context = LocalContext.current
    var statsPeriod by remember { mutableStateOf(YouPeriod.WEEK) }
    var showEditProfile by remember { mutableStateOf(false) }
    var showHistorySheet by remember { mutableStateOf(false) }
    var showMilestonesSheet by remember { mutableStateOf(false) }
    var storyPeriod by remember { mutableStateOf<YouPeriod?>(null) }

    val summary = state.recapSummary
    val displayName = remember(state.profileName, state.lastFmUsername, state.listenBrainzUsername) {
        when {
            state.profileName.isNotBlank() && state.profileName != "Listener" -> state.profileName
            state.lastFmUsername.isNotBlank() -> state.lastFmUsername
            state.listenBrainzUsername.isNotBlank() -> state.listenBrainzUsername
            else -> "You"
        }
    }
    val initial = displayName.firstOrNull()?.uppercase() ?: "Y"

    val weekMinutes = safeMinutes(summary.week.totalListeningMinutes)
    val statsFor: (YouPeriod) -> RecapStats = { p ->
        when (p) {
            YouPeriod.WEEK -> summary.week
            YouPeriod.MONTH -> summary.month
            YouPeriod.YEAR -> summary.year
        }
    }
    val activeStats = statsFor(statsPeriod)

    val allPlays = summary.allTime.totalPlays.coerceAtLeast(state.recap.totalPlays)
    val allMinutes = summary.allTime.totalListeningMinutes.coerceAtLeast(state.recap.totalListeningMinutes)
    val milestones = remember(allPlays, allMinutes, summary.dayStreak, state.tracks.size) {
        listOf(
            MilestoneRecord("first_100", "100 Plays", "Listen to 100 songs.", allPlays >= 100, "$allPlays / 100"),
            MilestoneRecord("plays_500", "500 Plays", "Listen to 500 songs.", allPlays >= 500, "$allPlays / 500"),
            MilestoneRecord("hrs_10", "10 Hours", "Spend 600 minutes listening.", allMinutes >= 600, "${safeMinutes(allMinutes)} / 600m"),
            MilestoneRecord("streak_7", "7-Day Streak", "Listen 7 days in a row.", summary.dayStreak >= 7, "${summary.dayStreak} / 7d"),
            MilestoneRecord("lib_500", "500 Tracks", "Build a 500-song library.", state.tracks.size >= 500, "${state.tracks.size} / 500"),
            MilestoneRecord("lib_1000", "1K Vault", "Build a 1,000-song library.", state.tracks.size >= 1000, "${state.tracks.size} / 1000")
        )
    }
    val unlockedMilestones = remember(milestones) { milestones.filter { it.unlocked } }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(palette.obsidianBg)
            .verticalScroll(rememberScrollState())
            .padding(bottom = 175.dp)
    ) {
        // 1. _YouHeader (avatar + name + Edit + Settings wheel) + 2 Stat Cards
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 20.dp, end = 16.dp, top = 12.dp)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(44.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .clip(CircleShape)
                        .background(
                            Brush.linearGradient(
                                listOf(palette.accent, palette.accent.copy(alpha = 0.65f))
                            )
                        )
                        .clickable { showEditProfile = true },
                    contentAlignment = Alignment.Center
                ) {
                    val avatarPath = state.profileAvatarPath
                    if (!avatarPath.isNullOrBlank() && File(avatarPath).exists()) {
                        AsyncImage(
                            model = File(avatarPath),
                            contentDescription = "Profile photo",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize()
                        )
                    } else {
                        Text(
                            text = initial,
                            fontSize = 20.sp,
                            fontWeight = FontWeight.Bold,
                            color = palette.onAccent
                        )
                    }
                }

                Text(
                    text = displayName,
                    fontSize = 22.sp,
                    fontWeight = FontWeight.ExtraBold,
                    letterSpacing = (-0.7).sp,
                    color = palette.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )

                LokalGlassCircleButton(
                    icon = Icons.Default.Edit,
                    contentDescription = "Edit profile",
                    onClick = { showEditProfile = true }
                )
                LokalGlassCircleButton(
                    icon = Icons.Default.Settings,
                    contentDescription = "Settings",
                    onClick = onOpenSettings
                )
            }

            Spacer(Modifier.height(16.dp))

            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                YouHeaderStatCard(
                    value = formatCount(weekMinutes),
                    label = "MINUTES THIS WEEK",
                    modifier = Modifier.weight(1f)
                )
                YouHeaderStatCard(
                    value = formatCount(summary.dayStreak.toLong()),
                    label = "DAY STREAK",
                    modifier = Modifier.weight(1f)
                )
            }
        }

        // 2. Period story cards (Week / Month / Year — no redundant RECAP header/subtitle)
        Spacer(Modifier.height(14.dp))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            YouPeriod.entries.forEach { period ->
                val stats = statsFor(period)
                val rawArtistName = stats.topArtists.firstOrNull()?.artist.orEmpty()
                val primaryArtist = remember(rawArtistName) {
                    splitArtistCredits(rawArtistName).firstOrNull().orEmpty()
                }
                LaunchedEffect(primaryArtist) {
                    if (primaryArtist.isNotBlank()) {
                        controller.resolveArtistPortrait(primaryArtist)
                    }
                }
                val portraitUrl = state.artistPortraits[primaryArtist.lowercase()]
                val localFallback = remember(primaryArtist, rawArtistName, state.tracks) {
                    if (primaryArtist.isBlank()) null
                    else state.tracks.firstOrNull {
                        (it.artist.equals(rawArtistName, ignoreCase = true) ||
                            it.artist.contains(primaryArtist, ignoreCase = true)) &&
                            !it.artworkUri.isNullOrBlank()
                    }?.artworkUri
                }
                YouRecapStoryCard(
                    label = period.label.uppercase(),
                    recap = stats,
                    artistArt = portraitUrl ?: localFallback,
                    onClick = { storyPeriod = period }
                )
            }
        }

        // 4. STATS section with Week | Month | Year segmented toggle
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 24.dp, end = 16.dp, top = 22.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = "STATS",
                fontFamily = DMMonoFontFamily,
                fontSize = 11.sp,
                letterSpacing = 1.sp,
                fontWeight = FontWeight.Medium,
                color = palette.textSecondary
            )
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .background(palette.surfaceCard)
                    .border(1.dp, palette.border, RoundedCornerShape(50))
                    .padding(3.dp),
                horizontalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                YouPeriod.entries.forEach { p ->
                    val active = p == statsPeriod
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .background(if (active) palette.accent else Color.Transparent)
                            .clickable { statsPeriod = p }
                            .padding(horizontal = 11.dp, vertical = 5.dp)
                    ) {
                        Text(
                            text = p.label,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = if (active) palette.onAccent else palette.textSecondary
                        )
                    }
                }
            }
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .lokalSurface(cornerRadius = 20.dp)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 16.dp)
            ) {
                YouStatFigure(formatCount(safeMinutes(activeStats.totalListeningMinutes)), "MINUTES", Modifier.weight(1f))
                YouStatFigure(formatCount(activeStats.totalPlays), "PLAYS", Modifier.weight(1f))
                YouStatFigure(formatHour(activeStats.peakHour), "PEAK HOUR", Modifier.weight(1f))
            }

            if (activeStats.totalPlays == 0L) {
                Text(
                    text = "Your top artists and songs show up here once you’ve played some music.",
                    fontSize = 13.sp,
                    color = palette.textSecondary,
                    modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 16.dp)
                )
            } else {
                if (activeStats.topArtists.isNotEmpty()) {
                    YouTopList(
                        title = "TOP ARTISTS",
                        rows = activeStats.topArtists.take(3).map { it.artist to "${formatCount(it.playCount)} plays" }
                    )
                }
                if (activeStats.topTracks.isNotEmpty()) {
                    YouTopList(
                        title = "TOP SONGS",
                        rows = activeStats.topTracks.take(3).map { it.title to it.artist }
                    )
                }
                if (activeStats.topAlbums.isNotEmpty()) {
                    YouTopList(
                        title = "TOP ALBUMS",
                        rows = activeStats.topAlbums.take(3).map { it.album to it.artist }
                    )
                }
            }

            HorizontalDivider(color = palette.border)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { showHistorySheet = true }
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Icon(Icons.Default.History, null, tint = palette.accent, modifier = Modifier.size(21.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text("Full history", fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = palette.textPrimary)
                    Text("Every song you’ve played, newest first.", fontSize = 12.sp, color = palette.textSecondary)
                }
                Icon(Icons.Default.ChevronRight, null, tint = palette.textMuted, modifier = Modifier.size(20.dp))
            }
        }

        // 5. MILESTONES section
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 24.dp, end = 16.dp, top = 22.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = "MILESTONES",
                fontFamily = DMMonoFontFamily,
                fontSize = 11.sp,
                letterSpacing = 1.sp,
                color = palette.textSecondary
            )
            Text(
                text = "SEE ALL",
                fontFamily = DMMonoFontFamily,
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                color = palette.accent,
                modifier = Modifier
                    .clickable { showMilestonesSheet = true }
                    .padding(horizontal = 8.dp, vertical = 4.dp)
            )
        }

        if (unlockedMilestones.isEmpty()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
                    .lokalSurface(cornerRadius = 20.dp)
                    .clickable { showMilestonesSheet = true }
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Icon(Icons.Default.EmojiEvents, null, tint = palette.accent, modifier = Modifier.size(22.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text("No badges yet", fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = palette.textPrimary)
                    Text("Your first one unlocks at 100 songs.", fontSize = 12.sp, color = palette.textSecondary)
                }
                Icon(Icons.Default.ChevronRight, null, tint = palette.textMuted, modifier = Modifier.size(20.dp))
            }
        } else {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                unlockedMilestones.forEach { m ->
                    Column(
                        modifier = Modifier
                            .width(78.dp)
                            .clickable { showMilestonesSheet = true },
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Box(
                            modifier = Modifier
                                .size(60.dp)
                                .clip(CircleShape)
                                .background(palette.accent.copy(alpha = 0.20f))
                                .border(1.dp, palette.accent.copy(alpha = 0.40f), CircleShape),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(Icons.Default.EmojiEvents, null, tint = palette.accent, modifier = Modifier.size(26.dp))
                        }
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = m.title,
                            fontSize = 11.sp,
                            color = palette.textSecondary,
                            textAlign = TextAlign.Center,
                            maxLines = 2
                        )
                    }
                }
            }
        }

        // 6. ACCOUNTS status chips (NO bottom More/Settings links — Settings stays in top wheel!)
        YouSectionLabel("ACCOUNTS")
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                YouAccountChip("Last.fm", state.lastFmConnected, onOpenAccounts, modifier = Modifier.weight(1f))
                YouAccountChip("ListenBrainz", state.listenBrainzConnected, onOpenAccounts, modifier = Modifier.weight(1f))
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                YouAccountChip("YouTube", state.youtubeMusicConnected, onOpenAccounts, modifier = Modifier.weight(1f))
                YouAccountChip("Spotify", state.spotifyConnected, onOpenAccounts, modifier = Modifier.weight(1f))
            }
        }
    }

    // Edit Profile Sheet
    if (showEditProfile) {
        var nameDraft by remember(state.profileName) { mutableStateOf(state.profileName) }
        var pickedAvatar by remember(state.profileAvatarPath) { mutableStateOf(state.profileAvatarPath) }
        val photoPicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
            if (uri != null) {
                try {
                    val dest = File(context.filesDir, "you_avatar_${System.currentTimeMillis()}.jpg")
                    context.contentResolver.openInputStream(uri)?.use { inp ->
                        dest.outputStream().use { out -> inp.copyTo(out) }
                    }
                    pickedAvatar = dest.absolutePath
                } catch (_: Throwable) {}
            }
        }
        ModalBottomSheet(
            onDismissRequest = { showEditProfile = false },
            containerColor = palette.surfaceElevated
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp)
                    .padding(bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text("Edit profile", fontSize = 22.sp, fontWeight = FontWeight.Bold, color = palette.textPrimary)
                Text("This profile belongs to your phone. Linked accounts are not renamed.", fontSize = 13.sp, color = palette.textSecondary)
                Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                    Box(
                        modifier = Modifier
                            .size(84.dp)
                            .clip(CircleShape)
                            .background(palette.accent),
                        contentAlignment = Alignment.Center
                    ) {
                        if (!pickedAvatar.isNullOrBlank() && File(pickedAvatar!!).exists()) {
                            AsyncImage(model = File(pickedAvatar!!), contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                        } else {
                            Text(nameDraft.ifBlank { "Y" }.first().uppercase(), fontSize = 32.sp, fontWeight = FontWeight.Bold, color = palette.onAccent)
                        }
                    }
                }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
                    TextButton(onClick = { photoPicker.launch("image/*") }) { Text("Choose photo", color = palette.accent) }
                    if (pickedAvatar != null) {
                        TextButton(onClick = { pickedAvatar = null }) { Text("Reset photo", color = palette.textSecondary) }
                    }
                }
                OutlinedTextField(
                    value = nameDraft,
                    onValueChange = { nameDraft = it.take(40) },
                    label = { Text("Display name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    TextButton(onClick = { showEditProfile = false }) { Text("Cancel", color = palette.textSecondary) }
                    Spacer(Modifier.width(8.dp))
                    Button(
                        onClick = {
                            controller.updateProfile(nameDraft, pickedAvatar)
                            showEditProfile = false
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = palette.accent, contentColor = palette.onAccent)
                    ) { Text("Save profile") }
                }
            }
        }
    }

    // Recap Story Sheet
    storyPeriod?.let { p ->
        val s = statsFor(p)
        ModalBottomSheet(
            onDismissRequest = { storyPeriod = null },
            containerColor = palette.surfaceElevated
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp)
                    .padding(bottom = 32.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Text("${p.label.uppercase()} RECAP", fontFamily = DMMonoFontFamily, fontSize = 11.sp, color = palette.accent, letterSpacing = 1.2.sp)
                Text(
                    "${formatCount(safeMinutes(s.totalListeningMinutes))} minutes",
                    fontSize = 30.sp,
                    fontWeight = FontWeight.ExtraBold,
                    color = palette.textPrimary
                )
                Text("${formatCount(s.totalPlays)} plays · ${s.uniqueArtists} artists · Peak ${formatHour(s.peakHour)}", fontSize = 13.sp, color = palette.textSecondary)
                if (s.topArtists.isNotEmpty()) {
                    YouTopList("TOP ARTISTS", s.topArtists.take(5).map { it.artist to "${it.playCount} plays" })
                }
                if (s.topTracks.isNotEmpty()) {
                    YouTopList("TOP SONGS", s.topTracks.take(5).map { it.title to it.artist })
                }
            }
        }
    }

    // Full History Sheet (chronological play_history including migrated Flutter history)
    if (showHistorySheet) {
        LaunchedEffect(Unit) {
            controller.loadFullPlayHistory()
        }
        val trackMap = remember(state.tracks) { state.tracks.associateBy { it.id } }
        val dateFmt = remember { java.text.SimpleDateFormat("MMM d · HH:mm", java.util.Locale.getDefault()) }
        ModalBottomSheet(
            onDismissRequest = { showHistorySheet = false },
            containerColor = palette.surfaceElevated
        ) {
            Column(modifier = Modifier.fillMaxWidth().fillMaxHeight(0.78f)) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Full history", fontSize = 20.sp, fontWeight = FontWeight.Bold, color = palette.textPrimary)
                    Text(
                        "${state.fullPlayHistory.size} plays",
                        fontFamily = DMMonoFontFamily,
                        fontSize = 11.sp,
                        color = palette.textSecondary
                    )
                }
                if (state.fullPlayHistory.isEmpty()) {
                    LazyColumn(contentPadding = PaddingValues(bottom = 28.dp)) {
                        itemsIndexed(state.recentlyPlayed, key = { idx, tr -> "${idx}_${tr.id}" }) { idx, tr ->
                            TrackRow(
                                track = tr,
                                isActive = state.currentTrack?.id == tr.id,
                                isPlaying = state.isPlaying,
                                onClick = { controller.playQueue(state.recentlyPlayed, idx, source = "History") },
                                onToggleLike = { controller.toggleLike(tr.id) },
                                onPlayNext = { controller.playNext(tr) },
                                onAddToQueue = { controller.addToQueue(tr) },
                                onAddToPlaylist = {}
                            )
                        }
                    }
                } else {
                    LazyColumn(contentPadding = PaddingValues(bottom = 28.dp)) {
                        itemsIndexed(state.fullPlayHistory, key = { _, e -> "hist_${e.id}" }) { _, entry ->
                            val local = trackMap[entry.trackId]
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        if (local != null) {
                                            controller.playQueue(listOf(local), 0, source = "History")
                                        }
                                    }
                                    .padding(horizontal = 18.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                TrackArtwork(
                                    artworkUri = local?.artworkUri ?: entry.artworkUri,
                                    size = 44.dp,
                                    cornerRadius = 8.dp,
                                    seed = "${entry.artist}:${entry.title}"
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(entry.title, fontSize = LokalType.BodyLarge, fontWeight = FontWeight.SemiBold, color = palette.textPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(
                                        buildString {
                                            append(entry.artist)
                                            if (entry.album.isNotBlank()) append(" · ${entry.album}")
                                        },
                                        fontSize = LokalType.Small,
                                        color = palette.textSecondary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                Text(
                                    dateFmt.format(java.util.Date(entry.playedAt)),
                                    fontFamily = DMMonoFontFamily,
                                    fontSize = 10.sp,
                                    color = palette.textMuted
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    // All Milestones Sheet
    if (showMilestonesSheet) {
        ModalBottomSheet(
            onDismissRequest = { showMilestonesSheet = false },
            containerColor = palette.surfaceElevated
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text("Milestones", fontSize = 22.sp, fontWeight = FontWeight.Bold, color = palette.textPrimary)
                milestones.forEach { m ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .lokalSurface(cornerRadius = 16.dp, highlightAccent = m.unlocked)
                            .padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Icon(
                            Icons.Default.EmojiEvents,
                            null,
                            tint = if (m.unlocked) palette.accent else palette.textMuted,
                            modifier = Modifier.size(24.dp)
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(m.title, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = palette.textPrimary)
                            Text(m.detail, fontSize = 12.sp, color = palette.textSecondary)
                        }
                        Text(m.progressText, fontFamily = DMMonoFontFamily, fontSize = 11.sp, color = if (m.unlocked) palette.accent else palette.textMuted)
                    }
                }
            }
        }
    }

}

@Composable
private fun YouSectionLabel(text: String) {
    val palette = LocalLokalPalette.current
    Text(
        text = text.uppercase(),
        fontFamily = DMMonoFontFamily,
        fontSize = 11.sp,
        letterSpacing = 1.sp,
        fontWeight = FontWeight.Medium,
        color = palette.textSecondary,
        modifier = Modifier.padding(start = 24.dp, end = 16.dp, top = 22.dp, bottom = 10.dp)
    )
}

@Composable
private fun YouHeaderStatCard(value: String, label: String, modifier: Modifier = Modifier) {
    val palette = LocalLokalPalette.current
    Column(
        modifier = modifier
            .lokalSurface(cornerRadius = 18.dp)
            .padding(horizontal = 14.dp, vertical = 12.dp)
    ) {
        Text(value, fontSize = 24.sp, fontWeight = FontWeight.Bold, color = palette.textPrimary)
        Spacer(Modifier.height(2.dp))
        Text(label, fontFamily = DMMonoFontFamily, fontSize = 10.sp, letterSpacing = 0.8.sp, color = palette.textSecondary)
    }
}

@Composable
private fun YouRecapStoryCard(
    label: String,
    recap: RecapStats,
    artistArt: String?,
    onClick: () -> Unit
) {
    val palette = LocalLokalPalette.current
    val has = recap.totalPlays > 0L
    val headline = if (has) "${formatCount(safeMinutes(recap.totalListeningMinutes))} min" else "Nothing yet"
    val detail = if (has) recap.topArtists.firstOrNull()?.artist ?: "${formatCount(recap.totalPlays)} plays" else "Play a few songs"
    val hasArt = !artistArt.isNullOrBlank()
    val fg = if (hasArt) Color.White else palette.textPrimary
    val sub = if (hasArt) Color.White.copy(alpha = 0.84f) else palette.textSecondary
    val acc = if (hasArt) Color.White else palette.accent

    Box(
        modifier = Modifier
            .width(156.dp)
            .height(136.dp)
            .lokalSurface(cornerRadius = 20.dp)
            .clickable(onClick = onClick)
    ) {
        if (hasArt) {
            AsyncImage(
                model = artistArt,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            0.0f to Color(0x87000000),
                            0.4f to Color(0x6A000000),
                            1.0f to Color(0xE0000000)
                        )
                    )
            )
        }
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(14.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(label, fontFamily = DMMonoFontFamily, fontSize = 11.sp, fontWeight = FontWeight.Bold, color = acc, letterSpacing = 0.8.sp)
                Icon(Icons.Default.PlayCircle, null, tint = acc, modifier = Modifier.size(20.dp))
            }
            Spacer(Modifier.weight(1f))
            Text(headline, fontSize = 20.sp, fontWeight = FontWeight.Bold, color = fg, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.height(2.dp))
            Text(detail, fontSize = 12.sp, color = sub, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun YouStatFigure(value: String, label: String, modifier: Modifier = Modifier) {
    val palette = LocalLokalPalette.current
    Column(modifier = modifier) {
        Text(value, fontSize = 22.sp, fontWeight = FontWeight.Bold, color = palette.textPrimary, maxLines = 1)
        Spacer(Modifier.height(2.dp))
        Text(label, fontFamily = DMMonoFontFamily, fontSize = 10.sp, color = palette.textSecondary, letterSpacing = 0.7.sp)
    }
}

@Composable
private fun YouTopList(title: String, rows: List<Pair<String, String>>) {
    val palette = LocalLokalPalette.current
    Column(modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 14.dp)) {
        Text(title, fontFamily = DMMonoFontFamily, fontSize = 10.sp, color = palette.textSecondary, letterSpacing = 0.8.sp)
        Spacer(Modifier.height(6.dp))
        rows.forEachIndexed { i, (main, right) ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 3.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    "${i + 1}",
                    fontFamily = DMMonoFontFamily,
                    fontSize = 12.sp,
                    color = palette.accent,
                    modifier = Modifier.width(22.dp)
                )
                Text(
                    main,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = palette.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    right,
                    fontSize = 12.sp,
                    color = palette.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun YouAccountChip(label: String, connected: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val palette = LocalLokalPalette.current
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(50))
            .background(palette.surfaceCard)
            .border(1.dp, if (connected) palette.accent.copy(alpha = 0.40f) else palette.border, RoundedCornerShape(50))
            .clickable(onClick = onClick)
            .padding(start = 12.dp, end = 12.dp, top = 10.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(7.dp)
    ) {
        Box(
            modifier = Modifier
                .size(8.dp)
                .clip(CircleShape)
                .background(if (connected) palette.accent else palette.textMuted)
        )
        Text(
            label,
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold,
            color = palette.textPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f, fill = false)
        )
        Text(
            if (connected) "ON" else "CONNECT",
            fontFamily = DMMonoFontFamily,
            fontSize = 9.sp,
            color = if (connected) palette.accent else palette.textSecondary,
            letterSpacing = 0.5.sp,
            maxLines = 1
        )
    }
}
