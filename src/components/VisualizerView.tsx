import React, { useEffect, useMemo, useRef, useState } from 'react';
import {
  BarChart2,
  Disc3,
  Waves,
  CircleDot,
} from 'lucide-react';
import { LiquidGlassPlayButton } from './LiquidGlassPlayButton';
import { audioEngine } from '../services/audioEngine';
import { usePlayer } from '../context/PlayerContext';
import { getTrackColor } from '../utils/helpers';
import { AnimatedHeart, AnimatedSkip } from './icons';

type VisualizerMode = 'spectrum' | 'radial' | 'waves';
type Rgb = [number, number, number];

const MODES: { id: VisualizerMode; label: string; icon: typeof Waves }[] = [
  { id: 'radial', label: 'Particle Orb', icon: CircleDot },
  { id: 'spectrum', label: 'Spectrum', icon: BarChart2 },
  { id: 'waves', label: 'Liquid Waves', icon: Waves },
];

const BINS = 256;
const ORB_POINTS = 1050;
const SPRITES = 32;
const SPEC_BARS = 48; // per side (mirrored from center)
const WAVE_POINTS = 96;

const clamp = (v: number, a = 0, b = 1) => Math.max(a, Math.min(b, v));
const lerp = (a: number, b: number, t: number) => a + (b - a) * t;

