package com.lokal.music.nativeapp.ui.screens

import com.lokal.music.nativeapp.ui.theme.LokalType
import com.lokal.music.nativeapp.ui.theme.LokalRadius
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.zIndex
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import com.lokal.music.nativeapp.R
import com.lokal.music.nativeapp.audio.LokalUiState
import com.lokal.music.nativeapp.model.*
import com.lokal.music.nativeapp.ui.components.AppleCoverFlow
import com.lokal.music.nativeapp.ui.components.LokalGlassCircleButton
import com.lokal.music.nativeapp.ui.components.LokalHomeModePill
import com.lokal.music.nativeapp.ui.components.TrackArtwork
import com.lokal.music.nativeapp.ui.components.TrackRow
import com.lokal.music.nativeapp.ui.theme.DMMonoFontFamily
import com.lokal.music.nativeapp.ui.theme.LocalLokalPalette
import com.lokal.music.nativeapp.ui.theme.lokalSurface
import com.lokal.music.nativeapp.ui.theme.lokalSurface2
import java.util.Calendar
import kotlin.math.abs

private enum class LocalShelfTab(val label: String) {
    MIXES("Made for You"),
    ROTATION("Heavy Rotation"),
    RECENT("Recently Added")
}

/**
 * The Spotify / YouTube Music / Last.fm / ListenBrainz shelves currently render the same local
 * smart mixes under a provider label (core.smartMixes() knows nothing about those services).
 * Hidden until each shelf is fed by its own provider data, so the UI does not claim otherwise.
 */
