import React, { useCallback, useEffect, useMemo, useRef, useState } from 'react';
import { AnimatePresence, motion } from 'framer-motion';
import {
  Play,
  Pause,
  Minimize2,
  Disc3,
  Mic2,
  ListOrdered,
  Heart,
  RotateCcw,
} from 'lucide-react';
import { usePlayer } from '../context/PlayerContext';
import { usePlaybackProgress } from '../services/progressStore';
import { audioEngine } from '../services/audioEngine';
import { useBassLevel } from '../hooks/useBassLevel';
import { useSyncedLyricsClock } from '../hooks/useSyncedLyricsClock';
import { computeKaraokeWords, formatTime, getTrackColor } from '../utils/helpers';
import { Track } from '../types';
import {
  AnimatedHeart,
  AnimatedRepeat,
  AnimatedShuffle,
  AnimatedSkip,
} from './icons';

interface TheaterViewProps {
  isOpen: boolean;
  onClose: () => void;
}

function resolveThemeColors(): { accent: string; songAccent: string } {
  const styles = getComputedStyle(document.documentElement);
  const accent = styles.getPropertyValue('--accent').trim() || '#10b981';
  const songAccent = styles.getPropertyValue('--song-accent').trim() || accent;
  return { accent, songAccent };
}

interface WaveProgressSliderProps {
  currentTime: number;
  duration: number;
  isPlaying: boolean;
  isOpen: boolean;
  trackId?: string;
  onSeek: (time: number) => void;
}

/**
 * Interactive timeline scrubber where the played portion renders as a
 * single continuous moving wave reacting in real time to audio playback,
 * joining cleanly into the playhead and unplayed track line.
 */
