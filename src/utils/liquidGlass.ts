import { LiquidGlassSettings } from '../types';

export const LIQUID_GLASS_STORAGE_KEY = 'offline_player_liquid_glass_settings';

/**
 * Default smoked-quartz Liquid Glass tuning calibrated for the 44x44px Play/Pause orb.
 * Kept as the baseline default preset on first launch and Reset.
 */
export const DEFAULT_LIQUID_GLASS_SETTINGS: LiquidGlassSettings = {
  glossyButtons: true,
  borderRadius: 22,
  frost: 2,
  blur: 0.5,
  refraction: 12.5,
  bezelDepth: 5,
  dispersion: 1,
};

const clamp = (value: number, min: number, max: number): number =>
  Math.min(max, Math.max(min, value));

export function clampLiquidGlassSettings(
  raw: Partial<LiquidGlassSettings> | null | undefined
): LiquidGlassSettings {
  const src = raw ?? {};
  const num = (val: unknown, fallback: number): number =>
    typeof val === 'number' && Number.isFinite(val) ? val : fallback;

  return {
    glossyButtons:
      typeof src.glossyButtons === 'boolean'
        ? src.glossyButtons
        : DEFAULT_LIQUID_GLASS_SETTINGS.glossyButtons,
    borderRadius: Math.round(clamp(num(src.borderRadius, DEFAULT_LIQUID_GLASS_SETTINGS.borderRadius), 4, 22)),
    frost: Math.round(clamp(num(src.frost, DEFAULT_LIQUID_GLASS_SETTINGS.frost), 0, 30)),
    blur: Math.round(clamp(num(src.blur, DEFAULT_LIQUID_GLASS_SETTINGS.blur), 0, 12) * 2) / 2,
    refraction: Math.round(clamp(num(src.refraction, DEFAULT_LIQUID_GLASS_SETTINGS.refraction), 0, 30) * 2) / 2,
    bezelDepth: Math.round(clamp(num(src.bezelDepth, DEFAULT_LIQUID_GLASS_SETTINGS.bezelDepth), 2, 14) * 2) / 2,
    dispersion: Math.round(clamp(num(src.dispersion, DEFAULT_LIQUID_GLASS_SETTINGS.dispersion), 0, 4) * 4) / 4,
  };
}

export function areLiquidGlassSettingsDefault(settings: LiquidGlassSettings): boolean {
  return (
    settings.glossyButtons === DEFAULT_LIQUID_GLASS_SETTINGS.glossyButtons &&
    settings.borderRadius === DEFAULT_LIQUID_GLASS_SETTINGS.borderRadius &&
    settings.frost === DEFAULT_LIQUID_GLASS_SETTINGS.frost &&
    settings.blur === DEFAULT_LIQUID_GLASS_SETTINGS.blur &&
    settings.refraction === DEFAULT_LIQUID_GLASS_SETTINGS.refraction &&
    settings.bezelDepth === DEFAULT_LIQUID_GLASS_SETTINGS.bezelDepth &&
    settings.dispersion === DEFAULT_LIQUID_GLASS_SETTINGS.dispersion
  );
}

export function loadLiquidGlassSettings(): LiquidGlassSettings {
  try {
    const saved = localStorage.getItem(LIQUID_GLASS_STORAGE_KEY);
    if (!saved) return { ...DEFAULT_LIQUID_GLASS_SETTINGS };
    return clampLiquidGlassSettings(JSON.parse(saved) as Partial<LiquidGlassSettings>);
  } catch {
    return { ...DEFAULT_LIQUID_GLASS_SETTINGS };
  }
}

export function saveLiquidGlassSettings(settings: LiquidGlassSettings): void {
  try {
    localStorage.setItem(LIQUID_GLASS_STORAGE_KEY, JSON.stringify(settings));
  } catch (err) {
    console.warn('Failed to persist liquid glass settings:', err);
  }
}

/**
 * Generates a 1:1 encoded SVG displacement map scaled proportionally for any orb size.
 * #808080 preserves clean center legibility while edge R/G gradients bend rim rays cleanly.
 */
