import React, { useEffect, useMemo, useRef, useState } from 'react';
import {
  Activity,
  AudioLines,
  Cast,
  Check,
  ChevronDown,
  Clock,
  Disc3,
  Expand,
  Film,
  Gauge,
  Headphones,
  Heart,
  Info,
  Languages,
  ListMusic,
  ListPlus,
  Maximize2,
  Minimize2,
  MonitorSpeaker,
  MoreHorizontal,
  Palette,
  Pause,
  Play,
  Quote,
  Radio,
  Repeat,
  Repeat1,
  Share2,
  ShieldAlert,
  Shuffle,
  SkipBack,
  SkipForward,
  Sliders,
  Sparkles,
  Upload,
  User,
  Volume2,
  VolumeX,
  X,
} from 'lucide-react';
import {
  AUTO_EQ_PROFILES,
  AtmosSpatialMode,
  EQ_BANDS,
  EQ_PRESETS,
  LOKAL_ACCENT_PRESETS,
  LOKAL_THEMES,
  LokalThemeId,
  LyricsSourceConfig,
  PlaybackSettings,
  PlayerArtworkStyle,
  RenderingBudget,
  RepeatMode,
  Track,
} from '../types/lokal';
import { evaluateSignalPath, formatTimeMs, formatTrackSpec } from '../core/lokalCore';
import { AmbientMeshBackdrop, Artwork } from './Artwork';

type RightStageMode =
  | 'lyrics'
  | 'queue'
  | 'dsp'
  | 'atmos'
  | 'signal'
  | 'output'
  | 'sleep'
  | 'share'
  | 'info';

interface FullPlayerModalProps {
  track: Track;
  initialOpenVideo?: boolean;
  isTabletOrDesktop: boolean;
  themeId: LokalThemeId;
  accentHex: string;
  queue: Track[];
  currentIndex: number;
  isPlaying: boolean;
  positionMs: number;
  shuffle: boolean;
  repeatMode: RepeatMode;
  volume: number;
  playbackSpeed: number;
  eqEnabled: boolean;
  eqPresetId: string;
  eqGains: number[];
  sleepTimerMin: number | null;
  playbackSettings: PlaybackSettings;
  lyricsSources: LyricsSourceConfig[];
  desktopConnectedName?: string | null;
  onClose: () => void;
  onTogglePlayPause: () => void;
  onNext: () => void;
  onPrev: () => void;
  onSeek: (ms: number) => void;
  onToggleShuffle: () => void;
  onCycleRepeat: () => void;
  onToggleLike: (trackId: string) => void;
  onChangeVolume: (v: number) => void;
  onChangeSpeed: (speed: number) => void;
  onToggleEq: (enabled: boolean) => void;
  onSelectEqPreset: (presetId: string, gains: number[]) => void;
  onChangeEqBand: (idx: number, gain: number) => void;
  onSetSleepTimer: (mins: number | null) => void;
  onSelectQueueIndex: (idx: number) => void;
  onUpdatePlaybackSettings: (patch: Partial<PlaybackSettings>) => void;
  onChangeTheme: (id: LokalThemeId) => void;
  onChangeAccent: (hex: string) => void;
  onHandoffToDesktop?: () => void;
  onImportLyricsFile: (trackId: string, text: string, fileName: string) => void;
  onStartTrackRadio: (track: Track) => void;
  onAddToPlaylist: (track: Track) => void;
  onPlayNextTrack: (track: Track) => void;
  onNavigateToAlbum: (track: Track) => void;
  onNavigateToArtist: (artist: string) => void;
}

const ATMOS_MODES: { id: AtmosSpatialMode; label: string; detail: string }[] = [
  { id: 'off', label: 'Off (Stereo Direct)', detail: 'Clean stereo playback without spatial virtualization' },
  { id: 'dolby_atmos', label: 'Dolby Atmos Spatial', detail: '7.1.4 binaural object virtualization & elevated air' },
  { id: 'binaural_studio', label: 'Studio Binaural', detail: 'Near-field monitor crossfeed for natural headphone staging' },
  { id: 'concert_hall', label: 'Concert Hall', detail: 'Wide acoustic chamber reflections with subtle depth' },
];

