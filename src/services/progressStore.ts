import { useSyncExternalStore } from 'react';

export interface PlaybackProgressSnapshot {
  currentTime: number;
  duration: number;
}

type Listener = () => void;

const listeners = new Set<Listener>();
let snapshot: PlaybackProgressSnapshot = { currentTime: 0, duration: 0 };

export function getPlaybackProgress(): PlaybackProgressSnapshot {
  return snapshot;
}

export function setPlaybackProgress(currentTime: number, duration?: number): void {
  const nextTime = Number.isFinite(currentTime) && currentTime >= 0 ? currentTime : 0;
  const nextDuration =
    duration !== undefined && Number.isFinite(duration) && duration >= 0
      ? duration
      : snapshot.duration;

  if (snapshot.currentTime === nextTime && snapshot.duration === nextDuration) {
    return;
  }

  snapshot = { currentTime: nextTime, duration: nextDuration };
  listeners.forEach((fn) => fn());
}

export function subscribePlaybackProgress(listener: Listener): () => void {
  listeners.add(listener);
  return () => {
    listeners.delete(listener);
  };
}

export function usePlaybackProgress(): PlaybackProgressSnapshot {
  return useSyncExternalStore(
    subscribePlaybackProgress,
    getPlaybackProgress,
    getPlaybackProgress
  );
}
