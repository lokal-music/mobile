package com.lokal.music.nativeapp.core

import com.lokal.music.nativeapp.model.*
import org.json.JSONArray
import org.json.JSONObject

object LokalCoreBridge {
    @Volatile
    private var loaded = false

    init {
        try {
            System.loadLibrary("lokal_mobile_core")
            loaded = true
        } catch (t: Throwable) {
            loaded = false
        }
    }

    val isNativeLoaded: Boolean get() = loaded

    @JvmStatic
    external fun nativeInit(dbPath: String): String

    @JvmStatic
    external fun nativeDispatch(jsonCmd: String): String

    @JvmStatic
    external fun nativeVersion(): String
}

class LokalCoreClient {
    fun init(dbPath: String): Result<String> {
        if (!LokalCoreBridge.isNativeLoaded) {
            return Result.failure(IllegalStateException("liblokal_mobile_core.so not loaded"))
        }
        val raw = LokalCoreBridge.nativeInit(dbPath)
        val obj = JSONObject(raw)
        return if (obj.optBoolean("ok", false)) {
            Result.success(obj.optJSONObject("data")?.optString("version", "1.1.0") ?: "1.1.0")
        } else {
            Result.failure(RuntimeException(obj.optString("error", "init failed")))
        }
    }

    fun dispatchRaw(op: String, payload: JSONObject = JSONObject()): Result<Any?> {
        if (!LokalCoreBridge.isNativeLoaded) {
            return Result.failure(IllegalStateException("Rust core native library unavailable"))
        }
        val envelope = JSONObject()
            .put("op", op)
            .put("payload", payload)
        val raw = LokalCoreBridge.nativeDispatch(envelope.toString())
        val obj = JSONObject(raw)
        return if (obj.optBoolean("ok", false)) {
            Result.success(obj.opt("data"))
        } else {
            Result.failure(RuntimeException(obj.optString("error", "dispatch error for $op")))
        }
    }

    fun upsertTracks(tracks: List<Track>): Result<Int> {
        val arr = JSONArray()
        for (t in tracks) {
            arr.put(
                JSONObject()
                    .put("id", t.id)
                    .put("title", t.title)
                    .put("artist", t.artist)
                    .put("album", t.album)
                    .put("genre", t.genre)
                    .put("duration_ms", t.durationMs)
                    .put("uri", t.uri)
                    .put("artwork_uri", t.artworkUri ?: JSONObject.NULL)
                    .put("codec", t.codec)
                    .put("sample_rate_hz", t.sampleRateHz ?: JSONObject.NULL)
                    .put("bit_depth", t.bitDepth ?: JSONObject.NULL)
                    .put("bitrate_kbps", t.bitrateKbps ?: JSONObject.NULL)
            )
        }
        return dispatchRaw("upsert_tracks", JSONObject().put("tracks", arr)).map {
            (it as? JSONObject)?.optInt("upserted", 0) ?: 0
        }
    }

    fun listTracks(limit: Int = 1_000_000, offset: Int = 0): List<Track> {
        val res = dispatchRaw("list_tracks", JSONObject().put("limit", limit).put("offset", offset))
        val arr = res.getOrNull() as? JSONArray ?: return emptyList()
        return parseTrackArray(arr)
    }

    fun searchTracks(query: String, limit: Int = 100_000): List<Track> {
        val res = dispatchRaw("search_tracks", JSONObject().put("query", query).put("limit", limit))
        val arr = res.getOrNull() as? JSONArray ?: return emptyList()
        return parseTrackArray(arr)
    }

    fun toggleLike(trackId: String): Boolean? {
        val res = dispatchRaw("toggle_like", JSONObject().put("track_id", trackId))
        return (res.getOrNull() as? JSONObject)?.optBoolean("liked")
    }

    fun recordPlay(track: Track, durationPlayedMs: Long) {
        dispatchRaw(
            "record_play",
            JSONObject()
                .put("track_id", track.id)
                .put("title", track.title)
                .put("artist", track.artist)
                .put("duration_played_ms", durationPlayedMs)
        )
    }

