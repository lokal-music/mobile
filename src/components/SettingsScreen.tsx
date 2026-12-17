import React, { useEffect, useMemo, useRef, useState } from 'react';
import {
  ArrowDown,
  ArrowUp,
  AudioLines,
  Check,
  ChevronLeft,
  ChevronRight,
  Database,
  Download,
  Globe,
  HardDrive,
  Info,
  Layers,
  Link2,
  Palette,
  Plus,
  RotateCcw,
  Search,
  Server,
  ShieldCheck,
  Sliders,
  Trash2,
  Upload,
  X,
} from 'lucide-react';
import {
  AddonSource,
  AtmosSpatialMode,
  ConnectedAccounts,
  LOKAL_ACCENT_PRESETS,
  LOKAL_THEMES,
  LayoutMode,
  LokalThemeId,
  LyricsSourceConfig,
  NetworkServer,
  PlaybackSettings,
  PlayerArtworkStyle,
  RenderingBudget,
  Track,
  YoutubeMusicClient,
} from '../types/lokal';
import { formatTrackSpec } from '../core/lokalCore';

export type SettingsCategoryId =
  | 'appearance'
  | 'playback'
  | 'audio'
  | 'library'
  | 'sources'
  | 'accounts'
  | 'about';

const CATEGORIES: {
  id: SettingsCategoryId;
  label: string;
  subtitle: string;
  icon: React.FC<{ size?: number }>;
  keywords: string;
}[] = [
  {
    id: 'appearance',
    label: 'Appearance & Layout',
    subtitle: 'Themes, accents, Desktop / Tablet / Mobile shell',
    icon: Palette,
    keywords: 'appearance theme dark oled light midnight warm ocean accent color layout desktop tablet mobile waveform seekbar moving covers canvas performance glass',
  },
  {
    id: 'playback',
    label: 'Playback & Lyrics',
    subtitle: 'Crossfade, gapless, Smart Shuffle, 9 lyrics sources',
    icon: Sliders,
    keywords: 'playback crossfade gapless skip silence replaygain shuffle cooldown lyrics syllable translation romanization bini lrclib betterlyrics',
  },
  {
    id: 'audio',
    label: 'Audio & Signal Path',
    subtitle: 'Quality ceiling, eco mode, honest signal policy',
    icon: ShieldCheck,
    keywords: 'output signal path bit perfect hi-res lossless eco data usb dac audio',
  },
  {
    id: 'library',
    label: 'Library & Network NAS',
    subtitle: 'Quality health, Subsonic, Jellyfin, WebDAV, SMB',
    icon: HardDrive,
    keywords: 'library network nas subsonic navidrome jellyfin webdav smb upnp dlna quality checker',
  },
  {
    id: 'sources',
    label: 'Online & Add-ons',
    subtitle: 'HTTP lossless manifests, source priority, catalogue',
    icon: Globe,
    keywords: 'online sources addons manifest http lossless morneye heisenberg soulseek p2p priority catalogue musicbrainz deezer',
  },
  {
    id: 'accounts',
    label: 'Accounts & Backups',
    subtitle: 'Spotify, YTM, Last.fm, Discord RPC, JSON backup',
    icon: Link2,
    keywords: 'accounts spotify liked songs youtube music lastfm listenbrainz tidal soulseek discord rich presence backup export import json',
  },
  {
    id: 'about',
    label: 'About Lokal',
    subtitle: 'Version, GPL-3.0 license & architecture',
    icon: Info,
    keywords: 'about licenses gpl version lokal desktop tablet mobile',
  },
];

interface SettingsScreenProps {
  initialCategory?: SettingsCategoryId;
  themeId: LokalThemeId;
  accentHex: string;
  playbackSettings: PlaybackSettings;
  lyricsSources: LyricsSourceConfig[];
  addons: AddonSource[];
  networkServers: NetworkServer[];
  accounts: ConnectedAccounts;
  tracks: Track[];
  currentTrack: Track | null;
  cooldownCount: number;
  onChangeTheme: (id: LokalThemeId) => void;
  onChangeAccent: (hex: string) => void;
  onUpdatePlaybackSettings: (patch: Partial<PlaybackSettings>) => void;
  onUpdateLyricsSources: (next: LyricsSourceConfig[]) => void;
  onUpdateAddons: (next: AddonSource[]) => void;
  onUpdateNetworkServers: (next: NetworkServer[]) => void;
  onUpdateAccounts: (next: ConnectedAccounts) => void;
  onResetShuffleCooldown: () => void;
  onExportBackup: () => void;
  onImportBackup: (jsonText: string) => void;
  onClose?: () => void;
}