const parseHexColor = (raw: string): Rgb | null => {
  const hex = raw.trim().replace('#', '');
  if (/^[0-9a-f]{6}$/i.test(hex)) {
    return [
      parseInt(hex.slice(0, 2), 16),
      parseInt(hex.slice(2, 4), 16),
      parseInt(hex.slice(4, 6), 16),
    ];
  }
  const rgbMatch = raw.match(/rgba?\((\d+),\s*(\d+),\s*(\d+)/i);
  if (rgbMatch) {
    return [Number(rgbMatch[1]), Number(rgbMatch[2]), Number(rgbMatch[3])];
  }
  return null;
};

const mixRgb = (a: Rgb, b: Rgb, t: number): Rgb => [
  Math.round(lerp(a[0], b[0], t)),
  Math.round(lerp(a[1], b[1], t)),
  Math.round(lerp(a[2], b[2], t)),
];

const buildThemeRamp = (core: Rgb): ((t: number) => Rgb) => {
  const deep = mixRgb(core, [12, 24, 36], 0.35);
  const bright = mixRgb(core, [220, 250, 255], 0.45);
  return (t: number): Rgb => {
    const p = clamp(t) * 2;
    if (p <= 1) return mixRgb(deep, core, p);
    return mixRgb(core, bright, p - 1);
  };
};

// Pre-rendered glow sprite: far cheaper than shadowBlur on every dot
const makeSprite = ([r, g, b]: Rgb) => {
  const c = document.createElement('canvas');
  c.width = c.height = 48;
  const x = c.getContext('2d')!;
  const grad = x.createRadialGradient(24, 24, 0, 24, 24, 24);
  grad.addColorStop(0, 'rgba(255,255,255,1)');
  grad.addColorStop(0.14, `rgba(${r},${g},${b},0.94)`);
  grad.addColorStop(0.46, `rgba(${r},${g},${b},0.22)`);
  grad.addColorStop(1, `rgba(${r},${g},${b},0)`);
  x.fillStyle = grad;
  x.fillRect(0, 0, 48, 48);
  return c;
};

export const VisualizerView: React.FC = () => {
  const { currentTrack, isPlaying, togglePlay, nextTrack, prevTrack, likedTrackIds, toggleLike, coverMap, liquidGlassSettings, accentColor } =
    usePlayer();

  const canvasRef = useRef<HTMLCanvasElement | null>(null);
  const [visMode, setVisMode] = useState<VisualizerMode>('radial');

  // Read isPlaying from a ref so play/pause doesn't restart the render loop
  const playingRef = useRef(isPlaying);
  playingRef.current = isPlaying;

  const isLiked = currentTrack ? likedTrackIds.has(currentTrack.id) : false;
  const trackColor = currentTrack
    ? getTrackColor(currentTrack.title, currentTrack.artist)
    : { bg: '#0D0B13', text: '#777381', glow: 'transparent' };

  // Evenly distributed sphere points (Fibonacci lattice + angular coordinates for standing-wave physics)
  const orb = useMemo(() => {
    const xs = new Float32Array(ORB_POINTS);
    const ys = new Float32Array(ORB_POINTS);
    const zs = new Float32Array(ORB_POINTS);
    const thetas = new Float32Array(ORB_POINTS);
    const phis = new Float32Array(ORB_POINTS);
    const bins = new Uint8Array(ORB_POINTS);
    const corona = new Uint8Array(ORB_POINTS);
    const golden = Math.PI * (3 - Math.sqrt(5));
    for (let i = 0; i < ORB_POINTS; i++) {
      const y = 1 - (2 * (i + 0.5)) / ORB_POINTS;
      const rad = Math.sqrt(1 - y * y);
      const th = i * golden;
      xs[i] = Math.cos(th) * rad;
      ys[i] = y;
      zs[i] = Math.sin(th) * rad;
      thetas[i] = th;
      phis[i] = Math.acos(clamp(y, -1, 1));
      const bandT = (i % 97) / 97;
      // Logarithmic assignment: rich low/mid core coverage + treble accents
      bins[i] = Math.min(180, Math.floor(Math.pow(bandT, 1.45) * 145 + Math.abs(y) * 28));
      corona[i] = i % 7 === 0 ? 1 : 0;
    }
    return { xs, ys, zs, thetas, phis, bins, corona };
  }, []);

  const sm = useRef(new Float32Array(BINS)); // fast-attack / musical-decay spectrum
  const sp = useRef(new Float32Array(BINS)); // spatial smoothed
  const waveSmooth = useRef([
    new Float32Array(WAVE_POINTS + 1),
    new Float32Array(WAVE_POINTS + 1),
    new Float32Array(WAVE_POINTS + 1),
  ]);
  const st = useRef({
    phase: 0,
    wavePhase: 0,
    rotY: 0,
    rotSpeed: 0.002,
    tiltX: 0.36,
    avgBass: 0,
    avgMid: 0,
    avgTreble: 0,
    agc: 0.42,
    kick: 0,
    kickTarget: 0,
    snare: 0,
    snareTarget: 0,
    spark: 0,
    coolKick: 0,
    coolSnare: 0,
    rings: [] as { r: number; a: number; tilt: number; hueT: number }[],
    bars: new Float32Array(SPEC_BARS),
    peaks: new Float32Array(SPEC_BARS),
    vel: new Float32Array(SPEC_BARS),
  });

  // Keyboard: 1 / 2 / 3 switch modes
  useEffect(() => {
    const onKey = (e: KeyboardEvent) => {
      if (e.target instanceof HTMLElement && /INPUT|TEXTAREA/.test(e.target.tagName)) return;
      const m = MODES[Number(e.key) - 1];
      if (m) setVisMode(m.id);
    };
    window.addEventListener('keydown', onKey);
    return () => window.removeEventListener('keydown', onKey);
  }, []);

  useEffect(() => {
    const canvas = canvasRef.current;
    const ctx = canvas?.getContext('2d');
    if (!canvas || !ctx) return;

    const data = new Uint8Array(BINS);

    const resolveAccent = (): Rgb => {
      const style = getComputedStyle(document.documentElement);
      return (
        parseHexColor(style.getPropertyValue('--song-accent')) ||
        parseHexColor(style.getPropertyValue('--accent')) ||
        [25, 230, 160]
      );
    };

    let activeAccent = resolveAccent();
    let themeRamp = buildThemeRamp(activeAccent);
    let sprites = Array.from({ length: SPRITES }, (_, i) => makeSprite(themeRamp(i / (SPRITES - 1))));
    let frameCount = 0;

    let w = 0;
    let h = 0;
    let dpr = 1;
    const resize = () => {
      dpr = Math.min(window.devicePixelRatio || 1, 2);
      w = canvas.clientWidth;
      h = canvas.clientHeight;
      canvas.width = Math.round(w * dpr);
      canvas.height = Math.round(h * dpr);
    };
    resize();
    const ro = new ResizeObserver(resize);
    ro.observe(canvas);

    let raf = 0;

    const render = () => {
      raf = requestAnimationFrame(render);
      frameCount++;

      // Refresh sprite palette occasionally when song/accent theme changes
      if (frameCount % 45 === 0) {
        const nextAccent = resolveAccent();
        if (
          Math.abs(nextAccent[0] - activeAccent[0]) +
            Math.abs(nextAccent[1] - activeAccent[1]) +
            Math.abs(nextAccent[2] - activeAccent[2]) >
          8
        ) {
          activeAccent = nextAccent;
          themeRamp = buildThemeRamp(activeAccent);
          sprites = Array.from({ length: SPRITES }, (_, i) => makeSprite(themeRamp(i / (SPRITES - 1))));
        }
      }

      const playing = playingRef.current;
      const s = st.current;
      const smooth = sm.current;
      const spat = sp.current;

      audioEngine.getFrequencyData(data);

      // --- Smoothing: fluid attack + musical release (no sudden 1-frame snaps) ---
      let frameMax = 0;
      for (let i = 0; i < BINS; i++) {
        const raw = playing ? data[i] / 255 : 0;
        if (raw > frameMax) frameMax = raw;
        const rate = raw > smooth[i] ? 0.38 : playing ? 0.12 : 0.06;
        smooth[i] += (raw - smooth[i]) * rate;
      }

      // Rolling auto-gain with calm adaptation
      const targetAgc = playing ? Math.max(0.32, frameMax) : 0.45;
      s.agc += (targetAgc - s.agc) * (targetAgc > s.agc ? 0.14 : 0.02);
      const gainScale = playing ? clamp(0.86 / s.agc, 0.9, 2.0) : 1;

      for (let i = 0; i < BINS; i++) {
        const p = smooth[i > 0 ? i - 1 : i];
        const n = smooth[i < BINS - 1 ? i + 1 : i];
        spat[i] = clamp((0.22 * p + 0.56 * smooth[i] + 0.22 * n) * gainScale);
      }

      const band = (a: number, b: number) => {
        let t = 0;
        for (let i = a; i < b; i++) t += spat[i];
        return t / (b - a);
      };

      const subBass = clamp(band(0, 6) * 1.1);
      const bass = clamp(band(0, 16) * 1.1);
      const mid = clamp(band(16, 68) * 1.3);
      const treble = clamp(band(68, 175) * 1.55);
      const overallEnergy = bass * 0.45 + mid * 0.35 + treble * 0.2;

      // Audio-locked phase progression: gently glides with musical energy without jerky leaps
      s.phase += playing ? 0.006 + overallEnergy * 0.024 + s.kick * 0.012 : 0.0025;
      s.wavePhase += playing ? 0.008 + bass * 0.028 + mid * 0.02 + s.snare * 0.01 : 0.003;

      // --- Multi-band Spectral Flux / Transient Onset Detection with smooth attack/decay ---
      const bassFlux = Math.max(0, subBass - s.avgBass);
      const midFlux = Math.max(0, mid - s.avgMid);
      const trebleFlux = Math.max(0, treble - s.avgTreble);

      if (playing && s.coolKick <= 0 && (bassFlux > 0.085 || subBass > s.avgBass * 1.22 + 0.06)) {
        s.kickTarget = clamp(0.5 + bassFlux * 2.6);
        s.coolKick = 10;
        s.rings.push({ r: 0, a: 0.58, tilt: -0.14, hueT: 0.25 });
      }
      if (playing && s.coolSnare <= 0 && (midFlux > 0.075 || trebleFlux > 0.095)) {
        s.snareTarget = clamp(0.42 + Math.max(midFlux, trebleFlux) * 2.4);
        s.coolSnare = 8;
        if (midFlux > 0.11) {
          s.rings.push({ r: 0, a: 0.36, tilt: 0.24, hueT: 0.85 });
        }
      }

      s.kick += (s.kickTarget - s.kick) * 0.32;
      s.kickTarget *= 0.84;
      s.snare += (s.snareTarget - s.snare) * 0.32;
      s.snareTarget *= 0.82;
      s.spark += (clamp(trebleFlux * 3.0 + treble * 0.35) - s.spark) * 0.22;

      s.avgBass += (subBass - s.avgBass) * 0.09;
      s.avgMid += (mid - s.avgMid) * 0.1;
      s.avgTreble += (treble - s.avgTreble) * 0.12;
      s.coolKick--;
      s.coolSnare--;

      // --- Frame: clear canvas completely so background is 100% transparent ---
      ctx.setTransform(dpr, 0, 0, dpr, 0, 0);
      ctx.clearRect(0, 0, w, h);

      if (visMode === 'radial') {
        const cx = w / 2;
        const cy = h / 2;
        const base = Math.min(w, h) * 0.255;

        ctx.globalCompositeOperation = 'lighter';

        // Inner breathing plasma nucleus scaled smoothly by bass & kick impulse
        const coreR = base * (0.48 + bass * 0.28 + s.kick * 0.18);
        const coreGrad = ctx.createRadialGradient(cx, cy, 0, cx, cy, coreR);
        const coreCol = themeRamp(0.35 + mid * 0.4);
        const outerCol = themeRamp(0.9);
        coreGrad.addColorStop(0, `rgba(${coreCol[0]},${coreCol[1]},${coreCol[2]},${playing ? 0.13 + s.kick * 0.18 : 0.04})`);
        coreGrad.addColorStop(0.55, `rgba(${outerCol[0]},${outerCol[1]},${outerCol[2]},${playing ? 0.06 + bass * 0.09 : 0.015})`);
        coreGrad.addColorStop(1, 'rgba(0,0,0,0)');
        ctx.fillStyle = coreGrad;
        ctx.beginPath();
        ctx.arc(cx, cy, coreR, 0, Math.PI * 2);
        ctx.fill();

        // Smooth shockwave rings launched by kick & snare transients
        for (let k = s.rings.length - 1; k >= 0; k--) {
          const ring = s.rings[k];
          ring.r += base * 0.036;
          ring.a *= 0.93;
          if (ring.a < 0.02) {
            s.rings.splice(k, 1);
            continue;
          }
          const rc = themeRamp(ring.hueT);
          ctx.globalAlpha = ring.a;
          ctx.strokeStyle = `rgb(${rc[0]},${rc[1]},${rc[2]})`;
          ctx.lineWidth = 1.3 + ring.a * 1.2;
          ctx.beginPath();
          ctx.ellipse(cx, cy, base * 0.9 + ring.r, (base * 0.9 + ring.r) * 0.36, ring.tilt, 0, Math.PI * 2);
          ctx.stroke();
        }

        // Smoothly damped rotational velocity & gentle camera tilt (no rapid position jumps)
        const targetRotSpeed = playing ? 0.002 + mid * 0.015 + bass * 0.008 + s.kick * 0.008 : 0.0014;
        s.rotSpeed += (targetRotSpeed - s.rotSpeed) * 0.08;
        s.rotY += s.rotSpeed;

        const targetTilt = 0.34 + Math.sin(s.phase * 0.35) * (0.08 + mid * 0.12);
        s.tiltX += (targetTilt - s.tiltX) * 0.08;

        const cY = Math.cos(s.rotY);
        const sY = Math.sin(s.rotY);
        const cX = Math.cos(s.tiltX);
        const sX = Math.sin(s.tiltX);
        const fov = base * 4.8;
        const { xs, ys, zs, thetas, phis, bins, corona } = orb;

        for (let i = 0; i < ORB_POINTS; i++) {
          const binVal = playing ? spat[bins[i]] : 0;
          const e = Math.pow(binVal, 1.2);

          // Smooth 3D spherical standing-wave sculpting driven by bass, mid, and smooth impulses
          const theta = thetas[i];
          const phi = phis[i];
          const harmonic =
            Math.sin(phi * 3 + s.phase * 1.2) * Math.cos(theta * 2 - s.phase * 0.7) * (bass * 0.24 + s.kick * 0.18) +
            Math.sin(phi * 5 - s.phase * 1.6 + theta * 2) * (mid * 0.16 + s.snare * 0.12);

          const coronaPush = corona[i] && playing ? s.spark * 0.16 + e * 0.16 : 0;

          const r =
            base *
            (0.65 +
              e * 0.56 +
              bass * 0.18 +
              s.kick * 0.14 +
              harmonic +
              coronaPush +
              (playing ? 0 : Math.sin(s.phase * 1.4 + phi * 2) * 0.025));

          const x0 = xs[i] * r;
          const y0 = ys[i] * r;
          const z0 = zs[i] * r;

          const x1 = x0 * cY + z0 * sY;
          const z1 = -x0 * sY + z0 * cY;
          const y2 = y0 * cX - z1 * sX;
          const z2 = y0 * sX + z1 * cX;

          const sc = fov / (fov + z2);
          const sx = cx + x1 * sc;
          const sy = cy + y2 * sc;

          const depth = clamp(0.52 - z2 / (base * 2.2));
          const colorT = clamp(0.18 + e * 0.62 + (corona[i] ? s.spark * 0.28 : 0) + (x1 / (base * 2.6)) * 0.24);
          const size = (6.5 + e * 16 + s.kick * 2.8 + (corona[i] ? s.spark * 4.5 : 0)) * sc * (0.55 + depth * 0.8);

          ctx.globalAlpha = clamp(0.2 + depth * 0.56 + e * 0.34 + (corona[i] ? s.spark * 0.2 : 0));
          ctx.drawImage(sprites[Math.floor(colorT * (SPRITES - 1))], sx - size / 2, sy - size / 2, size, size);
        }
      } else if (visMode === 'spectrum') {
        const cx = w / 2;
        const baseline = h * 0.76;
        const maxH = h * 0.6;
        const gap = Math.max(2, w / 460);
        const bw = Math.max(2, (w * 0.9) / 2 / SPEC_BARS - gap);

        ctx.globalCompositeOperation = 'lighter';

        // Reactive baseline energy glow line
        const baseGlowA = playing ? 0.14 + bass * 0.26 + s.kick * 0.18 : 0.06;
        const baseCol = themeRamp(0.35 + mid * 0.35);
        ctx.globalAlpha = baseGlowA;
        ctx.fillStyle = `rgb(${baseCol[0]},${baseCol[1]},${baseCol[2]})`;
        ctx.fillRect(cx - w * 0.45, baseline + 0.5, w * 0.9, 1.5);

        for (let i = 0; i < SPEC_BARS; i++) {
          const t = i / (SPEC_BARS - 1);
          const fi = Math.pow(t, 1.85) * (BINS - 70) + t * 2.5;
          const i0 = Math.floor(fi);
          const fr = fi - i0;
          const raw = playing ? spat[i0] * (1 - fr) + spat[Math.min(BINS - 1, i0 + 1)] * fr : 0;

          const tiltGain = 0.92 + Math.pow(t, 0.75) * 1.45;
          const gated = Math.max(0, raw * tiltGain - 0.03);
          const targetE = clamp(Math.pow(clamp(gated), 0.92) + s.kick * (1 - t) * 0.08 + s.snare * t * 0.06);
          const prevBar = s.bars[i];
          const barRate = targetE > prevBar ? 0.45 : playing ? 0.18 : 0.08;
          s.bars[i] = prevBar + (targetE - prevBar) * barRate;

          const e = s.bars[i];
          const bh = playing ? Math.max(3, e * maxH) : Math.max(2.5, e * maxH);

          // Snappy peak caps with smooth gravity fall
          if (bh > s.peaks[i]) {
            s.peaks[i] = bh;
            s.vel[i] = 0;
          } else {
            s.vel[i] += 0.65;
            s.peaks[i] = Math.max(2.5, s.peaks[i] - s.vel[i]);
          }

          const cBar = themeRamp(clamp(t * 0.75 + e * 0.45));
          const cBright = mixRgb(cBar, [255, 255, 255], clamp(e * 0.46));
          const off = gap / 2 + i * (bw + gap);

          for (const x of [cx + off, cx - off - bw]) {
            const topY = baseline - bh;
            ctx.globalAlpha = playing ? clamp(0.55 + e * 0.45) : 0.25;
            ctx.fillStyle = `rgb(${cBar[0]},${cBar[1]},${cBar[2]})`;
            ctx.beginPath();
            ctx.roundRect(x, topY, bw, bh, [3, 3, 0, 0]);
            ctx.fill();

            if (playing && bh > 8) {
              ctx.globalAlpha = clamp(0.35 + e * 0.55);
              ctx.fillStyle = `rgb(${cBright[0]},${cBright[1]},${cBright[2]})`;
              ctx.fillRect(x, topY, bw, Math.min(bh, 4));
            }

            ctx.globalAlpha = playing ? 0.09 + e * 0.09 : 0.03;
            ctx.fillStyle = `rgb(${cBar[0]},${cBar[1]},${cBar[2]})`;
            ctx.fillRect(x, baseline + 3, bw, bh * 0.28);

            if (playing && s.peaks[i] > 6) {
              ctx.globalAlpha = 0.92;
              ctx.fillStyle = '#E8C77A';
              ctx.fillRect(x, baseline - s.peaks[i] - 4, bw, 2);
            }
          }
        }
      } else {
        // Liquid Waves: smooth multi-band sculpted fluid ribbons (no waveform aliasing or rapid zigzags)
        const centerY = h * 0.54;
        const pts = WAVE_POINTS;

        ctx.globalCompositeOperation = 'lighter';

        const cBass = themeRamp(0.15);
        const cMid = themeRamp(0.55);
        const cHigh = mixRgb(themeRamp(0.95), [232, 199, 122], clamp(0.25 + s.snare * 0.4));

        const layers = [
          {
            idx: 0,
            col: cBass,
            lw: 2.8 + bass * 1.2,
            bandStart: 0,
            bandSpan: 22,
            bandAmp: bass * 0.65 + s.kick * 0.35,
            scale: 1.05,
            phaseMul: 0.78,
            cycles: 2.4,
          },
          {
            idx: 1,
            col: cMid,
            lw: 2.1 + mid * 1.0,
            bandStart: 14,
            bandSpan: 56,
            bandAmp: mid * 0.7 + s.snare * 0.3,
            scale: 0.9,
            phaseMul: -1.15,
            cycles: 3.4,
          },
          {
            idx: 2,
            col: cHigh,
            lw: 1.6 + treble * 0.85,
            bandStart: 48,
            bandSpan: 112,
            bandAmp: treble * 0.75 + s.spark * 0.25,
            scale: 0.74,
            phaseMul: 1.45,
            cycles: 4.5,
          },
        ];

        for (const L of layers) {
          const prevWave = waveSmooth.current[L.idx];
          const xy: number[] = [];

          for (let i = 0; i <= pts; i++) {
            const p = i / pts;
            const envelopeWindow = Math.sin(p * Math.PI);

            // Smooth bilinearly interpolated frequency energy across the wave span
            const fBin = L.bandStart + p * L.bandSpan;
            const b0 = Math.min(BINS - 1, Math.floor(fBin));
            const b1 = Math.min(BINS - 1, b0 + 1);
            const bf = fBin - b0;
            const localEnergy = playing ? spat[b0] * (1 - bf) + spat[b1] * bf : 0.04;

            // Smooth traveling wave sculpted organically by local frequency energy
            const primaryWave = Math.sin(p * Math.PI * L.cycles + s.wavePhase * L.phaseMul);
            const secondaryWave = Math.cos(p * Math.PI * (L.cycles * 1.6) - s.wavePhase * L.phaseMul * 0.65);
            const crestShape = primaryWave * 0.68 + secondaryWave * 0.32;

            const amp =
              (playing ? 0.14 + localEnergy * 0.95 + L.bandAmp * 0.55 : 0.06) *
              h *
              0.24 *
              L.scale *
              (0.15 + envelopeWindow * 0.85);

            const targetDisp = crestShape * amp;

            // High-viscosity fluid smoothing per point so crests never snap
            prevWave[i] += (targetDisp - prevWave[i]) * (playing ? 0.18 : 0.06);
            xy.push(p * w, centerY + prevWave[i]);
          }

          const trace = () => {
            ctx.beginPath();
            ctx.moveTo(xy[0], xy[1]);
            for (let i = 2; i < xy.length - 2; i += 2) {
              ctx.quadraticCurveTo(xy[i], xy[i + 1], (xy[i] + xy[i + 2]) / 2, (xy[i + 1] + xy[i + 3]) / 2);
            }
            ctx.lineTo(xy[xy.length - 2], xy[xy.length - 1]);
          };

          const layerEnergy = L.idx === 0 ? bass : L.idx === 1 ? mid : treble;
          const rgb = `${L.col[0]},${L.col[1]},${L.col[2]}`;

          trace();
          ctx.lineTo(w, h);
          ctx.lineTo(0, h);
          ctx.closePath();
          const fill = ctx.createLinearGradient(0, centerY - h * 0.22, 0, h);
          fill.addColorStop(0, `rgba(${rgb},${playing ? 0.14 + layerEnergy * 0.18 : 0.04})`);
          fill.addColorStop(1, `rgba(${rgb},0)`);
          ctx.globalAlpha = 1;
          ctx.fillStyle = fill;
          ctx.fill();

          // Soft halo pass + crisp core crest pass
          trace();
          ctx.strokeStyle = `rgba(${rgb},${playing ? 0.12 + layerEnergy * 0.2 : 0.05})`;
          ctx.lineWidth = L.lw * 4.2;
          ctx.stroke();

          trace();
          ctx.strokeStyle = `rgba(${rgb},${playing ? 0.72 + layerEnergy * 0.28 : 0.28})`;
          ctx.lineWidth = L.lw;
          ctx.stroke();
        }
      }

      ctx.globalAlpha = 1;
      ctx.globalCompositeOperation = 'source-over';
    };

    render();
    return () => {
      cancelAnimationFrame(raf);
      ro.disconnect();
    };
  }, [visMode, orb, accentColor]);

  return (
    <div className="flex-1 flex flex-col h-full w-full overflow-hidden select-none relative bg-transparent">
      {/* Subtle dynamic ambient glow tinted by album art */}
      <div className="absolute inset-0 pointer-events-none overflow-hidden">
        <div
          className={`absolute -top-1/4 left-1/2 -translate-x-1/2 w-[720px] h-[720px] rounded-full blur-[140px] transition-all duration-1000 ${
            isPlaying ? 'opacity-20 scale-105' : 'opacity-5 scale-95'
          }`}
          style={{ background: trackColor.glow || '#19E6A0' }}
        />
        <div
          className={`absolute -bottom-1/4 right-1/4 w-[600px] h-[600px] rounded-full blur-[150px] transition-opacity duration-1000 ${
            isPlaying ? 'opacity-15' : 'opacity-0'
          }`}
          style={{ background: '#7F5AF0' }}
        />
      </div>

      <canvas ref={canvasRef} className="absolute inset-0 w-full h-full block" />

      {/* Top Bar with gentle transparent gradient and track details */}
      <div className="relative z-10 w-full px-8 pt-6 pb-3 flex items-center justify-between shrink-0 bg-gradient-to-b from-black/20 via-transparent to-transparent">
        {currentTrack ? (
          <div className="flex items-center gap-4">
            <div className="relative w-14 h-14 rounded-xl overflow-hidden border border-white/[0.08] shadow-2xl bg-[#14131B] shrink-0">
              {currentTrack.cover_art ? (
                <img src={currentTrack.cover_art} alt={currentTrack.title} className="w-full h-full object-cover" />
              ) : (
                <div
                  className="w-full h-full flex items-center justify-center"
                  style={{ background: trackColor.bg, color: trackColor.text }}
                >
                  <Disc3
                    className={`w-7 h-7 ${isPlaying ? 'animate-spin' : ''}`}
                    style={{ animationDuration: '6s' }}
                  />
                </div>
              )}
            </div>

            <div className="flex flex-col min-w-0">
              <h3 className="text-base font-bold text-[#F4F2F7] tracking-tight truncate max-w-md">
                {currentTrack.title}
              </h3>
              <p className="text-xs text-[#9A96A5] truncate max-w-md mt-0.5">
                {currentTrack.artist} {currentTrack.album ? `— ${currentTrack.album}` : ''}
              </p>
            </div>

            <button
              onClick={() => toggleLike(currentTrack.id)}
              className={`lg-orb-subtle w-8 h-8 aspect-square flex items-center justify-center cursor-pointer ml-1 shrink-0 ${isLiked ? 'lg-orb-active text-[#E8C77A]' : 'text-[#94A3B8] hover:text-[#E8C77A]'}`}
              title={isLiked ? 'Remove from Liked' : 'Save to Liked'}
            >
              <AnimatedHeart isLiked={isLiked} className="w-4 h-4" />
            </button>
          </div>
        ) : (
          <div className="flex items-center gap-3 text-xs text-[#65616F]">
            <Disc3 className="w-5 h-5 text-[#4B4854]" />
            <span>Play a track to visualize</span>
          </div>
        )}

        {currentTrack && (
          <div className="flex items-center gap-2.5">
            <button
              onClick={prevTrack}
              className="lg-orb-subtle w-9 h-9 aspect-square flex items-center justify-center text-[#CBD5E1] hover:text-[#F4F2F7] cursor-pointer shrink-0"
              title="Previous Track"
            >
              <AnimatedSkip direction="prev" className="w-4 h-4" />
            </button>
            <LiquidGlassPlayButton
              size={40}
              isPlaying={isPlaying}
              coverUrl={currentTrack ? coverMap[currentTrack.id] || currentTrack.cover_art : null}
              trackKey={currentTrack?.id}
              settings={liquidGlassSettings}
              onTogglePlay={togglePlay}
            />
            <button
              onClick={nextTrack}
              className="lg-orb-subtle w-9 h-9 aspect-square flex items-center justify-center text-[#CBD5E1] hover:text-[#F4F2F7] cursor-pointer shrink-0"
              title="Next Track"
            >
              <AnimatedSkip direction="next" className="w-4 h-4" />
            </button>
          </div>
        )}
      </div>

      <div className="flex-1 min-h-0 pointer-events-none" />

      {/* Bottom Mode Switcher Bar */}
      <div className="relative z-10 w-full pb-7 flex items-center justify-center shrink-0">
        <div className="lg-segmented flex items-center p-1.5 text-xs gap-1">
          {MODES.map(({ id, label, icon: Icon }, idx) => {
            const active = visMode === id;
            return (
              <button
                key={id}
                onClick={() => setVisMode(id)}
                aria-pressed={active}
                title={`${label} (${idx + 1})`}
                className={`px-4 py-2 rounded-xl flex items-center gap-2 transition-all duration-200 cursor-pointer ${
                  active
                    ? 'lg-pill-active text-[var(--accent)] font-semibold'
                    : 'text-[#8E8A99] hover:text-[#F4F2F7] hover:bg-white/[0.05]'
                }`}
              >
                <Icon className="w-4 h-4" />
                <span>{label}</span>
              </button>
            );
          })}
        </div>
      </div>
    </div>
  );
};
