import React from 'react';
import { Disc3 } from 'lucide-react';
import { RenderingBudget } from '../types/lokal';
import { ambientColorForSeed } from '../core/lokalCore';

interface ArtworkProps {
  src?: string;
  alt: string;
  seed?: string;
  className?: string;
  iconSize?: number;
}

export const Artwork: React.FC<ArtworkProps> = ({
  src,
  alt,
  seed,
  className = 'w-12 h-12 rounded-xl',
  iconSize = 20,
}) => {
  if (src) {
    return (
      <div
        className={`relative overflow-hidden shrink-0 select-none ${className}`}
        style={{
          backgroundColor: 'var(--surface2)',
          boxShadow: 'inset 0 0 0 1px rgba(255,255,255,0.06)',
        }}
      >
        <img
          src={src}
          alt={alt}
          loading="lazy"
          draggable={false}
          className="w-full h-full object-cover block"
        />
      </div>
    );
  }

  const ambient = ambientColorForSeed(seed ?? alt, '#262626');
  return (
    <div
      className={`relative overflow-hidden shrink-0 flex items-center justify-center select-none ${className}`}
      style={{
        background: `linear-gradient(135deg, ${ambient}, var(--surface2))`,
        border: '1px solid var(--border)',
      }}
    >
      <Disc3 size={iconSize} style={{ color: 'rgba(255,255,255,0.65)' }} />
    </div>
  );
};

interface AmbientMeshBackdropProps {
  artworkUri?: string;
  seed?: string;
  /** 0..100 user blur/saturation intensity from Appearance settings */
  blurIntensity?: number;
  renderingBudget?: RenderingBudget;
  animate?: boolean;
}

/**
 * Luminous High-Chroma Multi-Layer Atmospheric Blur Backdrop:
 * - Preserves vibrant album palette colors (saturated auburns, sapphires, emeralds, warm golds) instead of greying out under heavy black scrims
 * - Dual counter-drifting fluid color layers in Full mode; clean high-chroma gradient in Performance/Ultra modes
 */
export const AmbientMeshBackdrop: React.FC<AmbientMeshBackdropProps> = ({
  artworkUri,
  seed,
  blurIntensity = 78,
  renderingBudget = 'full',
  animate = true,
}) => {
  const fallbackHue = ambientColorForSeed(seed, '#26222c');
  const clampedIntensity = Math.max(0.2, Math.min(1, blurIntensity / 100));
  const isUltra = renderingBudget === 'ultra';
  const isPerf = renderingBudget === 'performance';
  const shouldDrift = animate && renderingBudget === 'full';

  return (
    <div className="absolute inset-0 overflow-hidden pointer-events-none select-none" aria-hidden="true">
      {/* Deep warm-obsidian floor base */}
      <div className="absolute inset-0" style={{ backgroundColor: '#0A090C' }} />

      {artworkUri && !isUltra ? (
        <>
          {/* Layer 1: Primary high-chroma artwork wash */}
          <img
            src={artworkUri}
            alt=""
            className={`absolute -inset-12 w-[calc(100%+6rem)] h-[calc(100%+6rem)] object-cover ${
              shouldDrift ? 'lokal-mesh-drift-a' : 'scale-125'
            }`}
            style={{
              filter: isPerf
                ? 'blur(54px) saturate(1.75) brightness(0.76)'
                : 'blur(68px) saturate(2.15) brightness(0.84) contrast(1.06)',
              opacity: 0.72 + clampedIntensity * 0.24,
            }}
          />

          {/* Layer 2: Counter-drifting inverted chromatic pool for swirling Apple Music / Lokal depth */}
          {!isPerf && (
            <img
              src={artworkUri}
              alt=""
              className={`absolute -inset-16 w-[calc(100%+8rem)] h-[calc(100%+8rem)] object-cover mix-blend-screen ${
                shouldDrift ? 'lokal-mesh-drift-b' : 'scale-135 rotate-180'
              }`}
              style={{
                filter: 'blur(96px) saturate(2.4) brightness(0.68)',
                opacity: 0.34 + clampedIntensity * 0.22,
              }}
            />
          )}

          {/* Layer 3: Subtle radial luminance lift behind center stage */}
          <div
            className="absolute inset-0"
            style={{
              background:
                'radial-gradient(ellipse 68% 58% at 32% 38%, rgba(255,255,255,0.11) 0%, transparent 65%)',
            }}
          />
        </>
      ) : (
        /* Ultra / no-artwork rich three-tone high-chroma gradient (zero blur pass GPU cost) */
        <div
          className="absolute inset-0"
          style={{
            background: `radial-gradient(circle at 26% 24%, ${fallbackHue} 0%, rgba(16,14,20,0.92) 64%, #08080A 100%)`,
            opacity: 0.92,
          }}
        />
      )}

      {/* Clean, non-muddy contrast protection: keeps header & controls crisp while letting album colors sing */}
      <div
        className="absolute inset-0"
        style={{
          background:
            'linear-gradient(180deg, rgba(6,6,9,0.34) 0%, rgba(6,6,9,0.14) 36%, rgba(6,6,9,0.44) 72%, rgba(6,6,9,0.72) 100%)',
        }}
      />
    </div>
  );
};
