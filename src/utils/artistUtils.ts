import type { Track } from '../types';

/**
 * Well-known bands / artist names containing commas, ampersands, slashes, or plus signs
 * that must NOT be split into separate individual artists.
 */
const PROTECTED_ARTISTS = new Set([
  'ac/dc',
  'simon & garfunkel',
  'earth, wind & fire',
  'crosby, stills, nash & young',
  'crosby, stills & nash',
  'above & beyond',
  'florence + the machine',
  'florence and the machine',
  'kool & the gang',
  'hall & oates',
  'daryl hall & john oates',
  'tom petty and the heartbreakers',
  'bob dylan & the band',
  'kc & the sunshine band',
  'huey lewis & the news',
  'captain & tennille',
  'mumford & sons',
  'iron & wine',
  'king gizzard & the lizard wizard',
  'tyler, the creator',
  'blood, sweat & tears',
  'emerson, lake & palmer',
  'peter, paul and mary',
  'sly & the family stone',
  'joan jett & the blackhearts',
  'echo & the bunnymen',
  'siouxsie and the banshees',
  'of monsters and men',
  'francis and the lights',
  'marina and the diamonds',
  'alvin and the chipmunks',
  'ziggy marley & the melody makers',
]);

const JUNK_ARTIST_TOKENS = new Set([
  'unknown artist',
  'unknown',
  'various artists',
  'various',
  'none',
  'n/a',
  'na',
  'null',
  'undefined',
  'h?',
  'artist',
]);

const CHANNEL_OR_LABEL_EXACT = new Set([
  't-series',
  't series',
  'sony music india',
  'sonymusicindiavevo',
  'sony music',
  'zee music company',
  'zee music',
  'lyrical bam hindi',
  'yrf',
  'yash raj films',
  'vishesh films',
  'saregama',
  'saregama music',
  'tips official',
  'tips music',
  'speed records',
  'shemaroo',
  'eros now',
  'dharma productions',
  'super cassettes industries private limited',
  'think music india',
  'think music telugu',
  'rootnode cinema',
  's originals',
  'd-muze india',
  'ta editor',
]);

/**
 * Checks if a parsed artist token is junk, corporate legal text, or symbol-only noise.
 */
export function isJunkArtistName(raw?: string | null): boolean {
  if (!raw) return true;
  const trimmed = raw.trim();
  if (!trimmed) return true;

  const normalized = trimmed.normalize('NFKD').replace(/[\u0300-\u036f]/g, '');
  const alnum = normalized.replace(/[^\p{L}\p{N}]/gu, '');
  if (alnum.length < 2) return true;

  const lower = normalized.toLowerCase().trim();
  if (JUNK_ARTIST_TOKENS.has(lower)) return true;

  if (
    lower.includes('private limited') ||
    lower.includes('pvt ltd') ||
    lower.includes('pvt. ltd') ||
    lower.includes('cassettes industries')
  ) {
    return true;
  }

  return false;
}

/**
 * Detects whether a name represents a YouTube channel, playlist uploader, or record label
 * rather than an actual performing artist.
 */
export function isChannelOrLabelName(name: string): boolean {
  const norm = normalizeArtistKey(name);
  if (!norm) return false;
  if (CHANNEL_OR_LABEL_EXACT.has(norm)) return true;

  if (
    norm.endsWith('vevo') ||
    /\b(?:records|productions|films|music company|music india|lyrical|lyrics|playlist|official channel)\b/i.test(
      norm
    )
  ) {
    return true;
  }

  return false;
}

/**
 * Cleans an artist name string:
 * - Strips leading/trailing punctuation, quotes, brackets, emojis
 * - Strips YouTube/streaming suffixes like "(Official Video)", " - Topic", "(Remastered)"
 * - Collapses consecutive whitespace and normalizes unicode dashes
 */
