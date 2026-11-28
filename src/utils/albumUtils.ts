import type { Track } from '../types';
import { cleanArtistName, normalizeArtistKey, splitArtistString } from './artistUtils';

export type AlbumReleaseType = 'Single' | 'EP' | 'Album';

export interface AlbumGroup {
  key: string;
  name: string;
  artist: string;
  year?: number | null;
  coverArt?: string | null;
  tracks: Track[];
  isCompilation: boolean;
  trackCount: number;
  totalDuration: number;
  releaseType: AlbumReleaseType;
  dateAdded: number;
  playCount: number;
}

/**
 * Common generic album names that must stay scoped by artist
 * so different artists' "Greatest Hits" or "Live" albums don't collide.
 */
export const GENERIC_ALBUM_NAMES = new Set([
  'greatest hits',
  'live',
  'ep',
  'single',
  'singles',
  'best of',
  'the best of',
  'remix',
  'remixes',
  'anthology',
  'acoustic',
  'unplugged',
  'deluxe',
  'self-titled',
  'platinum hits',
  'gold',
]);

const GENERIC_FOLDER_NAMES = new Set([
  'music',
  'my music',
  'downloads',
  'download',
  'offline music',
  'songs',
  'tracks',
  'audio',
  'desktop',
  'mp3',
  'flac',
  'unknown',
  'unknown album',
  'various',
]);

/**
 * Checks if an album tag is junk, a placeholder, or just emojis/symbols (e.g. "🫡").
 */
export function isJunkAlbumName(name?: string | null): boolean {
  if (!name || !name.trim()) return true;
  const trimmed = name.trim();

  // Strip non-letter and non-number characters across all scripts/languages
  const lettersOrDigits = trimmed.replace(/[^\p{L}\p{N}]/gu, '');
  if (lettersOrDigits.length === 0) {
    return true;
  }

  const lower = trimmed.toLowerCase();
  if (
    [
      'offline music',
      'unknown album',
      'unknown',
      'untitled',
      'album',
      'various',
      'track',
      'none',
      'n/a',
      'search result',
      'download',
      'downloads',
    ].includes(lower)
  ) {
    return true;
  }

  return false;
}

/**
 * Extracts a meaningful parent folder name from a track's file path if available.
 */
function extractParentFolderName(filePath?: string | null): string | null {
  if (!filePath) return null;
  const parts = filePath.split(/[/\\]+/).filter(Boolean);
  if (parts.length < 2) return null;
  const parent = parts[parts.length - 2]?.trim();
  if (!parent || parent.endsWith(':')) return null;
  const cleaned = parent.replace(/\s*[\[(]?(?:disc|cd)\s*\d+[\])]?$/i, '').trim();
  if (!cleaned || GENERIC_FOLDER_NAMES.has(cleaned.toLowerCase())) return null;
  return cleaned;
}

/**
 * Resolves an album name for a track:
 * - Uses legitimate album tag (stripping trailing disc markers like "(Disc 1)" so multi-disc albums stay together)
 * - If album tag is junk/missing, groups by non-generic parent folder when 2+ junk-tagged tracks share it,
 *   otherwise groups into a single unified "Singles & Unsorted" collection instead of spawning hundreds of 1-track albums.
 */
export function resolveTrackAlbumName(track: Track, folderCounts?: Map<string, number>): string {
  if (!isJunkAlbumName(track.album)) {
    const cleaned = track.album
      .trim()
      .replace(/\s*[\[(](?:disc|cd)\s*\d+(?:\s*of\s*\d+)?[\])]/gi, '')
      .replace(/\s+-\s+(?:disc|cd)\s*\d+$/i, '')
      .trim();
    if (cleaned && !isJunkAlbumName(cleaned)) {
      return cleaned;
    }
    return track.album.trim();
  }

  const parentFolder = extractParentFolderName(track.file_path);
  if (parentFolder && (!folderCounts || (folderCounts.get(parentFolder.toLowerCase()) || 0) >= 2)) {
    return parentFolder;
  }

  return 'Singles & Unsorted';
}

/**
 * Normalizes an album key for consistent comparison across cases, accents, and disc indicators.
 */
