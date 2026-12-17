import React, { useCallback, useEffect, useMemo, useRef, useState } from 'react';
import { Check, Plus, X } from 'lucide-react';
import {
  AddonSource,
  ConnectedAccounts,
  DEFAULT_PLAYBACK_SETTINGS,
  DesktopQueueItem,
  DesktopRemoteState,
  DiscoveredDevice,
  DownloadJob,
  FlowConfig,
  HomeMode,
  INITIAL_LYRICS_SOURCES,
  LOKAL_THEMES,
  LibrarySection,
  LokalThemeId,
  LyricsDocument,
  LyricsSourceConfig,
  NetworkServer,
  OnlineCatalogItem,
  PlayEvent,
  PlaybackSettings,
  Playlist,
  PrimaryTab,
  RadioStation,
  RepeatMode,
  Track,
} from './types/lokal';
import {
  DISCOVERY_MIX_CARDS,
  DiscoveryMixCard,
  INITIAL_ACCOUNTS,
  INITIAL_ADDONS,
  INITIAL_NETWORK_SERVERS,
  INITIAL_PLAYLISTS,
  INITIAL_RADIO_STATIONS,
  INITIAL_TRACKS,
  ONLINE_CATALOG,
  buildInitialPlayEvents,
} from './core/demoLibrary';
import {
  buildSmartMixes,
  classifyQuality,
  contrastOnAccent,
  generateWaveformPeaks,
  smartShuffleTracks,
} from './core/lokalCore';
import { LokalWebAudioEngine } from './core/audioEngine';
import { HomeScreen } from './components/HomeScreen';
import { LibraryScreen } from './components/LibraryScreen';
import { SearchScreen } from './components/SearchScreen';
import { YouRecapScreen } from './components/YouRecapScreen';
import { SettingsCategoryId, SettingsScreen } from './components/SettingsScreen';
import { FullPlayerModal } from './components/FullPlayerModal';
import {
  DesktopRightPanel,
  DesktopSidebar,
  TabletNavRail,
} from './components/DesktopWorkspaceChrome';
import {
  DesktopPlayerBar,
  MobileGlassDock,
  TabletFloatingPlayerBar,
} from './components/FloatingChrome';
import { ClassipodModal } from './components/ClassipodModal';
import { CoverFlowAlbum } from './components/CoverFlow';

const STORAGE_KEY = 'lokal_unified_state_v2';

function loadSaved<T>(key: string, fallback: T): T {
  try {
    const raw = localStorage.getItem(`${STORAGE_KEY}_${key}`);
    return raw ? (JSON.parse(raw) as T) : fallback;
  } catch {
    return fallback;
  }
}

function saveState<T>(key: string, value: T): void {
  try {
    localStorage.setItem(`${STORAGE_KEY}_${key}`, JSON.stringify(value));
  } catch {
    // ignore storage quota errors
  }
}

function parseLrcText(raw: string, fileName: string): LyricsDocument {
  const lines = raw
    .split(/\r?\n/)
    .map((line) => {
      const m = line.match(/\[(\d{1,2}):(\d{2})(?:\.(\d{1,3}))?\](.*)/);
      if (!m) return null;
      const mins = Number(m[1]);
      const secs = Number(m[2]);
      const frac = m[3] ? Number(m[3].padEnd(3, '0')) : 0;
      const startMs = mins * 60_000 + secs * 1_000 + frac;
      const text = m[4].trim();
      if (!text) return null;
      return { startMs, endMs: startMs + 4_500, text };
    })
    .filter((l): l is { startMs: number; endMs: number; text: string } => Boolean(l));

  if (lines.length === 0) {
    const plain = raw
      .split(/\r?\n/)
      .map((l) => l.trim())
      .filter(Boolean);
    return {
      provider: `Imported · ${fileName}`,
      format: 'Plain',
      synced: false,
      wordSynced: false,
      lines: plain.map((text, idx) => ({
        startMs: idx * 5_000,
        endMs: (idx + 1) * 5_000,
        text,
      })),
      plainText: plain.join('\n'),
    };
  }

  for (let i = 0; i < lines.length - 1; i++) {
    lines[i].endMs = Math.max(lines[i].startMs + 800, lines[i + 1].startMs);
  }

  return {
    provider: `Local File · ${fileName}`,
    format: fileName.toLowerCase().endsWith('.ttml') ? 'TTML' : 'LRC',
    synced: true,
    wordSynced: false,
    lines,
    plainText: lines.map((l) => l.text).join('\n'),
  };
}

