import React, { useEffect, useRef, useState } from 'react';
import { ChevronLeft, ChevronRight, Play } from 'lucide-react';
import { Track } from '../types/lokal';

export interface CoverFlowAlbum {
  key: string;
  album: string;
  artist: string;
  year: number;
  artworkUri?: string;
  tracks: Track[];
  specSummary: string;
}

interface CoverFlowProps {
  albums: CoverFlowAlbum[];
  onPlayAlbum: (album: CoverFlowAlbum, shuffle?: boolean) => void;
  onSelectAlbum?: (album: CoverFlowAlbum) => void;
  /** Optional flip-to-tracklist interaction directly on the center sleeve */
  compact?: boolean;
}

/**
 * 1:1 Classic Apple iTunes / iPod Cover Flow — completely unboxed, floating directly on the canvas.
 * - Steep ±68° stacked record-crate angles with tight logarithmic shingle spacing
 * - Authentic mirror reflection beneath EVERY sleeve (center and angled)
 * - Direct touch drag, horizontal/vertical wheel flick, keyboard arrows, and classic Apple bottom scrubber bar
 * - Click center sleeve to flip and reveal tracklist (just like classic Apple Cover Flow!) or hit Play
 */
export const CoverFlow: React.FC<CoverFlowProps> = ({
  albums,
  onPlayAlbum,
  onSelectAlbum,
  compact = false,
}) => {
  const [activeIndex, setActiveIndex] = useState(0);
  const [flipped, setFlipped] = useState(false);
  const dragStartX = useRef<number | null>(null);
  const wheelLock = useRef<number>(0);

  useEffect(() => {
    setFlipped(false);
  }, [activeIndex]);

  if (albums.length === 0) return null;
  const safeIndex = Math.min(activeIndex, albums.length - 1);
  const active = albums[safeIndex];

  const goTo = (next: number) => {
    setActiveIndex(Math.max(0, Math.min(albums.length - 1, next)));
  };

  const handleWheel = (e: React.WheelEvent<HTMLDivElement>) => {
    const dominant = Math.abs(e.deltaX) > Math.abs(e.deltaY) ? e.deltaX : e.deltaY;
    if (Math.abs(dominant) < 12) return;
    const now = performance.now();
    if (now - wheelLock.current < 160) return;
    wheelLock.current = now;
    goTo(safeIndex + (dominant > 0 ? 1 : -1));
  };

  const sleeveSize = compact ? 184 : 216;

  return (
    <div
      className="relative w-full select-none outline-none"
      tabIndex={0}
      onWheel={handleWheel}
      onKeyDown={(e) => {
        if (e.key === 'ArrowLeft') {
          e.preventDefault();
          goTo(safeIndex - 1);
        } else if (e.key === 'ArrowRight') {
          e.preventDefault();
          goTo(safeIndex + 1);
        } else if (e.key === 'Enter') {
          e.preventDefault();
          onPlayAlbum(active, false);
        }
      }}
      onPointerDown={(e) => {
        dragStartX.current = e.clientX;
      }}
      onPointerUp={(e) => {
        if (dragStartX.current === null) return;
        const dx = e.clientX - dragStartX.current;
        dragStartX.current = null;
        if (Math.abs(dx) > 32) {
          goTo(safeIndex + (dx < 0 ? 1 : -1));
        }
      }}
    >
      {/* Unboxed Edge-to-Edge 3D Cover Flow Floor Stage */}
      <div
        className="relative w-full overflow-hidden flex items-center justify-center coverflow-stage"
        style={{
          height: compact ? '276px' : '312px',
          maskImage:
            'linear-gradient(to right, transparent 0%, black 7%, black 93%, transparent 100%)',
          WebkitMaskImage:
            'linear-gradient(to right, transparent 0%, black 7%, black 93%, transparent 100%)',
        }}
      >
        {/* Subtle studio specular horizon behind sleeves — zero box border */}
        <div
          className="absolute inset-x-0 bottom-[62px] h-px pointer-events-none"
          style={{
            background:
              'linear-gradient(to right, transparent, var(--border2) 25%, var(--border2) 75%, transparent)',
            opacity: 0.45,
          }}
          aria-hidden="true"
        />

        {/* Ambient artwork luminescence floating naturally on canvas */}
        {active.artworkUri && (
          <img
            src={active.artworkUri}
            alt=""
            aria-hidden="true"
            className="absolute w-[340px] h-[340px] object-cover blur-[110px] opacity-25 pointer-events-none transition-all duration-700"
          />
        )}

        {albums.map((album, idx) => {
          const offset = idx - safeIndex;
          const abs = Math.abs(offset);
          if (abs > 5) return null;

          const isCenter = offset === 0;
          const sign = offset > 0 ? 1 : -1;

          // 1:1 Apple Cover Flow geometry:
          // Center cover forward & flat; immediate neighbors step out cleanly, further covers pack tightly at ±68°
          const translateX = isCenter
            ? 0
            : sign * (sleeveSize * 0.72 + (abs - 1) * (sleeveSize * 0.25));
          const translateZ = isCenter ? 130 : -72 - (abs - 1) * 26;
          const rotateY = isCenter ? (flipped ? 180 : 0) : sign * -68;
          const scale = isCenter ? 1 : Math.max(0.78, 0.88 - (abs - 1) * 0.03);
          const opacity = isCenter ? 1 : Math.max(0.22, 0.88 - (abs - 1) * 0.16);
          const brightness = isCenter ? 1 : Math.max(0.45, 0.78 - (abs - 1) * 0.1);

          return (
            <div
              key={album.key}
              className="coverflow-item absolute cursor-pointer"
              style={{
                width: `${sleeveSize}px`,
                top: compact ? '20px' : '24px',
                transform: `translate3d(${translateX}px, 0px, ${translateZ}px) rotateY(${rotateY}deg) scale(${scale})`,
                zIndex: 50 - abs,
                opacity,
                filter: `brightness(${brightness})`,
              }}
              onClick={() => {
                if (isCenter) {
                  setFlipped((f) => !f);
                } else {
                  goTo(idx);
                }
              }}
              onDoubleClick={() => {
                if (isCenter) onPlayAlbum(album, false);
              }}
            >
              {/* Front Sleeve (crisp Apple 4px authentic LP/CD jacket radius) */}
              <div
                className="relative w-full aspect-square rounded-[5px] overflow-hidden"
                style={{
                  backfaceVisibility: 'hidden',
                  WebkitBackfaceVisibility: 'hidden',
                  boxShadow: isCenter
                    ? '0 22px 48px rgba(0, 0, 0, 0.62), 0 0 0 1px rgba(255,255,255,0.14)'
                    : '0 14px 28px rgba(0, 0, 0, 0.52), 0 0 0 1px rgba(255,255,255,0.08)',
                }}
              >
                {album.artworkUri ? (
                  <img
                    src={album.artworkUri}
                    alt={`${album.album} by ${album.artist}`}
                    draggable={false}
                    className="w-full h-full object-cover block"
                  />
                ) : (
                  <div
                    className="w-full h-full flex items-center justify-center font-display text-[15px] p-4 text-center"
                    style={{ backgroundColor: 'var(--surface2)', color: 'var(--text)' }}
                  >
                    {album.album}
                  </div>
                )}
              </div>

              {/* Back of Center Sleeve (Classic iPod/iTunes Flip-to-Tracklist!) */}
              {isCenter && (
                <div
                  className="absolute inset-0 rounded-[5px] p-3.5 flex flex-col justify-between overflow-hidden"
                  style={{
                    transform: 'rotateY(180deg)',
                    backfaceVisibility: 'hidden',
                    WebkitBackfaceVisibility: 'hidden',
                    backgroundColor: 'var(--surface)',
                    border: '1px solid var(--border2)',
                    boxShadow: '0 22px 48px rgba(0, 0, 0, 0.62)',
                  }}
                  onClick={(e) => e.stopPropagation()}
                >
                  <div className="flex items-center justify-between gap-2 pb-2 border-b" style={{ borderColor: 'var(--border)' }}>
                    <div className="min-w-0">
                      <p className="font-display text-[13.5px] truncate" style={{ color: 'var(--text)' }}>
                        {album.album}
                      </p>
                      <p className="text-[11px] truncate" style={{ color: 'var(--muted)' }}>
                        {album.artist} · {album.year}
                      </p>
                    </div>
                    <button
                      type="button"
                      onClick={() => setFlipped(false)}
                      className="text-[10.5px] font-mono-tabular cursor-pointer shrink-0"
                      style={{ color: 'var(--accent)' }}
                    >
                      Flip
                    </button>
                  </div>

                  <div className="flex-1 overflow-y-auto no-scrollbar py-1.5 space-y-1">
                    {album.tracks.map((tr, tIdx) => (
                      <button
                        key={tr.id}
                        type="button"
                        onClick={() => onPlayAlbum({ ...album, tracks: [tr, ...album.tracks.filter((x) => x.id !== tr.id)] }, false)}
                        className="w-full text-left px-1.5 py-1 rounded flex items-center justify-between gap-2 text-[11.5px] hover:bg-white/8 cursor-pointer"
                        style={{ color: 'var(--text)' }}
                      >
                        <span className="truncate">
                          <span className="font-mono-tabular opacity-50 mr-1.5">{tIdx + 1}.</span>
                          {tr.title}
                        </span>
                        <Play size={10} className="shrink-0 opacity-65" />
                      </button>
                    ))}
                  </div>

                  <button
                    type="button"
                    onClick={() => (onSelectAlbum ? onSelectAlbum(album) : onPlayAlbum(album, false))}
                    className="w-full h-7 rounded text-[11px] font-semibold cursor-pointer"
                    style={{ backgroundColor: 'var(--accent)', color: 'var(--on-accent)' }}
                  >
                    Play Full Album
                  </button>
                </div>
              )}

              {/* Authentic Glossy Floor Reflection directly beneath EVERY sleeve */}
              <div
                className="coverflow-reflection w-full overflow-hidden rounded-[5px] mt-[2px] pointer-events-none"
                style={{ height: `${Math.round(sleeveSize * 0.34)}px` }}
                aria-hidden="true"
              >
                {album.artworkUri && (
                  <img
                    src={album.artworkUri}
                    alt=""
                    draggable={false}
                    className="w-full object-cover block"
                    style={{ height: `${sleeveSize}px`, objectPosition: 'bottom' }}
                  />
                )}
              </div>
            </div>
          );
        })}

        {/* Quiet Edge Navigation Arrows (hover-revealed on desktop) */}
        <button
          type="button"
          onClick={() => goTo(safeIndex - 1)}
          disabled={safeIndex === 0}
          aria-label="Previous album"
          className="hidden sm:flex absolute left-2 top-[44%] -translate-y-1/2 z-50 w-9 h-9 rounded-full items-center justify-center opacity-55 hover:opacity-100 disabled:opacity-10 transition-opacity cursor-pointer"
          style={{ color: 'var(--text)' }}
        >
          <ChevronLeft size={22} />
        </button>
        <button
          type="button"
          onClick={() => goTo(safeIndex + 1)}
          disabled={safeIndex === albums.length - 1}
          aria-label="Next album"
          className="hidden sm:flex absolute right-2 top-[44%] -translate-y-1/2 z-50 w-9 h-9 rounded-full items-center justify-center opacity-55 hover:opacity-100 disabled:opacity-10 transition-opacity cursor-pointer"
          style={{ color: 'var(--text)' }}
        >
          <ChevronRight size={22} />
        </button>
      </div>

      {/* Centered Classic Apple Cover Flow Caption */}
      <div className="flex flex-col items-center text-center -mt-3">
        <div className="max-w-md px-4">
          <button
            type="button"
            onClick={() => (onSelectAlbum ? onSelectAlbum(active) : onPlayAlbum(active, false))}
            className="font-display text-[20px] leading-tight hover:underline cursor-pointer block mx-auto"
            style={{ color: 'var(--text)' }}
          >
            {active.album}
          </button>
          <p className="text-[13px] mt-0.5" style={{ color: 'var(--muted)' }}>
            {active.artist} · {active.year} ·{' '}
            <span className="font-mono-tabular text-[11.5px]">{active.specSummary}</span>
          </p>
        </div>
      </div>
    </div>
  );
};
