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
    var folderPath: String = "Music"
    var year: Int = 0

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
        case folderPath = "folder_path"
        case year
    }

    init(
        id: String,
        title: String,
        artist: String,
        album: String,
        genre: String,
        durationMs: Int64,
        uri: String,
        artworkUri: String? = nil,
        codec: String,
        sampleRateHz: Int? = nil,
        bitDepth: Int? = nil,
        bitrateKbps: Int? = nil,
        qualityTier: String,
        liked: Bool,
        playCount: Int64,
        lastPlayedAt: Int64? = nil,
        addedAt: Int64,
        isRemoteStream: Bool = false,
        httpHeaders: [String: String] = [:],
        hasAtmos: Bool = false,
        folderPath: String = "Music",
        year: Int = 0
    ) {
        self.id = id; self.title = title; self.artist = artist; self.album = album; self.genre = genre
        self.durationMs = durationMs; self.uri = uri; self.artworkUri = artworkUri; self.codec = codec
        self.sampleRateHz = sampleRateHz; self.bitDepth = bitDepth; self.bitrateKbps = bitrateKbps
        self.qualityTier = qualityTier; self.liked = liked; self.playCount = playCount
        self.lastPlayedAt = lastPlayedAt; self.addedAt = addedAt; self.isRemoteStream = isRemoteStream
        self.httpHeaders = httpHeaders; self.hasAtmos = hasAtmos; self.folderPath = folderPath; self.year = year
    }

    init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        id = try c.decode(String.self, forKey: .id)
        title = try c.decode(String.self, forKey: .title)
        artist = try c.decode(String.self, forKey: .artist)
        album = try c.decode(String.self, forKey: .album)
        genre = (try? c.decode(String.self, forKey: .genre)) ?? ""
        durationMs = (try? c.decode(Int64.self, forKey: .durationMs)) ?? 0
        uri = try c.decode(String.self, forKey: .uri)
        artworkUri = try? c.decodeIfPresent(String.self, forKey: .artworkUri)
        codec = (try? c.decode(String.self, forKey: .codec)) ?? "audio"
        sampleRateHz = try? c.decodeIfPresent(Int.self, forKey: .sampleRateHz)
        bitDepth = try? c.decodeIfPresent(Int.self, forKey: .bitDepth)
        bitrateKbps = try? c.decodeIfPresent(Int.self, forKey: .bitrateKbps)
        qualityTier = (try? c.decode(String.self, forKey: .qualityTier)) ?? "Standard"
        liked = (try? c.decode(Bool.self, forKey: .liked)) ?? false
        playCount = (try? c.decode(Int64.self, forKey: .playCount)) ?? 0
        lastPlayedAt = try? c.decodeIfPresent(Int64.self, forKey: .lastPlayedAt)
        addedAt = (try? c.decode(Int64.self, forKey: .addedAt)) ?? 0
        let rawFolder = (try? c.decode(String.self, forKey: .folderPath)) ?? ""
        folderPath = rawFolder.isEmpty ? "Music" : rawFolder
        year = (try? c.decode(Int.self, forKey: .year)) ?? 0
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
    var isBacking: Bool = false
    var isGap: Bool = false
    var endStated: Bool = false
    var backgroundText: String? = nil
    var backgroundWords: [LyricsWord] = []
    var translation: String? = nil
    var romanization: String? = nil

    enum CodingKeys: String, CodingKey {
        case startMs = "start_ms"
        case endMs = "end_ms"
        case text, words
        case isBacking = "is_backing"
        case isGap = "is_gap"
        case endStated = "end_stated"
        case backgroundText = "background_text"
        case backgroundWords = "background_words"
        case translation, romanization
    }

    init(
        startMs: Int64,
        endMs: Int64?,
        text: String,
        words: [LyricsWord],
        isBacking: Bool = false,
        isGap: Bool = false,
        endStated: Bool = false,
        backgroundText: String? = nil,
        backgroundWords: [LyricsWord] = [],
        translation: String? = nil,
        romanization: String? = nil
    ) {
        self.startMs = startMs
        self.endMs = endMs
        self.text = text
        self.words = words
        self.isBacking = isBacking
        self.isGap = isGap
        self.endStated = endStated
        self.backgroundText = backgroundText
        self.backgroundWords = backgroundWords
        self.translation = translation
        self.romanization = romanization
    }

    init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        startMs = try c.decode(Int64.self, forKey: .startMs)
        endMs = try c.decodeIfPresent(Int64.self, forKey: .endMs)
        text = try c.decode(String.self, forKey: .text)
        words = (try? c.decode([LyricsWord].self, forKey: .words)) ?? []
        isBacking = (try? c.decode(Bool.self, forKey: .isBacking)) ?? false
        isGap = (try? c.decode(Bool.self, forKey: .isGap)) ?? false
        endStated = (try? c.decode(Bool.self, forKey: .endStated)) ?? false
        backgroundText = try? c.decodeIfPresent(String.self, forKey: .backgroundText)
        backgroundWords = (try? c.decode([LyricsWord].self, forKey: .backgroundWords)) ?? []
        translation = try? c.decodeIfPresent(String.self, forKey: .translation)
        romanization = try? c.decodeIfPresent(String.self, forKey: .romanization)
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

