export type PrimaryTab = 'home' | 'library' | 'search' | 'you';
export type HomeMode = 'local' | 'discovery' | 'flow';
export type LibrarySection =
  | 'albums'
  | 'songs'
  | 'artists'
  | 'genres'
  | 'folders'
  | 'playlists'
  | 'radio'
  | 'videos';

export type LayoutMode = 'adaptive' | 'desktop' | 'tablet' | 'mobile';
export type SeekbarStyle = 'waveform' | 'line';
export type PlayerArtworkStyle = 'cover' | 'rotating_cd' | 'canvas';
export type RenderingBudget = 'full' | 'performance' | 'ultra';
export type AtmosSpatialMode = 'off' | 'dolby_atmos' | 'binaural_studio' | 'concert_hall';
export type DiscoveryProviderId =
  | 'all'
  | 'spotify'
  | 'youtube_music'
  | 'lastfm'
  | 'listenbrainz'
  | 'addons_radio';
export type YoutubeMusicClient = 'InnerTubeX' | 'WEB_REMIX' | 'IOS_MUSIC' | 'TV_EMBEDDED';
export type RepeatMode = 'off' | 'all' | 'one';
export type RecapPeriod = 'weekly' | 'monthly' | 'yearly';

export interface DiscoveryPreferences {
  enabledProviders: Exclude<DiscoveryProviderId, 'all'>[];
  hiddenShelves: string[];
}

export type LokalThemeId = 'dark' | 'oled' | 'light' | 'midnight' | 'warm' | 'ocean';

export interface LokalThemeTokens {
  id: LokalThemeId;
  label: string;
  bg: string;
  surface: string;
  surface2: string;
  surface3: string;
  border: string;
  border2: string;
  text: string;
  muted: string;
  muted2: string;
  isLight: boolean;
  defaultAccent: string;
}

export const LOKAL_THEMES: LokalThemeTokens[] = [
  {
    id: 'dark',
    label: 'Dark',
    bg: '#0A0A0A',
    surface: '#111111',
    surface2: '#181818',
    surface3: '#202020',
    border: '#242426',
    border2: '#333338',
    text: '#EDEDED',
    muted: '#8C8C93',
    muted2: '#5A5A60',
    isLight: false,
    defaultAccent: '#E8FF57',
  },
  {
    id: 'oled',
    label: 'OLED Black',
    bg: '#000000',
    surface: '#0A0A0A',
    surface2: '#121212',
    surface3: '#1A1A1A',
    border: '#1F1F22',
    border2: '#2C2C30',
    text: '#FFFFFF',
    muted: '#8A8A91',
    muted2: '#55555B',
    isLight: false,
    defaultAccent: '#E8FF57',
  },
  {
    id: 'light',
    label: 'Light',
    bg: '#F5F5F7',
    surface: '#FFFFFF',
    surface2: '#F2F2F5',
    surface3: '#E8E8EE',
    border: '#E2E2E8',
    border2: '#D0D0D8',
    text: '#161618',
    muted: '#66666E',
    muted2: '#9898A2',
    isLight: true,
    defaultAccent: '#7C6AFF',
  },
  {
    id: 'midnight',
    label: 'Midnight',
    bg: '#0D1117',
    surface: '#151B23',
    surface2: '#1D242E',
    surface3: '#27303C',
    border: '#2B3440',
    border2: '#3D4856',
    text: '#E1E7EF',
    muted: '#8B949E',
    muted2: '#636C76',
    isLight: false,
    defaultAccent: '#58A6FF',
  },
  {
    id: 'warm',
    label: 'Warm Studio',
    bg: '#16120F',
    surface: '#1F1915',
    surface2: '#29211C',
    surface3: '#342A24',
    border: '#3D312A',
    border2: '#504037',
    text: '#F2EAE2',
    muted: '#A69588',
    muted2: '#75665B',
    isLight: false,
    defaultAccent: '#FF9F43',
  },
  {
    id: 'ocean',
    label: 'Ocean',
    bg: '#091522',
    surface: '#0E2034',
    surface2: '#142B44',
    surface3: '#1B3756',
    border: '#1E3C5C',
    border2: '#2A4E74',
    text: '#E4F0FC',
    muted: '#7EA2C4',
    muted2: '#527394',
    isLight: false,
    defaultAccent: '#57FFD4',
  },
];

