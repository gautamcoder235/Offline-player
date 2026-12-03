import React, { useCallback, useId, useMemo, useRef } from 'react';
import { AnimatePresence, motion } from 'framer-motion';
import { useBassLevel } from '../hooks/useBassLevel';
import { LiquidGlassSettings } from '../types';
import {
  DEFAULT_LIQUID_GLASS_SETTINGS,
  buildLiquidGlassDisplacementUri,
  getLiquidGlassStyleTokens,
} from '../utils/liquidGlass';

interface LiquidGlassPlayButtonProps {
  isPlaying: boolean;
  coverUrl?: string | null;
  trackKey?: string;
  settings?: LiquidGlassSettings;
  size?: number;
  disableAudioPulse?: boolean;
  onTogglePlay: () => void;
}

const DEFAULT_BTN_SIZE = 44;

/**
 * Generates an encoded SVG displacement map sized 1:1 for the circular/rounded glass lens.
 * #808080 keeps the inner core stable for icon legibility while blurred R/G edge gradients curve the rim rays.
 */
function buildDisplacementDataUri(size: number): string {
  return buildLiquidGlassDisplacementUri(size, DEFAULT_LIQUID_GLASS_SETTINGS);
}

/** Smooth rounded iOS-style Pause & Play glyphs with soft frosted glass luminescence. */
const FrostedPlayPauseGlyph: React.FC<{ isPlaying: boolean }> = ({ isPlaying }) => {
  const renderSvg = (className: string) =>
    isPlaying ? (
      <svg
        viewBox="0 0 24 24"
        fill="currentColor"
        className={className}
        aria-hidden="true"
      >
        <rect x="6.5" y="5" width="4" height="14" rx="1.8" />
        <rect x="13.5" y="5" width="4" height="14" rx="1.8" />
      </svg>
    ) : (
      <svg
        viewBox="0 0 24 24"
        fill="currentColor"
        className={className}
        aria-hidden="true"
      >
        <path d="M8.2 5.45C7.18 4.84 6 5.56 6 6.74v10.52c0 1.18 1.18 1.9 2.2 1.29l9.12-5.26c1.02-.59 1.02-1.99 0-2.58L8.2 5.45z" />
      </svg>
    );

  return (
    <AnimatePresence mode="wait" initial={false}>
      <motion.span
        key={isPlaying ? 'pause' : 'play'}
        initial={{ opacity: 0.45, scale: 0.8 }}
        animate={{ opacity: 1, scale: 1 }}
        exit={{ opacity: 0.45, scale: 0.8 }}
        transition={{ duration: 0.14, ease: [0.22, 1, 0.36, 1] }}
        className="relative z-10 flex items-center justify-center w-4 h-4 pointer-events-none"
      >
        {/* Subtle frosted glow echo behind the glyph */}
        {renderSvg('absolute inset-0 w-4 h-4 text-white/55 blur-[2.2px] scale-108')}
        {/* Crisp rounded frosted crystal foreground glyph */}
        {renderSvg('relative w-4 h-4 text-white/95 drop-shadow-[0_1px_4px_rgba(0,0,0,0.6)]')}
      </motion.span>
    </AnimatePresence>
  );
};

/**
 * Smoked-quartz iOS Liquid Glass Play/Pause button:
 * - Parameterized via LiquidGlassSettings (with our verified dark smoked crystal preset as default).
 * - Contour glow, rim bounce, and ambient aura track the selected Accent Palette (`var(--accent)`).
 * - Crisp iOS specular edge bevel follows pointer angle and FFT bass energy (--bass) without React re-renders.
 */
