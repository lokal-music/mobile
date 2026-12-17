import React from 'react';
import {
  Heart,
  Home,
  Library,
  Maximize2,
  PanelRight,
  Pause,
  Play,
  Repeat,
  Repeat1,
  Search,
  Shuffle,
  SkipBack,
  SkipForward,
  User,
  Volume2,
} from 'lucide-react';
import { PrimaryTab, RepeatMode, SeekbarStyle, Track } from '../types/lokal';
import { formatTimeMs, formatTrackSpec } from '../core/lokalCore';
import { Artwork } from './Artwork';

interface MobileGlassDockProps {
  activeTab: PrimaryTab;
  currentTrack: Track | null;
  isPlaying: boolean;
  positionMs: number;
  onSelectTab: (tab: PrimaryTab) => void;
  onTogglePlayPause: () => void;
  onNext: () => void;
  onOpenFullPlayer: () => void;
}

/**
 * Apple Music iOS 26 Optical Liquid Glass Mobile Dock:
 * Floating Glass Mini-Player + `Home · Library · You` capsule + separate circular `Search` glass button.
 */
export const MobileGlassDock: React.FC<MobileGlassDockProps> = ({
  activeTab,
  currentTrack,
  isPlaying,
  positionMs,
  onSelectTab,
  onTogglePlayPause,
  onNext,
  onOpenFullPlayer,
}) => {
  const progressPct =
    currentTrack && currentTrack.durationMs > 0
      ? Math.min(100, (positionMs / currentTrack.durationMs) * 100)
      : 0;

  return (
    <div className="fixed bottom-0 inset-x-0 z-30 pointer-events-none px-4 pb-3.5 pt-2 flex flex-col items-center gap-2">
      {currentTrack && (
        <div
          role="button"
          tabIndex={0}
          onClick={onOpenFullPlayer}
          onKeyDown={(e) => {
            if (e.key === 'Enter' || e.key === ' ') {
              e.preventDefault();
              onOpenFullPlayer();
            }
          }}
          className="pointer-events-auto w-full max-w-[440px] rounded-[20px] px-2.5 py-2 lokal-glass relative overflow-hidden cursor-pointer select-none transition-transform active:scale-[0.99]"
        >
          <div className="flex items-center gap-3">
            <Artwork
              src={currentTrack.artworkUri}
              alt={currentTrack.title}
              seed={currentTrack.album}
              className="w-10 h-10 rounded-[10px]"
              iconSize={16}
            />
            <div className="min-w-0 flex-1">
              <p className="text-[13.5px] font-semibold truncate leading-tight" style={{ color: 'var(--text)' }}>
                {currentTrack.title}
              </p>
              <p className="text-[11.5px] truncate mt-0.5" style={{ color: 'var(--muted)' }}>
                {currentTrack.artist} · {currentTrack.codec}
              </p>
            </div>
            <div className="flex items-center gap-0.5 shrink-0">
              <button
                type="button"
                onClick={(e) => {
                  e.stopPropagation();
                  onTogglePlayPause();
                }}
                aria-label={isPlaying ? 'Pause' : 'Play'}
                className="w-10 h-10 rounded-full flex items-center justify-center active:scale-90 transition-transform cursor-pointer"
                style={{ color: 'var(--text)' }}
              >
                {isPlaying ? (
                  <Pause size={19} className="fill-current" />
                ) : (
                  <Play size={19} className="fill-current ml-0.5" />
                )}
              </button>
              <button
                type="button"
                onClick={(e) => {
                  e.stopPropagation();
                  onNext();
                }}
                aria-label="Next track"
                className="w-10 h-10 rounded-full flex items-center justify-center active:scale-90 transition-transform cursor-pointer"
                style={{ color: 'var(--text)' }}
              >
                <SkipForward size={18} className="fill-current" />
              </button>
            </div>
          </div>

          <div className="absolute bottom-0 inset-x-3 h-[2px] rounded-full overflow-hidden bg-white/10">
            <div
              className="h-full rounded-full transition-all duration-150"
              style={{ width: `${progressPct}%`, backgroundColor: 'var(--accent)' }}
            />
          </div>
        </div>
      )}

      <div className="pointer-events-auto w-full max-w-[440px] flex items-center justify-center gap-2.5">
        <nav
          aria-label="Primary navigation"
          className="flex-1 h-[54px] px-1.5 rounded-full lokal-glass-strong flex items-center justify-around"
        >
          {(
            [
              { id: 'home', label: 'Home', icon: Home },
              { id: 'library', label: 'Library', icon: Library },
              { id: 'you', label: 'You', icon: User },
            ] as const
          ).map((item) => {
            const Icon = item.icon;
            const active = activeTab === item.id;
            return (
              <button
                key={item.id}
                type="button"
                onClick={() => onSelectTab(item.id)}
                className="flex-1 h-[42px] rounded-full flex flex-col items-center justify-center gap-0.5 transition-all cursor-pointer"
                style={
                  active
                    ? {
                        backgroundColor: 'color-mix(in srgb, var(--accent) 16%, transparent)',
                        color: 'var(--accent)',
                      }
                    : { color: 'var(--muted)' }
                }
              >
                <Icon size={18} strokeWidth={active ? 2.25 : 1.85} />
                <span className="text-[10px] font-medium leading-none">{item.label}</span>
              </button>
            );
          })}
        </nav>

        <button
          type="button"
          onClick={() => onSelectTab('search')}
          aria-label="Search"
          className="w-[54px] h-[54px] rounded-full lokal-glass-strong flex items-center justify-center shrink-0 transition-transform active:scale-92 cursor-pointer"
          style={{
            color: activeTab === 'search' ? 'var(--accent)' : 'var(--text)',
            borderColor:
              activeTab === 'search'
                ? 'color-mix(in srgb, var(--accent) 55%, transparent)'
                : undefined,
          }}
        >
          <Search size={20} strokeWidth={activeTab === 'search' ? 2.3 : 1.9} />
        </button>
      </div>
    </div>
  );
};