export function buildLiquidGlassDisplacementUri(size: number, settings: LiquidGlassSettings): string {
  const ratio = size / 44;
  const scaledBezel = settings.bezelDepth * ratio;
  const scaledRadius = settings.borderRadius * ratio;
  const innerPad = clamp(scaledBezel, 1.2, size * 0.36);
  const innerSize = Math.max(4, size - innerPad * 2);
  const innerRadius = Math.min(innerSize / 2, Math.max(0, scaledRadius - innerPad));
  const edgePct = Math.round(clamp((innerPad / size) * 55, 2, 10));
  const inBlur = (scaledBezel * 0.56).toFixed(2);

  const svg = [
    `<svg xmlns="http://www.w3.org/2000/svg" width="${size}" height="${size}" viewBox="0 0 ${size} ${size}">`,
    '<defs>',
    `<linearGradient id="Y" x1="0" x2="0" y1="${edgePct}%" y2="${100 - edgePct}%"><stop offset="0%" stop-color="#0F0"/><stop offset="100%" stop-color="#000"/></linearGradient>`,
    `<linearGradient id="X" x1="${edgePct}%" x2="${100 - edgePct}%" y1="0" y2="0"><stop offset="0%" stop-color="#F00"/><stop offset="100%" stop-color="#000"/></linearGradient>`,
    '<filter id="out"><feGaussianBlur stdDeviation="0.9"/></filter>',
    `<filter id="in"><feGaussianBlur stdDeviation="${inBlur}"/></filter>`,
    '</defs>',
    `<rect width="${size}" height="${size}" fill="#808080"/>`,
    '<g filter="url(#out)">',
    `<rect width="${size}" height="${size}" fill="#000080"/>`,
    `<rect width="${size}" height="${size}" fill="url(#Y)" style="mix-blend-mode:screen"/>`,
    `<rect width="${size}" height="${size}" fill="url(#X)" style="mix-blend-mode:screen"/>`,
    `<rect x="${innerPad.toFixed(1)}" y="${innerPad.toFixed(1)}" width="${innerSize.toFixed(1)}" height="${innerSize.toFixed(1)}" rx="${innerRadius.toFixed(1)}" ry="${innerRadius.toFixed(1)}" fill="#808080" filter="url(#in)"/>`,
    '</g>',
    '</svg>',
  ].join('');

  return `data:image/svg+xml;utf8,${encodeURIComponent(svg)}`;
}

/**
 * Generates an encoded SVG displacement map for wide rectangular/pill glass buttons
 * using the same center-preserve #808080 and R/G edge refraction curves as orbs.
 */
export function buildLiquidGlassPillDisplacementUri(
  width: number,
  height: number,
  settings: LiquidGlassSettings
): string {
  const ratio = height / 44;
  const scaledBezel = settings.bezelDepth * ratio;
  const scaledRadius = Math.min(height / 2, settings.borderRadius * ratio);
  const innerPad = clamp(scaledBezel, 1.2, height * 0.34);
  const innerW = Math.max(4, width - innerPad * 2);
  const innerH = Math.max(4, height - innerPad * 2);
  const innerRadius = Math.min(innerH / 2, Math.max(0, scaledRadius - innerPad));
  const edgePctY = Math.round(clamp((innerPad / height) * 55, 2, 10));
  const edgePctX = Math.round(clamp((innerPad / width) * 55, 1, 6));
  const inBlur = (scaledBezel * 0.56).toFixed(2);

  const svg = [
    `<svg xmlns="http://www.w3.org/2000/svg" width="${width}" height="${height}" viewBox="0 0 ${width} ${height}">`,
    '<defs>',
    `<linearGradient id="Y" x1="0" x2="0" y1="${edgePctY}%" y2="${100 - edgePctY}%"><stop offset="0%" stop-color="#0F0"/><stop offset="100%" stop-color="#000"/></linearGradient>`,
    `<linearGradient id="X" x1="${edgePctX}%" x2="${100 - edgePctX}%" y1="0" y2="0"><stop offset="0%" stop-color="#F00"/><stop offset="100%" stop-color="#000"/></linearGradient>`,
    '<filter id="out"><feGaussianBlur stdDeviation="0.9"/></filter>',
    `<filter id="in"><feGaussianBlur stdDeviation="${inBlur}"/></filter>`,
    '</defs>',
    `<rect width="${width}" height="${height}" fill="#808080"/>`,
    '<g filter="url(#out)">',
    `<rect width="${width}" height="${height}" fill="#000080"/>`,
    `<rect width="${width}" height="${height}" fill="url(#Y)" style="mix-blend-mode:screen"/>`,
    `<rect width="${width}" height="${height}" fill="url(#X)" style="mix-blend-mode:screen"/>`,
    `<rect x="${innerPad.toFixed(1)}" y="${innerPad.toFixed(1)}" width="${innerW.toFixed(1)}" height="${innerH.toFixed(1)}" rx="${innerRadius.toFixed(1)}" ry="${innerRadius.toFixed(1)}" fill="#808080" filter="url(#in)"/>`,
    '</g>',
    '</svg>',
  ].join('');

  return `data:image/svg+xml;utf8,${encodeURIComponent(svg)}`;
}