export const FullPlayerModal: React.FC<FullPlayerModalProps> = ({
  track,
  initialOpenVideo = false,
  isTabletOrDesktop,
  themeId,
  accentHex,
  queue,
  currentIndex,
  isPlaying,
  positionMs,
  shuffle,
  repeatMode,
  volume,
  playbackSpeed,
  eqEnabled,
  eqPresetId,
  eqGains,
  sleepTimerMin,
  playbackSettings,
  lyricsSources,
  desktopConnectedName,
  onClose,
  onTogglePlayPause,
  onNext,
  onPrev,
  onSeek,
  onToggleShuffle,
  onCycleRepeat,
  onToggleLike,
  onChangeVolume,
  onChangeSpeed,
  onToggleEq,
  onSelectEqPreset,
  onChangeEqBand,
  onSetSleepTimer,
  onSelectQueueIndex,
  onUpdatePlaybackSettings,
  onChangeTheme,
  onChangeAccent,
  onHandoffToDesktop,
  onImportLyricsFile,
  onStartTrackRadio,
  onAddToPlaylist,
  onPlayNextTrack,
  onNavigateToAlbum,
  onNavigateToArtist,
}) => {
  const [rightMode, setRightMode] = useState<RightStageMode>('lyrics');
  const [mobileOverlayOpen, setMobileOverlayOpen] = useState(false);
  const [videoStageOpen, setVideoStageOpen] = useState(
    Boolean(initialOpenVideo && playbackSettings.musicVideosEnabled && track.hasMusicVideo)
  );
  const [spaceModeOpen, setSpaceModeOpen] = useState(false);
  const [spaceControlsVisible, setSpaceControlsVisible] = useState(true);
  const [clearViewHidden, setClearViewHidden] = useState(false);
  const [moreMenuOpen, setMoreMenuOpen] = useState(false);
  const [appearanceSheetOpen, setAppearanceSheetOpen] = useState(false);
  const [activeLyricsProvider, setActiveLyricsProvider] = useState<string>(
    track.lyrics?.provider ?? lyricsSources[0]?.name ?? 'BiniLyrics'
  );
  const [hoverSeekRatio, setHoverSeekRatio] = useState<number | null>(null);
  const [shareQuoteIdx, setShareQuoteIdx] = useState(0);
  const [copiedShare, setCopiedShare] = useState(false);
  const [lastNonZeroVol, setLastNonZeroVol] = useState(0.85);
  const [videoFillMode, setVideoFillMode] = useState<'fit' | 'fill'>('fill');

  const activeLyricRef = useRef<HTMLButtonElement | null>(null);
  const lyricsFileRef = useRef<HTMLInputElement | null>(null);

  const hasSyncedLyrics = Boolean(track.lyrics?.synced && track.lyrics.lines.length > 0);
  const canShowVideo = Boolean(playbackSettings.musicVideosEnabled && track.hasMusicVideo);
  const motionDisabledForTrack =
    playbackSettings.renderingBudget === 'ultra' ||
    playbackSettings.perSongDisabledMotionIds.includes(track.id);
  const effectiveArtworkStyle: PlayerArtworkStyle =
    motionDisabledForTrack && playbackSettings.playerArtworkStyle === 'canvas'
      ? 'cover'
      : playbackSettings.playerArtworkStyle;
  const isFullscreenCover = playbackSettings.fullscreenCoverMode && !videoStageOpen && !spaceModeOpen;

  useEffect(() => {
    setActiveLyricsProvider(track.lyrics?.provider ?? lyricsSources[0]?.name ?? 'BiniLyrics');
    setShareQuoteIdx(0);
    setClearViewHidden(false);
    if (!track.hasMusicVideo || !playbackSettings.musicVideosEnabled) {
      setVideoStageOpen(false);
    }
    if (!track.lyrics?.synced) {
      setSpaceModeOpen(false);
    }
  }, [track.id, track.lyrics?.provider, track.lyrics?.synced, track.hasMusicVideo, playbackSettings.musicVideosEnabled, lyricsSources]);

  const activeLineIndex = useMemo(() => {
    if (!track.lyrics?.lines.length) return -1;
    let idx = -1;
    for (let i = 0; i < track.lyrics.lines.length; i++) {
      if (positionMs >= track.lyrics.lines[i].startMs) idx = i;
      else break;
    }
    return idx;
  }, [track.lyrics, positionMs]);

  useEffect(() => {
    if (rightMode === 'lyrics' && (isTabletOrDesktop || mobileOverlayOpen) && activeLyricRef.current) {
      activeLyricRef.current.scrollIntoView({ behavior: 'smooth', block: 'center' });
    }
  }, [activeLineIndex, rightMode, isTabletOrDesktop, mobileOverlayOpen]);

  const signalPath = useMemo(
    () =>
      evaluateSignalPath({
        track,
        eqEnabled,
        replayGainEnabled: playbackSettings.replayGain,
        crossfadeSec: playbackSettings.crossfadeSec,
        playbackSpeed,
        atmosMode: playbackSettings.atmosMode,
        outputRoute: desktopConnectedName
          ? `Lokal Link (${desktopConnectedName})`
          : 'System Audio Output',
      }),
    [
      track,
      eqEnabled,
      playbackSettings.replayGain,
      playbackSettings.crossfadeSec,
      playbackSettings.atmosMode,
      playbackSpeed,
      desktopConnectedName,
    ]
  );

  const progressRatio = track.durationMs > 0 ? Math.min(1, positionMs / track.durationMs) : 0;

  const handleWaveformClick = (e: React.MouseEvent<HTMLDivElement>) => {
    const rect = e.currentTarget.getBoundingClientRect();
    const ratio = Math.max(0, Math.min(1, (e.clientX - rect.left) / rect.width));
    onSeek(Math.round(ratio * track.durationMs));
  };

  const openPanel = (mode: RightStageMode) => {
    setVideoStageOpen(false);
    setSpaceModeOpen(false);
    if (!isTabletOrDesktop && mobileOverlayOpen && rightMode === mode) {
      setMobileOverlayOpen(false);
    } else {
      setRightMode(mode);
      if (!isTabletOrDesktop) setMobileOverlayOpen(true);
    }
  };

  const toggleFullscreenCover = () => {
    setClearViewHidden(false);
    onUpdatePlaybackSettings({ fullscreenCoverMode: !playbackSettings.fullscreenCoverMode });
  };

  const togglePerSongMotion = () => {
    const list = playbackSettings.perSongDisabledMotionIds;
    const next = list.includes(track.id)
      ? list.filter((id) => id !== track.id)
      : [...list, track.id];
    onUpdatePlaybackSettings({ perSongDisabledMotionIds: next });
  };

  // ===================== SPACE MODE (Prism-inspired Immersive Cinema-Subtitle Lyrics) =====================
  if (spaceModeOpen && hasSyncedLyrics && track.lyrics) {
    const activeLine = activeLineIndex >= 0 ? track.lyrics.lines[activeLineIndex] : track.lyrics.lines[0];
    const nextLine =
      activeLineIndex >= 0 && activeLineIndex + 1 < track.lyrics.lines.length
        ? track.lyrics.lines[activeLineIndex + 1]
        : null;

    return (
      <div
        className="fixed inset-0 z-50 flex flex-col text-white overflow-hidden select-none lokal-sheet-enter"
        role="dialog"
        aria-modal="true"
        aria-label="Space Immersive Lyrics"
        onClick={() => setSpaceControlsVisible((v) => !v)}
      >
        <AmbientMeshBackdrop
          artworkUri={track.artworkUri}
          seed={track.album}
          blurIntensity={Math.max(85, playbackSettings.backgroundBlurIntensity)}
          renderingBudget={playbackSettings.renderingBudget}
          animate={isPlaying}
        />
        <div className="absolute inset-0 lokal-studio-grain" aria-hidden="true" />

        {/* Short-lived Space header */}
        <header
          className={`relative z-20 h-16 px-5 sm:px-8 flex items-center justify-between transition-opacity duration-300 ${
            spaceControlsVisible ? 'opacity-100' : 'opacity-0 pointer-events-none'
          }`}
          onClick={(e) => e.stopPropagation()}
        >
          <button
            type="button"
            onClick={() => setSpaceModeOpen(false)}
            className="h-9 px-3.5 rounded-full bg-white/12 border border-white/18 hover:bg-white/20 text-[12.5px] font-medium flex items-center gap-1.5 cursor-pointer lokal-pill-chip"
          >
            <Minimize2 size={14} /> Exit Space
          </button>

          <div className="text-center hidden sm:block">
            <p className="text-[11px] uppercase tracking-[0.16em] text-white/55">SPACE MODE</p>
            <p className="text-[13px] font-medium text-white/90 truncate max-w-[300px]">
              {track.title} · {track.artist}
            </p>
          </div>

          <div className="flex items-center gap-2">
            <button
              type="button"
              onClick={() =>
                onUpdatePlaybackSettings({
                  showTranslation: !playbackSettings.showTranslation,
                  showRomanization: false,
                })
              }
              className="h-9 px-3 rounded-full text-[12px] font-medium border flex items-center gap-1.5 cursor-pointer lokal-pill-chip"
              style={
                playbackSettings.showTranslation
                  ? { backgroundColor: 'var(--accent)', color: 'var(--on-accent)', borderColor: 'transparent' }
                  : { backgroundColor: 'rgba(255,255,255,0.1)', color: '#FFFFFF', borderColor: 'rgba(255,255,255,0.16)' }
              }
            >
              <Languages size={13} /> Translate
            </button>
            <button
              type="button"
              onClick={() =>
                onUpdatePlaybackSettings({
                  showRomanization: !playbackSettings.showRomanization,
                  showTranslation: false,
                })
              }
              className="h-9 px-3 rounded-full text-[12px] font-medium border cursor-pointer lokal-pill-chip"
              style={
                playbackSettings.showRomanization
                  ? { backgroundColor: 'var(--accent)', color: 'var(--on-accent)', borderColor: 'transparent' }
                  : { backgroundColor: 'rgba(255,255,255,0.1)', color: '#FFFFFF', borderColor: 'rgba(255,255,255,0.16)' }
              }
            >
              Romaji
            </button>
          </div>
        </header>

        {/* Centered floating cover + Cinema Subtitles */}
        <div className="relative z-10 flex-1 flex flex-col items-center justify-center px-6 sm:px-14 gap-8 max-w-4xl mx-auto w-full text-center">
          <div
            className="w-44 h-44 sm:w-60 sm:h-60 rounded-[20px] overflow-hidden shadow-2xl transition-transform duration-700"
            style={{
              transform: isPlaying ? 'scale(1)' : 'scale(0.92)',
              boxShadow: '0 32px 80px rgba(0,0,0,0.58), 0 0 0 1px rgba(255,255,255,0.16)',
            }}
          >
            <Artwork src={track.artworkUri} alt={track.title} className="w-full h-full rounded-[20px]" iconSize={44} />
          </div>

          <div className="space-y-4 min-h-[160px] flex flex-col items-center justify-center">
            {activeLine && (
              <div className="space-y-2.5">
                <p className="font-display text-[30px] sm:text-[44px] leading-[1.18] tracking-tight flex flex-wrap justify-center gap-x-[0.26em]">
                  {activeLine.words && playbackSettings.prioritizeSyllableLyrics ? (
                    activeLine.words.map((w, wi) => {
                      const sung = positionMs >= w.startMs;
                      return (
                        <span
                          key={`${w.startMs}_${wi}`}
                          className="transition-all duration-150"
                          style={{
                            color: sung ? '#FFFFFF' : 'rgba(255,255,255,0.34)',
                            textShadow: sung ? '0 0 32px rgba(255,255,255,0.45)' : 'none',
                            transform: sung ? 'translateY(-1px)' : 'translateY(0)',
                          }}
                        >
                          {w.text}
                        </span>
                      );
                    })
                  ) : (
                    <span className="text-white drop-shadow-lg">{activeLine.text}</span>
                  )}
                </p>

                {playbackSettings.showTranslation && activeLine.translation && (
                  <p className="text-[16px] sm:text-[19px] text-white/75 font-normal">
                    {activeLine.translation}
                  </p>
                )}
                {playbackSettings.showRomanization && activeLine.romanization && (
                  <p className="font-mono-tabular text-[13px] sm:text-[15px] text-white/60">
                    {activeLine.romanization}
                  </p>
                )}
              </div>
            )}

            {nextLine && (
              <p className="text-[18px] sm:text-[22px] text-white/35 font-display max-w-2xl">
                {nextLine.text}
              </p>
            )}
          </div>
        </div>

        {/* Short-lived Space bottom transport */}
        <footer
          className={`relative z-20 pb-8 pt-2 px-6 max-w-lg mx-auto w-full space-y-3 transition-opacity duration-300 ${
            spaceControlsVisible ? 'opacity-100' : 'opacity-0 pointer-events-none'
          }`}
          onClick={(e) => e.stopPropagation()}
        >
          <input
            type="range"
            min={0}
            max={Math.max(1, track.durationMs)}
            value={positionMs}
            onChange={(e) => onSeek(Number(e.target.value))}
            aria-label="Space seek"
            className="w-full lokal-slider"
            style={{
              background: `linear-gradient(to right, #FFFFFF ${progressRatio * 100}%, rgba(255,255,255,0.22) ${progressRatio * 100}%)`,
              height: '4px',
              borderRadius: '999px',
            }}
          />
          <div className="flex items-center justify-center gap-4">
            <button
              type="button"
              onClick={onPrev}
              aria-label="Previous"
              className="w-12 h-11 rounded-2xl bg-white/12 hover:bg-white/20 flex items-center justify-center cursor-pointer lokal-pad-spring"
            >
              <SkipBack size={20} className="fill-current" />
            </button>
            <button
              type="button"
              onClick={onTogglePlayPause}
              aria-label={isPlaying ? 'Pause' : 'Play'}
              className="h-12 flex items-center justify-center shadow-2xl cursor-pointer lokal-pad-spring"
              style={{
                width: isPlaying ? '104px' : '78px',
                borderRadius: isPlaying ? '999px' : '18px',
                backgroundColor: '#FFFFFF',
                color: '#0A0A0C',
              }}
            >
              {isPlaying ? <Pause size={22} className="fill-current" /> : <Play size={22} className="fill-current ml-0.5" />}
            </button>
            <button
              type="button"
              onClick={onNext}
              aria-label="Next"
              className="w-12 h-11 rounded-2xl bg-white/12 hover:bg-white/20 flex items-center justify-center cursor-pointer lokal-pad-spring"
            >
              <SkipForward size={20} className="fill-current" />
            </button>
          </div>
          <p className="text-center text-[11px] text-white/40">Tap anywhere to hide or reveal controls</p>
        </footer>
      </div>
    );
  }

  // ===================== RIGHT STAGE CONTENT (Tablet/Desktop Split-Stage & Mobile Sheet) =====================
  const renderRightStageContent = () => {
    if (rightMode === 'lyrics') {
      if (!track.lyrics || track.lyrics.lines.length === 0) {
        return (
          <div className="h-full flex flex-col items-center justify-center text-center px-6 gap-3">
            <Quote size={28} className="text-white/35" />
            <p className="font-display text-[22px] text-white">Instrumental / No Synced Lyrics</p>
            <p className="text-[13px] text-white/60 max-w-xs">
              Import a local .lrc or .ttml file or switch lyric sources to sync word-by-word.
            </p>
            <button
              type="button"
              onClick={() => lyricsFileRef.current?.click()}
              className="h-9 px-4 rounded-full text-[12.5px] font-medium flex items-center gap-1.5 cursor-pointer bg-white/14 hover:bg-white/22 text-white lokal-pill-chip"
            >
              <Upload size={14} /> Import .lrc / .ttml
            </button>
          </div>
        );
      }

      return (
        <div className="h-full flex flex-col">
          <div className="flex flex-wrap items-center justify-between gap-2 pb-3 border-b border-white/12 shrink-0">
            <select
              value={activeLyricsProvider}
              onChange={(e) => setActiveLyricsProvider(e.target.value)}
              aria-label="Lyrics source provider"
              className="bg-transparent text-[12px] font-medium text-white/80 hover:text-white outline-none cursor-pointer"
            >
              <option value={track.lyrics.provider} className="bg-[#121214] text-white">
                {track.lyrics.provider}
              </option>
              {lyricsSources
                .filter((s) => s.enabled && s.name !== track.lyrics?.provider)
                .map((s) => (
                  <option key={s.id} value={s.name} className="bg-[#121214] text-white">
                    {s.name}
                  </option>
                ))}
            </select>

            <div className="flex items-center gap-3 text-[12px]">
              <button
                type="button"
                onClick={() =>
                  onUpdatePlaybackSettings({
                    showTranslation: !playbackSettings.showTranslation,
                    showRomanization: false,
                  })
                }
                className="flex items-center gap-1 cursor-pointer transition-colors"
                style={{
                  color: playbackSettings.showTranslation ? 'var(--accent)' : 'rgba(255,255,255,0.6)',
                }}
              >
                <Languages size={13} /> Translate
              </button>
              <button
                type="button"
                onClick={() =>
                  onUpdatePlaybackSettings({
                    showRomanization: !playbackSettings.showRomanization,
                    showTranslation: false,
                  })
                }
                className="cursor-pointer transition-colors"
                style={{
                  color: playbackSettings.showRomanization ? 'var(--accent)' : 'rgba(255,255,255,0.6)',
                }}
              >
                Romaji
              </button>
              <button
                type="button"
                onClick={() => lyricsFileRef.current?.click()}
                className="flex items-center gap-1 text-white/60 hover:text-white cursor-pointer"
              >
                <Upload size={12} /> .lrc
              </button>
              {hasSyncedLyrics && (
                <button
                  type="button"
                  onClick={() => setSpaceModeOpen(true)}
                  title="Open Space Immersive Lyrics"
                  className="flex items-center gap-1 text-white/75 hover:text-white cursor-pointer"
                >
                  <Expand size={13} /> Space
                </button>
              )}
            </div>
          </div>

          <div
            className="flex-1 overflow-y-auto no-scrollbar py-8 space-y-6"
            style={{
              maskImage:
                'linear-gradient(to bottom, transparent 0%, black 10%, black 88%, transparent 100%)',
              WebkitMaskImage:
                'linear-gradient(to bottom, transparent 0%, black 10%, black 88%, transparent 100%)',
            }}
          >
            {track.lyrics.lines.map((line, idx) => {
              const isActive = idx === activeLineIndex;
              const distance = activeLineIndex >= 0 ? Math.abs(idx - activeLineIndex) : 0;
              const blurPx =
                isActive || playbackSettings.renderingBudget !== 'full'
                  ? 0
                  : Math.min(1.5, distance * 0.42);

              return (
                <button
                  key={`${line.startMs}_${idx}`}
                  ref={isActive ? activeLyricRef : null}
                  type="button"
                  onClick={() => onSeek(line.startMs)}
                  className={`w-full block cursor-pointer transition-all duration-300 ${
                    line.isDuetRight ? 'text-right' : 'text-left'
                  }`}
                  style={{
                    opacity: isActive ? 1 : Math.max(0.28, 0.58 - distance * 0.08),
                    filter: blurPx > 0 ? `blur(${blurPx}px)` : 'none',
                    transform: isActive ? 'translateX(0) scale(1.015)' : 'scale(1)',
                  }}
                >
                  <div
                    className={`font-display leading-[1.24] flex flex-wrap gap-x-[0.26em] ${
                      line.isDuetRight ? 'justify-end' : 'justify-start'
                    } ${
                      line.isBackground
                        ? 'text-[18px] sm:text-[21px] italic'
                        : 'text-[26px] sm:text-[32px]'
                    }`}
                  >
                    {line.words && playbackSettings.prioritizeSyllableLyrics ? (
                      line.words.map((w, wi) => {
                        const wordSung = isActive && positionMs >= w.startMs;
                        return (
                          <span
                            key={`${w.startMs}_${wi}`}
                            className="transition-all duration-150"
                            style={{
                              color: isActive
                                ? wordSung
                                  ? '#FFFFFF'
                                  : 'rgba(255,255,255,0.38)'
                                : '#FFFFFF',
                              textShadow: wordSung ? '0 0 28px rgba(255,255,255,0.42)' : 'none',
                            }}
                          >
                            {w.text}
                          </span>
                        );
                      })
                    ) : (
                      <span className="text-white">{line.text}</span>
                    )}
                  </div>

                  {playbackSettings.showTranslation && line.translation && (
                    <p className="text-[14px] mt-1.5 text-white/65 font-normal">{line.translation}</p>
                  )}
                  {playbackSettings.showRomanization && line.romanization && (
                    <p className="font-mono-tabular text-[12px] mt-1 text-white/50">
                      {line.romanization}
                    </p>
                  )}
                </button>
              );
            })}
          </div>
        </div>
      );
    }

    if (rightMode === 'queue') {
      return (
        <div className="h-full flex flex-col">
          <div className="flex items-center justify-between pb-3 border-b border-white/12 shrink-0">
            <h3 className="font-display text-[19px] text-white">Up Next</h3>
            <span className="font-mono-tabular text-[12px] text-white/60">
              {currentIndex + 1} / {queue.length}
            </span>
          </div>
          <div className="flex-1 overflow-y-auto no-scrollbar divide-y divide-white/8 py-1">
            {queue.map((item, idx) => {
              const isCur = idx === currentIndex;
              return (
                <button
                  key={`${item.id}_${idx}`}
                  type="button"
                  onClick={() => onSelectQueueIndex(idx)}
                  className="w-full text-left py-2.5 px-2 flex items-center gap-3 hover:bg-white/8 transition-colors cursor-pointer rounded-lg"
                >
                  <span
                    className="font-mono-tabular text-[11px] w-5 text-center shrink-0"
                    style={{ color: isCur ? 'var(--accent)' : 'rgba(255,255,255,0.45)' }}
                  >
                    {idx + 1}
                  </span>
                  <Artwork src={item.artworkUri} alt={item.title} className="w-10 h-10 rounded-[6px]" iconSize={14} />
                  <div className="min-w-0 flex-1">
                    <p className="text-[14px] font-medium truncate" style={{ color: isCur ? 'var(--accent)' : '#FFFFFF' }}>
                      {item.title}
                    </p>
                    <p className="text-[12px] truncate text-white/60">
                      {item.artist} · {formatTrackSpec(item)}
                    </p>
                  </div>
                  <span className="font-mono-tabular text-[11.5px] text-white/50 shrink-0">
                    {formatTimeMs(item.durationMs)}
                  </span>
                </button>
              );
            })}
          </div>
        </div>
      );
    }

    if (rightMode === 'atmos') {
      return (
        <div className="h-full flex flex-col overflow-y-auto no-scrollbar space-y-5 pr-1">
          <div className="pb-3 border-b border-white/12">
            <p className="font-mono-tabular text-[11px]" style={{ color: 'var(--accent)' }}>
              LOKAL ATMOS · SPATIAL AUDIO ENGINE
            </p>
            <h3 className="font-display text-[21px] text-white mt-0.5">Dolby Atmos & Spatial Audio</h3>
            <p className="text-[12.5px] text-white/65 mt-0.5">
              Real-time binaural virtualization and room convolution DSP (honestly reported as Non-Bit-Perfect when active).
            </p>
          </div>

          <div className="space-y-2">
            {ATMOS_MODES.map((m) => {
              const active = playbackSettings.atmosMode === m.id;
              return (
                <button
                  key={m.id}
                  type="button"
                  onClick={() => onUpdatePlaybackSettings({ atmosMode: m.id })}
                  className="w-full p-3.5 rounded-2xl text-left flex items-center justify-between gap-3 transition-all cursor-pointer border lokal-pill-chip"
                  style={
                    active
                      ? { backgroundColor: 'rgba(255,255,255,0.16)', borderColor: 'var(--accent)' }
                      : { backgroundColor: 'rgba(255,255,255,0.06)', borderColor: 'rgba(255,255,255,0.1)' }
                  }
                >
                  <div>
                    <p className="text-[14px] font-semibold text-white">{m.label}</p>
                    <p className="text-[12px] text-white/60 mt-0.5">{m.detail}</p>
                  </div>
                  {active && <Check size={16} style={{ color: 'var(--accent)' }} />}
                </button>
              );
            })}
          </div>

          {playbackSettings.atmosMode !== 'off' && (
            <div className="space-y-2 pt-2 border-t border-white/12">
              <div className="flex justify-between text-[12.5px]">
                <span className="text-white/75">Soundstage Virtualization Width</span>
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
                  background: `linear-gradient(to right, var(--accent) ${playbackSettings.atmosSpatialWidth}%, rgba(255,255,255,0.22) ${playbackSettings.atmosSpatialWidth}%)`,
                  height: '4px',
                  borderRadius: '999px',
                }}
              />
            </div>
          )}

          {track.hasAtmos && (
            <div className="p-3.5 rounded-xl bg-white/8 border border-white/12 text-[12px] text-white/75">
              This recording includes a tagged <strong className="text-white">Spatial / Atmos Master</strong> profile. Native Android devices route E-AC-3 JOC through <code className="font-mono-tabular">LokalAtmos</code> hardware Spatializer; web playback uses live binaural convolution DSP.
            </div>
          )}
        </div>
      );
    }

    if (rightMode === 'dsp') {
      return (
        <div className="h-full flex flex-col overflow-y-auto no-scrollbar space-y-5 pr-1">
          <div className="flex items-center justify-between pb-3 border-b border-white/12">
            <div>
              <h3 className="font-display text-[19px] text-white">10-Band EQ & AutoEQ</h3>
              <p className="text-[12px] text-white/60">
                Real-time Web Audio BiquadFilterNode shaping (Non-Bit-Perfect when enabled)
              </p>
            </div>
            <button
              type="button"
              onClick={() => onToggleEq(!eqEnabled)}
              className="h-8 px-4 rounded-full text-[12px] font-semibold cursor-pointer lokal-pill-chip"
              style={
                eqEnabled
                  ? { backgroundColor: 'var(--accent)', color: 'var(--on-accent)' }
                  : { backgroundColor: 'rgba(255,255,255,0.14)', color: '#FFFFFF' }
              }
            >
              {eqEnabled ? 'Active' : 'Bypassed'}
            </button>
          </div>

          <div className="grid grid-cols-10 gap-1.5 py-2">
            {EQ_BANDS.map((band) => {
              const val = eqGains[band.index] ?? 0;
              return (
                <div key={band.index} className="flex flex-col items-center gap-2">
                  <span className="font-mono-tabular text-[10px] text-white/65">
                    {val > 0 ? `+${val.toFixed(0)}` : val.toFixed(0)}
                  </span>
                  <input
                    type="range"
                    min={-12}
                    max={12}
                    step={0.5}
                    value={val}
                    onChange={(e) => {
                      if (!eqEnabled) onToggleEq(true);
                      onChangeEqBand(band.index, Number(e.target.value));
                    }}
                    aria-label={`${band.label} Hz`}
                    className="h-28 cursor-pointer accent-[var(--accent)]"
                    style={{ writingMode: 'vertical-lr', direction: 'rtl' }}
                  />
                  <span className="font-mono-tabular text-[10px] text-white/80">{band.label}</span>
                </div>
              );
            })}
          </div>

          <div className="space-y-2">
            <p className="text-[11.5px] font-medium text-white/55">Acoustic Curves</p>
            <div className="flex flex-wrap gap-1.5">
              {EQ_PRESETS.map((p) => (
                <button
                  key={p.id}
                  type="button"
                  onClick={() => {
                    onToggleEq(true);
                    onSelectEqPreset(p.id, p.gainsDb);
                  }}
                  className="h-8 px-3 rounded-full text-[12px] font-medium cursor-pointer lokal-pill-chip"
                  style={
                    eqEnabled && eqPresetId === p.id
                      ? { backgroundColor: 'var(--accent)', color: 'var(--on-accent)' }
                      : { backgroundColor: 'rgba(255,255,255,0.1)', color: 'rgba(255,255,255,0.9)' }
                  }
                >
                  {p.name}
                </button>
              ))}
            </div>
          </div>

          <div className="space-y-2">
            <p className="text-[11.5px] font-medium text-white/55 flex items-center gap-1.5">
              <Headphones size={12} /> AutoEQ Headphone Compensation
            </p>
            <div className="grid grid-cols-2 sm:grid-cols-3 gap-1.5">
              {AUTO_EQ_PROFILES.map((hp) => {
                const active = eqEnabled && eqPresetId === `autoeq_${hp.id}`;
                return (
                  <button
                    key={hp.id}
                    type="button"
                    onClick={() => {
                      onToggleEq(true);
                      onSelectEqPreset(`autoeq_${hp.id}`, hp.gainsDb);
                    }}
                    className="px-3 py-2 rounded-xl text-left cursor-pointer lokal-pill-chip"
                    style={
                      active
                        ? { backgroundColor: 'var(--accent)', color: 'var(--on-accent)' }
                        : { backgroundColor: 'rgba(255,255,255,0.08)', color: '#FFFFFF' }
                    }
                  >
                    <p className="text-[12px] font-semibold truncate">
                      {hp.brand} {hp.model}
                    </p>
                    <p className="text-[10.5px] opacity-70">{hp.formFactor}</p>
                  </button>
                );
              })}
            </div>
          </div>
        </div>
      );
    }

    if (rightMode === 'signal') {
      return (
        <div className="h-full flex flex-col overflow-y-auto no-scrollbar space-y-4 pr-1">
          <div className="pb-3 border-b border-white/12">
            <p className="font-mono-tabular text-[11px]" style={{ color: 'var(--accent)' }}>
              HONEST SIGNAL TELEMETRY
            </p>
            <h3 className="font-display text-[22px] text-white mt-0.5">{signalPath.verdictTitle}</h3>
            <p className="text-[13px] text-white/70 mt-0.5">{signalPath.verdictDetail}</p>
          </div>

          <div className="divide-y divide-white/10">
            {signalPath.stages.map((st, idx) => (
              <div key={st.title} className="py-3 flex items-start justify-between gap-3">
                <div>
                  <p className="text-[14px] font-medium text-white">
                    <span className="font-mono-tabular text-white/45 mr-2">0{idx + 1}</span>
                    {st.title}
                  </p>
                  <p className="text-[12.5px] text-white/65 mt-0.5 pl-6">{st.detail}</p>
                </div>
                <span
                  className="font-mono-tabular text-[11px] shrink-0"
                  style={{ color: st.altersSignal ? 'var(--orange)' : 'var(--green)' }}
                >
                  {st.altersSignal ? 'Modified' : 'Pass'}
                </span>
              </div>
            ))}
          </div>

          {signalPath.warnings.length > 0 && (
            <div className="pt-2 space-y-1.5">
              {signalPath.warnings.map((w, i) => (
                <p key={i} className="text-[12px] text-amber-200/90 flex items-start gap-2">
                  <ShieldAlert size={14} className="shrink-0 mt-0.5 text-amber-300" />
                  {w}
                </p>
              ))}
            </div>
          )}
        </div>
      );
    }

    if (rightMode === 'output' || rightMode === 'sleep') {
      return (
        <div className="h-full flex flex-col overflow-y-auto no-scrollbar space-y-4">
          <div className="pb-3 border-b border-white/12">
            <h3 className="font-display text-[20px] text-white">Output, Speed & Sleep Timer</h3>
            <p className="text-[12.5px] text-white/60">
              Route playback, hand off via Lokal Link v2, or set playback speed & sleep timer
            </p>
          </div>

          <div className="divide-y divide-white/10">
            <div className="py-3 flex items-center justify-between">
              <div className="flex items-center gap-3">
                <MonitorSpeaker size={18} style={{ color: 'var(--accent)' }} />
                <div>
                  <p className="text-[14px] font-medium text-white">This Device (OS Mixer)</p>
                  <p className="text-[12px] text-white/60">Active · Non-Bit-Perfect system route</p>
                </div>
              </div>
              <span className="font-mono-tabular text-[11.5px]" style={{ color: 'var(--accent)' }}>
                Active
              </span>
            </div>

            {onHandoffToDesktop && (
              <button
                type="button"
                onClick={onHandoffToDesktop}
                className="w-full py-3.5 text-left flex items-center justify-between hover:bg-white/6 transition-colors cursor-pointer"
              >
                <div className="flex items-center gap-3">
                  <Cast size={18} className="text-white/80" />
                  <div>
                    <p className="text-[14px] font-medium text-white">
                      {desktopConnectedName ?? 'Lokal Desktop · Studio MacBook'}
                    </p>
                    <p className="text-[12px] text-white/60">
                      Lokal Link v2 · Handoff at {formatTimeMs(positionMs)}
                    </p>
                  </div>
                </div>
                <span className="text-[12px] font-semibold" style={{ color: 'var(--accent)' }}>
                  Handoff →
                </span>
              </button>
            )}
          </div>

          <div className="grid grid-cols-1 sm:grid-cols-2 gap-4 pt-3 border-t border-white/12">
            <div className="space-y-2">
              <p className="text-[12px] text-white/70 flex items-center gap-1.5">
                <Gauge size={13} /> Playback Speed ({playbackSpeed.toFixed(2)}×)
              </p>
              <div className="flex flex-wrap gap-1.5">
                {[0.75, 1.0, 1.25, 1.5, 2.0].map((sp) => (
                  <button
                    key={sp}
                    type="button"
                    onClick={() => onChangeSpeed(sp)}
                    className="h-8 px-3 rounded-full font-mono-tabular text-[11.5px] cursor-pointer lokal-pill-chip"
                    style={
                      Math.abs(playbackSpeed - sp) < 0.01
                        ? { backgroundColor: 'var(--accent)', color: 'var(--on-accent)' }
                        : { backgroundColor: 'rgba(255,255,255,0.1)', color: '#FFFFFF' }
                    }
                  >
                    {sp}×
                  </button>
                ))}
              </div>
            </div>

            <div className="space-y-2">
              <p className="text-[12px] text-white/70 flex items-center gap-1.5">
                <Clock size={13} /> Sleep Timer ({sleepTimerMin ? `${sleepTimerMin}m` : 'Off'})
              </p>
              <div className="flex flex-wrap gap-1.5">
                {[null, 15, 30, 45, 60].map((m) => (
                  <button
                    key={String(m)}
                    type="button"
                    onClick={() => onSetSleepTimer(m)}
                    className="h-8 px-3 rounded-full font-mono-tabular text-[11.5px] cursor-pointer lokal-pill-chip"
                    style={
                      sleepTimerMin === m
                        ? { backgroundColor: 'var(--accent)', color: 'var(--on-accent)' }
                        : { backgroundColor: 'rgba(255,255,255,0.1)', color: '#FFFFFF' }
                    }
                  >
                    {m ? `${m}m` : 'Off'}
                  </button>
                ))}
              </div>
            </div>
          </div>
        </div>
      );
    }

    if (rightMode === 'info') {
      return (
        <div className="h-full flex flex-col overflow-y-auto no-scrollbar space-y-4">
          <div className="pb-3 border-b border-white/12">
            <h3 className="font-display text-[20px] text-white">Song Metadata & Audio File</h3>
            <p className="text-[12.5px] text-white/60">Verified tag & decoder record for this recording</p>
          </div>
          <dl className="divide-y divide-white/10 text-[13px]">
            {[
              { k: 'Title', v: track.title },
              { k: 'Artist', v: track.artist },
              { k: 'Album', v: `${track.album} (${track.year})` },
              { k: 'Genre', v: track.genre },
              { k: 'Format & Resolution', v: `${formatTrackSpec(track)} · ${track.qualityTier}` },
              { k: 'Spatial / Atmos', v: track.hasAtmos ? 'Spatial / Atmos Master' : '2.0 Stereo PCM' },
              { k: 'Music Video', v: track.hasMusicVideo ? 'Official Video Matched' : 'None matched' },
              { k: 'Location', v: track.folderPath },
              { k: 'Local Plays', v: String(track.playCount) },
            ].map((row) => (
              <div key={row.k} className="py-2.5 flex items-center justify-between gap-4">
                <dt className="text-white/55">{row.k}</dt>
                <dd className="text-white font-medium text-right truncate max-w-[65%]">{row.v}</dd>
              </div>
            ))}
          </dl>
        </div>
      );
    }

    // Share Card Studio
    return (
      <div className="h-full flex flex-col justify-center space-y-4 overflow-y-auto no-scrollbar">
        <div
          className="rounded-2xl p-6 border border-white/16 space-y-5"
          style={{ background: 'linear-gradient(155deg, rgba(255,255,255,0.1), rgba(0,0,0,0.45))' }}
        >
          <div className="flex items-center gap-3.5">
            <Artwork src={track.artworkUri} alt={track.title} className="w-14 h-14 rounded-[8px]" iconSize={20} />
            <div className="min-w-0">
              <p className="font-display text-[17px] text-white truncate">{track.title}</p>
              <p className="text-[13px] text-white/70 truncate">{track.artist}</p>
            </div>
          </div>
          <p className="font-display text-[22px] leading-snug text-white">
            “{track.lyrics?.lines[shareQuoteIdx]?.text ?? `${track.title} — ${track.album}`}”
          </p>
          <div className="flex items-center justify-between font-mono-tabular text-[11px] text-white/55 pt-3 border-t border-white/12">
            <span>LOKAL STUDIO</span>
            <span>{formatTrackSpec(track)}</span>
          </div>
        </div>

        {track.lyrics && track.lyrics.lines.length > 1 && (
          <div className="flex flex-wrap gap-1.5">
            {track.lyrics.lines.slice(0, 4).map((l, idx) => (
              <button
                key={idx}
                type="button"
                onClick={() => setShareQuoteIdx(idx)}
                className="px-3 py-1.5 rounded-full text-[12px] truncate max-w-[260px] cursor-pointer lokal-pill-chip"
                style={
                  shareQuoteIdx === idx
                    ? { backgroundColor: 'var(--accent)', color: 'var(--on-accent)' }
                    : { backgroundColor: 'rgba(255,255,255,0.12)', color: '#FFFFFF' }
                }
              >
                {l.text}
              </button>
            ))}
          </div>
        )}

        <button
          type="button"
          onClick={() => {
            const quote =
              track.lyrics?.lines[shareQuoteIdx]?.text ?? `${track.title} — ${track.artist}`;
            navigator.clipboard
              ?.writeText(`“${quote}” — ${track.title} by ${track.artist} (via Lokal)`)
              .catch(() => {});
            setCopiedShare(true);
            setTimeout(() => setCopiedShare(false), 2000);
          }}
          className="h-10 px-5 rounded-full text-[13px] font-semibold self-start cursor-pointer lokal-pill-chip"
          style={{ backgroundColor: 'var(--accent)', color: 'var(--on-accent)' }}
        >
          {copiedShare ? 'Copied Quote' : 'Copy Share Card Quote'}
        </button>
      </div>
    );
  };

  // ===================== HORIZONTAL SCROLLABLE PILL STRIP FOOTER =====================
  const footerPills: {
    id: string;
    label: string;
    icon: React.FC<{ size?: number }>;
    active: boolean;
    badge?: string;
    onClick: () => void;
  }[] = [
    {
      id: 'lyrics',
      label: 'Lyrics',
      icon: Quote,
      active: !videoStageOpen && (isTabletOrDesktop || mobileOverlayOpen) && rightMode === 'lyrics',
      onClick: () => openPanel('lyrics'),
    },
    ...(hasSyncedLyrics
      ? [
          {
            id: 'space',
            label: 'Space',
            icon: Expand,
            active: spaceModeOpen,
            onClick: () => {
              setVideoStageOpen(false);
              setSpaceControlsVisible(true);
              setSpaceModeOpen(true);
            },
          },
        ]
      : []),
    {
      id: 'queue',
      label: 'Queue',
      icon: ListMusic,
      active: !videoStageOpen && (isTabletOrDesktop || mobileOverlayOpen) && rightMode === 'queue',
      badge: String(queue.length),
      onClick: () => openPanel('queue'),
    },
    ...(canShowVideo
      ? [
          {
            id: 'video',
            label: 'Video',
            icon: Film,
            active: videoStageOpen,
            onClick: () => {
              setMobileOverlayOpen(false);
              setVideoStageOpen((v) => !v);
            },
          },
        ]
      : []),
    {
      id: 'eq',
      label: 'EQ',
      icon: Sliders,
      active: !videoStageOpen && (isTabletOrDesktop || mobileOverlayOpen) && rightMode === 'dsp',
      badge: eqEnabled ? 'On' : undefined,
      onClick: () => openPanel('dsp'),
    },
    {
      id: 'atmos',
      label: 'Atmos',
      icon: AudioLines,
      active: !videoStageOpen && (isTabletOrDesktop || mobileOverlayOpen) && rightMode === 'atmos',
      badge: playbackSettings.atmosMode !== 'off' ? 'On' : track.hasAtmos ? 'Master' : undefined,
      onClick: () => openPanel('atmos'),
    },
    {
      id: 'signal',
      label: 'Signal',
      icon: Activity,
      active: !videoStageOpen && (isTabletOrDesktop || mobileOverlayOpen) && rightMode === 'signal',
      onClick: () => openPanel('signal'),
    },
    {
      id: 'output',
      label: 'Output',
      icon: Cast,
      active: !videoStageOpen && (isTabletOrDesktop || mobileOverlayOpen) && rightMode === 'output',
      onClick: () => openPanel('output'),
    },
    {
      id: 'sleep',
      label: sleepTimerMin ? `Sleep ${sleepTimerMin}m` : 'Sleep',
      icon: Clock,
      active: !videoStageOpen && (isTabletOrDesktop || mobileOverlayOpen) && rightMode === 'sleep',
      onClick: () => openPanel('sleep'),
    },
    {
      id: 'share',
      label: 'Share',
      icon: Share2,
      active: !videoStageOpen && (isTabletOrDesktop || mobileOverlayOpen) && rightMode === 'share',
      onClick: () => openPanel('share'),
    },
  ];

  return (
    <div
      className="fixed inset-0 z-50 flex flex-col text-white overflow-hidden lokal-sheet-enter select-none"
      role="dialog"
      aria-modal="true"
      aria-label="Full-Screen Player"
      onClick={() => {
        if (isFullscreenCover && clearViewHidden) setClearViewHidden(false);
      }}
    >
      <input
        ref={lyricsFileRef}
        type="file"
        accept=".lrc,.ttml,.txt"
        className="hidden"
        onChange={(e) => {
          const file = e.target.files?.[0];
          if (!file) return;
          file.text().then((txt) => onImportLyricsFile(track.id, txt, file.name));
          e.target.value = '';
        }}
      />

      {/* Luminous High-Chroma Multi-Layer Atmospheric Backdrop */}
      <AmbientMeshBackdrop
        artworkUri={track.artworkUri}
        seed={track.album}
        blurIntensity={playbackSettings.backgroundBlurIntensity}
        renderingBudget={playbackSettings.renderingBudget}
        animate={isPlaying}
      />

      {/* Fullscreen Cover Mode: Full-Bleed Editorial Poster dissolving seamlessly into album backdrop */}
      {isFullscreenCover && track.artworkUri && (
        <div
          className="absolute inset-0 z-[1] overflow-hidden cursor-pointer"
          onClick={(e) => {
            e.stopPropagation();
            setClearViewHidden((v) => !v);
          }}
          onDoubleClick={(e) => {
            e.stopPropagation();
            toggleFullscreenCover();
          }}
          title="Tap for Clear View · Double-click to exit Fullscreen Cover"
        >
          <img
            src={track.artworkUri}
            alt={track.title}
            className={`w-full h-full object-cover transition-transform duration-[4000ms] ${
              isPlaying && !motionDisabledForTrack ? 'scale-105' : 'scale-100'
            }`}
          />
          <div
            className="absolute inset-0 transition-opacity duration-500"
            style={{
              opacity: clearViewHidden ? 0.12 : 1,
              background:
                'linear-gradient(180deg, rgba(6,6,9,0.52) 0%, rgba(6,6,9,0.08) 26%, rgba(6,6,9,0.34) 56%, rgba(6,6,9,0.86) 82%, rgba(6,6,9,0.95) 100%)',
            }}
          />
        </div>
      )}

      <div className="absolute inset-0 z-[2] lokal-studio-grain" aria-hidden="true" />

      {/* ===================== CLEAN PURPOSEFUL TOP HEADER (ZERO VISUAL-MODE CLUTTER!) ===================== */}
      <header
        className={`relative z-20 h-14 px-4 sm:px-8 flex items-center justify-between shrink-0 transition-opacity duration-300 ${
          isFullscreenCover && clearViewHidden ? 'opacity-0 pointer-events-none' : 'opacity-100'
        }`}
      >
        <button
          type="button"
          onClick={onClose}
          aria-label="Minimize player"
          className="w-10 h-10 rounded-full flex items-center justify-center bg-white/8 hover:bg-white/16 border border-white/12 cursor-pointer lokal-pad-spring"
        >
          <ChevronDown size={21} />
        </button>

        {/* Playing Context Label (clean, subtle, clickable) */}
        <button
          type="button"
          onClick={() => onNavigateToAlbum(track)}
          className="flex flex-col items-center min-w-0 max-w-[55%] cursor-pointer hover:opacity-85 transition-opacity"
        >
          <span className="text-[10px] font-semibold uppercase tracking-[0.14em] text-white/55">
            {videoStageOpen ? 'OFFICIAL MUSIC VIDEO' : isFullscreenCover ? 'FULLSCREEN COVER' : 'PLAYING FROM ALBUM'}
          </span>
          <span className="text-[13px] font-medium text-white truncate max-w-full">
            {track.album}
          </span>
        </button>

        {/* Right Actions: Output/Cast · More (3 Dots) */}
        <div className="flex items-center gap-1.5">
          <button
            type="button"
            onClick={() => openPanel('output')}
            aria-label="Audio Output & Cast"
            title="Audio Output & Lokal Link"
            className="w-9 h-9 rounded-full flex items-center justify-center bg-white/8 hover:bg-white/16 border border-white/12 cursor-pointer lokal-pad-spring"
          >
            <Cast size={16} />
          </button>
          <button
            type="button"
            onClick={() => {
              setAppearanceSheetOpen(false);
              setMoreMenuOpen(true);
            }}
            aria-label="More options"
            title="More options"
            className="w-9 h-9 rounded-full flex items-center justify-center bg-white/8 hover:bg-white/16 border border-white/12 cursor-pointer lokal-pad-spring"
          >
            <MoreHorizontal size={18} />
          </button>
        </div>
      </header>

      {/* ===================== MAIN STAGE (Tablet/Desktop Split-Stage · Mobile Single Viewport) ===================== */}
      <div
        className={`relative z-10 flex-1 min-h-0 flex items-center justify-center px-5 sm:px-10 lg:px-14 py-2 overflow-hidden transition-opacity duration-300 ${
          isFullscreenCover && clearViewHidden ? 'opacity-0 pointer-events-none' : 'opacity-100'
        }`}
      >
        <div
          className={`w-full max-w-[1260px] h-full flex ${
            isFullscreenCover
              ? 'items-end justify-center pb-2'
              : isTabletOrDesktop
              ? 'items-center gap-10 lg:gap-16'
              : 'items-center justify-center'
          }`}
        >
          {/* LEFT STAGE: Artwork / Rotating CD / Video + Identity + Scrubber + 3-Pad Transport + Volume */}
          <div
            className={`flex flex-col justify-center gap-4 ${
              isFullscreenCover
                ? 'w-full max-w-[540px]'
                : isTabletOrDesktop
                ? 'w-[45%] max-w-[440px] shrink-0'
                : mobileOverlayOpen
                ? 'hidden'
                : 'w-full max-w-[400px]'
            }`}
          >
            {/* Visual Artwork Stage (Hidden in Fullscreen Cover Mode because full-bleed poster IS the stage) */}
            {!isFullscreenCover && (
              <div className="flex items-center justify-center py-1">
                {videoStageOpen && canShowVideo ? (
                  <div className="relative w-full aspect-video rounded-2xl overflow-hidden shadow-2xl border border-white/16 bg-black">
                    <img
                      src={track.artworkUri}
                      alt={track.title}
                      className={`w-full h-full transition-transform duration-[4000ms] ${
                        videoFillMode === 'fill' ? 'object-cover' : 'object-contain'
                      } ${isPlaying ? 'scale-105' : 'scale-100'}`}
                    />
                    <div className="absolute inset-0 bg-gradient-to-t from-black/75 via-transparent to-black/30" />
                    <div className="absolute top-3 left-3 right-3 flex items-center justify-between">
                      <span className="flex items-center gap-1.5 text-[11px] font-medium px-2.5 py-1 rounded-full bg-black/55 backdrop-blur-md text-white/95">
                        <Film size={12} style={{ color: 'var(--accent)' }} />
                        YouTube Native Video · InnerTubeX
                      </span>
                      <div className="flex items-center gap-1.5">
                        <button
                          type="button"
                          onClick={() => setVideoFillMode((m) => (m === 'fill' ? 'fit' : 'fill'))}
                          className="px-2.5 py-1 rounded-full bg-black/55 text-[11px] text-white/90 cursor-pointer"
                        >
                          {videoFillMode === 'fill' ? 'Fill' : 'Fit'}
                        </button>
                        <button
                          type="button"
                          onClick={() => setVideoStageOpen(false)}
                          className="w-7 h-7 rounded-full bg-black/55 flex items-center justify-center text-white cursor-pointer"
                        >
                          <X size={13} />
                        </button>
                      </div>
                    </div>
                    <div className="absolute bottom-3 left-4 right-4 flex items-end gap-[3px] h-7">
                      {track.waveformPeaks.slice(0, 32).map((pk, idx) => (
                        <span
                          key={idx}
                          className="flex-1 rounded-full transition-all duration-300"
                          style={{
                            height: `${Math.max(14, Math.round(pk * (isPlaying ? 100 : 25)))}%`,
                            backgroundColor:
                              idx / 32 <= progressRatio ? 'var(--accent)' : 'rgba(255,255,255,0.3)',
                          }}
                        />
                      ))}
                    </div>
                  </div>
                ) : effectiveArtworkStyle === 'rotating_cd' ? (
                  /* AUTHENTIC LOKAL DESKTOP ROTATING CD (Optical Polycarbonate Disc + Iridescent Sheen + Spindle Hub) */
                  <div
                    onDoubleClick={toggleFullscreenCover}
                    title="Double-click for Fullscreen Cover Mode"
                    className="group relative flex items-center justify-center cursor-pointer"
                    style={{ width: 'min(78vw, 316px)', height: 'min(78vw, 316px)' }}
                  >
                    {/* Outer subtle glass disc halo */}
                    <div
                      className={`relative w-full h-full rounded-full overflow-hidden lokal-cd-spin ${
                        !isPlaying || playbackSettings.renderingBudget === 'ultra' ? 'lokal-cd-paused' : ''
                      }`}
                      style={{
                        boxShadow:
                          '0 28px 66px rgba(0,0,0,0.58), 0 0 0 2px rgba(255,255,255,0.22), inset 0 0 24px rgba(0,0,0,0.45)',
                      }}
                    >
                      {/* Printed Disc Face Artwork */}
                      {track.artworkUri ? (
                        <img
                          src={track.artworkUri}
                          alt={track.title}
                          draggable={false}
                          className="w-full h-full object-cover"
                        />
                      ) : (
                        <div className="w-full h-full flex items-center justify-center bg-zinc-900">
                          <Disc3 size={72} className="text-white/40" />
                        </div>
                      )}

                      {/* Optical CD Iridescent Rainbow Polycarbonate Specular Sheen */}
                      <div className="absolute inset-0 rounded-full lokal-cd-sheen pointer-events-none" />

                      {/* Fine concentric optical data track rings */}
                      <div
                        className="absolute inset-0 rounded-full pointer-events-none opacity-35"
                        style={{
                          background:
                            'repeating-radial-gradient(circle at center, transparent 0px, transparent 5px, rgba(255,255,255,0.09) 6px, transparent 7px)',
                        }}
                      />

                      {/* Inner Brushed Metallic Mirror Clamp Ring */}
                      <div
                        className="absolute top-1/2 left-1/2 -translate-x-1/2 -translate-y-1/2 w-[31%] h-[31%] rounded-full flex items-center justify-center pointer-events-none"
                        style={{
                          background:
                            'radial-gradient(circle, rgba(255,255,255,0.42) 0%, rgba(190,196,210,0.34) 55%, rgba(255,255,255,0.14) 72%, rgba(0,0,0,0.4) 100%)',
                          boxShadow:
                            'inset 0 0 0 1.5px rgba(255,255,255,0.45), 0 0 0 2px rgba(0,0,0,0.28)',
                          backdropFilter: 'blur(3px)',
                        }}
                      >
                        {/* Clear Polycarbonate Hub Collar */}
                        <div
                          className="w-[56%] h-[56%] rounded-full flex items-center justify-center"
                          style={{
                            background: 'rgba(18,18,22,0.55)',
                            boxShadow: 'inset 0 0 0 2px rgba(255,255,255,0.32)',
                          }}
                        >
                          {/* Center Spindle Hole */}
                          <div
                            className="w-[64%] h-[64%] rounded-full"
                            style={{
                              backgroundColor: 'rgba(8,8,12,0.92)',
                              boxShadow: 'inset 0 2px 6px rgba(0,0,0,0.9), 0 0 0 1px rgba(255,255,255,0.22)',
                            }}
                          />
                        </div>
                      </div>
                    </div>

                    <span className="absolute -bottom-1 px-2.5 py-0.5 rounded-full bg-black/50 backdrop-blur-md text-[10px] text-white/75 opacity-0 group-hover:opacity-100 transition-opacity pointer-events-none">
                      Double-click for Fullscreen Cover
                    </span>
                  </div>
                ) : (
                  /* STANDARD COVER OR MOVING CANVAS (Double-click enters Fullscreen Cover Mode!) */
                  <div
                    onDoubleClick={toggleFullscreenCover}
                    title="Double-click for Fullscreen Cover Mode"
                    className="group relative aspect-square cursor-pointer transition-transform duration-500"
                    style={{
                      width: '88%',
                      maxWidth: '348px',
                      transform: isPlaying ? 'scale(1)' : 'scale(0.93)',
                      transitionTimingFunction: 'var(--spring-ease)',
                    }}
                  >
                    <div
                      className="w-full h-full rounded-[16px] overflow-hidden relative"
                      style={{
                        boxShadow:
                          '0 30px 70px rgba(0,0,0,0.58), 0 0 0 1px rgba(255,255,255,0.14)',
                      }}
                    >
                      <img
                        src={track.artworkUri}
                        alt={track.title}
                        draggable={false}
                        className={`w-full h-full object-cover transition-transform duration-[7000ms] ease-out ${
                          effectiveArtworkStyle === 'canvas' && isPlaying ? 'scale-110' : 'scale-100'
                        }`}
                      />
                      {effectiveArtworkStyle === 'canvas' && (
                        <div
                          className="absolute inset-0 pointer-events-none"
                          style={{
                            background:
                              'radial-gradient(circle at 22% 18%, rgba(255,255,255,0.22), transparent 52%), linear-gradient(180deg, transparent 66%, rgba(0,0,0,0.54) 100%)',
                          }}
                        >
                          <div className="absolute bottom-3 left-3.5 flex items-center gap-1.5 text-[11px] font-medium text-white/90">
                            <Sparkles size={12} style={{ color: 'var(--accent)' }} />
                            Canvas · {playbackSettings.movingCoverProvider}
                          </div>
                        </div>
                      )}
                      <div className="absolute top-3 right-3 px-2.5 py-1 rounded-full bg-black/50 backdrop-blur-md text-[10.5px] text-white/85 opacity-0 group-hover:opacity-100 transition-opacity flex items-center gap-1 pointer-events-none">
                        <Maximize2 size={11} /> Double-click Fullscreen
                      </div>
                    </div>
                  </div>
                )}
              </div>
            )}

            {/* Track Identity (clickable Artist + tappable Quality Spec for Metadata) */}
            <div className="flex items-start justify-between gap-3 pt-0.5">
              <div className="min-w-0">
                <h2 className="font-display text-[25px] sm:text-[28px] leading-[1.14] tracking-[-0.02em] truncate text-white">
                  {track.title}
                </h2>
                <div className="flex items-center gap-1.5 text-[14px] text-white/72 mt-1 truncate">
                  <button
                    type="button"
                    onClick={() => onNavigateToArtist(track.artist)}
                    className="hover:text-white hover:underline truncate cursor-pointer"
                  >
                    {track.artist}
                  </button>
                  <span className="opacity-50">·</span>
                  <button
                    type="button"
                    onClick={() => openPanel('info')}
                    className="font-mono-tabular text-[11.5px] text-white/70 hover:text-white cursor-pointer shrink-0"
                    title="Inspect song metadata & audio specs"
                  >
                    {formatTrackSpec(track)}
                    {track.hasAtmos ? ' · Atmos' : ''}
                  </button>
                </div>
              </div>

              <button
                type="button"
                onClick={() => onToggleLike(track.id)}
                aria-label={track.liked ? 'Unfavorite track' : 'Favorite track'}
                className="w-10 h-10 rounded-full flex items-center justify-center bg-white/8 hover:bg-white/16 border border-white/10 shrink-0 cursor-pointer lokal-pad-spring"
                style={{ color: track.liked ? 'var(--accent)' : 'rgba(255,255,255,0.8)' }}
              >
                <Heart size={19} className={track.liked ? 'fill-current' : ''} />
              </button>
            </div>

            {/* Clean Scrubber (Style configured in Appearance — zero clutter toggle inside player!) */}
            <div className="space-y-1.5">
              {playbackSettings.seekbarStyle === 'waveform' ? (
                <div
                  role="slider"
                  aria-label="Seek timeline"
                  aria-valuemin={0}
                  aria-valuemax={track.durationMs}
                  aria-valuenow={positionMs}
                  tabIndex={0}
                  onClick={handleWaveformClick}
                  onMouseMove={(e) => {
                    const rect = e.currentTarget.getBoundingClientRect();
                    setHoverSeekRatio(
                      Math.max(0, Math.min(1, (e.clientX - rect.left) / rect.width))
                    );
                  }}
                  onMouseLeave={() => setHoverSeekRatio(null)}
                  className="relative h-9 flex items-center gap-[2.5px] cursor-pointer"
                >
                  {track.waveformPeaks.map((peak, idx) => {
                    const pct = idx / track.waveformPeaks.length;
                    const played = pct <= progressRatio;
                    const hovered = hoverSeekRatio !== null && pct <= hoverSeekRatio;
                    return (
                      <span
                        key={idx}
                        className="flex-1 rounded-full transition-colors duration-100"
                        style={{
                          height: `${Math.max(16, Math.round(peak * 100))}%`,
                          backgroundColor: played
                            ? '#FFFFFF'
                            : hovered
                            ? 'rgba(255,255,255,0.52)'
                            : 'rgba(255,255,255,0.22)',
                        }}
                      />
                    );
                  })}
                </div>
              ) : (
                <input
                  type="range"
                  min={0}
                  max={Math.max(1, track.durationMs)}
                  value={positionMs}
                  onChange={(e) => onSeek(Number(e.target.value))}
                  aria-label="Seek timeline"
                  className="w-full lokal-slider"
                  style={{
                    background: `linear-gradient(to right, #FFFFFF ${progressRatio * 100}%, rgba(255,255,255,0.24) ${progressRatio * 100}%)`,
                    height: '4px',
                    borderRadius: '999px',
                  }}
                />
              )}

              <div className="flex items-center justify-between font-mono-tabular text-[11.5px] font-medium text-white/65">
                <span>
                  {hoverSeekRatio !== null
                    ? formatTimeMs(Math.round(hoverSeekRatio * track.durationMs))
                    : formatTimeMs(positionMs)}
                </span>
                <span>-{formatTimeMs(Math.max(0, track.durationMs - positionMs))}</span>
              </div>
            </div>

            {/* Expressive Three-Pad Morphing Transport (matching non-native Lokal Visual Parity) */}
            <div className="flex items-center justify-between gap-2.5 pt-1">
              <button
                type="button"
                onClick={onToggleShuffle}
                aria-label="Smart Shuffle"
                className="relative w-10 h-10 rounded-full flex items-center justify-center hover:bg-white/10 cursor-pointer lokal-pad-spring shrink-0"
                style={{ color: shuffle ? 'var(--accent)' : 'rgba(255,255,255,0.65)' }}
              >
                <Shuffle size={18} />
                {shuffle && (
                  <span
                    className="absolute bottom-1 w-1 h-1 rounded-full"
                    style={{ backgroundColor: 'var(--accent)' }}
                  />
                )}
              </button>

              {/* Three Sculpted Tactile Pads */}
              <div className="flex items-center justify-center gap-2.5 flex-1">
                <button
                  type="button"
                  onClick={onPrev}
                  aria-label="Previous track"
                  className="h-[54px] flex-1 max-w-[84px] rounded-[18px] bg-white/12 hover:bg-white/20 border border-white/14 flex items-center justify-center text-white cursor-pointer lokal-pad-spring"
                >
                  <SkipBack size={22} className="fill-current" />
                </button>

                {/* Morphing Play/Pause Central Pad */}
                <button
                  type="button"
                  onClick={onTogglePlayPause}
                  aria-label={isPlaying ? 'Pause' : 'Play'}
                  className="h-[58px] flex items-center justify-center cursor-pointer lokal-pad-spring shrink-0"
                  style={{
                    width: isPlaying ? '122px' : '94px',
                    borderRadius: isPlaying ? '999px' : '20px',
                    backgroundColor: 'var(--accent)',
                    color: 'var(--on-accent)',
                    boxShadow: isPlaying
                      ? '0 14px 36px color-mix(in srgb, var(--accent) 40%, transparent)'
                      : '0 10px 26px rgba(0,0,0,0.45)',
                  }}
                >
                  {isPlaying ? (
                    <Pause size={25} className="fill-current" />
                  ) : (
                    <Play size={25} className="fill-current ml-0.5" />
                  )}
                </button>

                <button
                  type="button"
                  onClick={onNext}
                  aria-label="Next track"
                  className="h-[54px] flex-1 max-w-[84px] rounded-[18px] bg-white/12 hover:bg-white/20 border border-white/14 flex items-center justify-center text-white cursor-pointer lokal-pad-spring"
                >
                  <SkipForward size={22} className="fill-current" />
                </button>
              </div>

              <button
                type="button"
                onClick={onCycleRepeat}
                aria-label={`Repeat: ${repeatMode}`}
                className="relative w-10 h-10 rounded-full flex items-center justify-center hover:bg-white/10 cursor-pointer lokal-pad-spring shrink-0"
                style={{ color: repeatMode !== 'off' ? 'var(--accent)' : 'rgba(255,255,255,0.65)' }}
              >
                {repeatMode === 'one' ? <Repeat1 size={18} /> : <Repeat size={18} />}
                {repeatMode !== 'off' && (
                  <span
                    className="absolute bottom-1 w-1 h-1 rounded-full"
                    style={{ backgroundColor: 'var(--accent)' }}
                  />
                )}
              </button>
            </div>

            {/* Translucent Volume Bar (Slider before Speaker, matching FULL_PLAYER_VISUAL_PARITY.md) */}
            <div className="flex items-center gap-3 px-3.5 py-2 rounded-full bg-white/8 border border-white/12">
              <input
                type="range"
                min={0}
                max={1}
                step={0.01}
                value={volume}
                onChange={(e) => {
                  const val = Number(e.target.value);
                  if (val > 0) setLastNonZeroVol(val);
                  onChangeVolume(val);
                }}
                aria-label="Volume"
                className="flex-1 lokal-slider"
                style={{
                  background: `linear-gradient(to right, rgba(255,255,255,0.92) ${volume * 100}%, rgba(255,255,255,0.22) ${volume * 100}%)`,
                  height: '3px',
                  borderRadius: '999px',
                }}
              />
              <span className="w-[1px] h-4 bg-white/15" aria-hidden="true" />
              <button
                type="button"
                onClick={() => {
                  if (volume > 0) {
                    setLastNonZeroVol(volume);
                    onChangeVolume(0);
                  } else {
                    onChangeVolume(lastNonZeroVol || 0.85);
                  }
                }}
                aria-label={volume === 0 ? 'Unmute' : 'Mute'}
                className="text-white/75 hover:text-white cursor-pointer"
              >
                {volume === 0 ? <VolumeX size={15} /> : <Volume2 size={15} />}
              </button>
            </div>
          </div>

          {/* RIGHT STAGE (Tablet & Desktop Split-Stage — Borderless Atmospheric Canvas; Mobile Overlay when open) */}
          {!isFullscreenCover && (isTabletOrDesktop || mobileOverlayOpen) && (
            <div className="flex-1 h-full max-h-[640px] min-w-0 flex flex-col">
              {!isTabletOrDesktop && (
                <div className="flex items-center justify-between pb-3 mb-2 border-b border-white/12">
                  <div className="flex items-center gap-2.5 min-w-0">
                    <Artwork src={track.artworkUri} alt={track.title} className="w-9 h-9 rounded-[6px]" iconSize={14} />
                    <div className="min-w-0">
                      <p className="text-[13.5px] font-semibold truncate text-white">{track.title}</p>
                      <p className="text-[11.5px] truncate text-white/60">{track.artist}</p>
                    </div>
                  </div>
                  <button
                    type="button"
                    onClick={() => setMobileOverlayOpen(false)}
                    className="h-8 px-3 rounded-full bg-white/12 text-[12px] font-medium cursor-pointer lokal-pill-chip"
                  >
                    Player
                  </button>
                </div>
              )}
              <div className="flex-1 min-h-0">{renderRightStageContent()}</div>
            </div>
          )}
        </div>
      </div>

      {/* ===================== HORIZONTAL SCROLLABLE PILL-SHAPED BUTTON STRIP FOOTER ===================== */}
      <footer
        className={`relative z-20 shrink-0 px-4 sm:px-8 py-3.5 border-t border-white/10 transition-opacity duration-300 ${
          isFullscreenCover && clearViewHidden ? 'opacity-0 pointer-events-none' : 'opacity-100'
        }`}
        style={{ background: 'rgba(10, 10, 14, 0.34)', backdropFilter: 'blur(20px)' }}
      >
        <div className="max-w-[1260px] mx-auto flex items-center justify-start sm:justify-center gap-2 overflow-x-auto no-scrollbar py-0.5">
          {footerPills.map((pill) => {
            const Icon = pill.icon;
            return (
              <button
                key={pill.id}
                type="button"
                onClick={pill.onClick}
                className="h-9 px-3.5 rounded-full text-[12.5px] font-medium flex items-center gap-1.5 shrink-0 cursor-pointer border lokal-pill-chip"
                style={
                  pill.active
                    ? {
                        backgroundColor: 'rgba(255,255,255,0.22)',
                        borderColor: 'rgba(255,255,255,0.45)',
                        color: '#FFFFFF',
                      }
                    : {
                        backgroundColor: 'rgba(255,255,255,0.07)',
                        borderColor: 'rgba(255,255,255,0.16)',
                        color: 'rgba(255,255,255,0.82)',
                      }
                }
              >
                <Icon size={14} />
                <span>{pill.label}</span>
                {pill.badge && (
                  <span
                    className="ml-0.5 px-1.5 py-0.5 rounded-full font-mono-tabular text-[10px] leading-none"
                    style={{
                      backgroundColor: 'color-mix(in srgb, var(--accent) 24%, transparent)',
                      color: 'var(--accent)',
                    }}
                  >
                    {pill.badge}
                  </span>
                )}
              </button>
            );
          })}
        </div>
      </footer>

      {/* ===================== MORE (3-DOTS) ACTION SHEET ===================== */}
      {moreMenuOpen && (
        <div
          className="fixed inset-0 z-40 bg-black/55 backdrop-blur-sm flex items-end sm:items-center justify-center p-4"
          onClick={() => setMoreMenuOpen(false)}
        >
          <div
            className="w-full max-w-md rounded-3xl p-5 space-y-3 lokal-glass-strong lokal-sheet-enter"
            style={{ backgroundColor: 'rgba(20, 20, 24, 0.94)', borderColor: 'rgba(255,255,255,0.14)' }}
            onClick={(e) => e.stopPropagation()}
          >
            <div className="flex items-center justify-between pb-3 border-b border-white/10">
              <div className="flex items-center gap-3 min-w-0">
                <Artwork src={track.artworkUri} alt={track.title} className="w-11 h-11 rounded-[8px]" iconSize={16} />
                <div className="min-w-0">
                  <p className="font-display text-[16px] text-white truncate">{track.title}</p>
                  <p className="text-[12px] text-white/60 truncate">{track.artist} · {track.album}</p>
                </div>
              </div>
              <button
                type="button"
                onClick={() => setMoreMenuOpen(false)}
                className="w-8 h-8 rounded-full bg-white/10 flex items-center justify-center cursor-pointer"
              >
                <X size={15} />
              </button>
            </div>

            <div className="divide-y divide-white/8 text-[13.5px]">
              {[
                {
                  icon: Radio,
                  label: 'Start Radio from Track',
                  action: () => {
                    onStartTrackRadio(track);
                    setMoreMenuOpen(false);
                  },
                },
                {
                  icon: ListPlus,
                  label: 'Add to Playlist',
                  action: () => {
                    onAddToPlaylist(track);
                    setMoreMenuOpen(false);
                  },
                },
                {
                  icon: ListMusic,
                  label: 'Play Next in Queue',
                  action: () => {
                    onPlayNextTrack(track);
                    setMoreMenuOpen(false);
                  },
                },
                {
                  icon: Disc3,
                  label: `Go to Album · ${track.album}`,
                  action: () => {
                    setMoreMenuOpen(false);
                    onNavigateToAlbum(track);
                  },
                },
                {
                  icon: User,
                  label: `Go to Artist · ${track.artist}`,
                  action: () => {
                    setMoreMenuOpen(false);
                    onNavigateToArtist(track.artist);
                  },
                },
                {
                  icon: Maximize2,
                  label: playbackSettings.fullscreenCoverMode
                    ? 'Exit Fullscreen Cover Mode'
                    : 'Enter Fullscreen Cover Mode',
                  action: () => {
                    toggleFullscreenCover();
                    setMoreMenuOpen(false);
                  },
                },
                {
                  icon: Palette,
                  label: 'Player Appearance Settings',
                  action: () => {
                    setMoreMenuOpen(false);
                    setAppearanceSheetOpen(true);
                  },
                },
                {
                  icon: Sparkles,
                  label: playbackSettings.perSongDisabledMotionIds.includes(track.id)
                    ? 'Enable Motion Art for This Song'
                    : 'Disable Motion Art for This Song',
                  action: () => {
                    togglePerSongMotion();
                    setMoreMenuOpen(false);
                  },
                },
                {
                  icon: Info,
                  label: 'Song Metadata & File Info',
                  action: () => {
                    setMoreMenuOpen(false);
                    openPanel('info');
                  },
                },
                {
                  icon: Upload,
                  label: 'Import .lrc / .ttml Lyrics',
                  action: () => {
                    setMoreMenuOpen(false);
                    lyricsFileRef.current?.click();
                  },
                },
              ].map((item) => {
                const Icon = item.icon;
                return (
                  <button
                    key={item.label}
                    type="button"
                    onClick={item.action}
                    className="w-full py-3 px-2 flex items-center gap-3 text-left text-white/90 hover:bg-white/8 rounded-lg transition-colors cursor-pointer"
                  >
                    <Icon size={16} className="text-white/65 shrink-0" />
                    <span className="truncate">{item.label}</span>
                  </button>
                );
              })}
            </div>
          </div>
        </div>
      )}

      {/* ===================== PLAYER APPEARANCE QUICK-SHEET (Now Playing Customization) ===================== */}
      {appearanceSheetOpen && (
        <div
          className="fixed inset-0 z-40 bg-black/55 backdrop-blur-sm flex items-end sm:items-center justify-center p-4"
          onClick={() => setAppearanceSheetOpen(false)}
        >
          <div
            className="w-full max-w-lg rounded-3xl p-5 space-y-5 max-h-[85vh] overflow-y-auto no-scrollbar lokal-glass-strong lokal-sheet-enter"
            style={{ backgroundColor: 'rgba(18, 18, 22, 0.95)', borderColor: 'rgba(255,255,255,0.14)' }}
            onClick={(e) => e.stopPropagation()}
          >
            <div className="flex items-center justify-between pb-3 border-b border-white/10">
              <div>
                <h3 className="font-display text-[19px] text-white">Player Appearance</h3>
                <p className="text-[12px] text-white/60">
                  Now Playing artwork style, seekbar, background blur & theme
                </p>
              </div>
              <button
                type="button"
                onClick={() => setAppearanceSheetOpen(false)}
                className="w-8 h-8 rounded-full bg-white/10 flex items-center justify-center cursor-pointer"
              >
                <X size={15} />
              </button>
            </div>

            {/* Artwork Presentation (Album Cover | Rotating CD | Moving Canvas) */}
            <div className="space-y-2">
              <p className="text-[12px] font-medium text-white/60">Artwork Style</p>
              <div className="grid grid-cols-3 gap-2">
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
                    className="h-9 rounded-full text-[12px] font-semibold cursor-pointer lokal-pill-chip"
                    style={
                      playbackSettings.playerArtworkStyle === opt.id
                        ? { backgroundColor: 'var(--accent)', color: 'var(--on-accent)' }
                        : { backgroundColor: 'rgba(255,255,255,0.1)', color: '#FFFFFF' }
                    }
                  >
                    {opt.label}
                  </button>
                ))}
              </div>
            </div>

            {/* Fullscreen Cover + Seekbar Style */}
            <div className="grid grid-cols-1 sm:grid-cols-2 gap-3">
              <button
                type="button"
                onClick={toggleFullscreenCover}
                className="p-3 rounded-2xl text-left flex items-center justify-between border cursor-pointer lokal-pill-chip"
                style={
                  playbackSettings.fullscreenCoverMode
                    ? { backgroundColor: 'rgba(255,255,255,0.16)', borderColor: 'var(--accent)' }
                    : { backgroundColor: 'rgba(255,255,255,0.06)', borderColor: 'rgba(255,255,255,0.12)' }
                }
              >
                <div>
                  <p className="text-[13px] font-semibold text-white">Fullscreen Cover</p>
                  <p className="text-[11px] text-white/55">Or double-click artwork</p>
                </div>
                <span
                  className="text-[11px] font-mono-tabular"
                  style={{ color: playbackSettings.fullscreenCoverMode ? 'var(--accent)' : 'rgba(255,255,255,0.5)' }}
                >
                  {playbackSettings.fullscreenCoverMode ? 'ON' : 'OFF'}
                </span>
              </button>

              <div className="p-3 rounded-2xl border border-white/12 bg-white/6 flex items-center justify-between">
                <div>
                  <p className="text-[13px] font-semibold text-white">Seekbar Style</p>
                  <p className="text-[11px] text-white/55">Waveform or Hairline</p>
                </div>
                <div className="flex gap-1">
                  {(['waveform', 'line'] as const).map((st) => (
                    <button
                      key={st}
                      type="button"
                      onClick={() => onUpdatePlaybackSettings({ seekbarStyle: st })}
                      className="h-7 px-2.5 rounded-full text-[11px] font-medium cursor-pointer"
                      style={
                        playbackSettings.seekbarStyle === st
                          ? { backgroundColor: 'var(--accent)', color: 'var(--on-accent)' }
                          : { backgroundColor: 'rgba(255,255,255,0.1)', color: 'rgba(255,255,255,0.8)' }
                      }
                    >
                      {st === 'waveform' ? 'Wave' : 'Line'}
                    </button>
                  ))}
                </div>
              </div>
            </div>

            {/* Background Blur Intensity & Rendering Budget */}
            <div className="space-y-3 pt-2 border-t border-white/10">
              <div className="space-y-1.5">
                <div className="flex justify-between text-[12px]">
                  <span className="text-white/70">Chromatic Backdrop Intensity</span>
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
                    background: `linear-gradient(to right, var(--accent) ${playbackSettings.backgroundBlurIntensity}%, rgba(255,255,255,0.2) ${playbackSettings.backgroundBlurIntensity}%)`,
                    height: '3px',
                    borderRadius: '999px',
                  }}
                />
              </div>

              <div className="flex items-center justify-between gap-2">
                <span className="text-[12px] text-white/70">Rendering Budget</span>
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
                      className="h-7 px-3 rounded-full text-[11.5px] font-medium capitalize cursor-pointer"
                      style={
                        playbackSettings.renderingBudget === b
                          ? { backgroundColor: 'var(--accent)', color: 'var(--on-accent)' }
                          : { backgroundColor: 'rgba(255,255,255,0.1)', color: 'rgba(255,255,255,0.8)' }
                      }
                    >
                      {b}
                    </button>
                  ))}
                </div>
              </div>
            </div>

            {/* Quick Theme & Accent Swatches */}
            <div className="space-y-2.5 pt-2 border-t border-white/10">
              <p className="text-[12px] font-medium text-white/60">Theme & Accent</p>
              <div className="flex flex-wrap gap-1.5">
                {LOKAL_THEMES.map((t) => (
                  <button
                    key={t.id}
                    type="button"
                    onClick={() => onChangeTheme(t.id)}
                    className="h-7 px-2.5 rounded-full text-[11.5px] font-medium cursor-pointer"
                    style={{
                      backgroundColor: t.bg,
                      color: t.text,
                      border: themeId === t.id ? '1.5px solid var(--accent)' : `1px solid ${t.border2}`,
                    }}
                  >
                    {t.label}
                  </button>
                ))}
              </div>
              <div className="flex flex-wrap gap-1.5 pt-1">
                {LOKAL_ACCENT_PRESETS.map((p) => (
                  <button
                    key={p.name}
                    type="button"
                    onClick={() => onChangeAccent(p.hex)}
                    aria-label={p.name}
                    title={p.name}
                    className="w-6 h-6 rounded-full cursor-pointer transition-transform hover:scale-110"
                    style={{
                      backgroundColor: p.hex,
                      boxShadow:
                        accentHex.toLowerCase() === p.hex.toLowerCase()
                          ? '0 0 0 2px #0A0A0C, 0 0 0 4px #FFFFFF'
                          : 'none',
                    }}
                  />
                ))}
              </div>
            </div>
          </div>
        </div>
      )}
    </div>
  );
};
