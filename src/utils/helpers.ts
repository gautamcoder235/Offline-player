import { LyricLine, LyricWord, ParsedLyrics, Track } from '../types';

export function formatTime(seconds: number): string {
  if (isNaN(seconds) || seconds < 0) return '0:00';
  const mins = Math.floor(seconds / 60);
  const secs = Math.floor(seconds % 60);
  return `${mins}:${secs < 10 ? '0' : ''}${secs}`;
}

/**
 * Centers a child element strictly inside its scroll container without using
 * `Element.scrollIntoView`, which can unexpectedly scroll `overflow-hidden` ancestor shells.
 */
export function scrollElementToCenter(
  container: HTMLElement | null,
  target: HTMLElement | null,
  behavior: ScrollBehavior = 'smooth'
): void {
  if (!container || !target) return;
  const cRect = container.getBoundingClientRect();
  const tRect = target.getBoundingClientRect();
  const nextTop =
    container.scrollTop + (tRect.top - cRect.top) - cRect.height / 2 + tRect.height / 2;
  container.scrollTo({ top: Math.max(0, nextTop), behavior });
}

export function formatBytes(bytes: number): string {
  if (bytes === 0) return '0 B';
  const k = 1024;
  const sizes = ['B', 'KB', 'MB', 'GB'];
  const i = Math.floor(Math.log(bytes) / Math.log(k));
  return `${parseFloat((bytes / Math.pow(k, i)).toFixed(1))} ${sizes[i]}`;
}

export function getTrackColor(title: string, artist: string): { bg: string; text: string; glow: string } {
  const str = `${title}-${artist}`;
  let hash = 0;
  for (let i = 0; i < str.length; i++) {
    hash = str.charCodeAt(i) + ((hash << 5) - hash);
  }

  // Curated acoustic analogous / harmonized palette for fallback badges
  const HARMONIZED_TONES = [
    { bg: 'hsl(162, 36%, 17%)', text: 'hsl(162, 72%, 74%)', glow: 'hsla(162, 70%, 45%, 0.25)' },
    { bg: 'hsl(182, 34%, 18%)', text: 'hsl(182, 68%, 74%)', glow: 'hsla(182, 65%, 45%, 0.25)' },
    { bg: 'hsl(198, 35%, 19%)', text: 'hsl(198, 70%, 76%)', glow: 'hsla(198, 68%, 48%, 0.25)' },
    { bg: 'hsl(224, 30%, 20%)', text: 'hsl(224, 65%, 80%)', glow: 'hsla(224, 60%, 50%, 0.25)' },
    { bg: 'hsl(256, 26%, 20%)', text: 'hsl(256, 58%, 78%)', glow: 'hsla(256, 55%, 48%, 0.25)' },
    { bg: 'hsl(348, 28%, 20%)', text: 'hsl(348, 62%, 78%)', glow: 'hsla(348, 60%, 48%, 0.25)' },
    { bg: 'hsl(36, 32%, 18%)', text: 'hsl(36, 68%, 76%)', glow: 'hsla(36, 65%, 46%, 0.25)' },
    { bg: 'hsl(140, 24%, 18%)', text: 'hsl(140, 50%, 75%)', glow: 'hsla(140, 48%, 45%, 0.25)' },
  ];

  const index = Math.abs(hash) % HARMONIZED_TONES.length;
  return HARMONIZED_TONES[index];
}

function parseTimestampParts(minsStr: string, secsStr: string, fracStr?: string): number {
  const mins = parseInt(minsStr, 10);
  const secs = parseInt(secsStr, 10);
  const msStr = fracStr || '0';
  const ms = parseInt(msStr.padEnd(3, '0').slice(0, 3), 10);
  return mins * 60 + secs + ms / 1000;
}