/** Computes scaled RGB displacement values for a target orb diameter. */
export function getLiquidGlassScales(settings: LiquidGlassSettings, size = 44) {
  const ratio = size / 44;
  return {
    scaleR: Number(Math.max(0, (settings.refraction + settings.dispersion) * ratio).toFixed(2)),
    scaleG: Number(Math.max(0, settings.refraction * ratio).toFixed(2)),
    scaleB: Number(Math.max(0, (settings.refraction - settings.dispersion) * ratio).toFixed(2)),
  };
}

/**
 * Maps slider settings to Chromium backdrop-filter, WebKit fallback, fill tint, and RGB displacement scales.
 */
export function getLiquidGlassStyleTokens(settings: LiquidGlassSettings, filterId: string, size = 44) {
  const preBlur =
    settings.blur <= 0.5 ? settings.blur * 0.8 : 0.4 + (settings.blur - 0.5) * 0.4;
  const postBlur = Math.max(0, settings.blur - 0.5);
  const webkitBlur = Math.max(1.5, settings.blur * 2.5);

  const background =
    settings.frost <= 0
      ? 'rgba(12, 15, 22, 0.2)'
      : `color-mix(in srgb, rgba(255, 255, 255, 0.85) ${settings.frost}%, rgba(12, 15, 22, 0.2))`;

  const postBlurPart = postBlur > 0 ? ` blur(${postBlur.toFixed(2)}px)` : '';
  const { scaleR, scaleG, scaleB } = getLiquidGlassScales(settings, size);

  return {
    borderRadius: Math.round(settings.borderRadius * (size / 44)),
    background,
    backdropFilter: `blur(${preBlur.toFixed(2)}px) url(#${filterId})${postBlurPart} saturate(1.16) brightness(1.06) contrast(1.06)`,
    WebkitBackdropFilter: `blur(${webkitBlur.toFixed(1)}px) saturate(1.2) brightness(1.06) contrast(1.05)`,
    scaleR,
    scaleG,
    scaleB,
  };
}

/**
 * Writes app-wide `--lg-*` CSS custom properties onto `:root` so every glass orb, pill,
 * toolbar, card, and modal across MusicVault reacts live to Settings sliders at 60fps.
 */
