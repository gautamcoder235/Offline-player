import React, { useEffect, useMemo, useRef, useState } from 'react';
import {
  Search,
  Play,
  Pause,
  Disc3,
  Mic2,
  ListMusic,
  Sliders,
  Radio,
  Sparkles,
  Moon,
  PictureInPicture2,
  RefreshCw,
  Maximize2,
  CornerDownLeft,
} from 'lucide-react';
import { usePlayer } from '../context/PlayerContext';
import { ViewMode } from '../types';
import { groupTracksIntoAlbums } from '../utils/albumUtils';
import { groupTracksByArtist } from '../utils/artistUtils';

interface CommandPaletteProps {
  onNavigateView: (view: ViewMode) => void;
  onSelectPlaylist: (id: string | null) => void;
  onOpenEqualizer: () => void;
  onOpenTheater: () => void;
  onToggleQueue: () => void;
}

interface PaletteItem {
  id: string;
  category: 'Actions' | 'Tracks' | 'Albums' | 'Artists' | 'Playlists';
  title: string;
  subtitle: string;
  shortcut?: string;
  icon: React.ReactNode;
  cover?: string | null;
  onSelect: () => void;
}

export const CommandPalette: React.FC<CommandPaletteProps> = ({
  onNavigateView,
  onSelectPlaylist,
  onOpenEqualizer,
  onOpenTheater,
  onToggleQueue,
}) => {
  const {
    tracks,
    playlists,
    currentTrack,
    isPlaying,
    togglePlay,
    playTrack,
    toggleMiniPlayer,
    themeAppearance,
    setThemeAppearance,
    setSleepTimer,
    refreshLibrary,
    coverMap,
  } = usePlayer();

  const [isOpen, setIsOpen] = useState(false);
  const [query, setQuery] = useState('');
  const [activeIndex, setActiveIndex] = useState(0);
  const inputRef = useRef<HTMLInputElement>(null);
  const listRef = useRef<HTMLDivElement>(null);

  useEffect(() => {
    const handleOpen = () => {
      setIsOpen(true);
      setQuery('');
      setActiveIndex(0);
      requestAnimationFrame(() => {
        inputRef.current?.focus();
      });
    };
    window.addEventListener('open-command-palette', handleOpen);
    return () => window.removeEventListener('open-command-palette', handleOpen);
  }, []);

  useEffect(() => {
    if (!isOpen) return;
    const handleEscape = (e: KeyboardEvent) => {
      if (e.key === 'Escape') {
        e.preventDefault();
        setIsOpen(false);
      }
    };
    window.addEventListener('keydown', handleEscape);
    return () => window.removeEventListener('keydown', handleEscape);
  }, [isOpen]);

  const albums = useMemo(() => (isOpen ? groupTracksIntoAlbums(tracks) : []), [isOpen, tracks]);
  const artists = useMemo(() => (isOpen ? groupTracksByArtist(tracks) : []), [isOpen, tracks]);

  const items: PaletteItem[] = useMemo(() => {
    if (!isOpen) return [];
    const q = query.trim().toLowerCase();
    const results: PaletteItem[] = [];

    const actions: PaletteItem[] = [
      {
        id: 'act-play',
        category: 'Actions',
        title: isPlaying ? 'Pause Playback' : 'Resume Playback',
        subtitle: currentTrack ? `${currentTrack.title} — ${currentTrack.artist}` : 'Play music',
        shortcut: 'Space',
        icon: isPlaying ? <Pause className="w-4 h-4 text-[var(--accent)]" /> : <Play className="w-4 h-4 text-[var(--accent)]" />,
        onSelect: () => togglePlay(),
      },
      {
        id: 'act-theater',
        category: 'Actions',
        title: 'Open Now Playing Theater',
        subtitle: 'Full-screen album artwork & karaoke lyrics split view',
        icon: <Maximize2 className="w-4 h-4 text-[var(--accent)]" />,
        onSelect: () => onOpenTheater(),
      },
      {
        id: 'act-lyrics',
        category: 'Actions',
        title: 'Go to Live Karaoke Lyrics',
        subtitle: 'View word-by-word synchronized lyrics',
        icon: <Mic2 className="w-4 h-4 text-[#94A3B8]" />,
        onSelect: () => onNavigateView('lyrics'),
      },
      {
        id: 'act-mini',
        category: 'Actions',
        title: 'Toggle Floating Mini Player',
        subtitle: 'Switch compact always-on-top player window',
        shortcut: 'Ctrl+M',
        icon: <PictureInPicture2 className="w-4 h-4 text-[#94A3B8]" />,
        onSelect: () => toggleMiniPlayer(),
      },
      {
        id: 'act-queue',
        category: 'Actions',
        title: 'Toggle Play Queue Drawer',
        subtitle: 'View or reorder upcoming tracks',
        icon: <ListMusic className="w-4 h-4 text-[#94A3B8]" />,
        onSelect: () => onToggleQueue(),
      },
      {
        id: 'act-theme',
        category: 'Actions',
        title: `Switch Appearance to ${themeAppearance === 'aura_glass' ? 'Studio Dark' : 'Aura Glass'}`,
        subtitle: 'Toggle translucent adaptive ambient surfaces',
        icon: <Sparkles className="w-4 h-4 text-[var(--accent)]" />,
        onSelect: () => setThemeAppearance(themeAppearance === 'aura_glass' ? 'default' : 'aura_glass'),
      },
      {
        id: 'act-eq',
        category: 'Actions',
        title: 'Open 5-Band Equalizer',
        subtitle: 'Adjust frequency response curves and presets',
        icon: <Sliders className="w-4 h-4 text-[#94A3B8]" />,
        onSelect: () => onOpenEqualizer(),
      },
      {
        id: 'act-vis',
        category: 'Actions',
        title: 'Open Audio Visualizer',
        subtitle: '60 FPS reactive particle orb & spectrum analyzer',
        icon: <Radio className="w-4 h-4 text-[#94A3B8]" />,
        onSelect: () => onNavigateView('visualizer'),
      },
      {
        id: 'act-sleep-15',
        category: 'Actions',
        title: 'Set Sleep Timer: 15 Minutes',
        subtitle: 'Gradual volume fade-out before pausing',
        icon: <Moon className="w-4 h-4 text-[#E5B869]" />,
        onSelect: () => setSleepTimer(15),
      },
      {
        id: 'act-sleep-30',
        category: 'Actions',
        title: 'Set Sleep Timer: 30 Minutes',
        subtitle: 'Gradual volume fade-out before pausing',
        icon: <Moon className="w-4 h-4 text-[#E5B869]" />,
        onSelect: () => setSleepTimer(30),
      },
      {
        id: 'act-rescan',
        category: 'Actions',
        title: 'Rescan Music Library',
        subtitle: 'Refresh metadata and scan configured folders',
        icon: <RefreshCw className="w-4 h-4 text-[#94A3B8]" />,
        onSelect: () => refreshLibrary(),
      },
    ];

    const matchingActions = q
      ? actions.filter(
          (a) => a.title.toLowerCase().includes(q) || a.subtitle.toLowerCase().includes(q)
        )
      : actions.slice(0, 6);
    results.push(...matchingActions);

    if (q.length >= 1) {
      const matchingTracks = tracks
        .filter(
          (t) =>
            t.title.toLowerCase().includes(q) ||
            t.artist.toLowerCase().includes(q) ||
            t.album.toLowerCase().includes(q)
        )
        .slice(0, 7);

      for (const t of matchingTracks) {
        results.push({
          id: `trk-${t.id}`,
          category: 'Tracks',
          title: t.title,
          subtitle: `${t.artist} • ${t.duration_str}`,
          cover: coverMap[t.id] || t.cover_art,
          icon: <Play className="w-3.5 h-3.5 text-[var(--accent)]" />,
          onSelect: () => playTrack(t, tracks),
        });
      }

      const matchingAlbums = albums
        .filter((a) => a.name.toLowerCase().includes(q) || a.artist.toLowerCase().includes(q))
        .slice(0, 4);
      for (const alb of matchingAlbums) {
        results.push({
          id: `alb-${alb.key}`,
          category: 'Albums',
          title: alb.name,
          subtitle: `${alb.artist} • ${alb.trackCount} tracks`,
          cover: alb.coverArt,
          icon: <Disc3 className="w-4 h-4 text-[#94A3B8]" />,
          onSelect: () => {
            if (alb.tracks.length > 0) {
              playTrack(alb.tracks[0], alb.tracks, `album_${alb.key}`);
            }
          },
        });
      }

      const matchingArtists = artists
        .filter((ar) => ar.name.toLowerCase().includes(q))
        .slice(0, 4);
      for (const ar of matchingArtists) {
        results.push({
          id: `art-${ar.normalizedKey}`,
          category: 'Artists',
          title: ar.name,
          subtitle: `${ar.tracks.length} songs`,
          cover: ar.coverArt,
          icon: <Mic2 className="w-4 h-4 text-[#94A3B8]" />,
          onSelect: () => {
            if (ar.tracks.length > 0) {
              playTrack(ar.tracks[0], ar.tracks, `artist_${ar.normalizedKey}`);
            }
          },
        });
      }

      const matchingPlaylists = playlists
        .filter((p) => p.name.toLowerCase().includes(q))
        .slice(0, 4);
      for (const pl of matchingPlaylists) {
        results.push({
          id: `pl-${pl.id}`,
          category: 'Playlists',
          title: pl.name,
          subtitle: `${pl.track_ids.length} tracks`,
          cover: pl.cover_art,
          icon: <ListMusic className="w-4 h-4 text-[var(--accent)]" />,
          onSelect: () => {
            onSelectPlaylist(pl.id);
            onNavigateView('playlist_detail');
          },
        });
      }
    }

    return results;
  }, [
    isOpen,
    query,
    isPlaying,
    currentTrack,
    tracks,
    albums,
    artists,
    playlists,
    themeAppearance,
    coverMap,
    togglePlay,
    playTrack,
    toggleMiniPlayer,
    setThemeAppearance,
    setSleepTimer,
    refreshLibrary,
    onNavigateView,
    onSelectPlaylist,
    onOpenEqualizer,
    onOpenTheater,
    onToggleQueue,
  ]);

  useEffect(() => {
    setActiveIndex(0);
  }, [query]);

  useEffect(() => {
    if (!isOpen || !listRef.current) return;
    const activeEl = listRef.current.querySelector(`[data-palette-idx="${activeIndex}"]`) as HTMLElement | null;
    activeEl?.scrollIntoView({ block: 'nearest' });
  }, [activeIndex, isOpen]);

  if (!isOpen) return null;

  const executeItem = (item: PaletteItem) => {
    setIsOpen(false);
    item.onSelect();
  };

  return (
    <div
      className="fixed inset-0 z-[70] bg-black/45 backdrop-blur-[3px] flex items-start justify-center pt-[14vh] px-4 select-none"
      onClick={() => setIsOpen(false)}
    >
      <div
        className="w-full max-w-xl rounded-2xl bg-[#121218]/95 backdrop-blur-3xl border border-white/[0.1] shadow-[inset_0_1px_0_rgba(255,255,255,0.08),0_24px_64px_rgba(0,0,0,0.8)] overflow-hidden"
        onClick={(e) => e.stopPropagation()}
      >
        {/* Search Input */}
        <div className="flex items-center gap-3 px-4 h-12 border-b border-white/[0.07]">
          <Search className="w-4 h-4 text-[var(--accent)] shrink-0" />
          <input
            ref={inputRef}
            type="text"
            value={query}
            onChange={(e) => setQuery(e.target.value)}
            onKeyDown={(e) => {
              if (e.key === 'ArrowDown') {
                e.preventDefault();
                setActiveIndex((prev) => (items.length > 0 ? (prev + 1) % items.length : 0));
              } else if (e.key === 'ArrowUp') {
                e.preventDefault();
                setActiveIndex((prev) =>
                  items.length > 0 ? (prev - 1 + items.length) % items.length : 0
                );
              } else if (e.key === 'Enter' && items[activeIndex]) {
                e.preventDefault();
                executeItem(items[activeIndex]);
              }
            }}
            placeholder="Play a song, jump to album/artist, or run an action..."
            className="flex-1 bg-transparent text-xs sm:text-sm text-[#F8FAFC] placeholder-[#64748B] outline-none"
          />
          <kbd className="text-[10px] font-mono text-[#64748B] bg-white/[0.04] border border-white/[0.08] px-1.5 py-0.5 rounded">
            Esc
          </kbd>
        </div>

        {/* Results */}
        <div ref={listRef} className="max-h-[52vh] overflow-y-auto p-2 space-y-0.5">
          {items.length === 0 ? (
            <div className="py-10 text-center text-xs text-[#64748B]">
              No matching tracks, albums, artists, or actions.
            </div>
          ) : (
            items.map((item, idx) => {
              const isActive = idx === activeIndex;
              const prevCategory = idx > 0 ? items[idx - 1].category : null;
              const showHeader = item.category !== prevCategory;

              return (
                <React.Fragment key={item.id}>
                  {showHeader && (
                    <div className="px-2.5 pt-2 pb-1 text-[10px] font-bold uppercase tracking-wider text-[#64748B]">
                      {item.category}
                    </div>
                  )}
                  <button
                    type="button"
                    data-palette-idx={idx}
                    onMouseEnter={() => setActiveIndex(idx)}
                    onClick={() => executeItem(item)}
                    className={`w-full flex items-center gap-3 px-2.5 py-2 rounded-xl text-left transition-colors duration-75 cursor-pointer ${
                      isActive
                        ? 'bg-white/[0.08] text-[#F8FAFC] shadow-[inset_0_1px_0_rgba(255,255,255,0.06)]'
                        : 'text-[#94A3B8] hover:bg-white/[0.04]'
                    }`}
                  >
                    <div className="w-8 h-8 rounded-lg overflow-hidden bg-[#181820] border border-white/[0.08] flex items-center justify-center shrink-0">
                      {item.cover ? (
                        <img src={item.cover} alt="" className="w-full h-full object-cover" />
                      ) : (
                        item.icon
                      )}
                    </div>
                    <div className="flex-1 min-w-0">
                      <div className="text-xs font-semibold text-[#F8FAFC] truncate">{item.title}</div>
                      <div className="text-[11px] text-[#64748B] truncate tabular-nums">{item.subtitle}</div>
                    </div>
                    {item.shortcut ? (
                      <kbd className="text-[10px] font-mono text-[#94A3B8] bg-white/[0.05] border border-white/[0.08] px-1.5 py-0.5 rounded shrink-0">
                        {item.shortcut}
                      </kbd>
                    ) : isActive ? (
                      <CornerDownLeft className="w-3.5 h-3.5 text-[var(--accent)] shrink-0" />
                    ) : null}
                  </button>
                </React.Fragment>
              );
            })
          )}
        </div>
      </div>
    </div>
  );
};
