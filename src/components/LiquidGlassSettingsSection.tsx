import React, { useState } from 'react';
import { ChevronLeft, ChevronRight, RotateCcw, SkipBack, SkipForward, Sparkles } from 'lucide-react';
import { usePlayer } from '../context/PlayerContext';
import { LiquidGlassSettings } from '../types';
import { areLiquidGlassSettingsDefault } from '../utils/liquidGlass';
import { LiquidGlassPlayButton } from './LiquidGlassPlayButton';

interface LiquidGlassSettingsSectionProps {
  cardSurface: string;
}

type SliderKey = Exclude<keyof LiquidGlassSettings, 'glossyButtons'>;

interface SliderSpec {
  key: SliderKey;
  label: string;
  unit: string;
  min: number;
  max: number;
  step: number;
  defaultLabel: string;
  group: 'surface' | 'lens';
}

const SLIDER_SPECS: SliderSpec[] = [
  {
    key: 'borderRadius',
    label: 'Border Radius',
    unit: 'px',
    min: 4,
    max: 22,
    step: 1,
    defaultLabel: '22px (Orb)',
    group: 'surface',
  },
  {
    key: 'frost',
    label: 'Frost',
    unit: '%',
    min: 0,
    max: 30,
    step: 1,
    defaultLabel: '2%',
    group: 'surface',
  },
  {
    key: 'blur',
    label: 'Blur',
    unit: 'px',
    min: 0,
    max: 12,
    step: 0.5,
    defaultLabel: '0.5px',
    group: 'surface',
  },
  {
    key: 'refraction',
    label: 'Refraction',
    unit: '',
    min: 0,
    max: 30,
    step: 0.5,
    defaultLabel: '12.5',
    group: 'lens',
  },
  {
    key: 'bezelDepth',
    label: 'Bezel Depth',
    unit: 'px',
    min: 2,
    max: 14,
    step: 0.5,
    defaultLabel: '5px',
    group: 'lens',
  },
  {
    key: 'dispersion',
    label: 'Color Dispersion',
    unit: 'px',
    min: 0,
    max: 4,
    step: 0.25,
    defaultLabel: '1px',
    group: 'lens',
  },
];

interface PreviewBackdrop {
  id: 'dark' | 'emerald' | 'stripes' | 'warm';
  label: string;
  swatchStyle: React.CSSProperties;
  canvasStyle: React.CSSProperties;
}

const PREVIEW_BACKDROPS: PreviewBackdrop[] = [
  {
    id: 'dark',
    label: 'Studio Bar',
    swatchStyle: {
      background: 'radial-gradient(circle at 50% 50%, var(--accent) 0%, #0d161b 55%, #09090d 100%)',
    },
    canvasStyle: {
      background:
        'radial-gradient(ellipse 65% 55% at 50% 50%, color-mix(in srgb, var(--accent) 20%, transparent) 0%, rgba(12, 12, 16, 0.96) 72%), #09090D',
    },
  },
  {
    id: 'emerald',
    label: 'Botanical Bloom',
    swatchStyle: {
      background: 'linear-gradient(135deg, #064e3b 0%, #10b981 52%, #022c22 100%)',
    },
    canvasStyle: {
      background:
        'radial-gradient(circle at 30% 35%, rgba(16, 185, 129, 0.65) 0%, transparent 48%), radial-gradient(circle at 72% 62%, rgba(244, 114, 182, 0.52) 0%, transparent 45%), linear-gradient(135deg, #06281e 0%, #0d3b2e 50%, #071915 100%)',
    },
  },
  {
    id: 'stripes',
    label: 'Refraction Lines',
    swatchStyle: {
      background:
        'repeating-linear-gradient(-38deg, #334155 0 4px, #0f172a 4px 8px)',
    },
    canvasStyle: {
      background:
        'repeating-linear-gradient(-36deg, rgba(148, 163, 184, 0.26) 0px, rgba(148, 163, 184, 0.26) 4px, rgba(12, 14, 22, 0.96) 4px, rgba(12, 14, 22, 0.96) 13px), #0B0D14',
    },
  },
  {
    id: 'warm',
    label: 'Sunset Vinyl',
    swatchStyle: {
      background: 'linear-gradient(135deg, #7c2d12 0%, #ec4899 55%, #3b0764 100%)',
    },
    canvasStyle: {
      background:
        'radial-gradient(circle at 35% 40%, rgba(251, 146, 60, 0.58) 0%, transparent 50%), radial-gradient(circle at 70% 60%, rgba(236, 72, 153, 0.55) 0%, transparent 50%), linear-gradient(135deg, #1d0c18 0%, #2a1023 52%, #110b19 100%)',
    },
  },
];

function formatValue(value: number, unit: string): string {
  const formatted = Number.isInteger(value) ? value.toString() : value.toFixed(2).replace(/\.?0+$/, '');
  return unit ? `${formatted}${unit}` : formatted;
}

