import React from 'react';
import { Heart, ListPlus, Play, MoreHorizontal } from 'lucide-react';
import { Track } from '../types/lokal';
import { formatTimeMs, formatTrackSpec } from '../core/lokalCore';
import { Artwork } from './Artwork';

interface TrackRowProps {
  track: Track;
  index?: number;
  isCurrent: boolean;
  isPlaying: boolean;
  showSpec?: boolean;
  onPlay: () => void;
  onToggleLike: () => void;
  onPlayNext?: () => void;
  onAddToPlaylist?: () => void;
}

export const TrackRow: React.FC<TrackRowProps> = ({
  track,
  index,
  isCurrent,
  isPlaying,
  showSpec = true,
  onPlay,
  onToggleLike,
  onPlayNext,
  onAddToPlaylist,
}) => {
  const spec = formatTrackSpec(track);

  return (
    <div
      role="button"
      tabIndex={0}
      onClick={onPlay}
      onKeyDown={(e) => {
        if (e.key === 'Enter' || e.key === ' ') {
          e.preventDefault();
          onPlay();
        }
      }}
      className="group flex items-center gap-3.5 px-3 py-2.5 rounded-2xl transition-colors cursor-pointer select-none min-h-[56px]"
      style={{
        backgroundColor: isCurrent
          ? 'color-mix(in srgb, var(--accent) 10%, transparent)'
          : 'transparent',
      }}
      onMouseEnter={(e) => {
        if (!isCurrent) e.currentTarget.style.backgroundColor = 'var(--hover-tint)';
      }}
      onMouseLeave={(e) => {
        if (!isCurrent) e.currentTarget.style.backgroundColor = 'transparent';
      }}
    >
      {index !== undefined && (
        <div className="w-5 text-center shrink-0">
          {isCurrent && isPlaying ? (
            <div className="flex items-end justify-center gap-[2px] h-3.5">
              <span
                className="w-[2.5px] rounded-full animate-bounce"
                style={{ height: '65%', backgroundColor: 'var(--accent)', animationDuration: '0.75s' }}
              />
              <span
                className="w-[2.5px] rounded-full animate-bounce"
                style={{
                  height: '100%',
                  backgroundColor: 'var(--accent)',
                  animationDuration: '0.95s',
                  animationDelay: '0.15s',
                }}
              />
              <span
                className="w-[2.5px] rounded-full animate-bounce"
                style={{
                  height: '50%',
                  backgroundColor: 'var(--accent)',
                  animationDuration: '0.68s',
                  animationDelay: '0.3s',
                }}
              />
            </div>
          ) : (
            <span
              className="font-mono-tabular text-[12px]"
              style={{ color: isCurrent ? 'var(--accent)' : 'var(--muted2)' }}
            >
              {index + 1}
            </span>
          )}
        </div>
      )}

      <div className="relative shrink-0">
        <Artwork
          src={track.artworkUri}
          alt={track.title}
          seed={track.album}
          className="w-11 h-11 rounded-[10px]"
          iconSize={16}
        />
        <div className="absolute inset-0 rounded-[10px] bg-black/45 opacity-0 group-hover:opacity-100 transition-opacity flex items-center justify-center">
          <Play size={15} className="fill-white text-white ml-0.5" />
        </div>
      </div>

      <div className="min-w-0 flex-1">
        <div className="flex items-center gap-2 min-w-0">
          <p
            className="text-[14.5px] font-medium truncate"
            style={{ color: isCurrent ? 'var(--accent)' : 'var(--text)' }}
          >
            {track.title}
          </p>
          {track.suspectLossless && (
            <span
              className="text-[10px] font-medium shrink-0"
              style={{ color: 'var(--orange)' }}
              title="Spectral cutoff around 16 kHz detected"
            >
              Suspect
            </span>
          )}
        </div>
        <p className="text-[12.5px] truncate mt-0.5" style={{ color: 'var(--muted)' }}>
          <span>{track.artist}</span>
          {showSpec && (
            <>
              <span className="mx-1.5 opacity-45">·</span>
              <span className="font-mono-tabular text-[11.5px] opacity-85">{spec}</span>
            </>
          )}
        </p>
      </div>

      <div className="flex items-center gap-1 shrink-0">
        {onPlayNext && (
          <button
            type="button"
            onClick={(e) => {
              e.stopPropagation();
              onPlayNext();
            }}
            aria-label="Play next"
            title="Play Next"
            className="opacity-0 group-hover:opacity-100 focus-visible:opacity-100 w-9 h-9 rounded-full flex items-center justify-center transition-opacity cursor-pointer"
            style={{ color: 'var(--muted)' }}
          >
            <ListPlus size={16} />
          </button>
        )}

        <button
          type="button"
          onClick={(e) => {
            e.stopPropagation();
            onToggleLike();
          }}
          aria-label={track.liked ? 'Remove from favorites' : 'Add to favorites'}
          className="w-9 h-9 rounded-full flex items-center justify-center transition-transform active:scale-90 cursor-pointer"
          style={{ color: track.liked ? 'var(--accent)' : 'var(--muted2)' }}
        >
          <Heart size={16} className={track.liked ? 'fill-current' : ''} />
        </button>

        {onAddToPlaylist && (
          <button
            type="button"
            onClick={(e) => {
              e.stopPropagation();
              onAddToPlaylist();
            }}
            aria-label="Add to playlist"
            title="Add to playlist"
            className="opacity-0 group-hover:opacity-100 focus-visible:opacity-100 w-9 h-9 rounded-full flex items-center justify-center transition-opacity cursor-pointer"
            style={{ color: 'var(--muted)' }}
          >
            <MoreHorizontal size={16} />
          </button>
        )}

        <span
          className="hidden sm:inline-block font-mono-tabular text-[12px] w-10 text-right"
          style={{ color: 'var(--muted2)' }}
        >
          {formatTimeMs(track.durationMs)}
        </span>
      </div>
    </div>
  );
};
