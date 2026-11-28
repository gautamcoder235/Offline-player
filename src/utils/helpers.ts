import { LyricLine, LyricWord, ParsedLyrics } from '../types';

export function formatTime(seconds: number): string {
  if (isNaN(seconds) || seconds < 0) return '0:00';
  const mins = Math.floor(seconds / 60);
  const secs = Math.floor(seconds % 60);
  return `${mins}:${secs < 10 ? '0' : ''}${secs}`;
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
