import React, { useMemo, useState } from 'react';
import {
  ArrowDownToLine,
  ArrowUpFromLine,
  Award,
  Check,
  ChevronRight,
  Edit3,
  Flame,
  Laptop,
  Pause,
  Play,
  RefreshCw,
  Search,
  Settings,
  SkipBack,
  SkipForward,
  Sparkles,
  Unlink,
  Volume2,
  Wifi,
  X,
} from 'lucide-react';
import {
  DesktopQueueItem,
  DesktopRemoteState,
  DiscoveredDevice,
  PlayEvent,
  RecapPeriod,
  Track,
} from '../types/lokal';
import { computeMilestones, computeRecapStats, formatTimeMs } from '../core/lokalCore';
import { Artwork } from './Artwork';

type YouSubTab = 'recap' | 'milestones' | 'desktop_link';

interface YouRecapScreenProps {
  profileName: string;
  onChangeProfileName: (name: string) => void;
  tracks: Track[];
  playEvents: PlayEvent[];
  streaksEnabled: boolean;
  discoveredDevices: DiscoveredDevice[];
  desktopRemote: DesktopRemoteState | null;
  desktopQueue: DesktopQueueItem[];
  onConnectDesktop: (device: DiscoveredDevice) => void;
  onDisconnectDesktop: () => void;
  onDesktopCommand: (cmd: 'toggle' | 'next' | 'prev' | 'volume', value?: number) => void;
  onPullFromDesktop: () => void;
  onPushToDesktop: () => void;
  onPlayTrack: (track: Track) => void;
  onOpenSettings: (category?: 'appearance' | 'accounts' | 'sources') => void;
}

/**
 * Compact, Zero-Scroll-Bloat You & Recap + Lokal Link v2 Screen.
 * Clean sub-tabs (`Listening Recap` | `Milestones` | `Desktop Link v2`) keep each view crisp in a single viewport.
 */
