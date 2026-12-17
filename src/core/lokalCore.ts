import {
  AtmosSpatialMode,
  AudioQualityTier,
  FlowConfig,
  MilestoneRecord,
  PlayEvent,
  RecapPeriod,
  RecapStats,
  SignalPathStage,
  SignalPathVerdict,
  SmartMix,
  Track,
} from '../types/lokal';

/** Compute relative luminance (0..1) of a #RRGGBB hex string */
export function hexLuminance(hex: string): number {
  const clean = hex.replace('#', '');
  if (clean.length !== 6) return 0.5;
  const r = parseInt(clean.slice(0, 2), 16) / 255;
  const g = parseInt(clean.slice(2, 4), 16) / 255;
  const b = parseInt(clean.slice(4, 6), 16) / 255;
  const toLin = (c: number) => (c <= 0.04045 ? c / 12.92 : Math.pow((c + 0.055) / 1.055, 2.4));
  return 0.2126 * toLin(r) + 0.7152 * toLin(g) + 0.0722 * toLin(b);
}

/** Exact foreground color on any accent fill (matching lokal_tokens.dart `onAccent`) */
export function contrastOnAccent(accentHex: string): string {
  return hexLuminance(accentHex) > 0.48 ? '#0A0A0A' : '#FFFFFF';
}

/** Subtle deterministic ambient hue derived from album/artist seed */
export function ambientColorForSeed(seed: string | undefined, fallback: string): string {
  if (!seed || !seed.trim()) return fallback;
  let hash = 2166136261;
  for (let i = 0; i < seed.length; i++) {
    hash ^= seed.charCodeAt(i);
    hash = Math.imul(hash, 16777619);
  }
  const hue = Math.abs(hash) % 360;
  return `hsl(${hue}, 42%, 44%)`;
}

/** Honest audio quality classification ported from lokal-mobile-core/src/quality.rs */
export function classifyQuality(
  codec: string,
  sampleRateHz?: number,
  bitDepth?: number,
  bitrateKbps?: number
): AudioQualityTier {
  const lower = codec.trim().toLowerCase();
  const isLossless =
    ['flac', 'alac', 'wav', 'aiff', 'pcm', 'dsd', 'dsf', 'dff', 'wavpack', 'wv', 'ape'].includes(
      lower
    ) ||
    lower.includes('flac') ||
    lower.includes('alac') ||
    lower.includes('pcm') ||
    lower.includes('wav') ||
    lower.includes('dsd');

  if (isLossless) {
    const sr = sampleRateHz ?? 44100;
    const bd = bitDepth ?? 16;
    if (sr > 48000 || bd > 16 || lower.includes('dsd') || lower === 'dsf' || lower === 'dff') {
      return 'Hi-Res Lossless';
    }
    return 'Lossless';
  }
  if ((bitrateKbps ?? 0) >= 256) return 'High';
  return 'Standard';
}

export interface SignalPathOptions {
  track: Track;
  eqEnabled: boolean;
  replayGainEnabled: boolean;
  crossfadeSec: number;
  playbackSpeed: number;
  atmosMode?: AtmosSpatialMode;
  outputRoute?: string;
}

/**
 * Honest Audio Signal Path Evaluator.
 * Strictly never labels OS-mixed, EQ, Spatial/Atmos, ReplayGain, crossfaded, or speed-altered playback as bit-perfect.
 */
