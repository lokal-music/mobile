import React, { useMemo, useState } from 'react';
import {
  Activity,
  Compass,
  Disc3,
  Film,
  Folder,
  Home,
  Library,
  Link2,
  ListMusic,
  Maximize2,
  Music2,
  Quote,
  Radio,
  Search,
  Settings,
  Shuffle,
  Sparkles,
  User,
  X,
} from 'lucide-react';
import {
  HomeMode,
  LibrarySection,
  PlaybackSettings,
  Playlist,
  PrimaryTab,
  Track,
} from '../types/lokal';
import { evaluateSignalPath, formatTimeMs, formatTrackSpec } from '../core/lokalCore';
import { Artwork } from './Artwork';

interface DesktopSidebarProps {
  activeTab: PrimaryTab;
  homeMode: HomeMode;
  librarySection: LibrarySection;
  settingsOpen: boolean;
  playlists: Playlist[];
  activePlaylistId: string | null;
  desktopConnectedName: string | null;
  onSelectHomeMode: (mode: HomeMode) => void;
  onSelectLibrarySection: (section: LibrarySection) => void;
  onSelectPlaylist: (playlistId: string) => void;
  onSelectTab: (tab: PrimaryTab) => void;
  onOpenSettings: () => void;
  onOpenClassipod: () => void;
}

/**
 * Native macOS / Lokal Desktop Sidebar with pinned Playlists & hairline groups.
 */
export const DesktopSidebar: React.FC<DesktopSidebarProps> = ({
  activeTab,
  homeMode,
  librarySection,
  settingsOpen,
  playlists,
  activePlaylistId,
  desktopConnectedName,
  onSelectHomeMode,
  onSelectLibrarySection,
  onSelectPlaylist,
  onSelectTab,
  onOpenSettings,
  onOpenClassipod,
}) => {
  const navBtn = (
    active: boolean,
    icon: React.ReactNode,
    label: string,
    onClick: () => void,
    badge?: string
  ) => (
    <button
      type="button"
      onClick={onClick}
      className="w-full h-8 px-2.5 rounded-lg flex items-center justify-between gap-2 text-[13px] font-medium transition-colors cursor-pointer"
      style={
        active
          ? {
              backgroundColor: 'color-mix(in srgb, var(--accent) 13%, transparent)',
              color: 'var(--accent)',
            }
          : { color: 'var(--muted)' }
      }
      onMouseEnter={(e) => {
        if (!active) {
          e.currentTarget.style.backgroundColor = 'var(--hover-tint)';
          e.currentTarget.style.color = 'var(--text)';
        }
      }}
      onMouseLeave={(e) => {
        if (!active) {
          e.currentTarget.style.backgroundColor = 'transparent';
          e.currentTarget.style.color = 'var(--muted)';
        }
      }}
    >
      <span className="flex items-center gap-2.5 truncate">
        {icon}
        <span className="truncate">{label}</span>
      </span>
      {badge && (
        <span className="font-mono-tabular text-[10px] opacity-75 shrink-0">{badge}</span>
      )}
    </button>
  );

  return (
    <aside
      className="w-[228px] shrink-0 h-full flex flex-col justify-between px-3 py-4 overflow-y-auto no-scrollbar select-none"
      style={{
        backgroundColor: 'var(--surface)',
        borderRight: '1px solid var(--border)',
      }}
    >
      <div className="space-y-5">
        {/* Clean Brand Wordmark */}
        <div className="px-2 flex items-center gap-2.5">
          <img
            src="/assets/branding/lokal_icon.png"
            alt="Lokal"
            className="w-7 h-7 rounded-md object-cover shrink-0"
          />
          <span className="font-display text-[17px] leading-none" style={{ color: 'var(--text)' }}>
            Lokal
          </span>
        </div>

        {/* Listen */}
        <div className="space-y-0.5">
          <p className="px-2.5 pb-1 text-[10.5px] font-medium" style={{ color: 'var(--muted2)' }}>
            Listen
          </p>
          {navBtn(
            !settingsOpen && activeTab === 'home' && homeMode === 'local',
            <Home size={15} />,
            'Home',
            () => onSelectHomeMode('local')
          )}
          {navBtn(
            !settingsOpen && activeTab === 'home' && homeMode === 'discovery',
            <Compass size={15} />,
            'Discovery',
            () => onSelectHomeMode('discovery')
          )}
          {navBtn(
            !settingsOpen && activeTab === 'home' && homeMode === 'flow',
            <Sparkles size={15} />,
            'Flow Radio',
            () => onSelectHomeMode('flow')
          )}
          {navBtn(
            !settingsOpen && activeTab === 'search',
            <Search size={15} />,
            'Search',
            () => onSelectTab('search')
          )}
        </div>

        {/* Library */}
        <div className="space-y-0.5">
          <p className="px-2.5 pb-1 text-[10.5px] font-medium" style={{ color: 'var(--muted2)' }}>
            Library
          </p>
          {navBtn(
            !settingsOpen && activeTab === 'library' && librarySection === 'albums',
            <Library size={15} />,
            'Albums',
            () => onSelectLibrarySection('albums')
          )}
          {navBtn(
            !settingsOpen && activeTab === 'library' && librarySection === 'songs',
            <Music2 size={15} />,
            'Songs',
            () => onSelectLibrarySection('songs')
          )}
          {navBtn(
            !settingsOpen && activeTab === 'library' && librarySection === 'folders',
            <Folder size={15} />,
            'Folders & NAS',
            () => onSelectLibrarySection('folders')
          )}
          {navBtn(
            !settingsOpen && activeTab === 'library' && librarySection === 'radio',
            <Radio size={15} />,
            'Radio',
            () => onSelectLibrarySection('radio')
          )}
          {navBtn(
            !settingsOpen && activeTab === 'library' && librarySection === 'videos',
            <Film size={15} />,
            'Videos',
            () => onSelectLibrarySection('videos')
          )}
        </div>

        {/* Direct Pinned Playlists (1-click desktop convenience) */}
        <div className="space-y-0.5">
          <div className="px-2.5 pb-1 flex items-center justify-between">
            <p className="text-[10.5px] font-medium" style={{ color: 'var(--muted2)' }}>
              Playlists
            </p>
            <button
              type="button"
              onClick={() => onSelectLibrarySection('playlists')}
              className="text-[10.5px] hover:underline cursor-pointer"
              style={{ color: 'var(--muted)' }}
            >
              All
            </button>
          </div>
          {playlists.slice(0, 5).map((pl) =>
            navBtn(
              !settingsOpen &&
                activeTab === 'library' &&
                librarySection === 'playlists' &&
                activePlaylistId === pl.id,
              pl.linkedSource ? <Link2 size={14} /> : <ListMusic size={14} />,
              pl.name,
              () => onSelectPlaylist(pl.id)
            )
          )}
        </div>
      </div>

      {/* Bottom Profile, Classipod & Settings */}
      <div className="pt-3 mt-4 border-t space-y-0.5" style={{ borderColor: 'var(--border)' }}>
        {navBtn(
          !settingsOpen && activeTab === 'you',
          <User size={15} />,
          'You & Recap',
          () => onSelectTab('you'),
          desktopConnectedName ? 'Link' : undefined
        )}
        {navBtn(false, <Disc3 size={15} />, 'Classipod', onOpenClassipod)}
        {navBtn(settingsOpen, <Settings size={15} />, 'Settings', onOpenSettings)}
      </div>
    </aside>
  );
};

