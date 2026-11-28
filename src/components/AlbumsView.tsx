import React, { useEffect, useMemo, useRef, useState } from 'react';
import { motion } from 'framer-motion';
import { useVirtualizer } from '@tanstack/react-virtual';
import {
  Disc3,
  Play,
  Pause,
  ArrowLeft,
  ListPlus,
  Check,
  Search,
  ArrowUpDown,
  ListOrdered,
  FolderOpen,
  X,
} from 'lucide-react';
import { Track, ViewMode } from '../types';
import { usePlayer } from '../context/PlayerContext';
import { formatTime, getTrackColor } from '../utils/helpers';
import { TrackList } from './TrackList';
import { groupTracksIntoAlbums, AlbumGroup } from '../utils/albumUtils';

interface AlbumsViewProps {
  tracks: Track[];
  onSelectPlaylist?: (id: string | null) => void;
  onViewChange?: (view: ViewMode) => void;
}

type AlbumSortBy = 'title' | 'year_desc' | 'tracks_desc' | 'plays_desc' | 'recent_desc';
type AlbumFilterBy = 'all' | 'Album' | 'EP' | 'Single' | 'compilation';

function getColumnCount(width: number): number {
  if (width >= 1280) return 6;
  if (width >= 1024) return 5;
  if (width >= 768) return 4;
  if (width >= 640) return 3;
  return 2;
}