function parseKaraokeWords(lineContent: string, lineTime: number, offsetSec: number): LyricWord[] | undefined {
  const wordRegex = /<(\d{1,2}):(\d{2})(?:[.:](\d{1,3}))?>/g;
  const matches = [...lineContent.matchAll(wordRegex)];
  if (matches.length === 0) return undefined;

  const words: LyricWord[] = [];
  // Optional prefix text before the first <...> tag
  const firstIdx = matches[0].index ?? 0;
  if (firstIdx > 0) {
    const lead = lineContent.slice(0, firstIdx).trim();
    if (lead) {
      words.push({ time: lineTime, text: lead });
    }
  }

  for (let i = 0; i < matches.length; i++) {
    const m = matches[i];
    const startIdx = (m.index ?? 0) + m[0].length;
    const endIdx = i + 1 < matches.length ? (matches[i + 1].index ?? lineContent.length) : lineContent.length;
    const chunk = lineContent.slice(startIdx, endIdx).trim();
    if (!chunk) continue;
    const wordTime = Math.max(0, parseTimestampParts(m[1], m[2], m[3]) + offsetSec);
    words.push({ time: wordTime, text: chunk });
  }

  for (let i = 0; i < words.length - 1; i++) {
    words[i].endTime = words[i + 1].time;
  }

  return words.length > 0 ? words : undefined;
}