    fun recordShuffleVisit(trackId: String) {
        if (trackId.isBlank()) return
        dispatchRaw("record_shuffle_visit", JSONObject().put("track_id", trackId))
    }

    fun resetShuffleCooldown() {
        dispatchRaw("reset_shuffle_cooldown")
    }

    fun smartShuffle(tracks: List<Track>, pinTrackId: String? = null): List<Track> {
        if (tracks.size <= 1) return tracks
        val arr = JSONArray()
        val byId = LinkedHashMap<String, ArrayDeque<Track>>()
        for (t in tracks) {
            arr.put(JSONObject().put("id", t.id).put("artist", t.artist))
            byId.getOrPut(t.id) { ArrayDeque() }.addLast(t)
        }
        val payload = JSONObject().put("tracks", arr)
        if (!pinTrackId.isNullOrBlank()) {
            payload.put("pin_track_id", pinTrackId)
        }
        val obj = dispatchRaw("smart_shuffle", payload).getOrNull() as? JSONObject ?: return tracks
        val ids = obj.optJSONArray("ordered_ids") ?: return tracks
        val out = ArrayList<Track>(tracks.size)
        for (i in 0 until ids.length()) {
            val id = ids.optString(i)
            val bucket = byId[id]
            if (bucket != null && bucket.isNotEmpty()) {
                out.add(bucket.removeFirst())
            }
        }
        for (remaining in byId.values) {
            while (remaining.isNotEmpty()) out.add(remaining.removeFirst())
        }
        return out
    }

    fun recentlyPlayed(limit: Int = 20): List<Track> {
        val res = dispatchRaw("recently_played", JSONObject().put("limit", limit))
        val arr = res.getOrNull() as? JSONArray ?: return emptyList()
        return parseTrackArray(arr)
    }

    fun smartMixes(): List<SmartMix> {
        val res = dispatchRaw("smart_mixes")
        val arr = res.getOrNull() as? JSONArray ?: return emptyList()
        return buildList {
            for (i in 0 until arr.length()) {
                val m = arr.optJSONObject(i) ?: continue
                add(
                    SmartMix(
                        id = m.optString("id"),
                        title = m.optString("title"),
                        subtitle = m.optString("subtitle"),
                        tracks = parseTrackArray(m.optJSONArray("tracks") ?: JSONArray())
                    )
                )
            }
        }
    }

    fun listPlaylists(): List<Playlist> {
        val res = dispatchRaw("list_playlists")
        val arr = res.getOrNull() as? JSONArray ?: return emptyList()
        return buildList {
            for (i in 0 until arr.length()) {
                val p = arr.optJSONObject(i) ?: continue
                add(
                    Playlist(
                        id = p.optString("id"),
                        name = p.optString("name"),
                        description = p.optString("description"),
                        trackCount = p.optLong("track_count"),
                        createdAt = p.optLong("created_at")
                    )
                )
            }
        }
    }

    fun createPlaylist(name: String, description: String = ""): Playlist? {
        val res = dispatchRaw(
            "create_playlist",
            JSONObject().put("name", name).put("description", description)
        )
        val p = res.getOrNull() as? JSONObject ?: return null
        return Playlist(
            id = p.optString("id"),
            name = p.optString("name"),
            description = p.optString("description"),
            trackCount = p.optLong("track_count"),
            createdAt = p.optLong("created_at")
        )
    }

    fun addTrackToPlaylist(playlistId: String, trackId: String) {
        dispatchRaw(
            "add_track_to_playlist",
            JSONObject().put("playlist_id", playlistId).put("track_id", trackId)
        )
    }

    fun playlistTracks(playlistId: String): List<Track> {
        val res = dispatchRaw("playlist_tracks", JSONObject().put("playlist_id", playlistId))
        val arr = res.getOrNull() as? JSONArray ?: return emptyList()
        return parseTrackArray(arr)
    }