const WaveProgressSlider: React.FC<WaveProgressSliderProps> = ({
  currentTime,
  duration,
  isPlaying,
  isOpen,
  trackId,
  onSeek,
}) => {
  const containerRef = useRef<HTMLDivElement | null>(null);
  const canvasRef = useRef<HTMLCanvasElement | null>(null);

  const [hoverRatio, setHoverRatio] = useState<number | null>(null);
  const [dragRatio, setDragRatio] = useState<number | null>(null);

  // Refs read by the 60fps canvas animation loop without re-binding RAF on progress ticks
  const ratioRef = useRef(0);
  const hoverRatioRef = useRef<number | null>(null);
  const draggingRef = useRef(false);
  const isPlayingRef = useRef(isPlaying);
  const phaseRef = useRef(0);
  const smoothEnergyRef = useRef(0);
  const bandNodesRef = useRef<Float32Array>(new Float32Array(26));
  const activeMixRef = useRef(isPlaying ? 1 : 0);
  const colorsRef = useRef({ accent: '#10b981', songAccent: '#10b981' });
  const scheduleDrawRef = useRef<() => void>(() => {});

  const baseRatio = duration > 0 ? Math.min(1, Math.max(0, currentTime / duration)) : 0;
  const activeRatio = dragRatio ?? baseRatio;
  const displayTime = dragRatio !== null && duration > 0 ? dragRatio * duration : currentTime;

  ratioRef.current = activeRatio;
  hoverRatioRef.current = hoverRatio;
  draggingRef.current = dragRatio !== null;
  isPlayingRef.current = isPlaying;

  useEffect(() => {
    scheduleDrawRef.current();
  }, [activeRatio, hoverRatio]);

  useEffect(() => {
    colorsRef.current = resolveThemeColors();
  }, [trackId, isOpen]);

  const computeRatio = useCallback((clientX: number): number => {
    const el = containerRef.current;
    if (!el) return 0;
    const rect = el.getBoundingClientRect();
    const padX = 7;
    const usable = rect.width - padX * 2;
    if (usable <= 0) return 0;
    return Math.max(0, Math.min(1, (clientX - rect.left - padX) / usable));
  }, []);

  useEffect(() => {
    if (dragRatio === null) return;

    const handleMove = (e: PointerEvent) => {
      setDragRatio(computeRatio(e.clientX));
    };
    const handleUp = (e: PointerEvent) => {
      const finalRatio = computeRatio(e.clientX);
      if (duration > 0) {
        onSeek(finalRatio * duration);
      }
      setDragRatio(null);
    };

    window.addEventListener('pointermove', handleMove);
    window.addEventListener('pointerup', handleUp, { once: true });
    return () => {
      window.removeEventListener('pointermove', handleMove);
      window.removeEventListener('pointerup', handleUp);
    };
  }, [dragRatio !== null, computeRatio, duration, onSeek]);

  useEffect(() => {
    if (!isOpen) return;
    const canvas = canvasRef.current;
    if (!canvas) return;
    const ctx = canvas.getContext('2d');
    if (!ctx) return;

    const prefersReducedMotion =
      typeof window !== 'undefined' &&
      window.matchMedia('(prefers-reduced-motion: reduce)').matches;

    const freqData = new Uint8Array(256);
    const bandNodes = bandNodesRef.current;
    const nodeCount = bandNodes.length;
    let rafId = 0;

    const buildSmoothPoints = (
      padX: number,
      playedSpan: number,
      trackWidth: number,
      baseY: number,
      maxPeak: number,
      activeMix: number,
      overallEnergy: number,
      phase: number,
      secondary: boolean,
    ) => {
      const pts: Array<{ x: number; y: number }> = [];
      const pointCount = Math.max(6, Math.min(nodeCount, Math.round(playedSpan / 6)));
      const taperPx = Math.min(20, playedSpan * 0.35);
      const spanScale = Math.min(1, playedSpan / 32);

      for (let i = 0; i < pointCount; i++) {
        const u = pointCount > 1 ? i / (pointCount - 1) : 0;
        const dx = u * playedSpan;
        const edgeTaper =
          taperPx > 0
            ? Math.min(1, dx / taperPx) * Math.min(1, (playedSpan - dx) / taperPx)
            : 0;
        const bandPos = Math.min(1, dx / Math.max(1, trackWidth));
        const bandIdx = Math.min(
          nodeCount - 1,
          Math.floor((secondary ? 1 - bandPos : bandPos) * (nodeCount - 1)),
        );
        const bandVal = bandNodes[bandIdx];
        const swell = secondary
          ? Math.sin(dx * 0.036 + phase * 0.72) * 0.5 + 0.5
          : Math.sin(dx * 0.052 - phase) * 0.5 + 0.5;
        const rawH = secondary
          ? activeMix *
            spanScale *
            edgeTaper *
            (1.6 + bandVal * (maxPeak * 0.56) + swell * (1.6 + overallEnergy * 5.0))
          : activeMix *
            spanScale *
            edgeTaper *
            (2.2 + bandVal * (maxPeak * 0.85) + swell * (2.2 + overallEnergy * 7.2));
        const clampedH = Math.min(maxPeak, Math.max(0, rawH));
        pts.push({
          x: padX + dx,
          y: baseY - clampedH,
        });
      }
      return pts;
    };

    const traceWavePath = (
      pts: Array<{ x: number; y: number }>,
      padX: number,
      endX: number,
      baseY: number,
      closedToBase: boolean,
    ) => {
      ctx.beginPath();
      ctx.moveTo(padX, baseY);
      if (pts.length > 0) {
        ctx.lineTo(pts[0].x, pts[0].y);
        for (let i = 0; i < pts.length - 1; i++) {
          const midX = (pts[i].x + pts[i + 1].x) * 0.5;
          const midY = (pts[i].y + pts[i + 1].y) * 0.5;
          ctx.quadraticCurveTo(pts[i].x, pts[i].y, midX, midY);
        }
        const last = pts[pts.length - 1];
        ctx.lineTo(last.x, last.y);
      }
      ctx.lineTo(endX, baseY);
      if (closedToBase) {
        ctx.closePath();
      }
    };

    const render = () => {
      rafId = 0;
      const dpr = window.devicePixelRatio || 1;
      const width = canvas.clientWidth;
      const height = canvas.clientHeight;
      if (width <= 0 || height <= 0) {
        rafId = requestAnimationFrame(render);
        return;
      }

      const targetW = Math.round(width * dpr);
      const targetH = Math.round(height * dpr);
      if (canvas.width !== targetW || canvas.height !== targetH) {
        canvas.width = targetW;
        canvas.height = targetH;
      }

      const playing = isPlayingRef.current && !prefersReducedMotion;
      activeMixRef.current += ((playing ? 1 : 0) - activeMixRef.current) * 0.1;

      if (playing) {
        audioEngine.getFrequencyData(freqData);

        let sum = 0;
        for (let i = 0; i < nodeCount; i++) {
          const u = i / (nodeCount - 1);
          // Smooth mirrored/arched frequency mapping across bass, vocal mids, and shimmer
          const bin = Math.min(110, 1 + Math.floor(Math.pow(u, 1.25) * 85));
          const binNext = Math.min(110, bin + 2);
          const raw = ((freqData[bin] + freqData[binNext]) / 510);
          const shaped = Math.pow(raw, 0.9);
          const kLerp = shaped > bandNodes[i] ? 0.34 : 0.12;
          bandNodes[i] += (shaped - bandNodes[i]) * kLerp;
          sum += bandNodes[i];
        }
        const instantEnergy = Math.min(1, sum / nodeCount);
        const eLerp = instantEnergy > smoothEnergyRef.current ? 0.3 : 0.12;
        smoothEnergyRef.current += (instantEnergy - smoothEnergyRef.current) * eLerp;
        phaseRef.current += 0.065 + smoothEnergyRef.current * 0.11;
      } else {
        for (let i = 0; i < nodeCount; i++) {
          bandNodes[i] *= 0.86;
        }
        smoothEnergyRef.current *= 0.86;
      }

      const padX = 7;
      const trackWidth = Math.max(1, width - padX * 2);
      const endX = padX + trackWidth;
      const baseY = height - 8;
      const maxPeak = Math.max(12, baseY - 6);
      const splitX = padX + ratioRef.current * trackWidth;
      const { accent, songAccent } = colorsRef.current;
      const hoverR = hoverRatioRef.current;

      let strokeGrad: CanvasGradient | string = accent;
      try {
        const g = ctx.createLinearGradient(padX, 0, endX, 0);
        g.addColorStop(0, accent);
        g.addColorStop(1, songAccent);
        strokeGrad = g;
      } catch {
        strokeGrad = '#10b981';
      }

      ctx.save();
      ctx.scale(dpr, dpr);
      ctx.clearRect(0, 0, width, height);

      // Draw continuous smooth waves resting on top of the straight bar only up to the playhead dot
      const playedSpan = splitX - padX;
      if (activeMixRef.current > 0.015 && playedSpan > 4) {
        const backPts = buildSmoothPoints(
          padX,
          playedSpan,
          trackWidth,
          baseY,
          maxPeak,
          activeMixRef.current,
          smoothEnergyRef.current,
          phaseRef.current,
          true,
        );
        const frontPts = buildSmoothPoints(
          padX,
          playedSpan,
          trackWidth,
          baseY,
          maxPeak,
          activeMixRef.current,
          smoothEnergyRef.current,
          phaseRef.current,
          false,
        );

        ctx.save();
        // Secondary soft harmonic layer
        traceWavePath(backPts, padX, splitX, baseY, true);
        ctx.globalAlpha = 0.14;
        ctx.fillStyle = strokeGrad;
        ctx.fill();
        traceWavePath(backPts, padX, splitX, baseY, false);
        ctx.globalAlpha = 0.3;
        ctx.lineWidth = 1.1;
        ctx.strokeStyle = strokeGrad;
        ctx.stroke();

        // Primary glowing wave layer
        traceWavePath(frontPts, padX, splitX, baseY, true);
        ctx.globalAlpha = 0.28;
        ctx.fillStyle = strokeGrad;
        ctx.fill();
        traceWavePath(frontPts, padX, splitX, baseY, false);
        ctx.globalAlpha = 0.95;
        ctx.lineWidth = 1.75;
        ctx.lineJoin = 'round';
        ctx.lineCap = 'round';
        ctx.shadowColor = songAccent;
        ctx.shadowBlur = playing ? 8 : 0;
        ctx.strokeStyle = strokeGrad;
        ctx.stroke();
        ctx.shadowBlur = 0;

        ctx.restore();
      }

      // Straight baseline scrubber bar (baseY)
      ctx.beginPath();
      ctx.moveTo(splitX, baseY);
      ctx.lineTo(endX, baseY);
      ctx.lineWidth = 2.5;
      ctx.lineCap = 'round';
      ctx.strokeStyle = 'rgba(255, 255, 255, 0.2)';
      ctx.stroke();

      if (hoverR !== null && hoverR > ratioRef.current) {
        ctx.beginPath();
        ctx.moveTo(splitX, baseY);
        ctx.lineTo(padX + hoverR * trackWidth, baseY);
        ctx.lineWidth = 3;
        ctx.lineCap = 'round';
        ctx.strokeStyle = 'rgba(255, 255, 255, 0.35)';
        ctx.stroke();
      }

      if (splitX > padX + 0.5) {
        ctx.beginPath();
        ctx.moveTo(padX, baseY);
        ctx.lineTo(splitX, baseY);
        ctx.lineWidth = 3;
        ctx.lineCap = 'round';
        ctx.strokeStyle = strokeGrad;
        ctx.stroke();
      }

      // Playhead thumb anchored on the straight bar
      const thumbRadius = draggingRef.current ? 6.5 : hoverR !== null ? 5.5 : 4.5;
      ctx.beginPath();
      ctx.arc(splitX, baseY, thumbRadius, 0, Math.PI * 2);
      ctx.fillStyle = '#F8FAFC';
      ctx.shadowColor = 'rgba(0, 0, 0, 0.65)';
      ctx.shadowBlur = 5;
      ctx.fill();
      ctx.restore();

      const stillSettling =
        activeMixRef.current > 0.015 || smoothEnergyRef.current > 0.01;
      if (playing || stillSettling) {
        rafId = requestAnimationFrame(render);
      }
    };

    const scheduleDraw = () => {
      if (!rafId) {
        rafId = requestAnimationFrame(render);
      }
    };
    scheduleDrawRef.current = scheduleDraw;
    scheduleDraw();

    return () => {
      scheduleDrawRef.current = () => {};
      if (rafId) cancelAnimationFrame(rafId);
    };
  }, [isOpen, isPlaying, trackId]);

  return (
    <div className="space-y-1">
      <div
        ref={containerRef}
        onPointerDown={(e) => {
          if (duration <= 0) return;
          setDragRatio(computeRatio(e.clientX));
        }}
        onPointerMove={(e) => {
          if (duration <= 0) return;
          setHoverRatio(computeRatio(e.clientX));
        }}
        onPointerLeave={() => setHoverRatio(null)}
        role="slider"
        aria-label="Seek timeline"
        aria-valuemin={0}
        aria-valuemax={Math.round(duration)}
        aria-valuenow={Math.round(displayTime)}
        tabIndex={0}
        onKeyDown={(e) => {
          if (duration <= 0) return;
          if (e.key === 'ArrowRight') {
            e.preventDefault();
            onSeek(Math.min(duration, currentTime + 5));
          } else if (e.key === 'ArrowLeft') {
            e.preventDefault();
            onSeek(Math.max(0, currentTime - 5));
          }
        }}
        className="relative h-12 flex items-center cursor-pointer touch-none select-none focus:outline-none"
      >
        {hoverRatio !== null && duration > 0 && (
          <div
            className="absolute -top-4 -translate-x-1/2 px-2 py-0.5 rounded-md bg-black/75 border border-white/[0.1] text-[10px] font-mono text-[#F8FAFC] tabular-nums pointer-events-none"
            style={{ left: `${hoverRatio * 100}%` }}
          >
            {formatTime(hoverRatio * duration)}
          </div>
        )}
        <canvas ref={canvasRef} className="w-full h-12 block" />
      </div>

      <div className="flex justify-between text-[11px] font-mono text-[#94A3B8] tabular-nums">
        <span>{formatTime(displayTime)}</span>
        <span>-{formatTime(Math.max(0, duration - displayTime))}</span>
      </div>
    </div>
  );
};