export function evaluateSignalPath({
  track,
  eqEnabled,
  replayGainEnabled,
  crossfadeSec,
  playbackSpeed,
  atmosMode = 'off',
  outputRoute = 'System Audio Output',
}: SignalPathOptions): SignalPathVerdict {
  const tier = classifyQuality(
    track.codec,
    track.sampleRateHz,
    track.bitDepth,
    track.bitrateKbps
  );
  const isLossless = tier === 'Hi-Res Lossless' || tier === 'Lossless';
  const speedModified = Math.abs(playbackSpeed - 1.0) > 0.005;
  const atmosActive = atmosMode !== 'off';
  const anyDsp = eqEnabled || replayGainEnabled || speedModified || crossfadeSec > 0 || atmosActive;

  const isBitPerfect = false; // OS-mixed browser/AudioFlinger/CoreAudio path is never exclusive bit-perfect
  const stages: SignalPathStage[] = [];
  const warnings: string[] = [];

  let sourceSpec = track.codec.toUpperCase();
  if (track.sampleRateHz && track.bitDepth) {
    sourceSpec = `${track.codec.toUpperCase()} · ${(track.sampleRateHz / 1000).toFixed(1)} kHz / ${track.bitDepth}-bit`;
  } else if (track.bitrateKbps) {
    sourceSpec = `${track.codec.toUpperCase()} · ${track.bitrateKbps} kbps`;
  }
  if (track.hasAtmos) {
    sourceSpec += ' · Spatial / Atmos Master';
  }

  stages.push({
    title: 'Source File',
    detail: `${sourceSpec} (${tier})${track.suspectLossless ? ' · Suspect spectral cutoff' : ''}`,
    altersSignal: !isLossless || Boolean(track.suspectLossless),
  });

  stages.push({
    title: 'Decode Engine',
    detail: track.objectUrl
      ? 'Local File Decoder → Float32 PCM'
      : 'Lokal Audio Engine → Float32 PCM',
    altersSignal: false,
  });

  if (eqEnabled) {
    stages.push({
      title: '10-Band Equalizer / AutoEQ DSP',
      detail: 'Active BiquadFilter tone shaping modifies PCM samples',
      altersSignal: true,
    });
    warnings.push('Equalizer DSP is active; output is processed, not bit-perfect.');
  }

  if (atmosActive) {
    const label =
      atmosMode === 'dolby_atmos'
        ? 'Dolby Atmos Spatializer (Binaural Virtualization)'
        : atmosMode === 'binaural_studio'
        ? 'Studio Binaural Crossfeed'
        : 'Concert Hall Acoustic Spatializer';
    stages.push({
      title: 'LokalAtmos Spatial Engine',
      detail: `${label} applies convolution & stereo imaging DSP`,
      altersSignal: true,
    });
    warnings.push(
      'Spatial / Dolby Atmos virtualization processes audio in DSP and is not bit-perfect. Native Android Spatializer/E-AC-3 JOC passthrough runs on hardware.'
    );
  }

  if (replayGainEnabled) {
    stages.push({
      title: 'ReplayGain Normalization',
      detail: 'Software loudness scaling modifies sample amplitude',
      altersSignal: true,
    });
    warnings.push('Software ReplayGain is active; output is not bit-perfect.');
  }

  if (speedModified) {
    stages.push({
      title: 'Time-Stretch / Speed',
      detail: `${playbackSpeed.toFixed(2)}× playback speed resamples audio`,
      altersSignal: true,
    });
    warnings.push(`Playback speed is ${playbackSpeed.toFixed(2)}×; audio is resampled.`);
  }

  if (crossfadeSec > 0) {
    stages.push({
      title: 'Crossfade Mixer',
      detail: `${crossfadeSec}s overlap transitions active between tracks`,
      altersSignal: true,
    });
  }

  stages.push({
    title: 'Output Transport',
    detail: `OS System Audio Mixer → ${outputRoute}`,
    altersSignal: true,
  });
  warnings.push(
    'Audio passes through the operating system mixer. Exclusive USB UAC2 hardware passthrough is never mocked.'
  );

  const verdictTitle = anyDsp
    ? 'DSP Processed · Non-Bit-Perfect'
    : 'OS Mixed · Non-Bit-Perfect';
  const verdictDetail = anyDsp
    ? 'Signal passes through active audio DSP and the OS mixer.'
    : 'Clean OS-mixed playback with sample rate and gain managed by the system mixer.';

  return {
    qualityTier: tier,
    qualityLabel: tier,
    isBitPerfect,
    verdictTitle,
    verdictDetail,
    stages,
    warnings,
  };
}

export function adaptiveCooldownWindow(librarySize: number): number {
  if (librarySize <= 2) return 0;
  return Math.min(60, Math.max(2, Math.floor(librarySize * 0.45)));
}

/**
 * Continuous Weighted Smart Shuffle:
 * Efraimidis-Spirakis exponential-race weighted sampler + adaptive cooldown + O(N) artist de-clumping.
 */