export interface LokalAccentPreset {
  name: string;
  hex: string;
  dim: string;
}

/** Exact 12 presets in Lokal Desktop order (lokal_tokens.dart) */
export const LOKAL_ACCENT_PRESETS: LokalAccentPreset[] = [
  { name: 'Lime', hex: '#E8FF57', dim: '#C8DF47' },
  { name: 'Purple', hex: '#7C6AFF', dim: '#6452E6' },
  { name: 'Pink', hex: '#FF6AA8', dim: '#E0528F' },
  { name: 'Orange', hex: '#FF9F43', dim: '#E08630' },
  { name: 'Blue', hex: '#58A6FF', dim: '#3B8CEB' },
  { name: 'Red', hex: '#FF5757', dim: '#E04242' },
  { name: 'Teal', hex: '#57FFD4', dim: '#4AE8C0' },
  { name: 'White', hex: '#FFFFFF', dim: '#E0E0E0' },
  { name: 'Yellow', hex: '#FFEC57', dim: '#E8D44A' },
  { name: 'Cyan', hex: '#57FFEC', dim: '#4AE8D4' },
  { name: 'Magenta', hex: '#FF57EC', dim: '#E04AD4' },
  { name: 'Gray', hex: '#888888', dim: '#666666' },
];

export type AudioQualityTier = 'Hi-Res Lossless' | 'Lossless' | 'High' | 'Standard';

export interface LyricsWord {
  startMs: number;
  endMs: number;
  text: string;
}

export interface LyricsLine {
  startMs: number;
  endMs: number;
  text: string;
  translation?: string;
  romanization?: string;
  isDuetRight?: boolean;
  isBackground?: boolean;
  words?: LyricsWord[];
}

export interface LyricsDocument {
  provider: string;
  format: 'TTML' | 'LRC' | 'Plain';
  synced: boolean;
  wordSynced: boolean;
  lines: LyricsLine[];
  plainText: string;
}

export interface SynthProfile {
  rootHz: number;
  chordIntervals: number[];
  bpm: number;
  warmth: number;
  pulseStyle: 'pad' | 'arp' | 'tape' | 'ambient';
}

export interface Track {
  id: string;
  title: string;
  artist: string;
  album: string;
  year: number;
  genre: string;
  folderPath: string;
  durationMs: number;
  codec: string;
  sampleRateHz?: number;
  bitDepth?: number;
  bitrateKbps?: number;
  qualityTier: AudioQualityTier;
  suspectLossless?: boolean;
  artworkUri?: string;
  liked: boolean;
  playCount: number;
  addedAt: number;
  waveformPeaks: number[];
  objectUrl?: string;
  isRemoteStream?: boolean;
  sourceLabel?: string;
  hasMusicVideo?: boolean;
  hasAtmos?: boolean;
  youtubeVideoId?: string;
  lyrics?: LyricsDocument;
  synth?: SynthProfile;
}

export interface Playlist {
  id: string;
  name: string;
  description?: string;
  trackIds: string[];
  createdAt: number;
  linkedSource?: {
    provider: 'Spotify' | 'Apple Music' | 'Tidal' | 'Qobuz' | 'YouTube Music';
    url: string;
    lastSyncedAt: number;
    matchedCount: number;
    totalCount: number;
  };
}

export interface SmartPlaylistDef {
  id: string;
  name: string;
  ruleSummary: string;
  match: (t: Track) => boolean;
}

export interface SmartMix {
  id: string;
  title: string;
  subtitle: string;
  category: string;
  tracks: Track[];
}

export type FlowMood =
  | 'Focus'
  | 'Late Night'
  | 'Warm Analog'
  | 'High Energy'
  | 'Melancholic'
  | 'Audiophile';

export interface FlowConfig {
  mood: FlowMood;
  discoveryAxis: number; // 0 (familiar) to 100 (deep cuts)
  energyAxis: number; // 0 (calm) to 100 (energetic)
  losslessOnly: boolean;
  excludedGenres: string[];
  bannedTrackIds: string[];
}