interface QueueTrackRowProps {
  track: Track;
  cover?: string | null;
  highlight?: boolean;
  indexLabel?: string;
  onSelect: () => void;
}

const QueueTrackRow: React.FC<QueueTrackRowProps> = ({
  track,
  cover,
  highlight = false,
  indexLabel,
  onSelect,
}) => {
  const fallback = getTrackColor(track.title, track.artist);
  return (
    <button
      type="button"
      onClick={onSelect}
      className={`group w-full flex items-center gap-3 px-2.5 py-2 rounded-xl text-left cursor-pointer transition-colors ${
        highlight
          ? 'bg-white/[0.05] hover:bg-white/[0.09]'
          : 'hover:bg-white/[0.05]'
      }`}
    >
      <div className="relative w-9 h-9 rounded-lg overflow-hidden shrink-0 bg-[#181820] ring-1 ring-white/[0.08]">
        {cover ? (
          <img src={cover} alt="" className="w-full h-full object-cover" loading="lazy" />
        ) : (
          <div
            className="w-full h-full flex items-center justify-center"
            style={{ background: fallback.bg, color: fallback.text }}
          >
            <Disc3 className="w-4 h-4 opacity-70" />
          </div>
        )}
        <div className="absolute inset-0 bg-black/55 opacity-0 group-hover:opacity-100 transition-opacity flex items-center justify-center">
          <Play className="w-3.5 h-3.5 text-white fill-current ml-0.5" />
        </div>
      </div>

      <div className="min-w-0 flex-1">
        <div className="flex items-center gap-2">
          {indexLabel && (
            <span className="text-[10px] font-mono text-[var(--accent)] shrink-0">
              {indexLabel}
            </span>
          )}
          <span
            className={`text-xs truncate ${
              highlight ? 'font-semibold text-[#F8FAFC]' : 'font-medium text-[#E2E8F0]'
            }`}
          >
            {track.title}
          </span>
        </div>
        <div className="text-[11px] text-[#94A3B8] truncate">{track.artist}</div>
      </div>

      <span className="text-[11px] font-mono text-[#64748B] tabular-nums shrink-0">
        {track.duration_str}
      </span>
    </button>
  );
};

