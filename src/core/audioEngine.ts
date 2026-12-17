import { AtmosSpatialMode, EQ_BANDS, Track } from '../types/lokal';

type EngineCallbacks = {
  onPosition: (positionMs: number) => void;
  onEnded: () => void;
};

/**
 * Unified Web Audio API Engine for Lokal:
 * - Plays imported local audio files (FLAC/WAV/MP3/AAC/M4A/OGG) via HTMLAudioElement
 *   routed through a real-time 10-band BiquadFilterNode Graphic EQ + Spatial/Atmos Virtualizer + ReplayGain headroom + smooth crossfade ramp.
 * - Plays warm procedural stereo studio audio for catalog tracks & live internet radio stations
 *   through the exact same 10-band EQ, Atmos Spatializer, speed multiplier, and seekable timeline.
 */
export class LokalWebAudioEngine {
  private ctx: AudioContext | null = null;
  private eqFilters: BiquadFilterNode[] = [];
  private replayGainNode: GainNode | null = null;
  private spatialDryGain: GainNode | null = null;
  private spatialWetGain: GainNode | null = null;
  private spatialConvolver: ConvolverNode | null = null;
  private spatialDelayL: DelayNode | null = null;
  private spatialDelayR: DelayNode | null = null;
  private spatialAirShelf: BiquadFilterNode | null = null;
  private masterGain: GainNode | null = null;
  private synthBus: GainNode | null = null;
  private audioEl: HTMLAudioElement | null = null;
  private mediaSource: MediaElementAudioSourceNode | null = null;

  private eqEnabled = false;
  private eqGains: number[] = new Array(10).fill(0);
  private replayGainEnabled = false;
  private atmosMode: AtmosSpatialMode = 'off';
  private atmosWidthPct = 65;
  private crossfadeSec = 3;
  private playbackSpeed = 1.0;
  private volume = 0.85;

  private currentTrack: Track | null = null;
  private isPlaying = false;
  private positionMs = 0;
  private lastTickPerf = 0;
  private rafId: number | null = null;
  private synthIntervalId: number | null = null;
  private synthStep = 0;

  private callbacks: EngineCallbacks;

  constructor(callbacks: EngineCallbacks) {
    this.callbacks = callbacks;
  }

  private buildSpatialImpulse(ctx: AudioContext, durationSec: number, decay: number): AudioBuffer {
    const rate = ctx.sampleRate;
    const length = Math.max(1, Math.floor(rate * durationSec));
    const impulse = ctx.createBuffer(2, length, rate);
    for (let ch = 0; ch < 2; ch++) {
      const data = impulse.getChannelData(ch);
      for (let i = 0; i < length; i++) {
        const env = Math.pow(1 - i / length, decay);
        const early = i < rate * 0.025 ? (i % 137 === 0 ? 0.55 : 0.08) : 0.28;
        data[i] = (Math.random() * 2 - 1) * env * early;
      }
    }
    return impulse;
  }

  private ensureContext(): AudioContext {
    if (!this.ctx) {
      const AudioCtx =
        window.AudioContext ||
        (window as unknown as { webkitAudioContext: typeof AudioContext }).webkitAudioContext;
      this.ctx = new AudioCtx();

      this.synthBus = this.ctx.createGain();
      this.synthBus.gain.value = 0.36;

      this.replayGainNode = this.ctx.createGain();
      this.replayGainNode.gain.value = this.replayGainEnabled ? 0.78 : 1.0;

      // Spatial / Dolby Atmos Virtualizer parallel bus
      this.spatialDryGain = this.ctx.createGain();
      this.spatialDryGain.gain.value = 1.0;

      this.spatialWetGain = this.ctx.createGain();
      this.spatialWetGain.gain.value = 0;

      this.spatialConvolver = this.ctx.createConvolver();
      this.spatialConvolver.buffer = this.buildSpatialImpulse(this.ctx, 0.9, 3.2);

      this.spatialAirShelf = this.ctx.createBiquadFilter();
      this.spatialAirShelf.type = 'highshelf';
      this.spatialAirShelf.frequency.value = 6500;
      this.spatialAirShelf.gain.value = 2.4;

      const splitter = this.ctx.createChannelSplitter(2);
      const merger = this.ctx.createChannelMerger(2);
      this.spatialDelayL = this.ctx.createDelay(0.05);
      this.spatialDelayR = this.ctx.createDelay(0.05);
      this.spatialDelayL.delayTime.value = 0.004;
      this.spatialDelayR.delayTime.value = 0.011;

      this.masterGain = this.ctx.createGain();
      this.masterGain.gain.value = this.volume;

      this.eqFilters = EQ_BANDS.map((band, idx) => {
        const filter = this.ctx!.createBiquadFilter();
        if (idx === 0) {
          filter.type = 'lowshelf';
        } else if (idx === EQ_BANDS.length - 1) {
          filter.type = 'highshelf';
        } else {
          filter.type = 'peaking';
          filter.Q.value = 1.4;
        }
        filter.frequency.value = band.frequencyHz;
        filter.gain.value = this.eqEnabled ? this.eqGains[idx] ?? 0 : 0;
        return filter;
      });

      let prev: AudioNode = this.synthBus;
      for (const f of this.eqFilters) {
        prev.connect(f);
        prev = f;
      }
      prev.connect(this.replayGainNode);

      // Dry path
      this.replayGainNode.connect(this.spatialDryGain);
      this.spatialDryGain.connect(this.masterGain);

      // Spatial / Atmos wet path
      this.replayGainNode.connect(this.spatialConvolver);
      this.spatialConvolver.connect(this.spatialAirShelf);
      this.spatialAirShelf.connect(splitter);
      splitter.connect(this.spatialDelayL, 0);
      splitter.connect(this.spatialDelayR, 1);
      this.spatialDelayL.connect(merger, 0, 0);
      this.spatialDelayR.connect(merger, 0, 1);
      merger.connect(this.spatialWetGain);
      this.spatialWetGain.connect(this.masterGain);

      this.masterGain.connect(this.ctx.destination);
      this.applyAtmosParams();
    }

    if (this.ctx.state === 'suspended') {
      this.ctx.resume().catch(() => {});
    }
    return this.ctx;
  }