export const LiquidGlassSettingsSection: React.FC<LiquidGlassSettingsSectionProps> = ({
  cardSurface,
}) => {
  const {
    liquidGlassSettings,
    setLiquidGlassSettings,
    resetLiquidGlassSettings,
    currentTrack,
    coverMap,
    isPlaying,
  } = usePlayer();

  const [bgIndex, setBgIndex] = useState<number>(0);
  const [previewPlaying, setPreviewPlaying] = useState<boolean>(true);

  const isDefault = areLiquidGlassSettingsDefault(liquidGlassSettings);
  const currentBackdrop = PREVIEW_BACKDROPS[bgIndex] ?? PREVIEW_BACKDROPS[0];

  const handleSliderChange = (key: SliderKey, rawValue: number) => {
    setLiquidGlassSettings((prev) => ({
      ...prev,
      [key]: rawValue,
    }));
  };

  const cycleBackdrop = (delta: number) => {
    setBgIndex((prev) => (prev + delta + PREVIEW_BACKDROPS.length) % PREVIEW_BACKDROPS.length);
  };

  const renderSlider = (spec: SliderSpec) => {
    const val = liquidGlassSettings[spec.key];
    return (
      <div key={spec.key} className="space-y-1.5">
        <div className="flex items-center justify-between gap-2">
          <label
            htmlFor={`lg-slider-${spec.key}`}
            className="text-xs font-medium text-[#E2E8F0]"
          >
            {spec.label}
          </label>
          <span className="font-mono text-[11px] font-semibold text-[var(--accent)] tabular-nums">
            {formatValue(val, spec.unit)}
          </span>
        </div>
        <input
          id={`lg-slider-${spec.key}`}
          type="range"
          min={spec.min}
          max={spec.max}
          step={spec.step}
          value={val}
          onChange={(e) => handleSliderChange(spec.key, parseFloat(e.target.value))}
          aria-label={spec.label}
          className="w-full h-1.5 rounded-lg appearance-none cursor-pointer accent-[var(--accent)] bg-white/[0.1]"
        />
      </div>
    );
  };

  const surfaceSliders = SLIDER_SPECS.filter((s) => s.group === 'surface');
  const lensSliders = SLIDER_SPECS.filter((s) => s.group === 'lens');

  return (
    <div className={`p-5 rounded-2xl border space-y-5 shadow-sm ${cardSurface}`}>
      {/* Header + Reset */}
      <div className="flex flex-wrap items-center justify-between gap-3 pb-3 border-b border-white/[0.06]">
        <div className="flex items-center gap-3 min-w-0">
          <div className="w-8 h-8 rounded-lg bg-[var(--accent)]/15 border border-[var(--accent)]/30 flex items-center justify-center text-[var(--accent)] shrink-0">
            <Sparkles className="w-4 h-4" />
          </div>
          <div className="min-w-0">
            <div className="flex items-center gap-2">
              <h3 className="text-xs font-semibold text-[#F4F2F7]">Liquid Glass Controls</h3>
              <span className="font-mono text-[10px] px-2 py-0.5 rounded-full bg-white/[0.05] border border-white/[0.08] text-[#94A3B8]">
                {isDefault ? 'Default Preset' : 'Custom'}
              </span>
            </div>
          </div>
        </div>

        <button
          type="button"
          onClick={resetLiquidGlassSettings}
          disabled={isDefault}
          aria-label="Reset liquid glass settings to defaults"
          className="lg-pill h-8 px-3 text-xs font-medium text-[#E2E8F0] inline-flex items-center gap-1.5 disabled:opacity-40 disabled:cursor-not-allowed cursor-pointer shrink-0"
        >
          <RotateCcw className="w-3.5 h-3.5 text-[#94A3B8]" />
          <span>Reset</span>
        </button>
      </div>

      {/* Glossy Glass Buttons ON/OFF Toggle */}
      <div className="flex items-center justify-between gap-4 px-3.5 py-2.5 rounded-xl bg-white/[0.025] border border-white/[0.06]">
        <div className="flex items-center gap-2 min-w-0">
          <span className="text-xs font-semibold text-[#F4F2F7]">Glossy Glass Buttons</span>
          <span className="font-mono text-[10px] px-1.5 py-0.5 rounded bg-white/[0.05] text-[#94A3B8]">
            {liquidGlassSettings.glossyButtons ? 'On' : 'Off · Classic'}
          </span>
        </div>

        <button
          type="button"
          role="switch"
          aria-checked={liquidGlassSettings.glossyButtons}
          aria-label="Toggle glossy glass buttons"
          onClick={() =>
            setLiquidGlassSettings((prev) => ({
              ...prev,
              glossyButtons: !prev.glossyButtons,
            }))
          }
          className={`relative w-11 h-6 rounded-full transition-colors duration-200 cursor-pointer shrink-0 border ${
            liquidGlassSettings.glossyButtons
              ? 'bg-[var(--accent)] border-[var(--accent)] shadow-[0_0_12px_var(--accent-glow)]'
              : 'bg-white/[0.1] border-white/[0.14]'
          }`}
        >
          <span
            className={`block w-4 h-4 rounded-full bg-white shadow transition-transform duration-200 ${
              liquidGlassSettings.glossyButtons ? 'translate-x-6' : 'translate-x-1'
            }`}
          />
        </button>
      </div>

      {/* Sliders + Small Live Preview */}
      <div className="grid grid-cols-1 lg:grid-cols-[1.15fr_1fr] gap-5 items-start">
        {/* Left: Generator Sliders */}
        <div className={`space-y-3.5 transition-opacity duration-200 ${
          liquidGlassSettings.glossyButtons ? 'opacity-100' : 'opacity-50'
        }`}>
          <div className="space-y-3">
            {surfaceSliders.map(renderSlider)}
            {lensSliders.map(renderSlider)}
          </div>
        </div>

        {/* Right: Small Interactive Preview */}
        <div className="space-y-2.5">
          <div className="flex items-center justify-between gap-2">
            <span className="text-xs font-semibold text-[#F4F2F7]">Preview</span>

            <div className="flex items-center gap-1.5" role="group" aria-label="Preview background">
              <button
                type="button"
                onClick={() => cycleBackdrop(-1)}
                aria-label="Previous preview background"
                className="w-6 h-6 rounded-md bg-white/[0.04] hover:bg-white/[0.09] border border-white/[0.08] flex items-center justify-center text-[#94A3B8] hover:text-white transition-colors cursor-pointer"
              >
                <ChevronLeft className="w-3.5 h-3.5" />
              </button>

              {PREVIEW_BACKDROPS.map((bg, idx) => {
                const selected = idx === bgIndex;
                return (
                  <button
                    key={bg.id}
                    type="button"
                    onClick={() => setBgIndex(idx)}
                    aria-label={bg.label}
                    aria-current={selected ? 'true' : undefined}
                    title={bg.label}
                    className={`w-6 h-6 rounded-md border transition-all cursor-pointer ${
                      selected
                        ? 'border-[var(--accent)] ring-1 ring-[var(--accent)]/60 scale-105'
                        : 'border-white/[0.12] opacity-70 hover:opacity-100'
                    }`}
                    style={bg.swatchStyle}
                  />
                );
              })}

              <button
                type="button"
                onClick={() => cycleBackdrop(1)}
                aria-label="Next preview background"
                className="w-6 h-6 rounded-md bg-white/[0.04] hover:bg-white/[0.09] border border-white/[0.08] flex items-center justify-center text-[#94A3B8] hover:text-white transition-colors cursor-pointer"
              >
                <ChevronRight className="w-3.5 h-3.5" />
              </button>
            </div>
          </div>

          <div
            className="relative h-[228px] rounded-xl border border-white/[0.08] overflow-hidden flex flex-col items-center justify-center select-none"
            style={currentBackdrop.canvasStyle}
          >
            {/* Subtle background watermark typography to visualize live lens refraction */}
            <div
              aria-hidden="true"
              className="pointer-events-none absolute inset-0 flex flex-col items-center justify-center text-center leading-[0.88] tracking-tight font-bold text-[38px] text-white/25"
            >
              <span>Liquid</span>
              <span>Glass</span>
            </div>

            {/* Studio Bar scene shows real PlayerBar context; color/stripe scenes test raw lens bending */}
            <div
              className={`relative z-10 flex items-center gap-4 transition-colors duration-200 ${
                currentBackdrop.id === 'dark'
                  ? 'lg-bar-surface px-6 py-3 rounded-2xl border border-white/[0.09] shadow-[0_12px_36px_rgba(0,0,0,0.6)]'
                  : 'px-4 py-2'
              }`}
            >
              <span className="lg-orb-subtle w-7 h-7 flex items-center justify-center text-[#94A3B8]/85 pointer-events-none">
                <SkipBack className="w-3.5 h-3.5" />
              </span>
              <LiquidGlassPlayButton
                isPlaying={previewPlaying}
                coverUrl={currentTrack ? coverMap[currentTrack.id] || currentTrack.cover_art : null}
                trackKey={currentTrack?.id}
                settings={liquidGlassSettings}
                disableAudioPulse={!isPlaying}
                onTogglePlay={() => setPreviewPlaying((p) => !p)}
              />
              <span className="lg-orb-subtle w-7 h-7 flex items-center justify-center text-[#94A3B8]/85 pointer-events-none">
                <SkipForward className="w-3.5 h-3.5" />
              </span>
            </div>

            <div className="pointer-events-none absolute bottom-2.5 inset-x-3 flex items-center justify-start text-[10px] font-mono text-white/65">
              <span>{currentBackdrop.label}</span>
            </div>
          </div>
        </div>
      </div>
    </div>
  );
};
