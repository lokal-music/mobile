import Foundation
import SwiftUI

struct Track: Identifiable, Codable, Equatable {
    let id: String
    var title: String
    var artist: String
    var album: String
    var genre: String
    var durationMs: Int64
    var uri: String
    var artworkUri: String?
    var codec: String
    var sampleRateHz: Int?
    var bitDepth: Int?
    var bitrateKbps: Int?
    var qualityTier: String
    var liked: Bool
    var playCount: Int64
    var lastPlayedAt: Int64?
    var addedAt: Int64
    var isRemoteStream: Bool = false
    var httpHeaders: [String: String] = [:]
    var hasAtmos: Bool = false

    enum CodingKeys: String, CodingKey {
        case id, title, artist, album, genre, uri, codec, liked
        case durationMs = "duration_ms"
        case artworkUri = "artwork_uri"
        case sampleRateHz = "sample_rate_hz"
        case bitDepth = "bit_depth"
        case bitrateKbps = "bitrate_kbps"
        case qualityTier = "quality_tier"
        case playCount = "play_count"
        case lastPlayedAt = "last_played_at"
        case addedAt = "added_at"
    }
}

struct PlaylistModel: Identifiable, Codable, Equatable {
    let id: String
    let name: String
    let description: String
    let trackCount: Int64
    let createdAt: Int64

    enum CodingKeys: String, CodingKey {
        case id, name, description
        case trackCount = "track_count"
        case createdAt = "created_at"
    }
}

struct SmartMix: Identifiable, Codable {
    let id: String
    let title: String
    let subtitle: String
    let tracks: [Track]
}

struct LyricsWord: Codable, Equatable {
    let startMs: Int64
    let endMs: Int64?
    let text: String

    enum CodingKeys: String, CodingKey {
        case startMs = "start_ms"
        case endMs = "end_ms"
        case text
    }
}

struct LyricsLine: Codable, Equatable, Identifiable {
    var id: Int64 { startMs }
    let startMs: Int64
    let endMs: Int64?
    let text: String
    let words: [LyricsWord]

    enum CodingKeys: String, CodingKey {
        case startMs = "start_ms"
        case endMs = "end_ms"
        case text, words
    }
}

struct LyricsDocument: Codable {
    let provider: String
    let format: String
    let synced: Bool
    let wordSynced: Bool
    let lines: [LyricsLine]
    let plainText: String

    enum CodingKeys: String, CodingKey {
        case provider, format, synced, lines
        case wordSynced = "word_synced"
        case plainText = "plain_text"
    }
}

struct EqBand: Identifiable, Codable {
    var id: Int { index }
    let index: Int
    let frequencyHz: Int
    let label: String

    enum CodingKeys: String, CodingKey {
        case index, label
        case frequencyHz = "frequency_hz"
    }
}

struct EqPreset: Identifiable, Codable {
    let id: String
    let name: String
    let description: String
    let gainsDb: [Float]

    enum CodingKeys: String, CodingKey {
        case id, name, description
        case gainsDb = "gains_db"
    }
}

struct EqCatalog: Codable {
    let bands: [EqBand]
    let presets: [EqPreset]
}

struct SignalPathStage: Identifiable, Codable {
    var id: String { title + detail }
    let title: String
    let detail: String
    let altersSignal: Bool

    enum CodingKeys: String, CodingKey {
        case title, detail
        case altersSignal = "alters_signal"
    }
}

struct SignalPathVerdict: Codable {
    let qualityTier: String
    let qualityLabel: String
    let isBitPerfect: Bool
    let verdictTitle: String
    let verdictDetail: String
    let stages: [SignalPathStage]
    let warnings: [String]

    enum CodingKeys: String, CodingKey {
        case qualityTier = "quality_tier"
        case qualityLabel = "quality_label"
        case isBitPerfect = "is_bit_perfect"
        case verdictTitle = "verdict_title"
        case verdictDetail = "verdict_detail"
        case stages, warnings
    }
}