export function parseLrcLyrics(lrcText: string): ParsedLyrics {
  if (!lrcText || !lrcText.trim()) {
    return { isSynced: false, lines: [], rawText: '', source: 'none' };
  }

  const lines = lrcText.split(/\r?\n/);
  const offsetMatch = lrcText.match(/\[offset:\s*([+-]?\d+)\s*\]/i);
  const offsetSec = offsetMatch ? parseInt(offsetMatch[1], 10) / 1000 : 0;

  // Supports [1:23.45], [01:23.456], [01:23:45]
  const lineTimeRegex = /\[(\d{1,2}):(\d{2})(?:[.:](\d{1,3}))?\]/g;
  const wordStripRegex = /<\d{1,2}:\d{2}(?:[.:]\d{1,3})?>/g;
  const parsedLines: LyricLine[] = [];
  let isSynced = false;
  let hasWordTimings = false;

  for (const rawLine of lines) {
    const line = rawLine.trim();
    if (!line) continue;

    const matches = [...line.matchAll(lineTimeRegex)];
    if (matches.length > 0) {
      isSynced = true;
      const rawContent = line.replace(lineTimeRegex, '').trim();
      const plainText = rawContent.replace(wordStripRegex, '').replace(/\s+/g, ' ').trim();

      for (const match of matches) {
        const time = Math.max(0, parseTimestampParts(match[1], match[2], match[3]) + offsetSec);
        const words = parseKaraokeWords(rawContent, time, offsetSec);
        if (words && words.length > 0) {
          hasWordTimings = true;
        }
        parsedLines.push({
          time,
          text: plainText,
          ...(words ? { words } : {}),
        });
      }
    }
  }

  if (isSynced && parsedLines.length > 0) {
    parsedLines.sort((a, b) => a.time - b.time);
    // Fill final word endTime per line using next line start time
    for (let i = 0; i < parsedLines.length; i++) {
      const words = parsedLines[i].words;
      if (words && words.length > 0) {
        const lastWord = words[words.length - 1];
        if (lastWord.endTime === undefined) {
          lastWord.endTime =
            i + 1 < parsedLines.length ? Math.max(lastWord.time + 0.15, parsedLines[i + 1].time) : lastWord.time + 1.5;
        }
      }
    }

    return {
      isSynced: true,
      lines: parsedLines,
      rawText: lrcText,
      source: hasWordTimings ? 'karaoke' : 'synced',
    };
  }

  // Fallback plain lines
  const plainLines = lines
    .map((l) => l.trim())
    .filter((l) => l && !/^\[(ti|ar|al|au|by|offset|length):/i.test(l))
    .map((text, idx) => ({ time: idx * 4, text }));

  return {
    isSynced: false,
    lines: plainLines,
    rawText: lrcText,
    source: 'plain',
  };
}

/**
 * Finds the active lyric line index for a playback timestamp using binary search.
 */
export function findActiveLyricIndex(
  lines: LyricLine[],
  currentTime: number,
  leadSec: number = 0.08,
): number {
  if (lines.length === 0) return -1;
  const target = currentTime + leadSec;
  if (target < lines[0].time) return -1;

  let lo = 0;
  let hi = lines.length - 1;
  while (lo <= hi) {
    const mid = (lo + hi) >> 1;
    if (lines[mid].time <= target) {
      lo = mid + 1;
    } else {
      hi = mid - 1;
    }
  }
  return hi;
}

/**
 * Returns karaoke word timings for a lyric line, preserving explicit LRC word tags
 * or synthesizing natural syllable-weighted spans bounded against trailing pauses.
 */
export function computeKaraokeWords(line: LyricLine, nextLineTime: number): LyricWord[] {
  if (line.words && line.words.length > 0) {
    return line.words;
  }
  const tokens = line.text.split(/\s+/).filter(Boolean);
  if (tokens.length === 0) return [];

  const weights = tokens.map((word) => Math.max(2.2, word.length * 0.65 + 2.0));
  const totalWeight = weights.reduce((acc, w) => acc + w, 0);
  const totalChars = tokens.reduce((acc, word) => acc + word.length, 0);

  const gap = nextLineTime > line.time ? nextLineTime - line.time : 4;
  const fullLineSpan = Math.max(0.8, gap - Math.min(0.45, gap * 0.07));
  // Follow actual line gap up to 6.5s so melodic lines aren't rushed; cap longer instrumental breaks
  const span =
    gap > 6.5
      ? Math.min(fullLineSpan, Math.max(4.5, Math.min(7.2, totalChars * 0.14 + tokens.length * 0.35)))
      : fullLineSpan;

  let cursor = line.time;
  return tokens.map((word, idx) => {
    const wordDur = (weights[idx] / totalWeight) * span;
    const start = cursor;
    const end = cursor + wordDur;
    cursor = end;
    return {
      time: start,
      endTime: end,
      text: word,
    };
  });
}

/**
 * Picks a random track with anti-repeat filtering and a subtle "Fresh Rotation"
 * bias toward tracks that haven't been played recently.
 */
export function pickFreshRandomTrack(
  candidates: Track[],
  currentTrackId?: string | null,
  recentTrackIds?: ReadonlySet<string> | readonly string[],
): Track | null {
  if (candidates.length === 0) return null;
  if (candidates.length === 1) return candidates[0];

  const withoutCurrent = currentTrackId
    ? candidates.filter((t) => t.id !== currentTrackId)
    : candidates;
  const basePool = withoutCurrent.length > 0 ? withoutCurrent : candidates;

  const recentSet =
    recentTrackIds instanceof Set
      ? recentTrackIds
      : recentTrackIds
      ? new Set(recentTrackIds)
      : null;

  const freshPool =
    recentSet && recentSet.size > 0
      ? basePool.filter((t) => !recentSet.has(t.id))
      : basePool;
  const pool = freshPool.length > 0 ? freshPool : basePool;

  const now = Date.now();
  const oneDayMs = 24 * 60 * 60 * 1000;
  const sevenDaysMs = 7 * oneDayMs;

  let totalWeight = 0;
  const weights = pool.map((t) => {
    const rawTs = t.stats?.lastPlayedAt ?? t.last_played ?? 0;
    const lastMs = rawTs > 0 ? (rawTs > 1e12 ? rawTs : rawTs * 1000) : 0;
    const plays = t.stats?.playCount ?? t.playCount ?? 0;

    let weight = 1.0;
    if (plays === 0 && lastMs === 0) {
      weight = 2.8;
    } else if (lastMs === 0 || now - lastMs > sevenDaysMs) {
      weight = 2.1;
    } else if (now - lastMs > oneDayMs) {
      weight = 1.5;
    } else {
      weight = 0.7;
    }

    if (plays > 15) {
      weight *= 0.85;
    }
    totalWeight += weight;
    return weight;
  });

  let roll = Math.random() * totalWeight;
  for (let i = 0; i < pool.length; i++) {
    roll -= weights[i];
    if (roll <= 0) {
      return pool[i];
    }
  }
  return pool[pool.length - 1];
}