struct TopAlbumStat: Identifiable, Codable {
    var id: String { "\(artist)::\(album)" }
    let album: String
    let artist: String
    let playCount: UInt64
    let listeningMinutes: Double

    enum CodingKeys: String, CodingKey {
        case album, artist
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
    let topAlbums: [TopAlbumStat]?
    let peakHour: Int?
    let hourlyClock: [UInt32]

    enum CodingKeys: String, CodingKey {
        case totalPlays = "total_plays"
        case totalListeningMinutes = "total_listening_minutes"
        case uniqueArtists = "unique_artists"
        case uniqueTracks = "unique_tracks"
        case topArtists = "top_artists"
        case topTracks = "top_tracks"
        case topAlbums = "top_albums"
        case peakHour = "peak_hour"
        case hourlyClock = "hourly_clock"
    }

    static let empty = RecapStats(
        totalPlays: 0,
        totalListeningMinutes: 0,
        uniqueArtists: 0,
        uniqueTracks: 0,
        topArtists: [],
        topTracks: [],
        topAlbums: [],
        peakHour: nil,
        hourlyClock: Array(repeating: 0, count: 24)
    )
}

struct RecapSummary: Codable {
    let week: RecapStats
    let month: RecapStats
    let year: RecapStats
    let allTime: RecapStats
    let dayStreak: Int

    enum CodingKeys: String, CodingKey {
        case week, month, year
        case allTime = "all_time"
        case dayStreak = "day_streak"
    }

    static let empty = RecapSummary(week: .empty, month: .empty, year: .empty, allTime: .empty, dayStreak: 0)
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
    var selfId: String { "\(sourceId):\(id)" }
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
    var countryCode: String = ""
    var isLossless: Bool = false

    enum CodingKeys: String, CodingKey {
        case id, name, url, codec, country, tags, favicon
        case bitrateKbps = "bitrate_kbps"
        case countryCode = "country_code"
        case isLossless = "is_lossless"
    }

    init(id: String, name: String, url: String, codec: String, bitrateKbps: Int, country: String, tags: String, favicon: String?, countryCode: String = "", isLossless: Bool = false) {
        self.id = id
        self.name = name
        self.url = url
        self.codec = codec
        self.bitrateKbps = bitrateKbps
        self.country = country
        self.tags = tags
        self.favicon = favicon
        self.countryCode = countryCode
        self.isLossless = isLossless
    }

