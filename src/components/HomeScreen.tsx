import React, { useMemo, useState } from 'react';
import {
  Ban,
  BookmarkPlus,
  Check,
  Download,
  Link2,
  Play,
  Radio,
  RefreshCw,
  Settings,
  SlidersHorizontal,
  Sparkles,
  UserCheck,
  UserPlus,
  X,
} from 'lucide-react';
import {
  ConnectedAccounts,
  DiscoveryPreferences,
  DiscoveryProviderId,
  FlowConfig,
  FlowMood,
  HomeMode,
  OnlineCatalogItem,
  RadioStation,
  SmartMix,
  Track,
} from '../types/lokal';
import { DISCOVERY_MIX_CARDS, DiscoveryMixCard, NEW_RELEASES } from '../core/demoLibrary';
import { buildFlowQueue, formatTrackSpec } from '../core/lokalCore';
import { Artwork } from './Artwork';
import { CoverFlow, CoverFlowAlbum } from './CoverFlow';
import { TrackRow } from './TrackRow';

const FLOW_MOODS: FlowMood[] = [
  'Focus',
  'Late Night',
  'Warm Analog',
  'High Energy',
  'Melancholic',
  'Audiophile',
];

const DISCOVERY_PROVIDERS: {
  id: Exclude<DiscoveryProviderId, 'all'>;
  label: string;
  tagline: string;
}[] = [
  { id: 'spotify', label: 'Spotify', tagline: 'Pathfinder Mixed for You & Liked sync' },
  { id: 'youtube_music', label: 'YouTube Music', tagline: 'InnerTubeX Supermix, Replay & Videos' },
  { id: 'lastfm', label: 'Last.fm', tagline: 'Scrobble recommendations & Neighbours' },
  { id: 'listenbrainz', label: 'ListenBrainz', tagline: 'Weekly Jams & open exploration' },
  { id: 'addons_radio', label: 'Add-ons & Radio', tagline: 'New releases, HTTP FLAC & Lossless Radio' },
];

const DISCOVERY_SHELVES: { id: string; label: string; provider: Exclude<DiscoveryProviderId, 'all'> }[] = [
  { id: 'spotify_mixed', label: 'Spotify · Mixed for You', provider: 'spotify' },
  { id: 'ytm_mixes', label: 'YouTube Music · Personal Mixes', provider: 'youtube_music' },
  { id: 'lastfm_picks', label: 'Last.fm · Taste Matches', provider: 'lastfm' },
  { id: 'listenbrainz_jams', label: 'ListenBrainz · Weekly Jams', provider: 'listenbrainz' },
  { id: 'new_releases', label: 'New Releases (Multi-Source)', provider: 'addons_radio' },
  { id: 'followed_artists', label: 'Followed Artists', provider: 'addons_radio' },
  { id: 'lossless_radio', label: 'Lossless Internet Radio', provider: 'addons_radio' },
];

interface HomeScreenProps {
  homeMode: HomeMode;
  onChangeHomeMode: (mode: HomeMode) => void;
  tracks: Track[];
  currentTrack: Track | null;
  isPlaying: boolean;
  smartMixes: SmartMix[];
  radioStations: RadioStation[];
  onlineCatalog: OnlineCatalogItem[];
  followedArtists: string[];
  flowConfig: FlowConfig;
  cooldownIds: string[];
  accounts: ConnectedAccounts;
  discoveryPrefs: DiscoveryPreferences;
  onUpdateDiscoveryPrefs: (next: DiscoveryPreferences) => void;
  onUpdateFlowConfig: (next: FlowConfig) => void;
  onPlayTrack: (track: Track, queue?: Track[]) => void;
  onPlayNext: (track: Track) => void;
  onToggleLike: (trackId: string) => void;
  onSmartShuffle: (pool?: Track[]) => void;
  onOpenSettings: (category?: 'appearance' | 'accounts' | 'sources') => void;
  onOpenAlbumDetail: (album: CoverFlowAlbum) => void;
  onSaveFlowPlaylist: (name: string, tracks: Track[]) => void;
  onToggleFollowArtist: (artist: string) => void;
  onPlayRadioStation: (station: RadioStation) => void;
  onStreamOnlineItem: (item: OnlineCatalogItem) => void;
  onDownloadOnlineItem: (item: OnlineCatalogItem) => void;
  onOpenAddToPlaylist: (track: Track) => void;
  onPlayDiscoveryMix: (mix: DiscoveryMixCard) => void;
}

