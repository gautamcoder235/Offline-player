import React, { useEffect, useMemo, useRef, useState } from 'react';
import { Mic2, Edit3, Check, Disc3, Sparkles } from 'lucide-react';
import { usePlayer } from '../context/PlayerContext';
import { usePlaybackProgress } from '../services/progressStore';
import { getTrackColor } from '../utils/helpers';
import { LyricLine, LyricWord } from '../types';

function computeLineWords(line: LyricLine, nextLineTime: number): LyricWord[] {
  if (line.words && line.words.length > 0) {
    return line.words;
  }
  const tokens = line.text.split(/\s+/).filter(Boolean);
  if (tokens.length === 0) return [];
  const lineSpan = Math.max(1.2, Math.min(8, nextLineTime - line.time));
  const step = lineSpan / tokens.length;
  return tokens.map((word, idx) => ({
    time: line.time + idx * step,
    endTime: line.time + (idx + 1) * step,
    text: word,
  }));
}

export const LyricsView: React.FC = () => {
  const {
    currentTrack,
    currentLyrics,
    isLoadingLyrics,
    activeLyricIndex,
    seekTo,
    saveLyrics,
    coverMap,
  } = usePlayer();
  const { currentTime } = usePlaybackProgress();

  const [isEditing, setIsEditing] = useState(false);
  const [editText, setEditText] = useState('');
  const [karaokeEnabled, setKaraokeEnabled] = useState<boolean>(() => {
    try {
      return localStorage.getItem('offline_player_karaoke_mode') !== 'false';
    } catch {
      return true;
    }
  });
  const activeLineRef = useRef<HTMLDivElement | null>(null);
  const scrollContainerRef = useRef<HTMLDivElement | null>(null);

  useEffect(() => {
    try {
      localStorage.setItem('offline_player_karaoke_mode', String(karaokeEnabled));
    } catch {}
  }, [karaokeEnabled]);

  // Auto-scroll to active lyric line
  useEffect(() => {
    if (isEditing || !activeLineRef.current || !scrollContainerRef.current) return;
    activeLineRef.current.scrollIntoView({
      behavior: 'smooth',
      block: 'center',
    });
  }, [activeLyricIndex, isEditing]);

  const handleStartEdit = () => {
    setEditText(currentLyrics?.rawText || '');
    setIsEditing(true);
  };

  const handleSaveEdit = async () => {
    if (!currentTrack) return;
    await saveLyrics(currentTrack, editText);
    setIsEditing(false);
  };

  const linesWithWords = useMemo(() => {
    if (!currentLyrics?.lines) return [];
    return currentLyrics.lines.map((line, i) => {
      const nextTime =
        i + 1 < currentLyrics.lines.length ? currentLyrics.lines[i + 1].time : line.time + 4;
      return {
        ...line,
        computedWords: currentLyrics.isSynced ? computeLineWords(line, nextTime) : null,
      };
    });
  }, [currentLyrics]);

  if (!currentTrack) {
    return (
      <div className="flex-1 flex flex-col items-center justify-center p-8 text-center text-[#65616F] select-none">
        <Mic2 className="w-12 h-12 mb-3 text-[#4B4854] animate-pulse" />
        <h3 className="text-sm font-semibold text-[#9A96A5]">No Song Playing</h3>
        <p className="text-xs text-[#65616F] mt-1">Play a track to view synchronized lyrics</p>
      </div>
    );
  }

  const trackColor = getTrackColor(currentTrack.title, currentTrack.artist);

  return (
    <div className="flex-1 flex flex-col h-full overflow-hidden select-none relative bg-transparent">
      {/* Top Bar */}
      <div className="px-8 py-4 flex items-center justify-between border-b border-white/[0.05] z-10 bg-[#0C0B12]/80 backdrop-blur-2xl min-w-0">
        <div className="flex items-center gap-3 min-w-0 flex-1 mr-4">
          <div className="w-11 h-11 rounded-xl overflow-hidden border border-white/[0.08] shrink-0 bg-[#121019] shadow-md">
            {(() => {
              const lyrCover = coverMap[currentTrack.id] || currentTrack.cover_art;
              return lyrCover ? (
                <img key={lyrCover} src={lyrCover} alt="" className="w-full h-full object-cover" />
              ) : (
                <div
                  className="w-full h-full flex items-center justify-center font-bold text-xs"
                  style={{ background: trackColor.bg, color: trackColor.text }}
                >
                  <Disc3 className="w-5 h-5 text-[#65616F]" />
                </div>
              );
            })()}
          </div>
          <div className="min-w-0 flex-1">
            <h2 className="text-sm font-bold text-[#F4F2F7] tracking-tight truncate">
              {currentTrack.title}
            </h2>
            <p className="text-xs font-medium truncate" style={{ color: 'var(--song-accent, var(--accent))' }}>
              {currentTrack.artist}
            </p>
          </div>
        </div>

        <div className="flex items-center gap-2 shrink-0">
          {currentLyrics?.isSynced && (
            <>
              <button
                type="button"
                onClick={() => setKaraokeEnabled((v) => !v)}
                className={`flex items-center gap-1.5 px-2.5 py-1 rounded-full text-[11px] font-medium border transition-all cursor-pointer ${
                  karaokeEnabled
                    ? 'bg-[var(--accent-muted)] text-[var(--accent)] border-[var(--accent-border)]'
                    : 'bg-white/[0.04] text-[#8E8A98] border-white/[0.08] hover:text-[#F4F2F7]'
                }`}
                title="Toggle word-by-word karaoke highlight"
              >
                <Sparkles className="w-3 h-3" />
                <span>{currentLyrics.source === 'karaoke' ? 'Enhanced Karaoke' : 'Word Karaoke'}</span>
              </button>
              <span className="hidden sm:flex items-center gap-1.5 px-2.5 py-1 rounded-full bg-[var(--accent-muted)] text-[var(--accent)] text-[11px] font-medium border border-[var(--accent-border)]">
                <Check className="w-3 h-3" />
                <span>Synced</span>
              </span>
            </>
          )}

          {isEditing ? (
            <button
              onClick={handleSaveEdit}
              className="flex items-center gap-1.5 px-3.5 py-1.5 rounded-xl bg-[var(--accent)] hover:opacity-95 text-[var(--accent-contrast,#000000)] text-xs font-semibold transition-all duration-150 active:scale-95 cursor-pointer shadow-md"
            >
              <Check className="w-3.5 h-3.5" />
              <span>Save</span>
            </button>
          ) : (
            <button
              onClick={handleStartEdit}
              className="flex items-center gap-1.5 px-3.5 py-1.5 rounded-xl bg-white/[0.04] hover:bg-white/[0.08] text-[#9A96A5] hover:text-[#F4F2F7] text-xs font-medium border border-white/[0.06] hover:border-white/[0.12] transition-all duration-150 active:scale-95 cursor-pointer"
            >
              <Edit3 className="w-3.5 h-3.5" />
              <span>Edit LRC</span>
            </button>
          )}
        </div>
      </div>

      {/* Content Area */}
      <div
        ref={scrollContainerRef}
        className="flex-1 overflow-y-auto px-8 py-16 flex flex-col items-center justify-start text-center"
      >
        {isLoadingLyrics ? (
          <div className="my-auto flex flex-col items-center gap-2 text-[var(--accent)]">
            <Mic2 className="w-6 h-6 animate-pulse" />
            <p className="text-xs font-medium">Fetching & Synchronizing Lyrics...</p>
          </div>
        ) : isEditing ? (
          <div className="w-full max-w-2xl h-full flex flex-col gap-2 py-4">
            <p className="text-xs text-[#777381] text-left">
              Paste or edit LRC or word-timed Enhanced LRC (e.g. [00:15.30] &lt;00:15.30&gt;First &lt;00:15.90&gt;word):
            </p>
            <textarea
              value={editText}
              onChange={(e) => setEditText(e.target.value)}
              placeholder="[00:10.00] First lyric line&#10;[00:14.50] <00:14.50>Word <00:15.00>by <00:15.40>word..."
              className="flex-1 w-full p-4 rounded-xl bg-[#07060A]/80 border border-white/[0.08] font-mono text-xs text-[#F4F2F7] placeholder-[#65616F] focus:outline-none focus:border-[var(--accent)]/50 resize-none"
            />
          </div>
        ) : !currentLyrics || linesWithWords.length === 0 ? (
          <div className="my-auto flex flex-col items-center gap-2 text-[#65616F]">
            <Mic2 className="w-10 h-10 text-[#4B4854]" />
            <p className="text-xs font-medium text-[#AAA6B2]">No lyrics available</p>
            <p className="text-[11px] text-[#65616F]">
              Click &quot;Edit LRC&quot; above to add synced or plain lyrics for this track.
            </p>
          </div>
        ) : (
          <div className="w-full max-w-2xl space-y-5 py-16">
            {linesWithWords.map((line, idx) => {
              const isActive = idx === activeLyricIndex;
              const useKaraokeWords =
                karaokeEnabled && isActive && line.computedWords && line.computedWords.length > 0;

              return (
                <div
                  key={`${line.time}-${idx}`}
                  ref={isActive ? activeLineRef : null}
                  onClick={() => seekTo(line.time)}
                  className={`cursor-pointer transition-all duration-300 transform ${
                    isActive
                      ? 'text-2xl sm:text-3xl font-bold text-[#F4F2F7] scale-105 opacity-100'
                      : 'text-base sm:text-lg font-medium text-[#65616F] blur-[0.5px] opacity-40 hover:opacity-80 hover:blur-0'
                  }`}
                  style={
                    isActive
                      ? { filter: 'drop-shadow(0 0 22px color-mix(in srgb, var(--song-accent, var(--accent)) 45%, transparent))' }
                      : undefined
                  }
                >
                  {useKaraokeWords ? (
                    <p className="leading-relaxed flex flex-wrap justify-center gap-x-2 gap-y-1">
                      {line.computedWords!.map((word, wIdx) => {
                        const isWordActive =
                          currentTime >= word.time - 0.08 &&
                          (word.endTime === undefined || currentTime < word.endTime + 0.04);
                        const isWordSung = word.endTime !== undefined && currentTime >= word.endTime + 0.04;

                        return (
                          <span
                            key={`${wIdx}-${word.time}`}
                            onClick={(e) => {
                              e.stopPropagation();
                              seekTo(word.time);
                            }}
                            className="inline-block transition-all duration-150"
                            style={{
                              color: isWordActive
                                ? 'var(--song-accent, var(--accent))'
                                : isWordSung
                                ? '#F4F2F7'
                                : 'rgba(244, 242, 247, 0.5)',
                              transform: isWordActive ? 'scale(1.07)' : 'scale(1)',
                              textShadow: isWordActive
                                ? '0 0 18px color-mix(in srgb, var(--song-accent, var(--accent)) 65%, transparent)'
                                : 'none',
                            }}
                          >
                            {word.text}
                          </span>
                        );
                      })}
                    </p>
                  ) : (
                    <p className="leading-relaxed">{line.text}</p>
                  )}
                </div>
              );
            })}
          </div>
        )}
      </div>
    </div>
  );
};