    init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        id = try c.decode(String.self, forKey: .id)
        name = try c.decode(String.self, forKey: .name)
        url = try c.decode(String.self, forKey: .url)
        codec = try c.decodeIfPresent(String.self, forKey: .codec) ?? "MP3"
        bitrateKbps = try c.decodeIfPresent(Int.self, forKey: .bitrateKbps) ?? 0
        country = try c.decodeIfPresent(String.self, forKey: .country) ?? ""
        tags = try c.decodeIfPresent(String.self, forKey: .tags) ?? ""
        favicon = try c.decodeIfPresent(String.self, forKey: .favicon)
        countryCode = try c.decodeIfPresent(String.self, forKey: .countryCode) ?? ""
        isLossless = try c.decodeIfPresent(Bool.self, forKey: .isLossless) ?? false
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

struct OnlineCatalogueTrack: Identifiable, Codable {
    var id: String { "\(artist)|\(title)|\(trackNumber ?? 0)" }
    let title: String
    let artist: String
    let album: String
    let durationMs: Int64
    let artworkUrl: String
    let trackNumber: Int?
    let discNumber: Int?
    let previewUrl: String?
    let itunesId: String?

    enum CodingKeys: String, CodingKey {
        case title, artist, album
        case durationMs = "duration_ms"
        case artworkUrl = "artwork_url"
        case trackNumber = "track_number"
        case discNumber = "disc_number"
        case previewUrl = "preview_url"
        case itunesId = "itunes_id"
    }
}

struct OnlineCatalogueAlbum: Identifiable, Codable, Equatable {
    let id: String
    let title: String
    let artist: String
    let artworkUrl: String
    let releaseDate: String?
    let year: Int?
    let trackCount: Int?
    let kind: String
    let url: String

    enum CodingKeys: String, CodingKey {
        case id, title, artist, year, kind, url
        case artworkUrl = "artwork_url"
        case releaseDate = "release_date"
        case trackCount = "track_count"
    }
}

struct OnlineArtistPage: Codable {
    let artist: String
    let artistId: String?
    let heroUrl: String?
    let logoUrl: String?
    let logoAspect: Double
    let motionUrl: String?
    let biography: String?
    let url: String
    let topSongs: [OnlineCatalogueTrack]
    let albums: [OnlineCatalogueAlbum]

    enum CodingKeys: String, CodingKey {
        case artist, biography, url, albums
        case artistId = "artist_id"
        case heroUrl = "hero_url"
        case logoUrl = "logo_url"
        case logoAspect = "logo_aspect"
        case motionUrl = "motion_url"
        case topSongs = "top_songs"
    }
}

struct OnlineAlbumPage: Codable {
    let title: String
    let artist: String
    let collectionId: String?
    let artworkUrl: String
    let releaseDate: String?
    let year: Int?
    let genre: String?
    let copyright: String?
    let url: String
    let tracks: [OnlineCatalogueTrack]
    let moreByArtist: [OnlineCatalogueAlbum]

    enum CodingKeys: String, CodingKey {
        case title, artist, year, genre, copyright, url, tracks
        case collectionId = "collection_id"
        case artworkUrl = "artwork_url"
        case releaseDate = "release_date"
        case moreByArtist = "more_by_artist"
    }
}

struct AccountTransferResult: Codable {
    let imported: [String]
    let count: Int
}

struct MusicVideoMatch: Codable {
    let videoId: String?
    let thumbnailUrl: String?
    let cached: Bool

    enum CodingKeys: String, CodingKey {
        case cached
        case videoId = "video_id"
        case thumbnailUrl = "thumbnail_url"
    }
}

struct LyricsSearchCandidate: Codable, Identifiable {
    let id: Int64
    let title: String
    let artist: String
    let album: String
    let durationSec: Int64
    let synced: Bool
    let provider: String
    let syncedLyrics: String?
    let plainLyrics: String?

    enum CodingKeys: String, CodingKey {
        case id, title, artist, album, synced, provider
        case durationSec = "duration_sec"
        case syncedLyrics = "synced_lyrics"
        case plainLyrics = "plain_lyrics"
    }
}

struct RadioNowPlaying: Codable {
    let artist: String
    let title: String
    let display: String
    let artworkUrl: String?