export function syncLiquidGlassCssVars(settings: LiquidGlassSettings): void {
  if (typeof document === 'undefined') return;
  const root = document.documentElement;
  root.dataset.glossyButtons = settings.glossyButtons ? 'on' : 'off';
  const { frost, blur, borderRadius, refraction, bezelDepth, dispersion } = settings;

  const webkitBlur = Math.max(2, blur * 2.5);
  const surfaceBlur = clamp(Math.max(10, webkitBlur * 2.2), 10, 16);
  const orbBlur = clamp(Math.max(6, blur * 2.4), 6, 12);
  const refractSat = (1.16 + (refraction / 30) * 0.24 + (dispersion / 4) * 0.14).toFixed(2);

  const frostBg =
    frost <= 0
      ? 'rgba(14, 17, 25, 0.34)'
      : `color-mix(in srgb, rgba(255, 255, 255, 0.82) ${frost}%, rgba(15, 18, 27, 0.38))`;
  const frostHover = `color-mix(in srgb, rgba(255, 255, 255, 0.9) ${Math.min(36, frost + 5)}%, rgba(24, 28, 40, 0.56))`;
  const frostLens =
    frost <= 0
      ? 'rgba(12, 15, 22, 0.2)'
      : `color-mix(in srgb, rgba(255, 255, 255, 0.85) ${frost}%, rgba(12, 15, 22, 0.2))`;
  const frostLensHover = `color-mix(in srgb, rgba(255, 255, 255, 0.88) ${Math.min(34, frost + 4)}%, rgba(16, 20, 30, 0.3))`;
  const frostSubtle = frostLens;
  const frostActive = `color-mix(in srgb, rgba(255, 255, 255, 0.85) ${Math.min(28, frost + 2)}%, color-mix(in srgb, var(--accent) 12%, rgba(11, 13, 20, 0.44)))`;
  const frostAccent = `color-mix(in srgb, rgba(255, 255, 255, 0.85) ${Math.max(2, frost)}%, color-mix(in srgb, var(--accent) 78%, rgba(12, 15, 22, 0.52)))`;
  const surfaceBg = `color-mix(in srgb, rgba(255, 255, 255, 0.78) ${Math.min(18, Math.round(frost * 0.55))}%, rgba(13, 14, 20, 0.66))`;
  const modalBg = `color-mix(in srgb, rgba(255, 255, 255, 0.82) ${Math.min(20, Math.round(frost * 0.6))}%, rgba(13, 14, 21, 0.82))`;

  const orbRadiusPx = borderRadius >= 21 ? 9999 : borderRadius;
  const orb32RadiusPx = borderRadius >= 21 ? 9999 : Math.max(3, Math.round(borderRadius * (32 / 44)));
  const orb48RadiusPx = borderRadius >= 21 ? 9999 : Math.max(4, Math.round(borderRadius * (48 / 44)));
  const pillRadiusPx = borderRadius >= 21 ? 9999 : Math.max(4, Math.round(borderRadius * 0.72));
  const btnRadiusPx = Math.max(4, Math.min(16, Math.round(borderRadius * 0.55)));
  const cardRadiusPx = Math.max(8, Math.min(20, Math.round(borderRadius * 0.78)));

  const ringAlpha = (0.14 + (bezelDepth / 14) * 0.14).toFixed(3);
  const topSheen = (0.28 + (bezelDepth / 14) * 0.28).toFixed(3);
  const rimHi = clamp(0.46 + (bezelDepth / 14) * 0.34, 0.42, 0.82).toFixed(3);
  const rimLo = clamp(0.16 + (bezelDepth / 14) * 0.16, 0.14, 0.34).toFixed(3);
  const dispAlpha = ((dispersion / 4) * 0.28).toFixed(3);

  root.style.setProperty('--lg-frost-bg', frostBg);
  root.style.setProperty('--lg-frost-bg-hover', frostHover);
  root.style.setProperty('--lg-frost-lens', frostLens);
  root.style.setProperty('--lg-frost-lens-hover', frostLensHover);
  root.style.setProperty('--lg-frost-subtle', frostSubtle);
  root.style.setProperty('--lg-frost-active', frostActive);
  root.style.setProperty('--lg-frost-accent', frostAccent);
  root.style.setProperty('--lg-surface-bg', surfaceBg);
  root.style.setProperty('--lg-modal-bg', modalBg);

  root.style.setProperty('--lg-blur', `${webkitBlur.toFixed(1)}px`);
  root.style.setProperty('--lg-surface-blur', `${surfaceBlur.toFixed(1)}px`);
  root.style.setProperty('--lg-refract-sat', refractSat);

  // Hardware-accelerated frosted CSS backdrop on orbs (real SVG feDisplacementMap stays scoped to LiquidGlassPlayButton)
  const fastOrbBackdrop = `blur(${orbBlur.toFixed(1)}px) saturate(1.22) brightness(1.04)`;

  root.style.setProperty('--lg-backdrop-orb-28', fastOrbBackdrop);
  root.style.setProperty('--lg-backdrop-orb-32', fastOrbBackdrop);
  root.style.setProperty('--lg-backdrop-orb-36', fastOrbBackdrop);
  root.style.setProperty('--lg-backdrop-orb-40', fastOrbBackdrop);
  root.style.setProperty('--lg-backdrop-orb-44', fastOrbBackdrop);
  root.style.setProperty('--lg-backdrop-orb-48', fastOrbBackdrop);
  root.style.setProperty('--lg-backdrop-orb-56', fastOrbBackdrop);
  root.style.setProperty('--lg-backdrop-pill', 'none');
  root.style.setProperty(
    '--lg-backdrop-css',
    `blur(${orbBlur.toFixed(1)}px) saturate(${refractSat}) brightness(1.04)`
  );

  root.style.setProperty('--lg-radius-orb', `${orbRadiusPx}px`);
  root.style.setProperty('--lg-radius-orb-32', `${orb32RadiusPx}px`);
  root.style.setProperty('--lg-radius-orb-48', `${orb48RadiusPx}px`);
  root.style.setProperty('--lg-radius-pill', `${pillRadiusPx}px`);
  root.style.setProperty('--lg-radius-btn', `${btnRadiusPx}px`);
  root.style.setProperty('--lg-radius-card', `${cardRadiusPx}px`);

  root.style.setProperty('--lg-ring-alpha', ringAlpha);
  root.style.setProperty('--lg-top-sheen', topSheen);
  root.style.setProperty('--lg-rim-hi', rimHi);
  root.style.setProperty('--lg-rim-lo', rimLo);
  root.style.setProperty('--lg-disp-alpha', dispAlpha);
}