export const AlbumsView: React.FC<AlbumsViewProps> = ({
  tracks,
  onSelectPlaylist,
  onViewChange,
}) => {
  const {
    currentTrack,
    isPlaying,
    playTrack,
    togglePlay,
    createPlaylist,
    playlists,
    addTracksToQueue,
    openInExplorer,
    playingPlaylistId,
  } = usePlayer();

  const [selectedAlbumKey, setSelectedAlbumKey] = useState<string | null>(() => {
    if (playingPlaylistId && playingPlaylistId.startsWith('album_')) {
      return playingPlaylistId.replace('album_', '');
    }
    return null;
  });
  const [createdFeedback, setCreatedFeedback] = useState(false);
  const [albumQuery, setAlbumQuery] = useState('');
  const [sortBy, setSortBy] = useState<AlbumSortBy>('title');
  const [filterBy, setFilterBy] = useState<AlbumFilterBy>('all');
  const [contextMenu, setContextMenu] = useState<{
    x: number;
    y: number;
    album: AlbumGroup;
  } | null>(null);

  const scrollContainerRef = useRef<HTMLDivElement>(null);
  const [columnCount, setColumnCount] = useState<number>(5);

  useEffect(() => {
    const el = scrollContainerRef.current;
    if (!el) return;
    const updateCols = () => setColumnCount(getColumnCount(el.clientWidth));
    updateCols();
    const ro = new ResizeObserver(updateCols);
    ro.observe(el);
    return () => ro.disconnect();
  }, [selectedAlbumKey]);

  useEffect(() => {
    const closeMenu = () => setContextMenu(null);
    if (contextMenu) {
      window.addEventListener('click', closeMenu);
      window.addEventListener('scroll', closeMenu, true);
    }
    return () => {
      window.removeEventListener('click', closeMenu);
      window.removeEventListener('scroll', closeMenu, true);
    };
  }, [contextMenu]);

  // Group tracks into cohesive albums
  const albums = useMemo(() => groupTracksIntoAlbums(tracks), [tracks]);

  // Filter & sort albums
  const filteredAlbums = useMemo(() => {
    const q = albumQuery.trim().toLowerCase();
    const list = albums.filter((album) => {
      if (filterBy === 'compilation' && !album.isCompilation) return false;
      if (filterBy === 'Album' && (album.trackCount < 2 || album.releaseType === 'Single')) return false;
      if (filterBy === 'EP' && album.releaseType !== 'EP') return false;
      if (filterBy === 'Single' && album.releaseType !== 'Single') return false;
      if (!q) return true;
      return (
        album.name.toLowerCase().includes(q) ||
        album.artist.toLowerCase().includes(q) ||
        (album.year ? String(album.year).includes(q) : false)
      );
    });

    const sorted = [...list];
    switch (sortBy) {
      case 'year_desc':
        sorted.sort((a, b) => (b.year || 0) - (a.year || 0) || a.name.localeCompare(b.name));
        break;
      case 'tracks_desc':
        sorted.sort((a, b) => b.trackCount - a.trackCount || a.name.localeCompare(b.name));
        break;
      case 'plays_desc':
        sorted.sort((a, b) => b.playCount - a.playCount || a.name.localeCompare(b.name));
        break;
      case 'recent_desc':
        sorted.sort((a, b) => b.dateAdded - a.dateAdded || a.name.localeCompare(b.name));
        break;
      default:
        sorted.sort((a, b) => a.name.localeCompare(b.name));
        break;
    }
    return sorted;
  }, [albums, albumQuery, filterBy, sortBy]);

  // Synchronize when locate-current-track is triggered
  useEffect(() => {
    const handleLocate = (e: Event) => {
      const customEvent = e as CustomEvent<{ track: Track }>;
      const track = customEvent.detail?.track || currentTrack;
      if (!track) return;
      if (playingPlaylistId && playingPlaylistId.startsWith('album_')) {
        setSelectedAlbumKey(playingPlaylistId.replace('album_', ''));
      } else {
        const found = albums.find((a) => a.tracks.some((t) => t.id === track.id));
        if (found) setSelectedAlbumKey(found.key);
      }
    };
    window.addEventListener('locate-current-track', handleLocate);
    return () => window.removeEventListener('locate-current-track', handleLocate);
  }, [albums, currentTrack, playingPlaylistId]);

  const selectedAlbum = useMemo(() => {
    if (!selectedAlbumKey) return null;
    return albums.find((a) => a.key === selectedAlbumKey) || null;
  }, [albums, selectedAlbumKey]);

  const handleCreatePlaylist = (album: AlbumGroup) => {
    const trackIds = album.tracks.map((t) => t.id);

    // Prevent creating duplicate playlists for the exact same album
    const existing = playlists.find(
      (p) =>
        p.name.toLowerCase() === album.name.toLowerCase() &&
        p.track_ids.length === trackIds.length &&
        trackIds.every((id) => p.track_ids.includes(id))
    );

    if (existing) {
      if (onSelectPlaylist && onViewChange) {
        onSelectPlaylist(existing.id);
        onViewChange('playlist_detail');
      }
      return;
    }

    const albumColor = getTrackColor(album.name, album.artist);
    const newPl = createPlaylist(
      album.name,
      `${album.releaseType} by ${album.artist} • ${trackIds.length} tracks`,
      trackIds,
      albumColor.bg,
      album.coverArt
    );

    setCreatedFeedback(true);
    setTimeout(() => setCreatedFeedback(false), 2000);

    if (newPl?.id && onSelectPlaylist && onViewChange) {
      onSelectPlaylist(newPl.id);
      onViewChange('playlist_detail');
    }
  };

  const rowCount = Math.ceil(filteredAlbums.length / columnCount);
  const rowVirtualizer = useVirtualizer({
    count: rowCount,
    getScrollElement: () => scrollContainerRef.current,
    estimateSize: () => 270,
    overscan: 2,
  });

  // Drilled-down album detail view
  if (selectedAlbum) {
    const isThisAlbumPlaying =
      currentTrack &&
      selectedAlbum.tracks.some((t) => t.id === currentTrack.id) &&
      isPlaying;

    return (
      <div className="flex-1 flex flex-col min-h-0 overflow-hidden relative">
        <div className="p-4 sm:p-6 pb-2 flex flex-wrap items-center justify-between gap-3 shrink-0 border-b border-[#24222E]/60 bg-[#121118]/40 backdrop-blur-md z-10">
          <div className="flex items-center gap-2.5">
            <button
              onClick={() => setSelectedAlbumKey(null)}
              className="group flex items-center gap-1.5 px-3 py-1.5 rounded-xl bg-[#16151D] hover:bg-[#201E29] text-xs font-medium text-[#AAA6B2] hover:text-[#F4F2F7] border border-[#2B2936] transition-colors cursor-pointer active:scale-95 shadow-sm"
            >
              <ArrowLeft className="w-3.5 h-3.5 discord-icon discord-icon-prev" />
              <span>All Albums</span>
            </button>
            <span className="px-2 py-0.5 rounded-md text-[10px] font-semibold bg-white/[0.05] border border-white/[0.08] text-[#AAA6B2]">
              {selectedAlbum.releaseType}
            </span>
          </div>

          <div className="flex items-center gap-2">
            <button
              type="button"
              onClick={() => {
                if (isThisAlbumPlaying) {
                  togglePlay();
                } else if (selectedAlbum.tracks.length > 0) {
                  playTrack(selectedAlbum.tracks[0], selectedAlbum.tracks, `album_${selectedAlbum.key}`);
                }
              }}
              className="flex items-center gap-1.5 px-3.5 py-1.5 rounded-xl bg-[var(--accent)] hover:opacity-95 text-[var(--accent-contrast,#000000)] text-xs font-bold shadow-md transition-all active:scale-95 cursor-pointer"
            >
              {isThisAlbumPlaying ? (
                <>
                  <Pause className="w-3.5 h-3.5 fill-current" />
                  <span>Pause Album</span>
                </>
              ) : (
                <>
                  <Play className="w-3.5 h-3.5 fill-current ml-0.5" />
                  <span>Play Album</span>
                </>
              )}
            </button>

            <button
              type="button"
              onClick={() => addTracksToQueue(selectedAlbum.tracks)}
              className="flex items-center gap-1.5 px-3 py-1.5 rounded-xl bg-[#1E1D27] hover:bg-[#282635] text-[#F4F2F7] border border-[#2D2B3B] text-xs font-semibold shadow-sm transition-all active:scale-95 cursor-pointer"
              title="Add album to queue"
            >
              <ListOrdered className="w-3.5 h-3.5 text-[var(--accent)]" />
              <span>Queue</span>
            </button>

            <button
              type="button"
              onClick={() => handleCreatePlaylist(selectedAlbum)}
              className="flex items-center gap-1.5 px-3 py-1.5 rounded-xl bg-[#1E1D27] hover:bg-[#282635] text-[#F4F2F7] hover:text-[var(--accent)] border border-[#2D2B3B] hover:border-[var(--accent-border)] text-xs font-semibold shadow-sm transition-all active:scale-95 cursor-pointer"
              title="Save this album into your playlists"
            >
              {createdFeedback ? (
                <>
                  <Check className="w-3.5 h-3.5 text-[var(--accent)]" />
                  <span className="text-[var(--accent)]">Playlist Saved!</span>
                </>
              ) : (
                <>
                  <ListPlus className="w-3.5 h-3.5 text-[var(--accent)]" />
                  <span>Save as Playlist</span>
                </>
              )}
            </button>
          </div>
        </div>

        <TrackList
          tracks={selectedAlbum.tracks}
          title={selectedAlbum.name}
          subtitle={`${selectedAlbum.artist}${selectedAlbum.year ? ` • ${selectedAlbum.year}` : ''} • ${selectedAlbum.tracks.length} tracks • ${formatTime(selectedAlbum.totalDuration)}${
            selectedAlbum.isCompilation ? ' • Compilation' : ''
          }`}
          coverArt={selectedAlbum.coverArt || undefined}
          playlistId={`album_${selectedAlbum.key}`}
        />
      </div>
    );
  }

  return (
    <div ref={scrollContainerRef} className="flex-1 overflow-y-auto p-6 md:p-8 select-none relative">
      {/* Header + Filter & Sort Controls */}
      <div className="flex flex-col lg:flex-row lg:items-end justify-between gap-4 mb-6 pb-4 border-b border-white/[0.06]">
        <div>
          <h1 className="text-2xl md:text-3xl font-extrabold text-[#F4F2F7] tracking-tight">
            Albums
          </h1>
          <p className="text-xs text-[#777381] mt-0.5">
            {filteredAlbums.length} of {albums.length} {albums.length === 1 ? 'album' : 'albums'} • {tracks.length}{' '}
            {tracks.length === 1 ? 'song' : 'songs'}
          </p>
        </div>

        <div className="flex flex-wrap items-center gap-2">
          {/* Album Quick Filter */}
          <div className="relative flex items-center bg-[#13111A]/80 border border-white/[0.07] rounded-xl px-2.5 h-8">
            <Search className="w-3.5 h-3.5 text-[#777381] mr-2 shrink-0" />
            <input
              type="text"
              value={albumQuery}
              onChange={(e) => setAlbumQuery(e.target.value)}
              placeholder="Filter albums or years..."
              className="bg-transparent text-xs text-[#F4F2F7] placeholder-[#65616F] outline-none w-36 sm:w-44"
            />
            {albumQuery && (
              <button
                type="button"
                onClick={() => setAlbumQuery('')}
                className="text-[#777381] hover:text-[#F4F2F7] ml-1 cursor-pointer"
                aria-label="Clear album filter"
              >
                <X className="w-3 h-3" />
              </button>
            )}
          </div>

          {/* Type Filter Pills */}
          <div className="flex items-center gap-0.5 bg-[#13111A]/80 border border-white/[0.07] p-0.5 rounded-xl">
            {(
              [
                { id: 'all', label: 'All' },
                { id: 'Album', label: 'Albums' },
                { id: 'EP', label: 'EPs' },
                { id: 'Single', label: 'Singles' },
                { id: 'compilation', label: 'Compilations' },
              ] as const
            ).map((opt) => (
              <button
                key={opt.id}
                type="button"
                onClick={() => setFilterBy(opt.id)}
                className={`px-2.5 py-1 rounded-lg text-[11px] font-medium transition-colors cursor-pointer ${
                  filterBy === opt.id
                    ? 'bg-[var(--accent)] text-[var(--accent-contrast,#000000)] font-bold'
                    : 'text-[#8E8A98] hover:text-[#F4F2F7]'
                }`}
              >
                {opt.label}
              </button>
            ))}
          </div>

          {/* Sort Dropdown */}
          <div className="flex items-center gap-1.5 bg-[#13111A]/80 border border-white/[0.07] rounded-xl px-2.5 h-8">
            <ArrowUpDown className="w-3.5 h-3.5 text-[#777381]" />
            <select
              value={sortBy}
              onChange={(e) => setSortBy(e.target.value as AlbumSortBy)}
              className="bg-transparent text-xs text-[#F4F2F7] outline-none cursor-pointer"
              aria-label="Sort albums"
            >
              <option value="title" className="bg-[#16151E]">Title (A–Z)</option>
              <option value="year_desc" className="bg-[#16151E]">Release Year</option>
              <option value="tracks_desc" className="bg-[#16151E]">Most Tracks</option>
              <option value="plays_desc" className="bg-[#16151E]">Most Played</option>
              <option value="recent_desc" className="bg-[#16151E]">Recently Added</option>
            </select>
          </div>
        </div>
      </div>

      {filteredAlbums.length === 0 ? (
        <div className="py-20 text-center text-[#65616F]">
          <Disc3 className="w-12 h-12 mx-auto mb-3 text-[#4B4854] animate-pulse" />
          <p className="text-xs font-medium text-[#9A96A5]">No albums found</p>
          <p className="text-[11px] text-[#65616F] mt-1">
            {albums.length === 0
              ? 'Scan a folder with audio files to see your albums here.'
              : 'Try adjusting your album search or type filter.'}
          </p>
        </div>
      ) : (
        <div
          style={{
            height: `${rowVirtualizer.getTotalSize()}px`,
            width: '100%',
            position: 'relative',
          }}
        >
          {rowVirtualizer.getVirtualItems().map((virtualRow) => {
            const startIndex = virtualRow.index * columnCount;
            const rowAlbums = filteredAlbums.slice(startIndex, startIndex + columnCount);

            return (
              <div
                key={virtualRow.key}
                data-index={virtualRow.index}
                ref={rowVirtualizer.measureElement}
                style={{
                  position: 'absolute',
                  top: 0,
                  left: 0,
                  width: '100%',
                  transform: `translateY(${virtualRow.start}px)`,
                }}
                className="grid grid-cols-2 sm:grid-cols-3 md:grid-cols-4 lg:grid-cols-5 xl:grid-cols-6 gap-4 pb-4"
              >
                {rowAlbums.map((album) => {
                  const isThisAlbumPlaying =
                    currentTrack &&
                    album.tracks.some((t) => t.id === currentTrack.id) &&
                    isPlaying;
                  const albumColor = getTrackColor(album.name, album.artist);

                  return (
                    <motion.div
                      key={album.key}
                      whileHover={{ y: -5, scale: 1.01 }}
                      transition={{ duration: 0.2, ease: [0.32, 0.72, 0, 1] }}
                      onClick={() => setSelectedAlbumKey(album.key)}
                      onContextMenu={(e) => {
                        e.preventDefault();
                        setContextMenu({
                          x: Math.min(e.clientX, window.innerWidth - 220),
                          y: Math.min(e.clientY, window.innerHeight - 200),
                          album,
                        });
                      }}
                      className="group relative p-3.5 rounded-2xl bg-[#141419]/75 hover:bg-[#1A1A22]/95 border border-white/[0.06] hover:border-white/[0.15] shadow-[0_4px_20px_rgba(0,0,0,0.35)] hover:shadow-[inset_0_1px_0_rgba(255,255,255,0.08),0_14px_32px_rgba(0,0,0,0.55)] backdrop-blur-xl transition-[background-color,border-color,box-shadow,transform] duration-200 ease-[cubic-bezier(0.23,1,0.32,1)] cursor-pointer flex flex-col gap-3"
                    >
                      {/* Album Cover Art Tile */}
                      <div className="w-full aspect-square rounded-xl overflow-hidden bg-[#141419] ring-1 ring-inset ring-white/[0.08] relative shadow-lg">
                        {album.coverArt ? (
                          <img
                            src={album.coverArt}
                            alt={album.name}
                            loading="lazy"
                            className="w-full h-full object-cover transition-transform duration-500 group-hover:scale-108"
                          />
                        ) : (
                          <div
                            className="w-full h-full flex flex-col items-center justify-center p-3 text-center"
                            style={{ background: albumColor.bg, color: albumColor.text }}
                          >
                            <Disc3 className="w-10 h-10 mb-1 opacity-70" />
                            <span className="text-[10px] font-bold line-clamp-2">{album.name}</span>
                          </div>
                        )}

                        {/* Release Type Pill */}
                        {album.releaseType !== 'Album' && (
                          <span className="absolute top-2 left-2 px-1.5 py-0.5 rounded-md bg-black/65 backdrop-blur-md border border-white/10 text-[9px] font-bold uppercase tracking-wider text-white/90">
                            {album.releaseType}
                          </span>
                        )}

                        {/* Floating Action Buttons on Hover */}
                        <div className="absolute inset-0 bg-gradient-to-t from-black/70 via-black/30 to-transparent opacity-0 group-hover:opacity-100 flex items-center justify-center gap-3 transition-opacity duration-200 backdrop-blur-[2px]">
                          <button
                            type="button"
                            onClick={(e) => {
                              e.stopPropagation();
                              if (isThisAlbumPlaying) {
                                togglePlay();
                              } else if (album.tracks.length > 0) {
                                playTrack(album.tracks[0], album.tracks, `album_${album.key}`);
                              }
                            }}
                            className="w-11 h-11 rounded-full bg-[var(--accent)] hover:opacity-95 text-[var(--accent-contrast,#000000)] shadow-[0_4px_20px_var(--accent-glow)] flex items-center justify-center transition-transform hover:scale-110 active:scale-95 cursor-pointer"
                            title={isThisAlbumPlaying ? 'Pause Album' : 'Play Album'}
                            aria-label={isThisAlbumPlaying ? 'Pause Album' : 'Play Album'}
                          >
                            {isThisAlbumPlaying ? (
                              <Pause className="w-4 h-4 fill-current discord-icon discord-icon-pop" />
                            ) : (
                              <Play className="w-4 h-4 fill-current ml-0.5 discord-icon discord-icon-pop" />
                            )}
                          </button>

                          <button
                            type="button"
                            onClick={(e) => {
                              e.stopPropagation();
                              handleCreatePlaylist(album);
                            }}
                            className="w-9 h-9 rounded-full bg-[#16151E]/90 hover:bg-[var(--accent)] text-[#AAA6B2] hover:text-[var(--accent-contrast,#000000)] border border-white/[0.12] hover:border-[var(--accent)] shadow-xl flex items-center justify-center transition-all hover:scale-110 active:scale-95 cursor-pointer"
                            title={`Save "${album.name}" as a playlist`}
                            aria-label={`Save "${album.name}" as a playlist`}
                          >
                            <ListPlus className="w-4 h-4" />
                          </button>
                        </div>
                      </div>

                      {/* Album Info */}
                      <div className="min-w-0">
                        <h3 className="text-xs font-bold text-[#F4F2F7] group-hover:text-[var(--accent)] truncate transition-colors">
                          {album.name}
                        </h3>
                        <p className="text-[11px] text-[#9A96A5] truncate mt-0.5">{album.artist}</p>
                        <div className="flex items-center gap-1.5 mt-1">
                          <span className="text-[10px] text-[#65616F] font-mono">
                            {album.tracks.length} track{album.tracks.length === 1 ? '' : 's'}
                          </span>
                          {album.year && (
                            <>
                              <span className="text-[10px] text-[#44414D]">•</span>
                              <span className="text-[10px] text-[#65616F] font-mono">{album.year}</span>
                            </>
                          )}
                          {album.isCompilation && (
                            <span className="text-[9px] font-semibold text-[var(--accent)] bg-[var(--accent-muted)] border border-[var(--accent-border)] px-1.5 py-0.2 rounded">
                              Compilation
                            </span>
                          )}
                        </div>
                      </div>
                    </motion.div>
                  );
                })}
              </div>
            );
          })}
        </div>
      )}

      {/* Right-Click Context Menu for Album Cards */}
      {contextMenu && (
        <div
          style={{ top: contextMenu.y, left: contextMenu.x }}
          onClick={(e) => e.stopPropagation()}
          className="fixed z-50 w-52 p-1.5 rounded-xl bg-[#16151E]/95 backdrop-blur-2xl border border-white/[0.1] shadow-2xl text-xs space-y-0.5"
        >
          <button
            type="button"
            onClick={() => {
              if (contextMenu.album.tracks.length > 0) {
                playTrack(
                  contextMenu.album.tracks[0],
                  contextMenu.album.tracks,
                  `album_${contextMenu.album.key}`
                );
              }
              setContextMenu(null);
            }}
            className="w-full px-2.5 py-2 rounded-lg text-left text-[#F4F2F7] hover:bg-[var(--accent-muted)] hover:text-[var(--accent)] flex items-center gap-2 cursor-pointer"
          >
            <Play className="w-3.5 h-3.5" />
            <span>Play Album</span>
          </button>
          <button
            type="button"
            onClick={() => {
              addTracksToQueue(contextMenu.album.tracks);
              setContextMenu(null);
            }}
            className="w-full px-2.5 py-2 rounded-lg text-left text-[#F4F2F7] hover:bg-white/[0.06] flex items-center gap-2 cursor-pointer"
          >
            <ListOrdered className="w-3.5 h-3.5 text-[var(--accent)]" />
            <span>Add Album to Queue</span>
          </button>
          <button
            type="button"
            onClick={() => {
              handleCreatePlaylist(contextMenu.album);
              setContextMenu(null);
            }}
            className="w-full px-2.5 py-2 rounded-lg text-left text-[#F4F2F7] hover:bg-white/[0.06] flex items-center gap-2 cursor-pointer"
          >
            <ListPlus className="w-3.5 h-3.5 text-[var(--accent)]" />
            <span>Save as Playlist</span>
          </button>
          {contextMenu.album.tracks[0]?.file_path && (
            <button
              type="button"
              onClick={() => {
                openInExplorer(contextMenu.album.tracks[0].file_path);
                setContextMenu(null);
              }}
              className="w-full px-2.5 py-2 rounded-lg text-left text-[#AAA6B2] hover:bg-white/[0.06] hover:text-[#F4F2F7] flex items-center gap-2 cursor-pointer"
            >
              <FolderOpen className="w-3.5 h-3.5" />
              <span>Open in Explorer</span>
            </button>
          )}
        </div>
      )}
    </div>
  );
};