export function smartShuffleTracks(
  tracks: Track[],
  cooldownIds: string[],
  anchorTrackId?: string
): Track[] {
  if (tracks.length <= 1) return [...tracks];

  const windowSize = adaptiveCooldownWindow(tracks.length);
  const recentSlice = cooldownIds.slice(0, windowSize);
  const recentIndexMap = new Map<string, number>();
  recentSlice.forEach((id, idx) => recentIndexMap.set(id, idx));

  const anchored = anchorTrackId ? tracks.find((t) => t.id === anchorTrackId) : undefined;
  const pool = anchored ? tracks.filter((t) => t.id !== anchored.id) : [...tracks];

  const scored = pool.map((track) => {
    const recencyPos = recentIndexMap.get(track.id);
    let weight = 1.0;
    if (recencyPos !== undefined && windowSize > 0) {
      const normalized = (recencyPos + 1) / (windowSize + 1);
      weight = 0.04 + 0.71 * normalized * normalized;
    }
    if (track.liked) weight *= 1.18;
    const u = Math.max(1e-9, Math.random());
    return { track, score: Math.pow(u, 1 / weight) };
  });

  scored.sort((a, b) => b.score - a.score);
  const ordered = scored.map((s) => s.track);

  const declumped: Track[] = anchored ? [anchored] : [];
  const deferred: Track[] = [];

  for (const track of ordered) {
    const prev = declumped[declumped.length - 1];
    if (prev && prev.artist.toLowerCase() === track.artist.toLowerCase()) {
      deferred.push(track);
    } else {
      declumped.push(track);
    }
  }

  for (const track of deferred) {
    let inserted = false;
    for (let i = 1; i < declumped.length; i++) {
      const left = declumped[i - 1].artist.toLowerCase();
      const right = declumped[i].artist.toLowerCase();
      const cur = track.artist.toLowerCase();
      if (left !== cur && right !== cur) {
        declumped.splice(i, 0, track);
        inserted = true;
        break;
      }
    }
    if (!inserted) declumped.push(track);
  }

  return declumped;
}

/** Flow Mode session generator (mood + discovery/energy axes + exclusions + bans) */
export function buildFlowQueue(tracks: Track[], config: FlowConfig, cooldownIds: string[]): Track[] {
  const banned = new Set(config.bannedTrackIds);
  const excluded = new Set(config.excludedGenres.map((g) => g.toLowerCase()));

  let candidates = tracks.filter(
    (t) =>
      !banned.has(t.id) &&
      !excluded.has(t.genre.toLowerCase()) &&
      (!config.losslessOnly || t.qualityTier === 'Hi-Res Lossless' || t.qualityTier === 'Lossless')
  );
  if (candidates.length === 0) candidates = tracks.filter((t) => !banned.has(t.id));
  if (candidates.length === 0) candidates = [...tracks];

  const maxPlays = Math.max(1, ...candidates.map((t) => t.playCount));
  const scored = candidates.map((track) => {
    let score = 1.0;
    const bpm = track.synth?.bpm ?? 92;
    const genre = track.genre.toLowerCase();

    // Mood affinity
    if (config.mood === 'Late Night' && (bpm <= 90 || genre.includes('ambient') || genre.includes('jazz'))) {
      score += 1.4;
    } else if (config.mood === 'Focus' && (genre.includes('ambient') || genre.includes('minimal') || genre.includes('downtempo'))) {
      score += 1.4;
    } else if (config.mood === 'Warm Analog' && (genre.includes('jazz') || genre.includes('post-rock') || (track.synth?.warmth ?? 0) >= 0.78)) {
      score += 1.4;
    } else if (config.mood === 'High Energy' && bpm >= 98) {
      score += 1.4;
    } else if (config.mood === 'Melancholic' && (genre.includes('post-rock') || genre.includes('downtempo') || bpm <= 86)) {
      score += 1.4;
    } else if (config.mood === 'Audiophile' && track.qualityTier === 'Hi-Res Lossless') {
      score += 1.8;
    }

    // Discovery vs Familiarity axis
    const familiarity = track.playCount / maxPlays;
    const discoveryPref = config.discoveryAxis / 100;
    score += discoveryPref * (1 - familiarity) + (1 - discoveryPref) * familiarity;

    // Energy axis
    const normalizedEnergy = Math.min(1, Math.max(0, (bpm - 68) / 52));
    const energyPref = config.energyAxis / 100;
    score += 1 - Math.abs(normalizedEnergy - energyPref);

    if (cooldownIds.includes(track.id)) score *= 0.45;
    score += Math.random() * 0.45;
    return { track, score };
  });

  scored.sort((a, b) => b.score - a.score);
  return scored.map((s) => s.track);
}