  private applyAtmosParams(): void {
    if (!this.ctx || !this.spatialDryGain || !this.spatialWetGain || !this.spatialDelayR || !this.spatialAirShelf) {
      return;
    }
    const now = this.ctx.currentTime;
    const w = Math.max(0, Math.min(1, this.atmosWidthPct / 100));
    if (this.atmosMode === 'off') {
      this.spatialDryGain.gain.setTargetAtTime(1.0, now, 0.04);
      this.spatialWetGain.gain.setTargetAtTime(0.0, now, 0.04);
    } else if (this.atmosMode === 'dolby_atmos') {
      this.spatialDryGain.gain.setTargetAtTime(0.86, now, 0.04);
      this.spatialWetGain.gain.setTargetAtTime(0.32 + w * 0.28, now, 0.04);
      this.spatialDelayR.delayTime.setTargetAtTime(0.008 + w * 0.009, now, 0.04);
      this.spatialAirShelf.gain.setTargetAtTime(2.6, now, 0.04);
    } else if (this.atmosMode === 'binaural_studio') {
      this.spatialDryGain.gain.setTargetAtTime(0.92, now, 0.04);
      this.spatialWetGain.gain.setTargetAtTime(0.18 + w * 0.18, now, 0.04);
      this.spatialDelayR.delayTime.setTargetAtTime(0.005 + w * 0.005, now, 0.04);
      this.spatialAirShelf.gain.setTargetAtTime(1.2, now, 0.04);
    } else {
      // concert_hall
      this.spatialDryGain.gain.setTargetAtTime(0.76, now, 0.04);
      this.spatialWetGain.gain.setTargetAtTime(0.42 + w * 0.34, now, 0.04);
      this.spatialDelayR.delayTime.setTargetAtTime(0.014 + w * 0.012, now, 0.04);
      this.spatialAirShelf.gain.setTargetAtTime(3.2, now, 0.04);
    }
  }

  public setAtmosSpatial(mode: AtmosSpatialMode, widthPct: number): void {
    this.atmosMode = mode;
    this.atmosWidthPct = widthPct;
    this.applyAtmosParams();
  }

  private ensureAudioElement(): HTMLAudioElement {
    const ctx = this.ensureContext();
    if (!this.audioEl) {
      const el = document.createElement('audio');
      el.crossOrigin = 'anonymous';
      el.preload = 'metadata';
      el.addEventListener('ended', () => {
        this.isPlaying = false;
        this.stopLoops();
        this.callbacks.onEnded();
      });
      this.audioEl = el;
      this.mediaSource = ctx.createMediaElementSource(el);
      if (this.eqFilters.length > 0) {
        this.mediaSource.connect(this.eqFilters[0]);
      } else if (this.masterGain) {
        this.mediaSource.connect(this.masterGain);
      }
    }
    return this.audioEl;
  }

  private applyFadeIn(): void {
    if (!this.ctx || !this.masterGain) return;
    const now = this.ctx.currentTime;
    const rampSec = this.crossfadeSec > 0 ? Math.min(1.2, this.crossfadeSec * 0.25) : 0.04;
    this.masterGain.gain.cancelScheduledValues(now);
    this.masterGain.gain.setValueAtTime(Math.max(0.01, this.volume * 0.15), now);
    this.masterGain.gain.linearRampToValueAtTime(this.volume, now + rampSec);
  }