export const TheaterView: React.FC<TheaterViewProps> = ({ isOpen, onClose }) => {
  const {
    currentTrack,
    isPlaying,
    togglePlay,
    nextTrack,
    prevTrack,
    seekTo,
    shuffle,
    toggleShuffle,
    repeatMode,
    cycleRepeat,
    likedTrackIds,
    toggleLike,
    currentLyrics,
    isLoadingLyrics,
    queue,
    contextTracks,
    playQueueTrack,
    playTrack,
    coverMap,
  } = usePlayer();
  const { currentTime, duration } = usePlaybackProgress();

  const [rightTab, setRightTab] = useState<'lyrics' | 'queue'>('lyrics');
  const [isDiscMode, setIsDiscMode] = useState(false);
  const [autoScrollPaused, setAutoScrollPaused] = useState(false);

  const stageRef = useRef<HTMLDivElement | null>(null);
  const activeLineRef = useRef<HTMLDivElement | null>(null);
  const scrollResumeTimerRef = useRef<number | null>(null);

  useBassLevel(stageRef, isOpen && isPlaying);

  const { liveTime, activeLineIndex } = useSyncedLyricsClock({
    lines: currentLyrics?.lines ?? [],
    isSynced: Boolean(currentLyrics?.isSynced),
    active: isOpen && rightTab === 'lyrics',
    isPlaying,
    fallbackTime: currentTime,
  });

  useEffect(() => {
    if (!isOpen) return;
    const onKey = (e: KeyboardEvent) => {
      if (e.key === 'Escape') {
        e.preventDefault();
        onClose();
      }
    };
    window.addEventListener('keydown', onKey);
    return () => window.removeEventListener('keydown', onKey);
  }, [isOpen, onClose]);

  useEffect(() => {
    setAutoScrollPaused(false);
    if (scrollResumeTimerRef.current) {
      window.clearTimeout(scrollResumeTimerRef.current);
      scrollResumeTimerRef.current = null;
    }
  }, [currentTrack?.id]);

  useEffect(() => {
    if (!isOpen || rightTab !== 'lyrics' || autoScrollPaused) return;
    activeLineRef.current?.scrollIntoView({ behavior: 'smooth', block: 'center' });
  }, [activeLineIndex, isOpen, rightTab, autoScrollPaused]);

  useEffect(() => {
    return () => {
      if (scrollResumeTimerRef.current) {
        window.clearTimeout(scrollResumeTimerRef.current);
      }
    };
  }, []);

  const handleUserLyricsScroll = useCallback(() => {
    setAutoScrollPaused(true);
    if (scrollResumeTimerRef.current) {
      window.clearTimeout(scrollResumeTimerRef.current);
    }
    scrollResumeTimerRef.current = window.setTimeout(() => {
      setAutoScrollPaused(false);
    }, 5000);
  }, []);

  const resumeLyricsSync = useCallback(() => {
    setAutoScrollPaused(false);
    if (scrollResumeTimerRef.current) {
      window.clearTimeout(scrollResumeTimerRef.current);
      scrollResumeTimerRef.current = null;
    }
    activeLineRef.current?.scrollIntoView({ behavior: 'smooth', block: 'center' });
  }, []);

  const upcomingContext = useMemo(() => {
    if (!currentTrack || contextTracks.length === 0) return [];
    const idx = contextTracks.findIndex((t) => t.id === currentTrack.id);
    return idx !== -1 ? contextTracks.slice(idx + 1, idx + 25) : contextTracks.slice(0, 24);
  }, [currentTrack, contextTracks]);

  const linesWithWords = useMemo(() => {
    if (!currentLyrics?.lines) return [];
    return currentLyrics.lines.map((line, i) => {
      const nextTime =
        i + 1 < currentLyrics.lines.length ? currentLyrics.lines[i + 1].time : line.time + 4;
      return {
        ...line,
        computedWords: currentLyrics.isSynced ? computeKaraokeWords(line, nextTime) : null,
      };
    });
  }, [currentLyrics]);

  const cover = currentTrack ? coverMap[currentTrack.id] || currentTrack.cover_art || null : null;
  const fallbackColor = currentTrack
    ? getTrackColor(currentTrack.title, currentTrack.artist)
    : { bg: '#141419', text: '#94A3B8', glow: 'transparent' };
  const isLiked = currentTrack ? likedTrackIds.has(currentTrack.id) : false;

  return (
    <AnimatePresence>
      {isOpen && (
        <motion.div
          ref={stageRef}
          initial={{ opacity: 0, scale: 0.985 }}
          animate={{ opacity: 1, scale: 1 }}
          exit={{ opacity: 0, scale: 0.985 }}
          transition={{ duration: 0.22, ease: [0.22, 1, 0.36, 1] }}
          className="fixed inset-x-0 top-[36px] bottom-0 z-40 bg-[#07070A] flex flex-col select-none overflow-hidden"
        >
          {/* Full-bleed blurred album art backdrop */}
          {cover && (
            <img
              src={cover}
              alt=""
              aria-hidden="true"
              className="absolute inset-0 w-full h-full object-cover scale-125 blur-[95px] saturate-150 opacity-30 pointer-events-none transition-all duration-1000"
            />
          )}

          {/* Atmospheric gradient wash driven by --song-accent */}
          <div
            className="absolute inset-0 pointer-events-none"
            style={{
              background:
                'radial-gradient(ellipse 70% 58% at 30% 42%, color-mix(in srgb, var(--song-accent, var(--accent)) 22%, transparent), transparent 68%), linear-gradient(180deg, rgba(7,7,10,0.52) 0%, rgba(7,7,10,0.82) 55%, rgba(7,7,10,0.96) 100%)',
            }}
          />

          {/* Minimal Floating Top Controls */}
          <div className="relative z-10 h-14 px-6 flex items-center justify-end gap-2 shrink-0">
            <div className="flex items-center gap-0.5 p-0.5 rounded-xl bg-white/[0.04] border border-white/[0.07]">
              <button
                type="button"
                onClick={() => setRightTab('lyrics')}
                className={`flex items-center gap-1.5 px-3 py-1 rounded-lg text-xs font-medium transition-colors cursor-pointer ${
                  rightTab === 'lyrics'
                    ? 'bg-white/[0.12] text-[#F8FAFC]'
                    : 'text-[#94A3B8] hover:text-[#F8FAFC]'
                }`}
              >
                <Mic2 className="w-3.5 h-3.5" />
                <span>Lyrics</span>
              </button>
              <button
                type="button"
                onClick={() => setRightTab('queue')}
                className={`flex items-center gap-1.5 px-3 py-1 rounded-lg text-xs font-medium transition-colors cursor-pointer ${
                  rightTab === 'queue'
                    ? 'bg-white/[0.12] text-[#F8FAFC]'
                    : 'text-[#94A3B8] hover:text-[#F8FAFC]'
                }`}
              >
                <ListOrdered className="w-3.5 h-3.5" />
                <span>Up Next</span>
              </button>
            </div>

            <button
              type="button"
              onClick={onClose}
              className="flex items-center gap-1.5 px-3 py-1.5 rounded-xl bg-white/[0.04] hover:bg-white/[0.1] border border-white/[0.07] text-xs font-medium text-[#CBD5E1] hover:text-white transition-colors cursor-pointer"
              title="Exit Theater (Esc)"
              aria-label="Close Theater Mode"
            >
              <Minimize2 className="w-3.5 h-3.5" />
            </button>
          </div>

          {/* Minimal Split Stage */}
          <div className="relative z-10 flex-1 min-h-0 max-w-6xl w-full mx-auto grid grid-cols-1 lg:grid-cols-12 gap-8 px-6 sm:px-10 pb-8 items-center">
            {/* Left: Cover Art / Spinning Disc Toggle + Essentials */}
            <div className="lg:col-span-5 flex flex-col items-center justify-center gap-6">
              <button
                type="button"
                onClick={() => setIsDiscMode((prev) => !prev)}
                aria-label={isDiscMode ? 'Switch to album cover' : 'Switch to vinyl disc'}
                title={isDiscMode ? 'Click to show album cover' : 'Click to show spinning disc'}
                className={`group relative w-60 h-60 sm:w-72 sm:h-72 md:w-80 md:h-80 shrink-0 flex items-center justify-center cursor-pointer focus:outline-none ${
                  isDiscMode ? 'rounded-full' : 'rounded-3xl'
                }`}
              >
                {/* Soft bass-reactive halo */}
                <div
                  className={`absolute -inset-4 blur-2xl pointer-events-none transition-all duration-500 ${
                    isDiscMode ? 'rounded-full' : 'rounded-[36px]'
                  }`}
                  style={{
                    background: 'var(--song-accent, var(--accent))',
                    opacity: isPlaying ? 'calc(0.16 + var(--bass, 0) * 0.30)' : 0.08,
                    transform: 'scale(calc(0.95 + var(--bass, 0) * 0.06))',
                  }}
                />

                <AnimatePresence mode="wait" initial={false}>
                  {isDiscMode ? (
                    <motion.div
                      key="vinyl-disc"
                      initial={{ opacity: 0, scale: 0.9, rotate: -14 }}
                      animate={{ opacity: 1, scale: 1, rotate: 0 }}
                      exit={{ opacity: 0, scale: 0.9, rotate: 14 }}
                      transition={{ duration: 0.24, ease: [0.22, 1, 0.36, 1] }}
                      className="relative w-full h-full flex items-center justify-center transition-transform duration-200 ease-out"
                      style={{
                        transform: isPlaying
                          ? 'scale(calc(1 + var(--bass, 0) * 0.022))'
                          : 'scale(0.95)',
                      }}
                    >
                      <div
                        className="relative w-full h-full rounded-full ring-1 ring-white/[0.15] flex items-center justify-center animate-spin"
                        style={{
                          animationDuration: '10s',
                          animationPlayState: isPlaying ? 'running' : 'paused',
                          background:
                            'repeating-radial-gradient(circle at center, #0c0c10 0px, #0c0c10 3px, #181822 4px, #101015 5.5px)',
                          boxShadow: isPlaying
                            ? '0 26px 70px color-mix(in srgb, var(--song-accent, var(--accent)) 30%, rgba(0,0,0,0.9))'
                            : '0 20px 50px rgba(0,0,0,0.82)',
                        }}
                      >
                        {/* Specular disc sweep */}
                        <div
                          className="absolute inset-0 rounded-full pointer-events-none opacity-45"
                          style={{
                            background:
                              'conic-gradient(from 40deg, transparent 0deg, rgba(255,255,255,0.16) 28deg, transparent 65deg, transparent 180deg, rgba(255,255,255,0.12) 210deg, transparent 250deg)',
                          }}
                        />
                        <div className="absolute inset-3.5 rounded-full border border-white/[0.06] pointer-events-none" />
                        <div className="absolute inset-8 rounded-full border border-white/[0.04] pointer-events-none" />

                        {/* Center album label */}
                        <div className="relative w-[54%] h-[54%] rounded-full overflow-hidden ring-4 ring-[#09090D] shadow-2xl bg-[#141419]">
                          {cover ? (
                            <img
                              src={cover}
                              alt={currentTrack?.title || 'Album art'}
                              className="w-full h-full object-cover"
                            />
                          ) : (
                            <div
                              className="w-full h-full flex items-center justify-center"
                              style={{ background: fallbackColor.bg, color: fallbackColor.text }}
                            >
                              <Disc3 className="w-16 h-16 opacity-80" />
                            </div>
                          )}
                          {/* Spindle hole */}
                          <div className="absolute inset-0 flex items-center justify-center pointer-events-none">
                            <div className="w-4 h-4 rounded-full bg-[#09090C] ring-2 ring-white/25 shadow-inner" />
                          </div>
                        </div>
                      </div>
                    </motion.div>
                  ) : (
                    <motion.div
                      key="album-cover"
                      initial={{ opacity: 0, scale: 0.92 }}
                      animate={{ opacity: 1, scale: 1 }}
                      exit={{ opacity: 0, scale: 0.92 }}
                      transition={{ duration: 0.24, ease: [0.22, 1, 0.36, 1] }}
                      className="relative w-full h-full rounded-3xl overflow-hidden ring-1 ring-inset ring-white/[0.14] bg-[#141419] transition-transform duration-200 ease-out"
                      style={{
                        transform: isPlaying
                          ? 'scale(calc(1 + var(--bass, 0) * 0.022))'
                          : 'scale(0.95)',
                        boxShadow: isPlaying
                          ? '0 26px 70px color-mix(in srgb, var(--song-accent, var(--accent)) 30%, rgba(0,0,0,0.88))'
                          : '0 20px 50px rgba(0,0,0,0.8)',
                      }}
                    >
                      {cover ? (
                        <img
                          src={cover}
                          alt={currentTrack?.title || 'Album art'}
                          className="w-full h-full object-cover"
                        />
                      ) : (
                        <div
                          className="w-full h-full flex items-center justify-center"
                          style={{ background: fallbackColor.bg, color: fallbackColor.text }}
                        >
                          <Disc3
                            className="w-20 h-20 animate-spin"
                            style={{
                              animationDuration: '8s',
                              animationPlayState: isPlaying ? 'running' : 'paused',
                            }}
                          />
                        </div>
                      )}
                    </motion.div>
                  )}
                </AnimatePresence>
              </button>

              {currentTrack ? (
                <div className="w-full max-w-sm space-y-4">
                  {/* Title + Artist + Favorite */}
                  <div className="flex items-center justify-between gap-3">
                    <div className="min-w-0 flex-1">
                      <h2 className="text-xl sm:text-2xl font-extrabold text-[#F8FAFC] truncate tracking-tight">
                        {currentTrack.title}
                      </h2>
                      <p className="text-xs sm:text-sm font-medium text-[#94A3B8] truncate mt-0.5">
                        {currentTrack.artist}
                      </p>
                    </div>

                    <button
                      type="button"
                      onClick={() => toggleLike(currentTrack.id)}
                      className={`p-2 rounded-full transition-colors cursor-pointer shrink-0 ${
                        isLiked
                          ? 'text-[#E5B869] bg-[#E5B869]/15'
                          : 'text-[#64748B] hover:text-[#E5B869] hover:bg-white/[0.06]'
                      }`}
                      aria-label="Toggle favorite"
                    >
                      {isLiked ? (
                        <AnimatedHeart isLiked className="w-5 h-5" />
                      ) : (
                        <Heart className="w-5 h-5" />
                      )}
                    </button>
                  </div>

                  {/* Joined Audio-Reactive Wave Timeline Slider */}
                  <WaveProgressSlider
                    currentTime={currentTime}
                    duration={duration}
                    isPlaying={isPlaying}
                    isOpen={isOpen}
                    trackId={currentTrack.id}
                    onSeek={seekTo}
                  />

                  {/* Transport */}
                  <div className="flex items-center justify-between px-2">
                    <button
                      type="button"
                      onClick={toggleShuffle}
                      className={`p-2 rounded-full cursor-pointer transition-colors ${
                        shuffle ? 'text-[var(--accent)]' : 'text-[#94A3B8] hover:text-white'
                      }`}
                      aria-label="Shuffle"
                    >
                      <AnimatedShuffle active={shuffle} className="w-4 h-4" />
                    </button>

                    <button
                      type="button"
                      onClick={prevTrack}
                      className="p-2 rounded-full text-[#CBD5E1] hover:text-white hover:bg-white/[0.06] cursor-pointer transition-colors"
                      aria-label="Previous"
                    >
                      <AnimatedSkip direction="prev" className="w-5 h-5" />
                    </button>

                    <button
                      type="button"
                      onClick={togglePlay}
                      className="w-12 h-12 rounded-full flex items-center justify-center text-black shadow-[0_8px_28px_rgba(0,0,0,0.45)] hover:scale-105 active:scale-95 transition-transform cursor-pointer"
                      style={{ background: 'var(--accent-gradient, var(--accent))' }}
                      aria-label={isPlaying ? 'Pause' : 'Play'}
                    >
                      {isPlaying ? (
                        <Pause className="w-5 h-5 fill-current" />
                      ) : (
                        <Play className="w-5 h-5 fill-current ml-0.5" />
                      )}
                    </button>

                    <button
                      type="button"
                      onClick={nextTrack}
                      className="p-2 rounded-full text-[#CBD5E1] hover:text-white hover:bg-white/[0.06] cursor-pointer transition-colors"
                      aria-label="Next"
                    >
                      <AnimatedSkip direction="next" className="w-5 h-5" />
                    </button>

                    <button
                      type="button"
                      onClick={cycleRepeat}
                      className={`p-2 rounded-full cursor-pointer transition-colors ${
                        repeatMode !== 'off'
                          ? 'text-[var(--accent)]'
                          : 'text-[#94A3B8] hover:text-white'
                      }`}
                      aria-label="Repeat"
                    >
                      <AnimatedRepeat
                        mode={repeatMode}
                        single={repeatMode === 'one'}
                        className="w-4 h-4"
                      />
                    </button>
                  </div>
                </div>
              ) : (
                <p className="text-xs text-[#64748B]">Play a track to launch Theater Mode.</p>
              )}
            </div>

            {/* Right: Clean Floating Lyrics or Up Next */}
            <div className="lg:col-span-7 relative h-full min-h-0 flex flex-col overflow-hidden">
              {rightTab === 'lyrics' ? (
                <>
                  {autoScrollPaused && currentLyrics?.isSynced && (
                    <button
                      type="button"
                      onClick={resumeLyricsSync}
                      className="absolute top-3 right-3 z-20 flex items-center gap-1 px-2.5 py-1 rounded-full bg-black/60 backdrop-blur-md border border-white/[0.12] text-[11px] font-medium text-[#F8FAFC] hover:bg-black/80 transition-colors cursor-pointer"
                    >
                      <RotateCcw className="w-3 h-3 text-[var(--accent)]" />
                      <span>Resume sync</span>
                    </button>
                  )}

                  <div
                    onWheel={handleUserLyricsScroll}
                    onTouchMove={handleUserLyricsScroll}
                    className="flex-1 overflow-y-auto px-4 sm:px-8 py-16 text-center space-y-5"
                    style={{
                      maskImage:
                        'linear-gradient(to bottom, transparent 0%, black 14%, black 86%, transparent 100%)',
                      WebkitMaskImage:
                        'linear-gradient(to bottom, transparent 0%, black 14%, black 86%, transparent 100%)',
                    }}
                  >
                    {isLoadingLyrics ? (
                      <div className="space-y-4 max-w-md mx-auto py-8">
                        <div className="h-5 rounded-lg animate-shimmer w-3/4 mx-auto" />
                        <div className="h-7 rounded-lg animate-shimmer w-5/6 mx-auto" />
                        <div className="h-5 rounded-lg animate-shimmer w-2/3 mx-auto" />
                      </div>
                    ) : linesWithWords.length === 0 ? (
                      <div className="h-full flex flex-col items-center justify-center text-xs text-[#64748B] py-16 gap-2">
                        <Mic2 className="w-8 h-8 opacity-35" />
                        <span className="text-sm text-[#94A3B8]">No synchronized lyrics</span>
                      </div>
                    ) : (
                      linesWithWords.map((line, idx) => {
                        const isActive = idx === activeLineIndex;
                        const distance =
                          activeLineIndex >= 0 ? Math.abs(idx - activeLineIndex) : 2;
                        const opacityClass = isActive
                          ? 'opacity-100'
                          : distance === 1
                          ? 'opacity-65 hover:opacity-95'
                          : 'opacity-35 hover:opacity-80';

                        return (
                          <div
                            key={`${line.time}-${idx}`}
                            ref={isActive ? activeLineRef : null}
                            onClick={() => {
                              if (currentLyrics?.isSynced) {
                                seekTo(line.time);
                                setAutoScrollPaused(false);
                              }
                            }}
                            className={`transition-all duration-150 ${
                              currentLyrics?.isSynced ? 'cursor-pointer' : 'cursor-default'
                            } ${opacityClass} ${
                              isActive
                                ? 'text-2xl sm:text-3xl font-bold text-[#F8FAFC] scale-[1.03] py-1'
                                : 'text-base sm:text-lg font-medium text-[#94A3B8]'
                            }`}
                          >
                            {isActive &&
                            line.computedWords &&
                            line.computedWords.length > 0 ? (
                              <p className="leading-relaxed flex flex-wrap justify-center gap-x-2 gap-y-1">
                                {line.computedWords.map((word, wIdx) => {
                                  const isWordActive =
                                    liveTime >= word.time &&
                                    (word.endTime === undefined ||
                                      liveTime < word.endTime);
                                  const isWordSung =
                                    word.endTime !== undefined &&
                                    liveTime >= word.endTime;
                                  return (
                                    <span
                                      key={`${wIdx}-${word.time}`}
                                      onClick={(e) => {
                                        e.stopPropagation();
                                        seekTo(word.time);
                                        setAutoScrollPaused(false);
                                      }}
                                      style={{
                                        color: isWordActive
                                          ? 'var(--song-accent, var(--accent))'
                                          : isWordSung
                                          ? '#F8FAFC'
                                          : 'rgba(248,250,252,0.48)',
                                        textShadow: isWordActive
                                          ? '0 0 22px color-mix(in srgb, var(--song-accent, var(--accent)) 55%, transparent)'
                                          : 'none',
                                      }}
                                    >
                                      {word.text}
                                    </span>
                                  );
                                })}
                              </p>
                            ) : (
                              <p className="leading-relaxed">{line.text}</p>
                            )}
                          </div>
                        );
                      })
                    )}
                  </div>
                </>
              ) : (
                <div className="flex-1 overflow-y-auto px-2 py-4 space-y-5">
                  {queue.length > 0 && (
                    <div className="space-y-1">
                      <div className="px-2.5 text-[10px] font-bold uppercase tracking-wider text-[var(--accent)]">
                        Queued Next ({queue.length})
                      </div>
                      {queue.map((t, i) => (
                        <QueueTrackRow
                          key={t.queueId || `${t.id}-${i}`}
                          track={t}
                          cover={coverMap[t.id] || t.cover_art}
                          highlight
                          indexLabel={`${i + 1}`}
                          onSelect={() => playQueueTrack(i)}
                        />
                      ))}
                    </div>
                  )}

                  <div className="space-y-1">
                    <div className="px-2.5 text-[10px] font-bold uppercase tracking-wider text-[#64748B]">
                      Up Next
                    </div>
                    {upcomingContext.length === 0 ? (
                      <div className="px-3 py-10 text-center text-xs text-[#64748B]">
                        No upcoming tracks.
                      </div>
                    ) : (
                      upcomingContext.map((t) => (
                        <QueueTrackRow
                          key={t.id}
                          track={t}
                          cover={coverMap[t.id] || t.cover_art}
                          onSelect={() => playTrack(t, contextTracks)}
                        />
                      ))
                    )}
                  </div>
                </div>
              )}
            </div>
          </div>
        </motion.div>
      )}
    </AnimatePresence>
  );
};
