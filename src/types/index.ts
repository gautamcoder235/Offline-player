export interface Track {
  id: string;
  file_path: string;
  title: string;
  artist: string;
  album: string;
  album_artist?: string | null;
  file_format?: string | null;
  date_added?: number | null;
  last_played?: number | null;
  duration: number;
  duration_str: string;
  year?: number | null;
  bitrate?: number | null;
  size_bytes: number;
  cover_art?: string | null;
  stream_url: string;
  preview_url?: string | null;
  is_online?: boolean;
  playCount?: number;
  lyrics?: string | null;
  matchingLyricSnippet?: string | null;
  replay_gain?: number | null;
  queueId?: string;
  track_number?: number | null;
  disc_number?: number | null;
  genre?: string | null;
  stats?: import('../utils/affinityEngine').TrackListeningStats;
}

export type RepeatMode = 'off' | 'all' | 'one';

export type ThemeAppearance = 'default' | 'aura_glass';

export interface LiquidGlassSettings {
  glossyButtons: boolean;
  borderRadius: number;
  frost: number;
  blur: number;
  refraction: number;
  bezelDepth: number;
  dispersion: number;
}

export type AccentColor = 'emerald' | 'gold' | 'slate' | 'cyan';

export type ViewMode =
  | 'songs'
  | 'albums'
  | 'artists'
  | 'top_tracks'
  | 'playlists'
  | 'playlist_detail'
  | 'liked'
  | 'download'
  | 'lyrics'
  | 'visualizer'
  | 'settings'
  | 'online_search';

export interface OnlineSearchResult {
  track_name: string;
  artist_name: string;
  album_name: string;
  preview_url: string | null;
  artwork_url: string | null;
  duration_ms: number;
  track_url: string | null;
}

export interface M3UTrackEntry {
  duration: number;
  title: string;
  artist?: string;
  path: string;
}

export interface M3UPlaylist {
  name?: string;
  entries: M3UTrackEntry[];
}

export interface Playlist {
  id: string;
  name: string;
  description?: string;
  track_ids: string[];
  createdAt: number;
  coverColor?: string;
  cover_art?: string;
}

export interface EqualizerPreset {
  name: string;
  gains: [number, number, number, number, number]; // 60Hz, 250Hz, 1kHz, 4kHz, 14kHz
}

export interface LyricWord {
  time: number; // word start time in seconds
  endTime?: number; // word end time in seconds
  text: string;
}

export interface LyricLine {
  time: number; // in seconds
  text: string;
  words?: LyricWord[];
}

export interface ParsedLyrics {
  isSynced: boolean;
  lines: LyricLine[];
  rawText: string;
  source: string;
}

export interface AppSettings {
  music_directories: string[];
  download_directory: string;
  volume: number;
  equalizer_preset: string;
  crossfade_duration?: number;
}

export interface DownloadLogEvent {
  type: string;
  message?: string;
  percent?: number;
  track?: string;
  title?: string;
  artist?: string;
  album?: string;
  file_path?: string;
  status?: string;
  total?: number;
  current?: number;
  succeeded?: number;
  failed?: number;
  tracks?: Array<{ title: string; artists: string[]; album: string }>;
  playlist_name?: string | null;
  is_collection?: boolean;
}

export interface SmartPlaybackSettings {
  enabled: boolean;
  auto_pause: boolean;
  auto_resume: boolean;
  resume_delay_ms: number;
  min_audio_duration_ms: number;
  activity_threshold: number;
  excluded_applications: string[];
}

export interface AudioSessionInfo {
  session_id: string;
  pid: number;
  process_name: string;
  display_name: string;
  state: string;
  peak_level: number;
  is_producing_audio: boolean;
  is_excluded: boolean;
  is_self: boolean;
}

export interface SmartPlaybackStatus {
  enabled: boolean;
  is_monitoring: boolean;
  is_external_audio_active: boolean;
  current_state: string;
  is_paused_by_external_audio: boolean;
  interrupting_app: string | null;
  resume_countdown_ms: number | null;
  active_sessions: AudioSessionInfo[];
}
