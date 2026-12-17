import React, { useEffect, useMemo, useRef, useState } from 'react';
import {
  AlertTriangle,
  CheckCircle2,
  Disc3,
  Film,
  Folder,
  FolderPlus,
  Heart,
  LayoutGrid,
  Link2,
  ListMusic,
  Play,
  Plus,
  Radio,
  RefreshCw,
  Server,
  Settings,
  Shuffle,
  Sparkles,
  UserCheck,
  UserPlus,
  X,
} from 'lucide-react';
import {
  LibrarySection,
  NetworkServer,
  Playlist,
  RadioStation,
  Track,
} from '../types/lokal';
import { SMART_PLAYLISTS } from '../core/demoLibrary';
import { formatTimeMs, formatTrackSpec } from '../core/lokalCore';
import { Artwork } from './Artwork';
import { CoverFlow, CoverFlowAlbum } from './CoverFlow';
import { TrackRow } from './TrackRow';

type QualityAuditFilter = 'all' | 'Hi-Res Lossless' | 'Lossless' | 'High' | 'Standard' | 'suspect';

interface LibraryScreenProps {
  section: LibrarySection;
  initialPlaylistId?: string | null;
  initialAlbumKey?: string | null;
  initialArtistName?: string | null;
  onChangeSection: (s: LibrarySection) => void;
  tracks: Track[];
  scanProgress?: { scanned: number; total: number } | null;
  playlists: Playlist[];
  radioStations: RadioStation[];
  networkServers: NetworkServer[];
  followedArtists: string[];
  currentTrack: Track | null;
  isPlaying: boolean;
  onPlayTrack: (track: Track, queue?: Track[]) => void;
  onPlayTrackVideo: (track: Track, queue?: Track[]) => void;
  onPlayNext: (track: Track) => void;
  onToggleLike: (trackId: string) => void;
  onSmartShuffle: (pool?: Track[]) => void;
  onImportFiles: () => void;
  onImportFolder: () => void;
  onOpenSettings: (category?: 'appearance' | 'library' | 'accounts') => void;
  onCreatePlaylist: (name: string, description: string, trackIds: string[]) => void;
  onLinkPlaylist: (
    provider: 'Spotify' | 'Apple Music' | 'Tidal' | 'Qobuz' | 'YouTube Music',
    url: string,
    name: string
  ) => void;
  onResyncLinkedPlaylist: (playlistId: string) => void;
  onPlayRadioStation: (station: RadioStation) => void;
  onToggleFavoriteRadio: (stationId: string) => void;
  onAddRadioStation: (name: string, genre: string, codec: string) => void;
  onToggleFollowArtist: (artist: string) => void;
  onOpenClassipod: () => void;
  onOpenAddToPlaylist: (track: Track) => void;
  onSyncNetworkServer: (serverId: string) => void;
}

const SECTION_TABS: { id: LibrarySection; label: string }[] = [
  { id: 'albums', label: 'Albums' },
  { id: 'songs', label: 'Songs' },
  { id: 'artists', label: 'Artists' },
  { id: 'genres', label: 'Genres' },
  { id: 'folders', label: 'Folders & NAS' },
  { id: 'playlists', label: 'Playlists' },
  { id: 'radio', label: 'Radio' },
  { id: 'videos', label: 'Videos' },
];

