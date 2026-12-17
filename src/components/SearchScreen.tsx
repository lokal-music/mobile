import React, { useMemo, useState } from 'react';
import {
  CheckCircle2,
  Download,
  Globe,
  Link2,
  Music2,
  Play,
  Quote,
  Search,
  Server,
  X,
} from 'lucide-react';
import { DownloadJob, OnlineCatalogItem, Track } from '../types/lokal';
import { formatTimeMs } from '../core/lokalCore';
import { Artwork } from './Artwork';
import { TrackRow } from './TrackRow';

type SearchScope = 'all' | 'library' | 'lyrics' | 'online' | 'soulseek' | 'addons';

interface SearchScreenProps {
  tracks: Track[];
  currentTrack: Track | null;
  isPlaying: boolean;
  onlineCatalog: OnlineCatalogItem[];
  downloadJobs: DownloadJob[];
  onPlayTrack: (track: Track, queue?: Track[]) => void;
  onPlayTrackAtTime: (track: Track, positionMs: number) => void;
  onPlayNext: (track: Track) => void;
  onToggleLike: (trackId: string) => void;
  onStreamOnlineItem: (item: OnlineCatalogItem) => void;
  onDownloadOnlineItem: (item: OnlineCatalogItem) => void;
  onImportUrlLink: (url: string) => void;
  onOpenAddToPlaylist: (track: Track) => void;
}