export interface RadioStation {
  id: string;
  name: string;
  tagline: string;
  genre: string;
  country: string;
  codec: string;
  bitrateKbps: number;
  isLossless?: boolean;
  favorite: boolean;
  synth: SynthProfile;
  artworkUri?: string;
}

export interface EqBand {
  index: number;
  frequencyHz: number;
  label: string;
}

export interface EqPreset {
  id: string;
  name: string;
  description: string;
  gainsDb: number[];
}

export interface AutoEqProfile {
  id: string;
  brand: string;
  model: string;
  formFactor: 'Over-Ear' | 'IEM' | 'TWS';
  gainsDb: number[];
}

export interface SignalPathStage {
  title: string;
  detail: string;
  altersSignal: boolean;
}

export interface SignalPathVerdict {
  qualityTier: AudioQualityTier;
  qualityLabel: string;
  isBitPerfect: boolean;
  verdictTitle: string;
  verdictDetail: string;
  stages: SignalPathStage[];
  warnings: string[];
}

export interface PlayEvent {
  trackId: string;
  artist: string;
  title: string;
  durationSec: number;
  timestampMs: number;
}

export interface TopArtistStat {
  artist: string;
  playCount: number;
  listeningMinutes: number;
}

export interface TopTrackStat {
  trackId: string;
  title: string;
  artist: string;
  playCount: number;
  listeningMinutes: number;
}

export interface RecapStats {
  totalPlays: number;
  totalListeningMinutes: number;
  uniqueArtists: number;
  uniqueTracks: number;
  topArtists: TopArtistStat[];
  topTracks: TopTrackStat[];
  hourlyClock: number[];
  streakDays: number;
  listeningPersonality: string;
}

export interface MilestoneRecord {
  id: string;
  title: string;
  detail: string;
  unlocked: boolean;
  progressText: string;
}

export interface LyricsSourceConfig {
  id: string;
  name: string;
  capability: string;
  enabled: boolean;
}

export interface AddonSource {
  id: string;
  name: string;
  manifestUrl: string;
  quality: string;
  enabled: boolean;
  status: 'Ready' | 'Needs Auth' | 'Offline';
}

export interface NetworkServer {
  id: string;
  name: string;
  protocol: 'Subsonic / Navidrome' | 'Jellyfin' | 'WebDAV' | 'SMB / NAS' | 'UPnP / DLNA';
  url: string;
  username: string;
  connected: boolean;
  trackCount: number;
}

export interface ConnectedAccounts {
  spotify: {
    connected: boolean;
    username: string;
    syncLikedSongs: boolean;
    authMode?: 'cookie' | 'oauth';
  };
  youtubeMusic: {
    connected: boolean;
    username: string;
    authMode?: 'cookie' | 'guest';
    authUserIndex?: number;
    resolverClient?: YoutubeMusicClient;
    poTokenSolverEnabled?: boolean;
    matchMusicVideos?: boolean;
  };
  lastFm: { connected: boolean; username: string; scrobbling: boolean };
  listenBrainz: { connected: boolean; username: string; scrobbling: boolean };
  tidal: { connected: boolean; username: string };
  soulseek: { connected: boolean; username: string; port: number };
  discordRichPresence: { enabled: boolean; showAudioQuality: boolean };
}

export interface PlaybackSettings {
  crossfadeSec: number;
  gapless: boolean;
  skipSilence: boolean;
  replayGain: boolean;
  seekbarStyle: SeekbarStyle;
  playerArtworkStyle: PlayerArtworkStyle;
  fullscreenCoverMode: boolean;
  renderingBudget: RenderingBudget;
  backgroundBlurIntensity: number;
  musicVideosEnabled: boolean;
  atmosMode: AtmosSpatialMode;
  atmosSpatialWidth: number;
  perSongDisabledMotionIds: string[];
  discoveryPrefs: DiscoveryPreferences;
  qualityCeiling: 'Hi-Res' | 'Lossless' | 'High' | 'Eco';
  ecoDataMode: boolean;
  movingCovers: boolean;
  movingCoverProvider: 'Apple Music' | 'Tidal' | 'Spotify Canvas' | 'Community';
  prioritizeSyllableLyrics: boolean;
  showTranslation: boolean;
  showRomanization: boolean;
  performanceMode: boolean;
  streaksEnabled: boolean;
  layoutMode: LayoutMode;
  globalCatalogue: 'MusicBrainz' | 'Deezer' | 'Apple Music' | 'YouTube Music';
  sourcePriority: string[];
  autoBackupEnabled: boolean;
}