struct TopArtistStat: Identifiable, Codable {
    var id: String { artist }
    let artist: String
    let playCount: UInt64
    let listeningMinutes: Double

    enum CodingKeys: String, CodingKey {
        case artist
        case playCount = "play_count"
        case listeningMinutes = "listening_minutes"
    }
}

struct TopTrackStat: Identifiable, Codable {
    var id: String { trackId }
    let trackId: String
    let title: String
    let artist: String
    let playCount: UInt64
    let listeningMinutes: Double

    enum CodingKeys: String, CodingKey {
        case title, artist
        case trackId = "track_id"
        case playCount = "play_count"
        case listeningMinutes = "listening_minutes"
    }
}

struct RecapStats: Codable {
    let totalPlays: UInt64
    let totalListeningMinutes: Double
    let uniqueArtists: Int
    let uniqueTracks: Int
    let topArtists: [TopArtistStat]
    let topTracks: [TopTrackStat]
    let hourlyClock: [UInt32]

    enum CodingKeys: String, CodingKey {
        case totalPlays = "total_plays"
        case totalListeningMinutes = "total_listening_minutes"
        case uniqueArtists = "unique_artists"
        case uniqueTracks = "unique_tracks"
        case topArtists = "top_artists"
        case topTracks = "top_tracks"
        case hourlyClock = "hourly_clock"
    }

    static let empty = RecapStats(
        totalPlays: 0,
        totalListeningMinutes: 0,
        uniqueArtists: 0,
        uniqueTracks: 0,
        topArtists: [],
        topTracks: [],
        hourlyClock: Array(repeating: 0, count: 24)
    )
}

struct DiscoveredDevice: Identifiable, Codable {
    let id: String
    let name: String
    let platform: String
    let version: String
    let host: String
    let port: Int
    let baseUrl: String
    let playing: Bool
    let title: String?
    let artist: String?
    let positionMs: Int64
    let durationMs: Int64
    let pinRequired: Bool

    enum CodingKeys: String, CodingKey {
        case id, name, platform, version, host, port, playing, title, artist
        case baseUrl = "base_url"
        case positionMs = "position_ms"
        case durationMs = "duration_ms"
        case pinRequired = "pin_required"
    }
}

struct DesktopRemoteState {
    var connected: Bool = false
    var deviceName: String = ""
    var baseUrl: String = ""
    var playing: Bool = false
    var trackId: String? = nil
    var title: String = ""
    var artist: String = ""
    var album: String = ""
    var artworkUrl: String? = nil
    var positionMs: Int64 = 0
    var durationMs: Int64 = 0
    var volume: Float = 1.0
    var shuffle: Bool = false
    var repeatMode: String = "off"
    var liked: Bool = false
    var speed: Float = 1.0
    var syncedAt: Date = Date()
}

struct DesktopQueueItem: Identifiable {
    let id: String
    let title: String
    let artist: String
    let album: String
    let durationMs: Int64
    let isCurrent: Bool
}

struct CoverFlowAlbum: Identifiable, Equatable {
    let key: String
    let album: String
    let artist: String
    let artworkUri: String?
    let tracks: [Track]
    let specSummary: String

    var id: String { key }
}

enum PlayerArtworkStyle: String, CaseIterable, Identifiable {
    case cover
    case rotatingCD
    case fullscreenCover

    var id: String { rawValue }

    var label: String {
        switch self {
        case .cover: return "Cover"
        case .rotatingCD: return "Rotating CD"
        case .fullscreenCover: return "Fullscreen"
        }
    }
}

enum RepeatMode: String {
    case off, all, one
}

enum AccentTheme: String, CaseIterable, Identifiable {
    case acidLime = "acid_lime"
    case electricViolet = "electric_violet"
    case cyberCyan = "cyber_cyan"
    case roseGold = "rose_gold"
    case oled = "oled"

    var id: String { rawValue }

    var label: String {
        switch self {
        case .acidLime: return "Lokal Acid"
        case .electricViolet: return "Electric Violet"
        case .cyberCyan: return "Cyber Cyan"
        case .roseGold: return "Rose Gold"
        case .oled: return "Pure OLED"
        }
    }