    enum CodingKeys: String, CodingKey {
        case artist, title, display
        case artworkUrl = "artwork_url"
    }
}

struct DiscoveryTrack: Codable, Identifiable {
    let id: String
    let title: String
    let artist: String
    let album: String
    let durationMs: Int64
    let artworkUrl: String?
    let videoId: String?
    let sourceProvider: String

    enum CodingKeys: String, CodingKey {
        case id, title, artist, album
        case durationMs = "duration_ms"
        case artworkUrl = "artwork_url"
        case videoId = "video_id"
        case sourceProvider = "source_provider"
    }
}

struct DiscoveryShelf: Codable, Identifiable {
    let id: String
    let title: String
    let subtitle: String
    let artworkUrl: String?
    let tracks: [DiscoveryTrack]

    enum CodingKeys: String, CodingKey {
        case id, title, subtitle, tracks
        case artworkUrl = "artwork_url"
    }
}

struct DiscoveryArtist: Codable, Identifiable {
    var id: String { name }
    let name: String
    let subtitle: String
    let artworkUrl: String?

    enum CodingKeys: String, CodingKey {
        case name, subtitle
        case artworkUrl = "artwork_url"
    }
}

struct DiscoveryAlbum: Codable, Identifiable {
    var id: String { "\(artist)|\(title)" }
    let title: String
    let artist: String
    let artworkUrl: String?
    let year: Int?

    enum CodingKeys: String, CodingKey {
        case title, artist, year
        case artworkUrl = "artwork_url"
    }
}

struct DiscoveryFeed: Codable {
    let provider: String
    let username: String
    let mixes: [DiscoveryShelf]
    let freshFinds: [DiscoveryTrack]
    let quickPicks: [DiscoveryTrack]
    let artists: [DiscoveryArtist]
    let albums: [DiscoveryAlbum]
    let error: String?

    enum CodingKeys: String, CodingKey {
        case provider, username, mixes, artists, albums, error
        case freshFinds = "fresh_finds"
        case quickPicks = "quick_picks"
    }
}

struct MotionCoverResult: Codable, Equatable {
    let url: String
    let verticalUrl: String?
    let source: String
    let isSpotifyCanvas: Bool
    let isHls: Bool

    enum CodingKeys: String, CodingKey {
        case url, source
        case verticalUrl = "vertical_url"
        case isSpotifyCanvas = "is_spotify_canvas"
        case isHls = "is_hls"
    }
}

struct PlayHistoryEntry: Codable, Identifiable {
    let id: Int64
    let trackId: String
    let title: String
    let artist: String
    let album: String
    let artworkUri: String?
    let durationPlayedMs: Int64
    let playedAt: Int64

    enum CodingKeys: String, CodingKey {
        case id, title, artist, album
        case trackId = "track_id"
        case artworkUri = "artwork_uri"
        case durationPlayedMs = "duration_played_ms"
        case playedAt = "played_at"
    }
}

enum LibrarySortOrder: String, CaseIterable, Identifiable {
    case mostRecent = "most_recent"
    case oldest = "oldest"
    case titleAsc = "title_asc"
    case titleDesc = "title_desc"
    case artist = "artist"
    case album = "album"
    case mostPlayed = "most_played"
    case duration = "duration"

    var id: String { rawValue }
    var label: String {
        switch self {
        case .mostRecent: return "Most Recent"
        case .oldest: return "Oldest"
        case .titleAsc: return "Title A–Z"
        case .titleDesc: return "Title Z–A"
        case .artist: return "Artist"
        case .album: return "Album"
        case .mostPlayed: return "Most Played"
        case .duration: return "Duration"
        }
    }
}

enum DetailDestination: Identifiable, Equatable {
    case album(title: String, artist: String, year: Int, collectionId: String?, artworkUrl: String?, initialOnline: Bool)
    case artist(name: String, appleArtistId: String?, initialOnline: Bool)

    var id: String {
        switch self {
        case .album(let title, let artist, _, _, _, _): return "album|\(artist)|\(title)"
        case .artist(let name, _, _): return "artist|\(name)"
        }
    }
}