  public loadTrack(track: Track, autoPlay: boolean, startPositionMs = 0): void {
    this.stopLoops();
    this.currentTrack = track;
    this.positionMs = Math.max(0, Math.min(startPositionMs, track.durationMs));
    this.synthStep = Math.floor(this.positionMs / 500);

    if (this.audioEl) {
      this.audioEl.pause();
    }

    if (track.objectUrl) {
      const el = this.ensureAudioElement();
      el.src = track.objectUrl;
      el.currentTime = this.positionMs / 1000;
      el.playbackRate = this.playbackSpeed;
      if (autoPlay) {
        this.isPlaying = true;
        this.applyFadeIn();
        el.play().catch(() => {});
        this.startTickLoop();
      } else {
        this.isPlaying = false;
      }
    } else {
      if (autoPlay) {
        this.ensureContext();
        this.isPlaying = true;
        this.applyFadeIn();
        this.startSynthLoop();
        this.startTickLoop();
      } else {
        this.isPlaying = false;
      }
    }

    this.callbacks.onPosition(this.positionMs);
  }

  public play(): void {
    if (!this.currentTrack || this.isPlaying) return;
    this.ensureContext();
    this.isPlaying = true;
    this.applyFadeIn();

    if (this.currentTrack.objectUrl) {
      const el = this.ensureAudioElement();
      el.playbackRate = this.playbackSpeed;
      el.play().catch(() => {});
    } else {
      this.startSynthLoop();
    }
    this.startTickLoop();
  }

  public pause(): void {
    if (!this.isPlaying) return;
    this.isPlaying = false;
    this.stopLoops();
    if (this.audioEl) {
      this.audioEl.pause();
    }
  }

  public seekTo(ms: number): void {
    if (!this.currentTrack) return;
    const clamped = Math.max(0, Math.min(ms, this.currentTrack.durationMs));
    this.positionMs = clamped;
    this.synthStep = Math.floor(clamped / 500);

    if (this.currentTrack.objectUrl && this.audioEl) {
      this.audioEl.currentTime = clamped / 1000;
    }
    this.callbacks.onPosition(clamped);
  }

  public setPlaybackSpeed(speed: number): void {
    this.playbackSpeed = Math.max(0.5, Math.min(2.0, speed));
    if (this.audioEl) {
      this.audioEl.playbackRate = this.playbackSpeed;
    }
    if (this.isPlaying && this.currentTrack && !this.currentTrack.objectUrl) {
      this.stopSynthLoop();
      this.startSynthLoop();
    }
  }

  public setEq(enabled: boolean, gainsDb: number[]): void {
    this.eqEnabled = enabled;
    this.eqGains = [...gainsDb];
    if (this.ctx && this.eqFilters.length === 10) {
      const now = this.ctx.currentTime;
      this.eqFilters.forEach((filter, idx) => {
        const target = enabled ? this.eqGains[idx] ?? 0 : 0;
        filter.gain.setTargetAtTime(target, now, 0.025);
      });
    }
  }

  public setReplayGain(enabled: boolean): void {
    this.replayGainEnabled = enabled;
    if (this.replayGainNode && this.ctx) {
      this.replayGainNode.gain.setTargetAtTime(enabled ? 0.78 : 1.0, this.ctx.currentTime, 0.04);
    }
  }

  public setCrossfadeSec(sec: number): void {
    this.crossfadeSec = Math.max(0, Math.min(12, sec));
  }

  public setVolume(vol: number): void {
    this.volume = Math.max(0, Math.min(1, vol));
    if (this.masterGain && this.ctx) {
      this.masterGain.gain.setTargetAtTime(this.volume, this.ctx.currentTime, 0.02);
    }
  }

  private startTickLoop(): void {
    this.lastTickPerf = performance.now();
    const tick = (now: number) => {
      if (!this.isPlaying || !this.currentTrack) return;
      if (this.currentTrack.objectUrl && this.audioEl) {
        this.positionMs = Math.round(this.audioEl.currentTime * 1000);
        this.callbacks.onPosition(this.positionMs);
      } else {
        const dt = now - this.lastTickPerf;
        this.lastTickPerf = now;
        this.positionMs += dt * this.playbackSpeed;
        if (this.positionMs >= this.currentTrack.durationMs) {
          if (this.currentTrack.isRemoteStream) {
            this.positionMs = 0;
            this.callbacks.onPosition(0);
          } else {
            this.positionMs = this.currentTrack.durationMs;
            this.callbacks.onPosition(this.positionMs);
            this.isPlaying = false;
            this.stopLoops();
            this.callbacks.onEnded();
            return;
          }
        }
        this.callbacks.onPosition(Math.round(this.positionMs));
      }
      this.rafId = requestAnimationFrame(tick);
    };
    this.rafId = requestAnimationFrame(tick);
  }