    fun getSetting(key: String): String? {
        val res = dispatchRaw("get_setting", JSONObject().put("key", key))
        val obj = res.getOrNull() as? JSONObject ?: return null
        return if (obj.isNull("value")) null else obj.optString("value")
    }

    fun setSetting(key: String, value: String) {
        dispatchRaw("set_setting", JSONObject().put("key", key).put("value", value))
    }

    fun eqCatalog(): EqCatalog {
        val res = dispatchRaw("eq_catalog")
        val obj = res.getOrNull() as? JSONObject ?: return EqCatalog(emptyList(), emptyList())
        val bandsArr = obj.optJSONArray("bands") ?: JSONArray()
        val presetsArr = obj.optJSONArray("presets") ?: JSONArray()
        val bands = buildList {
            for (i in 0 until bandsArr.length()) {
                val b = bandsArr.optJSONObject(i) ?: continue
                add(
                    EqBand(
                        index = b.optInt("index"),
                        frequencyHz = b.optInt("frequency_hz"),
                        label = b.optString("label")
                    )
                )
            }
        }
        val presets = buildList {
            for (i in 0 until presetsArr.length()) {
                val p = presetsArr.optJSONObject(i) ?: continue
                val gArr = p.optJSONArray("gains_db") ?: JSONArray()
                val gains = buildList {
                    for (j in 0 until gArr.length()) add(gArr.optDouble(j, 0.0).toFloat())
                }
                add(
                    EqPreset(
                        id = p.optString("id"),
                        name = p.optString("name"),
                        description = p.optString("description"),
                        gainsDb = gains
                    )
                )
            }
        }
        return EqCatalog(bands, presets)
    }

    fun evaluateSignalPath(
        track: Track,
        eqEnabled: Boolean,
        playbackSpeed: Float,
        outputRoute: String = "Android Media3 / OS Mixer",
        extraDspActive: Boolean = false
    ): SignalPathVerdict? {
        val payload = JSONObject()
            .put("platform", "Android")
            .put("engine", "Media3 ExoPlayer")
            .put("codec", track.codec)
            .put("sample_rate_hz", track.sampleRateHz ?: JSONObject.NULL)
            .put("bit_depth", track.bitDepth ?: JSONObject.NULL)
            .put("bitrate_kbps", track.bitrateKbps ?: JSONObject.NULL)
            .put("os_mixed", true)
            .put("exclusive_hardware_transport", false)
            .put("eq_enabled", eqEnabled)
            .put("dsp_enabled", eqEnabled || extraDspActive || kotlin.math.abs(playbackSpeed - 1.0f) > 0.005f)
            .put("playback_speed", playbackSpeed.toDouble())
            .put("output_route", outputRoute)

        val obj = dispatchRaw("evaluate_signal_path", payload).getOrNull() as? JSONObject ?: return null
        val stagesArr = obj.optJSONArray("stages") ?: JSONArray()
        val warningsArr = obj.optJSONArray("warnings") ?: JSONArray()
        return SignalPathVerdict(
            qualityTier = obj.optString("quality_tier"),
            qualityLabel = obj.optString("quality_label"),
            isBitPerfect = obj.optBoolean("is_bit_perfect", false),
            verdictTitle = obj.optString("verdict_title"),
            verdictDetail = obj.optString("verdict_detail"),
            stages = buildList {
                for (i in 0 until stagesArr.length()) {
                    val s = stagesArr.optJSONObject(i) ?: continue
                    add(
                        SignalPathStage(
                            title = s.optString("title"),
                            detail = s.optString("detail"),
                            altersSignal = s.optBoolean("alters_signal", false)
                        )
                    )
                }
            },
            warnings = buildList {
                for (i in 0 until warningsArr.length()) add(warningsArr.optString(i))
            }
        )
    }

    fun parseLyrics(raw: String, provider: String = "local"): LyricsDocument? {
        val payload = JSONObject()
            .put("raw", raw)
            .put("provider", provider)
        val obj = dispatchRaw("parse_lyrics", payload).getOrNull() as? JSONObject ?: return null
        return parseLyricsDoc(obj)
    }

