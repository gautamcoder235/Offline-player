import React, { useEffect, useMemo, useRef, useState } from 'react';
import { motion } from 'framer-motion';
import { useVirtualizer } from '@tanstack/react-virtual';
import {
  Mic2,
  Play,
  Pause,
  ArrowLeft,
  ListPlus,
  Check,
  Search,
  ArrowUpDown,
  ListOrdered,
  X,
} from 'lucide-react';
import { Track, ViewMode } from '../types';
import { usePlayer } from '../context/PlayerContext';
import { getTrackColor } from '../utils/helpers';
import { TrackList } from './TrackList';
import { groupTracksByArtist, ArtistGroup } from '../utils/artistUtils';

interface ArtistsViewProps {
  tracks: Track[];
  onSelectPlaylist?: (id: string | null) => void;
  onViewChange?: (view: ViewMode) => void;
}

type ArtistSortBy = 'name' | 'tracks_desc' | 'albums_desc';
type ArtistCategoryFilter = 'artists' | 'multi' | 'channels' | 'all';

function getColumnCount(width: number): number {
  if (width >= 1280) return 6;
  if (width >= 1024) return 5;
  if (width >= 768) return 4;
  if (width >= 640) return 3;
  return 2;
}

export const ArtistsView: React.FC<ArtistsViewProps> = ({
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
    playingPlaylistId,
  } = usePlayer();

  const [selectedArtistKey, setSelectedArtistKey] = useState<string | null>(() => {
    if (playingPlaylistId && playingPlaylistId.startsWith('artist_')) {
      return playingPlaylistId.replace('artist_', '');
    }
    return null;
  });
  const [filterTab, setFilterTab] = useState<'all' | 'lead' | 'collab'>('all');
  const [createdFeedback, setCreatedFeedback] = useState(false);

  const [artistQuery, setArtistQuery] = useState('');
  const [sortBy, setSortBy] = useState<ArtistSortBy>('tracks_desc');
  const [categoryFilter, setCategoryFilter] = useState<ArtistCategoryFilter>('artists');
  const [contextMenu, setContextMenu] = useState<{
    x: number;
    y: number;
    artist: ArtistGroup;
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
  }, [selectedArtistKey]);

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

  // Group tracks by artist name using normalized parsing & collaboration extraction
  const artists = useMemo(() => groupTracksByArtist(tracks), [tracks]);

  const filteredArtists = useMemo(() => {
    const q = artistQuery.trim().toLowerCase();
    const list = artists.filter((artist) => {
      if (categoryFilter === 'artists' && artist.isChannelOrLabel) return false;
      if (categoryFilter === 'multi' && (artist.isChannelOrLabel || artist.tracks.length < 2)) {
        return false;
      }
      if (categoryFilter === 'channels' && !artist.isChannelOrLabel) return false;

      if (!q) return true;
      return artist.name.toLowerCase().includes(q);
    });

    const sorted = [...list];
    switch (sortBy) {
      case 'tracks_desc':
        sorted.sort((a, b) => b.tracks.length - a.tracks.length || a.name.localeCompare(b.name));
        break;
      case 'albums_desc':
        sorted.sort((a, b) => b.albumCount - a.albumCount || b.tracks.length - a.tracks.length);
        break;
      default:
        sorted.sort((a, b) => a.name.localeCompare(b.name));
        break;
    }
    return sorted;
  }, [artists, artistQuery, categoryFilter, sortBy]);

  // Synchronize when locate-current-track is triggered
  useEffect(() => {
    const handleLocate = (e: Event) => {
      const customEvent = e as CustomEvent<{ track: Track }>;
      const track = customEvent.detail?.track || currentTrack;
      if (!track) return;
      if (playingPlaylistId && playingPlaylistId.startsWith('artist_')) {
        setSelectedArtistKey(playingPlaylistId.replace('artist_', ''));
      } else if (track.artist) {
        const found = artists.find(
          (a) =>
            a.tracks.some((t) => t.id === track.id) ||
            a.name.toLowerCase() === track.artist.toLowerCase() ||
            a.normalizedKey === track.artist.toLowerCase()
        );
        if (found) setSelectedArtistKey(found.normalizedKey);
      }
    };
    window.addEventListener('locate-current-track', handleLocate);
    return () => window.removeEventListener('locate-current-track', handleLocate);
  }, [artists, currentTrack, playingPlaylistId]);

  const selectedArtist: ArtistGroup | null = useMemo(() => {
    if (!selectedArtistKey) return null;
    return artists.find((a) => a.normalizedKey === selectedArtistKey) || null;
  }, [artists, selectedArtistKey]);

  const displayedTracks = useMemo(() => {
    if (!selectedArtist) return [];
    if (filterTab === 'lead') return selectedArtist.leadTracks;
    if (filterTab === 'collab') return selectedArtist.collabTracks;
    return selectedArtist.tracks;
  }, [selectedArtist, filterTab]);

  const handleCreatePlaylist = (artist: ArtistGroup) => {
    const trackIds = artist.tracks.map((t) => t.id);

    const existing = playlists.find(
      (p) =>
        p.name.toLowerCase() === artist.name.toLowerCase() &&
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

    const artistColor = getTrackColor(artist.name, 'Artist');
    const newPl = createPlaylist(
      artist.name,
      `Complete collection of ${trackIds.length} songs including ${artist.name}`,
      trackIds,
      artistColor.bg,
      artist.coverArt
    );

    setCreatedFeedback(true);
    setTimeout(() => setCreatedFeedback(false), 2000);

    if (newPl?.id && onSelectPlaylist && onViewChange) {
      onSelectPlaylist(newPl.id);
      onViewChange('playlist_detail');
    }
  };

  const rowCount = Math.ceil(filteredArtists.length / columnCount);
  const rowVirtualizer = useVirtualizer({
    count: rowCount,
    getScrollElement: () => scrollContainerRef.current,
    estimateSize: () => 232,
    overscan: 2,
  });

  // Drilled-down artist detail
  if (selectedArtist) {
    const hasCollabs = selectedArtist.collabTracks.length > 0;
    const isThisArtistPlaying =
      currentTrack &&
      selectedArtist.tracks.some((t) => t.id === currentTrack.id) &&
      isPlaying;

    return (
      <div className="flex-1 flex flex-col min-h-0 overflow-hidden relative">
        <div className="p-4 sm:p-6 pb-2 flex flex-wrap items-center justify-between gap-3 shrink-0 border-b border-[#24222E]/60 bg-[#121118]/40 backdrop-blur-md z-10">
          <div className="flex items-center gap-2.5">
            <button
              onClick={() => {
                setSelectedArtistKey(null);
                setFilterTab('all');
              }}
              className="group flex items-center gap-1.5 px-3 py-1.5 rounded-xl bg-[#16151D] hover:bg-[#201E29] text-xs font-medium text-[#AAA6B2] hover:text-[#F4F2F7] border border-[#2B2936] transition-colors cursor-pointer active:scale-95 shadow-sm"
            >
              <ArrowLeft className="w-3.5 h-3.5 discord-icon discord-icon-prev" />
              <span>All Artists</span>
            </button>

            {hasCollabs && (
              <div className="flex items-center gap-1 bg-white/[0.04] p-0.5 rounded-xl border border-white/[0.08]">
                <button
                  type="button"
                  onClick={() => setFilterTab('all')}
                  className={`px-2.5 py-1 rounded-lg text-xs font-medium transition-all cursor-pointer ${
                    filterTab === 'all'
                      ? 'bg-[var(--accent)] text-[var(--accent-contrast,#000000)] font-semibold shadow-sm'
                      : 'text-[#8E8A99] hover:text-[#F4F2F7]'
                  }`}
                >
                  All ({selectedArtist.tracks.length})
                </button>
                <button
                  type="button"
                  onClick={() => setFilterTab('lead')}
                  className={`px-2.5 py-1 rounded-lg text-xs font-medium transition-all cursor-pointer ${
                    filterTab === 'lead'
                      ? 'bg-[var(--accent)] text-[var(--accent-contrast,#000000)] font-semibold shadow-sm'
                      : 'text-[#8E8A99] hover:text-[#F4F2F7]'
                  }`}
                >
                  Lead ({selectedArtist.leadTracks.length})
                </button>
                <button
                  type="button"
                  onClick={() => setFilterTab('collab')}
                  className={`px-2.5 py-1 rounded-lg text-xs font-medium transition-all cursor-pointer ${
                    filterTab === 'collab'
                      ? 'bg-[var(--accent)] text-[var(--accent-contrast,#000000)] font-semibold shadow-sm'
                      : 'text-[#8E8A99] hover:text-[#F4F2F7]'
                  }`}
                >
                  Features ({selectedArtist.collabTracks.length})
                </button>
              </div>
            )}
          </div>

          <div className="flex items-center gap-2">
            <button
              type="button"
              onClick={() => {
                if (isThisArtistPlaying) {
                  togglePlay();
                } else if (selectedArtist.tracks.length > 0) {
                  playTrack(
                    selectedArtist.tracks[0],
                    selectedArtist.tracks,
                    `artist_${selectedArtist.normalizedKey}`
                  );
                }
              }}
              className="flex items-center gap-1.5 px-3.5 py-1.5 rounded-xl bg-[var(--accent)] hover:opacity-95 text-[var(--accent-contrast,#000000)] text-xs font-bold shadow-md transition-all active:scale-95 cursor-pointer"
            >
              {isThisArtistPlaying ? (
                <>
                  <Pause className="w-3.5 h-3.5 fill-current" />
                  <span>Pause Artist</span>
                </>
              ) : (
                <>
                  <Play className="w-3.5 h-3.5 fill-current ml-0.5" />
                  <span>Play Artist</span>
                </>
              )}
            </button>

            <button
              type="button"
              onClick={() => addTracksToQueue(selectedArtist.tracks)}
              className="flex items-center gap-1.5 px-3 py-1.5 rounded-xl bg-[#1E1D27] hover:bg-[#282635] text-[#F4F2F7] border border-[#2D2B3B] text-xs font-semibold shadow-sm transition-all active:scale-95 cursor-pointer"
              title="Add artist tracks to queue"
            >
              <ListOrdered className="w-3.5 h-3.5 text-[var(--accent)]" />
              <span>Queue</span>
            </button>

            <button
              type="button"
              onClick={() => handleCreatePlaylist(selectedArtist)}
              className="flex items-center gap-1.5 px-3 py-1.5 rounded-xl bg-[#1E1D27] hover:bg-[#282635] text-[#F4F2F7] hover:text-[var(--accent)] border border-[#2D2B3B] hover:border-[var(--accent-border)] text-xs font-semibold shadow-sm transition-all active:scale-95 cursor-pointer"
              title="Save all songs featuring this artist into a dedicated playlist"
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
          tracks={displayedTracks}
          title={selectedArtist.name}
          subtitle={`Artist • ${selectedArtist.tracks.length} songs${
            hasCollabs
              ? ` (${selectedArtist.leadTracks.length} lead, ${selectedArtist.collabTracks.length} features)`
              : ''
          } • ${selectedArtist.albumCount} albums`}
          coverArt={selectedArtist.coverArt || undefined}
          playlistId={`artist_${selectedArtist.normalizedKey}`}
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
            Artists
          </h1>
          <p className="text-xs text-[#777381] mt-0.5">
            {filteredArtists.length} of {artists.length}{' '}
            {artists.length === 1 ? 'artist' : 'artists'}
          </p>
        </div>

        <div className="flex flex-wrap items-center gap-2">
          {/* Quick Search */}
          <div className="relative flex items-center bg-[#13111A]/80 border border-white/[0.07] rounded-xl px-2.5 h-8">
            <Search className="w-3.5 h-3.5 text-[#777381] mr-2 shrink-0" />
            <input
              type="text"
              value={artistQuery}
              onChange={(e) => setArtistQuery(e.target.value)}
              placeholder="Filter artists..."
              className="bg-transparent text-xs text-[#F4F2F7] placeholder-[#65616F] outline-none w-32 sm:w-40"
            />
            {artistQuery && (
              <button
                type="button"
                onClick={() => setArtistQuery('')}
                className="text-[#777381] hover:text-[#F4F2F7] ml-1 cursor-pointer"
                aria-label="Clear artist filter"
              >
                <X className="w-3 h-3" />
              </button>
            )}
          </div>

          {/* Category Filter Pills */}
          <div className="flex items-center gap-0.5 bg-[#13111A]/80 border border-white/[0.07] p-0.5 rounded-xl">
            {(
              [
                { id: 'artists', label: 'Artists' },
                { id: 'multi', label: '2+ Songs' },
                { id: 'channels', label: 'Channels' },
                { id: 'all', label: 'All' },
              ] as const
            ).map((opt) => (
              <button
                key={opt.id}
                type="button"
                onClick={() => setCategoryFilter(opt.id)}
                className={`px-2.5 py-1 rounded-lg text-[11px] font-medium transition-colors cursor-pointer ${
                  categoryFilter === opt.id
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
              onChange={(e) => setSortBy(e.target.value as ArtistSortBy)}
              className="bg-transparent text-xs text-[#F4F2F7] outline-none cursor-pointer"
              aria-label="Sort artists"
            >
              <option value="tracks_desc" className="bg-[#16151E]">Most Songs</option>
              <option value="name" className="bg-[#16151E]">Name (A–Z)</option>
              <option value="albums_desc" className="bg-[#16151E]">Most Albums</option>
            </select>
          </div>
        </div>
      </div>

      {filteredArtists.length === 0 ? (
        <div className="py-20 text-center text-[#65616F]">
          <Mic2 className="w-12 h-12 mx-auto mb-3 text-[#4B4854] animate-pulse" />
          <p className="text-xs font-medium text-[#9A96A5]">No artists found</p>
          <p className="text-[11px] text-[#65616F] mt-1">
            {artists.length === 0
              ? 'Scan a folder with audio files to see your artists here.'
              : 'Try switching the artist filter or clearing your search.'}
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
            const rowArtists = filteredArtists.slice(startIndex, startIndex + columnCount);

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
                className="grid grid-cols-2 sm:grid-cols-3 md:grid-cols-4 lg:grid-cols-5 xl:grid-cols-6 gap-5 pb-5"
              >
                {rowArtists.map((artist) => {
                  const isThisArtistPlaying =
                    currentTrack &&
                    artist.tracks.some((t) => t.id === currentTrack.id) &&
                    isPlaying;
                  const artistColor = getTrackColor(artist.name, 'Artist');
                  const hasFeatures = artist.collabTracks.length > 0;

                  return (
                    <motion.div
                      key={artist.normalizedKey}
                      whileHover={{ y: -5, scale: 1.01 }}
                      transition={{ duration: 0.2, ease: [0.32, 0.72, 0, 1] }}
                      onClick={() => {
                        setSelectedArtistKey(artist.normalizedKey);
                        setFilterTab('all');
                      }}
                      onContextMenu={(e) => {
                        e.preventDefault();
                        setContextMenu({
                          x: Math.min(e.clientX, window.innerWidth - 220),
                          y: Math.min(e.clientY, window.innerHeight - 170),
                          artist,
                        });
                      }}
                      className="group p-4 rounded-2xl bg-[#141419]/75 hover:bg-[#1A1A22]/95 border border-white/[0.06] hover:border-white/[0.15] shadow-[0_4px_20px_rgba(0,0,0,0.35)] hover:shadow-[inset_0_1px_0_rgba(255,255,255,0.08),0_14px_32px_rgba(0,0,0,0.55)] backdrop-blur-xl transition-[background-color,border-color,box-shadow,transform] duration-200 ease-[cubic-bezier(0.23,1,0.32,1)] cursor-pointer flex flex-col items-center text-center gap-3.5 relative"
                    >
                      {/* Circular Artist Avatar Card */}
                      <div className="w-28 h-28 sm:w-32 sm:h-32 rounded-full overflow-hidden bg-[#141419] ring-2 ring-white/[0.08] group-hover:ring-white/[0.2] relative shadow-xl transition-[box-shadow,border-color] duration-200">
                        {artist.coverArt ? (
                          <img
                            src={artist.coverArt}
                            alt={artist.name}
                            loading="lazy"
                            className="w-full h-full object-cover transition-transform duration-500 group-hover:scale-108"
                          />
                        ) : (
                          <div
                            className="w-full h-full flex flex-col items-center justify-center font-bold text-lg"
                            style={{ background: artistColor.bg, color: artistColor.text }}
                          >
                            <Mic2 className="w-8 h-8 opacity-75 mb-0.5" />
                            <span>{artist.name.charAt(0).toUpperCase()}</span>
                          </div>
                        )}

                        {/* Floating Action Buttons on Hover */}
                        <div className="absolute inset-0 bg-gradient-to-t from-black/75 via-black/35 to-transparent opacity-0 group-hover:opacity-100 flex items-center justify-center gap-3 transition-opacity duration-200 backdrop-blur-[2px]">
                          <button
                            type="button"
                            onClick={(e) => {
                              e.stopPropagation();
                              if (isThisArtistPlaying) {
                                togglePlay();
                              } else if (artist.tracks.length > 0) {
                                playTrack(
                                  artist.tracks[0],
                                  artist.tracks,
                                  `artist_${artist.normalizedKey}`
                                );
                              }
                            }}
                            className="w-11 h-11 rounded-full bg-[var(--accent)] hover:opacity-95 text-[var(--accent-contrast,#000000)] shadow-[0_4px_20px_var(--accent-glow)] flex items-center justify-center transition-transform hover:scale-110 active:scale-95 cursor-pointer"
                            title={isThisArtistPlaying ? 'Pause Artist' : 'Play Artist'}
                            aria-label={isThisArtistPlaying ? 'Pause Artist' : 'Play Artist'}
                          >
                            {isThisArtistPlaying ? (
                              <Pause className="w-4 h-4 fill-current discord-icon discord-icon-pop" />
                            ) : (
                              <Play className="w-4 h-4 fill-current ml-0.5 discord-icon discord-icon-pop" />
                            )}
                          </button>

                          <button
                            type="button"
                            onClick={(e) => {
                              e.stopPropagation();
                              handleCreatePlaylist(artist);
                            }}
                            className="w-9 h-9 rounded-full bg-[#1A1924] hover:bg-[var(--accent)] text-[#AAA6B2] hover:text-[var(--accent-contrast,#000000)] border border-[#333142] hover:border-[var(--accent)] shadow-xl flex items-center justify-center transition-all hover:scale-110 active:scale-95 cursor-pointer"
                            title={`Create playlist from ${artist.name}`}
                            aria-label={`Create playlist from ${artist.name}`}
                          >
                            <ListPlus className="w-4 h-4" />
                          </button>
                        </div>
                      </div>

                      {/* Artist Info */}
                      <div className="w-full min-w-0">
                        <h3 className="text-xs font-bold text-[#F4F2F7] group-hover:text-[var(--accent)] truncate transition-colors">
                          {artist.name}
                        </h3>
                        <p className="text-[11px] text-[#777381] mt-0.5 truncate">
                          {artist.tracks.length} song{artist.tracks.length === 1 ? '' : 's'}
                          {hasFeatures ? ` (${artist.collabTracks.length} feat.)` : ''}
                        </p>
                      </div>
                    </motion.div>
                  );
                })}
              </div>
            );
          })}
        </div>
      )}

      {/* Right-Click Context Menu */}
      {contextMenu && (
        <div
          style={{ top: contextMenu.y, left: contextMenu.x }}
          onClick={(e) => e.stopPropagation()}
          className="fixed z-50 w-52 p-1.5 rounded-xl bg-[#16151E]/95 backdrop-blur-2xl border border-white/[0.1] shadow-2xl text-xs space-y-0.5"
        >
          <button
            type="button"
            onClick={() => {
              if (contextMenu.artist.tracks.length > 0) {
                playTrack(
                  contextMenu.artist.tracks[0],
                  contextMenu.artist.tracks,
                  `artist_${contextMenu.artist.normalizedKey}`
                );
              }
              setContextMenu(null);
            }}
            className="w-full px-2.5 py-2 rounded-lg text-left text-[#F4F2F7] hover:bg-[var(--accent-muted)] hover:text-[var(--accent)] flex items-center gap-2 cursor-pointer"
          >
            <Play className="w-3.5 h-3.5" />
            <span>Play Artist</span>
          </button>
          <button
            type="button"
            onClick={() => {
              addTracksToQueue(contextMenu.artist.tracks);
              setContextMenu(null);
            }}
            className="w-full px-2.5 py-2 rounded-lg text-left text-[#F4F2F7] hover:bg-white/[0.06] flex items-center gap-2 cursor-pointer"
          >
            <ListOrdered className="w-3.5 h-3.5 text-[var(--accent)]" />
            <span>Add Artist to Queue</span>
          </button>
          <button
            type="button"
            onClick={() => {
              handleCreatePlaylist(contextMenu.artist);
              setContextMenu(null);
            }}
            className="w-full px-2.5 py-2 rounded-lg text-left text-[#F4F2F7] hover:bg-white/[0.06] flex items-center gap-2 cursor-pointer"
          >
            <ListPlus className="w-3.5 h-3.5 text-[var(--accent)]" />
            <span>Save as Playlist</span>
          </button>
        </div>
      )}
    </div>
  );
};