    var shortLabel: String {
        switch self {
        case .acidLime: return "Acid"
        case .electricViolet: return "Violet"
        case .cyberCyan: return "Cyan"
        case .roseGold: return "Rose"
        case .oled: return "OLED"
        }
    }

    var primaryColor: Color {
        switch self {
        case .acidLime: return Color(red: 0.83, green: 1.0, blue: 0.0)
        case .electricViolet: return Color(red: 0.61, green: 0.43, blue: 1.0)
        case .cyberCyan: return Color(red: 0.0, green: 0.94, blue: 1.0)
        case .roseGold: return Color(red: 1.0, green: 0.49, blue: 0.70)
        case .oled: return .white
        }
    }

    var secondaryColor: Color {
        switch self {
        case .acidLime: return Color(red: 0.0, green: 0.94, blue: 1.0)
        case .electricViolet: return Color(red: 0.0, green: 0.94, blue: 1.0)
        case .cyberCyan: return Color(red: 0.61, green: 0.43, blue: 1.0)
        case .roseGold: return Color(red: 1.0, green: 0.72, blue: 0.42)
        case .oled: return Color(red: 0.62, green: 0.62, blue: 0.70)
        }
    }

    var backgroundColor: Color {
        self == .oled ? .black : Color(red: 0.039, green: 0.039, blue: 0.059) // #0A0A0F
    }

    var cardColor: Color {
        self == .oled ? Color(red: 0.043, green: 0.043, blue: 0.063) : Color(red: 0.075, green: 0.075, blue: 0.106) // #13131B
    }

    var elevatedColor: Color {
        self == .oled ? Color(red: 0.071, green: 0.071, blue: 0.102) : Color(red: 0.102, green: 0.102, blue: 0.149) // #1A1A26
    }
}

func formatTimeMs(_ ms: Int64) -> String {
    let totalSec = max(0, Int(ms / 1000))
    return String(format: "%d:%02d", totalSec / 60, totalSec % 60)
}

// MARK: - Accounts, Online Sources, HTTP Add-ons, Network Servers & Radio

struct AccountsStatus: Codable {
    var listenbrainzConnected: Bool
    var listenbrainzUsername: String
    var lastfmHasApiKeys: Bool
    var lastfmConnected: Bool
    var lastfmUsername: String
    var spotifyConnected: Bool
    var spotifyUsername: String
    var spotifyAutoUpdatePlaylists: Bool
    var spotifySyncLikes: Bool
    var ytmConnected: Bool
    var ytmUsername: String

    enum CodingKeys: String, CodingKey {
        case listenbrainzConnected = "listenbrainz_connected"
        case listenbrainzUsername = "listenbrainz_username"
        case lastfmHasApiKeys = "lastfm_has_api_keys"
        case lastfmConnected = "lastfm_connected"
        case lastfmUsername = "lastfm_username"
        case spotifyConnected = "spotify_connected"
        case spotifyUsername = "spotify_username"
        case spotifyAutoUpdatePlaylists = "spotify_auto_update_playlists"
        case spotifySyncLikes = "spotify_sync_likes"
        case ytmConnected = "ytm_connected"
        case ytmUsername = "ytm_username"
    }

    static let empty = AccountsStatus(
        listenbrainzConnected: false,
        listenbrainzUsername: "",
        lastfmHasApiKeys: false,
        lastfmConnected: false,
        lastfmUsername: "",
        spotifyConnected: false,
        spotifyUsername: "",
        spotifyAutoUpdatePlaylists: false,
        spotifySyncLikes: false,
        ytmConnected: false,
        ytmUsername: ""
    )
}

struct OnlineSourceConfig: Codable {
    var kouzuEnabled: Bool
    var kouzuHasKey: Bool
    var monochromeEnabled: Bool
    var soundcloudEnabled: Bool
    var ytmCatalogueEnabled: Bool
    var globalCatalogue: String
    var sourcePriority: [String]