export function cleanArtistName(raw: string): string {
  if (!raw) return '';
  return raw
    .replace(/^["'`\s]+|["'`\s]+$/g, '')
    .replace(/\s*-\s*topic$/i, '')
    .replace(/\s*\((?:official(?:\s+(?:video|audio|music\s+video))?|remastered|lyrics?|deluxe)\)$/i, '')
    .replace(/[–—]/g, '-')
    .replace(/\s+/g, ' ')
    .trim();
}

/**
 * Normalizes an artist name for case/accent/dash/initial-insensitive key comparisons.
 * e.g. "A.R. Rahman" and "A. R. Rahman" -> "a r rahman"
 *      "Sachin-Jigar" and "Sachin Jigar" -> "sachin jigar"
 *      "Laxmikant–Pyarelal" -> "laxmikant pyarelal"
 */
export function normalizeArtistKey(name: string): string {
  if (!name) return '';
  return name
    .normalize('NFKD')
    .toLowerCase()
    .replace(/[\u0300-\u036f]/g, '')
    .replace(/\./g, ' ')
    .replace(/['`"]/g, '')
    .replace(/[-–—]+/g, ' ')
    .replace(/\s+/g, ' ')
    .trim();
}

/**
 * Extracts featured artists from a song's title if present:
 * e.g. "Closer (feat. Halsey)" -> ["Halsey"]
 * e.g. "Get Lucky [feat. Pharrell Williams & Nile Rodgers]" -> ["Pharrell Williams", "Nile Rodgers"]
 */
export function extractArtistsFromTitle(title: string): string[] {
  if (!title) return [];

  const featureRegex = /[([{\s](?:feat\.?|ft\.?|featuring|with)\s+([^\])}]+)[\])}]/gi;
  const extracted: string[] = [];
  let match: RegExpExecArray | null;

  while ((match = featureRegex.exec(title)) !== null) {
    const rawContent = match[1];
    if (rawContent) {
      const parts = splitArtistString(rawContent);
      extracted.push(...parts);
    }
  }

  return extracted;
}

/**
 * Splits a composite artist string into individual artist names,
 * respecting protected band names (e.g. "Earth, Wind & Fire", "AC/DC")
 * and splitting unspaced slashes (e.g. "Kishore Kumar/R. D. Burman").
 */
export function splitArtistString(raw: string): string[] {
  const trimmed = cleanArtistName(raw);
  if (!trimmed) return [];

  const lower = trimmed.toLowerCase();
  if (PROTECTED_ARTISTS.has(lower)) {
    return [trimmed];
  }

  let working = trimmed;
  const placeholders: Map<string, string> = new Map();
  let placeholderIndex = 0;

  for (const protectedName of PROTECTED_ARTISTS) {
    const idx = working.toLowerCase().indexOf(protectedName);
    if (idx !== -1) {
      const token = `__PROTECTED_ARTIST_${placeholderIndex++}__`;
      const originalSub = working.substring(idx, idx + protectedName.length);
      placeholders.set(token, originalSub);
      working = working.substring(0, idx) + token + working.substring(idx + protectedName.length);
    }
  }

  // Split on delimiters including unspaced `/` and `|`
  const splitRegex = /(?:;\s*|\s*[/\\|]\s*|,\s*|\s+(?:feat\.?|ft\.?|featuring|with|vs\.?)\s+|\s+(?:&|\+|x|X)\s+)/i;

  const rawParts = working.split(splitRegex);
  const result: string[] = [];

  for (const part of rawParts) {
    let resolved = part;
    placeholders.forEach((orig, token) => {
      resolved = resolved.replace(token, orig);
    });

    const cleaned = cleanArtistName(resolved);
    if (
      cleaned &&
      !isJunkArtistName(cleaned) &&
      !result.some((r) => normalizeArtistKey(r) === normalizeArtistKey(cleaned))
    ) {
      result.push(cleaned);
    }
  }

  if (result.length > 0) return result;
  return isJunkArtistName(trimmed) ? [] : [trimmed];
}

/**
 * Parses all artists participating in a track:
 * - primary: The lead artist (first artist in artist tag)
 * - features: Additional artists from artist tag + title
 * - all: Unique combined list of all participating artists
 */
export function parseTrackArtists(track: Track): {
  primary: string;
  features: string[];
  all: string[];
} {
  const rawArtist = track.artist?.trim() || '';
  const artistParts = splitArtistString(rawArtist);
  const titleFeatures = extractArtistsFromTitle(track.title);

  const primary = artistParts[0] || 'Unknown Artist';
  const featureCandidates = [...artistParts.slice(1), ...titleFeatures];

  const primaryKey = normalizeArtistKey(primary);
  const seenKeys = new Set<string>([primaryKey]);
  const features: string[] = [];

  for (const feat of featureCandidates) {
    if (isJunkArtistName(feat)) continue;
    const key = normalizeArtistKey(feat);
    if (key && !seenKeys.has(key)) {
      seenKeys.add(key);
      features.push(feat);
    }
  }

  const all = [primary, ...features];
  return { primary, features, all };
}

/**
 * Checks whether a given track includes a specific artist (either as lead or collaborator/feature).
 */
export function trackIncludesArtist(track: Track, artistName: string): boolean {
  if (!artistName || !artistName.trim()) return false;
  const targetKey = normalizeArtistKey(artistName);
  if (!targetKey) return false;

  const { all } = parseTrackArtists(track);
  for (const art of all) {
    if (normalizeArtistKey(art) === targetKey) {
      return true;
    }
  }

  const rawArtistKey = normalizeArtistKey(track.artist || '');
  if (rawArtistKey.includes(targetKey)) {
    return true;
  }

  return false;
}

export interface ArtistGroup {
  name: string;
  normalizedKey: string;
  tracks: Track[];
  leadTracks: Track[];
  collabTracks: Track[];
  albumCount: number;
  coverArt?: string | null;
  isChannelOrLabel: boolean;
}

/**
 * Groups a collection of tracks by artist cleanly:
 * - Splits unspaced slashes ("Kishore Kumar/R. D. Burman")
 * - Normalizes dashes/initials/unicode ("Sachin-Jigar" == "Sachin Jigar", "A.R. Rahman" == "A. R. Rahman")
 * - Filters junk/legal-credit noise
 * - Prevents 1-track secondary credit spam (collaborator-only entries require 2+ tracks)
 * - Flags YouTube channels / record labels so the UI can separate them from real artists
 */
export function groupTracksIntoAlbumsAwareKey(track: Track): string {
  return (track.album || '').trim().toLowerCase();
}

export function groupTracksByArtist(tracks: Track[]): ArtistGroup[] {
  const map = new Map<
    string,
    {
      name: string;
      leadTracks: Track[];
      collabTracks: Track[];
      albums: Set<string>;
      coverArt?: string | null;
    }
  >();

  // First pass: collect all known non-channel artist keys so YouTube-channel uploads can also surface featured known artists
  const knownRealArtistNames = new Map<string, string>();
  for (const track of tracks) {
    const { primary } = parseTrackArtists(track);
    const key = normalizeArtistKey(primary);
    if (key && primary !== 'Unknown Artist' && !isChannelOrLabelName(primary) && !knownRealArtistNames.has(key)) {
      knownRealArtistNames.set(key, primary);
    }
  }

  for (const track of tracks) {
    const { primary, features } = parseTrackArtists(track);

    // 1. Primary / Lead artist (skip Unknown Artist junk if track has nothing valid)
    const primaryKey = normalizeArtistKey(primary);
    if (primaryKey && primary !== 'Unknown Artist') {
      if (!map.has(primaryKey)) {
        const albums = new Set<string>();
        if (track.album) albums.add(track.album.toLowerCase());
        map.set(primaryKey, {
          name: primary,
          leadTracks: [track],
          collabTracks: [],
          albums,
          coverArt: track.cover_art || null,
        });
      } else {
        const g = map.get(primaryKey)!;
        if (!g.leadTracks.some((t) => t.id === track.id)) {
          g.leadTracks.push(track);
        }
        if (track.album) g.albums.add(track.album.toLowerCase());
        if (!g.coverArt && track.cover_art) g.coverArt = track.cover_art;
      }
    }

    // If primary was a YouTube channel / label or Unknown Artist, try matching known library artists in title
    if (primary === 'Unknown Artist' || isChannelOrLabelName(primary)) {
      const normTitle = normalizeArtistKey(track.title || '');
      if (normTitle) {
        knownRealArtistNames.forEach((_realName, realKey) => {
          if (realKey.length >= 4 && normTitle.includes(realKey)) {
            const existing = map.get(realKey);
            if (existing && !existing.leadTracks.some((t) => t.id === track.id) && !existing.collabTracks.some((t) => t.id === track.id)) {
              existing.collabTracks.push(track);
              if (!existing.coverArt && track.cover_art) existing.coverArt = track.cover_art;
            }
          }
        });
      }
    }

    // 2. Collaborators / Featured artists
    for (const feat of features) {
      const featKey = normalizeArtistKey(feat);
      if (!featKey || featKey === primaryKey) continue;

      if (!map.has(featKey)) {
        const albums = new Set<string>();
        if (track.album) albums.add(track.album.toLowerCase());
        map.set(featKey, {
          name: feat,
          leadTracks: [],
          collabTracks: [track],
          albums,
          coverArt: track.cover_art || null,
        });
      } else {
        const g = map.get(featKey)!;
        if (!g.collabTracks.some((t) => t.id === track.id) && !g.leadTracks.some((t) => t.id === track.id)) {
          g.collabTracks.push(track);
        }
        if (track.album) g.albums.add(track.album.toLowerCase());
        if (!g.coverArt && track.cover_art) g.coverArt = track.cover_art;
      }
    }
  }

  const groups: ArtistGroup[] = [];

  map.forEach((data, normalizedKey) => {
    // Do not inflate Artists view with 1-track secondary credit entries (producers, lyricists, labels)
    if (data.leadTracks.length === 0 && data.collabTracks.length < 2) {
      return;
    }

    const trackMap = new Map<string, Track>();
    data.leadTracks.forEach((t) => trackMap.set(t.id, t));
    data.collabTracks.forEach((t) => {
      if (!trackMap.has(t.id)) trackMap.set(t.id, t);
    });

    const allTracks = Array.from(trackMap.values());
    allTracks.sort((a, b) => a.title.localeCompare(b.title));

    groups.push({
      name: data.name,
      normalizedKey,
      tracks: allTracks,
      leadTracks: data.leadTracks,
      collabTracks: data.collabTracks,
      albumCount: data.albums.size || 1,
      coverArt: data.coverArt,
      isChannelOrLabel: isChannelOrLabelName(data.name),
    });
  });

  return groups.sort((a, b) => a.name.localeCompare(b.name));
}

/**
 * Finds all tracks in a collection that include an artist (lead + collab).
 */
export function getArtistTracks(tracks: Track[], artistName: string): {
  all: Track[];
  lead: Track[];
  collab: Track[];
} {
  const targetKey = normalizeArtistKey(artistName);
  if (!targetKey) {
    return { all: [], lead: [], collab: [] };
  }

  const lead: Track[] = [];
  const collab: Track[] = [];
  const seenIds = new Set<string>();

  for (const track of tracks) {
    if (seenIds.has(track.id)) continue;
    const { primary, features } = parseTrackArtists(track);
    const primaryKey = normalizeArtistKey(primary);

    if (primaryKey === targetKey) {
      seenIds.add(track.id);
      lead.push(track);
    } else if (features.some((f) => normalizeArtistKey(f) === targetKey) || trackIncludesArtist(track, artistName)) {
      seenIds.add(track.id);
      collab.push(track);
    }
  }

  lead.sort((a, b) => a.title.localeCompare(b.title));
  collab.sort((a, b) => a.title.localeCompare(b.title));

  return {
    all: [...lead, ...collab],
    lead,
    collab,
  };
}

/**
 * Returns all track IDs for an artist, suitable for creating an artist playlist.
 * Lead tracks appear first, followed by collaborations and features.
 */
export function getArtistPlaylistTrackIds(tracks: Track[], artistName: string): string[] {
  const { all } = getArtistTracks(tracks, artistName);
  return all.map((t) => t.id);
}
