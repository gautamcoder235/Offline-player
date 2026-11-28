import { useEffect, useState } from 'react';
import { audioEngine } from '../services/audioEngine';
import { LyricLine } from '../types';
import { findActiveLyricIndex } from '../utils/helpers';

interface UseSyncedLyricsClockOptions {
  lines: LyricLine[];
  isSynced: boolean;
  active: boolean;
  isPlaying: boolean;
  fallbackTime: number;
  leadSec?: number;
}

/**
 * Samples audioEngine.currentTime directly (~30fps) while synced lyrics are
 * visible and playing so line switches and karaoke word highlights lock onto
 * live audio without waiting on throttled HTMLAudioElement timeupdate events.
 */
export function useSyncedLyricsClock({
  lines,
  isSynced,
  active,
  isPlaying,
  fallbackTime,
  leadSec = 0.02,
}: UseSyncedLyricsClockOptions): { liveTime: number; activeLineIndex: number } {
  const [liveTime, setLiveTime] = useState<number>(fallbackTime);

  useEffect(() => {
    if (!active || !isPlaying || !isSynced || lines.length === 0) {
      setLiveTime(fallbackTime);
      return;
    }

    let rafId = 0;
    let lastEmit = 0;

    const tick = (now: number) => {
      if (now - lastEmit >= 32) {
        lastEmit = now;
        const engineTime = audioEngine.currentTime;
        setLiveTime((prev) => (Math.abs(prev - engineTime) >= 0.015 ? engineTime : prev));
      }
      rafId = requestAnimationFrame(tick);
    };

    const initialTime = audioEngine.currentTime;
    if (Number.isFinite(initialTime)) {
      setLiveTime(initialTime);
    }
    rafId = requestAnimationFrame(tick);

    return () => {
      if (rafId) cancelAnimationFrame(rafId);
    };
  }, [active, isPlaying, isSynced, lines]);

  const effectiveTime = active && isPlaying && isSynced ? liveTime : fallbackTime;
  const activeLineIndex = isSynced
    ? findActiveLyricIndex(lines, effectiveTime, leadSec)
    : -1;

  return { liveTime: effectiveTime, activeLineIndex };
}