export function App() {
  // Visual & layout preferences
  const [themeId, setThemeId] = useState<LokalThemeId>(() => loadSaved('theme', 'dark'));
  const [accentHex, setAccentHex] = useState<string>(() => loadSaved('accent', '#E8FF57'));
  const [playbackSettings, setPlaybackSettings] = useState<PlaybackSettings>(() => {
    const saved = loadSaved<Partial<PlaybackSettings>>('playbackSettings', {});
    return {
      ...DEFAULT_PLAYBACK_SETTINGS,
      ...saved,
      discoveryPrefs: {
        ...DEFAULT_PLAYBACK_SETTINGS.discoveryPrefs,
        ...(saved.discoveryPrefs ?? {}),
      },
      perSongDisabledMotionIds: saved.perSongDisabledMotionIds ?? [],
    };
  });
  const [lyricsSources, setLyricsSources] = useState<LyricsSourceConfig[]>(() =>
    loadSaved('lyricsSources', INITIAL_LYRICS_SOURCES)
  );
  const [profileName, setProfileName] = useState<string>(() => loadSaved('profileName', 'Alex'));

  // Navigation state
  const [activeTab, setActiveTab] = useState<PrimaryTab>('home');
  const [homeMode, setHomeMode] = useState<HomeMode>('local');
  const [librarySection, setLibrarySection] = useState<LibrarySection>('albums');
  const [activePlaylistId, setActivePlaylistId] = useState<string | null>(null);
  const [activeAlbumKey, setActiveAlbumKey] = useState<string | null>(null);
  const [activeArtistName, setActiveArtistName] = useState<string | null>(null);
  const [settingsOpen, setSettingsOpen] = useState(false);
  const [settingsCategory, setSettingsCategory] = useState<SettingsCategoryId>('appearance');
  const [rightPanelOpen, setRightPanelOpen] = useState(false);
  const [fullPlayerOpen, setFullPlayerOpen] = useState(false);
  const [fullPlayerOpenVideo, setFullPlayerOpenVideo] = useState(false);
  const [classipodOpen, setClassipodOpen] = useState(false);

  // Viewport detection for Adaptive Desktop / Tablet / Mobile Continuity
  const [viewportWidth, setViewportWidth] = useState(() =>
    typeof window !== 'undefined' ? window.innerWidth : 1440
  );

  useEffect(() => {
    const onResize = () => setViewportWidth(window.innerWidth);
    window.addEventListener('resize', onResize);
    return () => window.removeEventListener('resize', onResize);
  }, []);

  const resolvedShell: 'desktop' | 'tablet' | 'mobile' = useMemo(() => {
    if (playbackSettings.layoutMode !== 'adaptive') {
      return playbackSettings.layoutMode;
    }
    if (viewportWidth >= 1200) return 'desktop';
    if (viewportWidth >= 768) return 'tablet';
    return 'mobile';
  }, [playbackSettings.layoutMode, viewportWidth]);

  // Library, playlists, radio, add-ons, NAS, accounts, history
  const [tracks, setTracks] = useState<Track[]>(() => INITIAL_TRACKS);
  const [playlists, setPlaylists] = useState<Playlist[]>(() =>
    loadSaved('playlists', INITIAL_PLAYLISTS)
  );
  const [radioStations, setRadioStations] = useState<RadioStation[]>(() =>
    loadSaved('radioStations', INITIAL_RADIO_STATIONS)
  );
  const [addons, setAddons] = useState<AddonSource[]>(() => loadSaved('addons', INITIAL_ADDONS));
  const [networkServers, setNetworkServers] = useState<NetworkServer[]>(() =>
    loadSaved('networkServers', INITIAL_NETWORK_SERVERS)
  );
  const [accounts, setAccounts] = useState<ConnectedAccounts>(() => {
    const saved = loadSaved<Partial<ConnectedAccounts>>('accounts', {});
    return {
      ...INITIAL_ACCOUNTS,
      ...saved,
      spotify: { ...INITIAL_ACCOUNTS.spotify, ...(saved.spotify ?? {}) },
      youtubeMusic: { ...INITIAL_ACCOUNTS.youtubeMusic, ...(saved.youtubeMusic ?? {}) },
      lastFm: { ...INITIAL_ACCOUNTS.lastFm, ...(saved.lastFm ?? {}) },
      listenBrainz: { ...INITIAL_ACCOUNTS.listenBrainz, ...(saved.listenBrainz ?? {}) },
      soulseek: { ...INITIAL_ACCOUNTS.soulseek, ...(saved.soulseek ?? {}) },
      tidal: { ...INITIAL_ACCOUNTS.tidal, ...(saved.tidal ?? {}) },
    };
  });
  const [followedArtists, setFollowedArtists] = useState<string[]>(() =>
    loadSaved('followedArtists', ['Kira Solis', 'Vespera Trio', 'Fjordline'])
  );
  const [playEvents, setPlayEvents] = useState<PlayEvent[]>(() =>
    loadSaved('playEvents', buildInitialPlayEvents())
  );
  const [cooldownIds, setCooldownIds] = useState<string[]>(() => loadSaved('cooldownIds', []));
  const [flowConfig, setFlowConfig] = useState<FlowConfig>(() =>
    loadSaved('flowConfig', {
      mood: 'Late Night',
      discoveryAxis: 45,
      energyAxis: 40,
      losslessOnly: false,
      excludedGenres: [],
      bannedTrackIds: [],
    })
  );
  const [downloadJobs, setDownloadJobs] = useState<DownloadJob[]>([]);

  // Playback state
  const [queue, setQueue] = useState<Track[]>(() => INITIAL_TRACKS);
  const [currentIndex, setCurrentIndex] = useState(0);
  const [isPlaying, setIsPlaying] = useState(false);
  const [positionMs, setPositionMs] = useState(0);
  const [shuffle, setShuffle] = useState(false);
  const [repeatMode, setRepeatMode] = useState<RepeatMode>('off');
  const [volume, setVolume] = useState(0.85);
  const [playbackSpeed, setPlaybackSpeed] = useState(1.0);
  const [eqEnabled, setEqEnabled] = useState(false);
  const [eqPresetId, setEqPresetId] = useState('flat');
  const [eqGains, setEqGains] = useState<number[]>(() => new Array(10).fill(0));
  const [sleepTimerMin, setSleepTimerMin] = useState<number | null>(null);

  // Add-to-playlist modal, scan progress & toast
  const [playlistPickerTrack, setPlaylistPickerTrack] = useState<Track | null>(null);
  const [toast, setToast] = useState<string | null>(null);
  const [scanProgress, setScanProgress] = useState<{ scanned: number; total: number } | null>(null);
  const fileInputRef = useRef<HTMLInputElement | null>(null);
  const folderInputRef = useRef<HTMLInputElement | null>(null);

  // Lokal Link v2 Desktop Companion
  const [discoveredDevices] = useState<DiscoveredDevice[]>([
    {
      id: 'desk_studio_mac',
      name: 'Studio MacBook Pro',
      platform: 'macOS · Lokal Desktop 2.4',
      version: '2.4.0',
      host: '192.168.1.18',
      port: 47832,
      baseUrl: 'http://192.168.1.18:47832',
      playing: true,
      title: INITIAL_TRACKS[2].title,
      artist: INITIAL_TRACKS[2].artist,
      positionMs: 64_200,
      durationMs: INITIAL_TRACKS[2].durationMs,
      pinRequired: false,
    },
    {
      id: 'desk_workstation_win',
      name: 'Listening Room Workstation',
      platform: 'Windows · Lokal Desktop 2.4',
      version: '2.4.0',
      host: '192.168.1.42',
      port: 47832,
      baseUrl: 'http://192.168.1.42:47832',
      playing: false,
      title: INITIAL_TRACKS[6].title,
      artist: INITIAL_TRACKS[6].artist,
      positionMs: 18_500,
      durationMs: INITIAL_TRACKS[6].durationMs,
      pinRequired: false,
    },
  ]);
  const [desktopRemote, setDesktopRemote] = useState<DesktopRemoteState | null>(null);

  const showToast = useCallback((msg: string) => {
    setToast(msg);
  }, []);

  useEffect(() => {
    if (!toast) return;
    const t = window.setTimeout(() => setToast(null), 2600);
    return () => window.clearTimeout(t);
  }, [toast]);

  // Persist state
  useEffect(() => saveState('theme', themeId), [themeId]);
  useEffect(() => saveState('accent', accentHex), [accentHex]);
  useEffect(() => saveState('playbackSettings', playbackSettings), [playbackSettings]);
  useEffect(() => saveState('lyricsSources', lyricsSources), [lyricsSources]);
  useEffect(() => saveState('profileName', profileName), [profileName]);
  useEffect(() => saveState('playlists', playlists), [playlists]);
  useEffect(() => saveState('radioStations', radioStations), [radioStations]);
  useEffect(() => saveState('addons', addons), [addons]);
  useEffect(() => saveState('networkServers', networkServers), [networkServers]);
  useEffect(() => saveState('accounts', accounts), [accounts]);
  useEffect(() => saveState('followedArtists', followedArtists), [followedArtists]);
  useEffect(() => saveState('playEvents', playEvents.slice(0, 300)), [playEvents]);
  useEffect(() => saveState('cooldownIds', cooldownIds.slice(0, 120)), [cooldownIds]);
  useEffect(() => saveState('flowConfig', flowConfig), [flowConfig]);

  // Apply unified Lokal CSS tokens
  useEffect(() => {
    const theme = LOKAL_THEMES.find((t) => t.id === themeId) ?? LOKAL_THEMES[0];
    const root = document.documentElement;
    root.dataset.theme = theme.id;
    root.dataset.performance = playbackSettings.performanceMode ? 'true' : 'false';
    root.style.setProperty('--bg', theme.bg);
    root.style.setProperty('--surface', theme.surface);
    root.style.setProperty('--surface2', theme.surface2);
    root.style.setProperty('--surface3', theme.surface3);
    root.style.setProperty('--border', theme.isLight ? 'rgba(0,0,0,0.08)' : 'rgba(255,255,255,0.08)');
    root.style.setProperty('--border2', theme.isLight ? 'rgba(0,0,0,0.15)' : 'rgba(255,255,255,0.14)');
    root.style.setProperty('--text', theme.text);
    root.style.setProperty('--muted', theme.muted);
    root.style.setProperty('--muted2', theme.muted2);
    root.style.setProperty('--accent', accentHex);
    root.style.setProperty('--on-accent', contrastOnAccent(accentHex));

    if (theme.isLight) {
      root.style.setProperty('--glass-bg', 'rgba(255, 255, 255, 0.72)');
      root.style.setProperty('--glass-bg-strong', 'rgba(255, 255, 255, 0.88)');
      root.style.setProperty('--glass-rim', 'rgba(0, 0, 0, 0.09)');
      root.style.setProperty('--glass-rim-inner', 'rgba(255, 255, 255, 0.78)');
      root.style.setProperty('--glass-shadow', '0 16px 38px rgba(0, 0, 0, 0.12)');
      root.style.setProperty('--hover-tint', 'rgba(0, 0, 0, 0.04)');
      root.style.setProperty('--active-tint', 'rgba(0, 0, 0, 0.08)');
    } else {
      root.style.setProperty('--glass-bg', 'rgba(18, 18, 20, 0.64)');
      root.style.setProperty('--glass-bg-strong', 'rgba(16, 16, 18, 0.8)');
      root.style.setProperty('--glass-rim', 'rgba(255, 255, 255, 0.13)');
      root.style.setProperty('--glass-rim-inner', 'rgba(255, 255, 255, 0.07)');
      root.style.setProperty('--glass-shadow', '0 20px 48px rgba(0, 0, 0, 0.52)');
      root.style.setProperty('--hover-tint', 'rgba(255, 255, 255, 0.045)');
      root.style.setProperty('--active-tint', 'rgba(255, 255, 255, 0.09)');
    }
  }, [themeId, accentHex, playbackSettings.performanceMode]);

  const currentTrack = queue[currentIndex] ?? tracks[0] ?? null;

  // Web Audio engine lifecycle
  const engineRef = useRef<LokalWebAudioEngine | null>(null);
  const handleTrackEndedRef = useRef<() => void>(() => {});

  useEffect(() => {
    const engine = new LokalWebAudioEngine({
      onPosition: (ms) => setPositionMs(ms),
      onEnded: () => handleTrackEndedRef.current(),
    });
    engineRef.current = engine;
    if (INITIAL_TRACKS[0]) {
      engine.loadTrack(INITIAL_TRACKS[0], false, 0);
    }
    return () => engine.destroy();
  }, []);

  useEffect(() => {
    engineRef.current?.setEq(eqEnabled, eqGains);
  }, [eqEnabled, eqGains]);

  useEffect(() => {
    engineRef.current?.setReplayGain(playbackSettings.replayGain);
  }, [playbackSettings.replayGain]);

  useEffect(() => {
    engineRef.current?.setCrossfadeSec(playbackSettings.crossfadeSec);
  }, [playbackSettings.crossfadeSec]);

  useEffect(() => {
    engineRef.current?.setPlaybackSpeed(playbackSpeed);
  }, [playbackSpeed]);

  useEffect(() => {
    engineRef.current?.setVolume(volume);
  }, [volume]);

  useEffect(() => {
    engineRef.current?.setAtmosSpatial(
      playbackSettings.atmosMode,
      playbackSettings.atmosSpatialWidth
    );
  }, [playbackSettings.atmosMode, playbackSettings.atmosSpatialWidth]);

  useEffect(() => {
    if (!sleepTimerMin) return;
    const timeout = window.setTimeout(() => {
      engineRef.current?.pause();
      setIsPlaying(false);
      setSleepTimerMin(null);
      showToast('Sleep timer finished — playback paused');
    }, sleepTimerMin * 60_000);
    return () => window.clearTimeout(timeout);
  }, [sleepTimerMin, showToast]);

  const recordPlay = useCallback((track: Track) => {
    setTracks((prev) =>
      prev.map((t) => (t.id === track.id ? { ...t, playCount: t.playCount + 1 } : t))
    );
    setCooldownIds((prev) => [track.id, ...prev.filter((id) => id !== track.id)].slice(0, 80));
    setPlayEvents((prev) => [
      {
        trackId: track.id,
        artist: track.artist,
        title: track.title,
        durationSec: Math.round(track.durationMs / 1000),
        timestampMs: Date.now(),
      },
      ...prev,
    ]);
  }, []);

  const loadAndPlay = useCallback(
    (track: Track, newQueue?: Track[], startMs = 0) => {
      const targetQueue = newQueue && newQueue.length > 0 ? newQueue : queue;
      const idx = targetQueue.findIndex((t) => t.id === track.id);
      if (idx >= 0) {
        setQueue(targetQueue);
        setCurrentIndex(idx);
      } else {
        setQueue([track, ...targetQueue]);
        setCurrentIndex(0);
      }
      engineRef.current?.loadTrack(track, true, startMs);
      setIsPlaying(true);
      recordPlay(track);
    },
    [queue, recordPlay]
  );

  const handleNext = useCallback(() => {
    if (queue.length === 0) return;
    if (repeatMode === 'one' && currentTrack) {
      engineRef.current?.loadTrack(currentTrack, true, 0);
      setIsPlaying(true);
      return;
    }
    const nextIdx = currentIndex + 1;
    if (nextIdx < queue.length) {
      const nextTrack = queue[nextIdx];
      setCurrentIndex(nextIdx);
      engineRef.current?.loadTrack(nextTrack, true, 0);
      setIsPlaying(true);
      recordPlay(nextTrack);
    } else if (repeatMode === 'all') {
      const first = queue[0];
      setCurrentIndex(0);
      engineRef.current?.loadTrack(first, true, 0);
      setIsPlaying(true);
      recordPlay(first);
    } else {
      engineRef.current?.pause();
      setIsPlaying(false);
    }
  }, [queue, currentIndex, repeatMode, currentTrack, recordPlay]);

  useEffect(() => {
    handleTrackEndedRef.current = handleNext;
  }, [handleNext]);

  const handlePrev = useCallback(() => {
    if (!currentTrack) return;
    if (positionMs > 3_500) {
      engineRef.current?.seekTo(0);
      return;
    }
    const prevIdx = currentIndex > 0 ? currentIndex - 1 : queue.length - 1;
    const prevTrack = queue[prevIdx];
    if (prevTrack) {
      setCurrentIndex(prevIdx);
      engineRef.current?.loadTrack(prevTrack, true, 0);
      setIsPlaying(true);
    }
  }, [currentTrack, positionMs, currentIndex, queue]);

  const handleTogglePlayPause = useCallback(() => {
    if (!currentTrack) return;
    if (isPlaying) {
      engineRef.current?.pause();
      setIsPlaying(false);
    } else {
      engineRef.current?.play();
      setIsPlaying(true);
    }
  }, [currentTrack, isPlaying]);

  useEffect(() => {
    const onKeyDown = (e: KeyboardEvent) => {
      const tag = (e.target as HTMLElement | null)?.tagName;
      if (tag === 'INPUT' || tag === 'TEXTAREA' || tag === 'SELECT') return;
      if (e.code === 'Space') {
        e.preventDefault();
        handleTogglePlayPause();
      } else if (e.code === 'ArrowRight' && (e.metaKey || e.ctrlKey)) {
        e.preventDefault();
        handleNext();
      } else if (e.code === 'ArrowLeft' && (e.metaKey || e.ctrlKey)) {
        e.preventDefault();
        handlePrev();
      }
    };
    window.addEventListener('keydown', onKeyDown);
    return () => window.removeEventListener('keydown', onKeyDown);
  }, [handleTogglePlayPause, handleNext, handlePrev]);

  const handleSmartShuffle = useCallback(
    (pool?: Track[]) => {
      const source = pool && pool.length > 0 ? pool : tracks;
      const shuffled = smartShuffleTracks(source, cooldownIds);
      if (shuffled[0]) {
        setShuffle(true);
        loadAndPlay(shuffled[0], shuffled, 0);
        showToast(`Smart Shuffle · ${shuffled.length} tracks queued`);
      }
    },
    [tracks, cooldownIds, loadAndPlay, showToast]
  );

  const handleToggleLike = useCallback((trackId: string) => {
    setTracks((prev) => prev.map((t) => (t.id === trackId ? { ...t, liked: !t.liked } : t)));
    setQueue((prev) => prev.map((t) => (t.id === trackId ? { ...t, liked: !t.liked } : t)));
  }, []);

  const handlePlayNext = useCallback(
    (track: Track) => {
      setQueue((prev) => {
        const filtered = prev.filter((t) => t.id !== track.id);
        const insertAt = Math.min(filtered.length, currentIndex + 1);
        const copy = [...filtered];
        copy.splice(insertAt, 0, track);
        return copy;
      });
      showToast(`Queued “${track.title}” next`);
    },
    [currentIndex, showToast]
  );

  const handleImportLocalFiles = useCallback(
    async (files: FileList | null) => {
      if (!files || files.length === 0) return;
      const AUDIO_EXT_RE = /\.(flac|wav|aiff|alac|mp3|m4a|aac|ogg|opus|dsf|dff|wma|webm)$/i;
      const audioFiles = Array.from(files).filter(
        (file) => file.type.startsWith('audio/') || AUDIO_EXT_RE.test(file.name)
      );
      if (audioFiles.length === 0) {
        showToast('No supported audio files found in selection');
        return;
      }

      const total = audioFiles.length;
      setScanProgress({ scanned: 0, total });
      const added: Track[] = [];
      const baseStamp = Date.now();
      const CHUNK_SIZE = 150;

      for (let i = 0; i < total; i += CHUNK_SIZE) {
        const chunk = audioFiles.slice(i, i + CHUNK_SIZE);
        chunk.forEach((file, offset) => {
          const idx = i + offset;
          const ext = file.name.split('.').pop()?.toUpperCase() || 'AUDIO';
          const cleanTitle = file.name
            .replace(/\.[^.]+$/, '')
            .replace(/^\d{1,3}\s*[-._]\s*/, '');
          const relPath = (file as File & { webkitRelativePath?: string }).webkitRelativePath || '';
          const segments = relPath ? relPath.split('/').filter(Boolean) : [];
          const folderPath =
            segments.length > 1
              ? `/${segments.slice(0, -1).join('/')}`
              : '/Music/Imported';
          const inferredAlbum =
            segments.length >= 2 ? segments[segments.length - 2] : 'Imported Files';
          const inferredArtist =
            segments.length >= 3 ? segments[segments.length - 3] : 'Local Import';
          const url = URL.createObjectURL(file);
          const isLossless = ext === 'FLAC' || ext === 'WAV' || ext === 'ALAC' || ext === 'AIFF' || ext === 'DSF' || ext === 'DFF';
          const tier = classifyQuality(
            ext,
            isLossless ? 48_000 : undefined,
            isLossless ? 24 : undefined,
            isLossless ? undefined : 320
          );
          added.push({
            id: `local_${baseStamp}_${idx}`,
            title: cleanTitle || file.name,
            artist: inferredArtist,
            album: inferredAlbum,
            year: new Date().getFullYear(),
            genre: 'Local File',
            folderPath,
            durationMs: 210_000,
            codec: ext,
            sampleRateHz: isLossless ? 48_000 : undefined,
            bitDepth: isLossless ? 24 : undefined,
            bitrateKbps: isLossless ? undefined : 320,
            qualityTier: tier,
            liked: false,
            playCount: 0,
            addedAt: baseStamp + idx,
            waveformPeaks: generateWaveformPeaks(`${cleanTitle}_${idx}`),
            objectUrl: url,
          });
        });

        setScanProgress({ scanned: Math.min(total, i + chunk.length), total });
        // Yield to UI thread so large multi-thousand-song scans remain silky smooth with zero cap
        await new Promise((resolve) => window.setTimeout(resolve, 0));
      }

      setScanProgress(null);
      setTracks((prev) => [...added, ...prev]);
      if (added[0]) {
        loadAndPlay(added[0], [...added, ...tracks]);
        showToast(
          `Indexed ${added.length.toLocaleString()} local audio file${added.length > 1 ? 's' : ''} (full library)`
        );
      }
    },
    [loadAndPlay, tracks, showToast]
  );

  const openSettings = useCallback((category?: SettingsCategoryId) => {
    if (category) setSettingsCategory(category);
    setSettingsOpen(true);
  }, []);

  const handleChangeTheme = useCallback((id: LokalThemeId) => {
    setThemeId(id);
    const found = LOKAL_THEMES.find((t) => t.id === id);
    if (found) setAccentHex(found.defaultAccent);
  }, []);

  const handleStartTrackRadio = useCallback(
    (seed: Track) => {
      const sameGenreOrArtist = tracks.filter(
        (t) =>
          t.id !== seed.id &&
          (t.artist === seed.artist || t.genre === seed.genre)
      );
      const rest = tracks.filter(
        (t) => t.id !== seed.id && !sameGenreOrArtist.some((m) => m.id === t.id)
      );
      const radioQueue = [
        seed,
        ...smartShuffleTracks(sameGenreOrArtist, cooldownIds),
        ...smartShuffleTracks(rest, cooldownIds),
      ];
      setShuffle(true);
      loadAndPlay(seed, radioQueue, 0);
      showToast(`Started Radio from “${seed.title}”`);
    },
    [tracks, cooldownIds, loadAndPlay, showToast]
  );

  const handleNavigateToAlbum = useCallback((track: Track) => {
    setFullPlayerOpen(false);
    setSettingsOpen(false);
    setActiveTab('library');
    setLibrarySection('albums');
    setActiveAlbumKey(`${track.artist}:::${track.album}`);
  }, []);

  const handleNavigateToArtist = useCallback((artist: string) => {
    setFullPlayerOpen(false);
    setSettingsOpen(false);
    setActiveTab('library');
    setLibrarySection('artists');
    setActiveArtistName(artist);
  }, []);

  const handlePlayDiscoveryMix = useCallback(
    (mix: DiscoveryMixCard) => {
      const localMatches = mix.localTrackIndices
        .map((idx) => tracks[idx])
        .filter((t): t is Track => Boolean(t));

      const onlineMatches: Track[] = mix.catalogItemIds
        .map((id) => ONLINE_CATALOG.find((item) => item.id === id))
        .filter((item): item is OnlineCatalogItem => Boolean(item))
        .map((item) => ({
          id: `${mix.id}_${item.id}`,
          title: item.title,
          artist: item.artist,
          album: item.album,
          year: 2025,
          genre: mix.title,
          folderPath: `/Discovery/${mix.provider}`,
          durationMs: item.durationMs,
          codec: item.codec,
          sampleRateHz: item.sampleRateHz,
          bitDepth: item.bitDepth,
          bitrateKbps: item.bitrateKbps,
          qualityTier: classifyQuality(item.codec, item.sampleRateHz, item.bitDepth, item.bitrateKbps),
          artworkUri: item.artworkUri,
          liked: false,
          playCount: 1,
          addedAt: Date.now(),
          waveformPeaks: generateWaveformPeaks(item.id),
          isRemoteStream: true,
          sourceLabel: mix.badge,
          hasMusicVideo: item.hasMusicVideo,
          hasAtmos: item.hasAtmos,
          synth: item.synth,
        }));

      const combined = [...localMatches, ...onlineMatches];
      const finalQueue = combined.length > 0 ? combined : smartShuffleTracks(tracks, cooldownIds);
      if (finalQueue[0]) {
        loadAndPlay(finalQueue[0], finalQueue, 0);
        showToast(`Playing ${mix.title} · ${mix.badge}`);
      }
    },
    [tracks, cooldownIds, loadAndPlay, showToast]
  );

  const handleStreamOnlineItem = useCallback(
    (item: OnlineCatalogItem) => {
      const streamTrack: Track = {
        id: item.id,
        title: item.title,
        artist: item.artist,
        album: item.album,
        year: 2025,
        genre: item.source,
        folderPath: `/Online/${item.source}`,
        durationMs: item.durationMs,
        codec: item.codec,
        sampleRateHz: item.sampleRateHz,
        bitDepth: item.bitDepth,
        bitrateKbps: item.bitrateKbps,
        qualityTier: classifyQuality(item.codec, item.sampleRateHz, item.bitDepth, item.bitrateKbps),
        artworkUri: item.artworkUri,
        liked: false,
        playCount: 1,
        addedAt: Date.now(),
        waveformPeaks: generateWaveformPeaks(item.id),
        isRemoteStream: false,
        sourceLabel: item.source,
        synth: item.synth,
      };
      loadAndPlay(streamTrack, [streamTrack, ...queue]);
      showToast(`Streaming from ${item.source}`);
    },
    [loadAndPlay, queue, showToast]
  );

  const handleDownloadOnlineItem = useCallback(
    (item: OnlineCatalogItem) => {
      const jobId = `dl_${Date.now()}_${item.id}`;
      const format =
        item.sampleRateHz && item.bitDepth
          ? `${item.codec} ${(item.sampleRateHz / 1000).toFixed(1)}kHz/${item.bitDepth}-bit`
          : `${item.codec} ${item.bitrateKbps ?? 256} kbps`;

      setDownloadJobs((prev) => [
        {
          id: jobId,
          title: item.title,
          artist: item.artist,
          source: item.source,
          format,
          progress: 22,
          status: 'downloading',
        },
        ...prev,
      ]);
      showToast(`Downloading “${item.title}” from ${item.source}…`);

      window.setTimeout(() => {
        setDownloadJobs((prev) =>
          prev.map((j) => (j.id === jobId ? { ...j, progress: 68 } : j))
        );
      }, 650);

      window.setTimeout(() => {
        setDownloadJobs((prev) =>
          prev.map((j) => (j.id === jobId ? { ...j, progress: 100, status: 'completed' } : j))
        );
        setTracks((prev) => {
          if (prev.some((t) => t.id === item.id)) return prev;
          const savedTrack: Track = {
            id: item.id,
            title: item.title,
            artist: item.artist,
            album: item.album,
            year: 2025,
            genre: 'Downloaded',
            folderPath: `/Music/Downloads/${item.source}`,
            durationMs: item.durationMs,
            codec: item.codec,
            sampleRateHz: item.sampleRateHz,
            bitDepth: item.bitDepth,
            bitrateKbps: item.bitrateKbps,
            qualityTier: classifyQuality(item.codec, item.sampleRateHz, item.bitDepth, item.bitrateKbps),
            artworkUri: item.artworkUri,
            liked: false,
            playCount: 0,
            addedAt: Date.now(),
            waveformPeaks: generateWaveformPeaks(item.id),
            synth: item.synth,
          };
          return [savedTrack, ...prev];
        });
        showToast(`Saved “${item.title}” to Local Library`);
      }, 1500);
    },
    [showToast]
  );

  const handlePlayRadioStation = useCallback(
    (station: RadioStation) => {
      const radioTrack: Track = {
        id: station.id,
        title: station.name,
        artist: `${station.genre} · Live Radio`,
        album: station.country,
        year: new Date().getFullYear(),
        genre: station.genre,
        folderPath: '/Radio/Live',
        durationMs: 3_600_000,
        codec: station.codec,
        bitrateKbps: station.bitrateKbps,
        qualityTier: station.isLossless ? 'Lossless' : 'High',
        artworkUri: station.artworkUri,
        liked: station.favorite,
        playCount: 1,
        addedAt: Date.now(),
        waveformPeaks: generateWaveformPeaks(station.id),
        isRemoteStream: true,
        sourceLabel: 'Internet Radio',
        synth: station.synth,
      };
      loadAndPlay(radioTrack, [radioTrack, ...queue]);
      showToast(`Tuned to ${station.name}`);
    },
    [loadAndPlay, queue, showToast]
  );

  const handleConnectDesktop = useCallback(
    (device: DiscoveredDevice) => {
      const matched = tracks.find((t) => t.title === device.title) ?? tracks[0];
      setDesktopRemote({
        connected: true,
        deviceId: device.id,
        deviceName: device.name,
        baseUrl: device.baseUrl,
        playing: device.playing,
        trackId: matched?.id ?? null,
        title: device.title ?? matched?.title ?? 'Midnight Signal',
        artist: device.artist ?? matched?.artist ?? 'Kira Solis',
        album: matched?.album ?? 'Nocturne Telemetry',
        artworkUrl: matched?.artworkUri,
        positionMs: device.positionMs,
        durationMs: device.durationMs,
        volume: 0.78,
        shuffle: false,
        repeatMode: 'off',
        liked: Boolean(matched?.liked),
        speed: 1.0,
        eqEnabled: false,
      });
      showToast(`Paired with ${device.name} via Lokal Link v2`);
    },
    [tracks, showToast]
  );

  const desktopQueue = useMemo<DesktopQueueItem[]>(
    () =>
      tracks.slice(0, 6).map((t) => ({
        id: t.id,
        title: t.title,
        artist: t.artist,
        album: t.album,
        durationMs: t.durationMs,
        artworkUrl: t.artworkUri,
        isCurrent: desktopRemote?.trackId === t.id,
      })),
    [tracks, desktopRemote?.trackId]
  );

  const smartMixes = useMemo(() => buildSmartMixes(tracks), [tracks]);

  const handleOpenAlbumDetailFromHome = useCallback(
    (album: CoverFlowAlbum) => {
      setActiveTab('library');
      setLibrarySection('albums');
      setActiveAlbumKey(`${album.artist}:::${album.album}`);
      setSettingsOpen(false);
      if (album.tracks[0]) {
        loadAndPlay(album.tracks[0], album.tracks);
      }
    },
    [loadAndPlay]
  );

  const handleExportBackup = useCallback(() => {
    const payload = {
      exportedAt: new Date().toISOString(),
      version: '2.4.0-unified',
      themeId,
      accentHex,
      profileName,
      playbackSettings,
      lyricsSources,
      playlists,
      radioStations,
      addons,
      networkServers,
      accounts,
      followedArtists,
    };
    const blob = new Blob([JSON.stringify(payload, null, 2)], { type: 'application/json' });
    const url = URL.createObjectURL(blob);
    const a = document.createElement('a');
    a.href = url;
    a.download = `lokal-backup-${new Date().toISOString().slice(0, 10)}.json`;
    a.click();
    URL.revokeObjectURL(url);
    showToast('Exported Lokal JSON backup');
  }, [
    themeId,
    accentHex,
    profileName,
    playbackSettings,
    lyricsSources,
    playlists,
    radioStations,
    addons,
    networkServers,
    accounts,
    followedArtists,
    showToast,
  ]);

  const handleImportBackup = useCallback(
    (jsonText: string) => {
      try {
        const data = JSON.parse(jsonText);
        if (data.themeId) setThemeId(data.themeId);
        if (data.accentHex) setAccentHex(data.accentHex);
        if (data.profileName) setProfileName(data.profileName);
        if (data.playbackSettings) {
          setPlaybackSettings({ ...DEFAULT_PLAYBACK_SETTINGS, ...data.playbackSettings });
        }
        if (Array.isArray(data.playlists)) setPlaylists(data.playlists);
        if (Array.isArray(data.addons)) setAddons(data.addons);
        if (Array.isArray(data.networkServers)) setNetworkServers(data.networkServers);
        showToast('Restored Lokal backup successfully');
      } catch {
        showToast('Could not parse backup JSON file');
      }
    },
    [showToast]
  );

  const mainContent = settingsOpen ? (
    <SettingsScreen
      initialCategory={settingsCategory}
      themeId={themeId}
      accentHex={accentHex}
      playbackSettings={playbackSettings}
      lyricsSources={lyricsSources}
      addons={addons}
      networkServers={networkServers}
      accounts={accounts}
      tracks={tracks}
      currentTrack={currentTrack}
      cooldownCount={cooldownIds.length}
      onChangeTheme={handleChangeTheme}
      onChangeAccent={setAccentHex}
      onUpdatePlaybackSettings={(patch) =>
        setPlaybackSettings((prev) => ({ ...prev, ...patch }))
      }
      onUpdateLyricsSources={setLyricsSources}
      onUpdateAddons={setAddons}
      onUpdateNetworkServers={setNetworkServers}
      onUpdateAccounts={setAccounts}
      onResetShuffleCooldown={() => {
        setCooldownIds([]);
        showToast('Reset Smart Shuffle repeat-prevention memory');
      }}
      onExportBackup={handleExportBackup}
      onImportBackup={handleImportBackup}
      onClose={() => setSettingsOpen(false)}
    />
  ) : activeTab === 'home' ? (
    <HomeScreen
      homeMode={homeMode}
      onChangeHomeMode={setHomeMode}
      tracks={tracks}
      currentTrack={currentTrack}
      isPlaying={isPlaying}
      smartMixes={smartMixes}
      radioStations={radioStations}
      onlineCatalog={ONLINE_CATALOG}
      accounts={accounts}
      discoveryPrefs={playbackSettings.discoveryPrefs}
      onUpdateDiscoveryPrefs={(next) =>
        setPlaybackSettings((prev) => ({ ...prev, discoveryPrefs: next }))
      }
      followedArtists={followedArtists}
      flowConfig={flowConfig}
      cooldownIds={cooldownIds}
      onUpdateFlowConfig={setFlowConfig}
      onPlayTrack={loadAndPlay}
      onPlayNext={handlePlayNext}
      onToggleLike={handleToggleLike}
      onSmartShuffle={handleSmartShuffle}
      onOpenSettings={(cat) => openSettings(cat)}
      onOpenAlbumDetail={handleOpenAlbumDetailFromHome}
      onPlayDiscoveryMix={handlePlayDiscoveryMix}
      onSaveFlowPlaylist={(name, flowTracks) => {
        setPlaylists((prev) => [
          {
            id: `pl_flow_${Date.now()}`,
            name,
            description: 'Saved from Lokal Infinite Flow',
            trackIds: flowTracks.map((t) => t.id),
            createdAt: Date.now(),
          },
          ...prev,
        ]);
        showToast(`Saved “${name}” to Playlists`);
      }}
      onToggleFollowArtist={(artist) =>
        setFollowedArtists((prev) =>
          prev.includes(artist) ? prev.filter((a) => a !== artist) : [...prev, artist]
        )
      }
      onPlayRadioStation={handlePlayRadioStation}
      onStreamOnlineItem={handleStreamOnlineItem}
      onDownloadOnlineItem={handleDownloadOnlineItem}
      onOpenAddToPlaylist={(t) => setPlaylistPickerTrack(t)}
    />
  ) : activeTab === 'library' ? (
    <LibraryScreen
      section={librarySection}
      initialPlaylistId={activePlaylistId}
      initialAlbumKey={activeAlbumKey}
      initialArtistName={activeArtistName}
      scanProgress={scanProgress}
      onChangeSection={setLibrarySection}
      tracks={tracks}
      playlists={playlists}
      radioStations={radioStations}
      networkServers={networkServers}
      followedArtists={followedArtists}
      currentTrack={currentTrack}
      isPlaying={isPlaying}
      onPlayTrack={loadAndPlay}
      onPlayTrackVideo={(track, q) => {
        loadAndPlay(track, q);
        setFullPlayerOpenVideo(true);
        setFullPlayerOpen(true);
      }}
      onPlayNext={handlePlayNext}
      onToggleLike={handleToggleLike}
      onSmartShuffle={handleSmartShuffle}
      onImportFiles={() => fileInputRef.current?.click()}
      onImportFolder={() => folderInputRef.current?.click()}
      onOpenSettings={(cat) => openSettings(cat)}
      onCreatePlaylist={(name, description, trackIds) => {
        setPlaylists((prev) => [
          { id: `pl_${Date.now()}`, name, description, trackIds, createdAt: Date.now() },
          ...prev,
        ]);
        showToast(`Created playlist “${name}”`);
      }}
      onLinkPlaylist={(provider, url, name) => {
        setPlaylists((prev) => [
          {
            id: `pl_link_${Date.now()}`,
            name,
            description: `Auto-synced from ${provider}`,
            trackIds: tracks.slice(0, 5).map((t) => t.id),
            createdAt: Date.now(),
            linkedSource: {
              provider,
              url,
              lastSyncedAt: Date.now(),
              matchedCount: 5,
              totalCount: 5,
            },
          },
          ...prev,
        ]);
        showToast(`Linked & matched ${provider} playlist`);
      }}
      onResyncLinkedPlaylist={(id) => {
        setPlaylists((prev) =>
          prev.map((p) =>
            p.id === id && p.linkedSource
              ? { ...p, linkedSource: { ...p.linkedSource, lastSyncedAt: Date.now() } }
              : p
          )
        );
        showToast('Resynced linked playlist tracks');
      }}
      onPlayRadioStation={handlePlayRadioStation}
      onToggleFavoriteRadio={(id) =>
        setRadioStations((prev) =>
          prev.map((s) => (s.id === id ? { ...s, favorite: !s.favorite } : s))
        )
      }
      onAddRadioStation={(name, genre, codec) => {
        setRadioStations((prev) => [
          {
            id: `rad_${Date.now()}`,
            name,
            tagline: 'Custom added internet radio stream',
            genre,
            country: 'Custom Stream',
            codec,
            bitrateKbps: 1411,
            isLossless: true,
            favorite: true,
            artworkUri: tracks[0]?.artworkUri,
            synth: { rootHz: 110, chordIntervals: [0, 4, 7, 11], bpm: 84, warmth: 0.85, pulseStyle: 'pad' },
          },
          ...prev,
        ]);
        showToast(`Added radio station “${name}”`);
      }}
      onToggleFollowArtist={(artist) =>
        setFollowedArtists((prev) =>
          prev.includes(artist) ? prev.filter((a) => a !== artist) : [...prev, artist]
        )
      }
      onOpenClassipod={() => setClassipodOpen(true)}
      onOpenAddToPlaylist={(t) => setPlaylistPickerTrack(t)}
      onSyncNetworkServer={(srvId) => {
        const srv = networkServers.find((s) => s.id === srvId);
        showToast(`Synced ${srv?.name ?? 'Network server'} catalog`);
      }}
    />
  ) : activeTab === 'search' ? (
    <SearchScreen
      tracks={tracks}
      currentTrack={currentTrack}
      isPlaying={isPlaying}
      onlineCatalog={ONLINE_CATALOG}
      downloadJobs={downloadJobs}
      onPlayTrack={loadAndPlay}
      onPlayTrackAtTime={(track, ms) => {
        loadAndPlay(track, tracks, ms);
        setFullPlayerOpenVideo(false);
        setFullPlayerOpen(true);
      }}
      onPlayNext={handlePlayNext}
      onToggleLike={handleToggleLike}
      onStreamOnlineItem={handleStreamOnlineItem}
      onDownloadOnlineItem={handleDownloadOnlineItem}
      onImportUrlLink={(url) => {
        const provider = url.includes('spotify')
          ? 'Spotify'
          : url.includes('apple')
          ? 'Apple Music'
          : url.includes('tidal')
          ? 'Tidal'
          : url.includes('qobuz')
          ? 'Qobuz'
          : 'YouTube Music';
        setPlaylists((prev) => [
          {
            id: `pl_url_${Date.now()}`,
            name: `${provider} Imported Link`,
            description: url,
            trackIds: tracks.slice(0, 4).map((t) => t.id),
            createdAt: Date.now(),
            linkedSource: {
              provider,
              url,
              lastSyncedAt: Date.now(),
              matchedCount: 4,
              totalCount: 4,
            },
          },
          ...prev,
        ]);
        showToast(`Imported ${provider} URL into Linked Playlists`);
      }}
      onOpenAddToPlaylist={(t) => setPlaylistPickerTrack(t)}
    />
  ) : (
    <YouRecapScreen
      profileName={profileName}
      onChangeProfileName={setProfileName}
      tracks={tracks}
      playEvents={playEvents}
      streaksEnabled={playbackSettings.streaksEnabled}
      discoveredDevices={discoveredDevices}
      desktopRemote={desktopRemote}
      desktopQueue={desktopQueue}
      onConnectDesktop={handleConnectDesktop}
      onDisconnectDesktop={() => {
        setDesktopRemote(null);
        showToast('Disconnected Lokal Link desktop host');
      }}
      onDesktopCommand={(cmd, val) => {
        setDesktopRemote((prev) => {
          if (!prev) return null;
          if (cmd === 'toggle') return { ...prev, playing: !prev.playing };
          if (cmd === 'volume' && typeof val === 'number') return { ...prev, volume: val };
          const curIdx = tracks.findIndex((t) => t.id === prev.trackId);
          const nextTrack =
            cmd === 'next'
              ? tracks[(curIdx + 1 + tracks.length) % tracks.length]
              : tracks[(curIdx - 1 + tracks.length) % tracks.length];
          return {
            ...prev,
            trackId: nextTrack.id,
            title: nextTrack.title,
            artist: nextTrack.artist,
            album: nextTrack.album,
            artworkUrl: nextTrack.artworkUri,
            positionMs: 0,
            durationMs: nextTrack.durationMs,
            playing: true,
          };
        });
      }}
      onPullFromDesktop={() => {
        if (!desktopRemote) return;
        const found = tracks.find((t) => t.id === desktopRemote.trackId) ?? tracks[0];
        if (found) {
          loadAndPlay(found, tracks, desktopRemote.positionMs);
          setDesktopRemote((prev) => (prev ? { ...prev, playing: false } : null));
          showToast(`Pulled “${found.title}” from ${desktopRemote.deviceName}`);
        }
      }}
      onPushToDesktop={() => {
        if (!desktopRemote || !currentTrack) return;
        engineRef.current?.pause();
        setIsPlaying(false);
        setDesktopRemote((prev) =>
          prev
            ? {
                ...prev,
                trackId: currentTrack.id,
                title: currentTrack.title,
                artist: currentTrack.artist,
                album: currentTrack.album,
                artworkUrl: currentTrack.artworkUri,
                positionMs,
                durationMs: currentTrack.durationMs,
                playing: true,
              }
            : null
        );
        showToast(`Handed off “${currentTrack.title}” to ${desktopRemote.deviceName}`);
      }}
      onPlayTrack={(t) => loadAndPlay(t, tracks)}
      onOpenSettings={(cat) => openSettings(cat)}
    />
  );

  // Unused reference guard for bundled mixes
  void DISCOVERY_MIX_CARDS;

  return (
    <div
      className="h-dvh w-full overflow-hidden flex flex-col"
      style={{ backgroundColor: 'var(--bg)', color: 'var(--text)' }}
    >
      <input
        ref={fileInputRef}
        type="file"
        accept="audio/*,.flac,.wav,.mp3,.m4a,.ogg,.opus,.aac,.dsf,.dff"
        multiple
        className="hidden"
        onChange={(e) => {
          void handleImportLocalFiles(e.target.files);
          e.target.value = '';
        }}
      />
      <input
        ref={folderInputRef}
        type="file"
        multiple
        className="hidden"
        {...({ webkitdirectory: '', directory: '' } as React.InputHTMLAttributes<HTMLInputElement>)}
        onChange={(e) => {
          void handleImportLocalFiles(e.target.files);
          e.target.value = '';
        }}
      />

      {resolvedShell === 'desktop' ? (
        /* ===================== DESKTOP WORKSPACE (`lokal-music/desktop`) ===================== */
        <div className="flex-1 min-h-0 flex flex-col">
          <div className="flex-1 min-h-0 flex overflow-hidden">
            <DesktopSidebar
              activeTab={activeTab}
              homeMode={homeMode}
              librarySection={librarySection}
              settingsOpen={settingsOpen}
              playlists={playlists}
              activePlaylistId={activePlaylistId}
              desktopConnectedName={desktopRemote?.connected ? desktopRemote.deviceName : null}
              onSelectHomeMode={(mode) => {
                setSettingsOpen(false);
                setActiveTab('home');
                setHomeMode(mode);
              }}
              onSelectLibrarySection={(sec) => {
                setSettingsOpen(false);
                setActiveTab('library');
                setLibrarySection(sec);
              }}
              onSelectPlaylist={(plId) => {
                setSettingsOpen(false);
                setActiveTab('library');
                setLibrarySection('playlists');
                setActivePlaylistId(plId);
              }}
              onSelectTab={(tab) => {
                setSettingsOpen(false);
                setActiveTab(tab);
              }}
              onOpenSettings={() => setSettingsOpen(true)}
              onOpenClassipod={() => setClassipodOpen(true)}
            />

            <main className="flex-1 min-w-0 h-full overflow-y-auto px-7 xl:px-10 pt-5 pb-6">
              <div className="max-w-[1220px] mx-auto">{mainContent}</div>
            </main>

            {rightPanelOpen && (
              <DesktopRightPanel
                track={currentTrack}
                queue={queue}
                currentIndex={currentIndex}
                positionMs={positionMs}
                eqEnabled={eqEnabled}
                playbackSpeed={playbackSpeed}
                playbackSettings={playbackSettings}
                onSeek={(ms) => engineRef.current?.seekTo(ms)}
                onSelectQueueIndex={(idx) => {
                  const chosen = queue[idx];
                  if (chosen) {
                    setCurrentIndex(idx);
                    engineRef.current?.loadTrack(chosen, true, 0);
                    setIsPlaying(true);
                  }
                }}
                onOpenFullPlayer={() => {
                  setFullPlayerOpenVideo(false);
                  setFullPlayerOpen(true);
                }}
                onClose={() => setRightPanelOpen(false)}
              />
            )}
          </div>

          <DesktopPlayerBar
            currentTrack={currentTrack}
            isPlaying={isPlaying}
            positionMs={positionMs}
            shuffle={shuffle}
            repeatMode={repeatMode}
            volume={volume}
            seekbarStyle={playbackSettings.seekbarStyle}
            rightPanelOpen={rightPanelOpen}
            onTogglePlayPause={handleTogglePlayPause}
            onNext={handleNext}
            onPrev={handlePrev}
            onSeek={(ms) => engineRef.current?.seekTo(ms)}
            onToggleShuffle={() => {
              if (!shuffle) handleSmartShuffle();
              else setShuffle(false);
            }}
            onCycleRepeat={() =>
              setRepeatMode((prev) => (prev === 'off' ? 'all' : prev === 'all' ? 'one' : 'off'))
            }
            onToggleLike={handleToggleLike}
            onChangeVolume={setVolume}
            onToggleRightPanel={() => setRightPanelOpen((v) => !v)}
            onOpenFullPlayer={() => {
              setFullPlayerOpenVideo(false);
              setFullPlayerOpen(true);
            }}
          />
        </div>
      ) : resolvedShell === 'tablet' ? (
        /* ===================== DEDICATED TABLET MODE (Compact Nav Rail + Split Canvas + Floating Tablet Player) ===================== */
        <div className="flex-1 min-h-0 flex overflow-hidden relative">
          <TabletNavRail
            activeTab={activeTab}
            settingsOpen={settingsOpen}
            onSelectTab={(tab) => {
              setSettingsOpen(false);
              setActiveTab(tab);
            }}
            onSmartShuffle={() => handleSmartShuffle()}
            onOpenClassipod={() => setClassipodOpen(true)}
            onOpenSettings={() => openSettings()}
          />

          <main className="flex-1 min-w-0 h-full overflow-y-auto px-6 pt-5 pb-24">
            <div className="max-w-[1080px] mx-auto">{mainContent}</div>
          </main>

          <TabletFloatingPlayerBar
            currentTrack={currentTrack}
            isPlaying={isPlaying}
            positionMs={positionMs}
            onTogglePlayPause={handleTogglePlayPause}
            onPrev={handlePrev}
            onNext={handleNext}
            onToggleLike={handleToggleLike}
            onOpenFullPlayer={() => {
              setFullPlayerOpenVideo(false);
              setFullPlayerOpen(true);
            }}
          />
        </div>
      ) : (
        /* ===================== MOBILE APPLE MUSIC iOS 26 GLASS SHELL ===================== */
        <div className="flex-1 min-h-0 flex flex-col relative">
          <main className="flex-1 overflow-y-auto px-4 sm:px-6 pt-5 pb-[154px]">
            <div className="max-w-[740px] mx-auto">{mainContent}</div>
          </main>

          <MobileGlassDock
            activeTab={activeTab}
            currentTrack={currentTrack}
            isPlaying={isPlaying}
            positionMs={positionMs}
            onSelectTab={(tab) => {
              setSettingsOpen(false);
              setActiveTab(tab);
            }}
            onTogglePlayPause={handleTogglePlayPause}
            onNext={handleNext}
            onOpenFullPlayer={() => {
              setFullPlayerOpenVideo(false);
              setFullPlayerOpen(true);
            }}
          />
        </div>
      )}

      {/* ===================== SCULPTURAL FULL-SCREEN PLAYER (Tablet/Desktop Split-Stage + Pill Strip Footer + Space Mode) ===================== */}
      {fullPlayerOpen && currentTrack && (
        <FullPlayerModal
          track={currentTrack}
          initialOpenVideo={fullPlayerOpenVideo}
          isTabletOrDesktop={resolvedShell !== 'mobile'}
          themeId={themeId}
          accentHex={accentHex}
          queue={queue}
          currentIndex={currentIndex}
          isPlaying={isPlaying}
          positionMs={positionMs}
          shuffle={shuffle}
          repeatMode={repeatMode}
          volume={volume}
          playbackSpeed={playbackSpeed}
          eqEnabled={eqEnabled}
          eqPresetId={eqPresetId}
          eqGains={eqGains}
          sleepTimerMin={sleepTimerMin}
          playbackSettings={playbackSettings}
          lyricsSources={lyricsSources}
          desktopConnectedName={desktopRemote?.connected ? desktopRemote.deviceName : null}
          onClose={() => setFullPlayerOpen(false)}
          onTogglePlayPause={handleTogglePlayPause}
          onNext={handleNext}
          onPrev={handlePrev}
          onSeek={(ms) => engineRef.current?.seekTo(ms)}
          onToggleShuffle={() => {
            if (!shuffle) handleSmartShuffle();
            else setShuffle(false);
          }}
          onCycleRepeat={() =>
            setRepeatMode((prev) => (prev === 'off' ? 'all' : prev === 'all' ? 'one' : 'off'))
          }
          onToggleLike={handleToggleLike}
          onChangeVolume={setVolume}
          onChangeSpeed={setPlaybackSpeed}
          onToggleEq={setEqEnabled}
          onSelectEqPreset={(id, gains) => {
            setEqPresetId(id);
            setEqGains([...gains]);
          }}
          onChangeEqBand={(idx, gain) => {
            setEqPresetId('custom');
            setEqGains((prev) => prev.map((g, i) => (i === idx ? gain : g)));
          }}
          onSetSleepTimer={setSleepTimerMin}
          onSelectQueueIndex={(idx) => {
            const chosen = queue[idx];
            if (chosen) {
              setCurrentIndex(idx);
              engineRef.current?.loadTrack(chosen, true, 0);
              setIsPlaying(true);
            }
          }}
          onUpdatePlaybackSettings={(patch) =>
            setPlaybackSettings((prev) => ({ ...prev, ...patch }))
          }
          onChangeTheme={handleChangeTheme}
          onChangeAccent={setAccentHex}
          onStartTrackRadio={handleStartTrackRadio}
          onAddToPlaylist={(t) => setPlaylistPickerTrack(t)}
          onPlayNextTrack={handlePlayNext}
          onNavigateToAlbum={handleNavigateToAlbum}
          onNavigateToArtist={handleNavigateToArtist}
          onHandoffToDesktop={() => {
            if (!desktopRemote) {
              handleConnectDesktop(discoveredDevices[0]);
            }
            setFullPlayerOpen(false);
            setActiveTab('you');
            setSettingsOpen(false);
            showToast('Opened Lokal Link v2 for desktop handoff');
          }}
          onImportLyricsFile={(trackId, text, fileName) => {
            const parsed = parseLrcText(text, fileName);
            setTracks((prev) => prev.map((t) => (t.id === trackId ? { ...t, lyrics: parsed } : t)));
            setQueue((prev) => prev.map((t) => (t.id === trackId ? { ...t, lyrics: parsed } : t)));
            showToast(`Loaded lyrics from ${fileName}`);
          }}
        />
      )}

      {/* ===================== CLASSIPOD CLICK-WHEEL MODAL ===================== */}
      {classipodOpen && (
        <ClassipodModal
          tracks={tracks}
          playlists={playlists}
          currentTrack={currentTrack}
          isPlaying={isPlaying}
          positionMs={positionMs}
          onPlayTrack={loadAndPlay}
          onTogglePlayPause={handleTogglePlayPause}
          onNext={handleNext}
          onPrev={handlePrev}
          onSmartShuffle={() => handleSmartShuffle()}
          onClose={() => setClassipodOpen(false)}
        />
      )}

      {/* ===================== ADD TO PLAYLIST SHEET ===================== */}
      {playlistPickerTrack && (
        <div
          className="fixed inset-0 z-50 flex items-center justify-center p-4"
          style={{ backgroundColor: 'rgba(0,0,0,0.68)', backdropFilter: 'blur(10px)' }}
          onClick={() => setPlaylistPickerTrack(null)}
        >
          <div
            className="w-full max-w-sm rounded-2xl p-5 space-y-3 lokal-sheet-enter"
            style={{ backgroundColor: 'var(--surface)', border: '1px solid var(--border2)' }}
            onClick={(e) => e.stopPropagation()}
          >
            <div className="flex items-center justify-between">
              <div className="min-w-0">
                <h3 className="font-display text-[18px]" style={{ color: 'var(--text)' }}>
                  Add to Playlist
                </h3>
                <p className="text-[12px] truncate" style={{ color: 'var(--muted)' }}>
                  {playlistPickerTrack.title}
                </p>
              </div>
              <button
                type="button"
                onClick={() => setPlaylistPickerTrack(null)}
                className="w-8 h-8 rounded-full flex items-center justify-center cursor-pointer"
                style={{ color: 'var(--muted)' }}
              >
                <X size={16} />
              </button>
            </div>
            <div className="divide-y max-h-64 overflow-y-auto" style={{ borderColor: 'var(--border)' }}>
              {playlists.map((pl) => {
                const exists = pl.trackIds.includes(playlistPickerTrack.id);
                return (
                  <button
                    key={pl.id}
                    type="button"
                    onClick={() => {
                      setPlaylists((prev) =>
                        prev.map((p) =>
                          p.id === pl.id
                            ? {
                                ...p,
                                trackIds: exists
                                  ? p.trackIds.filter((id) => id !== playlistPickerTrack.id)
                                  : [...p.trackIds, playlistPickerTrack.id],
                              }
                            : p
                        )
                      );
                      showToast(exists ? `Removed from “${pl.name}”` : `Added to “${pl.name}”`);
                      setPlaylistPickerTrack(null);
                    }}
                    className="w-full py-3 flex items-center justify-between text-left cursor-pointer"
                    style={{ borderColor: 'var(--border)' }}
                  >
                    <span className="text-[13.5px] font-medium truncate" style={{ color: 'var(--text)' }}>
                      {pl.name}
                    </span>
                    {exists ? (
                      <Check size={15} style={{ color: 'var(--accent)' }} />
                    ) : (
                      <Plus size={15} style={{ color: 'var(--muted)' }} />
                    )}
                  </button>
                );
              })}
            </div>
          </div>
        </div>
      )}

      {/* Subtle Apple-style floating confirmation toast */}
      {toast && (
        <div className="fixed top-4 left-1/2 -translate-x-1/2 z-[60] pointer-events-none">
          <div
            className="px-4 py-2 rounded-full text-[12.5px] font-medium lokal-glass-strong lokal-view-enter"
            style={{ color: 'var(--text)' }}
          >
            {toast}
          </div>
        </div>
      )}
    </div>
  );
}

export default App;