export function buildSmartMixes(tracks: Track[]): SmartMix[] {
  if (tracks.length === 0) return [];
  const onRepeat = [...tracks].sort((a, b) => b.playCount - a.playCount).slice(0, 8);
  const lossless = tracks.filter(
    (t) => t.qualityTier === 'Hi-Res Lossless' || t.qualityTier === 'Lossless'
  );
  const lateNight = tracks.filter(
    (t) =>
      t.genre.toLowerCase().includes('ambient') ||
      t.genre.toLowerCase().includes('jazz') ||
      t.genre.toLowerCase().includes('downtempo') ||
      t.genre.toLowerCase().includes('post-rock')
  );
  const rediscover = [...tracks].sort((a, b) => a.playCount - b.playCount).slice(0, 8);

  const mixes: SmartMix[] = [];
  if (onRepeat.length > 0) {
    mixes.push({
      id: 'mix_repeat',
      title: 'On Repeat',
      subtitle: 'The tracks you return to most in your local library',
      category: 'Personal Mix',
      tracks: onRepeat,
    });
  }
  if (lossless.length > 0) {
    mixes.push({
      id: 'mix_lossless',
      title: 'Hi-Res & Lossless',
      subtitle: 'Studio-grade FLAC, ALAC and WAV files in your collection',
      category: 'Audiophile',
      tracks: lossless,
    });
  }
  if (lateNight.length > 0) {
    mixes.push({
      id: 'mix_latenight',
      title: 'After Hours',
      subtitle: 'Warm tape, downtempo synth and quiet acoustic spaces',
      category: 'Mood Mix',
      tracks: lateNight,
    });
  }
  if (rediscover.length > 0) {
    mixes.push({
      id: 'mix_rediscover',
      title: 'Rediscover',
      subtitle: 'Underplayed gems picked to keep your listening fresh',
      category: 'Discovery',
      tracks: rediscover,
    });
  }
  return mixes;
}

export function computeRecapStats(
  events: PlayEvent[],
  period: RecapPeriod = 'monthly'
): RecapStats {
  const now = Date.now();
  const windowMs =
    period === 'weekly'
      ? 7 * 86400_000
      : period === 'monthly'
      ? 30 * 86400_000
      : 365 * 86400_000;

  const filtered = events.filter((e) => now - e.timestampMs <= windowMs);
  const source = filtered.length > 0 ? filtered : events;

  const hourlyClock = new Array<number>(24).fill(0);
  const artistMap = new Map<string, { plays: number; minutes: number }>();
  const trackMap = new Map<
    string,
    { trackId: string; title: string; artist: string; plays: number; minutes: number }
  >();
  const daySet = new Set<string>();

  let totalMinutes = 0;

  for (const ev of source) {
    const mins = Math.max(0.25, ev.durationSec / 60);
    totalMinutes += mins;

    const d = new Date(ev.timestampMs);
    daySet.add(`${d.getFullYear()}-${d.getMonth()}-${d.getDate()}`);
    hourlyClock[d.getHours()] += 1;

    const a = artistMap.get(ev.artist) ?? { plays: 0, minutes: 0 };
    a.plays += 1;
    a.minutes += mins;
    artistMap.set(ev.artist, a);

    const t = trackMap.get(ev.trackId) ?? {
      trackId: ev.trackId,
      title: ev.title,
      artist: ev.artist,
      plays: 0,
      minutes: 0,
    };
    t.plays += 1;
    t.minutes += mins;
    trackMap.set(ev.trackId, t);
  }

  const topArtists = Array.from(artistMap.entries())
    .map(([artist, s]) => ({ artist, playCount: s.plays, listeningMinutes: s.minutes }))
    .sort((a, b) => b.playCount - a.playCount || b.listeningMinutes - a.listeningMinutes);

  const topTracks = Array.from(trackMap.values())
    .map((t) => ({
      trackId: t.trackId,
      title: t.title,
      artist: t.artist,
      playCount: t.plays,
      listeningMinutes: t.minutes,
    }))
    .sort((a, b) => b.playCount - a.playCount);

  const peakHour = hourlyClock.reduce(
    (bestIdx, val, idx, arr) => (val > arr[bestIdx] ? idx : bestIdx),
    0
  );
  const listeningPersonality =
    peakHour >= 21 || peakHour <= 3
      ? 'Nocturnal Archivist'
      : peakHour >= 6 && peakHour <= 11
      ? 'Morning Ritualist'
      : 'Deep-Focus Curator';

  return {
    totalPlays: source.length,
    totalListeningMinutes: totalMinutes,
    uniqueArtists: artistMap.size,
    uniqueTracks: trackMap.size,
    topArtists,
    topTracks,
    hourlyClock,
    streakDays: Math.max(1, daySet.size),
    listeningPersonality,
  };
}

