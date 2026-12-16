package com.lokal.music.nativeapp.audio

import android.content.ComponentName
import android.content.Context
import android.media.audiofx.Equalizer
import android.net.Uri
import android.os.Build
import android.os.SystemClock
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.lokal.music.nativeapp.core.LokalCoreClient
import com.lokal.music.nativeapp.model.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.guava.await
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

data class LokalUiState(
    val tracks: List<Track> = emptyList(),
    val filteredTracks: List<Track> = emptyList(),
    val searchQuery: String = "",
    val recentlyPlayed: List<Track> = emptyList(),
    val smartMixes: List<SmartMix> = emptyList(),
    val playlists: List<Playlist> = emptyList(),
    val recap: RecapStats = RecapStats(0, 0.0, 0, 0, emptyList(), emptyList(), List(24) { 0 }),
    val isScanning: Boolean = false,
    val scanStatus: String? = null,

    // Active playback
    val queue: List<Track> = emptyList(),
    val currentIndex: Int = -1,
    val currentTrack: Track? = null,
    val isPlaying: Boolean = false,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val shuffleEnabled: Boolean = false,
    val repeatMode: RepeatMode = RepeatMode.OFF,
    val playbackSpeed: Float = 1.0f,
    val sleepTimerRemainingSec: Int? = null,

    // EQ & Honest Signal Path
    val eqCatalog: EqCatalog = EqCatalog(emptyList(), emptyList()),
    val eqEnabled: Boolean = false,
    val activeEqPresetId: String = "flat",
    val customEqGainsDb: List<Float> = List(10) { 0f },
    val signalPath: SignalPathVerdict? = null,

    // Synced Lyrics
    val lyricsAutoFetch: Boolean = false,
    val lyricsLoading: Boolean = false,
    val lyricsDocument: LyricsDocument? = null,
    val activeLyricLineIndex: Int? = null,

    // Theme & Settings
    val accentTheme: AccentTheme = AccentTheme.ACID_LIME,

    // Lokal Link v2 (Morneye-style Multi-Device Discovery, Remote & Handoff)
    val linkDiscoveryRunning: Boolean = false,
    val discoveredDevices: List<DiscoveredDevice> = emptyList(),
    val remoteState: DesktopRemoteState = DesktopRemoteState(),
    val remoteQueue: List<DesktopQueueItem> = emptyList(),
    val remoteLibraryResults: List<DesktopQueueItem> = emptyList(),
    val remotePin: String = "",
    val linkStatusMessage: String? = null,
    val isHandoffBusy: Boolean = false
)