    fun fetchLyrics(
        artist: String,
        title: String,
        album: String?,
        durationSec: Long?,
        allowNetwork: Boolean
    ): LyricsDocument? {
        val payload = JSONObject()
            .put("artist", artist)
            .put("title", title)
            .put("album", album ?: JSONObject.NULL)
            .put("duration_sec", durationSec ?: JSONObject.NULL)
            .put("allow_network", allowNetwork)
        val obj = dispatchRaw("fetch_lyrics", payload).getOrNull() as? JSONObject ?: return null
        return parseLyricsDoc(obj)
    }

    fun recapStats(topLimit: Int = 5): RecapStats {
        val obj = dispatchRaw("recap_stats", JSONObject().put("top_limit", topLimit)).getOrNull() as? JSONObject
            ?: return RecapStats(0, 0.0, 0, 0, emptyList(), emptyList(), List(24) { 0 })

        val artistsArr = obj.optJSONArray("top_artists") ?: JSONArray()
        val tracksArr = obj.optJSONArray("top_tracks") ?: JSONArray()
        val clockArr = obj.optJSONArray("hourly_clock") ?: JSONArray()

        return RecapStats(
            totalPlays = obj.optLong("total_plays"),
            totalListeningMinutes = obj.optDouble("total_listening_minutes", 0.0),
            uniqueArtists = obj.optInt("unique_artists"),
            uniqueTracks = obj.optInt("unique_tracks"),
            topArtists = buildList {
                for (i in 0 until artistsArr.length()) {
                    val a = artistsArr.optJSONObject(i) ?: continue
                    add(
                        TopArtistStat(
                            artist = a.optString("artist"),
                            playCount = a.optLong("play_count"),
                            listeningMinutes = a.optDouble("listening_minutes", 0.0)
                        )
                    )
                }
            },
            topTracks = buildList {
                for (i in 0 until tracksArr.length()) {
                    val t = tracksArr.optJSONObject(i) ?: continue
                    add(
                        TopTrackStat(
                            trackId = t.optString("track_id"),
                            title = t.optString("title"),
                            artist = t.optString("artist"),
                            playCount = t.optLong("play_count"),
                            listeningMinutes = t.optDouble("listening_minutes", 0.0)
                        )
                    )
                }
            },
            hourlyClock = buildList {
                for (i in 0 until clockArr.length()) add(clockArr.optInt(i))
            }.ifEmpty { List(24) { 0 } }
        )
    }

    // --- Lokal Link v2 Discovery, Remote & Seamless Handoff ---

    fun startLinkDiscovery(): Result<Boolean> =
        dispatchRaw("link_start_discovery").map { (it as? JSONObject)?.optBoolean("running", false) ?: false }

    fun stopLinkDiscovery() {
        dispatchRaw("link_stop_discovery")
    }

    fun discoveredDevices(): List<DiscoveredDevice> {
        val obj = dispatchRaw("link_discovered_devices").getOrNull() as? JSONObject ?: return emptyList()
        val arr = obj.optJSONArray("devices") ?: return emptyList()
        return buildList {
            for (i in 0 until arr.length()) {
                val d = arr.optJSONObject(i) ?: continue
                add(
                    DiscoveredDevice(
                        id = d.optString("id"),
                        name = d.optString("name"),
                        platform = d.optString("platform"),
                        version = d.optString("version"),
                        host = d.optString("host"),
                        port = d.optInt("port", 47831),
                        baseUrl = d.optString("base_url"),
                        playing = d.optBoolean("playing", false),
                        title = if (d.isNull("title")) null else d.optString("title"),
                        artist = if (d.isNull("artist")) null else d.optString("artist"),
                        positionMs = d.optLong("position_ms", 0L),
                        durationMs = d.optLong("duration_ms", 0L),
                        pinRequired = d.optBoolean("pin_required", false)
                    )
                )
            }
        }
    }