export function normalizeAlbumKey(name: string): string {
  if (!name) return '';
  return name
    .toLowerCase()
    .normalize('NFD')
    .replace(/[\u0300-\u036f]/g, '')
    .replace(/[\[(](?:disc|cd)\s*\d+(?:\s*of\s*\d+)?[\])]/gi, ' ')
    .replace(/[^\p{L}\p{N}]/gu, ' ')
    .replace(/\s+/g, ' ')
    .trim();
}

/**
 * Extracts a leading track number from a filename (e.g. "03 - Midnight.flac" -> 3)
 * when embedded metadata lacks track_number.
 */
function inferTrackNumberFromPath(filePath?: string | null): number {
  if (!filePath) return 9999;
  const fileName = filePath.split(/[/\\]+/).pop() || '';
  const match = fileName.match(/^(\d{1,3})\s*[-._\s]/);
  if (!match) return 9999;
  const num = parseInt(match[1], 10);
  return num > 0 && num < 500 ? num : 9999;
}

/**
 * Determines the most common release year across an album's tracks.
 */
function resolveAlbumYear(tracks: Track[]): number | null {
  const counts = new Map<number, number>();
  for (const t of tracks) {
    if (t.year && t.year >= 1900 && t.year <= 2100) {
      counts.set(t.year, (counts.get(t.year) || 0) + 1);
    }
  }
  let bestYear: number | null = null;
  let bestCount = 0;
  counts.forEach((count, year) => {
    if (count > bestCount) {
      bestCount = count;
      bestYear = year;
    }
  });
  return bestYear;
}

/**
 * Determines the best representative artist label for an album group:
 * - Uses shared album_artist if present and not generic
 * - Single primary artist -> "Coldplay"
 * - 2 primary artists -> "Artist 1 & Artist 2"
 * - 3+ primary artists -> "Various Artists" (or "Original Soundtrack")
 */
export function determineAlbumArtist(tracks: Track[], albumName: string): { artist: string; isCompilation: boolean } {
  if (tracks.length === 0) {
    return { artist: 'Unknown Artist', isCompilation: false };
  }

  const explicitAlbumArtist = tracks.find((t) => {
    const aa = t.album_artist?.trim().toLowerCase();
    return Boolean(aa && aa !== 'various artists' && aa !== 'various' && aa !== 'soundtrack');
  })?.album_artist?.trim();

  const primaryArtistsSet = new Set<string>();
  const primaryArtistsList: string[] = [];

  for (const t of tracks) {
    const rawArtist = t.artist?.trim() || 'Unknown Artist';
    const parts = splitArtistString(rawArtist);
    const primary = cleanArtistName(parts[0] || 'Unknown Artist');
    const key = normalizeArtistKey(primary);

    if (key && !primaryArtistsSet.has(key)) {
      primaryArtistsSet.add(key);
      primaryArtistsList.push(primary);
    }
  }

  const lowerAlbum = albumName.toLowerCase();
  const isSoundtrack =
    lowerAlbum.includes('soundtrack') ||
    lowerAlbum.includes('original motion picture') ||
    lowerAlbum.includes(' ost');

  if (primaryArtistsList.length >= 3) {
    if (isSoundtrack) {
      return { artist: 'Original Soundtrack', isCompilation: true };
    }
    if (explicitAlbumArtist) {
      return { artist: cleanArtistName(explicitAlbumArtist), isCompilation: false };
    }
    return { artist: 'Various Artists', isCompilation: true };
  }

  if (explicitAlbumArtist) {
    return { artist: cleanArtistName(explicitAlbumArtist), isCompilation: false };
  }

  if (primaryArtistsList.length === 1) {
    return { artist: primaryArtistsList[0], isCompilation: false };
  }

  if (primaryArtistsList.length === 2) {
    return {
      artist: `${primaryArtistsList[0]} & ${primaryArtistsList[1]}`,
      isCompilation: false,
    };
  }

  return { artist: 'Various Artists', isCompilation: true };
}