export interface DownloadJob {
  id: string;
  title: string;
  artist: string;
  source: string;
  format: string;
  progress: number;
  status: 'downloading' | 'completed';
}

export interface OnlineCatalogItem {
  id: string;
  title: string;
  artist: string;
  album: string;
  source: 'YouTube Music' | 'SoundCloud' | 'Soulseek' | 'HTTP Lossless Add-on' | 'Spotify' | 'Last.fm' | 'ListenBrainz';
  codec: string;
  sampleRateHz?: number;
  bitDepth?: number;
  bitrateKbps?: number;
  durationMs: number;
  artworkUri?: string;
  peerSpeed?: string;
  hasMusicVideo?: boolean;
  hasAtmos?: boolean;
  synth: SynthProfile;
}

export interface DiscoveredDevice {
  id: string;
  name: string;
  platform: string;
  version: string;
  host: string;
  port: number;
  baseUrl: string;
  playing: boolean;
  title?: string;
  artist?: string;
  positionMs: number;
  durationMs: number;
  pinRequired: boolean;
}

export interface DesktopQueueItem {
  id: string;
  title: string;
  artist: string;
  album: string;
  durationMs: number;
  artworkUrl?: string;
  isCurrent: boolean;
}

export interface DesktopRemoteState {
  connected: boolean;
  deviceId: string;
  deviceName: string;
  baseUrl: string;
  playing: boolean;
  trackId: string | null;
  title: string;
  artist: string;
  album: string;
  artworkUrl?: string;
  positionMs: number;
  durationMs: number;
  volume: number;
  shuffle: boolean;
  repeatMode: RepeatMode;
  liked: boolean;
  speed: number;
  eqEnabled: boolean;
}

export const EQ_BANDS: EqBand[] = [
  { index: 0, frequencyHz: 32, label: '32' },
  { index: 1, frequencyHz: 64, label: '64' },
  { index: 2, frequencyHz: 125, label: '125' },
  { index: 3, frequencyHz: 250, label: '250' },
  { index: 4, frequencyHz: 500, label: '500' },
  { index: 5, frequencyHz: 1000, label: '1k' },
  { index: 6, frequencyHz: 2000, label: '2k' },
  { index: 7, frequencyHz: 4000, label: '4k' },
  { index: 8, frequencyHz: 8000, label: '8k' },
  { index: 9, frequencyHz: 16000, label: '16k' },
];

export const EQ_PRESETS: EqPreset[] = [
  { id: 'flat', name: 'Flat', description: 'Neutral 0 dB reference', gainsDb: [0, 0, 0, 0, 0, 0, 0, 0, 0, 0] },
  { id: 'bass_boost', name: 'Bass Boost', description: 'Deep sub-bass lift', gainsDb: [5.5, 4.5, 3.0, 1.5, 0, 0, 0.5, 1.0, 1.0, 0.5] },
  { id: 'vocal', name: 'Vocal', description: '1 kHz–4 kHz presence clarity', gainsDb: [-1.5, -1.0, 0, 1.5, 3.0, 3.5, 3.0, 2.0, 0.5, 0] },
  { id: 'acoustic', name: 'Acoustic', description: 'Natural body & string air', gainsDb: [2.0, 1.5, 1.0, 0.5, 1.0, 1.5, 2.0, 2.5, 2.0, 1.5] },
  { id: 'electronic', name: 'Electronic', description: 'Punchy low end & airy top', gainsDb: [4.5, 3.5, 1.5, -0.5, -1.0, 0.5, 2.0, 3.0, 3.5, 3.0] },
  { id: 'studio_warm', name: 'Studio Warm', description: 'Smooth analog warmth', gainsDb: [2.0, 2.5, 2.0, 1.5, 0.5, 0, -0.5, -1.0, -1.5, -2.0] },
  { id: 'late_night', name: 'Late Night', description: 'Balanced low-volume listening', gainsDb: [3.0, 2.0, 0.5, -0.5, 0, 0.5, 0.5, -0.5, -1.5, -2.5] },
];