export const SettingsScreen: React.FC<SettingsScreenProps> = ({
  initialCategory = 'appearance',
  themeId,
  accentHex,
  playbackSettings,
  lyricsSources,
  addons,
  networkServers,
  accounts,
  tracks,
  currentTrack,
  cooldownCount,
  onChangeTheme,
  onChangeAccent,
  onUpdatePlaybackSettings,
  onUpdateLyricsSources,
  onUpdateAddons,
  onUpdateNetworkServers,
  onUpdateAccounts,
  onResetShuffleCooldown,
  onExportBackup,
  onImportBackup,
  onClose,
}) => {
  const [activeCategory, setActiveCategory] = useState<SettingsCategoryId>(initialCategory);
  const [mobileDrillOpen, setMobileDrillOpen] = useState(initialCategory !== 'appearance');
  const [searchQuery, setSearchQuery] = useState('');
  const [ytmCookieDraft, setYtmCookieDraft] = useState('');
  const [ytmEmailDraft, setYtmEmailDraft] = useState(accounts.youtubeMusic.username || '');
  const [newAddonUrl, setNewAddonUrl] = useState('');
  const [newAddonName, setNewAddonName] = useState('');
  const [newServerName, setNewServerName] = useState('');
  const [newServerUrl, setNewServerUrl] = useState('');
  const [newServerProtocol, setNewServerProtocol] =
    useState<NetworkServer['protocol']>('Subsonic / Navidrome');
  const backupFileRef = useRef<HTMLInputElement | null>(null);

  useEffect(() => {
    setActiveCategory(initialCategory);
  }, [initialCategory]);

  const q = searchQuery.trim().toLowerCase();
  const visibleCategories = useMemo(
    () =>
      !q
        ? CATEGORIES
        : CATEGORIES.filter(
            (c) =>
              c.label.toLowerCase().includes(q) ||
              c.subtitle.toLowerCase().includes(q) ||
              c.keywords.toLowerCase().includes(q)
          ),
    [q]
  );

  const effectiveCategory = visibleCategories.some((c) => c.id === activeCategory)
    ? activeCategory
    : visibleCategories[0]?.id ?? 'appearance';

  const qualitySummary = useMemo(() => {
    const lossless = tracks.filter(
      (t) => t.qualityTier === 'Hi-Res Lossless' || t.qualityTier === 'Lossless'
    ).length;
    const suspect = tracks.filter((t) => t.suspectLossless).length;
    return { lossless, suspect, total: tracks.length };
  }, [tracks]);

  const moveLyricsSource = (index: number, delta: number) => {
    const target = index + delta;
    if (target < 0 || target >= lyricsSources.length) return;
    const copy = [...lyricsSources];
    const [item] = copy.splice(index, 1);
    copy.splice(target, 0, item);
    onUpdateLyricsSources(copy);
  };

  const moveSourcePriority = (index: number, delta: number) => {
    const target = index + delta;
    if (target < 0 || target >= playbackSettings.sourcePriority.length) return;
    const copy = [...playbackSettings.sourcePriority];
    const [item] = copy.splice(index, 1);
    copy.splice(target, 0, item);
    onUpdatePlaybackSettings({ sourcePriority: copy });
  };

  const ToggleSwitch = ({
    checked,
    onChange,
    label,
  }: {
    checked: boolean;
    onChange: (v: boolean) => void;
    label: string;
  }) => (
    <button
      type="button"
      role="switch"
      aria-checked={checked}
      aria-label={label}
      onClick={() => onChange(!checked)}
      className="w-10 h-6 rounded-full p-0.5 transition-colors shrink-0 cursor-pointer flex items-center"
      style={{
        backgroundColor: checked ? 'var(--accent)' : 'var(--border2)',
        justifyContent: checked ? 'flex-end' : 'flex-start',
      }}
    >
      <span
        className="w-5 h-5 rounded-full shadow-sm"
        style={{ backgroundColor: checked ? 'var(--on-accent)' : '#FFFFFF' }}
      />
    </button>
  );

  const renderCategoryBody = () => {
    if (effectiveCategory === 'appearance') {
      return (
        <div className="space-y-6 lokal-view-enter">
          {/* 6 Themes */}
          <div className="space-y-2.5">
            <p className="text-[12.5px] font-medium" style={{ color: 'var(--muted)' }}>
              Theme
            </p>
            <div className="grid grid-cols-3 sm:grid-cols-6 gap-2">
              {LOKAL_THEMES.map((t) => {
                const active = themeId === t.id;
                return (
                  <button
                    key={t.id}
                    type="button"
                    onClick={() => onChangeTheme(t.id)}
                    className="p-2.5 rounded-xl text-left transition-all cursor-pointer flex flex-col gap-2"
                    style={{
                      backgroundColor: t.bg,
                      border: active ? '2px solid var(--accent)' : `1px solid ${t.border2}`,
                    }}
                  >
                    <div className="flex items-center justify-between">
                      <span className="w-3.5 h-3.5 rounded-full" style={{ backgroundColor: t.defaultAccent }} />
                      {active && <Check size={13} style={{ color: t.text }} />}
                    </div>
                    <span className="text-[12px] font-semibold truncate" style={{ color: t.text }}>
                      {t.label}
                    </span>
                  </button>
                );
              })}
            </div>
          </div>

          {/* 12 Desktop Accents + Custom */}
          <div className="space-y-2.5 pt-4 border-t" style={{ borderColor: 'var(--border)' }}>
            <div className="flex items-center justify-between">
              <p className="text-[12.5px] font-medium" style={{ color: 'var(--muted)' }}>
                Accent Color (12 Presets + Custom)
              </p>
              <label className="inline-flex items-center gap-2 text-[12px] cursor-pointer" style={{ color: 'var(--text)' }}>
                <span className="font-mono-tabular uppercase">{accentHex}</span>
                <input
                  type="color"
                  value={accentHex}
                  onChange={(e) => onChangeAccent(e.target.value)}
                  className="w-6 h-6 rounded-full cursor-pointer border-0 bg-transparent"
                />
              </label>
            </div>
            <div className="flex flex-wrap gap-1.5">
              {LOKAL_ACCENT_PRESETS.map((preset) => {
                const active = accentHex.toLowerCase() === preset.hex.toLowerCase();
                return (
                  <button
                    key={preset.name}
                    type="button"
                    onClick={() => onChangeAccent(preset.hex)}
                    className="h-8 px-2.5 rounded-full text-[12px] font-medium flex items-center gap-1.5 cursor-pointer"
                    style={{
                      backgroundColor: 'var(--surface2)',
                      border: active ? `1.5px solid ${preset.hex}` : '1px solid var(--border)',
                      color: 'var(--text)',
                    }}
                  >
                    <span
                      className="w-3 h-3 rounded-full shrink-0"
                      style={{ backgroundColor: preset.hex, border: '1px solid rgba(0,0,0,0.2)' }}
                    />
                    {preset.name}
                  </button>
                );
              })}
            </div>
          </div>

          {/* Layout Mode: Adaptive · Desktop · Tablet · Mobile */}
          <div className="divide-y pt-2 border-t" style={{ borderColor: 'var(--border)' }}>
            <div className="py-3.5 flex flex-wrap items-center justify-between gap-3" style={{ borderColor: 'var(--border)' }}>
              <div>
                <p className="text-[14px] font-medium" style={{ color: 'var(--text)' }}>
                  Device Layout Mode
                </p>
                <p className="text-[12px]" style={{ color: 'var(--muted)' }}>
                  Switch freely between Desktop Sidebar, Tablet Rail + Split Player, or Mobile Glass Dock
                </p>
              </div>
              <div className="flex flex-wrap gap-1.5">
                {(
                  [
                    { id: 'adaptive', label: 'Adaptive' },
                    { id: 'desktop', label: 'Desktop' },
                    { id: 'tablet', label: 'Tablet' },
                    { id: 'mobile', label: 'Mobile' },
                  ] as { id: LayoutMode; label: string }[]
                ).map((m) => (
                  <button
                    key={m.id}
                    type="button"
                    onClick={() => onUpdatePlaybackSettings({ layoutMode: m.id })}
                    className="h-8 px-3 rounded-full text-[12px] font-medium cursor-pointer"
                    style={
                      playbackSettings.layoutMode === m.id
                        ? { backgroundColor: 'var(--accent)', color: 'var(--on-accent)' }
                        : { backgroundColor: 'var(--surface2)', color: 'var(--muted)' }
                    }
                  >
                    {m.label}
                  </button>
                ))}
              </div>
            </div>

            {/* Now Playing Artwork Style (Album Cover | Rotating CD | Moving Canvas) */}
            <div className="py-3.5 flex flex-wrap items-center justify-between gap-3" style={{ borderColor: 'var(--border)' }}>
              <div>
                <p className="text-[14px] font-medium" style={{ color: 'var(--text)' }}>
                  Now Playing Artwork Style
                </p>
                <p className="text-[12px]" style={{ color: 'var(--muted)' }}>
                  Choose between crisp Album Cover, Lokal Desktop Rotating CD, or Moving Canvas
                </p>
              </div>
              <div className="flex flex-wrap gap-1.5">
                {(
                  [
                    { id: 'cover', label: 'Album Cover' },
                    { id: 'rotating_cd', label: 'Rotating CD' },
                    { id: 'canvas', label: 'Moving Canvas' },
                  ] as { id: PlayerArtworkStyle; label: string }[]
                ).map((opt) => (
                  <button
                    key={opt.id}
                    type="button"
                    onClick={() => onUpdatePlaybackSettings({ playerArtworkStyle: opt.id })}
                    className="h-8 px-3 rounded-full text-[12px] font-medium cursor-pointer"
                    style={
                      playbackSettings.playerArtworkStyle === opt.id
                        ? { backgroundColor: 'var(--accent)', color: 'var(--on-accent)' }
                        : { backgroundColor: 'var(--surface2)', color: 'var(--muted)' }
                    }
                  >
                    {opt.label}
                  </button>
                ))}
              </div>
            </div>

            <div className="py-3.5 flex items-center justify-between gap-4" style={{ borderColor: 'var(--border)' }}>
              <div>
                <p className="text-[14px] font-medium" style={{ color: 'var(--text)' }}>
                  Fullscreen Cover Mode
                </p>
                <p className="text-[12px]" style={{ color: 'var(--muted)' }}>
                  Edge-to-edge poster art behind player controls (also double-click cover in player)
                </p>
              </div>
              <ToggleSwitch
                checked={playbackSettings.fullscreenCoverMode}
                onChange={(v) => onUpdatePlaybackSettings({ fullscreenCoverMode: v })}
                label="Fullscreen Cover Mode"
              />
            </div>

            <div className="py-3.5 flex flex-wrap items-center justify-between gap-3" style={{ borderColor: 'var(--border)' }}>
              <div>
                <p className="text-[14px] font-medium" style={{ color: 'var(--text)' }}>
                  Seekbar Style & Moving Cover Provider
                </p>
                <p className="text-[12px]" style={{ color: 'var(--muted)' }}>
                  Waveform peaks vs sleek hairline scrubber & animated Canvas art source
                </p>
              </div>
              <div className="flex items-center gap-2">
                <div className="flex gap-1">
                  {(['waveform', 'line'] as const).map((s) => (
                    <button
                      key={s}
                      type="button"
                      onClick={() => onUpdatePlaybackSettings({ seekbarStyle: s })}
                      className="h-8 px-3 rounded-full text-[12px] font-medium cursor-pointer"
                      style={
                        playbackSettings.seekbarStyle === s
                          ? { backgroundColor: 'var(--accent)', color: 'var(--on-accent)' }
                          : { backgroundColor: 'var(--surface2)', color: 'var(--muted)' }
                      }
                    >
                      {s === 'waveform' ? 'Waveform' : 'Hairline'}
                    </button>
                  ))}
                </div>
                <select
                  value={playbackSettings.movingCoverProvider}
                  onChange={(e) =>
                    onUpdatePlaybackSettings({
                      movingCoverProvider: e.target.value as PlaybackSettings['movingCoverProvider'],
                    })
                  }
                  className="h-8 px-2.5 rounded-full text-[12px] outline-none cursor-pointer"
                  style={{ backgroundColor: 'var(--surface2)', color: 'var(--text)' }}
                >
                  <option value="Apple Music">Apple Music Motion</option>
                  <option value="Tidal">Tidal Animated</option>
                  <option value="Spotify Canvas">Spotify Canvas</option>
                  <option value="Community">Community</option>
                </select>
              </div>
            </div>

            <div className="py-3.5 space-y-2" style={{ borderColor: 'var(--border)' }}>
              <div className="flex justify-between text-[13px]">
                <span className="font-medium" style={{ color: 'var(--text)' }}>
                  Chromatic Background Blur Intensity
                </span>
                <span className="font-mono-tabular" style={{ color: 'var(--accent)' }}>
                  {playbackSettings.backgroundBlurIntensity}%
                </span>
              </div>
              <input
                type="range"
                min={20}
                max={100}
                step={2}
                value={playbackSettings.backgroundBlurIntensity}
                onChange={(e) =>
                  onUpdatePlaybackSettings({ backgroundBlurIntensity: Number(e.target.value) })
                }
                className="w-full lokal-slider"
                style={{
                  background: `linear-gradient(to right, var(--accent) ${playbackSettings.backgroundBlurIntensity}%, var(--border2) ${playbackSettings.backgroundBlurIntensity}%)`,
                  height: '3px',
                  borderRadius: '999px',
                }}
              />
            </div>

            <div className="py-3.5 flex flex-wrap items-center justify-between gap-3" style={{ borderColor: 'var(--border)' }}>
              <div>
                <p className="text-[14px] font-medium" style={{ color: 'var(--text)' }}>
                  Rendering Budget
                </p>
                <p className="text-[12px]" style={{ color: 'var(--muted)' }}>
                  Full (liquid chromatic blur & motion) · Performance (reduced passes) · Ultra (solid palette, low GPU)
                </p>
              </div>
              <div className="flex gap-1.5">
                {(['full', 'performance', 'ultra'] as RenderingBudget[]).map((b) => (
                  <button
                    key={b}
                    type="button"
                    onClick={() =>
                      onUpdatePlaybackSettings({
                        renderingBudget: b,
                        performanceMode: b !== 'full',
                      })
                    }
                    className="h-8 px-3 rounded-full text-[12px] font-medium capitalize cursor-pointer"
                    style={
                      playbackSettings.renderingBudget === b
                        ? { backgroundColor: 'var(--accent)', color: 'var(--on-accent)' }
                        : { backgroundColor: 'var(--surface2)', color: 'var(--muted)' }
                    }
                  >
                    {b}
                  </button>
                ))}
              </div>
            </div>

            <div className="py-3.5 flex items-center justify-between gap-4" style={{ borderColor: 'var(--border)' }}>
              <div>
                <p className="text-[14px] font-medium" style={{ color: 'var(--text)' }}>
                  Contextual Music Videos in Player
                </p>
                <p className="text-[12px]" style={{ color: 'var(--muted)' }}>
                  Show Video pill in player footer only when a track has a verified official YouTube match
                </p>
              </div>
              <ToggleSwitch
                checked={playbackSettings.musicVideosEnabled}
                onChange={(v) => onUpdatePlaybackSettings({ musicVideosEnabled: v })}
                label="Music Videos"
              />
            </div>
          </div>
        </div>
      );
    }

    if (effectiveCategory === 'playback') {
      return (
        <div className="space-y-5 lokal-view-enter">
          <div className="space-y-1.5">
            <div className="flex justify-between text-[13px]">
              <span style={{ color: 'var(--text)' }}>Crossfade Duration</span>
              <span className="font-mono-tabular" style={{ color: 'var(--accent)' }}>
                {playbackSettings.crossfadeSec === 0 ? 'Off' : `${playbackSettings.crossfadeSec}s`}
              </span>
            </div>
            <input
              type="range"
              min={0}
              max={12}
              step={1}
              value={playbackSettings.crossfadeSec}
              onChange={(e) => onUpdatePlaybackSettings({ crossfadeSec: Number(e.target.value) })}
              className="w-full lokal-slider"
              style={{
                background: `linear-gradient(to right, var(--accent) ${(playbackSettings.crossfadeSec / 12) * 100}%, var(--border2) ${(playbackSettings.crossfadeSec / 12) * 100}%)`,
                height: '3px',
                borderRadius: '999px',
              }}
            />
          </div>

          <div className="divide-y" style={{ borderColor: 'var(--border)' }}>
            {[
              {
                label: 'Gapless Playback',
                sub: 'Seamless album & live set transitions',
                checked: playbackSettings.gapless,
                onChange: (v: boolean) => onUpdatePlaybackSettings({ gapless: v }),
              },
              {
                label: 'Skip Silence',
                sub: 'Trim dead air automatically between tracks',
                checked: playbackSettings.skipSilence,
                onChange: (v: boolean) => onUpdatePlaybackSettings({ skipSilence: v }),
              },
              {
                label: 'ReplayGain Normalization',
                sub: 'Consistent perceived volume across albums (Non-Bit-Perfect)',
                checked: playbackSettings.replayGain,
                onChange: (v: boolean) => onUpdatePlaybackSettings({ replayGain: v }),
              },
              {
                label: 'Prioritize Word-by-Word Syllable Lyrics',
                sub: 'Prefer TTML / Apple Music karaoke timing over line-only LRC',
                checked: playbackSettings.prioritizeSyllableLyrics,
                onChange: (v: boolean) => onUpdatePlaybackSettings({ prioritizeSyllableLyrics: v }),
              },
            ].map((item) => (
              <div key={item.label} className="py-3 flex items-center justify-between gap-4" style={{ borderColor: 'var(--border)' }}>
                <div>
                  <p className="text-[13.5px] font-medium" style={{ color: 'var(--text)' }}>
                    {item.label}
                  </p>
                  <p className="text-[12px]" style={{ color: 'var(--muted)' }}>
                    {item.sub}
                  </p>
                </div>
                <ToggleSwitch checked={item.checked} onChange={item.onChange} label={item.label} />
              </div>
            ))}

            <div className="py-3 flex items-center justify-between gap-3" style={{ borderColor: 'var(--border)' }}>
              <div>
                <p className="text-[13.5px] font-medium" style={{ color: 'var(--text)' }}>
                  Smart Shuffle Cooldown Memory
                </p>
                <p className="text-[12px]" style={{ color: 'var(--muted)' }}>
                  {cooldownCount} recently played tracks currently cooled down
                </p>
              </div>
              <button
                type="button"
                onClick={onResetShuffleCooldown}
                className="h-8 px-3 rounded-full text-[12px] font-medium flex items-center gap-1.5 cursor-pointer"
                style={{ backgroundColor: 'var(--surface2)', color: 'var(--text)' }}
              >
                <RotateCcw size={12} /> Reset
              </button>
            </div>
          </div>

          {/* 9-Source Reorderable Lyrics Priority */}
          <div className="space-y-2 pt-2 border-t" style={{ borderColor: 'var(--border)' }}>
            <p className="text-[12.5px] font-medium" style={{ color: 'var(--muted)' }}>
              Lyrics Provider Priority ({lyricsSources.length} sources)
            </p>
            <div className="divide-y" style={{ borderColor: 'var(--border)' }}>
              {lyricsSources.map((src, idx) => (
                <div key={src.id} className="py-2 flex items-center justify-between gap-2" style={{ borderColor: 'var(--border)' }}>
                  <div className="min-w-0">
                    <p className="text-[13px] font-medium truncate" style={{ color: 'var(--text)' }}>
                      <span className="font-mono-tabular text-[11px] mr-2" style={{ color: 'var(--muted2)' }}>
                        0{idx + 1}
                      </span>
                      {src.name}
                    </p>
                    <p className="text-[11px] pl-6 truncate" style={{ color: 'var(--muted)' }}>
                      {src.capability}
                    </p>
                  </div>
                  <div className="flex items-center gap-1 shrink-0">
                    <button
                      type="button"
                      onClick={() => moveLyricsSource(idx, -1)}
                      disabled={idx === 0}
                      className="w-7 h-7 rounded flex items-center justify-center disabled:opacity-20 cursor-pointer"
                      style={{ color: 'var(--muted)' }}
                    >
                      <ArrowUp size={13} />
                    </button>
                    <button
                      type="button"
                      onClick={() => moveLyricsSource(idx, 1)}
                      disabled={idx === lyricsSources.length - 1}
                      className="w-7 h-7 rounded flex items-center justify-center disabled:opacity-20 cursor-pointer"
                      style={{ color: 'var(--muted)' }}
                    >
                      <ArrowDown size={13} />
                    </button>
                    <ToggleSwitch
                      checked={src.enabled}
                      onChange={(v) =>
                        onUpdateLyricsSources(
                          lyricsSources.map((s) => (s.id === src.id ? { ...s, enabled: v } : s))
                        )
                      }
                      label={src.name}
                    />
                  </div>
                </div>
              ))}
            </div>
          </div>
        </div>
      );
    }

    if (effectiveCategory === 'audio') {
      return (
        <div className="space-y-5 lokal-view-enter">
          <div className="flex flex-wrap items-center justify-between gap-3 py-2 border-b" style={{ borderColor: 'var(--border)' }}>
            <div>
              <p className="text-[14px] font-medium" style={{ color: 'var(--text)' }}>
                Streaming Quality Ceiling
              </p>
              <p className="text-[12px]" style={{ color: 'var(--muted)' }}>
                Cap bandwidth for remote NAS, YouTube Music, and HTTP Lossless add-ons
              </p>
            </div>
            <div className="flex gap-1.5">
              {(['Hi-Res', 'Lossless', 'High', 'Eco'] as const).map((tier) => (
                <button
                  key={tier}
                  type="button"
                  onClick={() => onUpdatePlaybackSettings({ qualityCeiling: tier })}
                  className="h-8 px-3 rounded-full text-[12px] font-medium cursor-pointer"
                  style={
                    playbackSettings.qualityCeiling === tier
                      ? { backgroundColor: 'var(--accent)', color: 'var(--on-accent)' }
                      : { backgroundColor: 'var(--surface2)', color: 'var(--muted)' }
                  }
                >
                  {tier}
                </button>
              ))}
            </div>
          </div>

          <div className="flex items-center justify-between gap-4 py-2 border-b" style={{ borderColor: 'var(--border)' }}>
            <div>
              <p className="text-[14px] font-medium" style={{ color: 'var(--text)' }}>
                Eco Data Mode on Cellular
              </p>
              <p className="text-[12px]" style={{ color: 'var(--muted)' }}>
                Automatically step down remote streams to Opus 160 kbps when away from Wi-Fi
              </p>
            </div>
            <ToggleSwitch
              checked={playbackSettings.ecoDataMode}
              onChange={(v) => onUpdatePlaybackSettings({ ecoDataMode: v })}
              label="Eco Data Mode"
            />
          </div>

          {/* Dolby Atmos & Spatial Audio Engine */}
          <div className="py-3 border-b space-y-3" style={{ borderColor: 'var(--border)' }}>
            <div className="flex flex-wrap items-center justify-between gap-3">
              <div>
                <p className="text-[14px] font-medium flex items-center gap-1.5" style={{ color: 'var(--text)' }}>
                  <AudioLines size={14} style={{ color: 'var(--accent)' }} /> Dolby Atmos & Spatial Audio (LokalAtmos)
                </p>
                <p className="text-[12px]" style={{ color: 'var(--muted)' }}>
                  Real-time binaural virtualization & spatial room imaging (Non-Bit-Perfect DSP when enabled)
                </p>
              </div>
              <div className="flex flex-wrap gap-1.5">
                {(
                  [
                    { id: 'off', label: 'Off' },
                    { id: 'dolby_atmos', label: 'Dolby Atmos' },
                    { id: 'binaural_studio', label: 'Binaural' },
                    { id: 'concert_hall', label: 'Hall' },
                  ] as { id: AtmosSpatialMode; label: string }[]
                ).map((m) => (
                  <button
                    key={m.id}
                    type="button"
                    onClick={() => onUpdatePlaybackSettings({ atmosMode: m.id })}
                    className="h-8 px-3 rounded-full text-[12px] font-medium cursor-pointer"
                    style={
                      playbackSettings.atmosMode === m.id
                        ? { backgroundColor: 'var(--accent)', color: 'var(--on-accent)' }
                        : { backgroundColor: 'var(--surface2)', color: 'var(--muted)' }
                    }
                  >
                    {m.label}
                  </button>
                ))}
              </div>
            </div>

            {playbackSettings.atmosMode !== 'off' && (
              <div className="space-y-1.5">
                <div className="flex justify-between text-[12px]">
                  <span style={{ color: 'var(--muted)' }}>Spatial Soundstage Width</span>
                  <span className="font-mono-tabular" style={{ color: 'var(--accent)' }}>
                    {playbackSettings.atmosSpatialWidth}%
                  </span>
                </div>
                <input
                  type="range"
                  min={10}
                  max={100}
                  step={5}
                  value={playbackSettings.atmosSpatialWidth}
                  onChange={(e) =>
                    onUpdatePlaybackSettings({ atmosSpatialWidth: Number(e.target.value) })
                  }
                  className="w-full lokal-slider"
                  style={{
                    background: `linear-gradient(to right, var(--accent) ${playbackSettings.atmosSpatialWidth}%, var(--border2) ${playbackSettings.atmosSpatialWidth}%)`,
                    height: '3px',
                    borderRadius: '999px',
                  }}
                />
              </div>
            )}
          </div>

          <div className="p-4 rounded-xl text-[12.5px] leading-relaxed" style={{ backgroundColor: 'var(--surface2)', color: 'var(--muted)' }}>
            <strong style={{ color: 'var(--text)' }}>Honest Audio Policy:</strong> Audio routed through the OS mixer, Web Audio API, 10-band EQ, AutoEQ, LokalAtmos spatial DSP, ReplayGain, crossfade, or speed adjustments is explicitly labeled{' '}
            <span className="font-mono-tabular" style={{ color: 'var(--accent)' }}>Non-Bit-Perfect</span>. Exclusive USB UAC2 DAC and native Android E-AC-3 JOC passthrough run on device hardware and are never mocked.
          </div>
        </div>
      );
    }

    if (effectiveCategory === 'library') {
      return (
        <div className="space-y-5 lokal-view-enter">
          <div className="flex items-center gap-8 pb-4 border-b" style={{ borderColor: 'var(--border)' }}>
            <div>
              <p className="font-display text-[24px] leading-none tabular-nums" style={{ color: 'var(--text)' }}>
                {qualitySummary.total}
              </p>
              <p className="text-[11.5px] mt-1" style={{ color: 'var(--muted)' }}>Indexed Tracks</p>
            </div>
            <div>
              <p className="font-display text-[24px] leading-none tabular-nums" style={{ color: 'var(--text)' }}>
                {qualitySummary.lossless}
              </p>
              <p className="text-[11.5px] mt-1" style={{ color: 'var(--muted)' }}>Verified Lossless</p>
            </div>
            <div>
              <p className="font-display text-[24px] leading-none tabular-nums" style={{ color: qualitySummary.suspect > 0 ? 'var(--orange)' : 'var(--green)' }}>
                {qualitySummary.suspect}
              </p>
              <p className="text-[11.5px] mt-1" style={{ color: 'var(--muted)' }}>Suspect FLAC</p>
            </div>
          </div>

          <div className="space-y-2">
            <p className="text-[12.5px] font-medium" style={{ color: 'var(--muted)' }}>
              Connected Network & NAS Servers
            </p>
            <div className="divide-y" style={{ borderColor: 'var(--border)' }}>
              {networkServers.map((srv) => (
                <div key={srv.id} className="py-3 flex items-center justify-between gap-3" style={{ borderColor: 'var(--border)' }}>
                  <div className="min-w-0">
                    <p className="text-[13.5px] font-medium truncate" style={{ color: 'var(--text)' }}>
                      {srv.name} · <span style={{ color: 'var(--muted)' }}>{srv.protocol}</span>
                    </p>
                    <p className="font-mono-tabular text-[11px] truncate" style={{ color: 'var(--muted2)' }}>
                      {srv.url}
                    </p>
                  </div>
                  <div className="flex items-center gap-2 shrink-0">
                    <ToggleSwitch
                      checked={srv.connected}
                      onChange={(v) =>
                        onUpdateNetworkServers(
                          networkServers.map((s) => (s.id === srv.id ? { ...s, connected: v } : s))
                        )
                      }
                      label={srv.name}
                    />
                    <button
                      type="button"
                      onClick={() => onUpdateNetworkServers(networkServers.filter((s) => s.id !== srv.id))}
                      aria-label="Remove server"
                      className="w-8 h-8 rounded-full flex items-center justify-center cursor-pointer"
                      style={{ color: 'var(--muted)' }}
                    >
                      <Trash2 size={14} />
                    </button>
                  </div>
                </div>
              ))}
            </div>
          </div>

          <form
            onSubmit={(e) => {
              e.preventDefault();
              if (!newServerName.trim() || !newServerUrl.trim()) return;
              onUpdateNetworkServers([
                ...networkServers,
                {
                  id: `srv_${Date.now()}`,
                  name: newServerName.trim(),
                  protocol: newServerProtocol,
                  url: newServerUrl.trim(),
                  username: 'user',
                  connected: true,
                  trackCount: 1_240,
                },
              ]);
              setNewServerName('');
              setNewServerUrl('');
            }}
            className="grid grid-cols-1 sm:grid-cols-4 gap-2 pt-2"
          >
            <select
              value={newServerProtocol}
              onChange={(e) => setNewServerProtocol(e.target.value as NetworkServer['protocol'])}
              className="h-9 px-2.5 rounded-lg text-[12px] outline-none"
              style={{ backgroundColor: 'var(--surface2)', color: 'var(--text)' }}
            >
              <option value="Subsonic / Navidrome">Subsonic / Navidrome</option>
              <option value="Jellyfin">Jellyfin</option>
              <option value="WebDAV">WebDAV</option>
              <option value="SMB / NAS">SMB / NAS</option>
              <option value="UPnP / DLNA">UPnP / DLNA</option>
            </select>
            <input
              type="text"
              value={newServerName}
              onChange={(e) => setNewServerName(e.target.value)}
              placeholder="Server name"
              className="h-9 px-3 rounded-lg text-[12.5px] outline-none"
              style={{ backgroundColor: 'var(--surface2)', color: 'var(--text)' }}
            />
            <input
              type="text"
              value={newServerUrl}
              onChange={(e) => setNewServerUrl(e.target.value)}
              placeholder="https://navidrome.local"
              className="h-9 px-3 rounded-lg text-[12.5px] outline-none"
              style={{ backgroundColor: 'var(--surface2)', color: 'var(--text)' }}
            />
            <button
              type="submit"
              className="h-9 rounded-lg text-[12px] font-semibold flex items-center justify-center gap-1 cursor-pointer"
              style={{ backgroundColor: 'var(--accent)', color: 'var(--on-accent)' }}
            >
              <Plus size={13} /> Add Server
            </button>
          </form>
        </div>
      );
    }

    if (effectiveCategory === 'sources') {
      return (
        <div className="space-y-5 lokal-view-enter">
          {/* HTTP Lossless Add-ons */}
          <div className="space-y-2">
            <p className="text-[12.5px] font-medium flex items-center gap-1.5" style={{ color: 'var(--muted)' }}>
              <Layers size={13} /> HTTP Lossless Add-on Manifests (Morneye / Community)
            </p>
            <div className="divide-y" style={{ borderColor: 'var(--border)' }}>
              {addons.map((addon) => (
                <div key={addon.id} className="py-2.5 flex items-center justify-between gap-3" style={{ borderColor: 'var(--border)' }}>
                  <div className="min-w-0">
                    <p className="text-[13.5px] font-medium truncate" style={{ color: 'var(--text)' }}>
                      {addon.name} · <span className="font-mono-tabular text-[11px]" style={{ color: 'var(--accent)' }}>{addon.quality}</span>
                    </p>
                    <p className="font-mono-tabular text-[11px] truncate" style={{ color: 'var(--muted2)' }}>
                      {addon.manifestUrl}
                    </p>
                  </div>
                  <div className="flex items-center gap-2 shrink-0">
                    <ToggleSwitch
                      checked={addon.enabled}
                      onChange={(v) =>
                        onUpdateAddons(addons.map((a) => (a.id === addon.id ? { ...a, enabled: v } : a)))
                      }
                      label={addon.name}
                    />
                    <button
                      type="button"
                      onClick={() => onUpdateAddons(addons.filter((a) => a.id !== addon.id))}
                      className="w-7 h-7 rounded-full flex items-center justify-center cursor-pointer"
                      style={{ color: 'var(--muted)' }}
                    >
                      <Trash2 size={13} />
                    </button>
                  </div>
                </div>
              ))}
            </div>

            <form
              onSubmit={(e) => {
                e.preventDefault();
                if (!newAddonUrl.trim()) return;
                onUpdateAddons([
                  ...addons,
                  {
                    id: `addon_${Date.now()}`,
                    name: newAddonName.trim() || 'Custom Lossless Manifest',
                    manifestUrl: newAddonUrl.trim(),
                    quality: 'FLAC Lossless',
                    enabled: true,
                    status: 'Ready',
                  },
                ]);
                setNewAddonName('');
                setNewAddonUrl('');
              }}
              className="grid grid-cols-1 sm:grid-cols-3 gap-2 pt-1"
            >
              <input
                type="text"
                value={newAddonName}
                onChange={(e) => setNewAddonName(e.target.value)}
                placeholder="Add-on name"
                className="h-9 px-3 rounded-lg text-[12.5px] outline-none"
                style={{ backgroundColor: 'var(--surface2)', color: 'var(--text)' }}
              />
              <input
                type="url"
                value={newAddonUrl}
                onChange={(e) => setNewAddonUrl(e.target.value)}
                placeholder="https://example.com/manifest.json"
                className="h-9 px-3 rounded-lg text-[12.5px] outline-none"
                style={{ backgroundColor: 'var(--surface2)', color: 'var(--text)' }}
              />
              <button
                type="submit"
                className="h-9 rounded-lg text-[12px] font-semibold flex items-center justify-center gap-1 cursor-pointer"
                style={{ backgroundColor: 'var(--accent)', color: 'var(--on-accent)' }}
              >
                <Plus size={13} /> Install Manifest
              </button>
            </form>
          </div>

          {/* Playback Source Priority */}
          <div className="space-y-2 pt-3 border-t" style={{ borderColor: 'var(--border)' }}>
            <p className="text-[12.5px] font-medium" style={{ color: 'var(--muted)' }}>
              Playback Source Resolution Order
            </p>
            <div className="divide-y" style={{ borderColor: 'var(--border)' }}>
              {playbackSettings.sourcePriority.map((src, idx) => (
                <div key={src} className="py-2 flex items-center justify-between text-[13px]" style={{ borderColor: 'var(--border)' }}>
                  <span style={{ color: 'var(--text)' }}>
                    <span className="font-mono-tabular text-[11px] mr-2" style={{ color: 'var(--muted2)' }}>
                      0{idx + 1}
                    </span>
                    {src}
                  </span>
                  <div className="flex items-center gap-1">
                    <button
                      type="button"
                      onClick={() => moveSourcePriority(idx, -1)}
                      disabled={idx === 0}
                      className="w-7 h-7 rounded flex items-center justify-center disabled:opacity-20 cursor-pointer"
                      style={{ color: 'var(--muted)' }}
                    >
                      <ArrowUp size={13} />
                    </button>
                    <button
                      type="button"
                      onClick={() => moveSourcePriority(idx, 1)}
                      disabled={idx === playbackSettings.sourcePriority.length - 1}
                      className="w-7 h-7 rounded flex items-center justify-center disabled:opacity-20 cursor-pointer"
                      style={{ color: 'var(--muted)' }}
                    >
                      <ArrowDown size={13} />
                    </button>
                  </div>
                </div>
              ))}
            </div>
          </div>

          {/* Global Metadata Catalogue */}
          <div className="flex flex-wrap items-center justify-between gap-3 pt-3 border-t" style={{ borderColor: 'var(--border)' }}>
            <span className="text-[13.5px] font-medium" style={{ color: 'var(--text)' }}>
              Global Metadata Catalogue
            </span>
            <div className="flex gap-1.5 flex-wrap">
              {(['MusicBrainz', 'Deezer', 'Apple Music', 'YouTube Music'] as const).map((cat) => (
                <button
                  key={cat}
                  type="button"
                  onClick={() => onUpdatePlaybackSettings({ globalCatalogue: cat })}
                  className="h-8 px-3 rounded-full text-[12px] font-medium cursor-pointer"
                  style={
                    playbackSettings.globalCatalogue === cat
                      ? { backgroundColor: 'var(--accent)', color: 'var(--on-accent)' }
                      : { backgroundColor: 'var(--surface2)', color: 'var(--muted)' }
                  }
                >
                  {cat}
                </button>
              ))}
            </div>
          </div>
        </div>
      );
    }

    if (effectiveCategory === 'accounts') {
      return (
        <div className="space-y-5 lokal-view-enter">
          <div className="divide-y" style={{ borderColor: 'var(--border)' }}>
            <div className="py-3 space-y-2" style={{ borderColor: 'var(--border)' }}>
              <div className="flex items-center justify-between">
                <div>
                  <p className="text-[14px] font-medium" style={{ color: 'var(--text)' }}>Spotify</p>
                  <p className="text-[12px]" style={{ color: 'var(--muted)' }}>
                    {accounts.spotify.connected ? `Connected as ${accounts.spotify.username}` : 'Not linked'}
                  </p>
                </div>
                <ToggleSwitch
                  checked={accounts.spotify.connected}
                  onChange={(v) =>
                    onUpdateAccounts({
                      ...accounts,
                      spotify: { ...accounts.spotify, connected: v, username: accounts.spotify.username || 'lokal.user' },
                    })
                  }
                  label="Spotify"
                />
              </div>
              {accounts.spotify.connected && (
                <label className="flex items-center justify-between text-[12px] pl-1 cursor-pointer" style={{ color: 'var(--muted)' }}>
                  <span>Two-way Sync Liked Songs</span>
                  <input
                    type="checkbox"
                    checked={accounts.spotify.syncLikedSongs}
                    onChange={(e) =>
                      onUpdateAccounts({
                        ...accounts,
                        spotify: { ...accounts.spotify, syncLikedSongs: e.target.checked },
                      })
                    }
                    className="accent-[var(--accent)]"
                  />
                </label>
              )}
            </div>

            {/* Full YouTube Music Login, InnerTubeX Client & PO-Token Infrastructure */}
            <div className="py-3.5 space-y-3" style={{ borderColor: 'var(--border)' }}>
              <div className="flex items-center justify-between gap-3">
                <div>
                  <p className="text-[14px] font-medium" style={{ color: 'var(--text)' }}>
                    YouTube Music & InnerTubeX Engine
                  </p>
                  <p className="text-[12px]" style={{ color: 'var(--muted)' }}>
                    {accounts.youtubeMusic.connected
                      ? `Signed in (${accounts.youtubeMusic.username}) · ${accounts.youtubeMusic.resolverClient ?? 'InnerTubeX'} · authuser=${accounts.youtubeMusic.authUserIndex ?? 0}`
                      : 'Guest mode — sign in with SAPISID cookie session for personal Supermix & Replay shelves'}
                  </p>
                </div>
                <ToggleSwitch
                  checked={accounts.youtubeMusic.connected}
                  onChange={(v) =>
                    onUpdateAccounts({
                      ...accounts,
                      youtubeMusic: {
                        ...accounts.youtubeMusic,
                        connected: v,
                        username: ytmEmailDraft.trim() || accounts.youtubeMusic.username || 'listener@lokal.audio',
                        authMode: v ? 'cookie' : 'guest',
                      },
                    })
                  }
                  label="YouTube Music"
                />
              </div>

              <div className="p-3 rounded-xl space-y-3" style={{ backgroundColor: 'var(--surface2)' }}>
                <div className="grid grid-cols-1 sm:grid-cols-2 gap-2">
                  <input
                    type="text"
                    value={ytmEmailDraft}
                    onChange={(e) => setYtmEmailDraft(e.target.value)}
                    placeholder="YouTube account handle / email"
                    className="h-8 px-3 rounded-lg text-[12px] outline-none"
                    style={{ backgroundColor: 'var(--surface)', color: 'var(--text)', border: '1px solid var(--border)' }}
                  />
                  <input
                    type="password"
                    value={ytmCookieDraft}
                    onChange={(e) => setYtmCookieDraft(e.target.value)}
                    placeholder="Paste SAPISID / Cookie session (optional)"
                    className="h-8 px-3 rounded-lg text-[12px] outline-none"
                    style={{ backgroundColor: 'var(--surface)', color: 'var(--text)', border: '1px solid var(--border)' }}
                  />
                </div>

                <div className="flex flex-wrap items-center justify-between gap-2 text-[12px]">
                  <div className="flex items-center gap-2 flex-wrap">
                    <span style={{ color: 'var(--muted)' }}>Resolver:</span>
                    {(['InnerTubeX', 'WEB_REMIX', 'IOS_MUSIC', 'TV_EMBEDDED'] as YoutubeMusicClient[]).map((cl) => (
                      <button
                        key={cl}
                        type="button"
                        onClick={() =>
                          onUpdateAccounts({
                            ...accounts,
                            youtubeMusic: { ...accounts.youtubeMusic, resolverClient: cl },
                          })
                        }
                        className="h-7 px-2.5 rounded-full font-mono-tabular text-[11px] cursor-pointer"
                        style={
                          (accounts.youtubeMusic.resolverClient ?? 'InnerTubeX') === cl
                            ? { backgroundColor: 'var(--accent)', color: 'var(--on-accent)' }
                            : { backgroundColor: 'var(--surface)', color: 'var(--muted)' }
                        }
                      >
                        {cl}
                      </button>
                    ))}
                  </div>

                  <button
                    type="button"
                    onClick={() =>
                      onUpdateAccounts({
                        ...accounts,
                        youtubeMusic: {
                          ...accounts.youtubeMusic,
                          connected: true,
                          username: ytmEmailDraft.trim() || 'alex@lokal.audio',
                          authMode: ytmCookieDraft.trim() ? 'cookie' : accounts.youtubeMusic.authMode ?? 'cookie',
                        },
                      })
                    }
                    className="h-7 px-3 rounded-full text-[11.5px] font-semibold cursor-pointer"
                    style={{ backgroundColor: 'var(--accent)', color: 'var(--on-accent)' }}
                  >
                    Save YTM Session
                  </button>
                </div>

                <div className="flex flex-wrap items-center justify-between gap-3 pt-1 border-t text-[12px]" style={{ borderColor: 'var(--border)' }}>
                  <label className="flex items-center gap-2 cursor-pointer" style={{ color: 'var(--text)' }}>
                    <input
                      type="checkbox"
                      checked={accounts.youtubeMusic.poTokenSolverEnabled ?? true}
                      onChange={(e) =>
                        onUpdateAccounts({
                          ...accounts,
                          youtubeMusic: { ...accounts.youtubeMusic, poTokenSolverEnabled: e.target.checked },
                        })
                      }
                      className="accent-[var(--accent)]"
                    />
                    PO-Token / EJS 0.8.0 Cipher Solver
                  </label>
                  <label className="flex items-center gap-2 cursor-pointer" style={{ color: 'var(--text)' }}>
                    <input
                      type="checkbox"
                      checked={accounts.youtubeMusic.matchMusicVideos ?? true}
                      onChange={(e) => {
                        onUpdateAccounts({
                          ...accounts,
                          youtubeMusic: { ...accounts.youtubeMusic, matchMusicVideos: e.target.checked },
                        });
                        onUpdatePlaybackSettings({ musicVideosEnabled: e.target.checked });
                      }}
                      className="accent-[var(--accent)]"
                    />
                    Match Official Music Videos
                  </label>
                </div>
              </div>
            </div>

            {[
              {
                name: 'Last.fm Scrobbling',
                sub: accounts.lastFm.connected ? `Scrobbling as ${accounts.lastFm.username}` : 'Not linked',
                checked: accounts.lastFm.connected,
                onChange: (v: boolean) =>
                  onUpdateAccounts({
                    ...accounts,
                    lastFm: { connected: v, scrobbling: v, username: accounts.lastFm.username || 'lokal_listener' },
                  }),
              },
              {
                name: 'ListenBrainz',
                sub: accounts.listenBrainz.connected ? `Scrobbling as ${accounts.listenBrainz.username || 'alex_hifi'}` : 'Not linked',
                checked: accounts.listenBrainz.connected,
                onChange: (v: boolean) =>
                  onUpdateAccounts({
                    ...accounts,
                    listenBrainz: { connected: v, scrobbling: v, username: accounts.listenBrainz.username || 'alex_hifi' },
                  }),
              },
              {
                name: 'Soulseek P2P Network',
                sub: accounts.soulseek.connected
                  ? `${accounts.soulseek.username} · Port ${accounts.soulseek.port}`
                  : 'Disconnected',
                checked: accounts.soulseek.connected,
                onChange: (v: boolean) =>
                  onUpdateAccounts({ ...accounts, soulseek: { ...accounts.soulseek, connected: v } }),
              },
              {
                name: 'Tidal HiFi Bridge',
                sub: accounts.tidal.connected ? 'Linked playlists & motion artwork active' : 'Not linked',
                checked: accounts.tidal.connected,
                onChange: (v: boolean) =>
                  onUpdateAccounts({ ...accounts, tidal: { connected: v, username: 'tidal_hifi' } }),
              },
            ].map((acc) => (
              <div key={acc.name} className="py-3 flex items-center justify-between" style={{ borderColor: 'var(--border)' }}>
                <div>
                  <p className="text-[14px] font-medium flex items-center gap-1.5" style={{ color: 'var(--text)' }}>
                    {acc.name.includes('Soulseek') && <Server size={13} />}
                    {acc.name}
                  </p>
                  <p className="text-[12px]" style={{ color: 'var(--muted)' }}>{acc.sub}</p>
                </div>
                <ToggleSwitch checked={acc.checked} onChange={acc.onChange} label={acc.name} />
              </div>
            ))}

            {/* Discord Rich Presence */}
            <div className="py-3 space-y-2.5" style={{ borderColor: 'var(--border)' }}>
              <div className="flex items-center justify-between">
                <div>
                  <p className="text-[14px] font-medium" style={{ color: 'var(--text)' }}>
                    Discord Rich Presence
                  </p>
                  <p className="text-[12px]" style={{ color: 'var(--muted)' }}>
                    Broadcast live track & lossless spec to Discord
                  </p>
                </div>
                <ToggleSwitch
                  checked={accounts.discordRichPresence.enabled}
                  onChange={(v) =>
                    onUpdateAccounts({
                      ...accounts,
                      discordRichPresence: { ...accounts.discordRichPresence, enabled: v },
                    })
                  }
                  label="Discord Rich Presence"
                />
              </div>
              {accounts.discordRichPresence.enabled && currentTrack && (
                <div className="p-2.5 rounded-xl flex items-center gap-3 text-[12px]" style={{ backgroundColor: 'var(--surface2)' }}>
                  <img src={currentTrack.artworkUri} alt="" className="w-10 h-10 rounded-lg object-cover" />
                  <div className="min-w-0">
                    <p className="text-[10.5px] font-semibold uppercase tracking-wider" style={{ color: 'var(--accent)' }}>
                      Listening to Lokal
                    </p>
                    <p className="font-medium truncate" style={{ color: 'var(--text)' }}>
                      {currentTrack.title} · {currentTrack.artist}
                    </p>
                    <p className="font-mono-tabular text-[11px]" style={{ color: 'var(--muted)' }}>
                      {formatTrackSpec(currentTrack)}
                    </p>
                  </div>
                </div>
              )}
            </div>
          </div>

          {/* JSON Backups */}
          <div className="flex flex-wrap items-center justify-between gap-3 pt-3 border-t" style={{ borderColor: 'var(--border)' }}>
            <div>
              <p className="text-[14px] font-medium flex items-center gap-1.5" style={{ color: 'var(--text)' }}>
                <Database size={14} style={{ color: 'var(--accent)' }} /> Portable JSON Backup
              </p>
              <p className="text-[12px]" style={{ color: 'var(--muted)' }}>
                Export or restore playlists, themes & settings across devices
              </p>
            </div>
            <div className="flex items-center gap-2">
              <button
                type="button"
                onClick={onExportBackup}
                className="h-9 px-3.5 rounded-full text-[12px] font-semibold flex items-center gap-1.5 cursor-pointer"
                style={{ backgroundColor: 'var(--accent)', color: 'var(--on-accent)' }}
              >
                <Download size={13} /> Export
              </button>
              <button
                type="button"
                onClick={() => backupFileRef.current?.click()}
                className="h-9 px-3.5 rounded-full text-[12px] font-medium flex items-center gap-1.5 cursor-pointer"
                style={{ backgroundColor: 'var(--surface2)', color: 'var(--text)' }}
              >
                <Upload size={13} /> Restore
              </button>
            </div>
          </div>
        </div>
      );
    }

    return (
      <div className="space-y-4 lokal-view-enter">
        <div className="flex items-center gap-3.5">
          <img src="/assets/branding/lokal_icon.png" alt="Lokal" className="w-12 h-12 rounded-xl" />
          <div>
            <h3 className="font-display text-[20px]" style={{ color: 'var(--text)' }}>
              Lokal · Unified Desktop, Tablet & Mobile
            </h3>
            <p className="text-[12.5px]" style={{ color: 'var(--muted)' }}>
              GPL-3.0 · Cal Sans + DM Mono · 100% Local-First Architecture
            </p>
          </div>
        </div>
        <p className="text-[13px] leading-relaxed" style={{ color: 'var(--muted)' }}>
          Designed for audiophile clarity without compromise: 1:1 Cover Flow, split-stage Tablet & Desktop player layouts, honest non-bit-perfect signal transparency, and full parity across add-ons, NAS servers, Soulseek, synced lyrics, and Lokal Link v2.
        </p>
      </div>
    );
  };

  const currentCatMeta = CATEGORIES.find((c) => c.id === effectiveCategory) ?? CATEGORIES[0];

  return (
    <div className="space-y-4 pb-4 lokal-view-enter">
      <input
        ref={backupFileRef}
        type="file"
        accept="application/json,.json"
        className="hidden"
        onChange={(e) => {
          const f = e.target.files?.[0];
          if (!f) return;
          f.text().then(onImportBackup);
          e.target.value = '';
        }}
      />

      {/* Compact Top Bar */}
      <header className="flex flex-wrap items-center justify-between gap-3 pb-3 border-b" style={{ borderColor: 'var(--border)' }}>
        <div className="flex items-center gap-2">
          {mobileDrillOpen && (
            <button
              type="button"
              onClick={() => setMobileDrillOpen(false)}
              className="md:hidden w-8 h-8 rounded-full flex items-center justify-center cursor-pointer"
              style={{ color: 'var(--text)' }}
              aria-label="Back to settings menu"
            >
              <ChevronLeft size={20} />
            </button>
          )}
          <h1 className="font-display text-[26px] leading-none" style={{ color: 'var(--text)' }}>
            {mobileDrillOpen ? currentCatMeta.label : 'Settings'}
          </h1>
        </div>

        <div className="flex items-center gap-2">
          <div
            className="flex items-center gap-2 px-3 h-9 rounded-full w-48 sm:w-60"
            style={{ backgroundColor: 'var(--surface)', border: '1px solid var(--border)' }}
          >
            <Search size={14} style={{ color: 'var(--muted)' }} />
            <input
              type="text"
              value={searchQuery}
              onChange={(e) => setSearchQuery(e.target.value)}
              placeholder="Filter settings…"
              className="flex-1 bg-transparent text-[12.5px] outline-none"
              style={{ color: 'var(--text)' }}
            />
            {searchQuery && (
              <button type="button" onClick={() => setSearchQuery('')} className="cursor-pointer" style={{ color: 'var(--muted)' }}>
                <X size={12} />
              </button>
            )}
          </div>
          {onClose && (
            <button
              type="button"
              onClick={onClose}
              className="h-9 px-4 rounded-full text-[12.5px] font-semibold cursor-pointer"
              style={{ backgroundColor: 'var(--accent)', color: 'var(--on-accent)' }}
            >
              Done
            </button>
          )}
        </div>
      </header>

      {/* Master-Detail Split Preferences (Zero Endless Scroll!) */}
      <div className="grid grid-cols-1 md:grid-cols-12 gap-6 items-start">
        {/* Left Category Rail (Always visible on Tablet/Desktop; Menu list on Mobile) */}
        <nav
          aria-label="Settings categories"
          className={`md:col-span-4 space-y-0.5 ${mobileDrillOpen ? 'hidden md:block' : 'block'}`}
        >
          {visibleCategories.map((cat) => {
            const Icon = cat.icon;
            const active = effectiveCategory === cat.id;
            return (
              <button
                key={cat.id}
                type="button"
                onClick={() => {
                  setActiveCategory(cat.id);
                  setMobileDrillOpen(true);
                }}
                className="w-full text-left px-3 py-2.5 rounded-xl flex items-center justify-between gap-2.5 transition-colors cursor-pointer"
                style={
                  active
                    ? {
                        backgroundColor: 'color-mix(in srgb, var(--accent) 13%, transparent)',
                        color: 'var(--accent)',
                      }
                    : { color: 'var(--text)' }
                }
              >
                <div className="flex items-center gap-3 min-w-0">
                  <Icon size={16} />
                  <div className="min-w-0">
                    <p className="text-[13.5px] font-medium truncate">{cat.label}</p>
                    <p
                      className="text-[11px] truncate"
                      style={{ color: active ? 'var(--accent)' : 'var(--muted)', opacity: active ? 0.8 : 1 }}
                    >
                      {cat.subtitle}
                    </p>
                  </div>
                </div>
                <ChevronRight size={14} className="md:hidden shrink-0 opacity-45" />
              </button>
            );
          })}
        </nav>

        {/* Right Focused Content Pane */}
        <div
          className={`md:col-span-8 md:pl-6 md:border-l min-h-[420px] ${
            mobileDrillOpen ? 'block' : 'hidden md:block'
          }`}
          style={{ borderColor: 'var(--border)' }}
        >
          <div className="hidden md:block pb-3 mb-4 border-b" style={{ borderColor: 'var(--border)' }}>
            <h2 className="font-display text-[20px]" style={{ color: 'var(--text)' }}>
              {currentCatMeta.label}
            </h2>
            <p className="text-[12.5px]" style={{ color: 'var(--muted)' }}>
              {currentCatMeta.subtitle}
            </p>
          </div>
          {renderCategoryBody()}
        </div>
      </div>
    </div>
  );
};