export const SearchScreen: React.FC<SearchScreenProps> = ({
  tracks,
  currentTrack,
  isPlaying,
  onlineCatalog,
  downloadJobs,
  onPlayTrack,
  onPlayTrackAtTime,
  onPlayNext,
  onToggleLike,
  onStreamOnlineItem,
  onDownloadOnlineItem,
  onImportUrlLink,
  onOpenAddToPlaylist,
}) => {
  const [query, setQuery] = useState('');
  const [scope, setScope] = useState<SearchScope>('all');
  const [linkInput, setLinkInput] = useState('');
  const [showDownloads, setShowDownloads] = useState(false);

  const q = query.trim().toLowerCase();

  const matchedTracks = useMemo(() => {
    if (!q) return tracks.slice(0, 6);
    return tracks.filter(
      (t) =>
        t.title.toLowerCase().includes(q) ||
        t.artist.toLowerCase().includes(q) ||
        t.album.toLowerCase().includes(q) ||
        t.genre.toLowerCase().includes(q)
    );
  }, [tracks, q]);

  const matchedLyrics = useMemo(() => {
    const results: { track: Track; lineText: string; startMs: number }[] = [];
    for (const t of tracks) {
      if (!t.lyrics) continue;
      for (const line of t.lyrics.lines) {
        if (!q || line.text.toLowerCase().includes(q)) {
          results.push({ track: t, lineText: line.text, startMs: line.startMs });
          if (results.length >= 10) return results;
        }
      }
    }
    return results;
  }, [tracks, q]);

  const matchedOnline = useMemo(() => {
    return onlineCatalog.filter((item) => {
      const matchesScope =
        scope === 'all' ||
        scope === 'online' ||
        (scope === 'soulseek' && item.source === 'Soulseek') ||
        (scope === 'addons' && item.source === 'HTTP Lossless Add-on');
      if (!matchesScope) return false;
      if (!q) return true;
      return (
        item.title.toLowerCase().includes(q) ||
        item.artist.toLowerCase().includes(q) ||
        item.album.toLowerCase().includes(q) ||
        item.source.toLowerCase().includes(q)
      );
    });
  }, [onlineCatalog, q, scope]);

  const activeDownloadsCount = downloadJobs.filter((j) => j.status === 'downloading').length;

  return (
    <div className="space-y-6 pb-8 lokal-view-enter">
      {/* Header */}
      <header className="flex flex-col sm:flex-row sm:items-end justify-between gap-4">
        <div>
          <p className="text-[12.5px] font-medium" style={{ color: 'var(--muted)' }}>
            Unified Local & Online Index
          </p>
          <h1 className="font-display text-[30px] sm:text-[34px] leading-tight mt-0.5" style={{ color: 'var(--text)' }}>
            Search
          </h1>
        </div>

        <button
          type="button"
          onClick={() => setShowDownloads((v) => !v)}
          className="h-10 px-4 rounded-full text-[13px] font-medium flex items-center gap-2 self-start sm:self-auto cursor-pointer"
          style={{
            backgroundColor: 'var(--surface)',
            border: '1px solid var(--border)',
            color: 'var(--text)',
          }}
        >
          <Download size={15} style={{ color: activeDownloadsCount > 0 ? 'var(--accent)' : 'var(--muted)' }} />
          Download Activity
          {downloadJobs.length > 0 && (
            <span className="font-mono-tabular text-[11.5px]" style={{ color: 'var(--accent)' }}>
              ({downloadJobs.length})
            </span>
          )}
        </button>
      </header>

      {/* Main Search Bar */}
      <div className="grid grid-cols-1 lg:grid-cols-3 gap-3">
        <div
          className="lg:col-span-2 flex items-center gap-3 px-4 h-12 rounded-2xl"
          style={{
            backgroundColor: 'var(--surface)',
            border: '1px solid var(--border2)',
          }}
        >
          <Search size={18} style={{ color: 'var(--muted)' }} />
          <input
            type="text"
            value={query}
            onChange={(e) => setQuery(e.target.value)}
            placeholder="Search tracks, artists, lyrics lines, Soulseek P2P, YouTube Music, Add-ons…"
            className="flex-1 bg-transparent text-[14.5px] outline-none"
            style={{ color: 'var(--text)' }}
          />
          {query && (
            <button
              type="button"
              onClick={() => setQuery('')}
              aria-label="Clear search"
              className="w-7 h-7 rounded-full flex items-center justify-center cursor-pointer"
              style={{ color: 'var(--muted)' }}
            >
              <X size={15} />
            </button>
          )}
        </div>

        {/* Paste URL Link Importer */}
        <form
          onSubmit={(e) => {
            e.preventDefault();
            if (!linkInput.trim()) return;
            onImportUrlLink(linkInput.trim());
            setLinkInput('');
          }}
          className="flex items-center gap-2 px-3.5 h-12 rounded-2xl"
          style={{
            backgroundColor: 'var(--surface)',
            border: '1px solid var(--border)',
          }}
        >
          <Link2 size={16} style={{ color: 'var(--muted)' }} />
          <input
            type="url"
            value={linkInput}
            onChange={(e) => setLinkInput(e.target.value)}
            placeholder="Paste Spotify, Apple, YTM URL…"
            className="flex-1 min-w-0 bg-transparent text-[13px] outline-none"
            style={{ color: 'var(--text)' }}
          />
          <button
            type="submit"
            className="h-8 px-3 rounded-full text-[12px] font-semibold shrink-0 cursor-pointer"
            style={{
              backgroundColor: 'var(--accent)',
              color: 'var(--on-accent)',
            }}
          >
            Import
          </button>
        </form>
      </div>

      {/* Scope Tabs */}
      <div className="flex items-center gap-2 overflow-x-auto no-scrollbar pb-1">
        {(
          [
            { id: 'all', label: 'All Sources' },
            { id: 'library', label: 'Local Library' },
            { id: 'lyrics', label: 'Lyrics Snippets' },
            { id: 'online', label: 'YouTube & SoundCloud' },
            { id: 'soulseek', label: 'Soulseek P2P' },
            { id: 'addons', label: 'HTTP Lossless Add-ons' },
          ] as const
        ).map((tab) => {
          const active = scope === tab.id;
          return (
            <button
              key={tab.id}
              type="button"
              onClick={() => setScope(tab.id)}
              className="h-9 px-4 rounded-full text-[13px] font-medium whitespace-nowrap transition-colors cursor-pointer"
              style={
                active
                  ? { backgroundColor: 'var(--accent)', color: 'var(--on-accent)' }
                  : {
                      backgroundColor: 'var(--surface)',
                      border: '1px solid var(--border)',
                      color: 'var(--muted)',
                    }
              }
            >
              {tab.label}
            </button>
          );
        })}
      </div>

      {/* Download Activity Panel */}
      {showDownloads && (
        <section className="rounded-2xl p-4 lokal-surface space-y-3 lokal-view-enter">
          <div className="flex items-center justify-between">
            <h2 className="font-display text-[16px]" style={{ color: 'var(--text)' }}>
              Download Activity
            </h2>
            <button
              type="button"
              onClick={() => setShowDownloads(false)}
              className="text-[12px] cursor-pointer"
              style={{ color: 'var(--muted)' }}
            >
              Hide
            </button>
          </div>
          {downloadJobs.length === 0 ? (
            <p className="text-[13px]" style={{ color: 'var(--muted)' }}>
              No active transfers. Download any track from Soulseek, HTTP Lossless Add-ons, YouTube Music, or SoundCloud to save it into your local library.
            </p>
          ) : (
            <div className="space-y-2.5">
              {downloadJobs.map((job) => (
                <div
                  key={job.id}
                  className="p-3 rounded-xl flex items-center gap-3"
                  style={{ backgroundColor: 'var(--surface2)', border: '1px solid var(--border)' }}
                >
                  <div className="min-w-0 flex-1">
                    <div className="flex items-center justify-between gap-2">
                      <p className="text-[13.5px] font-medium truncate" style={{ color: 'var(--text)' }}>
                        {job.title}
                      </p>
                      <span className="font-mono-tabular text-[11.5px] shrink-0" style={{ color: job.status === 'completed' ? 'var(--green)' : 'var(--accent)' }}>
                        {job.status === 'completed' ? 'Saved to Library' : `${job.progress}%`}
                      </span>
                    </div>
                    <p className="text-[12px] truncate" style={{ color: 'var(--muted)' }}>
                      {job.artist} · {job.source} · {job.format}
                    </p>
                    <div className="h-1 rounded-full mt-2 overflow-hidden" style={{ backgroundColor: 'var(--border)' }}>
                      <div
                        className="h-full rounded-full transition-all duration-300"
                        style={{
                          width: `${job.progress}%`,
                          backgroundColor: job.status === 'completed' ? 'var(--green)' : 'var(--accent)',
                        }}
                      />
                    </div>
                  </div>
                  {job.status === 'completed' && (
                    <CheckCircle2 size={18} style={{ color: 'var(--green)' }} className="shrink-0" />
                  )}
                </div>
              ))}
            </div>
          )}
        </section>
      )}

      {/* Local Library Matches */}
      {(scope === 'all' || scope === 'library') && (
        <section className="space-y-2.5">
          <div className="flex items-center justify-between">
            <h2 className="font-display text-[18px] flex items-center gap-2" style={{ color: 'var(--text)' }}>
              <Music2 size={16} style={{ color: 'var(--muted)' }} />
              Local Library ({matchedTracks.length})
            </h2>
          </div>
          {matchedTracks.length === 0 ? (
            <p className="text-[13px] py-4" style={{ color: 'var(--muted)' }}>
              No local library matches for “{query}”.
            </p>
          ) : (
            <div className="rounded-2xl p-1.5 lokal-surface">
              {matchedTracks.map((track) => (
                <TrackRow
                  key={track.id}
                  track={track}
                  isCurrent={currentTrack?.id === track.id}
                  isPlaying={isPlaying}
                  onPlay={() => onPlayTrack(track, matchedTracks)}
                  onToggleLike={() => onToggleLike(track.id)}
                  onPlayNext={() => onPlayNext(track)}
                  onAddToPlaylist={() => onOpenAddToPlaylist(track)}
                />
              ))}
            </div>
          )}
        </section>
      )}

      {/* Lyrics Snippet Matches */}
      {(scope === 'all' || scope === 'lyrics') && matchedLyrics.length > 0 && (
        <section className="space-y-2.5">
          <h2 className="font-display text-[18px] flex items-center gap-2" style={{ color: 'var(--text)' }}>
            <Quote size={16} style={{ color: 'var(--muted)' }} />
            Synced Lyrics Matches
          </h2>
          <div className="grid grid-cols-1 md:grid-cols-2 gap-2.5">
            {matchedLyrics.slice(0, scope === 'lyrics' ? 10 : 4).map((m, i) => (
              <button
                key={`${m.track.id}_${m.startMs}_${i}`}
                type="button"
                onClick={() => onPlayTrackAtTime(m.track, m.startMs)}
                className="text-left p-3.5 rounded-2xl lokal-card-interactive flex items-center gap-3 cursor-pointer"
              >
                <Artwork src={m.track.artworkUri} alt={m.track.title} className="w-11 h-11 rounded-lg" iconSize={16} />
                <div className="min-w-0 flex-1">
                  <p className="text-[13.5px] font-medium truncate" style={{ color: 'var(--text)' }}>
                    “{m.lineText}”
                  </p>
                  <p className="text-[12px] truncate mt-0.5" style={{ color: 'var(--muted)' }}>
                    {m.track.title} · {m.track.artist} ·{' '}
                    <span className="font-mono-tabular">{formatTimeMs(m.startMs)}</span>
                  </p>
                </div>
              </button>
            ))}
          </div>
        </section>
      )}

      {/* Online Sources / Soulseek P2P / HTTP Lossless Add-ons */}
      {(scope === 'all' || scope === 'online' || scope === 'soulseek' || scope === 'addons') && (
        <section className="space-y-2.5">
          <div className="flex items-center justify-between">
            <h2 className="font-display text-[18px] flex items-center gap-2" style={{ color: 'var(--text)' }}>
              {scope === 'soulseek' ? (
                <Server size={16} style={{ color: 'var(--muted)' }} />
              ) : (
                <Globe size={16} style={{ color: 'var(--muted)' }} />
              )}
              Online, Soulseek & Lossless Add-ons ({matchedOnline.length})
            </h2>
          </div>

          <div className="rounded-2xl divide-y lokal-surface" style={{ borderColor: 'var(--border)' }}>
            {matchedOnline.map((item) => {
              const spec =
                item.sampleRateHz && item.bitDepth
                  ? `${item.codec} ${(item.sampleRateHz / 1000).toFixed(1)}kHz/${item.bitDepth}-bit`
                  : `${item.codec} ${item.bitrateKbps ?? 256} kbps`;
              return (
                <div
                  key={item.id}
                  className="p-3.5 flex flex-col sm:flex-row sm:items-center justify-between gap-3"
                  style={{ borderColor: 'var(--border)' }}
                >
                  <div className="flex items-center gap-3.5 min-w-0">
                    <Artwork
                      src={item.artworkUri}
                      alt={item.title}
                      className="w-12 h-12 rounded-xl"
                      iconSize={18}
                    />
                    <div className="min-w-0">
                      <p className="text-[14.5px] font-medium truncate" style={{ color: 'var(--text)' }}>
                        {item.title}
                      </p>
                      <p className="text-[12.5px] truncate mt-0.5" style={{ color: 'var(--muted)' }}>
                        {item.artist} · {item.source} ·{' '}
                        <span className="font-mono-tabular text-[11.5px]">{spec}</span>
                      </p>
                      {item.peerSpeed && (
                        <p className="font-mono-tabular text-[11px] mt-0.5" style={{ color: 'var(--muted2)' }}>
                          P2P Peer · {item.peerSpeed}
                        </p>
                      )}
                    </div>
                  </div>

                  <div className="flex items-center gap-2 shrink-0">
                    <button
                      type="button"
                      onClick={() => onStreamOnlineItem(item)}
                      className="h-9 px-3.5 rounded-full text-[12.5px] font-semibold flex items-center gap-1.5 cursor-pointer"
                      style={{ backgroundColor: 'var(--accent)', color: 'var(--on-accent)' }}
                    >
                      <Play size={13} className="fill-current" />
                      Stream
                    </button>
                    <button
                      type="button"
                      onClick={() => {
                        onDownloadOnlineItem(item);
                        setShowDownloads(true);
                      }}
                      className="h-9 px-3.5 rounded-full text-[12.5px] font-medium flex items-center gap-1.5 cursor-pointer"
                      style={{
                        backgroundColor: 'var(--surface2)',
                        border: '1px solid var(--border)',
                        color: 'var(--text)',
                      }}
                    >
                      <Download size={13} />
                      Download
                    </button>
                  </div>
                </div>
              );
            })}
          </div>
        </section>
      )}
    </div>
  );
};