export const LiquidGlassPlayButton: React.FC<LiquidGlassPlayButtonProps> = ({
  isPlaying,
  settings = DEFAULT_LIQUID_GLASS_SETTINGS,
  size = DEFAULT_BTN_SIZE,
  disableAudioPulse = false,
  onTogglePlay,
}) => {
  const rawId = useId();
  const filterId = `lg-play-${rawId.replace(/[^a-zA-Z0-9_-]/g, '')}`;

  const displacementUri = useMemo(
    () =>
      size === DEFAULT_BTN_SIZE &&
      settings.borderRadius === DEFAULT_LIQUID_GLASS_SETTINGS.borderRadius &&
      settings.bezelDepth === DEFAULT_LIQUID_GLASS_SETTINGS.bezelDepth
        ? buildDisplacementDataUri(size)
        : buildLiquidGlassDisplacementUri(size, settings),
    [size, settings.borderRadius, settings.bezelDepth]
  );

  const tokens = useMemo(
    () => getLiquidGlassStyleTokens(settings, filterId, size),
    [settings, filterId, size]
  );

  const wrapperRef = useRef<HTMLDivElement>(null);
  const causticParallaxRef = useRef<HTMLDivElement>(null);
  const rimHighlightRef = useRef<HTMLSpanElement>(null);
  const pointerGlintRef = useRef<HTMLDivElement>(null);

  useBassLevel(wrapperRef, isPlaying && !disableAudioPulse);

  const handlePointerMove = useCallback(
    (e: React.PointerEvent<HTMLButtonElement>) => {
      const rect = e.currentTarget.getBoundingClientRect();
      const nx = Math.min(1, Math.max(0, (e.clientX - rect.left) / rect.width));
      const ny = Math.min(1, Math.max(0, (e.clientY - rect.top) / rect.height));
      const dx = (nx - 0.5) * 2;
      const dy = (ny - 0.5) * 2;
      const angleDeg = Math.atan2(dy, dx) * (180 / Math.PI) + 90;

      if (causticParallaxRef.current) {
        causticParallaxRef.current.style.transition = 'transform 70ms linear';
        causticParallaxRef.current.style.transform = `translate3d(${(-dx * 4).toFixed(2)}px, ${(-dy * 4).toFixed(2)}px, 0)`;
      }
      if (rimHighlightRef.current) {
        rimHighlightRef.current.style.background = `linear-gradient(${angleDeg.toFixed(1)}deg, rgba(255,255,255,0.72) 0%, rgba(255,255,255,0.16) 36%, rgba(255,255,255,0.03) 64%, rgba(255,255,255,0.28) 100%)`;
      }
      if (pointerGlintRef.current) {
        pointerGlintRef.current.style.opacity = '1';
        pointerGlintRef.current.style.background = `radial-gradient(circle 16px at ${(nx * 100).toFixed(1)}% ${(ny * 100).toFixed(1)}%, rgba(255,255,255,0.22) 0%, rgba(255,255,255,0.05) 48%, transparent 78%)`;
      }
    },
    []
  );

  const handlePointerLeave = useCallback(() => {
    if (causticParallaxRef.current) {
      causticParallaxRef.current.style.transition = 'transform 380ms cubic-bezier(0.22, 1, 0.36, 1)';
      causticParallaxRef.current.style.transform = 'translate3d(0px, 0px, 0)';
    }
    if (rimHighlightRef.current) {
      rimHighlightRef.current.style.background =
        'linear-gradient(135deg, rgba(255,255,255,0.62) 0%, rgba(255,255,255,0.12) 38%, rgba(255,255,255,0.03) 65%, rgba(255,255,255,0.24) 100%)';
    }
    if (pointerGlintRef.current) {
      pointerGlintRef.current.style.opacity = '0';
    }
  }, []);

  const accent = 'var(--accent)';
  const innerRadius = Math.max(0, tokens.borderRadius - 1);
  const innerSize = Math.max(20, size - 2);
  const ringSize = Math.max(18, size - 6);

  if (settings.glossyButtons === false) {
    return (
      <div
        ref={wrapperRef}
        className="relative flex items-center justify-center shrink-0"
      >
        <motion.button
          type="button"
          onClick={onTogglePlay}
          whileHover={{ scale: 1.06 }}
          whileTap={{ scale: 0.94 }}
          transition={{ duration: 0.14 }}
          style={{ width: size, height: size }}
          className="relative z-10 rounded-full bg-transparent hover:bg-white/[0.08] border border-transparent hover:border-white/[0.08] text-[#F4F2F7] hover:text-[var(--accent)] flex items-center justify-center cursor-pointer shrink-0 transition-colors"
          title={isPlaying ? 'Pause (Space)' : 'Play (Space)'}
          aria-label={isPlaying ? 'Pause' : 'Play'}
        >
          {isPlaying ? (
            <svg viewBox="0 0 24 24" fill="currentColor" className="w-[18px] h-[18px]" aria-hidden="true">
              <rect x="6.5" y="5" width="4" height="14" rx="1.8" />
              <rect x="13.5" y="5" width="4" height="14" rx="1.8" />
            </svg>
          ) : (
            <svg viewBox="0 0 24 24" fill="currentColor" className="w-[18px] h-[18px] ml-0.5" aria-hidden="true">
              <path d="M8.2 5.45C7.18 4.84 6 5.56 6 6.74v10.52c0 1.18 1.18 1.9 2.2 1.29l9.12-5.26c1.02-.59 1.02-1.99 0-2.58L8.2 5.45z" />
            </svg>
          )}
        </motion.button>
      </div>
    );
  }

  return (
    <div
      ref={wrapperRef}
      className="relative flex items-center justify-center shrink-0"
      style={{ '--bass': '0' } as React.CSSProperties}
    >
      <style>{`
        @keyframes lg-rim-drift {
          0%   { transform: rotate(0deg) scale(1); }
          50%  { transform: rotate(180deg) scale(1.04); }
          100% { transform: rotate(360deg) scale(1); }
        }
        @keyframes lg-wave-sway {
          0%   { transform: translate3d(-2.5px, -1.5px, 0) rotate(-14deg); }
          50%  { transform: translate3d(2.5px, 1.5px, 0) rotate(-4deg); }
          100% { transform: translate3d(-2.5px, -1.5px, 0) rotate(-14deg); }
        }
        @media (prefers-reduced-motion: reduce) {
          .lg-caustic-anim {
            animation: none !important;
          }
        }
      `}</style>

      {/* Hidden SVG filter defining subtle 3-channel quartz displacement */}
      <svg
        width="0"
        height="0"
        style={{ position: 'absolute', pointerEvents: 'none' }}
        aria-hidden="true"
      >
        <filter
          id={filterId}
          x="0"
          y="0"
          width="100%"
          height="100%"
          filterUnits="objectBoundingBox"
          primitiveUnits="userSpaceOnUse"
          colorInterpolationFilters="sRGB"
        >
          <feImage
            x="0"
            y="0"
            width={size}
            height={size}
            href={displacementUri}
            result="displacementMap"
          />
          <feDisplacementMap
            in="SourceGraphic"
            in2="displacementMap"
            scale={tokens.scaleR}
            xChannelSelector="R"
            yChannelSelector="G"
          />
          <feColorMatrix
            type="matrix"
            result="displacedR"
            values="1 0 0 0 0  0 0 0 0 0  0 0 0 0 0  0 0 0 1 0"
          />
          <feDisplacementMap
            in="SourceGraphic"
            in2="displacementMap"
            scale={tokens.scaleG}
            xChannelSelector="R"
            yChannelSelector="G"
          />
          <feColorMatrix
            type="matrix"
            result="displacedG"
            values="0 0 0 0 0  0 1 0 0 0  0 0 0 0 0  0 0 0 1 0"
          />
          <feDisplacementMap
            in="SourceGraphic"
            in2="displacementMap"
            scale={tokens.scaleB}
            xChannelSelector="R"
            yChannelSelector="G"
          />
          <feColorMatrix
            type="matrix"
            result="displacedB"
            values="0 0 0 0 0  0 0 0 0 0  0 0 1 0 0  0 0 0 1 0"
          />
          <feBlend in="displacedR" in2="displacedG" mode="screen" result="rg" />
          <feBlend in="rg" in2="displacedB" mode="screen" />
        </filter>
      </svg>

      {/* Strictly Inside-Orb Caustic Field */}
      <div
        aria-hidden="true"
        className="pointer-events-none absolute left-1/2 top-1/2 -translate-x-1/2 -translate-y-1/2 overflow-hidden z-0"
        style={{
          width: innerSize,
          height: innerSize,
          borderRadius: innerRadius,
        }}
      >
        <div
          ref={causticParallaxRef}
          className="w-full h-full flex items-center justify-center"
        >
          <div
            className="relative rounded-full flex items-center justify-center transition-opacity duration-300"
            style={{
              width: ringSize,
              height: ringSize,
              transform: 'scale(calc(0.95 + var(--bass, 0) * 0.22))',
              opacity: isPlaying ? 'calc(0.75 + var(--bass, 0) * 0.25)' : 0.48,
            }}
          >
            {/* Orbiting silver + Accent Palette perimeter contour ring */}
            <div
              className="lg-caustic-anim absolute inset-[1px]"
              style={{
                borderRadius: '44% 56% 49% 51% / 50% 45% 55% 50%',
                border: `1.5px solid color-mix(in srgb, ${accent} 38%, rgba(226, 232, 240, 0.48))`,
                boxShadow: `inset 0 0 10px color-mix(in srgb, ${accent} 28%, transparent)`,
                animation: 'lg-rim-drift 11s linear infinite',
                animationPlayState: isPlaying ? 'running' : 'paused',
              }}
            />

            {/* Drifting curved acoustic light line along inner rim */}
            <div
              className="lg-caustic-anim absolute left-1/2 top-1/2 -translate-x-1/2 -translate-y-1/2 w-[38px] h-[26px] rounded-full"
              style={{
                borderTop: '1px solid rgba(255, 255, 255, 0.34)',
                borderBottom: `1.5px solid color-mix(in srgb, ${accent} 46%, rgba(226, 232, 240, 0.36))`,
                animation: 'lg-wave-sway 9s ease-in-out infinite',
                animationPlayState: isPlaying ? 'running' : 'paused',
              }}
            />

            {/* Deep obsidian center shield keeping icon contrast crystal-clear */}
            <div
              className="absolute inset-[7px] rounded-full"
              style={{
                background:
                  'radial-gradient(circle, rgba(9, 11, 16, 0.88) 28%, rgba(12, 15, 22, 0.42) 76%, transparent 100%)',
              }}
            />
          </div>
        </div>
      </div>

      {/* Liquid Glass Orb Button */}
      <motion.button
        type="button"
        onClick={onTogglePlay}
        onPointerMove={handlePointerMove}
        onPointerLeave={handlePointerLeave}
        whileHover={{ scale: 1.09 }}
        whileTap={{ scale: 0.91, scaleX: 1.07, scaleY: 0.91 }}
        transition={{ type: 'spring', stiffness: 480, damping: 22, mass: 0.65 }}
        style={{
          width: size,
          height: size,
          borderRadius: tokens.borderRadius,
          background: tokens.background,
          WebkitBackdropFilter: tokens.WebkitBackdropFilter,
          backdropFilter: tokens.backdropFilter,
          boxShadow: [
            'inset 0 0 0 1px rgba(255, 255, 255, 0.14)',
            'inset 0 1px 2px rgba(255, 255, 255, 0.22)',
            'inset 0 -1px 4px rgba(0, 0, 0, 0.45)',
            '0 4px 12px rgba(0, 0, 0, 0.52)',
          ].join(', '),
        }}
        className="relative z-10 flex items-center justify-center cursor-pointer shrink-0 text-white overflow-hidden"
        title={isPlaying ? 'Pause (Space)' : 'Play (Space)'}
        aria-label={isPlaying ? 'Pause' : 'Play'}
      >
        {/* Crisp 1.5px directional specular rim ring */}
        <span
          ref={rimHighlightRef}
          aria-hidden="true"
          className="pointer-events-none absolute inset-0"
          style={{
            borderRadius: tokens.borderRadius,
            padding: '1.5px',
            background:
              'linear-gradient(135deg, rgba(255,255,255,0.62) 0%, rgba(255,255,255,0.12) 38%, rgba(255,255,255,0.03) 65%, rgba(255,255,255,0.24) 100%)',
            WebkitMask: 'linear-gradient(#fff 0 0) content-box, linear-gradient(#fff 0 0)',
            WebkitMaskComposite: 'xor',
            maskComposite: 'exclude',
          }}
        />

        {/* Delicate bass-modulated bottom rim bounce light */}
        <span
          aria-hidden="true"
          className="pointer-events-none absolute inset-x-[6px] bottom-[1px] h-[11px] rounded-b-full"
          style={{
            background: `radial-gradient(ellipse 68% 58% at 50% 100%, color-mix(in srgb, ${accent} 46%, rgba(255,255,255,0.24)) 0%, transparent 74%)`,
            opacity: isPlaying ? 'calc(0.32 + var(--bass, 0) * 0.45)' : 0.24,
          }}
        />

        {/* Subtle focused cursor specular glint */}
        <div
          ref={pointerGlintRef}
          aria-hidden="true"
          className="pointer-events-none absolute inset-0 transition-opacity duration-200"
          style={{ opacity: 0, borderRadius: tokens.borderRadius }}
        />

        <FrostedPlayPauseGlyph isPlaying={isPlaying} />
      </motion.button>
    </div>
  );
};