private const val PROVIDER_SHELVES_HAVE_REAL_DATA = false

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun HomeScreen(
    state: LokalUiState,
    homeMode: HomeMode,
    onChangeHomeMode: (HomeMode) -> Unit,
    onScanLibrary: () -> Unit,
    onOpenSettings: (SettingsCategory) -> Unit,
    onPlayTracks: (List<Track>, Int, String) -> Unit,
    onSmartShuffle: (List<Track>, String) -> Unit,
    onToggleLike: (String) -> Unit,
    onPlayNext: (Track) -> Unit,
    onAddToQueue: (Track) -> Unit,
    onAddToPlaylist: (Track) -> Unit,
    onOpenAlbum: (String) -> Unit,
    onToggleDiscoveryProvider: (String) -> Unit,
    onToggleDiscoveryShelf: (String) -> Unit,
    onMoveDiscoveryShelf: (Int, Int) -> Unit = { _, _ -> },
    onToggleFollowArtist: (String) -> Unit,
    onUpdateFlowConfig: (FlowConfig) -> Unit,
    onSaveFlowPlaylist: (String, List<Track>) -> Unit,
    onRefreshHome: () -> Unit = {}
) {
    val palette = LocalLokalPalette.current
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    var localShelf by remember { mutableStateOf(LocalShelfTab.MIXES) }
    var selectedProvider by remember { mutableStateOf(DiscoveryProviderId.ALL) }
    var customizeOpen by remember { mutableStateOf(false) }
    var flowSeedNonce by remember { mutableIntStateOf(0) }
    var discoveryRefreshNonce by remember { mutableIntStateOf(0) }
    var isRefreshing by remember { mutableStateOf(false) }

    val greeting = remember {
        when (Calendar.getInstance().get(Calendar.HOUR_OF_DAY)) {
            in 5..11 -> "Good morning"
            in 12..17 -> "Good afternoon"
            else -> "Good evening"
        }
    }

    val coverFlowAlbums = remember(state.tracks) {
        val map = LinkedHashMap<String, MutableList<Track>>()
        state.tracks.forEach { t ->
            val key = "${t.album.ifBlank { "Unknown Album" }}__${t.artist.ifBlank { "Unknown Artist" }}"
            map.getOrPut(key) { mutableListOf() }.add(t)
        }
        map.entries.map { (key, list) ->
            val first = list.first()
            CoverFlowAlbum(
                key = key,
                album = first.album.ifBlank { "Unknown Album" },
                artist = first.artist.ifBlank { "Unknown Artist" },
                year = first.year,
                artworkUri = list.firstOrNull { !it.artworkUri.isNullOrBlank() }?.artworkUri,
                tracks = list,
                specSummary = formatTrackSpec(first)
            )
        }
    }

    val heavyRotation = remember(state.tracks, state.recentlyPlayed) {
        val byPlays = state.tracks.sortedByDescending { it.playCount }.take(8)
        if (byPlays.any { it.playCount > 0 }) byPlays else state.recentlyPlayed.ifEmpty { state.tracks.take(8) }
    }

    val recentlyAdded = remember(state.tracks) {
        state.tracks.sortedByDescending { it.addedAt }.take(8)
    }

    val allGenres = remember(state.tracks) {
        state.tracks.map { it.genre.trim() }.filter { it.isNotBlank() }.distinct().sorted()
    }

    val flowQueue = remember(state.tracks, state.flowConfig, flowSeedNonce) {
        buildFlowQueue(state.tracks, state.flowConfig, flowSeedNonce).take(10)
    }

    val uniqueArtists = remember(state.tracks) {
        state.tracks
            .groupBy { it.artist.ifBlank { "Unknown Artist" } }
            .entries
            .map { (artist, list) ->
                Triple(artist, list.firstOrNull { !it.artworkUri.isNullOrBlank() }?.artworkUri, list)
            }
            .sortedByDescending { it.third.size }
    }

    val homeListContent: @Composable () -> Unit = {
    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(palette.obsidianBg),
        contentPadding = PaddingValues(bottom = 175.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp)
    ) {
        // 1:1 Flutter KonnektedHomeTopBar: Logo + Floating Glass Mode Capsule + Circular Glass Settings Wheel
        item {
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
                    Image(
                        painter = painterResource(id = R.drawable.lokal_icon),
                        contentDescription = "Lokal",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .size(32.dp)
                            .clip(RoundedCornerShape(LokalRadius.Sm))
                            .clickable { onOpenSettings(SettingsCategory.APPEARANCE) }
                    )

                    Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                        LokalHomeModePill(
                            selected = homeMode,
                            onSelect = onChangeHomeMode
                        )
                    }

                    LokalGlassCircleButton(
                        icon = Icons.Default.Settings,
                        contentDescription = "Settings",
                        onClick = { onOpenSettings(SettingsCategory.APPEARANCE) }
                    )
                }

                Spacer(Modifier.height(14.dp))

                Text(
                    text = greeting,
                    style = MaterialTheme.typography.headlineLarge,
                    fontSize = 32.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = (-0.7).sp,
                    color = palette.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = when (homeMode) {
                        HomeMode.LOCAL -> if (state.tracks.isEmpty()) "Add local music to start listening." else "${state.tracks.size} songs in your library"
                        HomeMode.DISCOVERY -> "Fresh picks from your connected sources."
                        HomeMode.FLOW -> "Endless tailored queue tuned to your taste."
                    },
                    fontSize = 14.sp,
                    color = palette.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        // ===================== LOCAL MODE =====================
        if (homeMode == HomeMode.LOCAL) {
            if (state.tracks.isEmpty()) {
                item {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 18.dp)
                            .lokalSurface(cornerRadius = LokalRadius.Xl, highlightAccent = true)
                            .padding(22.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.LibraryMusic,
                            contentDescription = null,
                            tint = palette.accent,
                            modifier = Modifier.size(28.dp)
                        )
                        Text(
                            text = "Scan Your Local Library",
                            style = MaterialTheme.typography.headlineMedium,
                            color = palette.textPrimary
                        )
                        Text(
                            text = "Index FLAC, ALAC, WAV, MP3 & AAC tracks into the unbounded Rust SQLite library to populate Cover Flow and Personal Mixes.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = palette.textSecondary
                        )
                        Button(
                            onClick = onScanLibrary,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = palette.accent,
                                contentColor = palette.onAccent
                            ),
                            shape = RoundedCornerShape(50)
                        ) {
                            Icon(Icons.Default.Refresh, null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(if (state.isScanning) "Scanning…" else "Scan Local Music", fontWeight = FontWeight.SemiBold)
                        }
                        state.scanStatus?.let {
                            Text(it, fontSize = LokalType.Small, color = palette.secondaryAccent)
                        }
                    }
                }
            } else {
                // 1:1 Unboxed Apple Cover Flow (edge-to-edge, NO outer card, NO Play/Scrubber/Shuffle buttons)
                item {
                    AppleCoverFlow(
                        albums = coverFlowAlbums,
                        onPlayAlbum = { album ->
                            onPlayTracks(album.tracks, 0, album.album)
                        },
                        onPlayTrackFromAlbum = { track, albumTracks, albumName ->
                            val idx = albumTracks.indexOfFirst { it.id == track.id }.coerceAtLeast(0)
                            onPlayTracks(albumTracks, idx, albumName)
                        },
                        onSelectAlbum = { album -> onOpenAlbum(album.album) }
                    )
                }

                // Underlined Made for You | Heavy Rotation | Recently Added shelf
                item {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 18.dp)
                    ) {
                        HorizontalDivider(color = palette.border)
                        Spacer(Modifier.height(14.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(18.dp),
                                modifier = Modifier.horizontalScroll(rememberScrollState())
                            ) {
                                LocalShelfTab.entries.forEach { tab ->
                                    val active = localShelf == tab
                                    Column(
                                        modifier = Modifier.clickable { localShelf = tab },
                                        horizontalAlignment = Alignment.CenterHorizontally
                                    ) {
                                        Text(
                                            text = tab.label,
                                            fontSize = LokalType.BodyLarge,
                                            fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
                                            color = if (active) palette.textPrimary else palette.textSecondary
                                        )
                                        Spacer(Modifier.height(6.dp))
                                        Box(
                                            modifier = Modifier
                                                .width(if (active) 48.dp else 0.dp)
                                                .height(2.dp)
                                                .clip(CircleShape)
                                                .background(if (active) palette.accent else Color.Transparent)
                                        )
                                    }
                                }
                            }
                            if (localShelf != LocalShelfTab.MIXES) {
                                Text(
                                    text = "Play all",
                                    fontSize = LokalType.Small,
                                    fontWeight = FontWeight.Medium,
                                    color = palette.accent,
                                    modifier = Modifier.clickable {
                                        val list = if (localShelf == LocalShelfTab.ROTATION) heavyRotation else recentlyAdded
                                        if (list.isNotEmpty()) onPlayTracks(list, 0, localShelf.label)
                                    }
                                )
                            }
                        }
                    }
                }

                if (localShelf == LocalShelfTab.MIXES) {
                    item {
                        val mixes = state.smartMixes
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 18.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            if (mixes.isEmpty()) {
                                Text(
                                    text = "Play or like a few songs to build personalized local mixes.",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = palette.textSecondary
                                )
                            } else {
                                mixes.chunked(2).forEach { pair ->
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                                    ) {
                                        pair.forEach { mix ->
                                            val lead = mix.tracks.firstOrNull()
                                            Row(
                                                modifier = Modifier
                                                    .weight(1f)
                                                    .clip(RoundedCornerShape(LokalRadius.Md))
                                                    .clickable {
                                                        if (mix.tracks.isNotEmpty()) {
                                                            onPlayTracks(mix.tracks, 0, mix.title)
                                                        }
                                                    }
                                                    .padding(vertical = 4.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                                            ) {
                                                TrackArtwork(
                                                    artworkUri = lead?.artworkUri,
                                                    size = 58.dp,
                                                    cornerRadius = LokalRadius.Sm,
                                                    seed = mix.title
                                                )
                                                Column(modifier = Modifier.weight(1f)) {
                                                    Text(
                                                        text = "${mix.tracks.size} tracks",
                                                        fontFamily = DMMonoFontFamily,
                                                        fontSize = LokalType.Caption,
                                                        color = palette.textSecondary
                                                    )
                                                    Text(
                                                        text = mix.title,
                                                        style = MaterialTheme.typography.titleLarge,
                                                        fontSize = LokalType.Title,
                                                        color = palette.textPrimary,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis
                                                    )
                                                    Text(
                                                        text = mix.subtitle,
                                                        fontSize = LokalType.Small,
                                                        color = palette.textSecondary,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis
                                                    )
                                                }
                                            }
                                        }
                                        if (pair.size == 1) Spacer(Modifier.weight(1f))
                                    }
                                }
                            }
                        }
                    }
                } else {
                    val activeList = if (localShelf == LocalShelfTab.ROTATION) heavyRotation else recentlyAdded
                    itemsIndexed(activeList, key = { _, t -> "${localShelf.name}_${t.id}" }) { idx, track ->
                        Box(modifier = Modifier.padding(horizontal = 10.dp)) {
                            TrackRow(
                                track = track,
                                index = idx,
                                isActive = state.currentTrack?.id == track.id,
                                isPlaying = state.isPlaying,
                                onClick = { onPlayTracks(activeList, idx, localShelf.label) },
                                onToggleLike = { onToggleLike(track.id) },
                                onPlayNext = { onPlayNext(track) },
                                onAddToQueue = { onAddToQueue(track) },
                                onAddToPlaylist = { onAddToPlaylist(track) },
                                onViewAlbum = { onOpenAlbum(it) }
                            )
                        }
                    }
                }
            }
        }

        // ===================== DISCOVERY MODE =====================
        if (homeMode == HomeMode.DISCOVERY) {
            item {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 18.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    // Centered thin frosted-glass Discovery source capsule (long-press a source to customize feed)
                    Box(
                        modifier = Modifier.fillMaxWidth(),
                        contentAlignment = Alignment.Center
                    ) {
                        Row(
                            modifier = Modifier
                                .horizontalScroll(rememberScrollState())
                                .clip(CircleShape)
                                .background(palette.surfaceCard.copy(alpha = 0.72f))
                                .border(1.dp, palette.border, CircleShape)
                                .padding(3.dp),
                            horizontalArrangement = Arrangement.spacedBy(2.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            DiscoverySourceChip(
                                label = DiscoveryProviderId.ALL.label,
                                active = selectedProvider == DiscoveryProviderId.ALL,
                                onClick = { selectedProvider = DiscoveryProviderId.ALL },
                                onLongClick = {
                                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                    customizeOpen = true
                                }
                            )
                            DiscoveryProviderId.configurable
                                .filter { it.id in state.enabledDiscoveryProviders }
                                .forEach { provider ->
                                    DiscoverySourceChip(
                                        label = provider.label,
                                        active = selectedProvider == provider,
                                        onClick = { selectedProvider = provider },
                                        onLongClick = {
                                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                            customizeOpen = true
                                        }
                                    )
                                }
                        }
                    }

                    HorizontalDivider(color = palette.border)
                }
            }

            fun showShelf(shelfId: String, provider: DiscoveryProviderId): Boolean {
                if (provider.id !in state.enabledDiscoveryProviders) return false
                if (shelfId in state.hiddenDiscoveryShelves) return false
                if (selectedProvider != DiscoveryProviderId.ALL && selectedProvider != provider) return false
                return true
            }

            val orderedShelfIds = state.discoveryShelfOrder.ifEmpty { DISCOVERY_SHELVES.map { it.id } }
            orderedShelfIds.forEach { shelfId ->
                when (shelfId) {
                    "spotify_mixed" -> {
                        if (PROVIDER_SHELVES_HAVE_REAL_DATA && showShelf("spotify_mixed", DiscoveryProviderId.SPOTIFY)) {
                            item(key = "shelf_spotify_mixed") {
                                DiscoveryProviderShelf(
                                    title = "Spotify · Mixed for You",
                                    subtitle = if (state.spotifyConnected) {
                                        "Pathfinder session (${state.spotifyUsername.ifBlank { "Connected" }}) · matches local library first"
                                    } else {
                                        "Connect Spotify session in Settings → Accounts to pull personal mixes"
                                    },
                                    connected = state.spotifyConnected,
                                    connectLabel = "Connect Spotify",
                                    mixes = state.smartMixes.take(2),
                                    badgeText = "Spotify",
                                    onConnect = { onOpenSettings(SettingsCategory.ACCOUNTS) },
                                    onPlayMix = { mix -> onPlayTracks(mix.tracks, 0, "Spotify · ${mix.title}") }
                                )
                            }
                        }
                    }

                    "ytm_mixes" -> {
                        if (PROVIDER_SHELVES_HAVE_REAL_DATA && showShelf("ytm_mixes", DiscoveryProviderId.YOUTUBE_MUSIC)) {
                            item(key = "shelf_ytm_mixes") {
                                DiscoveryProviderShelf(
                                    title = "YouTube Music · Personal Mixes",
                                    subtitle = if (state.youtubeMusicConnected) {
                                        "Signed in (${state.youtubeMusicUsername.ifBlank { "Connected" }} · ${state.youtubeMusicResolverClient}) · Quick Picks & Supermix"
                                    } else {
                                        "Sign in with InnerTubeX session for Quick Picks, My Supermix & Music Videos"
                                    },
                                    connected = state.youtubeMusicConnected,
                                    connectLabel = "Sign in to YTM",
                                    mixes = state.smartMixes.reversed().take(2),
                                    badgeText = state.youtubeMusicResolverClient,
                                    onConnect = { onOpenSettings(SettingsCategory.ACCOUNTS) },
                                    onPlayMix = { mix -> onPlayTracks(mix.tracks, 0, "YTM · ${mix.title}") }
                                )
                            }
                        }
                    }

                    "lastfm_picks" -> {
                        if (PROVIDER_SHELVES_HAVE_REAL_DATA && showShelf("lastfm_picks", DiscoveryProviderId.LASTFM)) {
                            item(key = "shelf_lastfm_picks") {
                                DiscoveryProviderShelf(
                                    title = "Last.fm · Taste Matches",
                                    subtitle = if (state.lastFmConnected) {
                                        "Scrobble graph for ${state.lastFmUsername.ifBlank { "Listener" }} · Neighbours & Recommended"
                                    } else {
                                        "Link Last.fm in Settings → Accounts for scrobble-based taste mixes"
                                    },
                                    connected = state.lastFmConnected,
                                    connectLabel = "Link Last.fm",
                                    mixes = state.smartMixes.take(2),
                                    badgeText = "Last.fm",
                                    onConnect = { onOpenSettings(SettingsCategory.ACCOUNTS) },
                                    onPlayMix = { mix -> onPlayTracks(mix.tracks, 0, "Last.fm · ${mix.title}") }
                                )
                            }
                        }
                    }

                    "listenbrainz_jams" -> {
                        if (PROVIDER_SHELVES_HAVE_REAL_DATA && showShelf("listenbrainz_jams", DiscoveryProviderId.LISTENBRAINZ)) {
                            item(key = "shelf_listenbrainz_jams") {
                                DiscoveryProviderShelf(
                                    title = "ListenBrainz · Weekly Jams",
                                    subtitle = if (state.listenBrainzConnected) {
                                        "Open collaborative filtering for ${state.listenBrainzUsername.ifBlank { "Listener" }}"
                                    } else {
                                        "Link ListenBrainz to unlock Weekly Jams & Weekly Exploration"
                                    },
                                    connected = state.listenBrainzConnected,
                                    connectLabel = "Link ListenBrainz",
                                    mixes = state.smartMixes.reversed().take(2),
                                    badgeText = "ListenBrainz",
                                    onConnect = { onOpenSettings(SettingsCategory.ACCOUNTS) },
                                    onPlayMix = { mix -> onPlayTracks(mix.tracks, 0, "ListenBrainz · ${mix.title}") }
                                )
                            }
                        }
                    }

                    "followed_artists" -> {
                        if (showShelf("followed_artists", DiscoveryProviderId.ADDONS_RADIO) && uniqueArtists.isNotEmpty()) {
                            item(key = "shelf_followed_artists") {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 18.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Text(
                                        text = "Followed Artists (${state.followedArtists.size})",
                                        style = MaterialTheme.typography.titleLarge,
                                        color = palette.textPrimary
                                    )
                                    uniqueArtists.take(6).forEach { (artistName, artUri, artistTracks) ->
                                        val following = artistName in state.followedArtists
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(vertical = 6.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.SpaceBetween
                                        ) {
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(11.dp),
                                                modifier = Modifier.weight(1f)
                                            ) {
                                                TrackArtwork(
                                                    artworkUri = artUri,
                                                    size = 42.dp,
                                                    cornerRadius = 50.dp,
                                                    seed = artistName
                                                )
                                                Column(modifier = Modifier.weight(1f)) {
                                                    Text(artistName, fontSize = LokalType.BodyLarge, fontWeight = FontWeight.Medium, color = palette.textPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                                    Text("${artistTracks.size} local tracks", fontSize = LokalType.Small, color = palette.textSecondary)
                                                }
                                            }
                                            Box(
                                                modifier = Modifier
                                                    .clip(RoundedCornerShape(50))
                                                    .background(if (following) palette.surfaceElevated else palette.accent)
                                                    .clickable { onToggleFollowArtist(artistName) }
                                                    .padding(horizontal = 12.dp, vertical = 6.dp)
                                            ) {
                                                Text(
                                                    text = if (following) "Following" else "Follow",
                                                    fontSize = LokalType.Small,
                                                    fontWeight = FontWeight.SemiBold,
                                                    color = if (following) palette.textPrimary else palette.onAccent
                                                )
                                            }
                                        }
                                        HorizontalDivider(color = palette.border)
                                    }
                                }
                            }
                        }
                    }

                    "lossless_radio" -> {
                        if (showShelf("lossless_radio", DiscoveryProviderId.ADDONS_RADIO)) {
                            item(key = "shelf_lossless_radio") {
                                val losslessTracks = remember(state.tracks, discoveryRefreshNonce) {
                                    state.tracks.filter { it.qualityTier.contains("Lossless", ignoreCase = true) }
                                }
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 18.dp)
                                        .lokalSurface(cornerRadius = LokalRadius.Xl)
                                        .padding(16.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Icon(Icons.Default.Radio, null, tint = palette.accent, modifier = Modifier.size(18.dp))
                                        Text("Lossless Vault Radio", style = MaterialTheme.typography.titleLarge, fontSize = LokalType.Title, color = palette.textPrimary)
                                    }
                                    Text(
                                        text = if (losslessTracks.isEmpty()) "No lossless tracks in your library yet." else "Continuous lossless radio seeded from your local FLAC/ALAC masters (${losslessTracks.size} eligible tracks).",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = palette.textSecondary
                                    )
                                    Button(
                                        onClick = { if (losslessTracks.isNotEmpty()) onSmartShuffle(losslessTracks, "Lossless Vault Radio") },
                                        enabled = losslessTracks.isNotEmpty(),
                                        colors = ButtonDefaults.buttonColors(containerColor = palette.accent, contentColor = palette.onAccent),
                                        shape = RoundedCornerShape(50)
                                    ) {
                                        Icon(Icons.Default.PlayArrow, null, modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.width(4.dp))
                                        Text("Start Lossless Radio", fontWeight = FontWeight.SemiBold)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // ===================== FLOW MODE =====================
        if (homeMode == HomeMode.FLOW) {
            item {
                val cfg = state.flowConfig
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 18.dp)
                        .lokalSurface(cornerRadius = LokalRadius.Xl)
                ) {
                    Box(
                        modifier = Modifier
                            .matchParentSize()
                            .background(
                                Brush.linearGradient(
                                    listOf(
                                        Color(0x267C6AFF),
                                        Color(0x1FFF6AA8),
                                        palette.accent.copy(alpha = 0.14f)
                                    )
                                )
                            )
                    )
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(18.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        Column {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp)
                            ) {
                                Icon(Icons.Default.AutoAwesome, null, tint = palette.accent, modifier = Modifier.size(14.dp))
                                Text("Infinite Flow Radio", fontSize = LokalType.Small, fontWeight = FontWeight.Medium, color = palette.accent)
                            }
                            Text(
                                text = cfg.mood.label,
                                style = MaterialTheme.typography.headlineLarge,
                                fontSize = LokalType.DisplayLarge,
                                color = palette.textPrimary
                            )
                        }

                        // Mood Pills
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            FlowMood.entries.forEach { mood ->
                                val active = cfg.mood == mood
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(50))
                                        .background(if (active) palette.textPrimary else palette.surfaceElevated)
                                        .clickable { onUpdateFlowConfig(cfg.copy(mood = mood)) }
                                        .padding(horizontal = 13.dp, vertical = 7.dp)
                                ) {
                                    Text(
                                        text = mood.label,
                                        fontSize = LokalType.Small,
                                        fontWeight = FontWeight.Medium,
                                        color = if (active) palette.obsidianBg else palette.textSecondary
                                    )
                                }
                            }
                        }

                        // Familiar <-> Deep Cuts slider
                        Column {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text("Familiar ↔ Deep Cuts", fontSize = LokalType.Small, color = palette.textSecondary)
                                Text("${cfg.discoveryAxis}%", fontFamily = DMMonoFontFamily, fontSize = LokalType.Small, color = palette.textPrimary)
                            }
                            Slider(
                                value = cfg.discoveryAxis.toFloat(),
                                onValueChange = { onUpdateFlowConfig(cfg.copy(discoveryAxis = it.toInt())) },
                                valueRange = 0f..100f,
                                colors = SliderDefaults.colors(
                                    thumbColor = palette.textPrimary,
                                    activeTrackColor = palette.accent,
                                    inactiveTrackColor = palette.border2
                                )
                            )
                        }

                        // Calm <-> Energetic slider
                        Column {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text("Calm ↔ Energetic", fontSize = LokalType.Small, color = palette.textSecondary)
                                Text("${cfg.energyAxis}%", fontFamily = DMMonoFontFamily, fontSize = LokalType.Small, color = palette.textPrimary)
                            }
                            Slider(
                                value = cfg.energyAxis.toFloat(),
                                onValueChange = { onUpdateFlowConfig(cfg.copy(energyAxis = it.toInt())) },
                                valueRange = 0f..100f,
                                colors = SliderDefaults.colors(
                                    thumbColor = palette.textPrimary,
                                    activeTrackColor = palette.accent,
                                    inactiveTrackColor = palette.border2
                                )
                            )
                        }

                        // Lossless & Hi-Res only toggle
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("Lossless & Hi-Res only", fontSize = LokalType.Body, color = palette.textPrimary)
                            Switch(
                                checked = cfg.losslessOnly,
                                onCheckedChange = { onUpdateFlowConfig(cfg.copy(losslessOnly = it)) },
                                colors = SwitchDefaults.colors(checkedTrackColor = palette.accent, checkedThumbColor = palette.onAccent)
                            )
                        }

                        // Genre Exclusion Chips
                        if (allGenres.isNotEmpty()) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                allGenres.take(12).forEach { genre ->
                                    val excluded = genre in cfg.excludedGenres
                                    Row(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(50))
                                            .background(if (excluded) palette.danger.copy(alpha = 0.16f) else palette.surfaceElevated)
                                            .clickable {
                                                val next = if (excluded) cfg.excludedGenres - genre else cfg.excludedGenres + genre
                                                onUpdateFlowConfig(cfg.copy(excludedGenres = next))
                                            }
                                            .padding(horizontal = 10.dp, vertical = 6.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        Icon(
                                            if (excluded) Icons.Default.Close else Icons.Default.Check,
                                            null,
                                            tint = if (excluded) palette.danger else palette.textSecondary,
                                            modifier = Modifier.size(12.dp)
                                        )
                                        Text(
                                            genre,
                                            fontSize = LokalType.Small,
                                            color = if (excluded) palette.danger else palette.textSecondary
                                        )
                                    }
                                }
                            }
                        }

                        // Start Flow + Refresh + Save Playlist
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Button(
                                onClick = {
                                    if (flowQueue.isNotEmpty()) {
                                        onPlayTracks(flowQueue, 0, "Flow · ${cfg.mood.label}")
                                    }
                                },
                                enabled = flowQueue.isNotEmpty(),
                                colors = ButtonDefaults.buttonColors(containerColor = palette.accent, contentColor = palette.onAccent),
                                shape = RoundedCornerShape(50),
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(Icons.Default.PlayArrow, null, modifier = Modifier.size(17.dp))
                                Spacer(Modifier.width(5.dp))
                                Text("Start Flow", fontWeight = FontWeight.SemiBold)
                            }
                            IconButton(
                                onClick = { flowSeedNonce += 1 },
                                modifier = Modifier
                                    .size(40.dp)
                                    .clip(CircleShape)
                                    .background(palette.surfaceElevated)
                            ) {
                                Icon(Icons.Default.Refresh, "Refresh Flow", tint = palette.textPrimary, modifier = Modifier.size(18.dp))
                            }
                            IconButton(
                                onClick = {
                                    if (flowQueue.isNotEmpty()) {
                                        onSaveFlowPlaylist("Flow · ${cfg.mood.label}", flowQueue)
                                    }
                                },
                                modifier = Modifier
                                    .size(40.dp)
                                    .clip(CircleShape)
                                    .background(palette.surfaceElevated)
                            ) {
                                Icon(Icons.Default.BookmarkAdd, "Save Flow as Playlist", tint = palette.textPrimary, modifier = Modifier.size(18.dp))
                            }
                        }
                    }
                }
            }

            // Generated Flow Queue Header + Rows
            item {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Generated Queue (${flowQueue.size})",
                        fontSize = LokalType.Body,
                        fontWeight = FontWeight.Medium,
                        color = palette.textSecondary
                    )
                    if (state.flowConfig.bannedTrackIds.isNotEmpty()) {
                        Text(
                            text = "Restore ${state.flowConfig.bannedTrackIds.size} banned",
                            fontSize = LokalType.Small,
                            color = palette.accent,
                            modifier = Modifier.clickable {
                                onUpdateFlowConfig(state.flowConfig.copy(bannedTrackIds = emptySet()))
                            }
                        )
                    }
                }
            }

            itemsIndexed(flowQueue, key = { _, t -> "flow_${t.id}" }) { idx, track ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(modifier = Modifier.weight(1f)) {
                        TrackRow(
                            track = track,
                            index = idx,
                            isActive = state.currentTrack?.id == track.id,
                            isPlaying = state.isPlaying,
                            onClick = { onPlayTracks(flowQueue, idx, "Flow · ${state.flowConfig.mood.label}") },
                            onToggleLike = { onToggleLike(track.id) },
                            onPlayNext = { onPlayNext(track) },
                            onAddToQueue = { onAddToQueue(track) },
                            onAddToPlaylist = { onAddToPlaylist(track) }
                        )
                    }
                    IconButton(
                        onClick = {
                            onUpdateFlowConfig(
                                state.flowConfig.copy(bannedTrackIds = state.flowConfig.bannedTrackIds + track.id)
                            )
                        },
                        modifier = Modifier.size(32.dp)
                    ) {
                        Icon(Icons.Default.Block, "Ban from Flow", tint = palette.textMuted, modifier = Modifier.size(15.dp))
                    }
                }
            }
        }
    }
    }

    if (homeMode == HomeMode.LOCAL || homeMode == HomeMode.DISCOVERY) {
        PullToRefreshBox(
            isRefreshing = isRefreshing,
            onRefresh = {
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                isRefreshing = true
                scope.launch {
                    onRefreshHome()
                    discoveryRefreshNonce += 1
                    delay(450)
                    isRefreshing = false
                }
            },
            modifier = Modifier.fillMaxSize()
        ) {
            homeListContent()
        }
    } else {
        homeListContent()
    }

    // Customize Discovery Feed modal sheet (opened by long-pressing a Discovery source chip)
    if (customizeOpen) {
        ModalBottomSheet(
            onDismissRequest = { customizeOpen = false },
            containerColor = palette.surfaceCard,
            dragHandle = { BottomSheetDefaults.DragHandle(color = palette.border2) }
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
                    .padding(bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    "Customize Discovery",
                    style = MaterialTheme.typography.titleLarge,
                    color = palette.textPrimary
                )
                Text(
                    "Choose providers and sections to show in your feed.",
                    fontSize = LokalType.Small,
                    color = palette.textSecondary
                )
                Text(
                    "DISCOVERY PROVIDERS",
                    fontFamily = DMMonoFontFamily,
                    fontSize = LokalType.Caption,
                    color = palette.textSecondary
                )
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    DiscoveryProviderId.configurable.forEach { p ->
                        val enabled = p.id in state.enabledDiscoveryProviders
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .lokalSurface2(cornerRadius = LokalRadius.Md)
                                .clickable {
                                    onToggleDiscoveryProvider(p.id)
                                    if (selectedProvider == p && enabled) {
                                        selectedProvider = DiscoveryProviderId.ALL
                                    }
                                }
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
                                Text(p.label, fontSize = LokalType.Body, fontWeight = FontWeight.Medium, color = palette.textPrimary)
                                Text(p.tagline, fontSize = LokalType.Caption, color = palette.textSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            CheckCircleBadge(checked = enabled)
                        }
                    }
                }
                Text(
                    "SHELF ORDER & VISIBILITY · HOLD HANDLE TO DRAG",
                    fontFamily = DMMonoFontFamily,
                    fontSize = LokalType.Caption,
                    color = palette.textSecondary
                )
                val shelfById = remember { DISCOVERY_SHELVES.associateBy { it.id } }
                val orderedShelves = remember(state.discoveryShelfOrder) {
                    val base = state.discoveryShelfOrder.mapNotNull { shelfById[it] }
                    val missing = DISCOVERY_SHELVES.filter { d -> base.none { it.id == d.id } }
                    base + missing
                }
                val density = LocalDensity.current
                val rowStridePx = with(density) { 54.dp.toPx() }
                var draggedShelfId by remember { mutableStateOf<String?>(null) }
                var dragOffsetY by remember { mutableFloatStateOf(0f) }

                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    orderedShelves.forEachIndexed { idx, shelf ->
                        key(shelf.id) {
                            val visible = shelf.id !in state.hiddenDiscoveryShelves
                            val isDragged = draggedShelfId == shelf.id
                            val currentIdx by rememberUpdatedState(idx)
                            val maxIdx by rememberUpdatedState(orderedShelves.lastIndex)

                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .zIndex(if (isDragged) 2f else 0f)
                                    .graphicsLayer {
                                        translationY = if (isDragged) dragOffsetY else 0f
                                        scaleX = if (isDragged) 1.02f else 1f
                                        scaleY = if (isDragged) 1.02f else 1f
                                        shadowElevation = if (isDragged) 16f else 0f
                                    }
                                    .lokalSurface2(cornerRadius = LokalRadius.Md)
                                    .clickable { onToggleDiscoveryShelf(shelf.id) }
                                    .padding(horizontal = 10.dp, vertical = 7.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(30.dp)
                                        .pointerInput(shelf.id) {
                                            detectDragGesturesAfterLongPress(
                                                onDragStart = {
                                                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                                    draggedShelfId = shelf.id
                                                    dragOffsetY = 0f
                                                },
                                                onDragEnd = {
                                                    draggedShelfId = null
                                                    dragOffsetY = 0f
                                                },
                                                onDragCancel = {
                                                    draggedShelfId = null
                                                    dragOffsetY = 0f
                                                },
                                                onDrag = { change, dragAmount ->
                                                    change.consume()
                                                    dragOffsetY += dragAmount.y
                                                    if (dragOffsetY > rowStridePx * 0.65f && currentIdx < maxIdx) {
                                                        val target = (currentIdx + 1).coerceAtMost(maxIdx)
                                                        onMoveDiscoveryShelf(currentIdx, target)
                                                        dragOffsetY -= rowStridePx
                                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                    } else if (dragOffsetY < -rowStridePx * 0.65f && currentIdx > 0) {
                                                        val target = (currentIdx - 1).coerceAtLeast(0)
                                                        onMoveDiscoveryShelf(currentIdx, target)
                                                        dragOffsetY += rowStridePx
                                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                    }
                                                }
                                            )
                                        },
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        Icons.Default.DragHandle,
                                        contentDescription = "Drag to reorder ${shelf.label}",
                                        tint = if (isDragged) palette.accent else palette.textSecondary,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                                Text(
                                    shelf.label,
                                    fontSize = LokalType.Body,
                                    fontWeight = FontWeight.Medium,
                                    color = palette.textPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                                IconButton(
                                    onClick = { if (idx > 0) onMoveDiscoveryShelf(idx, idx - 1) },
                                    enabled = idx > 0,
                                    modifier = Modifier.size(28.dp)
                                ) {
                                    Icon(
                                        Icons.Default.KeyboardArrowUp,
                                        contentDescription = "Move up",
                                        tint = if (idx > 0) palette.textSecondary else palette.textSecondary.copy(alpha = 0.25f),
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                                IconButton(
                                    onClick = { if (idx < orderedShelves.lastIndex) onMoveDiscoveryShelf(idx, idx + 1) },
                                    enabled = idx < orderedShelves.lastIndex,
                                    modifier = Modifier.size(28.dp)
                                ) {
                                    Icon(
                                        Icons.Default.KeyboardArrowDown,
                                        contentDescription = "Move down",
                                        tint = if (idx < orderedShelves.lastIndex) palette.textSecondary else palette.textSecondary.copy(alpha = 0.25f),
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                                CheckCircleBadge(checked = visible)
                            }
                        }
                    }
                }
                Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterEnd) {
                    TextButton(onClick = { customizeOpen = false }) {
                        Text("Done", color = palette.accent, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun DiscoverySourceChip(
    label: String,
    active: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit
) {
    val palette = LocalLokalPalette.current
    Box(
        modifier = Modifier
            .heightIn(min = 38.dp)
            .clip(CircleShape)
            .background(if (active) palette.accent else Color.Transparent)
            .combinedClickable(
                onClick = onClick,
                onLongClick = onLongClick
            )
            .padding(horizontal = 12.dp, vertical = 6.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold,
            color = if (active) palette.onAccent else palette.textSecondary.copy(alpha = 0.85f),
            maxLines = 1
        )
    }
}

@Composable
private fun FilterPill(
    label: String,
    active: Boolean,
    onClick: () -> Unit
) {
    val palette = LocalLokalPalette.current
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(if (active) palette.accent else palette.surfaceElevated)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 7.dp)
    ) {
        Text(
            text = label,
            fontSize = LokalType.Body,
            fontWeight = FontWeight.Medium,
            color = if (active) palette.onAccent else palette.textPrimary,
            maxLines = 1
        )
    }
}

@Composable
private fun CheckCircleBadge(checked: Boolean) {
    val palette = LocalLokalPalette.current
    Box(
        modifier = Modifier
            .size(20.dp)
            .clip(CircleShape)
            .background(if (checked) palette.accent else palette.border2),
        contentAlignment = Alignment.Center
    ) {
        if (checked) {
            Icon(Icons.Default.Check, null, tint = palette.onAccent, modifier = Modifier.size(13.dp))
        }
    }
}

@Composable
private fun DiscoveryProviderShelf(
    title: String,
    subtitle: String,
    connected: Boolean,
    connectLabel: String,
    mixes: List<SmartMix>,
    badgeText: String,
    onConnect: () -> Unit,
    onPlayMix: (SmartMix) -> Unit
) {
    val palette = LocalLokalPalette.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 18.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
                Text(title, style = MaterialTheme.typography.titleLarge, color = palette.textPrimary)
                Text(subtitle, fontSize = LokalType.Small, color = palette.textSecondary, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            if (!connected) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(palette.accent)
                        .clickable(onClick = onConnect)
                        .padding(horizontal = 12.dp, vertical = 6.dp)
                ) {
                    Text(connectLabel, fontSize = LokalType.Small, fontWeight = FontWeight.SemiBold, color = palette.onAccent)
                }
            } else {
                Text(
                    "Connected",
                    fontSize = LokalType.Small,
                    fontFamily = DMMonoFontFamily,
                    color = palette.success,
                    modifier = Modifier.clickable(onClick = onConnect)
                )
            }
        }

        if (!connected) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .lokalSurface(cornerRadius = LokalRadius.Lg)
                    .padding(14.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Sign in via Settings → Accounts to sync personal mixes and match local tracks.",
                    fontSize = LokalType.Body,
                    color = palette.textSecondary,
                    modifier = Modifier.weight(1f).padding(end = 10.dp)
                )
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(palette.surfaceElevated)
                        .clickable(onClick = onConnect)
                        .padding(horizontal = 12.dp, vertical = 7.dp)
                ) {
                    Text("Account Setup", fontSize = LokalType.Small, fontWeight = FontWeight.SemiBold, color = palette.textPrimary)
                }
            }
        } else if (mixes.isNotEmpty()) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                mixes.forEach { mix ->
                    val lead = mix.tracks.firstOrNull()
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .clickable { onPlayMix(mix) },
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .aspectRatio(1f)
                                .clip(RoundedCornerShape(LokalRadius.Md))
                        ) {
                            TrackArtwork(
                                artworkUri = lead?.artworkUri,
                                size = 180.dp,
                                cornerRadius = LokalRadius.Md,
                                seed = "${badgeText}_${mix.title}",
                                modifier = Modifier.fillMaxSize()
                            )
                            Box(
                                modifier = Modifier
                                    .align(Alignment.TopStart)
                                    .padding(8.dp)
                                    .clip(RoundedCornerShape(50))
                                    .background(Color.Black.copy(alpha = 0.62f))
                                    .padding(horizontal = 8.dp, vertical = 3.dp)
                            ) {
                                Text(badgeText, fontSize = LokalType.Micro, color = Color.White, fontWeight = FontWeight.Medium)
                            }
                        }
                        Text(mix.title, style = MaterialTheme.typography.titleMedium, color = palette.textPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text("${mix.tracks.size} matched tracks", fontFamily = DMMonoFontFamily, fontSize = LokalType.Caption, color = palette.textSecondary)
                    }
                }
                if (mixes.size == 1) Spacer(Modifier.weight(1f))
            }
        }
    }
}

private fun buildFlowQueue(tracks: List<Track>, config: FlowConfig, seedNonce: Int): List<Track> {
    if (tracks.isEmpty()) return emptyList()
    val filtered = tracks.filter { t ->
        if (t.id in config.bannedTrackIds) return@filter false
        if (config.losslessOnly && !t.qualityTier.contains("Lossless", ignoreCase = true)) return@filter false
        if (t.genre.isNotBlank() && t.genre in config.excludedGenres) return@filter false
        true
    }.ifEmpty { tracks }

    val wantDeepCuts = config.discoveryAxis >= 55
    return filtered.sortedByDescending { t ->
        var score = 0.0
        if (t.liked) score += if (wantDeepCuts) 0.5 else 2.2
        score += if (wantDeepCuts) {
            if (t.playCount == 0L) 3.0 else 1.0 / (t.playCount + 1.0)
        } else {
            (t.playCount.coerceAtMost(20)) * 0.25
        }
        if (config.mood == FlowMood.AUDIOPHILE && t.qualityTier.contains("Lossless", ignoreCase = true)) {
            score += 3.0
        }
        val jitter = (abs((t.id.hashCode() * 31 + seedNonce * 131)) % 100) / 50.0
        score + jitter
    }
}