interface TabletNavRailProps {
  activeTab: PrimaryTab;
  settingsOpen: boolean;
  onSelectTab: (tab: PrimaryTab) => void;
  onSmartShuffle: () => void;
  onOpenClassipod: () => void;
  onOpenSettings: () => void;
}

/**
 * Dedicated iPadOS / Lokal Tablet Compact Frosted Navigation Rail (78px wide).
 * Maximizes wide-screen content canvas while keeping every destination 1 tap away in ergonomic reach.
 */
export const TabletNavRail: React.FC<TabletNavRailProps> = ({
  activeTab,
  settingsOpen,
  onSelectTab,
  onSmartShuffle,
  onOpenClassipod,
  onOpenSettings,
}) => {
  const railItem = (
    active: boolean,
    icon: React.ReactNode,
    label: string,
    onClick: () => void
  ) => (
    <button
      type="button"
      onClick={onClick}
      className="w-14 py-2 rounded-2xl flex flex-col items-center justify-center gap-1 transition-all cursor-pointer"
      style={
        active
          ? {
              backgroundColor: 'color-mix(in srgb, var(--accent) 15%, transparent)',
              color: 'var(--accent)',
            }
          : { color: 'var(--muted)' }
      }
    >
      {icon}
      <span className="text-[10px] font-medium leading-none">{label}</span>
    </button>
  );

  return (
    <aside
      className="w-[76px] shrink-0 h-full flex flex-col items-center justify-between py-4 select-none"
      style={{
        backgroundColor: 'var(--surface)',
        borderRight: '1px solid var(--border)',
      }}
    >
      <div className="flex flex-col items-center gap-4">
        <img
          src="/assets/branding/lokal_icon.png"
          alt="Lokal"
          className="w-8 h-8 rounded-lg object-cover"
        />

        <nav className="flex flex-col items-center gap-1.5" aria-label="Tablet navigation">
          {railItem(!settingsOpen && activeTab === 'home', <Home size={20} />, 'Home', () =>
            onSelectTab('home')
          )}
          {railItem(!settingsOpen && activeTab === 'library', <Library size={20} />, 'Library', () =>
            onSelectTab('library')
          )}
          {railItem(!settingsOpen && activeTab === 'search', <Search size={20} />, 'Search', () =>
            onSelectTab('search')
          )}
          {railItem(!settingsOpen && activeTab === 'you', <User size={20} />, 'You', () =>
            onSelectTab('you')
          )}
        </nav>
      </div>

      <div className="flex flex-col items-center gap-1.5 pt-3 border-t" style={{ borderColor: 'var(--border)' }}>
        {railItem(false, <Shuffle size={18} />, 'Shuffle', onSmartShuffle)}
        {railItem(false, <Disc3 size={18} />, 'Pod', onOpenClassipod)}
        {railItem(settingsOpen, <Settings size={18} />, 'Settings', onOpenSettings)}
      </div>
    </aside>
  );
};