    enum CodingKeys: String, CodingKey {
        case kouzuEnabled = "kouzu_enabled"
        case kouzuHasKey = "kouzu_has_key"
        case monochromeEnabled = "monochrome_enabled"
        case soundcloudEnabled = "soundcloud_enabled"
        case ytmCatalogueEnabled = "ytm_catalogue_enabled"
        case globalCatalogue = "global_catalogue"
        case sourcePriority = "source_priority"
    }

    static let defaultConfig = OnlineSourceConfig(
        kouzuEnabled: false,
        kouzuHasKey: false,
        monochromeEnabled: false,
        soundcloudEnabled: true,
        ytmCatalogueEnabled: true,
        globalCatalogue: "ytm",
        sourcePriority: ["kouzu", "monochrome", "soundcloud", "ytm"]
    )
}

struct OnlineTrack: Identifiable, Codable {
    let id: String
    let title: String
    let artist: String
    let album: String
    let durationMs: Int64
    let artworkUrl: String?
    let streamUrl: String
    let headers: [String: String]
    let sourceId: String
    let sourceName: String
    let codec: String
    let quality: String
    let needsStreamResolve: Bool

    enum CodingKeys: String, CodingKey {
        case id, title, artist, album, headers, codec, quality
        case durationMs = "duration_ms"
        case artworkUrl = "artwork_url"
        case streamUrl = "stream_url"
        case sourceId = "source_id"
        case sourceName = "source_name"
        case needsStreamResolve = "needs_stream_resolve"
    }
}

struct OnlineSearchResult: Codable {
    let tracks: [OnlineTrack]
    let errors: [String: String]
}

struct HttpAddon: Identifiable, Codable {
    let id: String
    let label: String
    let endpoint: String
    let manifestUrl: String?
    let signingKey: String
    let enabled: Bool
    let createdAt: Int64

    enum CodingKeys: String, CodingKey {
        case id, label, endpoint, enabled
        case manifestUrl = "manifest_url"
        case signingKey = "signing_key"
        case createdAt = "created_at"
    }
}

struct NetworkServer: Identifiable, Codable {
    let id: String
    let label: String
    let protocolName: String
    let baseUrl: String
    let username: String
    let hasCredentials: Bool
    let lastSyncedAt: Int64?
    let trackCount: Int64
    let createdAt: Int64

    enum CodingKeys: String, CodingKey {
        case id, label, username
        case protocolName = "protocol"
        case baseUrl = "base_url"
        case hasCredentials = "has_credentials"
        case lastSyncedAt = "last_synced_at"
        case trackCount = "track_count"
        case createdAt = "created_at"
    }
}

struct RadioStation: Identifiable, Codable {
    let id: String
    let name: String
    let url: String
    let codec: String
    let bitrateKbps: Int
    let country: String
    let tags: String
    let favicon: String?

    enum CodingKeys: String, CodingKey {
        case id, name, url, codec, country, tags, favicon
        case bitrateKbps = "bitrate_kbps"
    }
}

struct CastDevice: Identifiable, Codable, Equatable {
    let id: String
    let name: String
    let backend: String
    let isSonos: Bool
    let locationUrl: String?
    let controlUrl: String?
    let renderingControlUrl: String?
    let topologyControlUrl: String?
    let groupRenderingControlUrl: String?

    enum CodingKeys: String, CodingKey {
        case id, name, backend
        case isSonos = "is_sonos"
        case locationUrl = "location_url"
        case controlUrl = "control_url"
        case renderingControlUrl = "rendering_control_url"
        case topologyControlUrl = "topology_control_url"
        case groupRenderingControlUrl = "group_rendering_control_url"
    }
}

struct DlnaPositionInfo: Codable {
    let positionMs: Int64
    let durationMs: Int64
    let playing: Bool
    let transportState: String

    enum CodingKeys: String, CodingKey {
        case playing
        case positionMs = "position_ms"
        case durationMs = "duration_ms"
        case transportState = "transport_state"
    }
}