export const AUTO_EQ_PROFILES: AutoEqProfile[] = [
  { id: 'hd650', brand: 'Sennheiser', model: 'HD 650', formFactor: 'Over-Ear', gainsDb: [4.2, 2.6, 0.4, -1.2, -0.4, 0.2, 0.8, 1.6, 2.2, 1.4] },
  { id: 'airpods_pro_2', brand: 'Apple', model: 'AirPods Pro 2', formFactor: 'TWS', gainsDb: [1.5, 0.8, -0.5, -0.8, 0.4, 1.0, 1.2, 0.6, 1.8, 1.2] },
  { id: 'xm5', brand: 'Sony', model: 'WH-1000XM5', formFactor: 'Over-Ear', gainsDb: [-3.5, -4.0, -2.5, -1.0, 1.2, 2.0, 2.4, 1.8, 2.2, 1.0] },
  { id: 'blessing3', brand: 'Moondrop', model: 'Blessing 3', formFactor: 'IEM', gainsDb: [2.8, 1.8, 0.5, 0.0, -0.6, -0.4, -1.2, -0.8, 0.4, 1.0] },
  { id: 'dt1990', brand: 'Beyerdynamic', model: 'DT 1990 Pro', formFactor: 'Over-Ear', gainsDb: [3.2, 2.0, 0.2, -0.8, 0.5, 0.8, 1.0, -2.4, -4.5, -1.5] },
  { id: 'sundara', brand: 'HiFiMAN', model: 'Sundara', formFactor: 'Over-Ear', gainsDb: [4.5, 3.0, 1.2, 0.0, -0.5, 0.4, 1.8, -0.6, -1.2, 0.6] },
];

export const INITIAL_LYRICS_SOURCES: LyricsSourceConfig[] = [
  { id: 'local', name: 'Local File (Embedded / .lrc / .ttml)', capability: 'Offline · Word & Line', enabled: true },
  { id: 'bini', name: 'BiniLyrics', capability: 'Apple Music Word-by-Word', enabled: true },
  { id: 'betterlyrics', name: 'BetterLyrics TTML', capability: 'Syllable & Duet Timing', enabled: true },
  { id: 'portato', name: 'BetterLyrics Portato', capability: 'QQ Music Karaoke Timing', enabled: true },
  { id: 'lyricsplus', name: 'LyricsPlus', capability: 'Community Syllable Mirrors', enabled: true },
  { id: 'unison', name: 'Unison', capability: 'Listener-Contributed Sync', enabled: true },
  { id: 'lrclib', name: 'LRCLIB', capability: 'Reliable Line-Synced Catalog', enabled: true },
  { id: 'kugou', name: 'KuGou', capability: 'CJK & International Coverage', enabled: true },
  { id: 'lyricsovh', name: 'lyrics.ovh', capability: 'Plain-Text Fallback', enabled: false },
];

export const DEFAULT_PLAYBACK_SETTINGS: PlaybackSettings = {
  crossfadeSec: 3,
  gapless: true,
  skipSilence: false,
  replayGain: false,
  seekbarStyle: 'waveform',
  playerArtworkStyle: 'cover',
  fullscreenCoverMode: false,
  renderingBudget: 'full',
  backgroundBlurIntensity: 78,
  musicVideosEnabled: true,
  atmosMode: 'off',
  atmosSpatialWidth: 65,
  perSongDisabledMotionIds: [],
  discoveryPrefs: {
    enabledProviders: ['spotify', 'youtube_music', 'lastfm', 'listenbrainz', 'addons_radio'],
    hiddenShelves: [],
  },
  qualityCeiling: 'Hi-Res',
  ecoDataMode: false,
  movingCovers: true,
  movingCoverProvider: 'Apple Music',
  prioritizeSyllableLyrics: true,
  showTranslation: true,
  showRomanization: false,
  performanceMode: false,
  streaksEnabled: true,
  layoutMode: 'adaptive',
  globalCatalogue: 'MusicBrainz',
  sourcePriority: ['Local Library', 'HTTP Lossless Add-ons', 'YouTube Music', 'SoundCloud', 'Soulseek'],
  autoBackupEnabled: true,
};