function resolveAlbumArtistKey(
  track: Track,
  albumName: string,
  knownAlbumArtistByAlbum: Map<string, string>,
  multiArtistAlbums: Set<string>
): string {
  const lowerAlbum = albumName.toLowerCase();
  const normalizedAlbum = normalizeAlbumKey(albumName);
  const rawAlbumArtist = track.album_artist?.trim() || '';
  const lowerAlbumArtist = rawAlbumArtist.toLowerCase();

  if (albumName === 'Singles & Unsorted') {
    return '__unsorted__';
  }

  const isCompilationOrSoundtrack =
    lowerAlbumArtist === 'various artists' ||
    lowerAlbumArtist === 'various' ||
    lowerAlbumArtist === 'soundtrack' ||
    lowerAlbum.includes('soundtrack') ||
    lowerAlbum.includes('original motion picture') ||
    lowerAlbum.includes(' ost');

  if (isCompilationOrSoundtrack) {
    return '__compilation__';
  }

  if (rawAlbumArtist) {
    return normalizeArtistKey(rawAlbumArtist);
  }

  // Keep non-generic albums/compilations/playlists with 3+ distinct track artists unified
  if (!GENERIC_ALBUM_NAMES.has(normalizedAlbum) && multiArtistAlbums.has(normalizedAlbum)) {
    return '__compilation__';
  }

  // If another track with the exact same album name specified an album_artist and shares an artist, unify them
  const knownArtistKey = knownAlbumArtistByAlbum.get(normalizedAlbum);
  const parts = splitArtistString(track.artist || '');
  const primaryArtistKey = normalizeArtistKey(parts[0] || 'Unknown Artist');
  if (knownArtistKey) {
    const allArtists = parts.map((p) => normalizeArtistKey(p));
    if (allArtists.includes(knownArtistKey)) {
      return knownArtistKey;
    }
  }

  // Always scope generic album names (e.g. "Greatest Hits", "Single") by primary artist
  if (GENERIC_ALBUM_NAMES.has(normalizedAlbum)) {
    return primaryArtistKey || 'unknown_artist';
  }

  return primaryArtistKey;
}

/**
 * Intelligently groups tracks into albums.
 */