interface TabletFloatingPlayerBarProps {
  currentTrack: Track | null;
  isPlaying: boolean;
  positionMs: number;
  onTogglePlayPause: () => void;
  onPrev: () => void;
  onNext: () => void;
  onToggleLike: (trackId: string) => void;
  onOpenFullPlayer: () => void;
}

/**
 * Dedicated iPad / Lokal Tablet Floating Optical Glass Transport Bar.
 * Centers cleanly along the bottom of the Tablet canvas with full prev/play/next + like + expand to Split-Stage Full Player.
 */
export const TabletFloatingPlayerBar: React.FC<TabletFloatingPlayerBarProps> = ({
  currentTrack,
  isPlaying,
  positionMs,
  onTogglePlayPause,
  onPrev,
  onNext,
  onToggleLike,
  onOpenFullPlayer,
}) => {
  if (!currentTrack) return null;
  const progressPct =
    currentTrack.durationMs > 0
      ? Math.min(100, (positionMs / currentTrack.durationMs) * 100)
      : 0;

  return (
    <div className="fixed bottom-4 left-[92px] right-4 z-30 pointer-events-none flex justify-center">
      <div
        role="button"
        tabIndex={0}
        onClick={onOpenFullPlayer}
        onKeyDown={(e) => {
          if (e.key === 'Enter' || e.key === ' ') {
            e.preventDefault();
            onOpenFullPlayer();
          }
        }}
        className="pointer-events-auto w-full max-w-[700px] h-[66px] px-3.5 rounded-[22px] lokal-glass-strong relative overflow-hidden flex items-center justify-between gap-4 cursor-pointer select-none"
      >
        <div className="flex items-center gap-3 min-w-0 flex-1">
          <Artwork
            src={currentTrack.artworkUri}
            alt={currentTrack.title}
            seed={currentTrack.album}
            className="w-11 h-11 rounded-[10px]"
            iconSize={18}
          />
          <div className="min-w-0">
            <p className="text-[14px] font-semibold truncate" style={{ color: 'var(--text)' }}>
              {currentTrack.title}
            </p>
            <p className="text-[12px] truncate" style={{ color: 'var(--muted)' }}>
              {currentTrack.artist} ·{' '}
              <span className="font-mono-tabular text-[11px]">{formatTrackSpec(currentTrack)}</span>
            </p>
          </div>
        </div>

        <div className="flex items-center gap-1 shrink-0">
          <button
            type="button"
            onClick={(e) => {
              e.stopPropagation();
              onToggleLike(currentTrack.id);
            }}
            aria-label="Favorite track"
            className="w-10 h-10 rounded-full flex items-center justify-center cursor-pointer"
            style={{ color: currentTrack.liked ? 'var(--accent)' : 'var(--muted)' }}
          >
            <Heart size={16} className={currentTrack.liked ? 'fill-current' : ''} />
          </button>
          <button
            type="button"
            onClick={(e) => {
              e.stopPropagation();
              onPrev();
            }}
            aria-label="Previous"
            className="w-10 h-10 rounded-full flex items-center justify-center cursor-pointer"
            style={{ color: 'var(--text)' }}
          >
            <SkipBack size={18} className="fill-current" />
          </button>
          <button
            type="button"
            onClick={(e) => {
              e.stopPropagation();
              onTogglePlayPause();
            }}
            aria-label={isPlaying ? 'Pause' : 'Play'}
            className="w-11 h-11 rounded-full flex items-center justify-center cursor-pointer transition-transform active:scale-92"
            style={{ backgroundColor: 'var(--accent)', color: 'var(--on-accent)' }}
          >
            {isPlaying ? (
              <Pause size={18} className="fill-current" />
            ) : (
              <Play size={18} className="fill-current ml-0.5" />
            )}
          </button>
          <button
            type="button"
            onClick={(e) => {
              e.stopPropagation();
              onNext();
            }}
            aria-label="Next"
            className="w-10 h-10 rounded-full flex items-center justify-center cursor-pointer"
            style={{ color: 'var(--text)' }}
          >
            <SkipForward size={18} className="fill-current" />
          </button>
          <button
            type="button"
            onClick={(e) => {
              e.stopPropagation();
              onOpenFullPlayer();
            }}
            aria-label="Open Tablet Split-Stage Player"
            className="w-10 h-10 rounded-full flex items-center justify-center cursor-pointer"
            style={{ color: 'var(--muted)' }}
          >
            <Maximize2 size={15} />
          </button>
        </div>

        <div className="absolute bottom-0 inset-x-4 h-[2px] rounded-full overflow-hidden bg-white/10">
          <div
            className="h-full rounded-full transition-all duration-150"
            style={{ width: `${progressPct}%`, backgroundColor: 'var(--accent)' }}
          />
        </div>
      </div>
    </div>
  );
};

