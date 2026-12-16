package com.lokal.music.nativeapp.model

data class Track(
    val id: String,
    val title: String,
    val artist: String,
    val album: String,
    val genre: String = "",
    val durationMs: Long = 0L,
    val uri: String,
    val artworkUri: String? = null,
    val codec: String = "audio",
    val sampleRateHz: Int? = null,
    val bitDepth: Int? = null,
    val bitrateKbps: Int? = null,
    val qualityTier: String = "Standard",
    val liked: Boolean = false,
    val playCount: Long = 0L,
    val lastPlayedAt: Long? = null,
    val addedAt: Long = 0L,
    val isRemoteStream: Boolean = false
)

data class Playlist(
    val id: String,
    val name: String,
    val description: String,
    val trackCount: Long,
    val createdAt: Long
)

data class SmartMix(
    val id: String,
    val title: String,
    val subtitle: String,
    val tracks: List<Track>
)

data class LyricsWord(
    val startMs: Long,
    val endMs: Long?,
    val text: String
)

data class LyricsLine(
    val startMs: Long,
    val endMs: Long?,
    val text: String,
    val words: List<LyricsWord>
)

data class LyricsDocument(
    val provider: String,
    val format: String,
    val synced: Boolean,
    val wordSynced: Boolean,
    val lines: List<LyricsLine>,
    val plainText: String
)

data class EqBand(
    val index: Int,
    val frequencyHz: Int,
    val label: String
)

data class EqPreset(
    val id: String,
    val name: String,
    val description: String,
    val gainsDb: List<Float>
)

data class EqCatalog(
    val bands: List<EqBand>,
    val presets: List<EqPreset>
)

data class SignalPathStage(
    val title: String,
    val detail: String,
    val altersSignal: Boolean
)

data class SignalPathVerdict(
    val qualityTier: String,
    val qualityLabel: String,
    val isBitPerfect: Boolean,
    val verdictTitle: String,
    val verdictDetail: String,
    val stages: List<SignalPathStage>,
    val warnings: List<String>
)

data class TopArtistStat(
    val artist: String,
    val playCount: Long,
    val listeningMinutes: Double
)

data class TopTrackStat(
    val trackId: String,
    val title: String,
    val artist: String,
    val playCount: Long,
    val listeningMinutes: Double
)

data class RecapStats(
    val totalPlays: Long,
    val totalListeningMinutes: Double,
    val uniqueArtists: Int,
    val uniqueTracks: Int,
    val topArtists: List<TopArtistStat>,
    val topTracks: List<TopTrackStat>,
    val hourlyClock: List<Int>
)

data class DiscoveredDevice(
    val id: String,
    val name: String,
    val platform: String,
    val version: String,
    val host: String,
    val port: Int,
    val baseUrl: String,
    val playing: Boolean,
    val title: String?,
    val artist: String?,
    val positionMs: Long,
    val durationMs: Long,
    val pinRequired: Boolean
)

data class DesktopRemoteState(
    val connected: Boolean = false,
    val deviceName: String = "",
    val baseUrl: String = "",
    val playing: Boolean = false,
    val trackId: String? = null,
    val title: String = "",
    val artist: String = "",
    val album: String = "",
    val artworkUrl: String? = null,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val volume: Float = 1.0f,
    val shuffle: Boolean = false,
    val repeatMode: String = "off",
    val liked: Boolean = false,
    val speed: Float = 1.0f,
    val eqEnabled: Boolean = false,
    val syncedAtElapsedMs: Long = 0L
)

data class DesktopQueueItem(
    val id: String,
    val title: String,
    val artist: String,
    val album: String,
    val durationMs: Long,
    val artworkUrl: String? = null,
    val isCurrent: Boolean = false
)

data class HandoffPullResult(
    val track: Track?,
    val positionMs: Long,
    val queue: List<Track>,
    val playing: Boolean
)

enum class RepeatMode {
    OFF, ALL, ONE
}

enum class AccentTheme(val id: String, val label: String, val hex: Long, val secondaryHex: Long) {
    ACID_LIME("acid_lime", "Lokal Acid Lime", 0xFFD4FF00, 0xFF00F0FF),
    ELECTRIC_VIOLET("electric_violet", "Electric Violet", 0xFF9B6DFF, 0xFF00F0FF),
    CYBER_CYAN("cyber_cyan", "Cyber Cyan", 0xFF00F0FF, 0xFF9B6DFF),
    ROSE_GOLD("rose_gold", "Rose Gold", 0xFFFF7EB3, 0xFFFFB86C),
    OLED("oled", "OLED Pure", 0xFFFFFFFF, 0xFF9E9EB3);

    companion object {
        fun fromId(id: String?): AccentTheme =
            entries.firstOrNull { it.id == id } ?: ACID_LIME
    }
}
