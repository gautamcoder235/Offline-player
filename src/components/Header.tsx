import React, { useEffect, useRef, useState } from 'react';
import { AnimatePresence, motion } from 'framer-motion';
import { AnimatedSearch, AnimatedRefresh, AnimatedClose, AnimatedDices } from './icons';
import { usePlayer } from '../context/PlayerContext';
import { Globe } from 'lucide-react';
import { ViewMode } from '../types';

interface HeaderProps {
  filterType: 'all' | 'artists' | 'albums' | 'top' | 'online';
  onFilterChange: (type: 'all' | 'artists' | 'albums' | 'top' | 'online') => void;
  currentView?: ViewMode;
  onViewChange?: (view: ViewMode) => void;
  onPlayRandom?: () => void;
  randomScopeLabel?: string;
  canPlayRandom?: boolean;
}

export const Header: React.FC<HeaderProps> = ({
  filterType,
  onFilterChange,
  currentView,
  onViewChange,
  onPlayRandom,
  randomScopeLabel = 'library',
  canPlayRandom = false,
}) => {
  const { searchQuery, setSearchQuery, refreshLibrary, themeAppearance } = usePlayer();
  const isGlass = themeAppearance === 'aura_glass';
  const [isRefreshing, setIsRefreshing] = useState(false);
  const [isRolling, setIsRolling] = useState(false);
  const rollTimerRef = useRef<number | null>(null);

  useEffect(() => {
    return () => {
      if (rollTimerRef.current) window.clearTimeout(rollTimerRef.current);
    };
  }, []);

  const handleRandomClick = () => {
    if (!onPlayRandom || !canPlayRandom) return;
    setIsRolling(true);
    if (rollTimerRef.current) window.clearTimeout(rollTimerRef.current);
    rollTimerRef.current = window.setTimeout(() => setIsRolling(false), 550);
    onPlayRandom();
  };

  const handleRefresh = async () => {
    setIsRefreshing(true);
    await refreshLibrary();
    setTimeout(() => setIsRefreshing(false), 500);
  };

  const filterOptions = [
    { id: 'all', label: 'All' },
    { id: 'artists', label: 'Artists' },
    { id: 'albums', label: 'Albums' },
    { id: 'top', label: 'Top Tracks' },
    { id: 'online', label: 'Online' },
  ] as const;

  return (
    <header className={`h-[52px] px-3 sm:px-5 flex items-center justify-between gap-2 sm:gap-3 transition-colors duration-200 ${
      isGlass
        ? 'bg-transparent border-b border-white/[0.06]'
        : 'bg-[#0F0F14] border-b border-white/[0.06]'
    } select-none shrink-0 min-w-0`}>
      {/* Left: Search Bar & Filter Category Tabs */}
      <div className="flex items-center gap-2 sm:gap-2.5 flex-1 min-w-0">
        {/* Search bar with standardized 34px height */}
        <div className="group/search relative flex-1 min-w-[90px] max-w-xs sm:max-w-sm focus-within:max-w-md transition-[max-width] duration-200 ease-[cubic-bezier(0.23,1,0.32,1)]">
          <div className="lg-input relative h-[34px] flex items-center hover:border-white/[0.18] focus-within:border-[var(--accent)]/50 focus-within:ring-2 focus-within:ring-[var(--accent)]/15 transition-[background-color,border-color,box-shadow] duration-150">
            <AnimatedSearch className="absolute left-3 w-4 h-4 text-[#94A3B8] pointer-events-none group-hover/search:text-[var(--accent)] group-focus-within/search:text-[var(--accent)] transition-colors duration-150 shrink-0" />
            <input
              id="global-search-input"
              type="text"
              value={searchQuery}
              onChange={(e) => {
                setSearchQuery(e.target.value);
                if (
                  e.target.value &&
                  currentView &&
                  ['lyrics', 'visualizer', 'settings', 'download', 'playlists', 'playlist_detail'].includes(currentView)
                ) {
                  onViewChange?.('songs');
                }
              }}
              onKeyDown={(e) => {
                if (e.key === 'Escape') {
                  if (searchQuery) {
                    setSearchQuery('');
                  } else {
                    (e.target as HTMLInputElement).blur();
                  }
                } else if (e.key === 'Enter' && searchQuery.trim() && currentView === 'online_search') {
                  e.currentTarget.blur();
                }
              }}
              placeholder="Filter tracks, artists, albums, or lyrics..."
              className="w-full h-full pl-9 pr-8 md:pr-14 text-xs font-medium text-[#F8FAFC] placeholder-[#64748B] bg-transparent outline-none truncate"
            />
            <AnimatePresence>
              {searchQuery ? (
                <motion.button
                  key="clear-search"
                  initial={{ scale: 0.7, opacity: 0 }}
                  animate={{ scale: 1, opacity: 1 }}
                  exit={{ scale: 0.7, opacity: 0 }}
                  transition={{ duration: 0.12, ease: 'easeOut' }}
                  onClick={() => setSearchQuery('')}
                  className="group/clear absolute right-2.5 top-1/2 -translate-y-1/2 p-1 text-[#94A3B8] hover:text-[#F8FAFC] hover:bg-white/[0.08] rounded-lg cursor-pointer transition-[background-color,color,transform] duration-150 active:scale-90"
                  aria-label="Clear search query"
                  title="Clear search"
                >
                  <AnimatedClose className="w-3.5 h-3.5" />
                </motion.button>
              ) : (
                <button
                  key="kbd-shortcut"
                  type="button"
                  onClick={() => window.dispatchEvent(new Event('open-command-palette'))}
                  className="lg-pill hidden md:inline-flex items-center absolute right-2 top-1/2 -translate-y-1/2 text-[10px] font-mono font-medium text-[#94A3B8] hover:text-[#F8FAFC] px-1.5 py-0.5 cursor-pointer select-none"
                  title="Open Quick Command Palette (Ctrl+K)"
                >
                  Ctrl+K
                </button>
              )}
            </AnimatePresence>
          </div>
        </div>

        {/* Category Filter Tabs with standardized 34px container */}
        <div className="lg-segmented h-[34px] flex items-center gap-0.5 p-0.5 shrink-0 max-w-full overflow-visible relative">
          {filterOptions.map((opt) => {
            const isActive = filterType === opt.id;
            const isOnline = opt.id === 'online';

            return (
              <button
                key={opt.id}
                onClick={() => onFilterChange(opt.id)}
                className={`relative h-[28px] px-2 sm:px-2.5 rounded-lg text-[11px] font-medium transition-colors duration-200 cursor-pointer whitespace-nowrap active:scale-[0.96] flex items-center gap-1.5 ${
                  isActive ? 'text-[#F4F2F7]' : 'text-[#8E8A98] hover:text-[#F4F2F7]'
                }`}
              >
                {isActive && (
                  <motion.div
                    layoutId="header-filter-pill"
                    className="lg-pill-active absolute inset-0 pointer-events-none"
                    transition={{ type: 'spring', stiffness: 450, damping: 35 }}
                  />
                )}
                {isOnline && (
                  <Globe
                    className={`w-3.5 h-3.5 transition-colors ${
                      isActive ? 'text-[var(--accent)]' : 'text-[#8E8A98]'
                    }`}
                  />
                )}
                <span className="relative z-10">{opt.label}</span>
              </button>
            );
          })}
        </div>
      </div>

      {/* Right: Random Pick & Rescan Actions */}
      <div className="flex items-center gap-1.5 sm:gap-2 shrink-0 relative z-10">
        {onPlayRandom && (
          <button
            type="button"
            onClick={handleRandomClick}
            disabled={!canPlayRandom}
            className="lg-pill group flex items-center gap-1.5 h-[32px] px-2.5 lg:px-3 text-xs font-medium text-[#CBD5E1] hover:text-[#F8FAFC] hover:border-[var(--accent-border)] disabled:opacity-40 cursor-pointer shrink-0"
            title={`Pick & play random song from ${randomScopeLabel}`}
            aria-label={`Play random song from ${randomScopeLabel}`}
          >
            <AnimatedDices
              isRolling={isRolling}
              className="w-3.5 h-3.5 text-[var(--accent)]"
            />
            <span className="hidden lg:inline">Random</span>
          </button>
        )}

        <button
          onClick={handleRefresh}
          disabled={isRefreshing}
          className="lg-pill group flex items-center gap-1.5 h-[32px] px-2.5 sm:px-3 text-xs font-medium text-[#94A3B8] hover:text-[#F4F2F7] disabled:opacity-50 cursor-pointer shrink-0"
          title="Rescan audio library"
        >
          <AnimatedRefresh
            isSpinning={isRefreshing}
            className="w-3.5 h-3.5 group-hover:text-[var(--accent)] transition-colors"
          />
          <span className="hidden sm:inline">Rescan</span>
        </button>
      </div>
    </header>
  );
};