export function computeMilestones(tracks: Track[], recap: RecapStats): MilestoneRecord[] {
  const likedCount = tracks.filter((t) => t.liked).length;
  const losslessCount = tracks.filter(
    (t) => t.qualityTier === 'Hi-Res Lossless' || t.qualityTier === 'Lossless'
  ).length;
  return [
    {
      id: 'ms_collector',
      title: 'Lossless Collector',
      detail: 'Own 8 or more lossless recordings in your local library',
      unlocked: losslessCount >= 8,
      progressText: `${losslessCount} / 8 lossless`,
    },
    {
      id: 'ms_curator',
      title: 'Taste Curator',
      detail: 'Favorite 6 tracks to personalize Mixes and Flow',
      unlocked: likedCount >= 6,
      progressText: `${likedCount} / 6 favorites`,
    },
    {
      id: 'ms_listener',
      title: 'Dedicated Listener',
      detail: 'Log 40+ local plays in your listening history',
      unlocked: recap.totalPlays >= 40,
      progressText: `${recap.totalPlays} / 40 plays`,
    },
    {
      id: 'ms_streak',
      title: 'Daily Ritual',
      detail: 'Keep a 5-day listening streak active',
      unlocked: recap.streakDays >= 5,
      progressText: `${recap.streakDays} / 5 days`,
    },
  ];
}

export function generateWaveformPeaks(seed: string, bars = 56): number[] {
  let hash = 2166136261;
  for (let i = 0; i < seed.length; i++) {
    hash ^= seed.charCodeAt(i);
    hash = Math.imul(hash, 16777619);
  }
  const peaks: number[] = [];
  for (let i = 0; i < bars; i++) {
    hash = Math.imul(hash ^ (i * 374761393), 668265263);
    const r = Math.abs(hash % 1000) / 1000;
    const envelope = Math.sin((i / bars) * Math.PI) * 0.5 + 0.5;
    peaks.push(Math.round((0.18 + r * 0.65 * envelope) * 100) / 100);
  }
  return peaks;
}

export function formatTimeMs(ms: number): string {
  const safe = Math.max(0, Math.floor(ms / 1000));
  const mins = Math.floor(safe / 60);
  const secs = safe % 60;
  return `${mins}:${secs.toString().padStart(2, '0')}`;
}

export function formatTrackSpec(track: Track): string {
  if (track.sampleRateHz && track.bitDepth) {
    return `${track.codec.toUpperCase()} ${(track.sampleRateHz / 1000).toFixed(
      track.sampleRateHz % 1000 === 0 ? 0 : 1
    )}kHz/${track.bitDepth}-bit`;
  }
  if (track.bitrateKbps) {
    return `${track.codec.toUpperCase()} ${track.bitrateKbps} kbps`;
  }
  return track.codec.toUpperCase();
}