interface DesktopRightPanelProps {
  track: Track | null;
  queue: Track[];
  currentIndex: number;
  positionMs: number;
  eqEnabled: boolean;
  playbackSpeed: number;
  playbackSettings: PlaybackSettings;
  onSeek: (ms: number) => void;
  onSelectQueueIndex: (idx: number) => void;
  onOpenFullPlayer: () => void;
  onClose: () => void;
}

/**
 * Unboxed Hairline Desktop Right Panel (Now Playing Art + Live Lyrics + Queue + Signal Path).
 */
export const DesktopRightPanel: React.FC<DesktopRightPanelProps> = ({
  track,
  queue,
  currentIndex,
  positionMs,
  eqEnabled,
  playbackSpeed,
  playbackSettings,
  onSeek,
  onSelectQueueIndex,
  onOpenFullPlayer,
  onClose,
}) => {
  const [tab, setTab] = useState<'lyrics' | 'queue' | 'signal'>('lyrics');

  const activeLineIndex = useMemo(() => {
    if (!track?.lyrics?.lines.length) return -1;
    let idx = -1;
    for (let i = 0; i < track.lyrics.lines.length; i++) {
      if (positionMs >= track.lyrics.lines[i].startMs) idx = i;
      else break;
    }
    return idx;
  }, [track, positionMs]);

  const signal = useMemo(() => {
    if (!track) return null;
    return evaluateSignalPath({
      track,
      eqEnabled,
      replayGainEnabled: playbackSettings.replayGain,
      crossfadeSec: playbackSettings.crossfadeSec,
      playbackSpeed,
    });
  }, [track, eqEnabled, playbackSettings.replayGain, playbackSettings.crossfadeSec, playbackSpeed]);

  if (!track) return null;

  return (
    <aside
      className="w-[300px] shrink-0 h-full flex flex-col p-4 gap-3.5 overflow-hidden select-none"
      style={{
        backgroundColor: 'var(--surface)',
        borderLeft: '1px solid var(--border)',
      }}
    >
      <div className="flex items-center justify-between">
        <span className="text-[11.5px] font-medium" style={{ color: 'var(--muted)' }}>
          Now Playing
        </span>
        <div className="flex items-center gap-1">
          <button
            type="button"
            onClick={onOpenFullPlayer}
            title="Expand Full Player"
            className="w-7 h-7 rounded-full flex items-center justify-center cursor-pointer hover:bg-white/6"
            style={{ color: 'var(--muted)' }}
          >
            <Maximize2 size={13} />
          </button>
          <button
            type="button"
            onClick={onClose}
            title="Close side panel"
            className="w-7 h-7 rounded-full flex items-center justify-center cursor-pointer hover:bg-white/6"
            style={{ color: 'var(--muted)' }}
          >
            <X size={14} />
          </button>
        </div>
      </div>

      {/* Artwork + Title */}
      <div className="space-y-2">
        <button
          type="button"
          onClick={onOpenFullPlayer}
          className="w-full aspect-square rounded-xl overflow-hidden block cursor-pointer"
        >
          <Artwork
            src={track.artworkUri}
            alt={track.title}
            seed={track.album}
            className="w-full h-full rounded-xl"
            iconSize={40}
          />
        </button>
        <div className="min-w-0">
          <h3 className="font-display text-[16.5px] truncate" style={{ color: 'var(--text)' }}>
            {track.title}
          </h3>
          <p className="text-[12.5px] truncate" style={{ color: 'var(--muted)' }}>
            {track.artist} · <span className="font-mono-tabular text-[11px]">{formatTrackSpec(track)}</span>
          </p>
        </div>
      </div>

      {/* Clean underlined tabs */}
      <div className="flex items-center gap-4 border-b text-[12px] font-medium shrink-0" style={{ borderColor: 'var(--border)' }}>
        {(
          [
            { id: 'lyrics', icon: Quote, label: 'Lyrics' },
            { id: 'queue', icon: ListMusic, label: 'Queue' },
            { id: 'signal', icon: Activity, label: 'Signal' },
          ] as const
        ).map((item) => {
          const active = tab === item.id;
          return (
            <button
              key={item.id}
              type="button"
              onClick={() => setTab(item.id)}
              className="relative py-2 cursor-pointer transition-colors"
              style={{ color: active ? 'var(--text)' : 'var(--muted)' }}
            >
              {item.label}
              {active && (
                <span
                  className="absolute bottom-0 inset-x-0 h-[2px] rounded-full"
                  style={{ backgroundColor: 'var(--accent)' }}
                />
              )}
            </button>
          );
        })}
      </div>

      {/* Content */}
      <div className="flex-1 min-h-0 overflow-y-auto no-scrollbar">
        {tab === 'lyrics' && (
          <div className="space-y-3 py-1">
            {track.lyrics?.lines.length ? (
              track.lyrics.lines.map((line, idx) => {
                const isActive = idx === activeLineIndex;
                return (
                  <button
                    key={`${line.startMs}_${idx}`}
                    type="button"
                    onClick={() => onSeek(line.startMs)}
                    className="w-full text-left block cursor-pointer transition-opacity"
                    style={{ opacity: isActive ? 1 : 0.45 }}
                  >
                    <p
                      className="font-display text-[14.5px] leading-snug"
                      style={{ color: isActive ? 'var(--accent)' : 'var(--text)' }}
                    >
                      {line.text}
                    </p>
                    {playbackSettings.showTranslation && line.translation && (
                      <p className="text-[11.5px] mt-0.5" style={{ color: 'var(--muted)' }}>
                        {line.translation}
                      </p>
                    )}
                  </button>
                );
              })
            ) : (
              <p className="text-[12.5px] py-3" style={{ color: 'var(--muted)' }}>
                No synced lyrics for this track.
              </p>
            )}
          </div>
        )}

        {tab === 'queue' && (
          <div className="divide-y" style={{ borderColor: 'var(--border)' }}>
            {queue.map((item, idx) => {
              const isCur = idx === currentIndex;
              return (
                <button
                  key={`${item.id}_${idx}`}
                  type="button"
                  onClick={() => onSelectQueueIndex(idx)}
                  className="w-full text-left py-2 flex items-center gap-2.5 cursor-pointer hover:opacity-90"
                  style={{ borderColor: 'var(--border)' }}
                >
                  <Artwork src={item.artworkUri} alt={item.title} className="w-8 h-8 rounded-md" iconSize={12} />
                  <div className="min-w-0 flex-1">
                    <p
                      className="text-[12.5px] font-medium truncate"
                      style={{ color: isCur ? 'var(--accent)' : 'var(--text)' }}
                    >
                      {item.title}
                    </p>
                    <p className="text-[11px] truncate" style={{ color: 'var(--muted)' }}>
                      {item.artist}
                    </p>
                  </div>
                  <span className="font-mono-tabular text-[10.5px]" style={{ color: 'var(--muted2)' }}>
                    {formatTimeMs(item.durationMs)}
                  </span>
                </button>
              );
            })}
          </div>
        )}

        {tab === 'signal' && signal && (
          <div className="space-y-2.5 py-1">
            <p className="text-[12.5px] font-semibold" style={{ color: 'var(--accent)' }}>
              {signal.verdictTitle}
            </p>
            {signal.stages.map((st, idx) => (
              <div key={st.title} className="text-[12px]">
                <p className="font-medium" style={{ color: 'var(--text)' }}>
                  0{idx + 1}. {st.title}
                </p>
                <p style={{ color: 'var(--muted)' }}>{st.detail}</p>
              </div>
            ))}
          </div>
        )}
      </div>
    </aside>
  );
};