    fun linkInfo(baseUrl: String, pin: String?): Result<JSONObject> =
        dispatchRaw("link_info", linkPayload(baseUrl, pin)).map { it as? JSONObject ?: JSONObject() }

    fun linkState(baseUrl: String, pin: String?): Result<JSONObject> =
        dispatchRaw("link_state", linkPayload(baseUrl, pin)).map { it as? JSONObject ?: JSONObject() }

    fun linkQueue(baseUrl: String, pin: String?): Result<JSONObject> =
        dispatchRaw("link_queue", linkPayload(baseUrl, pin)).map { it as? JSONObject ?: JSONObject() }

    fun linkLibrarySearch(baseUrl: String, pin: String?, query: String): Result<JSONObject> =
        dispatchRaw("link_library", linkPayload(baseUrl, pin).put("query", query)).map {
            it as? JSONObject ?: JSONObject()
        }

    fun linkRegisterDevice(baseUrl: String, pin: String?, deviceId: String, deviceName: String): Result<JSONObject> =
        dispatchRaw(
            "link_register_device",
            linkPayload(baseUrl, pin)
                .put("device_id", deviceId)
                .put("device_name", deviceName)
                .put("platform", "android")
        ).map { it as? JSONObject ?: JSONObject() }

    fun linkCommand(baseUrl: String, pin: String?, command: String, args: JSONObject? = null): Result<JSONObject> {
        val payload = linkPayload(baseUrl, pin).put("command", command)
        if (args != null) payload.put("args", args)
        return dispatchRaw("link_command", payload).map { it as? JSONObject ?: JSONObject() }
    }

    fun linkHandoffPull(baseUrl: String, pin: String?): Result<HandoffPullResult> {
        return dispatchRaw("link_handoff_pull", linkPayload(baseUrl, pin)).map { raw ->
            val obj = raw as? JSONObject ?: throw RuntimeException("Empty handoff response")
            val topStream = if (obj.isNull("stream_url")) null else obj.optString("stream_url")
            val topArt = if (obj.isNull("artwork_url")) null else obj.optString("artwork_url")
            val activeTrack = obj.optJSONObject("track")?.let { parseHandoffTrack(it, topStream, topArt) }
            val qArr = obj.optJSONArray("queue") ?: JSONArray()
            val queue = buildList {
                for (i in 0 until qArr.length()) {
                    val item = qArr.optJSONObject(i) ?: continue
                    val parsed = parseHandoffTrack(item, null, null)
                    if (parsed != null) add(parsed)
                }
            }
            HandoffPullResult(
                track = activeTrack,
                positionMs = obj.optLong("position_ms", 0L),
                queue = queue,
                playing = obj.optBoolean("playing", true)
            )
        }
    }

    fun linkHandoffPush(
        baseUrl: String,
        pin: String?,
        track: Track,
        positionMs: Long,
        play: Boolean = true
    ): Result<JSONObject> {
        val payload = linkPayload(baseUrl, pin)
            .put("track_id", track.id)
            .put("title", track.title)
            .put("artist", track.artist)
            .put("position_ms", positionMs)
            .put("play", play)
        return dispatchRaw("link_handoff_push", payload).map { it as? JSONObject ?: JSONObject() }
    }

    private fun linkPayload(baseUrl: String, pin: String?): JSONObject {
        val p = JSONObject().put("base_url", baseUrl)
        if (!pin.isNullOrBlank()) p.put("pin", pin.trim())
        return p
    }