  private startSynthLoop(): void {
    this.stopSynthLoop();
    if (!this.currentTrack) return;
    const synth = this.currentTrack.synth ?? {
      rootHz: 110,
      chordIntervals: [0, 7, 12, 15],
      bpm: 88,
      warmth: 0.72,
      pulseStyle: 'pad',
    };

    const beatMs = Math.max(220, Math.round(60000 / synth.bpm / 2 / this.playbackSpeed));
    this.triggerMusicalStep(synth);
    this.synthIntervalId = window.setInterval(() => {
      if (!this.isPlaying) return;
      this.triggerMusicalStep(synth);
    }, beatMs);
  }

  private triggerMusicalStep(synth: NonNullable<Track['synth']>): void {
    const ctx = this.ensureContext();
    if (!this.synthBus) return;
    const now = ctx.currentTime;
    const step = this.synthStep++;
    const intervals = synth.chordIntervals;

    const progOffsets = [0, 0, -2, -2, -4, -4, 3, 5];
    const barOffset = progOffsets[Math.floor(step / 8) % progOffsets.length];
    const semitoneToHz = (semi: number) => synth.rootHz * Math.pow(2, (semi + barOffset) / 12);

    if (step % 4 === 0) {
      const duration = Math.max(1.2, 240 / synth.bpm / this.playbackSpeed);
      intervals.slice(0, 4).forEach((semi, idx) => {
        const osc = ctx.createOscillator();
        const lpf = ctx.createBiquadFilter();
        const gain = ctx.createGain();

        osc.type = synth.pulseStyle === 'tape' ? 'triangle' : idx === 0 ? 'sine' : 'triangle';
        osc.frequency.setValueAtTime(semitoneToHz(semi), now);
        osc.detune.setValueAtTime((idx - 1.5) * 4.5, now);

        lpf.type = 'lowpass';
        lpf.frequency.setValueAtTime(750 + synth.warmth * 900, now);

        const peak = idx === 0 ? 0.11 : 0.055;
        gain.gain.setValueAtTime(0.0001, now);
        gain.gain.linearRampToValueAtTime(peak, now + 0.16);
        gain.gain.exponentialRampToValueAtTime(0.0001, now + duration);

        osc.connect(lpf);
        lpf.connect(gain);
        gain.connect(this.synthBus!);

        osc.start(now);
        osc.stop(now + duration + 0.05);
      });
    }

    const shouldPluck =
      synth.pulseStyle === 'arp' ||
      (synth.pulseStyle === 'tape' && step % 2 === 0) ||
      (synth.pulseStyle === 'pad' && step % 3 === 0) ||
      (synth.pulseStyle === 'ambient' && step % 4 === 2);

    if (shouldPluck) {
      const noteSemi = intervals[(step * 2 + (step % 3)) % intervals.length] + 12;
      const osc = ctx.createOscillator();
      const gain = ctx.createGain();
      osc.type = synth.pulseStyle === 'arp' ? 'sine' : 'triangle';
      osc.frequency.setValueAtTime(semitoneToHz(noteSemi), now);

      const dur = 0.65 / this.playbackSpeed;
      gain.gain.setValueAtTime(0.0001, now);
      gain.gain.linearRampToValueAtTime(0.06, now + 0.02);
      gain.gain.exponentialRampToValueAtTime(0.0001, now + dur);

      osc.connect(gain);
      gain.connect(this.synthBus);
      osc.start(now);
      osc.stop(now + dur + 0.04);
    }

    if (step % 4 === 0 || (synth.pulseStyle === 'arp' && step % 4 === 2)) {
      const sub = ctx.createOscillator();
      const subGain = ctx.createGain();
      sub.type = 'sine';
      sub.frequency.setValueAtTime(semitoneToHz(-12), now);
      subGain.gain.setValueAtTime(0.0001, now);
      subGain.gain.linearRampToValueAtTime(0.14, now + 0.03);
      subGain.gain.exponentialRampToValueAtTime(0.0001, now + 0.45);
      sub.connect(subGain);
      subGain.connect(this.synthBus);
      sub.start(now);
      sub.stop(now + 0.5);
    }
  }

  private stopSynthLoop(): void {
    if (this.synthIntervalId !== null) {
      window.clearInterval(this.synthIntervalId);
      this.synthIntervalId = null;
    }
  }

  private stopLoops(): void {
    this.stopSynthLoop();
    if (this.rafId !== null) {
      cancelAnimationFrame(this.rafId);
      this.rafId = null;
    }
  }

  public destroy(): void {
    this.pause();
    if (this.ctx) {
      this.ctx.close().catch(() => {});
      this.ctx = null;
    }
  }
}