export const YouRecapScreen: React.FC<YouRecapScreenProps> = ({
  profileName,
  onChangeProfileName,
  tracks,
  playEvents,
  streaksEnabled,
  discoveredDevices,
  desktopRemote,
  desktopQueue,
  onConnectDesktop,
  onDisconnectDesktop,
  onDesktopCommand,
  onPullFromDesktop,
  onPushToDesktop,
  onPlayTrack,
  onOpenSettings,
}) => {
  const [subTab, setSubTab] = useState<YouSubTab>('recap');
  const [period, setPeriod] = useState<RecapPeriod>('monthly');
  const [editingName, setEditingName] = useState(false);
  const [draftName, setDraftName] = useState(profileName);
  const [storyOpen, setStoryOpen] = useState(false);
  const [storySlide, setStorySlide] = useState(0);
  const [desktopSearch, setDesktopSearch] = useState('');
  const [manualHost, setManualHost] = useState('');

  const recap = useMemo(() => computeRecapStats(playEvents, period), [playEvents, period]);
  const milestones = useMemo(() => computeMilestones(tracks, recap), [tracks, recap]);

  const maxHourVal = Math.max(1, ...recap.hourlyClock);
  const topTrackObj = recap.topTracks[0]
    ? tracks.find((t) => t.id === recap.topTracks[0].trackId)
    : tracks[0];

  const desktopLibraryFiltered = useMemo(() => {
    const q = desktopSearch.trim().toLowerCase();
    if (!q) return tracks.slice(0, 4);
    return tracks
      .filter(
        (t) =>
          t.title.toLowerCase().includes(q) ||
          t.artist.toLowerCase().includes(q) ||
          t.album.toLowerCase().includes(q)
      )
      .slice(0, 6);
  }, [tracks, desktopSearch]);

  const storySlides = [
    {
      kicker: `${period.toUpperCase()} REPLAY`,
      headline: `${Math.round(recap.totalListeningMinutes)} minutes in lossless space.`,
      sub: `Across ${recap.totalPlays} plays, ${recap.uniqueArtists} artists, and ${recap.uniqueTracks} tracks.`,
    },
    {
      kicker: 'YOUR LISTENING ARCHETYPE',
      headline: recap.listeningPersonality,
      sub: `Active ${recap.streakDays}-day listening streak · 100% private local history.`,
    },
    {
      kicker: 'TOP ARTIST',
      headline: recap.topArtists[0]?.artist ?? 'Kira Solis',
      sub: `${recap.topArtists[0]?.playCount ?? 0} plays · ${Math.round(
        recap.topArtists[0]?.listeningMinutes ?? 0
      )} minutes spun.`,
    },
    {
      kicker: 'MOST PLAYED TRACK',
      headline: recap.topTracks[0]?.title ?? 'Midnight Signal',
      sub: `${recap.topTracks[0]?.artist ?? 'Kira Solis'} · ${recap.topTracks[0]?.playCount ?? 0} plays.`,
    },
  ];

  return (
    <div className="space-y-6 pb-4 lokal-view-enter">
      {/* Compact Profile Header + Sub-Tab Strip */}
      <header className="space-y-4 border-b pb-3" style={{ borderColor: 'var(--border)' }}>
        <div className="flex flex-wrap items-center justify-between gap-4">
          <div className="flex items-center gap-3.5">
            <div
              className="w-12 h-12 rounded-full flex items-center justify-center font-display text-[20px] shrink-0"
              style={{
                backgroundColor: 'color-mix(in srgb, var(--accent) 16%, var(--surface))',
                color: 'var(--accent)',
              }}
            >
              {profileName.trim().charAt(0).toUpperCase() || 'L'}
            </div>
            <div>
              {editingName ? (
                <form
                  onSubmit={(e) => {
                    e.preventDefault();
                    if (draftName.trim()) onChangeProfileName(draftName.trim());
                    setEditingName(false);
                  }}
                  className="flex items-center gap-2"
                >
                  <input
                    type="text"
                    value={draftName}
                    onChange={(e) => setDraftName(e.target.value)}
                    autoFocus
                    className="h-8 px-2.5 rounded-lg text-[15px] font-display outline-none"
                    style={{
                      backgroundColor: 'var(--surface2)',
                      border: '1px solid var(--border2)',
                      color: 'var(--text)',
                    }}
                  />
                  <button
                    type="submit"
                    className="w-8 h-8 rounded-full flex items-center justify-center cursor-pointer"
                    style={{ backgroundColor: 'var(--accent)', color: 'var(--on-accent)' }}
                  >
                    <Check size={14} />
                  </button>
                </form>
              ) : (
                <div className="flex items-center gap-1.5">
                  <h1 className="font-display text-[26px] leading-none" style={{ color: 'var(--text)' }}>
                    {profileName}
                  </h1>
                  <button
                    type="button"
                    onClick={() => {
                      setDraftName(profileName);
                      setEditingName(true);
                    }}
                    aria-label="Edit name"
                    className="w-7 h-7 rounded-full flex items-center justify-center cursor-pointer"
                    style={{ color: 'var(--muted)' }}
                  >
                    <Edit3 size={13} />
                  </button>
                </div>
              )}
              <p className="text-[12.5px] mt-0.5 flex items-center gap-2" style={{ color: 'var(--muted)' }}>
                <span>{recap.listeningPersonality}</span>
                {streaksEnabled && (
                  <>
                    <span>·</span>
                    <span className="inline-flex items-center gap-1" style={{ color: 'var(--accent)' }}>
                      <Flame size={12} /> {recap.streakDays}-day streak
                    </span>
                  </>
                )}
              </p>
            </div>
          </div>

          <div className="flex items-center gap-1.5">
            <button
              type="button"
              onClick={() => {
                setStorySlide(0);
                setStoryOpen(true);
              }}
              className="h-9 px-4 rounded-full text-[12.5px] font-semibold flex items-center gap-1.5 cursor-pointer"
              style={{ backgroundColor: 'var(--accent)', color: 'var(--on-accent)' }}
            >
              <Sparkles size={14} />
              Replay Story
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

        {/* Clean horizontal sub-tab navigation */}
        <nav className="flex items-center gap-6 text-[13.5px] font-medium">
          {(
            [
              { id: 'recap', label: 'Listening Recap' },
              { id: 'milestones', label: 'Milestones' },
              {
                id: 'desktop_link',
                label: desktopRemote?.connected
                  ? `Desktop Link (${desktopRemote.deviceName})`
                  : 'Lokal Link v2',
              },
            ] as const
          ).map((tab) => {
            const active = subTab === tab.id;
            return (
              <button
                key={tab.id}
                type="button"
                onClick={() => setSubTab(tab.id)}
                className="relative pb-2 -mb-[13px] cursor-pointer transition-colors whitespace-nowrap"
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

      {/* ===================== RECAP TAB ===================== */}
      {subTab === 'recap' && (
        <div className="space-y-6 lokal-view-enter">
          <div className="flex flex-wrap items-center justify-between gap-4">
            {/* Inline unboxed KPI strip */}
            <div className="flex items-center gap-8 flex-wrap">
              {[
                { label: 'Minutes', value: String(Math.round(recap.totalListeningMinutes)) },
                { label: 'Plays', value: String(recap.totalPlays) },
                { label: 'Artists', value: String(recap.uniqueArtists) },
                { label: 'Tracks', value: String(recap.uniqueTracks) },
              ].map((stat) => (
                <div key={stat.label}>
                  <p className="font-display text-[26px] leading-none tabular-nums" style={{ color: 'var(--text)' }}>
                    {stat.value}
                  </p>
                  <p className="text-[11.5px] mt-1" style={{ color: 'var(--muted)' }}>
                    {stat.label}
                  </p>
                </div>
              ))}
            </div>

            <div className="flex items-center gap-1 p-0.5 rounded-full" style={{ backgroundColor: 'var(--surface2)' }}>
              {(['weekly', 'monthly', 'yearly'] as const).map((p) => (
                <button
                  key={p}
                  type="button"
                  onClick={() => setPeriod(p)}
                  className="h-7 px-3 rounded-full text-[12px] font-medium capitalize cursor-pointer"
                  style={
                    period === p
                      ? { backgroundColor: 'var(--accent)', color: 'var(--on-accent)' }
                      : { color: 'var(--muted)' }
                  }
                >
                  {p}
                </button>
              ))}
            </div>
          </div>

          {/* 3-Column Balanced Single-Viewport Grid */}
          <div className="grid grid-cols-1 lg:grid-cols-3 gap-6 pt-2 border-t" style={{ borderColor: 'var(--border)' }}>
            {/* 24h Rhythm */}
            <div className="space-y-3">
              <h3 className="font-display text-[16px]" style={{ color: 'var(--text)' }}>
                24-Hour Rhythm
              </h3>
              <div className="h-28 flex items-end gap-1 pt-2">
                {recap.hourlyClock.map((count, hour) => {
                  const pct = Math.max(8, Math.round((count / maxHourVal) * 100));
                  return (
                    <div
                      key={hour}
                      title={`${hour}:00 — ${count} plays`}
                      className="flex-1 rounded-t-sm"
                      style={{
                        height: `${pct}%`,
                        backgroundColor: count > 0 ? 'var(--accent)' : 'var(--border)',
                        opacity: count > 0 ? 0.4 + (count / maxHourVal) * 0.6 : 0.4,
                      }}
                    />
                  );
                })}
              </div>
              <div className="flex justify-between font-mono-tabular text-[10.5px]" style={{ color: 'var(--muted2)' }}>
                <span>00h</span>
                <span>06h</span>
                <span>12h</span>
                <span>18h</span>
                <span>23h</span>
              </div>
            </div>

            {/* Top Artists */}
            <div className="space-y-2.5">
              <h3 className="font-display text-[16px]" style={{ color: 'var(--text)' }}>
                Top Artists
              </h3>
              <div className="divide-y" style={{ borderColor: 'var(--border)' }}>
                {recap.topArtists.slice(0, 5).map((a, idx) => (
                  <div key={a.artist} className="py-2 flex items-center justify-between text-[13.5px]" style={{ borderColor: 'var(--border)' }}>
                    <span className="truncate" style={{ color: 'var(--text)' }}>
                      <span className="font-mono-tabular text-[11.5px] mr-2.5" style={{ color: 'var(--muted2)' }}>
                        0{idx + 1}
                      </span>
                      {a.artist}
                    </span>
                    <span className="font-mono-tabular text-[12px]" style={{ color: 'var(--muted)' }}>
                      {a.playCount}×
                    </span>
                  </div>
                ))}
              </div>
            </div>

            {/* Top Tracks */}
            <div className="space-y-2.5">
              <h3 className="font-display text-[16px]" style={{ color: 'var(--text)' }}>
                Top Tracks
              </h3>
              <div className="divide-y" style={{ borderColor: 'var(--border)' }}>
                {recap.topTracks.slice(0, 5).map((t) => {
                  const trackObj = tracks.find((tr) => tr.id === t.trackId);
                  return (
                    <button
                      key={t.trackId}
                      type="button"
                      onClick={() => trackObj && onPlayTrack(trackObj)}
                      className="w-full text-left py-2 flex items-center justify-between gap-2.5 hover:opacity-85 cursor-pointer"
                      style={{ borderColor: 'var(--border)' }}
                    >
                      <div className="flex items-center gap-2.5 min-w-0">
                        <Artwork src={trackObj?.artworkUri} alt={t.title} className="w-8 h-8 rounded-[6px]" iconSize={12} />
                        <div className="min-w-0">
                          <p className="text-[13px] font-medium truncate" style={{ color: 'var(--text)' }}>
                            {t.title}
                          </p>
                          <p className="text-[11px] truncate" style={{ color: 'var(--muted)' }}>
                            {t.artist}
                          </p>
                        </div>
                      </div>
                      <span className="font-mono-tabular text-[11.5px]" style={{ color: 'var(--muted)' }}>
                        {t.playCount}×
                      </span>
                    </button>
                  );
                })}
              </div>
            </div>
          </div>
        </div>
      )}

      {/* ===================== MILESTONES TAB ===================== */}
      {subTab === 'milestones' && (
        <div className="grid grid-cols-1 sm:grid-cols-2 gap-4 lokal-view-enter">
          {milestones.map((m) => (
            <div
              key={m.id}
              className="p-4 rounded-2xl flex items-start justify-between gap-4"
              style={{
                backgroundColor: 'var(--surface)',
                border: m.unlocked
                  ? '1px solid color-mix(in srgb, var(--accent) 42%, var(--border))'
                  : '1px solid var(--border)',
              }}
            >
              <div>
                <p className="font-display text-[16px] flex items-center gap-2" style={{ color: 'var(--text)' }}>
                  <Award size={15} style={{ color: m.unlocked ? 'var(--accent)' : 'var(--muted2)' }} />
                  {m.title}
                </p>
                <p className="text-[12.5px] mt-1" style={{ color: 'var(--muted)' }}>
                  {m.detail}
                </p>
              </div>
              <span
                className="font-mono-tabular text-[11.5px] shrink-0"
                style={{ color: m.unlocked ? 'var(--accent)' : 'var(--muted2)' }}
              >
                {m.progressText}
              </span>
            </div>
          ))}
        </div>
      )}

      {/* ===================== LOKAL LINK v2 DESKTOP TAB ===================== */}
      {subTab === 'desktop_link' && (
        <div className="space-y-5 lokal-view-enter">
          {desktopRemote?.connected ? (
            <div className="grid grid-cols-1 lg:grid-cols-2 gap-6">
              {/* Remote Transport */}
              <div className="p-5 rounded-2xl lokal-surface space-y-4">
                <div className="flex items-center justify-between pb-3 border-b" style={{ borderColor: 'var(--border)' }}>
                  <div className="flex items-center gap-2.5">
                    <span className="w-2 h-2 rounded-full" style={{ backgroundColor: 'var(--green)' }} />
                    <div>
                      <p className="font-display text-[16px]" style={{ color: 'var(--text)' }}>
                        {desktopRemote.deviceName}
                      </p>
                      <p className="font-mono-tabular text-[11px]" style={{ color: 'var(--muted)' }}>
                        {desktopRemote.baseUrl}
                      </p>
                    </div>
                  </div>
                  <button
                    type="button"
                    onClick={onDisconnectDesktop}
                    className="text-[12px] flex items-center gap-1 cursor-pointer"
                    style={{ color: 'var(--red)' }}
                  >
                    <Unlink size={13} /> Disconnect
                  </button>
                </div>

                <div className="flex items-center gap-3.5">
                  <Artwork src={desktopRemote.artworkUrl} alt={desktopRemote.title} className="w-16 h-16 rounded-[10px]" iconSize={20} />
                  <div className="min-w-0">
                    <p className="font-display text-[17px] truncate" style={{ color: 'var(--text)' }}>
                      {desktopRemote.title}
                    </p>
                    <p className="text-[12.5px] truncate" style={{ color: 'var(--muted)' }}>
                      {desktopRemote.artist} · {formatTimeMs(desktopRemote.positionMs)}
                    </p>
                  </div>
                </div>

                <div className="flex items-center justify-between pt-1">
                  <div className="flex items-center gap-2">
                    <button
                      type="button"
                      onClick={() => onDesktopCommand('prev')}
                      className="w-9 h-9 rounded-full flex items-center justify-center cursor-pointer"
                      style={{ backgroundColor: 'var(--surface2)', color: 'var(--text)' }}
                    >
                      <SkipBack size={15} />
                    </button>
                    <button
                      type="button"
                      onClick={() => onDesktopCommand('toggle')}
                      className="w-10 h-10 rounded-full flex items-center justify-center cursor-pointer"
                      style={{ backgroundColor: 'var(--accent)', color: 'var(--on-accent)' }}
                    >
                      {desktopRemote.playing ? (
                        <Pause size={16} className="fill-current" />
                      ) : (
                        <Play size={16} className="fill-current ml-0.5" />
                      )}
                    </button>
                    <button
                      type="button"
                      onClick={() => onDesktopCommand('next')}
                      className="w-9 h-9 rounded-full flex items-center justify-center cursor-pointer"
                      style={{ backgroundColor: 'var(--surface2)', color: 'var(--text)' }}
                    >
                      <SkipForward size={15} />
                    </button>
                  </div>

                  <div className="flex items-center gap-2 w-32">
                    <Volume2 size={14} style={{ color: 'var(--muted)' }} />
                    <input
                      type="range"
                      min={0}
                      max={1}
                      step={0.05}
                      value={desktopRemote.volume}
                      onChange={(e) => onDesktopCommand('volume', Number(e.target.value))}
                      className="flex-1 lokal-slider"
                      style={{
                        background: `linear-gradient(to right, var(--accent) ${desktopRemote.volume * 100}%, var(--border2) ${desktopRemote.volume * 100}%)`,
                        height: '3px',
                        borderRadius: '999px',
                      }}
                    />
                  </div>
                </div>

                <div className="flex items-center gap-2 pt-2 border-t" style={{ borderColor: 'var(--border)' }}>
                  <button
                    type="button"
                    onClick={onPullFromDesktop}
                    className="flex-1 h-9 rounded-full text-[12px] font-semibold flex items-center justify-center gap-1.5 cursor-pointer"
                    style={{ backgroundColor: 'var(--accent)', color: 'var(--on-accent)' }}
                  >
                    <ArrowDownToLine size={13} /> Pull Here
                  </button>
                  <button
                    type="button"
                    onClick={onPushToDesktop}
                    className="flex-1 h-9 rounded-full text-[12px] font-medium flex items-center justify-center gap-1.5 cursor-pointer"
                    style={{ backgroundColor: 'var(--surface2)', color: 'var(--text)' }}
                  >
                    <ArrowUpFromLine size={13} /> Push to Desktop
                  </button>
                </div>
              </div>

              {/* Paired Queue & Search */}
              <div className="space-y-3">
                <div
                  className="flex items-center gap-2 px-3 h-10 rounded-xl"
                  style={{ backgroundColor: 'var(--surface)', border: '1px solid var(--border)' }}
                >
                  <Search size={14} style={{ color: 'var(--muted)' }} />
                  <input
                    type="text"
                    value={desktopSearch}
                    onChange={(e) => setDesktopSearch(e.target.value)}
                    placeholder="Search paired Desktop library…"
                    className="flex-1 bg-transparent text-[13px] outline-none"
                    style={{ color: 'var(--text)' }}
                  />
                </div>
                <div className="divide-y" style={{ borderColor: 'var(--border)' }}>
                  {(desktopSearch.trim()
                    ? desktopLibraryFiltered.map((t) => ({
                        id: t.id,
                        title: t.title,
                        artist: t.artist,
                        durationMs: t.durationMs,
                        isCurrent: false,
                      }))
                    : desktopQueue
                  )
                    .slice(0, 5)
                    .map((q) => (
                      <div key={q.id} className="py-2.5 flex items-center justify-between text-[13px]" style={{ borderColor: 'var(--border)' }}>
                        <div className="min-w-0">
                          <p className="font-medium truncate" style={{ color: q.isCurrent ? 'var(--accent)' : 'var(--text)' }}>
                            {q.title}
                          </p>
                          <p className="text-[11.5px] truncate" style={{ color: 'var(--muted)' }}>
                            {q.artist}
                          </p>
                        </div>
                        <span className="font-mono-tabular text-[11px]" style={{ color: 'var(--muted2)' }}>
                          {formatTimeMs(q.durationMs)}
                        </span>
                      </div>
                    ))}
                </div>
              </div>
            </div>
          ) : (
            <div className="space-y-4">
              <div className="divide-y" style={{ borderColor: 'var(--border)' }}>
                {discoveredDevices.map((dev) => (
                  <div
                    key={dev.id}
                    className="py-3.5 flex items-center justify-between gap-3"
                    style={{ borderColor: 'var(--border)' }}
                  >
                    <div className="flex items-center gap-3 min-w-0">
                      <Laptop size={18} style={{ color: 'var(--accent)' }} />
                      <div className="min-w-0">
                        <p className="font-display text-[15.5px] truncate" style={{ color: 'var(--text)' }}>
                          {dev.name}
                        </p>
                        <p className="text-[12px] truncate" style={{ color: 'var(--muted)' }}>
                          {dev.platform} · {dev.host}:{dev.port}
                        </p>
                      </div>
                    </div>
                    <button
                      type="button"
                      onClick={() => onConnectDesktop(dev)}
                      className="h-9 px-4 rounded-full text-[12.5px] font-semibold cursor-pointer"
                      style={{ backgroundColor: 'var(--accent)', color: 'var(--on-accent)' }}
                    >
                      Pair
                    </button>
                  </div>
                ))}
              </div>

              <form
                onSubmit={(e) => {
                  e.preventDefault();
                  if (!manualHost.trim()) return;
                  onConnectDesktop({
                    id: `manual_${Date.now()}`,
                    name: `Lokal Desktop (${manualHost.trim()})`,
                    platform: 'LAN Direct',
                    version: '2.4.0',
                    host: manualHost.trim(),
                    port: 47832,
                    baseUrl: `http://${manualHost.trim()}:47832`,
                    playing: true,
                    title: topTrackObj?.title ?? 'Midnight Signal',
                    artist: topTrackObj?.artist ?? 'Kira Solis',
                    positionMs: 42_000,
                    durationMs: topTrackObj?.durationMs ?? 214_000,
                    pinRequired: false,
                  });
                  setManualHost('');
                }}
                className="flex items-center gap-2 max-w-md pt-2"
              >
                <div className="flex-1 flex items-center gap-2 px-3 h-10 rounded-xl" style={{ backgroundColor: 'var(--surface)', border: '1px solid var(--border)' }}>
                  <Wifi size={14} style={{ color: 'var(--muted)' }} />
                  <input
                    type="text"
                    value={manualHost}
                    onChange={(e) => setManualHost(e.target.value)}
                    placeholder="Pair by LAN IP (e.g., 192.168.1.24)"
                    className="flex-1 bg-transparent text-[13px] outline-none"
                    style={{ color: 'var(--text)' }}
                  />
                </div>
                <button
                  type="submit"
                  className="h-10 px-4 rounded-xl text-[12.5px] font-medium flex items-center gap-1.5 cursor-pointer"
                  style={{ backgroundColor: 'var(--surface2)', color: 'var(--text)' }}
                >
                  <RefreshCw size={13} /> Connect
                </button>
              </form>
            </div>
          )}
        </div>
      )}

      {/* Replay Story Modal */}
      {storyOpen && (
        <div
          className="fixed inset-0 z-50 flex items-center justify-center p-4"
          style={{ backgroundColor: 'rgba(0,0,0,0.85)', backdropFilter: 'blur(18px)' }}
          onClick={() => setStoryOpen(false)}
        >
          <div
            className="relative w-full max-w-[380px] h-[560px] rounded-[30px] overflow-hidden p-6 flex flex-col justify-between text-white shadow-2xl lokal-sheet-enter select-none"
            style={{
              background: 'linear-gradient(155deg, #1B1824 0%, #0E0E12 58%, #08080A 100%)',
              border: '1px solid rgba(255,255,255,0.14)',
            }}
            onClick={(e) => {
              e.stopPropagation();
              if (storySlide < storySlides.length - 1) setStorySlide((s) => s + 1);
              else setStoryOpen(false);
            }}
          >
            <div className="space-y-4">
              <div className="flex items-center gap-1.5">
                {storySlides.map((_, idx) => (
                  <div key={idx} className="flex-1 h-1 rounded-full bg-white/20 overflow-hidden">
                    <div
                      className="h-full rounded-full transition-all duration-300"
                      style={{
                        width: idx <= storySlide ? '100%' : '0%',
                        backgroundColor: 'var(--accent)',
                      }}
                    />
                  </div>
                ))}
              </div>
              <div className="flex items-center justify-between">
                <span className="font-mono-tabular text-[11px] uppercase tracking-widest text-white/65">
                  {storySlides[storySlide].kicker}
                </span>
                <button
                  type="button"
                  onClick={(e) => {
                    e.stopPropagation();
                    setStoryOpen(false);
                  }}
                  className="w-8 h-8 rounded-full bg-white/10 flex items-center justify-center cursor-pointer"
                >
                  <X size={15} />
                </button>
              </div>
            </div>

            <div className="space-y-4">
              {topTrackObj && storySlide >= 2 && (
                <Artwork src={topTrackObj.artworkUri} alt={topTrackObj.title} className="w-32 h-32 rounded-xl shadow-2xl" iconSize={32} />
              )}
              <h3 className="font-display text-[30px] leading-[1.12] text-white">
                {storySlides[storySlide].headline}
              </h3>
              <p className="text-[14.5px] text-white/75 leading-relaxed">
                {storySlides[storySlide].sub}
              </p>
            </div>

            <div className="flex items-center justify-between text-[12px] text-white/55">
              <span>Lokal Replay</span>
              <span className="flex items-center gap-1 font-medium text-white">
                {storySlide < storySlides.length - 1 ? 'Tap for next' : 'Done'}
                <ChevronRight size={14} />
              </span>
            </div>
          </div>
        </div>
      )}
    </div>
  );
};