export const HomeScreen: React.FC<HomeScreenProps> = ({
  homeMode,
  onChangeHomeMode,
  tracks,
  currentTrack,
  isPlaying,
  smartMixes,
  radioStations,
  onlineCatalog,
  followedArtists,
  flowConfig,
  cooldownIds,
  accounts,
  discoveryPrefs,
  onUpdateDiscoveryPrefs,
  onUpdateFlowConfig,
  onPlayTrack,
  onPlayNext,
  onToggleLike,
  onSmartShuffle,
  onOpenSettings,
  onOpenAlbumDetail,
  onSaveFlowPlaylist,
  onToggleFollowArtist,
  onPlayRadioStation,
  onStreamOnlineItem,
  onDownloadOnlineItem,
  onOpenAddToPlaylist,
  onPlayDiscoveryMix,
}) => {
  const [localShelf, setLocalShelf] = useState<'mixes' | 'rotation' | 'recent'>('mixes');
  const [selectedProvider, setSelectedProvider] = useState<DiscoveryProviderId>('all');
  const [customizeOpen, setCustomizeOpen] = useState(false);
  const [discoveryRefreshCount, setDiscoveryRefreshCount] = useState(0);
  const [flowSeedNonce, setFlowSeedNonce] = useState(0);

  const greeting = useMemo(() => {
    const h = new Date().getHours();
    if (h < 12) return 'Good morning';
    if (h < 18) return 'Good afternoon';
    return 'Good evening';
  }, []);

  const coverFlowAlbums = useMemo<CoverFlowAlbum[]>(() => {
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

  const recentlyAdded = useMemo(
    () => [...tracks].sort((a, b) => b.addedAt - a.addedAt).slice(0, 6),
    [tracks]
  );

  const recentlyPlayed = useMemo(
    () => [...tracks].sort((a, b) => b.playCount - a.playCount).slice(0, 6),
    [tracks]
  );

  const allGenres = useMemo(
    () => Array.from(new Set(tracks.map((t) => t.genre))).sort(),
    [tracks]
  );

  const flowQueue = useMemo(() => {
    void flowSeedNonce;
    return buildFlowQueue(tracks, flowConfig, cooldownIds).slice(0, 7);
  }, [tracks, flowConfig, cooldownIds, flowSeedNonce]);

  const uniqueArtists = useMemo(() => {
    const map = new Map<string, { artist: string; artworkUri?: string; count: number; genre: string }>();
    for (const t of tracks) {
      const existing = map.get(t.artist);
      if (existing) existing.count += 1;
      else map.set(t.artist, { artist: t.artist, artworkUri: t.artworkUri, count: 1, genre: t.genre });
    }
    return Array.from(map.values());
  }, [tracks]);

  const isProviderEnabled = (pid: Exclude<DiscoveryProviderId, 'all'>) =>
    discoveryPrefs.enabledProviders.includes(pid);

  const isShelfVisible = (shelfId: string, provider: Exclude<DiscoveryProviderId, 'all'>) => {
    if (!isProviderEnabled(provider)) return false;
    if (discoveryPrefs.hiddenShelves.includes(shelfId)) return false;
    if (selectedProvider !== 'all' && selectedProvider !== provider) return false;
    return true;
  };

  const toggleProvider = (pid: Exclude<DiscoveryProviderId, 'all'>) => {
    const exists = discoveryPrefs.enabledProviders.includes(pid);
    const next = exists
      ? discoveryPrefs.enabledProviders.filter((p) => p !== pid)
      : [...discoveryPrefs.enabledProviders, pid];
    if (next.length === 0) return;
    onUpdateDiscoveryPrefs({ ...discoveryPrefs, enabledProviders: next });
    if (selectedProvider === pid && exists) setSelectedProvider('all');
  };

  const toggleShelf = (shelfId: string) => {
    const hidden = discoveryPrefs.hiddenShelves.includes(shelfId);
    const next = hidden
      ? discoveryPrefs.hiddenShelves.filter((id) => id !== shelfId)
      : [...discoveryPrefs.hiddenShelves, shelfId];
    onUpdateDiscoveryPrefs({ ...discoveryPrefs, hiddenShelves: next });
  };

  const renderMixShelf = (
    shelfId: string,
    title: string,
    subtitle: string,
    provider: 'spotify' | 'youtube_music' | 'lastfm' | 'listenbrainz',
    isConnected: boolean,
    connectLabel: string
  ) => {
    if (!isShelfVisible(shelfId, provider)) return null;
    void discoveryRefreshCount;
    const cards = DISCOVERY_MIX_CARDS.filter((c) => c.shelfId === shelfId);

    return (
      <section key={shelfId} className="space-y-3 pt-1">
        <div className="flex flex-wrap items-center justify-between gap-2">
          <div>
            <h2 className="font-display text-[18px] leading-tight" style={{ color: 'var(--text)' }}>
              {title}
            </h2>
            <p className="text-[12px]" style={{ color: 'var(--muted)' }}>
              {subtitle}
            </p>
          </div>
          {!isConnected ? (
            <button
              type="button"
              onClick={() => onOpenSettings('accounts')}
              className="h-8 px-3.5 rounded-full text-[12px] font-semibold flex items-center gap-1.5 cursor-pointer lokal-pill-chip"
              style={{ backgroundColor: 'var(--accent)', color: 'var(--on-accent)' }}
            >
              <Link2 size={13} /> {connectLabel}
            </button>
          ) : (
            <button
              type="button"
              onClick={() => onOpenSettings('accounts')}
              className="text-[12px] font-medium hover:underline cursor-pointer"
              style={{ color: 'var(--muted)' }}
            >
              Session Connected
            </button>
          )}
        </div>

        {!isConnected ? (
          <div
            className="p-4 rounded-2xl flex flex-wrap items-center justify-between gap-3"
            style={{ backgroundColor: 'var(--surface)', border: '1px solid var(--border)' }}
          >
            <p className="text-[13px]" style={{ color: 'var(--muted)' }}>
              Sign in to <strong style={{ color: 'var(--text)' }}>{title.split('·')[0]}</strong> in Settings → Accounts to pull your live personal mixes and match them against your local library.
            </p>
            <button
              type="button"
              onClick={() => onOpenSettings('accounts')}
              className="h-8 px-3.5 rounded-full text-[12px] font-semibold cursor-pointer"
              style={{ backgroundColor: 'var(--surface2)', color: 'var(--text)' }}
            >
              Open Account Setup
            </button>
          </div>
        ) : (
          <div className="grid grid-cols-2 lg:grid-cols-4 gap-4">
            {cards.map((card) => (
              <button
                key={card.id}
                type="button"
                onClick={() => onPlayDiscoveryMix(card)}
                className="group text-left space-y-2.5 cursor-pointer"
              >
                <div className="relative aspect-square rounded-[12px] overflow-hidden shadow-md">
                  <Artwork
                    src={card.artworkUri}
                    alt={card.title}
                    className="w-full h-full rounded-[12px] group-hover:scale-105 transition-transform duration-500"
                    iconSize={30}
                  />
                  <div className="absolute inset-0 bg-gradient-to-t from-black/75 via-transparent to-black/15" />
                  <span className="absolute top-2.5 left-2.5 px-2 py-0.5 rounded-full bg-black/60 backdrop-blur-md text-[10px] font-medium text-white/90">
                    {card.badge}
                  </span>
                  <div className="absolute bottom-2.5 right-2.5 w-10 h-10 rounded-full flex items-center justify-center shadow-lg opacity-0 group-hover:opacity-100 translate-y-1 group-hover:translate-y-0 transition-all lokal-pad-spring" style={{ backgroundColor: 'var(--accent)', color: 'var(--on-accent)' }}>
                    <Play size={16} className="fill-current ml-0.5" />
                  </div>
                </div>
                <div className="min-w-0">
                  <h3 className="font-display text-[15.5px] truncate" style={{ color: 'var(--text)' }}>
                    {card.title}
                  </h3>
                  <p className="text-[12px] line-clamp-1" style={{ color: 'var(--muted)' }}>
                    {card.subtitle}
                  </p>
                  <p className="font-mono-tabular text-[11px] mt-0.5" style={{ color: 'var(--muted2)' }}>
                    {card.trackCount} tracks · {card.matchedLocalCount} local matches
                  </p>
                </div>
              </button>
            ))}
          </div>
        )}
      </section>
    );
  };

  return (
    <div className="space-y-6 pb-4 lokal-view-enter">
      {/* Seamless Unified Header (matching non-native Home → Library → You top-right rhythm, zero button clutter) */}
      <header className="flex flex-wrap items-center justify-between gap-4 pb-3 border-b" style={{ borderColor: 'var(--border)' }}>
        <div className="flex items-center gap-5 flex-wrap">
          <div className="flex items-center gap-2.5">
            <div className="w-8 h-8 rounded-lg overflow-hidden shrink-0">
              <img src="/assets/branding/lokal_icon.png" alt="Lokal" className="w-full h-full object-cover" />
            </div>
            <h1 className="font-display text-[25px] sm:text-[27px] leading-none" style={{ color: 'var(--text)' }}>
              {greeting}
            </h1>
          </div>

          <nav className="flex items-center gap-5 text-[13.5px] font-medium" role="tablist" aria-label="Home mode">
            {(
              [
                { id: 'local', label: 'Local' },
                { id: 'discovery', label: 'Discovery' },
                { id: 'flow', label: 'Flow' },
              ] as const
            ).map((tab) => {
              const active = homeMode === tab.id;
              return (
                <button
                  key={tab.id}
                  type="button"
                  role="tab"
                  aria-selected={active}
                  onClick={() => onChangeHomeMode(tab.id)}
                  className="relative py-1 transition-colors cursor-pointer whitespace-nowrap"
                  style={{ color: active ? 'var(--text)' : 'var(--muted)' }}
                >
                  {tab.label}
                  {active && (
                    <span
                      className="absolute -bottom-[14px] inset-x-0 h-[2px] rounded-full"
                      style={{ backgroundColor: 'var(--accent)' }}
                    />
                  )}
                </button>
              );
            })}
          </nav>
        </div>

        {/* Clean Top-Right Settings Action */}
        <div className="flex items-center gap-1.5">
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
      </header>

      {/* ===================== LOCAL MODE (Unboxed 1:1 Apple Cover Flow + Switchable Shelf) ===================== */}
      {homeMode === 'local' && (
        <div className="space-y-6 lokal-view-enter">
          <CoverFlow
            albums={coverFlowAlbums}
            onPlayAlbum={(album, shuffle) => {
              if (shuffle) onSmartShuffle(album.tracks);
              else if (album.tracks[0]) onPlayTrack(album.tracks[0], album.tracks);
            }}
            onSelectAlbum={onOpenAlbumDetail}
          />

          <section className="space-y-3 pt-2 border-t" style={{ borderColor: 'var(--border)' }}>
            <div className="flex items-center justify-between gap-3">
              <div className="flex items-center gap-5 text-[13.5px] font-medium">
                {(
                  [
                    { id: 'mixes', label: 'Made for You' },
                    { id: 'rotation', label: 'Heavy Rotation' },
                    { id: 'recent', label: 'Recently Added' },
                  ] as const
                ).map((s) => {
                  const active = localShelf === s.id;
                  return (
                    <button
                      key={s.id}
                      type="button"
                      onClick={() => setLocalShelf(s.id)}
                      className="relative pb-1.5 transition-colors cursor-pointer whitespace-nowrap"
                      style={{ color: active ? 'var(--text)' : 'var(--muted)' }}
                    >
                      {s.label}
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

              {localShelf !== 'mixes' && (
                <button
                  type="button"
                  onClick={() => {
                    const list = localShelf === 'rotation' ? recentlyPlayed : recentlyAdded;
                    if (list[0]) onPlayTrack(list[0], list);
                  }}
                  className="text-[12px] font-medium cursor-pointer hover:underline"
                  style={{ color: 'var(--accent)' }}
                >
                  Play all
                </button>
              )}
            </div>

            {localShelf === 'mixes' ? (
              <div className="grid grid-cols-2 lg:grid-cols-4 gap-4">
                {smartMixes.map((mix) => {
                  const lead = mix.tracks[0];
                  return (
                    <button
                      key={mix.id}
                      type="button"
                      onClick={() => lead && onPlayTrack(lead, mix.tracks)}
                      className="group text-left rounded-xl p-2 -mx-2 lokal-card-interactive cursor-pointer flex items-center gap-3.5"
                    >
                      <div className="relative w-16 h-16 shrink-0 rounded-[8px] overflow-hidden">
                        <Artwork
                          src={lead?.artworkUri}
                          alt={mix.title}
                          seed={mix.title}
                          className="w-full h-full rounded-[8px]"
                          iconSize={22}
                        />
                        <div className="absolute inset-0 bg-black/45 opacity-0 group-hover:opacity-100 transition-opacity flex items-center justify-center">
                          <Play size={18} className="fill-white text-white ml-0.5" />
                        </div>
                      </div>
                      <div className="min-w-0">
                        <p className="text-[11px] font-medium" style={{ color: 'var(--muted)' }}>
                          {mix.category} · {mix.tracks.length}
                        </p>
                        <h3 className="font-display text-[15.5px] truncate mt-0.5" style={{ color: 'var(--text)' }}>
                          {mix.title}
                        </h3>
                        <p className="text-[12px] truncate" style={{ color: 'var(--muted)' }}>
                          {mix.subtitle}
                        </p>
                      </div>
                    </button>
                  );
                })}
              </div>
            ) : (
              <div className="grid grid-cols-1 lg:grid-cols-2 gap-x-6 divide-y lg:divide-y-0" style={{ borderColor: 'var(--border)' }}>
                {(localShelf === 'rotation' ? recentlyPlayed : recentlyAdded).map((track, idx) => (
                  <TrackRow
                    key={track.id}
                    track={track}
                    index={idx}
                    isCurrent={currentTrack?.id === track.id}
                    isPlaying={isPlaying}
                    onPlay={() =>
                      onPlayTrack(
                        track,
                        localShelf === 'rotation' ? recentlyPlayed : recentlyAdded
                      )
                    }
                    onToggleLike={() => onToggleLike(track.id)}
                    onPlayNext={() => onPlayNext(track)}
                    onAddToPlaylist={() => onOpenAddToPlaylist(track)}
                  />
                ))}
              </div>
            )}
          </section>
        </div>
      )}

      {/* ===================== MULTI-PROVIDER DISCOVERY MODE (Spotify · YouTube Music · Last.fm · ListenBrainz · Customizer) ===================== */}
      {homeMode === 'discovery' && (
        <div className="space-y-6 lokal-view-enter">
          {/* Provider Switcher Strip + Customize Shelves Button */}
          <div className="flex flex-wrap items-center justify-between gap-3 pb-3 border-b" style={{ borderColor: 'var(--border)' }}>
            <div className="flex items-center gap-1.5 overflow-x-auto no-scrollbar">
              <button
                type="button"
                onClick={() => setSelectedProvider('all')}
                className="h-8 px-3.5 rounded-full text-[12.5px] font-medium cursor-pointer shrink-0 lokal-pill-chip"
                style={
                  selectedProvider === 'all'
                    ? { backgroundColor: 'var(--accent)', color: 'var(--on-accent)' }
                    : { backgroundColor: 'var(--surface2)', color: 'var(--muted)' }
                }
              >
                All Sources
              </button>
              {DISCOVERY_PROVIDERS.filter((p) => isProviderEnabled(p.id)).map((p) => {
                const active = selectedProvider === p.id;
                return (
                  <button
                    key={p.id}
                    type="button"
                    onClick={() => setSelectedProvider(p.id)}
                    className="h-8 px-3.5 rounded-full text-[12.5px] font-medium cursor-pointer shrink-0 lokal-pill-chip"
                    style={
                      active
                        ? { backgroundColor: 'var(--accent)', color: 'var(--on-accent)' }
                        : { backgroundColor: 'var(--surface2)', color: 'var(--text)' }
                    }
                  >
                    {p.label}
                  </button>
                );
              })}
            </div>

            <div className="flex items-center gap-1.5 shrink-0">
              <button
                type="button"
                onClick={() => setDiscoveryRefreshCount((c) => c + 1)}
                title="Force refresh Discovery shelves"
                className="h-8 px-3 rounded-full text-[12px] font-medium flex items-center gap-1.5 cursor-pointer lokal-pill-chip"
                style={{ backgroundColor: 'var(--surface2)', color: 'var(--muted)' }}
              >
                <RefreshCw size={12} /> Refresh
              </button>
              <button
                type="button"
                onClick={() => setCustomizeOpen((v) => !v)}
                className="h-8 px-3 rounded-full text-[12px] font-semibold flex items-center gap-1.5 cursor-pointer lokal-pill-chip"
                style={
                  customizeOpen
                    ? { backgroundColor: 'var(--accent)', color: 'var(--on-accent)' }
                    : { backgroundColor: 'var(--surface2)', color: 'var(--text)' }
                }
              >
                <SlidersHorizontal size={12} /> Customize Feed
              </button>
            </div>
          </div>

          {/* Interactive Discovery Provider & Shelf Customizer Drawer */}
          {customizeOpen && (
            <div
              className="rounded-2xl p-4 sm:p-5 space-y-4 lokal-view-enter"
              style={{ backgroundColor: 'var(--surface)', border: '1px solid var(--border)' }}
            >
              <div className="flex items-center justify-between">
                <div>
                  <h3 className="font-display text-[16px]" style={{ color: 'var(--text)' }}>
                    Choose What You See in Discovery
                  </h3>
                  <p className="text-[12px]" style={{ color: 'var(--muted)' }}>
                    Enable or hide individual providers and shelves — changes apply instantly and persist.
                  </p>
                </div>
                <button
                  type="button"
                  onClick={() => setCustomizeOpen(false)}
                  className="w-8 h-8 rounded-full flex items-center justify-center cursor-pointer"
                  style={{ backgroundColor: 'var(--surface2)', color: 'var(--text)' }}
                >
                  <X size={14} />
                </button>
              </div>

              <div className="grid grid-cols-1 md:grid-cols-2 gap-4">
                <div className="space-y-2">
                  <p className="text-[11.5px] font-semibold uppercase tracking-wider" style={{ color: 'var(--muted)' }}>
                    Discovery Providers
                  </p>
                  <div className="space-y-1.5">
                    {DISCOVERY_PROVIDERS.map((p) => {
                      const on = isProviderEnabled(p.id);
                      return (
                        <button
                          key={p.id}
                          type="button"
                          onClick={() => toggleProvider(p.id)}
                          className="w-full px-3 py-2 rounded-xl text-left flex items-center justify-between gap-2 cursor-pointer"
                          style={{ backgroundColor: 'var(--surface2)' }}
                        >
                          <div className="min-w-0">
                            <p className="text-[13px] font-medium" style={{ color: 'var(--text)' }}>
                              {p.label}
                            </p>
                            <p className="text-[11px] truncate" style={{ color: 'var(--muted)' }}>
                              {p.tagline}
                            </p>
                          </div>
                          <span
                            className="w-5 h-5 rounded-full flex items-center justify-center shrink-0"
                            style={
                              on
                                ? { backgroundColor: 'var(--accent)', color: 'var(--on-accent)' }
                                : { backgroundColor: 'var(--border2)', color: 'transparent' }
                            }
                          >
                            <Check size={12} />
                          </span>
                        </button>
                      );
                    })}
                  </div>
                </div>

                <div className="space-y-2">
                  <p className="text-[11.5px] font-semibold uppercase tracking-wider" style={{ color: 'var(--muted)' }}>
                    Visible Shelves
                  </p>
                  <div className="space-y-1.5">
                    {DISCOVERY_SHELVES.map((sh) => {
                      const visible = !discoveryPrefs.hiddenShelves.includes(sh.id);
                      return (
                        <button
                          key={sh.id}
                          type="button"
                          onClick={() => toggleShelf(sh.id)}
                          className="w-full px-3 py-2 rounded-xl text-left flex items-center justify-between gap-2 cursor-pointer"
                          style={{ backgroundColor: 'var(--surface2)' }}
                        >
                          <span className="text-[13px] font-medium" style={{ color: 'var(--text)' }}>
                            {sh.label}
                          </span>
                          <span
                            className="w-5 h-5 rounded-full flex items-center justify-center shrink-0"
                            style={
                              visible
                                ? { backgroundColor: 'var(--accent)', color: 'var(--on-accent)' }
                                : { backgroundColor: 'var(--border2)', color: 'transparent' }
                            }
                          >
                            <Check size={12} />
                          </span>
                        </button>
                      );
                    })}
                  </div>
                </div>
              </div>
            </div>
          )}

          {/* Spotify · Mixed for You */}
          {renderMixShelf(
            'spotify_mixed',
            'Spotify · Mixed for You',
            accounts.spotify.connected
              ? `WebPlayer / Pathfinder session (${accounts.spotify.username}) · matches local tracks first, resolves rest via add-ons`
              : 'Connect Spotify cookie or OAuth session to unlock personal mixes',
            'spotify',
            accounts.spotify.connected,
            'Connect Spotify'
          )}

          {/* YouTube Music · Personal Mixes & Supermix */}
          {renderMixShelf(
            'ytm_mixes',
            'YouTube Music · Personal Mixes',
            accounts.youtubeMusic.connected
              ? `Signed in (${accounts.youtubeMusic.username} · ${accounts.youtubeMusic.resolverClient ?? 'InnerTubeX'}) · direct playback & official video matching`
              : 'Sign in to YouTube Music for Quick Picks, My Supermix & Replay Mix',
            'youtube_music',
            accounts.youtubeMusic.connected,
            'Sign in to YouTube Music'
          )}

          {/* Last.fm · Taste Matches */}
          {renderMixShelf(
            'lastfm_picks',
            'Last.fm · Taste Matches',
            accounts.lastFm.connected
              ? `Scrobble graph for ${accounts.lastFm.username} · Recommended & Neighbours`
              : 'Link Last.fm in Accounts to receive scrobble-based mixes',
            'lastfm',
            accounts.lastFm.connected,
            'Link Last.fm'
          )}

          {/* ListenBrainz · Weekly Jams */}
          {renderMixShelf(
            'listenbrainz_jams',
            'ListenBrainz · Weekly Jams & Exploration',
            accounts.listenBrainz.connected
              ? `Open-source collaborative filtering for ${accounts.listenBrainz.username}`
              : 'Link ListenBrainz to unlock Weekly Jams & Weekly Exploration',
            'listenbrainz',
            accounts.listenBrainz.connected,
            'Link ListenBrainz'
          )}

          {/* New Releases (Multi-Source) */}
          {isShelfVisible('new_releases', 'addons_radio') && (
            <section className="space-y-3 pt-1">
              <div className="flex items-center justify-between">
                <div>
                  <h2 className="font-display text-[18px]" style={{ color: 'var(--text)' }}>
                    New Releases · Lossless & Streaming
                  </h2>
                  <p className="text-[12px]" style={{ color: 'var(--muted)' }}>
                    Stream immediately or save Hi-Res FLAC via HTTP Lossless Add-ons & Soulseek
                  </p>
                </div>
              </div>
              <div className="grid grid-cols-2 lg:grid-cols-4 gap-4">
                {NEW_RELEASES.map((rel) => {
                  const catalogItem = onlineCatalog.find((c) => c.id === rel.catalogItemId);
                  return (
                    <div key={rel.id} className="group space-y-2">
                      <div className="relative aspect-square rounded-[12px] overflow-hidden">
                        <Artwork src={rel.artworkUri} alt={rel.title} className="w-full h-full rounded-[12px]" iconSize={32} />
                        {catalogItem && (
                          <div className="absolute inset-0 bg-black/45 opacity-0 group-hover:opacity-100 transition-opacity flex items-center justify-center gap-2">
                            <button
                              type="button"
                              onClick={() => onStreamOnlineItem(catalogItem)}
                              className="h-9 px-4 rounded-full text-[12px] font-semibold flex items-center gap-1.5 cursor-pointer"
                              style={{ backgroundColor: 'var(--accent)', color: 'var(--on-accent)' }}
                            >
                              <Play size={12} className="fill-current" /> Stream
                            </button>
                            <button
                              type="button"
                              onClick={() => onDownloadOnlineItem(catalogItem)}
                              aria-label="Download"
                              className="w-9 h-9 rounded-full bg-black/65 text-white flex items-center justify-center cursor-pointer"
                            >
                              <Download size={14} />
                            </button>
                          </div>
                        )}
                      </div>
                      <div className="min-w-0">
                        <p className="text-[11px]" style={{ color: 'var(--muted)' }}>
                          {rel.type} · {rel.releaseDate}
                        </p>
                        <h3 className="font-display text-[15.5px] truncate mt-0.5" style={{ color: 'var(--text)' }}>
                          {rel.title}
                        </h3>
                        <p className="text-[12px] truncate" style={{ color: 'var(--muted)' }}>
                          {rel.artist} · <span className="font-mono-tabular text-[11px]">{rel.formatLabel}</span>
                        </p>
                      </div>
                    </div>
                  );
                })}
              </div>
            </section>
          )}

          {/* Followed Artists & Lossless Radio */}
          {isShelfVisible('followed_artists', 'addons_radio') && (
            <section className="space-y-3 pt-1">
              <h2 className="font-display text-[18px]" style={{ color: 'var(--text)' }}>
                Followed Artists ({followedArtists.length})
              </h2>
              <div className="grid grid-cols-1 sm:grid-cols-2 lg:grid-cols-3 gap-x-6">
                {uniqueArtists.slice(0, 6).map((a) => {
                  const isFollowing = followedArtists.includes(a.artist);
                  return (
                    <div
                      key={a.artist}
                      className="py-2.5 flex items-center justify-between gap-3 border-b"
                      style={{ borderColor: 'var(--border)' }}
                    >
                      <div className="flex items-center gap-3 min-w-0">
                        <Artwork src={a.artworkUri} alt={a.artist} className="w-11 h-11 rounded-full" iconSize={16} />
                        <div className="min-w-0">
                          <p className="text-[14px] font-medium truncate" style={{ color: 'var(--text)' }}>
                            {a.artist}
                          </p>
                          <p className="text-[11.5px] truncate" style={{ color: 'var(--muted)' }}>
                            {a.genre} · {a.count} local tracks
                          </p>
                        </div>
                      </div>
                      <button
                        type="button"
                        onClick={() => onToggleFollowArtist(a.artist)}
                        className="h-7 px-3 rounded-full text-[11.5px] font-medium flex items-center gap-1 shrink-0 cursor-pointer"
                        style={
                          isFollowing
                            ? { backgroundColor: 'var(--surface2)', color: 'var(--text)' }
                            : { backgroundColor: 'var(--accent)', color: 'var(--on-accent)' }
                        }
                      >
                        {isFollowing ? <UserCheck size={12} /> : <UserPlus size={12} />}
                        {isFollowing ? 'Following' : 'Follow'}
                      </button>
                    </div>
                  );
                })}
              </div>
            </section>
          )}

          {isShelfVisible('lossless_radio', 'addons_radio') && (
            <section className="space-y-3 pt-1">
              <h2 className="font-display text-[18px]" style={{ color: 'var(--text)' }}>
                Lossless Internet Radio
              </h2>
              <div className="grid grid-cols-1 md:grid-cols-2 gap-x-6">
                {radioStations.map((station) => (
                  <button
                    key={station.id}
                    type="button"
                    onClick={() => onPlayRadioStation(station)}
                    className="text-left py-3 flex items-center gap-3.5 border-b hover:opacity-85 transition-opacity cursor-pointer"
                    style={{ borderColor: 'var(--border)' }}
                  >
                    <Artwork src={station.artworkUri} alt={station.name} className="w-12 h-12 rounded-[10px]" iconSize={18} />
                    <div className="min-w-0 flex-1">
                      <p className="font-display text-[15px] truncate flex items-center gap-1.5" style={{ color: 'var(--text)' }}>
                        <Radio size={13} style={{ color: 'var(--accent)' }} />
                        {station.name}
                      </p>
                      <p className="text-[12px] truncate" style={{ color: 'var(--muted)' }}>
                        {station.tagline} · {station.codec} {station.bitrateKbps} kbps
                      </p>
                    </div>
                  </button>
                ))}
              </div>
            </section>
          )}
        </div>
      )}

      {/* ===================== FLOW MODE (Side-by-Side Single-Viewport Studio Console) ===================== */}
      {homeMode === 'flow' && (
        <div className="grid grid-cols-1 lg:grid-cols-12 gap-6 items-start lokal-view-enter">
          <div
            className="lg:col-span-5 rounded-2xl p-5 space-y-5 relative overflow-hidden"
            style={{ backgroundColor: 'var(--surface)', border: '1px solid var(--border)' }}
          >
            <div className="absolute inset-0 opacity-15 pointer-events-none lokal-flow-gradient" aria-hidden="true" />
            <div className="relative z-10 space-y-4">
              <div>
                <p className="text-[11.5px] font-medium flex items-center gap-1.5" style={{ color: 'var(--accent)' }}>
                  <Sparkles size={13} /> Infinite Flow Radio
                </p>
                <h2 className="font-display text-[26px] leading-tight mt-0.5" style={{ color: 'var(--text)' }}>
                  {flowConfig.mood}
                </h2>
              </div>

              <div className="flex flex-wrap gap-1.5">
                {FLOW_MOODS.map((mood) => {
                  const active = flowConfig.mood === mood;
                  return (
                    <button
                      key={mood}
                      type="button"
                      onClick={() => onUpdateFlowConfig({ ...flowConfig, mood })}
                      className="h-8 px-3 rounded-full text-[12px] font-medium cursor-pointer transition-colors"
                      style={
                        active
                          ? { backgroundColor: 'var(--text)', color: 'var(--bg)' }
                          : { backgroundColor: 'var(--surface2)', color: 'var(--muted)' }
                      }
                    >
                      {mood}
                    </button>
                  );
                })}
              </div>

              <div className="space-y-3 pt-1">
                <div>
                  <div className="flex justify-between text-[11.5px] mb-1">
                    <span style={{ color: 'var(--muted)' }}>Familiar ↔ Deep Cuts</span>
                    <span className="font-mono-tabular" style={{ color: 'var(--text)' }}>
                      {flowConfig.discoveryAxis}%
                    </span>
                  </div>
                  <input
                    type="range"
                    min={0}
                    max={100}
                    value={flowConfig.discoveryAxis}
                    onChange={(e) =>
                      onUpdateFlowConfig({ ...flowConfig, discoveryAxis: Number(e.target.value) })
                    }
                    className="w-full lokal-slider"
                    style={{
                      background: `linear-gradient(to right, var(--accent) ${flowConfig.discoveryAxis}%, var(--border2) ${flowConfig.discoveryAxis}%)`,
                      height: '3px',
                      borderRadius: '999px',
                    }}
                  />
                </div>

                <div>
                  <div className="flex justify-between text-[11.5px] mb-1">
                    <span style={{ color: 'var(--muted)' }}>Calm ↔ Energetic</span>
                    <span className="font-mono-tabular" style={{ color: 'var(--text)' }}>
                      {flowConfig.energyAxis}%
                    </span>
                  </div>
                  <input
                    type="range"
                    min={0}
                    max={100}
                    value={flowConfig.energyAxis}
                    onChange={(e) =>
                      onUpdateFlowConfig({ ...flowConfig, energyAxis: Number(e.target.value) })
                    }
                    className="w-full lokal-slider"
                    style={{
                      background: `linear-gradient(to right, var(--accent) ${flowConfig.energyAxis}%, var(--border2) ${flowConfig.energyAxis}%)`,
                      height: '3px',
                      borderRadius: '999px',
                    }}
                  />
                </div>
              </div>

              <div className="space-y-2.5 pt-1">
                <label className="flex items-center gap-2 text-[12.5px] cursor-pointer" style={{ color: 'var(--text)' }}>
                  <input
                    type="checkbox"
                    checked={flowConfig.losslessOnly}
                    onChange={(e) =>
                      onUpdateFlowConfig({ ...flowConfig, losslessOnly: e.target.checked })
                    }
                    className="accent-[var(--accent)]"
                  />
                  Lossless & Hi-Res only
                </label>

                <div className="flex flex-wrap gap-1.5">
                  {allGenres.map((genre) => {
                    const excluded = flowConfig.excludedGenres.includes(genre);
                    return (
                      <button
                        key={genre}
                        type="button"
                        onClick={() => {
                          const next = excluded
                            ? flowConfig.excludedGenres.filter((g) => g !== genre)
                            : [...flowConfig.excludedGenres, genre];
                          onUpdateFlowConfig({ ...flowConfig, excludedGenres: next });
                        }}
                        className="h-7 px-2.5 rounded-full text-[11.5px] flex items-center gap-1 cursor-pointer"
                        style={
                          excluded
                            ? { backgroundColor: 'color-mix(in srgb, var(--red) 15%, transparent)', color: 'var(--red)' }
                            : { backgroundColor: 'var(--surface2)', color: 'var(--muted)' }
                        }
                      >
                        {excluded ? <X size={11} /> : <Check size={11} />}
                        {genre}
                      </button>
                    );
                  })}
                </div>
              </div>

              <div className="flex items-center gap-2 pt-1">
                <button
                  type="button"
                  onClick={() => flowQueue[0] && onPlayTrack(flowQueue[0], flowQueue)}
                  className="flex-1 h-10 rounded-full text-[13px] font-semibold flex items-center justify-center gap-1.5 cursor-pointer"
                  style={{ backgroundColor: 'var(--accent)', color: 'var(--on-accent)' }}
                >
                  <Play size={14} className="fill-current" />
                  Start Flow
                </button>
                <button
                  type="button"
                  onClick={() => setFlowSeedNonce((n) => n + 1)}
                  title="Refresh queue"
                  className="w-10 h-10 rounded-full flex items-center justify-center cursor-pointer"
                  style={{ backgroundColor: 'var(--surface2)', color: 'var(--text)' }}
                >
                  <RefreshCw size={14} />
                </button>
                <button
                  type="button"
                  onClick={() => onSaveFlowPlaylist(`Flow · ${flowConfig.mood}`, flowQueue)}
                  title="Save Flow as Playlist"
                  className="w-10 h-10 rounded-full flex items-center justify-center cursor-pointer"
                  style={{ backgroundColor: 'var(--surface2)', color: 'var(--text)' }}
                >
                  <BookmarkPlus size={15} />
                </button>
              </div>
            </div>
          </div>

          <div className="lg:col-span-7 space-y-2">
            <div className="flex items-center justify-between px-1">
              <p className="text-[12.5px] font-medium" style={{ color: 'var(--muted)' }}>
                Generated Queue ({flowQueue.length})
              </p>
              {flowConfig.bannedTrackIds.length > 0 && (
                <button
                  type="button"
                  onClick={() => onUpdateFlowConfig({ ...flowConfig, bannedTrackIds: [] })}
                  className="text-[12px] hover:underline cursor-pointer"
                  style={{ color: 'var(--accent)' }}
                >
                  Restore {flowConfig.bannedTrackIds.length} banned
                </button>
              )}
            </div>
            <div className="divide-y" style={{ borderColor: 'var(--border)' }}>
              {flowQueue.map((track, idx) => (
                <div key={track.id} className="flex items-center gap-1" style={{ borderColor: 'var(--border)' }}>
                  <div className="flex-1 min-w-0">
                    <TrackRow
                      track={track}
                      index={idx}
                      isCurrent={currentTrack?.id === track.id}
                      isPlaying={isPlaying}
                      onPlay={() => onPlayTrack(track, flowQueue)}
                      onToggleLike={() => onToggleLike(track.id)}
                      onPlayNext={() => onPlayNext(track)}
                    />
                  </div>
                  <button
                    type="button"
                    onClick={() =>
                      onUpdateFlowConfig({
                        ...flowConfig,
                        bannedTrackIds: [...flowConfig.bannedTrackIds, track.id],
                      })
                    }
                    title="Ban track from Flow"
                    className="w-8 h-8 rounded-full flex items-center justify-center opacity-50 hover:opacity-100 cursor-pointer"
                    style={{ color: 'var(--muted)' }}
                  >
                    <Ban size={14} />
                  </button>
                </div>
              ))}
            </div>
          </div>
        </div>
      )}
    </div>
  );
};