export const LibraryScreen: React.FC<LibraryScreenProps> = ({
  section,
  initialPlaylistId,
  initialAlbumKey,
  initialArtistName,
  onChangeSection,
  tracks,
  scanProgress,
  playlists,
  radioStations,
  networkServers,
  followedArtists,
  currentTrack,
  isPlaying,
  onPlayTrack,
  onPlayTrackVideo,
  onPlayNext,
  onToggleLike,
  onSmartShuffle,
  onImportFiles,
  onImportFolder,
  onOpenSettings,
  onCreatePlaylist,
  onLinkPlaylist,
  onResyncLinkedPlaylist,
  onPlayRadioStation,
  onToggleFavoriteRadio,
  onAddRadioStation,
  onToggleFollowArtist,
  onOpenClassipod,
  onOpenAddToPlaylist,
  onSyncNetworkServer,
}) => {
  const [albumViewMode, setAlbumViewMode] = useState<'grid' | 'coverflow'>('grid');
  const [selectedAlbumKey, setSelectedAlbumKey] = useState<string | null>(initialAlbumKey ?? null);
  const [selectedArtist, setSelectedArtist] = useState<string | null>(initialArtistName ?? null);
  const [selectedPlaylistId, setSelectedPlaylistId] = useState<string | null>(
    initialPlaylistId ?? null
  );
  const [qualityFilter, setQualityFilter] = useState<QualityAuditFilter>('all');
  const [songSearch, setSongSearch] = useState('');
  const [visibleSongLimit, setVisibleSongLimit] = useState(250);
  const [showCreateModal, setShowCreateModal] = useState<'playlist' | 'link' | 'radio' | null>(null);

  const [newPlName, setNewPlName] = useState('');
  const [newPlDesc, setNewPlDesc] = useState('');
  const [linkProvider, setLinkProvider] = useState<
    'Spotify' | 'Apple Music' | 'Tidal' | 'Qobuz' | 'YouTube Music'
  >('Spotify');
  const [linkUrl, setLinkUrl] = useState('');
  const [radioName, setRadioName] = useState('');
  const [radioGenre, setRadioGenre] = useState('Ambient / Electronic');

  const longPressTimer = useRef<number | null>(null);

  useEffect(() => {
    if (initialPlaylistId) setSelectedPlaylistId(initialPlaylistId);
  }, [initialPlaylistId]);

  useEffect(() => {
    if (initialAlbumKey) setSelectedAlbumKey(initialAlbumKey);
  }, [initialAlbumKey]);

  useEffect(() => {
    if (initialArtistName) setSelectedArtist(initialArtistName);
  }, [initialArtistName]);

  const albums = useMemo<CoverFlowAlbum[]>(() => {
    const map = new Map<string, CoverFlowAlbum>();
    for (const t of tracks) {
      const key = `${t.album}__${t.artist}`;
      const existing = map.get(key);
      if (existing) existing.tracks.push(t);
      else {
        map.set(key, {
          key,
          album: t.album,
          artist: t.artist,
          year: t.year,
          artworkUri: t.artworkUri,
          tracks: [t],
          specSummary: formatTrackSpec(t),
        });
      }
    }
    return Array.from(map.values());
  }, [tracks]);

  const selectedAlbum = albums.find((a) => a.key === selectedAlbumKey) ?? null;

  const qualityAudit = useMemo(() => {
    const hiRes = tracks.filter((t) => t.qualityTier === 'Hi-Res Lossless').length;
    const lossless = tracks.filter((t) => t.qualityTier === 'Lossless').length;
    const high = tracks.filter((t) => t.qualityTier === 'High').length;
    const standard = tracks.filter((t) => t.qualityTier === 'Standard').length;
    const suspect = tracks.filter((t) => t.suspectLossless).length;
    return { hiRes, lossless, high, standard, suspect };
  }, [tracks]);

  const filteredSongs = useMemo(() => {
    let list = tracks;
    if (qualityFilter === 'suspect') list = list.filter((t) => t.suspectLossless);
    else if (qualityFilter !== 'all') list = list.filter((t) => t.qualityTier === qualityFilter);
    const q = songSearch.trim().toLowerCase();
    if (q) {
      list = list.filter(
        (t) =>
          t.title.toLowerCase().includes(q) ||
          t.artist.toLowerCase().includes(q) ||
          t.album.toLowerCase().includes(q)
      );
    }
    return list;
  }, [tracks, qualityFilter, songSearch]);

  const artists = useMemo(() => {
    const map = new Map<string, { name: string; tracks: Track[]; artworkUri?: string; genre: string }>();
    for (const t of tracks) {
      const existing = map.get(t.artist);
      if (existing) existing.tracks.push(t);
      else map.set(t.artist, { name: t.artist, tracks: [t], artworkUri: t.artworkUri, genre: t.genre });
    }
    return Array.from(map.values());
  }, [tracks]);

  const genres = useMemo(() => {
    const map = new Map<string, Track[]>();
    for (const t of tracks) {
      const list = map.get(t.genre) ?? [];
      list.push(t);
      map.set(t.genre, list);
    }
    return Array.from(map.entries()).map(([name, list]) => ({ name, tracks: list }));
  }, [tracks]);

  const folders = useMemo(() => {
    const map = new Map<string, Track[]>();
    for (const t of tracks) {
      const list = map.get(t.folderPath) ?? [];
      list.push(t);
      map.set(t.folderPath, list);
    }
    return Array.from(map.entries()).map(([path, list]) => ({ path, tracks: list }));
  }, [tracks]);

  const videoTracks = useMemo(() => tracks.filter((t) => t.hasMusicVideo), [tracks]);
  const selectedPlaylist = playlists.find((p) => p.id === selectedPlaylistId) ?? playlists[0] ?? null;

  return (
    <div className="space-y-5 pb-4 lokal-view-enter">
      {/* Compact Header + Clean Underlined Section Bar */}
      <header className="space-y-3 border-b pb-3" style={{ borderColor: 'var(--border)' }}>
        <div className="flex flex-wrap items-center justify-between gap-3">
          <div className="flex items-baseline gap-3">
            <h1
              className="font-display text-[26px] sm:text-[28px] leading-none select-none cursor-pointer"
              style={{ color: 'var(--text)' }}
              title="Long-press for Classipod mode"
              onPointerDown={() => {
                longPressTimer.current = window.setTimeout(() => onOpenClassipod(), 550);
              }}
              onPointerUp={() => {
                if (longPressTimer.current) window.clearTimeout(longPressTimer.current);
              }}
              onPointerLeave={() => {
                if (longPressTimer.current) window.clearTimeout(longPressTimer.current);
              }}
            >
              Library
            </h1>
            <span className="text-[12px] font-mono-tabular" style={{ color: 'var(--muted)' }}>
              {tracks.length.toLocaleString()} songs · {albums.length.toLocaleString()} albums
            </span>
          </div>

          <div className="flex items-center gap-1.5">
            <button
              type="button"
              onClick={onImportFolder}
              title="Scan entire local music folder (unbounded, no 500-song cap)"
              className="h-8 px-3 rounded-full text-[12px] font-medium flex items-center gap-1.5 cursor-pointer hover:bg-white/6"
              style={{ color: 'var(--text)' }}
            >
              <FolderPlus size={14} /> Scan Folder
            </button>
            <button
              type="button"
              onClick={onImportFiles}
              className="h-8 px-3 rounded-full text-[12px] font-medium hidden sm:flex items-center gap-1.5 cursor-pointer hover:bg-white/6"
              style={{ color: 'var(--muted)' }}
            >
              <Plus size={14} /> Files
            </button>
            <button
              type="button"
              onClick={() => setShowCreateModal('playlist')}
              className="h-8 px-3 rounded-full text-[12px] font-medium hidden md:flex items-center gap-1.5 cursor-pointer hover:bg-white/6"
              style={{ color: 'var(--muted)' }}
            >
              <ListMusic size={14} /> Playlist
            </button>
            <button
              type="button"
              onClick={onOpenClassipod}
              title="Classipod Click-Wheel Mode"
              className="w-8 h-8 rounded-full flex items-center justify-center cursor-pointer hover:bg-white/8"
              style={{ color: 'var(--muted)' }}
            >
              <Disc3 size={16} />
            </button>
            <button
              type="button"
              onClick={() => onOpenSettings()}
              aria-label="Settings"
              title="Settings"
              className="w-9 h-9 rounded-full flex items-center justify-center cursor-pointer transition-all hover:bg-white/8 active:scale-92"
              style={{ color: 'var(--muted)' }}
            >
              <Settings size={17} />
            </button>
          </div>
        </div>

        {scanProgress && (
          <div
            className="px-3.5 py-2 rounded-xl flex items-center justify-between text-[12px]"
            style={{ backgroundColor: 'var(--surface2)', color: 'var(--text)' }}
          >
            <span>
              Indexing full library (no 500-track limit)…{' '}
              <strong className="font-mono-tabular" style={{ color: 'var(--accent)' }}>
                {scanProgress.scanned.toLocaleString()} / {scanProgress.total.toLocaleString()}
              </strong>
            </span>
          </div>
        )}

        <nav className="flex items-center gap-5 overflow-x-auto no-scrollbar text-[13px] font-medium" aria-label="Library sections">
          {SECTION_TABS.map((tab) => {
            const active = section === tab.id;
            return (
              <button
                key={tab.id}
                type="button"
                onClick={() => {
                  onChangeSection(tab.id);
                  setSelectedAlbumKey(null);
                  setSelectedArtist(null);
                }}
                className="relative pb-2 -mb-[13px] whitespace-nowrap transition-colors cursor-pointer"
                style={{ color: active ? 'var(--text)' : 'var(--muted)' }}
              >
                {tab.label}
                {active && (
                  <span
                    className="absolute bottom-0 inset-x-0 h-[2px] rounded-full"
                    style={{ backgroundColor: 'var(--accent)' }}
                  />
                )}
              </button>
            );
          })}
        </nav>
      </header>

      {/* ===================== ALBUMS (Grid / Unboxed Cover Flow + Inline Split Detail on Tablet/Desktop) ===================== */}
      {section === 'albums' && (
        <div className="space-y-4 lokal-view-enter">
          <div className="flex items-center justify-between">
            <span className="text-[12.5px]" style={{ color: 'var(--muted)' }}>
              {selectedAlbum ? `${selectedAlbum.album} — ${selectedAlbum.artist}` : `${albums.length} Albums`}
            </span>
            <div className="flex items-center gap-3 text-[12px] font-medium">
              <button
                type="button"
                onClick={() => {
                  setAlbumViewMode('grid');
                }}
                className="flex items-center gap-1 cursor-pointer"
                style={{ color: albumViewMode === 'grid' ? 'var(--accent)' : 'var(--muted)' }}
              >
                <LayoutGrid size={13} /> Grid
              </button>
              <button
                type="button"
                onClick={() => {
                  setAlbumViewMode('coverflow');
                  setSelectedAlbumKey(null);
                }}
                className="flex items-center gap-1 cursor-pointer"
                style={{ color: albumViewMode === 'coverflow' ? 'var(--accent)' : 'var(--muted)' }}
              >
                <Disc3 size={13} /> Cover Flow
              </button>
            </div>
          </div>

          {albumViewMode === 'coverflow' ? (
            <CoverFlow
              albums={albums}
              onPlayAlbum={(album, shuffle) => {
                if (shuffle) onSmartShuffle(album.tracks);
                else if (album.tracks[0]) onPlayTrack(album.tracks[0], album.tracks);
              }}
              onSelectAlbum={(album) => {
                setAlbumViewMode('grid');
                setSelectedAlbumKey(album.key);
              }}
            />
          ) : (
            <div className={`grid gap-6 ${selectedAlbum ? 'grid-cols-1 lg:grid-cols-12' : 'grid-cols-2 sm:grid-cols-3 lg:grid-cols-5'}`}>
              {/* Album Grid */}
              <div className={selectedAlbum ? 'lg:col-span-6 grid grid-cols-2 sm:grid-cols-3 gap-4 content-start' : 'contents'}>
                {albums.map((album) => {
                  const isSel = selectedAlbumKey === album.key;
                  return (
                    <button
                      key={album.key}
                      type="button"
                      onClick={() => setSelectedAlbumKey(isSel ? null : album.key)}
                      className="group text-left cursor-pointer space-y-2"
                    >
                      <div
                        className="relative aspect-square rounded-[8px] overflow-hidden transition-all"
                        style={{
                          boxShadow: isSel ? '0 0 0 2px var(--accent)' : 'none',
                        }}
                      >
                        <Artwork src={album.artworkUri} alt={album.album} className="w-full h-full rounded-[8px]" iconSize={28} />
                        <div
                          onClick={(e) => {
                            e.stopPropagation();
                            if (album.tracks[0]) onPlayTrack(album.tracks[0], album.tracks);
                          }}
                          className="absolute bottom-2 right-2 w-9 h-9 rounded-full flex items-center justify-center opacity-0 translate-y-1 group-hover:opacity-100 group-hover:translate-y-0 transition-all shadow-lg"
                          style={{ backgroundColor: 'var(--accent)', color: 'var(--on-accent)' }}
                        >
                          <Play size={14} className="fill-current ml-0.5" />
                        </div>
                      </div>
                      <div className="min-w-0">
                        <p className="font-display text-[14.5px] truncate" style={{ color: isSel ? 'var(--accent)' : 'var(--text)' }}>
                          {album.album}
                        </p>
                        <p className="text-[12px] truncate" style={{ color: 'var(--muted)' }}>
                          {album.artist} · {album.year}
                        </p>
                      </div>
                    </button>
                  );
                })}
              </div>

              {/* Split-Pane Album Detail on Tablet/Desktop */}
              {selectedAlbum && (
                <div
                  className="lg:col-span-6 lg:pl-6 lg:border-l space-y-4 lokal-view-enter"
                  style={{ borderColor: 'var(--border)' }}
                >
                  <div className="flex items-start gap-4">
                    <Artwork src={selectedAlbum.artworkUri} alt={selectedAlbum.album} className="w-24 h-24 rounded-[10px]" iconSize={30} />
                    <div className="min-w-0 flex-1">
                      <h3 className="font-display text-[22px] leading-tight" style={{ color: 'var(--text)' }}>
                        {selectedAlbum.album}
                      </h3>
                      <p className="text-[13px] mt-0.5" style={{ color: 'var(--muted)' }}>
                        {selectedAlbum.artist} · {selectedAlbum.year} ·{' '}
                        <span className="font-mono-tabular text-[11.5px]">{selectedAlbum.specSummary}</span>
                      </p>
                      <div className="flex items-center gap-2 pt-3">
                        <button
                          type="button"
                          onClick={() => selectedAlbum.tracks[0] && onPlayTrack(selectedAlbum.tracks[0], selectedAlbum.tracks)}
                          className="h-9 px-4 rounded-full text-[12.5px] font-semibold flex items-center gap-1.5 cursor-pointer"
                          style={{ backgroundColor: 'var(--accent)', color: 'var(--on-accent)' }}
                        >
                          <Play size={13} className="fill-current" /> Play
                        </button>
                        <button
                          type="button"
                          onClick={() => onSmartShuffle(selectedAlbum.tracks)}
                          className="h-9 px-3.5 rounded-full text-[12.5px] font-medium flex items-center gap-1.5 cursor-pointer"
                          style={{ backgroundColor: 'var(--surface2)', color: 'var(--text)' }}
                        >
                          <Shuffle size={13} /> Shuffle
                        </button>
                      </div>
                    </div>
                  </div>
                  <div className="divide-y" style={{ borderColor: 'var(--border)' }}>
                    {selectedAlbum.tracks.map((track, idx) => (
                      <TrackRow
                        key={track.id}
                        track={track}
                        index={idx}
                        isCurrent={currentTrack?.id === track.id}
                        isPlaying={isPlaying}
                        onPlay={() => onPlayTrack(track, selectedAlbum.tracks)}
                        onToggleLike={() => onToggleLike(track.id)}
                        onPlayNext={() => onPlayNext(track)}
                        onAddToPlaylist={() => onOpenAddToPlaylist(track)}
                      />
                    ))}
                  </div>
                </div>
              )}
            </div>
          )}
        </div>
      )}

      {/* ===================== SONGS + AUDIO QUALITY CHECKER ===================== */}
      {section === 'songs' && (
        <div className="space-y-3 lokal-view-enter">
          <div className="flex flex-wrap items-center justify-between gap-2 pb-2 border-b" style={{ borderColor: 'var(--border)' }}>
            <div className="flex items-center gap-1.5 flex-wrap">
              {(
                [
                  { id: 'all', label: `All (${tracks.length})` },
                  { id: 'Hi-Res Lossless', label: `Hi-Res (${qualityAudit.hiRes})` },
                  { id: 'Lossless', label: `Lossless (${qualityAudit.lossless})` },
                  { id: 'High', label: `High (${qualityAudit.high})` },
                  { id: 'Standard', label: `Standard (${qualityAudit.standard})` },
                  { id: 'suspect', label: `Suspect FLAC (${qualityAudit.suspect})`, warn: true },
                ] as { id: QualityAuditFilter; label: string; warn?: boolean }[]
              ).map((chip) => {
                const active = qualityFilter === chip.id;
                return (
                  <button
                    key={chip.id}
                    type="button"
                    onClick={() => setQualityFilter(chip.id)}
                    className="h-7 px-3 rounded-full text-[12px] font-medium flex items-center gap-1 cursor-pointer"
                    style={
                      active
                        ? {
                            backgroundColor: chip.warn ? 'var(--orange)' : 'var(--accent)',
                            color: 'var(--on-accent)',
                          }
                        : {
                            backgroundColor: 'var(--surface2)',
                            color: chip.warn ? 'var(--orange)' : 'var(--muted)',
                          }
                    }
                  >
                    {chip.warn && <AlertTriangle size={11} />}
                    {chip.label}
                  </button>
                );
              })}
            </div>

            <div className="flex items-center gap-2 flex-wrap">
              <input
                type="text"
                value={songSearch}
                onChange={(e) => setSongSearch(e.target.value)}
                placeholder={`Filter all ${tracks.length.toLocaleString()} songs…`}
                className="h-8 px-3 rounded-full text-[12px] outline-none w-44 sm:w-56"
                style={{
                  backgroundColor: 'var(--surface2)',
                  color: 'var(--text)',
                  border: '1px solid var(--border)',
                }}
              />
              <button
                type="button"
                onClick={() => filteredSongs[0] && onPlayTrack(filteredSongs[0], filteredSongs)}
                className="h-8 px-3.5 rounded-full text-[12px] font-semibold flex items-center gap-1.5 cursor-pointer"
                style={{ backgroundColor: 'var(--accent)', color: 'var(--on-accent)' }}
              >
                <Play size={12} className="fill-current" /> Play
              </button>
              <button
                type="button"
                onClick={() => onSmartShuffle(filteredSongs)}
                className="h-8 px-3 rounded-full text-[12px] font-medium flex items-center gap-1 cursor-pointer"
                style={{ backgroundColor: 'var(--surface2)', color: 'var(--text)' }}
              >
                <Shuffle size={12} /> Shuffle
              </button>
            </div>
          </div>

          <div className="divide-y" style={{ borderColor: 'var(--border)' }}>
            {filteredSongs.slice(0, visibleSongLimit).map((track, idx) => (
              <TrackRow
                key={track.id}
                track={track}
                index={idx}
                isCurrent={currentTrack?.id === track.id}
                isPlaying={isPlaying}
                onPlay={() => onPlayTrack(track, filteredSongs)}
                onToggleLike={() => onToggleLike(track.id)}
                onPlayNext={() => onPlayNext(track)}
                onAddToPlaylist={() => onOpenAddToPlaylist(track)}
              />
            ))}
          </div>

          {filteredSongs.length > visibleSongLimit && (
            <div className="flex items-center justify-center gap-3 pt-4">
              <button
                type="button"
                onClick={() => setVisibleSongLimit((n) => n + 500)}
                className="h-9 px-4 rounded-full text-[12.5px] font-medium cursor-pointer"
                style={{ backgroundColor: 'var(--surface2)', color: 'var(--text)' }}
              >
                Load next 500 ({visibleSongLimit.toLocaleString()} / {filteredSongs.length.toLocaleString()})
              </button>
              <button
                type="button"
                onClick={() => setVisibleSongLimit(filteredSongs.length)}
                className="h-9 px-4 rounded-full text-[12.5px] font-semibold cursor-pointer"
                style={{ backgroundColor: 'var(--accent)', color: 'var(--on-accent)' }}
              >
                Show all {filteredSongs.length.toLocaleString()} songs
              </button>
            </div>
          )}
        </div>
      )}

      {/* ===================== ARTISTS ===================== */}
      {section === 'artists' && (
        <div className="grid grid-cols-1 lg:grid-cols-12 gap-6 lokal-view-enter">
          <div className={selectedArtist ? 'lg:col-span-5 divide-y' : 'lg:col-span-12 grid grid-cols-2 sm:grid-cols-3 lg:grid-cols-6 gap-5'} style={{ borderColor: 'var(--border)' }}>
            {artists.map((artist) => {
              const isFollowing = followedArtists.includes(artist.name);
              const isSel = selectedArtist === artist.name;
              return (
                <button
                  key={artist.name}
                  type="button"
                  onClick={() => setSelectedArtist(isSel ? null : artist.name)}
                  className={
                    selectedArtist
                      ? 'w-full py-2.5 flex items-center gap-3 text-left cursor-pointer'
                      : 'text-center flex flex-col items-center gap-2.5 cursor-pointer group'
                  }
                  style={{ borderColor: 'var(--border)' }}
                >
                  <Artwork
                    src={artist.artworkUri}
                    alt={artist.name}
                    className={selectedArtist ? 'w-11 h-11 rounded-full' : 'w-24 h-24 rounded-full'}
                    iconSize={24}
                  />
                  <div className="min-w-0">
                    <p className="font-display text-[15px] truncate" style={{ color: isSel ? 'var(--accent)' : 'var(--text)' }}>
                      {artist.name}
                    </p>
                    <p className="text-[11.5px] truncate" style={{ color: 'var(--muted)' }}>
                      {artist.tracks.length} tracks · {isFollowing ? 'Following' : artist.genre}
                    </p>
                  </div>
                </button>
              );
            })}
          </div>

          {selectedArtist && (() => {
            const a = artists.find((x) => x.name === selectedArtist);
            if (!a) return null;
            const isFollowing = followedArtists.includes(a.name);
            return (
              <div className="lg:col-span-7 lg:pl-6 lg:border-l space-y-4 lokal-view-enter" style={{ borderColor: 'var(--border)' }}>
                <div className="flex items-center justify-between gap-3">
                  <h3 className="font-display text-[22px]" style={{ color: 'var(--text)' }}>
                    {a.name}
                  </h3>
                  <div className="flex items-center gap-2">
                    <button
                      type="button"
                      onClick={() => onToggleFollowArtist(a.name)}
                      className="h-8 px-3.5 rounded-full text-[12px] font-medium flex items-center gap-1.5 cursor-pointer"
                      style={
                        isFollowing
                          ? { backgroundColor: 'var(--surface2)', color: 'var(--text)' }
                          : { backgroundColor: 'var(--accent)', color: 'var(--on-accent)' }
                      }
                    >
                      {isFollowing ? <UserCheck size={13} /> : <UserPlus size={13} />}
                      {isFollowing ? 'Following' : 'Follow'}
                    </button>
                    <button
                      type="button"
                      onClick={() => a.tracks[0] && onPlayTrack(a.tracks[0], a.tracks)}
                      className="h-8 px-3.5 rounded-full text-[12px] font-semibold flex items-center gap-1.5 cursor-pointer"
                      style={{ backgroundColor: 'var(--accent)', color: 'var(--on-accent)' }}
                    >
                      <Play size={12} className="fill-current" /> Play
                    </button>
                  </div>
                </div>
                <div className="divide-y" style={{ borderColor: 'var(--border)' }}>
                  {a.tracks.map((track, idx) => (
                    <TrackRow
                      key={track.id}
                      track={track}
                      index={idx}
                      isCurrent={currentTrack?.id === track.id}
                      isPlaying={isPlaying}
                      onPlay={() => onPlayTrack(track, a.tracks)}
                      onToggleLike={() => onToggleLike(track.id)}
                      onPlayNext={() => onPlayNext(track)}
                      onAddToPlaylist={() => onOpenAddToPlaylist(track)}
                    />
                  ))}
                </div>
              </div>
            );
          })()}
        </div>
      )}

      {/* ===================== GENRES ===================== */}
      {section === 'genres' && (
        <div className="grid grid-cols-1 sm:grid-cols-2 lg:grid-cols-3 gap-x-6 lokal-view-enter">
          {genres.map((g) => (
            <div key={g.name} className="py-3.5 flex items-center justify-between border-b" style={{ borderColor: 'var(--border)' }}>
              <div className="flex items-center gap-3 min-w-0">
                <Artwork src={g.tracks[0]?.artworkUri} alt={g.name} className="w-12 h-12 rounded-[8px]" iconSize={18} />
                <div className="min-w-0">
                  <p className="font-display text-[16px] truncate" style={{ color: 'var(--text)' }}>{g.name}</p>
                  <p className="text-[12px]" style={{ color: 'var(--muted)' }}>{g.tracks.length} tracks</p>
                </div>
              </div>
              <button
                type="button"
                onClick={() => g.tracks[0] && onPlayTrack(g.tracks[0], g.tracks)}
                className="w-9 h-9 rounded-full flex items-center justify-center cursor-pointer"
                style={{ backgroundColor: 'var(--accent)', color: 'var(--on-accent)' }}
              >
                <Play size={14} className="fill-current ml-0.5" />
              </button>
            </div>
          ))}
        </div>
      )}

      {/* ===================== FOLDERS & NAS ===================== */}
      {section === 'folders' && (
        <div className="grid grid-cols-1 lg:grid-cols-12 gap-6 lokal-view-enter">
          <div className="lg:col-span-5 space-y-2">
            <h2 className="text-[12.5px] font-medium flex items-center gap-1.5" style={{ color: 'var(--muted)' }}>
              <Server size={14} /> Network & NAS Sources
            </h2>
            <div className="divide-y" style={{ borderColor: 'var(--border)' }}>
              {networkServers.map((srv) => (
                <div key={srv.id} className="py-3 flex items-center justify-between gap-3" style={{ borderColor: 'var(--border)' }}>
                  <div className="min-w-0">
                    <p className="font-display text-[15px] truncate flex items-center gap-2" style={{ color: 'var(--text)' }}>
                      <span className="w-2 h-2 rounded-full" style={{ backgroundColor: srv.connected ? 'var(--green)' : 'var(--muted2)' }} />
                      {srv.name}
                    </p>
                    <p className="text-[12px] truncate" style={{ color: 'var(--muted)' }}>
                      {srv.protocol} · {srv.trackCount.toLocaleString()} tracks
                    </p>
                  </div>
                  <button
                    type="button"
                    onClick={() => onSyncNetworkServer(srv.id)}
                    className="h-8 px-3 rounded-full text-[12px] flex items-center gap-1 cursor-pointer"
                    style={{ backgroundColor: 'var(--surface2)', color: 'var(--text)' }}
                  >
                    <RefreshCw size={12} /> Sync
                  </button>
                </div>
              ))}
            </div>
          </div>

          <div className="lg:col-span-7 lg:pl-6 lg:border-l space-y-2" style={{ borderColor: 'var(--border)' }}>
            <h2 className="text-[12.5px] font-medium flex items-center gap-1.5" style={{ color: 'var(--muted)' }}>
              <Folder size={14} /> Local Folders ({folders.length})
            </h2>
            <div className="divide-y" style={{ borderColor: 'var(--border)' }}>
              {folders.map((f) => (
                <div key={f.path} className="py-2.5 flex items-center justify-between gap-3" style={{ borderColor: 'var(--border)' }}>
                  <div className="min-w-0">
                    <p className="font-mono-tabular text-[12.5px] truncate" style={{ color: 'var(--text)' }}>
                      {f.path}
                    </p>
                    <p className="text-[11.5px]" style={{ color: 'var(--muted)' }}>
                      {f.tracks.length} files · {formatTrackSpec(f.tracks[0])}
                    </p>
                  </div>
                  <button
                    type="button"
                    onClick={() => f.tracks[0] && onPlayTrack(f.tracks[0], f.tracks)}
                    className="h-8 px-3 rounded-full text-[12px] font-semibold flex items-center gap-1 shrink-0 cursor-pointer"
                    style={{ backgroundColor: 'var(--accent)', color: 'var(--on-accent)' }}
                  >
                    <Play size={11} className="fill-current" /> Play
                  </button>
                </div>
              ))}
            </div>
          </div>
        </div>
      )}

      {/* ===================== PLAYLISTS (Split Master-Detail + Smart + Linked) ===================== */}
      {section === 'playlists' && (
        <div className="grid grid-cols-1 lg:grid-cols-12 gap-6 lokal-view-enter">
          {/* Left: Playlists + Smart Playlists */}
          <div className="lg:col-span-5 space-y-5">
            <div className="flex items-center justify-between">
              <span className="text-[12.5px] font-medium" style={{ color: 'var(--muted)' }}>
                Playlists & Linked ({playlists.length})
              </span>
              <div className="flex items-center gap-1.5">
                <button
                  type="button"
                  onClick={() => setShowCreateModal('link')}
                  className="h-7 px-2.5 rounded-full text-[11.5px] flex items-center gap-1 cursor-pointer"
                  style={{ backgroundColor: 'var(--surface2)', color: 'var(--text)' }}
                >
                  <Link2 size={12} /> Link
                </button>
                <button
                  type="button"
                  onClick={() => setShowCreateModal('playlist')}
                  className="h-7 px-2.5 rounded-full text-[11.5px] font-semibold flex items-center gap-1 cursor-pointer"
                  style={{ backgroundColor: 'var(--accent)', color: 'var(--on-accent)' }}
                >
                  <Plus size={12} /> New
                </button>
              </div>
            </div>

            <div className="divide-y" style={{ borderColor: 'var(--border)' }}>
              {playlists.map((pl) => {
                const active = selectedPlaylist?.id === pl.id;
                return (
                  <button
                    key={pl.id}
                    type="button"
                    onClick={() => setSelectedPlaylistId(pl.id)}
                    className="w-full text-left py-2.5 px-2 flex items-center justify-between gap-2.5 rounded-lg cursor-pointer transition-colors"
                    style={{
                      backgroundColor: active
                        ? 'color-mix(in srgb, var(--accent) 11%, transparent)'
                        : 'transparent',
                      borderColor: 'var(--border)',
                    }}
                  >
                    <div className="flex items-center gap-2.5 min-w-0">
                      {pl.linkedSource ? (
                        <Link2 size={14} style={{ color: 'var(--accent)' }} />
                      ) : (
                        <ListMusic size={14} style={{ color: 'var(--muted)' }} />
                      )}
                      <div className="min-w-0">
                        <p className="text-[13.5px] font-medium truncate" style={{ color: active ? 'var(--accent)' : 'var(--text)' }}>
                          {pl.name}
                        </p>
                        <p className="text-[11.5px] truncate" style={{ color: 'var(--muted)' }}>
                          {pl.linkedSource
                            ? `${pl.linkedSource.provider} · ${pl.trackIds.length} matched`
                            : `${pl.trackIds.length} tracks`}
                        </p>
                      </div>
                    </div>
                  </button>
                );
              })}
            </div>

            {/* Smart Playlists */}
            <div className="space-y-2 pt-2 border-t" style={{ borderColor: 'var(--border)' }}>
              <p className="text-[12px] font-medium flex items-center gap-1.5" style={{ color: 'var(--muted)' }}>
                <Sparkles size={13} style={{ color: 'var(--accent)' }} /> Smart Playlists
              </p>
              <div className="grid grid-cols-2 gap-2">
                {SMART_PLAYLISTS.map((sp) => {
                  const matched = tracks.filter(sp.match);
                  return (
                    <button
                      key={sp.id}
                      type="button"
                      onClick={() => matched[0] && onPlayTrack(matched[0], matched)}
                      className="text-left p-2.5 rounded-xl cursor-pointer transition-colors hover:opacity-85"
                      style={{ backgroundColor: 'var(--surface2)' }}
                    >
                      <p className="text-[12.5px] font-semibold truncate" style={{ color: 'var(--text)' }}>
                        {sp.name}
                      </p>
                      <p className="font-mono-tabular text-[10.5px] mt-0.5" style={{ color: 'var(--accent)' }}>
                        {matched.length} tracks →
                      </p>
                    </button>
                  );
                })}
              </div>
            </div>
          </div>

          {/* Right: Active Playlist Tracklist */}
          {selectedPlaylist && (() => {
            const plTracks = selectedPlaylist.trackIds
              .map((id) => tracks.find((t) => t.id === id))
              .filter((t): t is Track => Boolean(t));
            return (
              <div className="lg:col-span-7 lg:pl-6 lg:border-l space-y-4" style={{ borderColor: 'var(--border)' }}>
                <div className="flex flex-wrap items-center justify-between gap-3">
                  <div>
                    <h3 className="font-display text-[22px]" style={{ color: 'var(--text)' }}>
                      {selectedPlaylist.name}
                    </h3>
                    <p className="text-[12.5px]" style={{ color: 'var(--muted)' }}>
                      {selectedPlaylist.linkedSource
                        ? `Linked from ${selectedPlaylist.linkedSource.provider} · ${plTracks.length} local matches`
                        : selectedPlaylist.description || `${plTracks.length} tracks`}
                    </p>
                  </div>
                  <div className="flex items-center gap-2">
                    {selectedPlaylist.linkedSource && (
                      <button
                        type="button"
                        onClick={() => onResyncLinkedPlaylist(selectedPlaylist.id)}
                        className="h-9 px-3.5 rounded-full text-[12px] font-medium flex items-center gap-1.5 cursor-pointer"
                        style={{ backgroundColor: 'var(--surface2)', color: 'var(--text)' }}
                      >
                        <RefreshCw size={13} /> Resync
                      </button>
                    )}
                    <button
                      type="button"
                      onClick={() => plTracks[0] && onPlayTrack(plTracks[0], plTracks)}
                      className="h-9 px-4 rounded-full text-[12.5px] font-semibold flex items-center gap-1.5 cursor-pointer"
                      style={{ backgroundColor: 'var(--accent)', color: 'var(--on-accent)' }}
                    >
                      <Play size={13} className="fill-current" /> Play
                    </button>
                  </div>
                </div>

                <div className="divide-y" style={{ borderColor: 'var(--border)' }}>
                  {plTracks.map((track, idx) => (
                    <TrackRow
                      key={track.id}
                      track={track}
                      index={idx}
                      isCurrent={currentTrack?.id === track.id}
                      isPlaying={isPlaying}
                      onPlay={() => onPlayTrack(track, plTracks)}
                      onToggleLike={() => onToggleLike(track.id)}
                      onPlayNext={() => onPlayNext(track)}
                    />
                  ))}
                </div>
              </div>
            );
          })()}
        </div>
      )}

      {/* ===================== RADIO ===================== */}
      {section === 'radio' && (
        <div className="space-y-4 lokal-view-enter">
          <div className="flex items-center justify-between">
            <span className="text-[12.5px]" style={{ color: 'var(--muted)' }}>
              {radioStations.length} Internet Radio Streams
            </span>
            <button
              type="button"
              onClick={() => setShowCreateModal('radio')}
              className="h-8 px-3 rounded-full text-[12px] font-medium flex items-center gap-1 cursor-pointer"
              style={{ backgroundColor: 'var(--surface2)', color: 'var(--text)' }}
            >
              <Plus size={13} /> Add Stream
            </button>
          </div>
          <div className="grid grid-cols-1 md:grid-cols-2 gap-x-6">
            {radioStations.map((station) => (
              <div key={station.id} className="py-3.5 flex items-center gap-3.5 border-b" style={{ borderColor: 'var(--border)' }}>
                <Artwork src={station.artworkUri} alt={station.name} className="w-14 h-14 rounded-[10px]" iconSize={20} />
                <div className="min-w-0 flex-1">
                  <p className="font-display text-[15.5px] truncate flex items-center gap-1.5" style={{ color: 'var(--text)' }}>
                    <Radio size={13} style={{ color: 'var(--accent)' }} />
                    {station.name}
                  </p>
                  <p className="text-[12px] truncate" style={{ color: 'var(--muted)' }}>{station.tagline}</p>
                  <p className="font-mono-tabular text-[11px]" style={{ color: 'var(--muted2)' }}>
                    {station.genre} · {station.codec} {station.bitrateKbps} kbps
                  </p>
                </div>
                <div className="flex items-center gap-1 shrink-0">
                  <button
                    type="button"
                    onClick={() => onToggleFavoriteRadio(station.id)}
                    className="w-9 h-9 rounded-full flex items-center justify-center cursor-pointer"
                    style={{ color: station.favorite ? 'var(--accent)' : 'var(--muted2)' }}
                  >
                    <Heart size={15} className={station.favorite ? 'fill-current' : ''} />
                  </button>
                  <button
                    type="button"
                    onClick={() => onPlayRadioStation(station)}
                    className="h-8 px-3.5 rounded-full text-[12px] font-semibold flex items-center gap-1 cursor-pointer"
                    style={{ backgroundColor: 'var(--accent)', color: 'var(--on-accent)' }}
                  >
                    <Play size={12} className="fill-current" /> Tune
                  </button>
                </div>
              </div>
            ))}
          </div>
        </div>
      )}

      {/* ===================== MUSIC VIDEOS ===================== */}
      {section === 'videos' && (
        <div className="grid grid-cols-1 sm:grid-cols-2 lg:grid-cols-3 gap-5 lokal-view-enter">
          {videoTracks.map((track) => (
            <button
              key={track.id}
              type="button"
              onClick={() => onPlayTrackVideo(track, videoTracks)}
              className="group text-left space-y-2 cursor-pointer"
            >
              <div className="relative aspect-video rounded-xl overflow-hidden">
                <img
                  src={track.artworkUri}
                  alt={track.title}
                  className="w-full h-full object-cover group-hover:scale-105 transition-transform duration-500"
                />
                <div className="absolute inset-0 bg-gradient-to-t from-black/75 via-transparent to-transparent" />
                <div className="absolute bottom-2.5 left-3 right-3 flex items-center justify-between text-white text-[11px]">
                  <span className="flex items-center gap-1 font-medium">
                    <Film size={12} style={{ color: 'var(--accent)' }} /> Synced Video
                  </span>
                  <span className="font-mono-tabular">{formatTimeMs(track.durationMs)}</span>
                </div>
              </div>
              <div>
                <p className="font-display text-[15px] truncate" style={{ color: 'var(--text)' }}>{track.title}</p>
                <p className="text-[12px] truncate" style={{ color: 'var(--muted)' }}>
                  {track.artist} · {formatTrackSpec(track)}
                </p>
              </div>
            </button>
          ))}
        </div>
      )}

      {/* Create / Link / Radio Modal */}
      {showCreateModal && (
        <div
          className="fixed inset-0 z-50 flex items-center justify-center p-4"
          style={{ backgroundColor: 'rgba(0,0,0,0.68)', backdropFilter: 'blur(10px)' }}
          onClick={() => setShowCreateModal(null)}
        >
          <div
            className="w-full max-w-md rounded-2xl p-6 space-y-4 lokal-sheet-enter"
            style={{ backgroundColor: 'var(--surface)', border: '1px solid var(--border2)' }}
            onClick={(e) => e.stopPropagation()}
          >
            <div className="flex items-center justify-between">
              <h3 className="font-display text-[19px]" style={{ color: 'var(--text)' }}>
                {showCreateModal === 'playlist'
                  ? 'New Playlist'
                  : showCreateModal === 'link'
                  ? 'Link External Playlist'
                  : 'Add Custom Radio Stream'}
              </h3>
              <button
                type="button"
                onClick={() => setShowCreateModal(null)}
                className="w-8 h-8 rounded-full flex items-center justify-center cursor-pointer"
                style={{ color: 'var(--muted)' }}
              >
                <X size={16} />
              </button>
            </div>

            {showCreateModal === 'playlist' && (
              <form
                onSubmit={(e) => {
                  e.preventDefault();
                  if (!newPlName.trim()) return;
                  onCreatePlaylist(newPlName.trim(), newPlDesc.trim(), tracks.slice(0, 4).map((t) => t.id));
                  setNewPlName('');
                  setNewPlDesc('');
                  setShowCreateModal(null);
                }}
                className="space-y-3"
              >
                <input
                  type="text"
                  required
                  value={newPlName}
                  onChange={(e) => setNewPlName(e.target.value)}
                  placeholder="Playlist name"
                  className="w-full h-10 px-3.5 rounded-xl text-[13.5px] outline-none"
                  style={{ backgroundColor: 'var(--surface2)', color: 'var(--text)' }}
                />
                <input
                  type="text"
                  value={newPlDesc}
                  onChange={(e) => setNewPlDesc(e.target.value)}
                  placeholder="Optional description"
                  className="w-full h-10 px-3.5 rounded-xl text-[13.5px] outline-none"
                  style={{ backgroundColor: 'var(--surface2)', color: 'var(--text)' }}
                />
                <button
                  type="submit"
                  className="w-full h-10 rounded-full text-[13px] font-semibold cursor-pointer"
                  style={{ backgroundColor: 'var(--accent)', color: 'var(--on-accent)' }}
                >
                  Create Playlist
                </button>
              </form>
            )}

            {showCreateModal === 'link' && (
              <form
                onSubmit={(e) => {
                  e.preventDefault();
                  if (!linkUrl.trim()) return;
                  onLinkPlaylist(linkProvider, linkUrl.trim(), `${linkProvider} Linked Mix`);
                  setLinkUrl('');
                  setShowCreateModal(null);
                }}
                className="space-y-3"
              >
                <div className="flex flex-wrap gap-1.5">
                  {(['Spotify', 'Apple Music', 'Tidal', 'Qobuz', 'YouTube Music'] as const).map((prov) => (
                    <button
                      key={prov}
                      type="button"
                      onClick={() => setLinkProvider(prov)}
                      className="h-8 px-3 rounded-full text-[12px] font-medium cursor-pointer"
                      style={
                        linkProvider === prov
                          ? { backgroundColor: 'var(--accent)', color: 'var(--on-accent)' }
                          : { backgroundColor: 'var(--surface2)', color: 'var(--muted)' }
                      }
                    >
                      {prov}
                    </button>
                  ))}
                </div>
                <input
                  type="url"
                  required
                  value={linkUrl}
                  onChange={(e) => setLinkUrl(e.target.value)}
                  placeholder={`Paste ${linkProvider} playlist URL…`}
                  className="w-full h-10 px-3.5 rounded-xl text-[13.5px] outline-none"
                  style={{ backgroundColor: 'var(--surface2)', color: 'var(--text)' }}
                />
                <p className="text-[12px] flex items-center gap-1.5" style={{ color: 'var(--muted)' }}>
                  <CheckCircle2 size={13} style={{ color: 'var(--green)' }} />
                  Matched locally against your lossless library.
                </p>
                <button
                  type="submit"
                  className="w-full h-10 rounded-full text-[13px] font-semibold cursor-pointer"
                  style={{ backgroundColor: 'var(--accent)', color: 'var(--on-accent)' }}
                >
                  Link & Match
                </button>
              </form>
            )}

            {showCreateModal === 'radio' && (
              <form
                onSubmit={(e) => {
                  e.preventDefault();
                  if (!radioName.trim()) return;
                  onAddRadioStation(radioName.trim(), radioGenre.trim(), 'FLAC');
                  setRadioName('');
                  setShowCreateModal(null);
                }}
                className="space-y-3"
              >
                <input
                  type="text"
                  required
                  value={radioName}
                  onChange={(e) => setRadioName(e.target.value)}
                  placeholder="Station name"
                  className="w-full h-10 px-3.5 rounded-xl text-[13.5px] outline-none"
                  style={{ backgroundColor: 'var(--surface2)', color: 'var(--text)' }}
                />
                <input
                  type="text"
                  value={radioGenre}
                  onChange={(e) => setRadioGenre(e.target.value)}
                  placeholder="Genre"
                  className="w-full h-10 px-3.5 rounded-xl text-[13.5px] outline-none"
                  style={{ backgroundColor: 'var(--surface2)', color: 'var(--text)' }}
                />
                <button
                  type="submit"
                  className="w-full h-10 rounded-full text-[13px] font-semibold cursor-pointer"
                  style={{ backgroundColor: 'var(--accent)', color: 'var(--on-accent)' }}
                >
                  Save Station
                </button>
              </form>
            )}
          </div>
        </div>
      )}
    </div>
  );
};