interface DesktopPlayerBarProps {
  currentTrack: Track | null;
  isPlaying: boolean;
  positionMs: number;
  shuffle: boolean;
  repeatMode: RepeatMode;
  volume: number;
  seekbarStyle: SeekbarStyle;
  rightPanelOpen: boolean;
  onTogglePlayPause: () => void;
  onNext: () => void;
  onPrev: () => void;
  onSeek: (ms: number) => void;
  onToggleShuffle: () => void;
  onCycleRepeat: () => void;
  onToggleLike: (trackId: string) => void;
  onChangeVolume: (v: number) => void;
  onToggleRightPanel: () => void;
  onOpenFullPlayer: () => void;
}

/**
 * Full-width Precision Horizontal Desktop Player Footer Bar.
 */
export const DesktopPlayerBar: React.FC<DesktopPlayerBarProps> = ({
  currentTrack,
  isPlaying,
  positionMs,
  shuffle,
  repeatMode,
  volume,
  seekbarStyle,
  rightPanelOpen,
  onTogglePlayPause,
  onNext,
  onPrev,
  onSeek,
  onToggleShuffle,
  onCycleRepeat,
  onToggleLike,
  onChangeVolume,
  onToggleRightPanel,
  onOpenFullPlayer,
}) => {
  if (!currentTrack) return null;
  const progressRatio =
    currentTrack.durationMs > 0 ? Math.min(1, positionMs / currentTrack.durationMs) : 0;

  return (
    <div
      className="h-[74px] px-5 shrink-0 select-none flex items-center justify-between gap-5"
      style={{
        backgroundColor: 'var(--surface)',
        borderTop: '1px solid var(--border)',
      }}
    >
      {/* Left: Track Info + Heart */}
      <div className="flex items-center gap-3 w-[28%] min-w-[200px]">
        <button
          type="button"
          onClick={onOpenFullPlayer}
          className="shrink-0 cursor-pointer transition-transform hover:scale-[1.03]"
          aria-label="Expand Full Player"
        >
          <Artwork
            src={currentTrack.artworkUri}
            alt={currentTrack.title}
            seed={currentTrack.album}
            className="w-11 h-11 rounded-[8px]"
            iconSize={16}
          />
        </button>
        <div className="min-w-0 flex-1">
          <button
            type="button"
            onClick={onOpenFullPlayer}
            className="text-left text-[13.5px] font-semibold truncate block max-w-full hover:underline cursor-pointer"
            style={{ color: 'var(--text)' }}
          >
            {currentTrack.title}
          </button>
          <p className="text-[12px] truncate" style={{ color: 'var(--muted)' }}>
            {currentTrack.artist} ·{' '}
            <span className="font-mono-tabular text-[11px]">{formatTrackSpec(currentTrack)}</span>
          </p>
        </div>
        <button
          type="button"
          onClick={() => onToggleLike(currentTrack.id)}
          aria-label="Favorite track"
          className="w-8 h-8 rounded-full flex items-center justify-center shrink-0 cursor-pointer"
          style={{ color: currentTrack.liked ? 'var(--accent)' : 'var(--muted)' }}
        >
          <Heart size={15} className={currentTrack.liked ? 'fill-current' : ''} />
        </button>
      </div>

      {/* Center: Transport + Scrubber */}
      <div className="flex-1 max-w-[560px] flex flex-col items-center gap-1">
        <div className="flex items-center gap-3">
          <button
            type="button"
            onClick={onToggleShuffle}
            aria-label="Smart Shuffle"
            className="w-7 h-7 rounded-full flex items-center justify-center cursor-pointer"
            style={{ color: shuffle ? 'var(--accent)' : 'var(--muted)' }}
          >
            <Shuffle size={14} />
          </button>
          <button
            type="button"
            onClick={onPrev}
            aria-label="Previous"
            className="w-8 h-8 rounded-full flex items-center justify-center cursor-pointer"
            style={{ color: 'var(--text)' }}
          >
            <SkipBack size={17} className="fill-current" />
          </button>
          <button
            type="button"
            onClick={onTogglePlayPause}
            aria-label={isPlaying ? 'Pause' : 'Play'}
            className="w-8 h-8 rounded-full flex items-center justify-center cursor-pointer transition-transform active:scale-92"
            style={{ backgroundColor: 'var(--accent)', color: 'var(--on-accent)' }}
          >
            {isPlaying ? (
              <Pause size={15} className="fill-current" />
            ) : (
              <Play size={15} className="fill-current ml-0.5" />
            )}
          </button>
          <button
            type="button"
            onClick={onNext}
            aria-label="Next"
            className="w-8 h-8 rounded-full flex items-center justify-center cursor-pointer"
            style={{ color: 'var(--text)' }}
          >
            <SkipForward size={17} className="fill-current" />
          </button>
          <button
            type="button"
            onClick={onCycleRepeat}
            aria-label="Repeat"
            className="w-7 h-7 rounded-full flex items-center justify-center cursor-pointer"
            style={{ color: repeatMode !== 'off' ? 'var(--accent)' : 'var(--muted)' }}
          >
            {repeatMode === 'one' ? <Repeat1 size={14} /> : <Repeat size={14} />}
          </button>
        </div>

        <div className="w-full flex items-center gap-2.5">
          <span className="font-mono-tabular text-[10.5px] w-8 text-right" style={{ color: 'var(--muted)' }}>
            {formatTimeMs(positionMs)}
          </span>

          {seekbarStyle === 'waveform' ? (
            <div
              className="flex-1 h-4 flex items-center gap-[2px] cursor-pointer"
              onClick={(e) => {
                const rect = e.currentTarget.getBoundingClientRect();
                const ratio = Math.max(0, Math.min(1, (e.clientX - rect.left) / rect.width));
                onSeek(Math.round(ratio * currentTrack.durationMs));
              }}
            >
              {currentTrack.waveformPeaks.map((pk, idx) => {
                const played = idx / currentTrack.waveformPeaks.length <= progressRatio;
                return (
                  <span
                    key={idx}
                    className="flex-1 rounded-full"
                    style={{
                      height: `${Math.max(20, Math.round(pk * 100))}%`,
                      backgroundColor: played ? 'var(--accent)' : 'var(--border2)',
                    }}
                  />
                );
              })}
            </div>
          ) : (
            <input
              type="range"
              min={0}
              max={Math.max(1, currentTrack.durationMs)}
              value={positionMs}
              onChange={(e) => onSeek(Number(e.target.value))}
              className="flex-1 lokal-slider"
              style={{
                background: `linear-gradient(to right, var(--accent) ${progressRatio * 100}%, var(--border2) ${progressRatio * 100}%)`,
                height: '3px',
                borderRadius: '999px',
              }}
            />
          )}

          <span className="font-mono-tabular text-[10.5px] w-8" style={{ color: 'var(--muted)' }}>
            {formatTimeMs(currentTrack.durationMs)}
          </span>
        </div>
      </div>

      {/* Right: Volume + Side Panel + Full Player */}
      <div className="flex items-center justify-end gap-2.5 w-[24%] min-w-[175px]">
        <Volume2 size={14} style={{ color: 'var(--muted)' }} className="shrink-0" />
        <input
          type="range"
          min={0}
          max={1}
          step={0.01}
          value={volume}
          onChange={(e) => onChangeVolume(Number(e.target.value))}
          aria-label="Volume"
          className="w-24 lokal-slider"
          style={{
            background: `linear-gradient(to right, var(--text) ${volume * 100}%, var(--border2) ${volume * 100}%)`,
            height: '3px',
            borderRadius: '999px',
          }}
        />
        <button
          type="button"
          onClick={onToggleRightPanel}
          aria-label="Toggle Now Playing side panel"
          title="Now Playing & Lyrics Panel"
          className="w-8 h-8 rounded-full flex items-center justify-center cursor-pointer transition-colors"
          style={{
            color: rightPanelOpen ? 'var(--accent)' : 'var(--muted)',
          }}
        >
          <PanelRight size={16} />
        </button>
        <button
          type="button"
          onClick={onOpenFullPlayer}
          aria-label="Open Full Player"
          title="Full-Screen Player"
          className="w-8 h-8 rounded-full flex items-center justify-center cursor-pointer"
          style={{ color: 'var(--muted)' }}
        >
          <Maximize2 size={14} />
        </button>
      </div>
    </div>
  );
};