class PlayerController(
    private val context: Context,
    private val core: LokalCoreClient
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val _state = MutableStateFlow(LokalUiState())
    val state: StateFlow<LokalUiState> = _state.asStateFlow()

    private var mediaController: MediaController? = null
    private var equalizer: Equalizer? = null
    private var sleepTimerJob: Job? = null
    private var remotePollJob: Job? = null
    private var discoveryPollJob: Job? = null
    private var lastRecordedTrackId: String? = null
    private val deviceId: String = core.getSetting("device_id") ?: UUID.randomUUID().toString().also {
        core.setSetting("device_id", it)
    }

    init {
        loadInitialState()
        connectMediaController()
        startPositionTicker()
    }

    private fun loadInitialState() {
        scope.launch(Dispatchers.IO) {
            val savedAccent = AccentTheme.fromId(core.getSetting("accent_theme"))
            val lyricsOptIn = core.getSetting("lyrics_auto_fetch") == "true"
            val eqCatalog = core.eqCatalog()
            val tracks = core.listTracks()
            val recent = core.recentlyPlayed()
            val mixes = core.smartMixes()
            val playlists = core.listPlaylists()
            val recap = core.recapStats()

            _state.update {
                it.copy(
                    accentTheme = savedAccent,
                    lyricsAutoFetch = lyricsOptIn,
                    eqCatalog = eqCatalog,
                    tracks = tracks,
                    filteredTracks = tracks,
                    recentlyPlayed = recent,
                    smartMixes = mixes,
                    playlists = playlists,
                    recap = recap
                )
            }
        }
    }

    private fun connectMediaController() {
        scope.launch {
            try {
                val token = SessionToken(context, ComponentName(context, AudioEngineService::class.java))
                val controller = MediaController.Builder(context, token).buildAsync().await()
                mediaController = controller
                attachPlayerListener(controller)
            } catch (_: Throwable) {
                // Service may connect on retry
            }
        }
    }

    private fun attachPlayerListener(player: Player) {
        player.addListener(object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                _state.update { it.copy(isPlaying = isPlaying) }
            }

            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                val idx = player.currentMediaItemIndex
                val q = _state.value.queue
                val track = q.getOrNull(idx)
                _state.update {
                    it.copy(
                        currentIndex = idx,
                        currentTrack = track,
                        durationMs = player.duration.coerceAtLeast(track?.durationMs ?: 0L)
                    )
                }
                if (track != null) {
                    onActiveTrackChanged(track)
                }
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == Player.STATE_READY) {
                    val dur = player.duration.takeIf { it > 0 } ?: _state.value.currentTrack?.durationMs ?: 0L
                    _state.update { it.copy(durationMs = dur) }
                }
            }
        })
    }

    private fun onActiveTrackChanged(track: Track) {
        updateSignalPath(track)
        loadLyricsForTrack(track, forceNetwork = false)
        if (lastRecordedTrackId != track.id) {
            lastRecordedTrackId = track.id
            scope.launch(Dispatchers.IO) {
                core.recordPlay(track, track.durationMs.coerceAtLeast(30_000L))
                refreshLibraryDerived()
            }
        }
    }

    private fun startPositionTicker() {
        scope.launch {
            while (isActive) {
                val controller = mediaController
                if (controller != null && _state.value.currentTrack != null) {
                    val pos = controller.currentPosition.coerceAtLeast(0L)
                    val dur = controller.duration.takeIf { it > 0 } ?: _state.value.durationMs
                    val doc = _state.value.lyricsDocument
                    val activeLine = computeActiveLineIndex(doc, pos)
                    _state.update {
                        it.copy(
                            positionMs = pos,
                            durationMs = dur,
                            activeLyricLineIndex = activeLine
                        )
                    }
                }
                delay(200L)
            }
        }
    }

    private fun computeActiveLineIndex(doc: LyricsDocument?, positionMs: Long): Int? {
        if (doc == null || doc.lines.isEmpty()) return null
        if (positionMs < doc.lines.first().startMs) return null
        var lo = 0
        var hi = doc.lines.size
        while (lo < hi) {
            val mid = (lo + hi) ushr 1
            if (doc.lines[mid].startMs <= positionMs) lo = mid + 1 else hi = mid
        }
        return (lo - 1).coerceAtLeast(0)
    }

    // --- Library & MediaStore ---

    fun scanDeviceLibrary() {
        if (_state.value.isScanning) return
        _state.update { it.copy(isScanning = true, scanStatus = "Scanning device audio via MediaStore…") }
        scope.launch(Dispatchers.IO) {
            try {
                val found = MediaStoreScanner.scanLocalAudio(context)
                core.upsertTracks(found)
                val all = core.listTracks()
                val recent = core.recentlyPlayed()
                val mixes = core.smartMixes()
                _state.update {
                    it.copy(
                        isScanning = false,
                        scanStatus = "Indexed ${found.size} tracks into Rust SQLite WAL",
                        tracks = all,
                        filteredTracks = if (it.searchQuery.isBlank()) all else core.searchTracks(it.searchQuery),
                        recentlyPlayed = recent,
                        smartMixes = mixes
                    )
                }
            } catch (e: Throwable) {
                _state.update {
                    it.copy(
                        isScanning = false,
                        scanStatus = "Scan error: ${e.message ?: "permission required"}"
                    )
                }
            }
        }
    }

    fun updateSearchQuery(query: String) {
        _state.update { it.copy(searchQuery = query) }
        scope.launch(Dispatchers.IO) {
            val hits = core.searchTracks(query)
            _state.update { it.copy(filteredTracks = hits) }
        }
    }

    fun toggleLike(trackId: String) {
        scope.launch(Dispatchers.IO) {
            val liked = core.toggleLike(trackId) ?: return@launch
            val tracks = core.listTracks()
            val query = _state.value.searchQuery
            val filtered = if (query.isBlank()) tracks else core.searchTracks(query)
            val mixes = core.smartMixes()
            _state.update { st ->
                st.copy(
                    tracks = tracks,
                    filteredTracks = filtered,
                    smartMixes = mixes,
                    currentTrack = if (st.currentTrack?.id == trackId) st.currentTrack.copy(liked = liked) else st.currentTrack,
                    queue = st.queue.map { if (it.id == trackId) it.copy(liked = liked) else it }
                )
            }
        }
    }

    fun createPlaylist(name: String, description: String = "") {
        if (name.isBlank()) return
        scope.launch(Dispatchers.IO) {
            core.createPlaylist(name.trim(), description.trim())
            val pls = core.listPlaylists()
            _state.update { it.copy(playlists = pls) }
        }
    }

    fun addTrackToPlaylist(playlistId: String, trackId: String) {
        scope.launch(Dispatchers.IO) {
            core.addTrackToPlaylist(playlistId, trackId)
            val pls = core.listPlaylists()
            _state.update { it.copy(playlists = pls) }
        }
    }

    fun playPlaylist(playlistId: String) {
        scope.launch(Dispatchers.IO) {
            val tracks = core.playlistTracks(playlistId)
            if (tracks.isNotEmpty()) {
                withContext(Dispatchers.Main) { playQueue(tracks, 0) }
            }
        }
    }

    private fun refreshLibraryDerived() {
        val recent = core.recentlyPlayed()
        val mixes = core.smartMixes()
        val recap = core.recapStats()
        _state.update {
            it.copy(
                recentlyPlayed = recent,
                smartMixes = mixes,
                recap = recap
            )
        }
    }

    // --- Playback & Queue ---

    fun playQueue(tracks: List<Track>, startIndex: Int = 0, startPositionMs: Long = 0L, autoPlay: Boolean = true) {
        if (tracks.isEmpty()) return
        val safeIndex = startIndex.coerceIn(0, tracks.lastIndex)
        val mediaItems = tracks.map { trackToMediaItem(it) }
        val active = tracks[safeIndex]

        _state.update {
            it.copy(
                queue = tracks,
                currentIndex = safeIndex,
                currentTrack = active,
                positionMs = startPositionMs,
                durationMs = active.durationMs
            )
        }

        val controller = mediaController
        if (controller != null) {
            controller.setMediaItems(mediaItems, safeIndex, startPositionMs)
            controller.prepare()
            controller.setPlaybackParameters(PlaybackParameters(_state.value.playbackSpeed))
            if (autoPlay) controller.play() else controller.pause()
        }
        onActiveTrackChanged(active)
    }

    fun playNext(track: Track) {
        val currentQueue = _state.value.queue.toMutableList()
        if (currentQueue.isEmpty()) {
            playQueue(listOf(track), 0)
            return
        }
        val insertAt = (_state.value.currentIndex + 1).coerceIn(0, currentQueue.size)
        currentQueue.add(insertAt, track)
        _state.update { it.copy(queue = currentQueue) }
        mediaController?.addMediaItem(insertAt, trackToMediaItem(track))
    }

    fun addToQueue(track: Track) {
        val currentQueue = _state.value.queue.toMutableList()
        if (currentQueue.isEmpty()) {
            playQueue(listOf(track), 0)
            return
        }
        currentQueue.add(track)
        _state.update { it.copy(queue = currentQueue) }
        mediaController?.addMediaItem(trackToMediaItem(track))
    }

    fun jumpToQueueIndex(index: Int) {
        val q = _state.value.queue
        if (index !in q.indices) return
        mediaController?.seekTo(index, 0L)
        mediaController?.play()
        val track = q[index]
        _state.update { it.copy(currentIndex = index, currentTrack = track, positionMs = 0L) }
        onActiveTrackChanged(track)
    }

    fun removeFromQueue(index: Int) {
        val q = _state.value.queue.toMutableList()
        if (index !in q.indices) return
        q.removeAt(index)
        mediaController?.removeMediaItem(index)
        val newIdx = mediaController?.currentMediaItemIndex ?: -1
        _state.update {
            it.copy(
                queue = q,
                currentIndex = newIdx,
                currentTrack = q.getOrNull(newIdx)
            )
        }
    }

    fun clearQueue() {
        mediaController?.clearMediaItems()
        _state.update {
            it.copy(
                queue = emptyList(),
                currentIndex = -1,
                currentTrack = null,
                isPlaying = false,
                positionMs = 0L,
                durationMs = 0L
            )
        }
    }

    fun togglePlayPause() {
        val c = mediaController ?: return
        if (c.isPlaying) c.pause() else c.play()
    }

    fun nextTrack() {
        mediaController?.seekToNextMediaItem()
    }

    fun previousTrack() {
        mediaController?.seekToPreviousMediaItem()
    }

    fun seekTo(positionMs: Long) {
        val clamped = positionMs.coerceAtLeast(0L)
        mediaController?.seekTo(clamped)
        _state.update { it.copy(positionMs = clamped) }
    }

    fun toggleShuffle() {
        val next = !_state.value.shuffleEnabled
        mediaController?.shuffleModeEnabled = next
        _state.update { it.copy(shuffleEnabled = next) }
    }

    fun cycleRepeat() {
        val next = when (_state.value.repeatMode) {
            RepeatMode.OFF -> RepeatMode.ALL
            RepeatMode.ALL -> RepeatMode.ONE
            RepeatMode.ONE -> RepeatMode.OFF
        }
        mediaController?.repeatMode = when (next) {
            RepeatMode.OFF -> Player.REPEAT_MODE_OFF
            RepeatMode.ALL -> Player.REPEAT_MODE_ALL
            RepeatMode.ONE -> Player.REPEAT_MODE_ONE
        }
        _state.update { it.copy(repeatMode = next) }
    }

    fun setPlaybackSpeed(speed: Float) {
        val clamped = speed.coerceIn(0.5f, 2.0f)
        mediaController?.setPlaybackParameters(PlaybackParameters(clamped))
        _state.update { it.copy(playbackSpeed = clamped) }
        _state.value.currentTrack?.let { updateSignalPath(it) }
    }

    fun setSleepTimerMinutes(minutes: Int?) {
        sleepTimerJob?.cancel()
        if (minutes == null || minutes <= 0) {
            _state.update { it.copy(sleepTimerRemainingSec = null) }
            return
        }
        sleepTimerJob = scope.launch {
            var remaining = minutes * 60
            while (remaining > 0 && isActive) {
                _state.update { it.copy(sleepTimerRemainingSec = remaining) }
                delay(1000L)
                remaining -= 1
            }
            mediaController?.pause()
            _state.update { it.copy(sleepTimerRemainingSec = null) }
        }
    }

    // --- 10-Band EQ & Honest Signal Path ---

    fun setEqEnabled(enabled: Boolean) {
        _state.update { it.copy(eqEnabled = enabled) }
        applyAndroidEqualizer()
        _state.value.currentTrack?.let { updateSignalPath(it) }
    }

    fun selectEqPreset(preset: EqPreset) {
        _state.update {
            it.copy(
                activeEqPresetId = preset.id,
                customEqGainsDb = preset.gainsDb,
                eqEnabled = preset.id != "flat" || it.eqEnabled
            )
        }
        applyAndroidEqualizer()
        _state.value.currentTrack?.let { updateSignalPath(it) }
    }

    fun setEqBandGain(index: Int, gainDb: Float) {
        val current = _state.value.customEqGainsDb.toMutableList()
        if (index !in current.indices) return
        current[index] = gainDb.coerceIn(-12f, 12f)
        _state.update {
            it.copy(
                activeEqPresetId = "custom",
                customEqGainsDb = current,
                eqEnabled = true
            )
        }
        applyAndroidEqualizer()
        _state.value.currentTrack?.let { updateSignalPath(it) }
    }

    private fun applyAndroidEqualizer() {
        try {
            if (equalizer == null) {
                equalizer = Equalizer(0, 0)
            }
            val eq = equalizer ?: return
            eq.enabled = _state.value.eqEnabled
            val gains = _state.value.customEqGainsDb
            val bands = _state.value.eqCatalog.bands
            val hwBands = eq.numberOfBands.toInt()
            val range = eq.bandLevelRange
            val minMb = range[0].toInt()
            val maxMb = range[1].toInt()
            for (b in 0 until hwBands) {
                val centerHz = eq.getCenterFreq(b.toShort()) / 1000
                val nearestIdx = bands.indices.minByOrNull { kotlin.math.abs(bands[it].frequencyHz - centerHz) } ?: 0
                val db = gains.getOrElse(nearestIdx) { 0f }
                val mb = (db * 100f).toInt().coerceIn(minMb, maxMb).toShort()
                eq.setBandLevel(b.toShort(), mb)
            }
        } catch (_: Throwable) {
            // Device hardware EQ unavailable; state remains tracked cleanly for honest DSP reporting.
        }
    }

    private fun updateSignalPath(track: Track) {
        val eqOn = _state.value.eqEnabled
        val speed = _state.value.playbackSpeed
        val route = if (track.isRemoteStream) "LAN Stream → Android OS Mixer" else "Android Media3 / OS Mixer"
        scope.launch(Dispatchers.IO) {
            val verdict = core.evaluateSignalPath(track, eqOn, speed, route)
            _state.update { it.copy(signalPath = verdict) }
        }
    }

    // --- Synced Lyrics (Opt-In Online Fetch + SQLite Cache) ---

    fun setLyricsAutoFetch(enabled: Boolean) {
        _state.update { it.copy(lyricsAutoFetch = enabled) }
        scope.launch(Dispatchers.IO) {
            core.setSetting("lyrics_auto_fetch", if (enabled) "true" else "false")
        }
        _state.value.currentTrack?.let { loadLyricsForTrack(it, forceNetwork = enabled) }
    }

    fun loadLyricsForTrack(track: Track, forceNetwork: Boolean = false) {
        val allowNetwork = forceNetwork || _state.value.lyricsAutoFetch
        _state.update { it.copy(lyricsLoading = true) }
        scope.launch(Dispatchers.IO) {
            val doc = core.fetchLyrics(
                artist = track.artist,
                title = track.title,
                album = track.album,
                durationSec = (track.durationMs / 1000L).takeIf { it > 0L },
                allowNetwork = allowNetwork
            )
            _state.update { it.copy(lyricsLoading = false, lyricsDocument = doc) }
        }
    }

    // --- Theme ---

    fun setAccentTheme(theme: AccentTheme) {
        _state.update { it.copy(accentTheme = theme) }
        scope.launch(Dispatchers.IO) {
            core.setSetting("accent_theme", theme.id)
        }
    }

    // --- Lokal Link v2 (Morneye-Style LAN Discovery, Remote Control & Seamless Handoff) ---

    fun setRemotePin(pin: String) {
        _state.update { it.copy(remotePin = pin) }
    }

    fun startLinkDiscovery() {
        scope.launch(Dispatchers.IO) {
            val started = core.startLinkDiscovery().getOrDefault(false)
            _state.update {
                it.copy(
                    linkDiscoveryRunning = started,
                    linkStatusMessage = if (started) "Listening for Lokal Desktop on UDP 47832" else "UDP discovery unavailable on this network"
                )
            }
        }
        discoveryPollJob?.cancel()
        discoveryPollJob = scope.launch {
            while (isActive) {
                val devs = withContext(Dispatchers.IO) { core.discoveredDevices() }
                _state.update { it.copy(discoveredDevices = devs) }
                delay(1500L)
            }
        }
    }

    fun stopLinkDiscovery() {
        discoveryPollJob?.cancel()
        scope.launch(Dispatchers.IO) { core.stopLinkDiscovery() }
        _state.update { it.copy(linkDiscoveryRunning = false) }
    }

    fun connectDesktop(hostOrUrl: String, pin: String? = _state.value.remotePin) {
        val clean = hostOrUrl.trim()
        if (clean.isEmpty()) return
        val normalized = when {
            clean.startsWith("http://") || clean.startsWith("https://") -> clean.trimEnd('/')
            clean.contains(":") -> "http://$clean"
            else -> "http://$clean:47831"
        }
        val effectivePin = pin?.trim().orEmpty()
        _state.update { it.copy(remotePin = effectivePin, linkStatusMessage = "Connecting to $normalized…") }

        scope.launch(Dispatchers.IO) {
            val infoRes = core.linkInfo(normalized, effectivePin.ifBlank { null })
            if (infoRes.isFailure) {
                _state.update {
                    it.copy(linkStatusMessage = "Connection failed: ${infoRes.exceptionOrNull()?.message}")
                }
                return@launch
            }
            val info = infoRes.getOrNull() ?: JSONObject()
            val name = info.optString("name", info.optString("host", normalized))
            val phoneName = "${Build.MANUFACTURER} ${Build.MODEL}".trim()
            core.linkRegisterDevice(normalized, effectivePin.ifBlank { null }, deviceId, phoneName)

            _state.update {
                it.copy(
                    remoteState = it.remoteState.copy(
                        connected = true,
                        deviceName = name,
                        baseUrl = normalized
                    ),
                    linkStatusMessage = "Connected to $name"
                )
            }
            withContext(Dispatchers.Main) { startRemotePolling(normalized, effectivePin) }
        }
    }

    fun disconnectDesktop() {
        remotePollJob?.cancel()
        _state.update {
            it.copy(
                remoteState = DesktopRemoteState(),
                remoteQueue = emptyList(),
                remoteLibraryResults = emptyList(),
                linkStatusMessage = "Disconnected from Desktop"
            )
        }
    }

    private fun startRemotePolling(baseUrl: String, pin: String) {
        remotePollJob?.cancel()
        remotePollJob = scope.launch {
            while (isActive) {
                val p = pin.ifBlank { null }
                val stateJson = withContext(Dispatchers.IO) { core.linkState(baseUrl, p).getOrNull() }
                val queueJson = withContext(Dispatchers.IO) { core.linkQueue(baseUrl, p).getOrNull() }

                if (stateJson != null) {
                    val trackObj = stateJson.optJSONObject("track") ?: stateJson.optJSONObject("current_track")
                    val rawArt = trackObj?.optString("artwork_url")
                        ?.takeIf { it.isNotBlank() }
                        ?: stateJson.optString("artwork_url").takeIf { it.isNotBlank() }
                    val resolvedArt = resolveRemoteUrl(baseUrl, rawArt, p)
                    _state.update { st ->
                        st.copy(
                            remoteState = st.remoteState.copy(
                                connected = true,
                                playing = stateJson.optBoolean("playing", stateJson.optBoolean("is_playing", false)),
                                trackId = trackObj?.optString("id") ?: stateJson.optString("track_id").takeIf { it.isNotBlank() },
                                title = trackObj?.optString("title") ?: stateJson.optString("title", ""),
                                artist = trackObj?.optString("artist") ?: stateJson.optString("artist", ""),
                                album = trackObj?.optString("album") ?: stateJson.optString("album", ""),
                                artworkUrl = resolvedArt,
                                positionMs = stateJson.optLong("position_ms", 0L),
                                durationMs = stateJson.optLong("duration_ms", trackObj?.optLong("duration_ms", 0L) ?: 0L),
                                volume = stateJson.optDouble("volume", 1.0).toFloat(),
                                shuffle = stateJson.optBoolean("shuffle", false),
                                repeatMode = stateJson.optString("repeat", "off"),
                                liked = stateJson.optBoolean("liked", false),
                                speed = stateJson.optDouble("speed", 1.0).toFloat(),
                                eqEnabled = stateJson.optBoolean("eq_enabled", false),
                                syncedAtElapsedMs = SystemClock.elapsedRealtime()
                            )
                        )
                    }
                }

                if (queueJson != null) {
                    val arr = queueJson.optJSONArray("queue") ?: queueJson.optJSONArray("items") ?: JSONArray()
                    val currentIdx = queueJson.optInt("current_index", -1)
                    val items = buildList {
                        for (i in 0 until arr.length()) {
                            val item = arr.optJSONObject(i) ?: continue
                            add(
                                DesktopQueueItem(
                                    id = item.optString("id"),
                                    title = item.optString("title", "Unknown"),
                                    artist = item.optString("artist", ""),
                                    album = item.optString("album", ""),
                                    durationMs = item.optLong("duration_ms", 0L),
                                    artworkUrl = resolveRemoteUrl(baseUrl, item.optString("artwork_url").takeIf { it.isNotBlank() }, p),
                                    isCurrent = i == currentIdx || item.optBoolean("is_current", false)
                                )
                            )
                        }
                    }
                    _state.update { it.copy(remoteQueue = items) }
                }

                delay(1000L)
            }
        }
    }

    fun sendDesktopCommand(command: String, args: JSONObject? = null) {
        val remote = _state.value.remoteState
        if (!remote.connected || remote.baseUrl.isBlank()) return
        val pin = _state.value.remotePin.ifBlank { null }
        scope.launch(Dispatchers.IO) {
            core.linkCommand(remote.baseUrl, pin, command, args)
        }
    }

    fun searchDesktopLibrary(query: String) {
        val remote = _state.value.remoteState
        if (!remote.connected || remote.baseUrl.isBlank()) return
        val pin = _state.value.remotePin.ifBlank { null }
        scope.launch(Dispatchers.IO) {
            val res = core.linkLibrarySearch(remote.baseUrl, pin, query).getOrNull() ?: return@launch
            val arr = res.optJSONArray("tracks") ?: res.optJSONArray("items") ?: JSONArray()
            val items = buildList {
                for (i in 0 until arr.length()) {
                    val t = arr.optJSONObject(i) ?: continue
                    add(
                        DesktopQueueItem(
                            id = t.optString("id"),
                            title = t.optString("title", "Unknown"),
                            artist = t.optString("artist", ""),
                            album = t.optString("album", ""),
                            durationMs = t.optLong("duration_ms", 0L),
                            artworkUrl = resolveRemoteUrl(remote.baseUrl, t.optString("artwork_url").takeIf { it.isNotBlank() }, pin)
                        )
                    )
                }
            }
            _state.update { it.copy(remoteLibraryResults = items) }
        }
    }

    /** Morneye-style 1-Tap Handoff: Pull Desktop playback & queue onto this phone at exact millisecond. */
    fun handoffPullToPhone() {
        val remote = _state.value.remoteState
        if (!remote.connected || remote.baseUrl.isBlank()) return
        val pin = _state.value.remotePin.ifBlank { null }
        _state.update { it.copy(isHandoffBusy = true, linkStatusMessage = "Pulling playback to this phone…") }
        scope.launch(Dispatchers.IO) {
            val res = core.linkHandoffPull(remote.baseUrl, pin)
            withContext(Dispatchers.Main) {
                res.onSuccess { pulled ->
                    val tracks = buildList {
                        pulled.track?.let { add(it) }
                        for (qItem in pulled.queue) {
                            if (pulled.track == null || qItem.id != pulled.track.id) add(qItem)
                        }
                    }
                    if (tracks.isNotEmpty()) {
                        playQueue(tracks, startIndex = 0, startPositionMs = pulled.positionMs, autoPlay = true)
                        _state.update {
                            it.copy(
                                isHandoffBusy = false,
                                linkStatusMessage = "Playing on this phone from ${formatTimeMs(pulled.positionMs)}"
                            )
                        }
                    } else {
                        _state.update {
                            it.copy(
                                isHandoffBusy = false,
                                linkStatusMessage = "Desktop had no active streamable track"
                            )
                        }
                    }
                }.onFailure { err ->
                    _state.update {
                        it.copy(
                            isHandoffBusy = false,
                            linkStatusMessage = "Handoff pull failed: ${err.message}"
                        )
                    }
                }
            }
        }
    }

    /** Morneye-style 1-Tap Handoff: Send active phone track cleanly back to Desktop. */
    fun handoffPushToDesktop() {
        val remote = _state.value.remoteState
        val track = _state.value.currentTrack ?: return
        if (!remote.connected || remote.baseUrl.isBlank()) return
        val pin = _state.value.remotePin.ifBlank { null }
        val pos = _state.value.positionMs
        _state.update { it.copy(isHandoffBusy = true, linkStatusMessage = "Sending playback to ${remote.deviceName}…") }
        scope.launch(Dispatchers.IO) {
            val res = core.linkHandoffPush(remote.baseUrl, pin, track, pos, play = true)
            withContext(Dispatchers.Main) {
                res.onSuccess {
                    mediaController?.pause()
                    _state.update {
                        it.copy(
                            isHandoffBusy = false,
                            linkStatusMessage = "Sent '${track.title}' to ${remote.deviceName}"
                        )
                    }
                }.onFailure { err ->
                    _state.update {
                        it.copy(
                            isHandoffBusy = false,
                            linkStatusMessage = "Handoff push failed: ${err.message}"
                        )
                    }
                }
            }
        }
    }

    private fun trackToMediaItem(track: Track): MediaItem {
        val metadata = MediaMetadata.Builder()
            .setTitle(track.title)
            .setArtist(track.artist)
            .setAlbumTitle(track.album)
            .apply {
                track.artworkUri?.let { setArtworkUri(Uri.parse(it)) }
            }
            .build()
        return MediaItem.Builder()
            .setMediaId(track.id)
            .setUri(track.uri)
            .setMediaMetadata(metadata)
            .build()
    }

    private fun resolveRemoteUrl(baseUrl: String, path: String?, pin: String?): String? {
        if (path.isNullOrBlank()) return null
        val full = if (path.startsWith("http://") || path.startsWith("https://")) {
            path
        } else {
            "${baseUrl.trimEnd('/')}/${path.trimStart('/')}"
        }
        return if (!pin.isNullOrBlank() && !full.contains("pin=")) {
            val sep = if (full.contains("?")) "&" else "?"
            "$full${sep}pin=$pin"
        } else {
            full
        }
    }

    fun release() {
        remotePollJob?.cancel()
        discoveryPollJob?.cancel()
        sleepTimerJob?.cancel()
        equalizer?.release()
        mediaController?.release()
        scope.cancel()
    }
}

fun formatTimeMs(ms: Long): String {
    val totalSec = (ms.coerceAtLeast(0L) / 1000L)
    val mins = totalSec / 60
    val secs = totalSec % 60
    return "%d:%02d".format(mins, secs)
}
