import React, { useMemo, useState } from 'react';
import { ChevronRight, Pause, Play, SkipBack, SkipForward, X } from 'lucide-react';
import { Playlist, Track } from '../types/lokal';
import { formatTimeMs } from '../core/lokalCore';
import { Artwork } from './Artwork';

interface ClassipodModalProps {
  tracks: Track[];
  playlists: Playlist[];
  currentTrack: Track | null;
  isPlaying: boolean;
  positionMs: number;
  onPlayTrack: (track: Track, queue?: Track[]) => void;
  onTogglePlayPause: () => void;
  onNext: () => void;
  onPrev: () => void;
  onSmartShuffle: () => void;
  onClose: () => void;
}

type PodScreen = 'menu' | 'songs' | 'albums' | 'playlists' | 'now_playing';

/**
 * Nostalgic tactile Click-Wheel Classipod mode restored from Lokal Mobile.
 * Wired to live audio engine, real library, albums, playlists, and Now Playing LCD screen.
 */
export const ClassipodModal: React.FC<ClassipodModalProps> = ({
  tracks,
  playlists,
  currentTrack,
  isPlaying,
  positionMs,
  onPlayTrack,
  onTogglePlayPause,
  onNext,
  onPrev,
  onSmartShuffle,
  onClose,
}) => {
  const [screen, setScreen] = useState<PodScreen>('menu');
  const [cursor, setCursor] = useState(0);

  const albums = useMemo(() => {
    const map = new Map<string, { album: string; artist: string; tracks: Track[] }>();
    for (const t of tracks) {
      const e = map.get(t.album);
      if (e) e.tracks.push(t);
      else map.set(t.album, { album: t.album, artist: t.artist, tracks: [t] });
    }
    return Array.from(map.values());
  }, [tracks]);

  const menuItems = [
    { id: 'now_playing', label: 'Now Playing' },
    { id: 'songs', label: `Songs (${tracks.length})` },
    { id: 'albums', label: `Albums (${albums.length})` },
    { id: 'playlists', label: `Playlists (${playlists.length})` },
    { id: 'shuffle', label: 'Smart Shuffle All' },
  ];

  const listLength =
    screen === 'menu'
      ? menuItems.length
      : screen === 'songs'
      ? tracks.length
      : screen === 'albums'
      ? albums.length
      : screen === 'playlists'
      ? playlists.length
      : 1;

  const moveCursor = (delta: number) => {
    if (screen === 'now_playing') return;
    setCursor((prev) => (prev + delta + listLength) % Math.max(1, listLength));
  };

  const handleSelect = () => {
    if (screen === 'menu') {
      const chosen = menuItems[cursor];
      if (!chosen) return;
      if (chosen.id === 'shuffle') {
        onSmartShuffle();
        setScreen('now_playing');
      } else {
        setScreen(chosen.id as PodScreen);
        setCursor(0);
      }
    } else if (screen === 'songs') {
      const t = tracks[cursor];
      if (t) {
        onPlayTrack(t, tracks);
        setScreen('now_playing');
      }
    } else if (screen === 'albums') {
      const a = albums[cursor];
      if (a && a.tracks[0]) {
        onPlayTrack(a.tracks[0], a.tracks);
        setScreen('now_playing');
      }
    } else if (screen === 'playlists') {
      const pl = playlists[cursor];
      if (pl) {
        const plTracks = pl.trackIds
          .map((id) => tracks.find((t) => t.id === id))
          .filter((t): t is Track => Boolean(t));
        if (plTracks[0]) {
          onPlayTrack(plTracks[0], plTracks);
          setScreen('now_playing');
        }
      }
    } else {
      onTogglePlayPause();
    }
  };

  const handleMenuBack = () => {
    if (screen === 'menu') {
      onClose();
    } else {
      setScreen('menu');
      setCursor(0);
    }
  };

  const progressPct =
    currentTrack && currentTrack.durationMs > 0
      ? Math.min(100, (positionMs / currentTrack.durationMs) * 100)
      : 0;

  return (
    <div
      className="fixed inset-0 z-50 flex items-center justify-center p-4"
      style={{ backgroundColor: 'rgba(0,0,0,0.78)', backdropFilter: 'blur(14px)' }}
      onClick={onClose}
    >
      <div
        className="relative w-full max-w-[344px] rounded-[38px] p-5 shadow-2xl lokal-sheet-enter select-none"
        style={{
          background: 'linear-gradient(160deg, #27272B 0%, #141417 55%, #0D0D10 100%)',
          border: '1px solid rgba(255,255,255,0.16)',
          boxShadow: '0 32px 80px rgba(0,0,0,0.75), inset 0 1px 0 rgba(255,255,255,0.2)',
        }}
        onClick={(e) => e.stopPropagation()}
      >
        <button
          type="button"
          onClick={onClose}
          aria-label="Exit Classipod"
          className="absolute -top-3 -right-3 w-9 h-9 rounded-full flex items-center justify-center cursor-pointer"
          style={{ backgroundColor: '#1E1E22', border: '1px solid rgba(255,255,255,0.15)', color: '#EDEDED' }}
        >
          <X size={16} />
        </button>

        {/* Classic Crisp LCD Screen */}
        <div
          className="rounded-2xl overflow-hidden h-[228px] flex flex-col"
          style={{
            backgroundColor: '#F4F5F8',
            color: '#121216',
            border: '2px solid #09090B',
            boxShadow: 'inset 0 2px 8px rgba(0,0,0,0.25)',
          }}
        >
          {/* Status bar */}
          <div
            className="h-7 px-3 flex items-center justify-between text-[11px] font-semibold"
            style={{
              background: 'linear-gradient(180deg, #E8EAF0 0%, #D5D8E2 100%)',
              borderBottom: '1px solid #C2C6D2',
            }}
          >
            <span className="truncate">
              {screen === 'menu'
                ? 'Lokal Classipod'
                : screen === 'now_playing'
                ? 'Now Playing'
                : screen.charAt(0).toUpperCase() + screen.slice(1)}
            </span>
            <span className="font-mono-tabular text-[10px]">
              {isPlaying ? '▶ PLAY' : '❚❚ PAUSE'}
            </span>
          </div>

          {/* LCD Body */}
          {screen === 'now_playing' && currentTrack ? (
            <div className="flex-1 p-3.5 flex flex-col justify-between">
              <div className="flex items-center gap-3">
                <Artwork
                  src={currentTrack.artworkUri}
                  alt={currentTrack.title}
                  className="w-20 h-20 rounded-md shadow-md"
                  iconSize={26}
                />
                <div className="min-w-0 flex-1">
                  <p className="text-[14px] font-bold truncate text-[#121216]">{currentTrack.title}</p>
                  <p className="text-[12px] truncate text-[#4D505C] mt-0.5">{currentTrack.artist}</p>
                  <p className="text-[11px] truncate text-[#6F7382]">{currentTrack.album}</p>
                  <p className="font-mono-tabular text-[10px] mt-1.5 text-[#335C9E] font-medium">
                    {currentTrack.codec} · {currentTrack.qualityTier}
                  </p>
                </div>
              </div>

              <div className="space-y-1">
                <div className="h-2.5 rounded-full overflow-hidden bg-[#D5D9E4] border border-[#B8BECE]">
                  <div
                    className="h-full transition-all"
                    style={{
                      width: `${progressPct}%`,
                      background: 'linear-gradient(90deg, #2563EB, #3B82F6)',
                    }}
                  />
                </div>
                <div className="flex justify-between font-mono-tabular text-[10.5px] text-[#4D505C]">
                  <span>{formatTimeMs(positionMs)}</span>
                  <span>-{formatTimeMs(Math.max(0, currentTrack.durationMs - positionMs))}</span>
                </div>
              </div>
            </div>
          ) : (
            <div className="flex-1 overflow-y-auto py-1">
              {(screen === 'menu'
                ? menuItems.map((m) => m.label)
                : screen === 'songs'
                ? tracks.map((t) => `${t.title} — ${t.artist}`)
                : screen === 'albums'
                ? albums.map((a) => `${a.album} — ${a.artist}`)
                : playlists.map((p) => p.name)
              ).map((label, idx) => {
                const selected = idx === cursor;
                return (
                  <button
                    key={`${label}_${idx}`}
                    type="button"
                    onClick={() => {
                      setCursor(idx);
                      setTimeout(handleSelect, 0);
                    }}
                    className="w-full px-3 py-1.5 text-left text-[12.5px] font-semibold flex items-center justify-between cursor-pointer"
                    style={
                      selected
                        ? {
                            background: 'linear-gradient(180deg, #3B82F6 0%, #2563EB 100%)',
                            color: '#FFFFFF',
                          }
                        : { color: '#181A20' }
                    }
                  >
                    <span className="truncate">{label}</span>
                    <ChevronRight size={13} className="shrink-0 opacity-75" />
                  </button>
                );
              })}
            </div>
          )}
        </div>

        {/* Tactile Click Wheel */}
        <div className="mt-6 mb-2 flex items-center justify-center">
          <div
            className="relative w-[208px] h-[208px] rounded-full flex items-center justify-center"
            style={{
              background: 'radial-gradient(circle at 50% 30%, #2C2C32 0%, #1B1B1F 100%)',
              border: '1px solid rgba(255,255,255,0.12)',
              boxShadow: 'inset 0 4px 16px rgba(0,0,0,0.6), 0 8px 24px rgba(0,0,0,0.45)',
            }}
          >
            {/* Top: MENU */}
            <button
              type="button"
              onClick={handleMenuBack}
              className="absolute top-3.5 left-1/2 -translate-x-1/2 px-3 py-1 text-[11px] font-bold tracking-[0.14em] text-white/80 hover:text-white cursor-pointer"
            >
              MENU
            </button>

            {/* Left: Prev / Scroll Up */}
            <button
              type="button"
              onClick={() => (screen === 'now_playing' ? onPrev() : moveCursor(-1))}
              aria-label="Previous or scroll up"
              className="absolute left-4 top-1/2 -translate-y-1/2 w-10 h-10 rounded-full flex items-center justify-center text-white/80 hover:text-white cursor-pointer"
            >
              <SkipBack size={16} />
            </button>

            {/* Right: Next / Scroll Down */}
            <button
              type="button"
              onClick={() => (screen === 'now_playing' ? onNext() : moveCursor(1))}
              aria-label="Next or scroll down"
              className="absolute right-4 top-1/2 -translate-y-1/2 w-10 h-10 rounded-full flex items-center justify-center text-white/80 hover:text-white cursor-pointer"
            >
              <SkipForward size={16} />
            </button>

            {/* Bottom: Play / Pause */}
            <button
              type="button"
              onClick={onTogglePlayPause}
              aria-label="Play or pause"
              className="absolute bottom-3.5 left-1/2 -translate-x-1/2 w-12 h-9 rounded-full flex items-center justify-center text-white/80 hover:text-white cursor-pointer"
            >
              {isPlaying ? <Pause size={15} /> : <Play size={15} className="ml-0.5" />}
            </button>

            {/* Center Select Button */}
            <button
              type="button"
              onClick={handleSelect}
              aria-label="Select"
              className="w-[78px] h-[78px] rounded-full transition-transform active:scale-95 cursor-pointer"
              style={{
                background: 'linear-gradient(145deg, #161619 0%, #242429 100%)',
                border: '1px solid rgba(255,255,255,0.14)',
                boxShadow: 'inset 0 2px 6px rgba(0,0,0,0.7)',
              }}
            />
          </div>
        </div>
      </div>
    </div>
  );
};