export function groupTracksIntoAlbums(tracks: Track[]): AlbumGroup[] {
  const folderCounts = new Map<string, number>();
  for (const track of tracks) {
    if (isJunkAlbumName(track.album)) {
      const folder = extractParentFolderName(track.file_path);
      if (folder) {
        const key = folder.toLowerCase();
        folderCounts.set(key, (folderCounts.get(key) || 0) + 1);
      }
    }
  }

  // Pre-pass: index explicit album_artist tags AND detect multi-artist albums/compilations
  const knownAlbumArtistByAlbum = new Map<string, string>();
  const artistsPerAlbum = new Map<string, Set<string>>();

  for (const track of tracks) {
    const albumName = resolveTrackAlbumName(track, folderCounts);
    const normAlbum = normalizeAlbumKey(albumName);
    if (!normAlbum) continue;

    const rawAA = track.album_artist?.trim();
    if (rawAA) {
      const lowerAA = rawAA.toLowerCase();
      if (
        lowerAA !== 'various artists' &&
        lowerAA !== 'various' &&
        lowerAA !== 'soundtrack' &&
        !GENERIC_ALBUM_NAMES.has(normAlbum) &&
        !knownAlbumArtistByAlbum.has(normAlbum)
      ) {
        knownAlbumArtistByAlbum.set(normAlbum, normalizeArtistKey(rawAA));
      }
    }

    if (!GENERIC_ALBUM_NAMES.has(normAlbum)) {
      const parts = splitArtistString(track.artist || '');
      const pKey = normalizeArtistKey(parts[0] || 'Unknown Artist');
      if (pKey) {
        if (!artistsPerAlbum.has(normAlbum)) {
          artistsPerAlbum.set(normAlbum, new Set());
        }
        artistsPerAlbum.get(normAlbum)!.add(pKey);
      }
    }
  }

  const multiArtistAlbums = new Set<string>();
  artistsPerAlbum.forEach((artists, normAlbum) => {
    if (artists.size >= 3) {
      multiArtistAlbums.add(normAlbum);
    }
  });

  const map = new Map<string, { name: string; key: string; tracks: Track[] }>();

  for (const track of tracks) {
    const albumName = resolveTrackAlbumName(track, folderCounts);
    const normalizedAlbum = normalizeAlbumKey(albumName);
    const albumArtistKey = resolveAlbumArtistKey(
      track,
      albumName,
      knownAlbumArtistByAlbum,
      multiArtistAlbums
    );
    const groupKey = `${albumArtistKey}___${normalizedAlbum}`;

    if (!map.has(groupKey)) {
      map.set(groupKey, {
        name: albumName,
        key: groupKey,
        tracks: [track],
      });
    } else {
      map.get(groupKey)!.tracks.push(track);
    }
  }

  const result: AlbumGroup[] = [];
  const standaloneSinglesTracks: Track[] = [];

  map.forEach((data) => {
    if (data.name === 'Singles & Unsorted' || data.tracks.length === 1) {
      standaloneSinglesTracks.push(...data.tracks);
      return;
    }

    data.tracks.sort((a, b) => {
      const discA = a.disc_number && a.disc_number > 0 ? a.disc_number : 1;
      const discB = b.disc_number && b.disc_number > 0 ? b.disc_number : 1;
      if (discA !== discB) return discA - discB;
      const trackA = a.track_number && a.track_number > 0 ? a.track_number : inferTrackNumberFromPath(a.file_path);
      const trackB = b.track_number && b.track_number > 0 ? b.track_number : inferTrackNumberFromPath(b.file_path);
      if (trackA !== trackB) return trackA - trackB;
      return a.title.localeCompare(b.title);
    });

    const { artist, isCompilation } = determineAlbumArtist(data.tracks, data.name);
    const coverArt = data.tracks.find((t) => Boolean(t.cover_art))?.cover_art || null;
    const year = resolveAlbumYear(data.tracks);
    const totalDuration = data.tracks.reduce((sum, t) => sum + (t.duration || 0), 0);
    const dateAdded = data.tracks.reduce((latest, t) => Math.max(latest, t.date_added || 0), 0);
    const playCount = data.tracks.reduce((sum, t) => sum + (t.playCount || 0), 0);

    const releaseType: AlbumReleaseType =
      data.tracks.length <= 6 ? 'EP' : 'Album';

    result.push({
      key: data.key,
      name: data.name,
      artist,
      year,
      coverArt,
      tracks: data.tracks,
      isCompilation,
      trackCount: data.tracks.length,
      totalDuration,
      releaseType,
      dateAdded,
      playCount,
    });
  });

  if (standaloneSinglesTracks.length > 0) {
    standaloneSinglesTracks.sort((a, b) => a.title.localeCompare(b.title));
    const coverArt = standaloneSinglesTracks.find((t) => Boolean(t.cover_art))?.cover_art || null;
    const year = resolveAlbumYear(standaloneSinglesTracks);
    const totalDuration = standaloneSinglesTracks.reduce((sum, t) => sum + (t.duration || 0), 0);
    const dateAdded = standaloneSinglesTracks.reduce((latest, t) => Math.max(latest, t.date_added || 0), 0);
    const playCount = standaloneSinglesTracks.reduce((sum, t) => sum + (t.playCount || 0), 0);

    result.push({
      key: '__singles_collection__',
      name: 'Singles & Standalone',
      artist: 'Various Artists',
      year,
      coverArt,
      tracks: standaloneSinglesTracks,
      isCompilation: true,
      trackCount: standaloneSinglesTracks.length,
      totalDuration,
      releaseType: 'Single',
      dateAdded,
      playCount,
    });
  }

  return result.sort((a, b) => a.name.localeCompare(b.name));
}

/**
 * Finds the exact AlbumGroup (and its tracks) containing a given track,
 * ensuring playlist creation from a track respects artist scoping.
 */
export function findAlbumGroupForTrack(tracks: Track[], targetTrack: Track): AlbumGroup | null {
  const groups = groupTracksIntoAlbums(tracks);
  return groups.find((g) => g.tracks.some((t) => t.id === targetTrack.id)) || null;
}
