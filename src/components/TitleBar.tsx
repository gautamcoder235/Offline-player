import React from 'react';
import { invoke } from '@tauri-apps/api/core';
import { getCurrentWindow } from '@tauri-apps/api/window';
import { Command } from 'lucide-react';
import { AnimatedMinus, AnimatedSquare, AnimatedClose } from './icons';
import { usePlayer } from '../context/PlayerContext';

export function TitleBar() {
  const { themeAppearance, currentTrack, isPlaying } = usePlayer();
  const isGlass = themeAppearance === 'aura_glass';
  const appWindow = getCurrentWindow();

  const handleMinimize = async (e: React.MouseEvent) => {
    e.stopPropagation();
    try {
      await invoke('app_minimize');
    } catch {
      try {
        await appWindow.minimize();
      } catch (err) {
        console.warn('minimize failed:', err);
      }
    }
  };

  const handleToggleMaximize = async (e: React.MouseEvent) => {
    e.stopPropagation();
    try {
      await invoke('app_toggle_maximize');
    } catch {
      try {
        await appWindow.toggleMaximize();
      } catch (err) {
        console.warn('toggleMaximize failed:', err);
      }
    }
  };

  const handleClose = async (e: React.MouseEvent) => {
    e.stopPropagation();
    try {
      await invoke('app_close');
    } catch {
      try {
        await appWindow.close();
      } catch (err) {
        console.warn('close failed:', err);
      }
    }
  };

  const handleStartDragging = async (e: React.MouseEvent) => {
    if (e.button !== 0) return;
    try {
      await appWindow.startDragging();
    } catch {
      try {
        await invoke('app_start_dragging');
      } catch (err) {
        console.warn('startDragging failed:', err);
      }
    }
  };

  return (
    <header
      data-tauri-drag-region
      onMouseDown={handleStartDragging}
      onDoubleClick={handleToggleMaximize}
      className={`flex justify-between items-center w-full h-[36px] shrink-0 transition-colors duration-200 ${
        isGlass
          ? 'bg-[#08080B]/45 backdrop-blur-xl border-b border-white/[0.06]'
          : 'bg-[#08080B]/95 backdrop-blur-md border-b border-white/[0.05]'
      } select-none z-50 sticky top-0 cursor-default`}
    >
      {/* Left Spacer + Subtle Command Palette Shortcut Trigger */}
      <div
        data-tauri-drag-region
        onMouseDown={handleStartDragging}
        onDoubleClick={handleToggleMaximize}
        className="flex-1 h-full flex items-center px-3 cursor-default min-w-0"
      >
        <button
          type="button"
          onMouseDown={(e) => e.stopPropagation()}
          onClick={() => window.dispatchEvent(new Event('open-command-palette'))}
          className="hidden sm:inline-flex items-center gap-1.5 px-2 py-0.5 rounded-md bg-white/[0.03] hover:bg-white/[0.07] border border-white/[0.06] text-[10px] text-[#94A3B8] hover:text-[#F8FAFC] transition-[background-color,color,border-color] duration-150 cursor-pointer"
          title="Open Command Palette (Ctrl+K)"
        >
          <Command className="w-2.5 h-2.5 text-[var(--accent)]" />
          <span className="font-medium">Command</span>
          <span className="text-[#64748B] font-mono">Ctrl+K</span>
        </button>
      </div>

      {/* Center: Subtle Live Now-Playing Status Pill */}
      {currentTrack && (
        <div
          data-tauri-drag-region
          onMouseDown={handleStartDragging}
          onDoubleClick={handleToggleMaximize}
          className="hidden md:flex items-center gap-2 px-3 py-0.5 rounded-full bg-white/[0.03] border border-white/[0.05] max-w-[340px] min-w-0 pointer-events-none"
        >
          <span
            className={`w-1.5 h-1.5 rounded-full shrink-0 ${isPlaying ? 'animate-pulse' : 'opacity-50'}`}
            style={{ backgroundColor: 'var(--song-accent, var(--accent))' }}
          />
          <span className="text-[11px] font-medium text-[#CBD5E1] truncate">
            {currentTrack.title}
          </span>
          <span className="text-[11px] text-[#64748B] truncate">
            — {currentTrack.artist}
          </span>
        </div>
      )}

      {/* Right: Window Controls */}
      <div className="flex-1 flex justify-end items-stretch h-full shrink-0">
        <button
          type="button"
          aria-label="Minimize window"
          onMouseDown={(e) => e.stopPropagation()}
          onClick={handleMinimize}
          className="group flex items-center justify-center w-[46px] h-full text-[#94A3B8] hover:bg-white/[0.06] hover:text-[#F8FAFC] transition-[background-color,color] duration-150 cursor-pointer"
        >
          <AnimatedMinus className="w-3.5 h-3.5 pointer-events-none" />
        </button>
        <button
          type="button"
          aria-label="Maximize or Restore window"
          onMouseDown={(e) => e.stopPropagation()}
          onClick={handleToggleMaximize}
          className="group flex items-center justify-center w-[46px] h-full text-[#94A3B8] hover:bg-white/[0.06] hover:text-[#F8FAFC] transition-[background-color,color] duration-150 cursor-pointer"
        >
          <AnimatedSquare className="w-3 h-3 pointer-events-none" />
        </button>
        <button
          type="button"
          aria-label="Close to background tray"
          onMouseDown={(e) => e.stopPropagation()}
          onClick={handleClose}
          className="group flex items-center justify-center w-[46px] h-full text-[#94A3B8] hover:bg-[#E81123] hover:text-white transition-[background-color,color] duration-150 cursor-pointer"
        >
          <AnimatedClose className="w-3.5 h-3.5 pointer-events-none" />
        </button>
      </div>
    </header>
  );
}