const LG_POINTER_SELECTOR = '.lg-orb-subtle, .lg-orb-sm, .lg-orb-accent';

/**
 * Delegated 60fps pointer reaction tracker scoped to focal glass orbs
 * for directional specular rim angle (--lg-rim-angle) without row/input hover churn.
 */
export function initLiquidGlassPointerEffects(): () => void {
  if (typeof document === 'undefined' || typeof window === 'undefined') {
    return () => {};
  }

  let activeEl: HTMLElement | null = null;
  let rafId = 0;
  let pendingClientX = 0;
  let pendingClientY = 0;
  let pendingTarget: HTMLElement | null = null;

  const clearElement = (el: HTMLElement | null) => {
    if (!el) return;
    el.style.setProperty('--lg-hover', '0');
    el.style.setProperty('--lg-px', '0px');
    el.style.setProperty('--lg-py', '0px');
    el.style.removeProperty('--lg-rim-angle');
  };

  const flush = () => {
    rafId = 0;
    const target = pendingTarget;

    if (activeEl && activeEl !== target) {
      clearElement(activeEl);
      activeEl = null;
    }

    if (!target) return;
    if ((target as HTMLButtonElement).disabled || target.getAttribute('aria-disabled') === 'true') {
      clearElement(target);
      return;
    }

    const rect = target.getBoundingClientRect();
    if (rect.width <= 0 || rect.height <= 0) return;

    const nx = clamp((pendingClientX - rect.left) / rect.width, 0, 1);
    const ny = clamp((pendingClientY - rect.top) / rect.height, 0, 1);
    const dx = (nx - 0.5) * 2;
    const dy = (ny - 0.5) * 2;
    const angleDeg = Math.atan2(dy, dx) * (180 / Math.PI) + 90;

    target.style.setProperty('--lg-hover', '1');
    target.style.setProperty('--lg-mx', `${(nx * 100).toFixed(1)}%`);
    target.style.setProperty('--lg-my', `${(ny * 100).toFixed(1)}%`);
    target.style.setProperty('--lg-px', `${(-dx * 4).toFixed(2)}px`);
    target.style.setProperty('--lg-py', `${(-dy * 4).toFixed(2)}px`);
    target.style.setProperty('--lg-rim-angle', `${angleDeg.toFixed(1)}deg`);
    activeEl = target;
  };

  const handlePointerMove = (e: PointerEvent) => {
    if (document.documentElement.dataset.glossyButtons === 'off') {
      if (activeEl) handlePointerClear();
      return;
    }
    const rawTarget = e.target instanceof Element ? e.target : null;
    const hit = (rawTarget?.closest(`${LG_POINTER_SELECTOR}, .lg-modal`) as HTMLElement | null) ?? null;
    pendingTarget = hit && !hit.classList.contains('lg-modal') ? hit : null;
    pendingClientX = e.clientX;
    pendingClientY = e.clientY;
    if (!rafId) {
      rafId = window.requestAnimationFrame(flush);
    }
  };

  const handlePointerClear = () => {
    if (rafId) {
      window.cancelAnimationFrame(rafId);
      rafId = 0;
    }
    pendingTarget = null;
    clearElement(activeEl);
    activeEl = null;
  };

  document.addEventListener('pointermove', handlePointerMove, { passive: true });
  document.addEventListener('pointerleave', handlePointerClear);
  window.addEventListener('blur', handlePointerClear);

  return () => {
    handlePointerClear();
    document.removeEventListener('pointermove', handlePointerMove);
    document.removeEventListener('pointerleave', handlePointerClear);
    window.removeEventListener('blur', handlePointerClear);
  };
}