    private fun parseHandoffTrack(obj: JSONObject, fallbackStream: String?, fallbackArt: String?): Track? {
        val stream = (if (obj.isNull("stream_url")) null else obj.optString("stream_url"))
            ?.takeIf { it.isNotBlank() } ?: fallbackStream ?: return null
        val art = (if (obj.isNull("artwork_url")) null else obj.optString("artwork_url"))
            ?.takeIf { it.isNotBlank() } ?: fallbackArt
        val codec = obj.optString("codec").ifBlank { obj.optString("quality", "audio") }.ifBlank { "audio" }.lowercase()
        val id = obj.optString("id").ifBlank { obj.optString("track_id") }.ifBlank { stream }
        val durationMs = if (obj.has("duration_ms") && !obj.isNull("duration_ms")) {
            obj.optLong("duration_ms", 0L)
        } else if (obj.has("duration_secs") && !obj.isNull("duration_secs")) {
            (obj.optDouble("duration_secs", 0.0) * 1000.0).toLong()
        } else {
            0L
        }
        return Track(
            id = id,
            title = obj.optString("title", "Unknown Track"),
            artist = obj.optString("artist", "Unknown Artist"),
            album = obj.optString("album", "Desktop Handoff"),
            durationMs = durationMs.coerceAtLeast(0L),
            uri = stream,
            artworkUri = art,
            codec = codec,
            sampleRateHz = if (obj.isNull("sample_rate_hz")) null else obj.optInt("sample_rate_hz"),
            bitDepth = if (obj.isNull("bit_depth")) null else obj.optInt("bit_depth"),
            bitrateKbps = if (obj.isNull("bitrate_kbps")) null else obj.optInt("bitrate_kbps"),
            qualityTier = if (codec in listOf("flac", "alac", "wav", "aiff", "dsf")) "Lossless" else "High",
            isRemoteStream = true
        )
    }

    private fun parseTrackArray(arr: JSONArray): List<Track> = buildList {
        for (i in 0 until arr.length()) {
            val t = arr.optJSONObject(i) ?: continue
            add(
                Track(
                    id = t.optString("id"),
                    title = t.optString("title"),
                    artist = t.optString("artist"),
                    album = t.optString("album"),
                    genre = t.optString("genre"),
                    durationMs = t.optLong("duration_ms"),
                    uri = t.optString("uri"),
                    artworkUri = if (t.isNull("artwork_uri")) null else t.optString("artwork_uri"),
                    codec = t.optString("codec", "audio"),
                    sampleRateHz = if (t.isNull("sample_rate_hz")) null else t.optInt("sample_rate_hz"),
                    bitDepth = if (t.isNull("bit_depth")) null else t.optInt("bit_depth"),
                    bitrateKbps = if (t.isNull("bitrate_kbps")) null else t.optInt("bitrate_kbps"),
                    qualityTier = t.optString("quality_tier", "Standard"),
                    liked = t.optBoolean("liked", false),
                    playCount = t.optLong("play_count", 0L),
                    lastPlayedAt = if (t.isNull("last_played_at")) null else t.optLong("last_played_at"),
                    addedAt = t.optLong("added_at", 0L)
                )
            )
        }
    }

    private fun parseLyricsDoc(obj: JSONObject): LyricsDocument {
        val linesArr = obj.optJSONArray("lines") ?: JSONArray()
        val lines = buildList {
            for (i in 0 until linesArr.length()) {
                val l = linesArr.optJSONObject(i) ?: continue
                val wArr = l.optJSONArray("words") ?: JSONArray()
                val words = buildList {
                    for (j in 0 until wArr.length()) {
                        val w = wArr.optJSONObject(j) ?: continue
                        add(
                            LyricsWord(
                                startMs = w.optLong("start_ms"),
                                endMs = if (w.isNull("end_ms")) null else w.optLong("end_ms"),
                                text = w.optString("text")
                            )
                        )
                    }
                }
                add(
                    LyricsLine(
                        startMs = l.optLong("start_ms"),
                        endMs = if (l.isNull("end_ms")) null else l.optLong("end_ms"),
                        text = l.optString("text"),
                        words = words
                    )
                )
            }
        }
        return LyricsDocument(
            provider = obj.optString("provider", "local"),
            format = obj.optString("format", "plain"),
            synced = obj.optBoolean("synced", false),
            wordSynced = obj.optBoolean("word_synced", false),
            lines = lines,
            plainText = obj.optString("plain_text", "")
        )
    }
}
