import React, { useEffect, useState } from 'react';
import {
  AlertCircle,
  ArrowDownCircle,
  Check,
  Download,
  Folder,
  FolderOpen,
  HardDrive,
  Keyboard,
  Layers,
  Loader2,
  Music,
  Palette,
  Plus,
  Radio,
  RefreshCw,
  RotateCcw,
  Sliders,
  Sparkles,
  Trash2,
  Volume2,
  X,
} from 'lucide-react';
import { invoke } from '@tauri-apps/api/core';
import { open } from '@tauri-apps/plugin-dialog';
import { usePlayer } from '../context/PlayerContext';
import { useUpdate } from '../context/UpdateContext';
import { AccentColor, AppSettings } from '../types';
import { formatBytes } from '../utils/helpers';
import { audioEngine } from '../services/audioEngine';

type SettingsTab = 'library' | 'appearance' | 'audio' | 'updates';

const QUICK_EXCLUDE_APPS = [
  'discord.exe',
  'whatsapp.exe',
  'telegram.exe',
  'slack.exe',
  'ms-teams.exe',
  'obs64.exe',
];

const ACCENT_PALETTES: Array<{ id: AccentColor; label: string; dot: string }> = [
  { id: 'emerald', label: 'Studio Emerald', dot: '#10B981' },
  { id: 'gold', label: 'Champagne Gold', dot: '#E5B869' },
  { id: 'slate', label: 'Studio Slate', dot: '#F8FAFC' },
  { id: 'cyan', label: 'Celestial Cyan', dot: '#06B6D4' },
];

const KEYBOARD_SHORTCUTS = [
  { key: 'Space', desc: 'Play / Pause' },
  { key: '← / →', desc: 'Seek ±5s' },
  { key: '↑ / ↓', desc: 'Volume ±5%' },
  { key: 'Ctrl + ← / →', desc: 'Previous / Next track' },
  { key: 'M', desc: 'Mute / Unmute' },
  { key: 'L', desc: 'Like current track' },
  { key: 'Ctrl + B', desc: 'Toggle sidebar' },
  { key: 'Ctrl + K', desc: 'Command palette & search' },
  { key: 'Ctrl + M', desc: 'Mini-Player' },
];

/** Normalizes executable names so "discord" and "Discord.exe" match consistently. */
function normalizeExeStem(name: string): string {
  const clean = name.trim().toLowerCase();
  return clean.endsWith('.exe') ? clean.slice(0, -4) : clean;
}

function normalizeExeValue(name: string): string {
  const clean = name.trim().toLowerCase();
  if (!clean) return '';
  return clean.endsWith('.exe') ? clean : `${clean}.exe`;
}

interface ToggleSwitchProps {
  checked: boolean;
  onChange: () => void;
  label: string;
}

const ToggleSwitch: React.FC<ToggleSwitchProps> = ({ checked, onChange, label }) => (
  <button
    type="button"
    role="switch"
    aria-checked={checked}
    aria-label={label}
    onClick={onChange}
    className={`relative inline-flex h-5 w-9 shrink-0 items-center rounded-full border transition-colors duration-150 cursor-pointer ${
      checked
        ? 'bg-[var(--accent)] border-[var(--accent)]'
        : 'bg-white/[0.08] border-white/[0.12] hover:bg-white/[0.12]'
    }`}
  >
    <span
      className={`inline-block h-3.5 w-3.5 rounded-full transition-transform duration-150 ${
        checked
          ? 'translate-x-[18px] bg-[var(--accent-contrast,#000000)]'
          : 'translate-x-0.5 bg-[#CBD5E1]'
      }`}
    />
  </button>
);

export const SettingsView: React.FC = () => {
  const {
    tracks,
    refreshLibrary,
    openInExplorer,
    crossfadeDuration,
    setCrossfadeDuration,
    themeAppearance,
    setThemeAppearance,
    accentColor,
    setAccentColor,
    smartPlaybackSettings,
    smartPlaybackStatus,
    updateSmartPlaybackSettings,
    setSmartPlaybackEnabled,
    updateExcludedApplications,
    refreshSmartPlaybackStatus,
  } = usePlayer();
  const isGlass = themeAppearance === 'aura_glass';

  const {
    status: updateStatus,
    updateInfo,
    currentVersion,
    progress: updateProgress,
    error: updateError,
    checkForUpdates,
    downloadAndInstall,
    restartApp,
    dismissUpdate,
  } = useUpdate();

  const [activeTab, setActiveTab] = useState<SettingsTab>('library');
  const [settings, setSettings] = useState<AppSettings>({
    music_directories: [],
    download_directory: '',
    volume: 0.8,
    equalizer_preset: 'Flat',
  });
  const [newDirInput, setNewDirInput] = useState('');
  const [downloadDirInput, setDownloadDirInput] = useState('');
  const [isScanning, setIsScanning] = useState(false);
  const [saveSuccess, setSaveSuccess] = useState(false);
  const [newExcludedAppInput, setNewExcludedAppInput] = useState('');

  const [audioDevices, setAudioDevices] = useState<MediaDeviceInfo[]>([]);
  const [selectedAudioDevice, setSelectedAudioDevice] = useState<string>(
    localStorage.getItem('offline_player_audio_sink_id') || 'default'
  );

  useEffect(() => {
    const loadAudioDevices = async () => {
      try {
        if (navigator.mediaDevices?.enumerateDevices) {
          const devices = await navigator.mediaDevices.enumerateDevices();
          setAudioDevices(devices.filter((d) => d.kind === 'audiooutput'));
        }
      } catch (err) {
        console.warn('Could not enumerate audio devices:', err);
      }
    };
    loadAudioDevices();
    navigator.mediaDevices?.addEventListener?.('devicechange', loadAudioDevices);
    return () => {
      navigator.mediaDevices?.removeEventListener?.('devicechange', loadAudioDevices);
    };
  }, []);

  useEffect(() => {
    invoke<AppSettings>('get_settings')
      .then((s) => {
        if (s) {
          setSettings(s);
          if (s.download_directory) setDownloadDirInput(s.download_directory);
        }
      })
      .catch(console.warn);
  }, []);

  const cardSurface = isGlass
    ? 'bg-[#121118]/50 backdrop-blur-xl border-white/[0.08]'
    : 'bg-[#121118]/90 backdrop-blur-md border-white/[0.06]';

  const handleSave = async (updated: AppSettings) => {
    try {
      await invoke('save_settings', { settings: updated });
      setSettings(updated);
      setSaveSuccess(true);
      setTimeout(() => setSaveSuccess(false), 1800);
    } catch (e) {
      console.error('Failed to save settings:', e);
    }
  };

  const handleDeviceChange = async (deviceId: string) => {
    setSelectedAudioDevice(deviceId);
    localStorage.setItem('offline_player_audio_sink_id', deviceId);
    await audioEngine.setSinkId(deviceId);
  };

  const handleBrowseMusicDir = async () => {
    try {
      const selected = await open({ directory: true, multiple: false, title: 'Select Music Folder' });
      if (selected && typeof selected === 'string' && !settings.music_directories.includes(selected)) {
        const updated = { ...settings, music_directories: [...settings.music_directories, selected] };
        await handleSave(updated);
        refreshLibrary(updated.music_directories);
      }
    } catch (e) {
      console.error('Failed to open folder picker:', e);
    }
  };

  const handleAddDirectory = () => {
    const dir = newDirInput.trim();
    if (!dir) return;
    if (!settings.music_directories.includes(dir)) {
      const updated = { ...settings, music_directories: [...settings.music_directories, dir] };
      handleSave(updated);
      refreshLibrary(updated.music_directories);
    }
    setNewDirInput('');
  };

  const handleRemoveDirectory = (dirToRemove: string) => {
    const updated = {
      ...settings,
      music_directories: settings.music_directories.filter((d) => d !== dirToRemove),
    };
    handleSave(updated);
    refreshLibrary(updated.music_directories);
  };

  const handleBrowseDownloadDir = async () => {
    try {
      const selected = await open({ directory: true, multiple: false, title: 'Select Download Folder' });
      if (selected && typeof selected === 'string') {
        setDownloadDirInput(selected);
        await handleSave({ ...settings, download_directory: selected });
      }
    } catch (e) {
      console.error('Failed to open folder picker:', e);
    }
  };

  const handleSaveDownloadDir = () => {
    const target = downloadDirInput.trim();
    if (!target) return;
    handleSave({ ...settings, download_directory: target });
  };

  const handleResetDownloadDir = async () => {
    try {
      const defaultSettings = await invoke<AppSettings>('get_settings');
      const target = defaultSettings?.download_directory || settings.music_directories[0] || '';
      setDownloadDirInput(target);
      await handleSave({ ...settings, download_directory: target });
    } catch {
      const fallback = settings.music_directories[0] || '';
      setDownloadDirInput(fallback);
      handleSave({ ...settings, download_directory: fallback });
    }
  };

  const handleRescan = async () => {
    setIsScanning(true);
    await refreshLibrary(settings.music_directories);
    setTimeout(() => setIsScanning(false), 600);
  };

  const isAppExcluded = (processName: string): boolean => {
    if (!smartPlaybackSettings) return false;
    const stem = normalizeExeStem(processName);
    if (!stem) return false;
    return smartPlaybackSettings.excluded_applications.some(
      (app) => normalizeExeStem(app) === stem
    );
  };

  const handleExcludeApp = async (appToAdd?: string) => {
    const raw = (appToAdd || newExcludedAppInput).trim();
    const normalized = normalizeExeValue(raw);
    if (!normalized || !smartPlaybackSettings) return;
    if (!isAppExcluded(normalized)) {
      await updateExcludedApplications([...smartPlaybackSettings.excluded_applications, normalized]);
    }
    if (!appToAdd) setNewExcludedAppInput('');
  };

  const handleIncludeApp = async (appToInclude: string) => {
    if (!smartPlaybackSettings) return;
    const stem = normalizeExeStem(appToInclude);
    const updated = smartPlaybackSettings.excluded_applications.filter(
      (app) => normalizeExeStem(app) !== stem
    );
    await updateExcludedApplications(updated);
  };

  const handleToggleAppExclusion = async (appName: string) => {
    if (isAppExcluded(appName)) {
      await handleIncludeApp(appName);
    } else {
      await handleExcludeApp(appName);
    }
  };

  const totalBytes = tracks.reduce((acc, t) => acc + (t.size_bytes || 0), 0);

  const tabs: Array<{ id: SettingsTab; label: string; icon: React.ReactNode }> = [
    { id: 'library', label: 'Library', icon: <Folder className="w-3.5 h-3.5" /> },
    { id: 'appearance', label: 'Appearance', icon: <Palette className="w-3.5 h-3.5" /> },
    { id: 'audio', label: 'Audio & Smart Pause', icon: <Radio className="w-3.5 h-3.5" /> },
    { id: 'updates', label: 'Updates & Shortcuts', icon: <Sparkles className="w-3.5 h-3.5" /> },
  ];

  return (
    <div className="flex-1 overflow-y-auto px-6 md:px-8 py-6 select-none w-full pb-12 bg-transparent">
      <div className="max-w-4xl mx-auto space-y-5">
        {/* Clean Header + Compact Stats */}
        <div className="flex flex-col sm:flex-row sm:items-center justify-between gap-3 pb-4 border-b border-white/[0.06]">
          <div>
            <h2 className="text-xl font-bold text-[#F4F2F7] tracking-tight">Settings</h2>
            <div className="flex items-center gap-3 mt-1 text-[11px] text-[#777381]">
              <span className="inline-flex items-center gap-1">
                <Music className="w-3 h-3" />
                {tracks.length} tracks
              </span>
              <span>•</span>
              <span className="inline-flex items-center gap-1">
                <HardDrive className="w-3 h-3" />
                {formatBytes(totalBytes)}
              </span>
              <span>•</span>
              <span className="font-mono">v{currentVersion}</span>
            </div>
          </div>

          {saveSuccess && (
            <span className="inline-flex items-center gap-1.5 px-3 py-1 rounded-full bg-[var(--accent-muted)] text-[var(--accent)] text-xs font-semibold border border-[var(--accent-border)] self-start sm:self-auto">
              <Check className="w-3.5 h-3.5" />
              <span>Saved</span>
            </span>
          )}
        </div>

        {/* Category Navigation Tabs */}
        <div
          className="flex flex-wrap items-center gap-1.5 p-1 rounded-xl bg-white/[0.03] border border-white/[0.06] w-fit"
          role="tablist"
          aria-label="Settings categories"
        >
          {tabs.map((tab) => {
            const active = activeTab === tab.id;
            return (
              <button
                key={tab.id}
                type="button"
                role="tab"
                aria-selected={active}
                onClick={() => setActiveTab(tab.id)}
                className={`flex items-center gap-2 px-3.5 py-2 rounded-lg text-xs font-medium transition-colors cursor-pointer ${
                  active
                    ? 'bg-white/[0.1] text-[#F8FAFC] shadow-sm'
                    : 'text-[#94A3B8] hover:text-[#F8FAFC] hover:bg-white/[0.04]'
                }`}
              >
                <span className={active ? 'text-[var(--accent)]' : ''}>{tab.icon}</span>
                <span>{tab.label}</span>
              </button>
            );
          })}
        </div>

        {/* TAB 1: LIBRARY & STORAGE */}
        {activeTab === 'library' && (
          <div className="space-y-4">
            {/* Music Folders */}
            <div className={`p-5 rounded-2xl border space-y-4 shadow-sm ${cardSurface}`}>
              <div className="flex items-center justify-between gap-3">
                <div className="flex items-center gap-3">
                  <div className="w-8 h-8 rounded-lg bg-white/[0.04] border border-white/[0.06] flex items-center justify-center text-[#AAA6B2]">
                    <Folder className="w-4 h-4" />
                  </div>
                  <div>
                    <h3 className="text-xs font-semibold text-[#F4F2F7]">Music Library Folders</h3>
                    <p className="text-[11px] text-[#777381]">Directories scanned for offline audio</p>
                  </div>
                </div>

                <button
                  type="button"
                  onClick={handleRescan}
                  disabled={isScanning}
                  className="group h-8 flex items-center gap-1.5 px-3 rounded-lg bg-white/[0.04] hover:bg-white/[0.08] border border-white/[0.08] text-xs font-medium text-[#F4F2F7] transition-colors disabled:opacity-50 cursor-pointer"
                >
                  <RefreshCw
                    className={`w-3.5 h-3.5 text-[#AAA6B2] ${
                      isScanning ? 'animate-spin text-[var(--accent)]' : ''
                    }`}
                  />
                  <span>Rescan</span>
                </button>
              </div>

              <div className="space-y-2">
                {settings.music_directories.map((dir) => (
                  <div
                    key={dir}
                    className="flex items-center justify-between px-3 py-2.5 rounded-xl bg-[#07060A]/80 border border-white/[0.08]"
                  >
                    <span className="font-mono text-xs text-[#CBD5E1] truncate pr-3">{dir}</span>
                    <div className="flex items-center gap-1 shrink-0">
                      <button
                        type="button"
                        onClick={() => openInExplorer(dir)}
                        className="p-1.5 text-[#777381] hover:text-[#F4F2F7] hover:bg-white/[0.06] rounded-lg transition-colors cursor-pointer"
                        title="Open in Explorer"
                        aria-label="Open folder in Explorer"
                      >
                        <FolderOpen className="w-3.5 h-3.5" />
                      </button>
                      {settings.music_directories.length > 1 && (
                        <button
                          type="button"
                          onClick={() => handleRemoveDirectory(dir)}
                          className="p-1.5 text-[#777381] hover:text-[#FF667A] hover:bg-[#FF667A]/10 rounded-lg transition-colors cursor-pointer"
                          title="Remove folder"
                          aria-label="Remove folder from library"
                        >
                          <Trash2 className="w-3.5 h-3.5" />
                        </button>
                      )}
                    </div>
                  </div>
                ))}
              </div>

              <div className="flex gap-2">
                <input
                  type="text"
                  value={newDirInput}
                  onChange={(e) => setNewDirInput(e.target.value)}
                  onKeyDown={(e) => {
                    if (e.key === 'Enter') {
                      e.preventDefault();
                      handleAddDirectory();
                    }
                  }}
                  placeholder="Enter folder path (e.g. D:\Music)..."
                  className="flex-1 h-9 px-3 rounded-xl bg-[#07060A]/80 border border-white/[0.08] focus:border-[var(--accent)]/50 text-xs font-mono text-[#F4F2F7] placeholder-[#65616F] focus:outline-none"
                />
                <button
                  type="button"
                  onClick={handleBrowseMusicDir}
                  className="h-9 flex items-center gap-1.5 px-3 rounded-xl bg-white/[0.04] hover:bg-white/[0.08] text-[#F4F2F7] border border-white/[0.08] text-xs font-medium shrink-0 cursor-pointer"
                >
                  <FolderOpen className="w-3.5 h-3.5 text-[#E8C77A]" />
                  <span>Browse</span>
                </button>
                <button
                  type="button"
                  onClick={handleAddDirectory}
                  disabled={!newDirInput.trim()}
                  className="h-9 flex items-center gap-1 px-3.5 rounded-xl bg-[var(--accent)] hover:opacity-95 disabled:bg-white/[0.04] disabled:text-[#65616F] text-[var(--accent-contrast,#000000)] font-semibold text-xs shrink-0 cursor-pointer"
                >
                  <Plus className="w-3.5 h-3.5" />
                  <span>Add</span>
                </button>
              </div>
            </div>

            {/* Download Storage Destination */}
            <div className={`p-5 rounded-2xl border space-y-4 shadow-sm ${cardSurface}`}>
              <div className="flex items-center justify-between gap-3">
                <div className="flex items-center gap-3">
                  <div className="w-8 h-8 rounded-lg bg-white/[0.04] border border-white/[0.06] flex items-center justify-center text-[#AAA6B2]">
                    <Download className="w-4 h-4" />
                  </div>
                  <div>
                    <h3 className="text-xs font-semibold text-[#F4F2F7]">Download Destination</h3>
                    <p className="text-[11px] text-[#777381]">Where tracks from the Downloader are saved</p>
                  </div>
                </div>

                <div className="flex items-center gap-1.5">
                  <button
                    type="button"
                    onClick={() => openInExplorer(settings.download_directory)}
                    className="h-8 flex items-center gap-1.5 px-2.5 rounded-lg bg-white/[0.04] hover:bg-white/[0.08] text-xs text-[#AAA6B2] hover:text-[#F4F2F7] border border-white/[0.08] cursor-pointer"
                  >
                    <FolderOpen className="w-3.5 h-3.5" />
                    <span>Open</span>
                  </button>
                  <button
                    type="button"
                    onClick={handleResetDownloadDir}
                    className="h-8 flex items-center gap-1.5 px-2.5 rounded-lg bg-white/[0.04] hover:bg-white/[0.08] text-xs text-[#777381] hover:text-[#F4F2F7] border border-white/[0.08] cursor-pointer"
                  >
                    <RotateCcw className="w-3.5 h-3.5" />
                    <span>Reset</span>
                  </button>
                </div>
              </div>

              <div className="flex gap-2">
                <input
                  type="text"
                  value={downloadDirInput}
                  onChange={(e) => setDownloadDirInput(e.target.value)}
                  onKeyDown={(e) => {
                    if (e.key === 'Enter') {
                      e.preventDefault();
                      handleSaveDownloadDir();
                    }
                  }}
                  placeholder="Enter download folder path..."
                  className="flex-1 h-9 px-3 rounded-xl bg-[#07060A]/80 border border-white/[0.08] focus:border-[var(--accent)]/50 text-xs font-mono text-[#F4F2F7] placeholder-[#65616F] focus:outline-none"
                />
                <button
                  type="button"
                  onClick={handleBrowseDownloadDir}
                  className="h-9 flex items-center gap-1.5 px-3 rounded-xl bg-white/[0.04] hover:bg-white/[0.08] text-[#F4F2F7] border border-white/[0.08] text-xs font-medium shrink-0 cursor-pointer"
                >
                  <FolderOpen className="w-3.5 h-3.5 text-[#E8C77A]" />
                  <span>Browse</span>
                </button>
                <button
                  type="button"
                  onClick={handleSaveDownloadDir}
                  disabled={!downloadDirInput.trim() || downloadDirInput === settings.download_directory}
                  className="h-9 px-3.5 rounded-xl bg-[var(--accent)] hover:opacity-95 disabled:bg-white/[0.04] disabled:text-[#65616F] text-[var(--accent-contrast,#000000)] font-semibold text-xs shrink-0 cursor-pointer"
                >
                  Save
                </button>
              </div>
            </div>
          </div>
        )}

        {/* TAB 2: APPEARANCE */}
        {activeTab === 'appearance' && (
          <div className={`p-5 rounded-2xl border space-y-5 shadow-sm ${cardSurface}`}>
            <div className="space-y-3">
              <div>
                <h3 className="text-xs font-semibold text-[#F4F2F7]">Panel Material</h3>
                <p className="text-[11px] text-[#777381]">Choose solid dark panels or translucent adaptive glass</p>
              </div>

              <div className="grid grid-cols-1 sm:grid-cols-2 gap-3">
                <button
                  type="button"
                  onClick={() => setThemeAppearance('default')}
                  className={`p-3.5 rounded-xl border text-left transition-colors cursor-pointer flex items-center justify-between gap-3 ${
                    !isGlass
                      ? 'bg-[var(--accent-muted)] border-[var(--accent)]/50'
                      : 'bg-[#141419] border-white/[0.06] hover:border-white/[0.12]'
                  }`}
                >
                  <div className="flex items-center gap-3">
                    <div
                      className={`w-8 h-8 rounded-lg flex items-center justify-center border ${
                        !isGlass
                          ? 'bg-[var(--accent)]/20 border-[var(--accent)]/40 text-[var(--accent)]'
                          : 'bg-white/[0.04] border-white/[0.08] text-[#94A3B8]'
                      }`}
                    >
                      <Layers className="w-4 h-4" />
                    </div>
                    <div>
                      <span className="text-xs font-semibold text-[#F8FAFC] block">Classic Obsidian</span>
                      <span className="text-[11px] text-[#777381]">Solid opaque dark panels</span>
                    </div>
                  </div>
                  {!isGlass && (
                    <span className="w-4 h-4 rounded-full bg-[var(--accent)] flex items-center justify-center shrink-0">
                      <Check className="w-2.5 h-2.5 text-black stroke-[3]" />
                    </span>
                  )}
                </button>

                <button
                  type="button"
                  onClick={() => setThemeAppearance('aura_glass')}
                  className={`p-3.5 rounded-xl border text-left transition-colors cursor-pointer flex items-center justify-between gap-3 ${
                    isGlass
                      ? 'bg-[var(--accent-muted)] border-[var(--accent)]/50'
                      : 'bg-[#141419] border-white/[0.06] hover:border-white/[0.12]'
                  }`}
                >
                  <div className="flex items-center gap-3">
                    <div
                      className={`w-8 h-8 rounded-lg flex items-center justify-center border ${
                        isGlass
                          ? 'bg-[var(--accent)]/20 border-[var(--accent)]/40 text-[var(--accent)]'
                          : 'bg-white/[0.04] border-white/[0.08] text-[#94A3B8]'
                      }`}
                    >
                      <Sparkles className="w-4 h-4" />
                    </div>
                    <div>
                      <span className="text-xs font-semibold text-[#F8FAFC] block">Vibrant Aura Glass</span>
                      <span className="text-[11px] text-[#777381]">Translucent song-reactive blur</span>
                    </div>
                  </div>
                  {isGlass && (
                    <span className="w-4 h-4 rounded-full bg-[var(--accent)] flex items-center justify-center shrink-0">
                      <Check className="w-2.5 h-2.5 text-black stroke-[3]" />
                    </span>
                  )}
                </button>
              </div>
            </div>

            <div className="pt-4 border-t border-white/[0.06] space-y-3">
              <div>
                <h3 className="text-xs font-semibold text-[#F4F2F7]">Accent Palette</h3>
                <p className="text-[11px] text-[#777381]">Highlight color used across controls and indicators</p>
              </div>

              <div className="grid grid-cols-2 sm:grid-cols-4 gap-2.5">
                {ACCENT_PALETTES.map((pal) => {
                  const isSelected = accentColor === pal.id;
                  return (
                    <button
                      key={pal.id}
                      type="button"
                      onClick={() => setAccentColor(pal.id)}
                      className={`p-3 rounded-xl border text-left transition-colors cursor-pointer flex items-center gap-2.5 ${
                        isSelected
                          ? 'bg-white/[0.08] border-white/[0.22]'
                          : 'bg-[#141419] border-white/[0.06] hover:border-white/[0.12]'
                      }`}
                    >
                      <span
                        className="w-4 h-4 rounded-full flex items-center justify-center shrink-0"
                        style={{ backgroundColor: pal.dot }}
                      >
                        {isSelected && <Check className="w-2.5 h-2.5 text-black stroke-[3]" />}
                      </span>
                      <span className="text-xs font-medium text-[#F8FAFC] truncate">{pal.label}</span>
                    </button>
                  );
                })}
              </div>
            </div>
          </div>
        )}

        {/* TAB 3: AUDIO & SMART PAUSE */}
        {activeTab === 'audio' && (
          <div className="space-y-4">
            {/* Playback Output & Crossfade */}
            <div className={`p-5 rounded-2xl border space-y-4 shadow-sm ${cardSurface}`}>
              <div className="grid grid-cols-1 md:grid-cols-2 gap-5">
                {/* Output Device */}
                <div className="space-y-2">
                  <div className="flex items-center gap-2">
                    <Volume2 className="w-4 h-4 text-[var(--accent)]" />
                    <h3 className="text-xs font-semibold text-[#F4F2F7]">Audio Output Device</h3>
                  </div>
                  <select
                    value={selectedAudioDevice}
                    onChange={(e) => handleDeviceChange(e.target.value)}
                    aria-label="Audio output device"
                    className="w-full h-9 px-3 rounded-xl bg-[#07060A]/80 border border-white/[0.08] text-xs text-[#F4F2F7] focus:outline-none focus:border-[var(--accent)]/50 cursor-pointer"
                  >
                    <option value="default">System Default</option>
                    {audioDevices.map((dev) => (
                      <option key={dev.deviceId} value={dev.deviceId}>
                        {dev.label || `Audio Output (${dev.deviceId.slice(0, 8)})`}
                      </option>
                    ))}
                  </select>
                </div>

                {/* Smooth Crossfade */}
                <div className="space-y-2">
                  <div className="flex items-center justify-between">
                    <div className="flex items-center gap-2">
                      <Sliders className="w-4 h-4 text-[var(--accent)]" />
                      <h3 className="text-xs font-semibold text-[#F4F2F7]">Track Crossfade</h3>
                    </div>
                    <span className="font-mono text-xs text-[var(--accent)] font-semibold">
                      {crossfadeDuration === 0 ? 'Off' : `${crossfadeDuration}s`}
                    </span>
                  </div>
                  <input
                    type="range"
                    min="0"
                    max="12"
                    step="1"
                    value={crossfadeDuration}
                    onChange={(e) => setCrossfadeDuration(parseInt(e.target.value, 10))}
                    aria-label="Crossfade duration slider"
                    className="w-full h-1.5 rounded-lg appearance-none cursor-pointer accent-[var(--accent)] bg-white/[0.1]"
                  />
                  <div className="flex justify-between text-[10px] font-mono text-[#65616F]">
                    <span>Off</span>
                    <span>6s</span>
                    <span>12s</span>
                  </div>
                </div>
              </div>
            </div>

            {/* Smart Playback (Auto-Pause on Desktop Audio) */}
            <div className={`p-5 rounded-2xl border space-y-5 shadow-sm ${cardSurface}`}>
              <div className="flex items-center justify-between gap-3 pb-3 border-b border-white/[0.06]">
                <div className="flex items-center gap-3 min-w-0">
                  <div className="w-8 h-8 rounded-lg bg-[#1C1B24] border border-white/[0.06] flex items-center justify-center shrink-0">
                    <Radio
                      className={`w-4 h-4 ${
                        smartPlaybackSettings?.enabled ? 'text-[var(--accent)]' : 'text-[#777381]'
                      }`}
                    />
                  </div>
                  <div className="min-w-0">
                    <div className="flex items-center gap-2">
                      <h3 className="text-xs font-semibold text-[#F4F2F7]">Smart Playback</h3>
                      {smartPlaybackStatus?.is_external_audio_active && (
                        <span className="inline-flex items-center gap-1 font-mono text-[10px] px-2 py-0.5 rounded-full bg-[var(--accent-muted)] border border-[var(--accent-border)] text-[var(--accent)]">
                          <span className="w-1.5 h-1.5 rounded-full bg-[var(--accent)] animate-pulse" />
                          External Audio Active
                        </span>
                      )}
                    </div>
                    <p className="text-[11px] text-[#777381] truncate">
                      Pause music automatically when other desktop apps play audio
                    </p>
                  </div>
                </div>

                {smartPlaybackSettings && (
                  <ToggleSwitch
                    checked={smartPlaybackSettings.enabled}
                    onChange={() => void setSmartPlaybackEnabled(!smartPlaybackSettings.enabled)}
                    label="Enable Smart Playback"
                  />
                )}
              </div>

              {smartPlaybackSettings && (
                <div className="space-y-4">
                  {/* Auto-Pause & Auto-Resume */}
                  <div className="grid grid-cols-1 sm:grid-cols-2 gap-3">
                    <div className="px-3.5 py-3 rounded-xl bg-white/[0.02] border border-white/[0.06] flex items-center justify-between gap-3">
                      <div>
                        <div className="text-xs font-medium text-[#F4F2F7]">Auto-Pause</div>
                        <div className="text-[11px] text-[#777381]">Pause when other audio starts</div>
                      </div>
                      <ToggleSwitch
                        checked={smartPlaybackSettings.auto_pause}
                        onChange={() =>
                          void updateSmartPlaybackSettings({
                            ...smartPlaybackSettings,
                            auto_pause: !smartPlaybackSettings.auto_pause,
                          })
                        }
                        label="Auto-Pause Music"
                      />
                    </div>

                    <div className="px-3.5 py-3 rounded-xl bg-white/[0.02] border border-white/[0.06] flex items-center justify-between gap-3">
                      <div>
                        <div className="text-xs font-medium text-[#F4F2F7]">Auto-Resume</div>
                        <div className="text-[11px] text-[#777381]">Resume after external audio stops</div>
                      </div>
                      <ToggleSwitch
                        checked={smartPlaybackSettings.auto_resume}
                        onChange={() =>
                          void updateSmartPlaybackSettings({
                            ...smartPlaybackSettings,
                            auto_resume: !smartPlaybackSettings.auto_resume,
                          })
                        }
                        label="Auto-Resume Music"
                      />
                    </div>
                  </div>

                  {/* Timing & Sensitivity */}
                  <div className="grid grid-cols-1 md:grid-cols-3 gap-3">
                    <div className="p-3 rounded-xl bg-white/[0.02] border border-white/[0.06] space-y-2">
                      <div className="flex items-center justify-between text-xs">
                        <span className="font-medium text-[#F4F2F7]">Resume Delay</span>
                        <span className="font-mono text-[var(--accent)]">
                          {(smartPlaybackSettings.resume_delay_ms / 1000).toFixed(1)}s
                        </span>
                      </div>
                      <input
                        type="range"
                        min="0"
                        max="6000"
                        step="250"
                        value={smartPlaybackSettings.resume_delay_ms}
                        onChange={(e) =>
                          void updateSmartPlaybackSettings({
                            ...smartPlaybackSettings,
                            resume_delay_ms: Number(e.target.value),
                          })
                        }
                        className="w-full h-1.5 bg-white/[0.08] rounded-lg appearance-none cursor-pointer accent-[var(--accent)]"
                      />
                    </div>

                    <div className="p-3 rounded-xl bg-white/[0.02] border border-white/[0.06] space-y-2">
                      <div className="flex items-center justify-between text-xs">
                        <span className="font-medium text-[#F4F2F7]">Trigger Duration</span>
                        <span className="font-mono text-[var(--accent)]">
                          {smartPlaybackSettings.min_audio_duration_ms}ms
                        </span>
                      </div>
                      <input
                        type="range"
                        min="300"
                        max="3000"
                        step="100"
                        value={smartPlaybackSettings.min_audio_duration_ms}
                        onChange={(e) =>
                          void updateSmartPlaybackSettings({
                            ...smartPlaybackSettings,
                            min_audio_duration_ms: Number(e.target.value),
                          })
                        }
                        className="w-full h-1.5 bg-white/[0.08] rounded-lg appearance-none cursor-pointer accent-[var(--accent)]"
                      />
                    </div>

                    <div className="p-3 rounded-xl bg-white/[0.02] border border-white/[0.06] space-y-2">
                      <div className="text-xs font-medium text-[#F4F2F7]">Peak Sensitivity</div>
                      <div className="grid grid-cols-3 gap-1">
                        {[
                          { label: 'High', value: 0.002, active: smartPlaybackSettings.activity_threshold <= 0.003 },
                          {
                            label: 'Normal',
                            value: 0.005,
                            active:
                              smartPlaybackSettings.activity_threshold > 0.003 &&
                              smartPlaybackSettings.activity_threshold < 0.01,
                          },
                          { label: 'Low', value: 0.015, active: smartPlaybackSettings.activity_threshold >= 0.01 },
                        ].map((opt) => (
                          <button
                            key={opt.label}
                            type="button"
                            onClick={() =>
                              void updateSmartPlaybackSettings({
                                ...smartPlaybackSettings,
                                activity_threshold: opt.value,
                              })
                            }
                            className={`h-7 rounded-lg text-[11px] font-medium border transition-colors cursor-pointer ${
                              opt.active
                                ? 'bg-[var(--accent-muted)] border-[var(--accent-border)] text-[var(--accent)]'
                                : 'bg-white/[0.04] border-white/[0.08] text-[#AAA6B2] hover:text-[#F4F2F7]'
                            }`}
                          >
                            {opt.label}
                          </button>
                        ))}
                      </div>
                    </div>
                  </div>

                  {/* Desktop Audio Sources: Exclude / Include Management */}
                  <div className="p-4 rounded-xl bg-white/[0.02] border border-white/[0.06] space-y-3">
                    <div>
                      <h4 className="text-xs font-semibold text-[#F4F2F7]">
                        Excluded Audio Sources
                      </h4>
                      <p className="text-[11px] text-[#777381]">
                        Excluded programs never pause your music. Click an excluded program to include it again.
                      </p>
                    </div>

                    {/* Quick Presets (Toggle Exclude / Include) */}
                    <div className="flex flex-wrap items-center gap-1.5 text-[11px]">
                      <span className="text-[#777381] mr-0.5">Presets:</span>
                      {QUICK_EXCLUDE_APPS.map((quickApp) => {
                        const excluded = isAppExcluded(quickApp);
                        return (
                          <button
                            key={quickApp}
                            type="button"
                            onClick={() => void handleToggleAppExclusion(quickApp)}
                            title={excluded ? `Include ${quickApp}` : `Exclude ${quickApp}`}
                            className={`px-2 py-0.5 rounded-md border text-[10px] font-mono transition-colors cursor-pointer ${
                              excluded
                                ? 'bg-[#E8C77A]/12 border-[#E8C77A]/35 text-[#E8C77A] hover:bg-white/[0.06] hover:text-[#F4F2F7]'
                                : 'bg-white/[0.04] border-white/[0.08] text-[#AAA6B2] hover:text-[var(--accent)] hover:border-[var(--accent-border)]'
                            }`}
                          >
                            {excluded ? `× ${quickApp}` : `+ ${quickApp}`}
                          </button>
                        );
                      })}
                    </div>

                    {/* Custom Process Exclude Input */}
                    <div className="flex items-center gap-2">
                      <input
                        type="text"
                        placeholder="Add process name (e.g. game.exe)"
                        value={newExcludedAppInput}
                        onChange={(e) => setNewExcludedAppInput(e.target.value)}
                        onKeyDown={(e) => {
                          if (e.key === 'Enter') void handleExcludeApp();
                        }}
                        className="flex-1 h-8 px-3 rounded-lg bg-[#07060A]/80 border border-white/[0.08] text-xs text-[#F4F2F7] placeholder-[#555260] focus:outline-none focus:border-[var(--accent)]/50 font-mono"
                      />
                      <button
                        type="button"
                        onClick={() => void handleExcludeApp()}
                        disabled={!newExcludedAppInput.trim()}
                        className="h-8 px-3.5 rounded-lg bg-white/[0.05] hover:bg-white/[0.1] disabled:opacity-40 text-xs font-medium text-[#E2E8F0] border border-white/[0.08] cursor-pointer"
                      >
                        Exclude
                      </button>
                    </div>

                    {/* Active Excluded List with Include Action */}
                    <div className="flex flex-wrap gap-1.5 pt-0.5">
                      {smartPlaybackSettings.excluded_applications.length === 0 ? (
                        <span className="text-[11px] text-[#555260] italic">
                          No excluded programs — all desktop audio triggers Smart Playback
                        </span>
                      ) : (
                        smartPlaybackSettings.excluded_applications.map((app) => (
                          <span
                            key={app}
                            className="inline-flex items-center gap-1.5 pl-2.5 pr-1.5 py-1 rounded-lg bg-[#E8C77A]/10 border border-[#E8C77A]/25 text-[11px] font-mono text-[#E8C77A]"
                          >
                            <span>{app}</span>
                            <button
                              type="button"
                              onClick={() => void handleIncludeApp(app)}
                              className="inline-flex items-center gap-0.5 px-1.5 py-0.5 rounded bg-white/[0.08] hover:bg-[var(--accent)] text-[#F8FAFC] hover:text-black text-[10px] font-sans font-medium transition-colors cursor-pointer"
                              title={`Include ${app} in Smart Playback`}
                            >
                              <X className="w-2.5 h-2.5" />
                              <span>Include</span>
                            </button>
                          </span>
                        ))
                      )}
                    </div>
                  </div>

                  {/* Live Windows Audio Sessions */}
                  <div className="p-4 rounded-xl bg-white/[0.02] border border-white/[0.06] space-y-3">
                    <div className="flex items-center justify-between">
                      <div>
                        <h4 className="text-xs font-semibold text-[#F4F2F7]">
                          Desktop Audio Sources
                        </h4>
                        <p className="text-[11px] text-[#777381]">
                          Live Windows audio sessions — exclude or re-include any program
                        </p>
                      </div>
                      <button
                        type="button"
                        onClick={() => void refreshSmartPlaybackStatus()}
                        className="flex items-center gap-1 text-[11px] text-[#94A3B8] hover:text-[var(--accent)] transition-colors cursor-pointer"
                      >
                        <RefreshCw className="w-3 h-3" />
                        <span>Refresh</span>
                      </button>
                    </div>

                    <div className="space-y-1.5 max-h-56 overflow-y-auto pr-1">
                      {smartPlaybackStatus?.active_sessions &&
                      smartPlaybackStatus.active_sessions.length > 0 ? (
                        smartPlaybackStatus.active_sessions.map((sess) => {
                          const excluded = isAppExcluded(sess.process_name);
                          return (
                            <div
                              key={`${sess.pid}_${sess.session_id}`}
                              className={`flex items-center justify-between p-2.5 rounded-lg border text-xs transition-colors ${
                                excluded
                                  ? 'bg-[#E8C77A]/[0.04] border-[#E8C77A]/20 text-[#94A3B8]'
                                  : sess.is_producing_audio
                                  ? 'bg-[var(--accent-muted)]/40 border-[var(--accent-border)] text-[#F4F2F7]'
                                  : 'bg-white/[0.01] border-white/[0.05] text-[#888594]'
                              }`}
                            >
                              <div className="flex items-center gap-2.5 min-w-0">
                                <span
                                  className={`w-2 h-2 rounded-full shrink-0 ${
                                    excluded
                                      ? 'bg-[#E8C77A]/60'
                                      : sess.is_producing_audio
                                      ? 'bg-[var(--accent)] shadow-[0_0_8px_var(--accent-glow)]'
                                      : sess.state === 'Active'
                                      ? 'bg-emerald-400/50'
                                      : 'bg-[#555260]'
                                  }`}
                                />
                                <div className="min-w-0">
                                  <div className="font-medium truncate text-[#F4F2F7]">
                                    {sess.display_name}
                                  </div>
                                  <div className="text-[10px] font-mono text-[#64748B] truncate">
                                    {sess.process_name} • PID {sess.pid}
                                  </div>
                                </div>
                              </div>

                              <div className="flex items-center gap-3 shrink-0">
                                <div className="w-16 h-1.5 rounded-full bg-white/[0.06] overflow-hidden">
                                  <div
                                    className="h-full bg-[var(--accent)] transition-all duration-100"
                                    style={{
                                      width: `${Math.min(100, Math.round(sess.peak_level * 100))}%`,
                                    }}
                                  />
                                </div>

                                <button
                                  type="button"
                                  onClick={() => void handleToggleAppExclusion(sess.process_name)}
                                  className={`min-w-[62px] text-[10px] font-medium px-2.5 py-1 rounded-md border transition-colors cursor-pointer ${
                                    excluded
                                      ? 'bg-[var(--accent-muted)] border-[var(--accent-border)] text-[var(--accent)] hover:bg-[var(--accent)] hover:text-black'
                                      : 'bg-white/[0.04] border-white/[0.08] text-[#CBD5E1] hover:bg-[#E8C77A]/15 hover:border-[#E8C77A]/35 hover:text-[#E8C77A]'
                                  }`}
                                >
                                  {excluded ? 'Include' : 'Exclude'}
                                </button>
                              </div>
                            </div>
                          );
                        })
                      ) : (
                        <div className="text-[11px] text-[#555260] italic py-2">
                          No active external audio sessions detected
                        </div>
                      )}
                    </div>
                  </div>
                </div>
              )}
            </div>
          </div>
        )}

        {/* TAB 4: UPDATES & SHORTCUTS */}
        {activeTab === 'updates' && (
          <div className="space-y-4">
            {/* Application Updates */}
            <div className={`p-5 rounded-2xl border space-y-4 shadow-sm ${cardSurface}`}>
              <div className="flex flex-col sm:flex-row sm:items-center justify-between gap-3">
                <div className="flex items-center gap-3">
                  <img
                    src="/app-icon.png"
                    alt="MusicVault"
                    className="w-8 h-8 rounded-lg object-contain bg-white/[0.04] p-1 border border-white/[0.06]"
                  />
                  <div>
                    <div className="flex items-center gap-2">
                      <h3 className="text-xs font-semibold text-[#F4F2F7]">Application Updates</h3>
                      <span className="font-mono text-[10px] px-2 py-0.5 rounded bg-white/[0.04] border border-white/[0.08] text-[#AAA6B2]">
                        v{currentVersion}
                      </span>
                    </div>
                    <p className="text-[11px] text-[#777381]">
                      Signed automatic desktop releases via GitHub
                    </p>
                  </div>
                </div>

                <div className="flex items-center gap-2 shrink-0">
                  {updateStatus === 'up-to-date' && (
                    <span className="inline-flex items-center gap-1 px-2.5 py-1 rounded-lg bg-[var(--accent-muted)] border border-[var(--accent-border)] text-[11px] font-medium text-[var(--accent)]">
                      <Check className="w-3 h-3" />
                      <span>Up to date</span>
                    </span>
                  )}

                  <button
                    type="button"
                    onClick={() => void checkForUpdates(false)}
                    disabled={
                      updateStatus === 'checking' ||
                      updateStatus === 'downloading' ||
                      updateStatus === 'installing'
                    }
                    className="h-8 flex items-center gap-1.5 px-3 rounded-lg bg-white/[0.04] hover:bg-white/[0.08] border border-white/[0.08] text-xs font-medium text-[#F4F2F7] disabled:opacity-50 cursor-pointer"
                  >
                    <RefreshCw
                      className={`w-3.5 h-3.5 ${
                        updateStatus === 'checking' ? 'animate-spin text-[var(--accent)]' : ''
                      }`}
                    />
                    <span>{updateStatus === 'checking' ? 'Checking...' : 'Check for Updates'}</span>
                  </button>

                  {(updateStatus === 'update-available' || (updateStatus === 'error' && updateInfo)) && (
                    <>
                      <button
                        type="button"
                        onClick={dismissUpdate}
                        className="h-8 px-2.5 rounded-lg bg-white/[0.04] hover:bg-white/[0.08] text-[#AAA6B2] text-xs border border-white/[0.08] cursor-pointer"
                      >
                        Later
                      </button>
                      <button
                        type="button"
                        onClick={() => void downloadAndInstall()}
                        className="h-8 flex items-center gap-1.5 px-3.5 rounded-lg bg-[var(--accent)] text-[var(--accent-contrast,#000000)] font-semibold text-xs cursor-pointer"
                      >
                        <ArrowDownCircle className="w-3.5 h-3.5" />
                        <span>Update to v{updateInfo?.version}</span>
                      </button>
                    </>
                  )}

                  {updateStatus === 'completed' && (
                    <button
                      type="button"
                      onClick={() => void restartApp()}
                      className="h-8 flex items-center gap-1.5 px-3.5 rounded-lg bg-[var(--accent)] text-[var(--accent-contrast,#000000)] font-semibold text-xs cursor-pointer"
                    >
                      <RotateCcw className="w-3.5 h-3.5" />
                      <span>Restart to Apply</span>
                    </button>
                  )}
                </div>
              </div>

              {(updateStatus === 'downloading' || updateStatus === 'installing') && (
                <div className="p-3 rounded-xl bg-[#07060A]/80 border border-white/[0.08] space-y-2">
                  <div className="flex items-center justify-between text-xs">
                    <span className="text-[#AAA6B2] flex items-center gap-2">
                      <Loader2 className="w-3.5 h-3.5 text-[var(--accent)] animate-spin" />
                      <span>
                        {updateStatus === 'downloading'
                          ? 'Downloading update...'
                          : 'Installing update...'}
                      </span>
                    </span>
                    <span className="font-mono text-[var(--accent)]">
                      {updateProgress.percent > 0 ? `${updateProgress.percent}%` : ''}
                    </span>
                  </div>
                  <div className="w-full h-1.5 rounded-full bg-[#1C1B24] overflow-hidden">
                    <div
                      className="h-full bg-[var(--accent)] transition-all duration-200 rounded-full"
                      style={{ width: `${Math.max(5, updateProgress.percent)}%` }}
                    />
                  </div>
                </div>
              )}

              {updateInfo && (
                <div className="p-3.5 rounded-xl bg-[#07060A]/80 border border-white/[0.08] space-y-2">
                  <div className="flex items-center justify-between text-xs">
                    <span className="font-semibold text-[#F4F2F7]">
                      Release Notes — v{updateInfo.version}
                    </span>
                    {updateInfo.date && (
                      <span className="text-[10px] text-[#65616F]">
                        {new Date(updateInfo.date).toLocaleDateString()}
                      </span>
                    )}
                  </div>
                  {updateInfo.body && (
                    <div className="text-xs text-[#AAA6B2] whitespace-pre-wrap leading-relaxed max-h-36 overflow-y-auto no-scrollbar">
                      {updateInfo.body}
                    </div>
                  )}
                </div>
              )}

              {updateError && (
                <div className="p-3 rounded-xl bg-[#FF667A]/10 border border-[#FF667A]/25 flex items-center justify-between gap-3">
                  <div className="flex items-center gap-2 text-xs text-[#FF667A] min-w-0">
                    <AlertCircle className="w-4 h-4 shrink-0" />
                    <span className="truncate">{updateError}</span>
                  </div>
                  <button
                    type="button"
                    onClick={() =>
                      updateInfo ? void downloadAndInstall() : void checkForUpdates(false)
                    }
                    className="text-[11px] font-semibold text-[#FF667A] hover:underline shrink-0 cursor-pointer"
                  >
                    Retry
                  </button>
                </div>
              )}
            </div>

            {/* Keyboard Shortcuts */}
            <div className={`p-5 rounded-2xl border space-y-3 shadow-sm ${cardSurface}`}>
              <div className="flex items-center gap-2">
                <Keyboard className="w-4 h-4 text-[var(--accent)]" />
                <h3 className="text-xs font-semibold text-[#F4F2F7]">Keyboard Shortcuts</h3>
              </div>

              <div className="grid grid-cols-1 sm:grid-cols-2 lg:grid-cols-3 gap-2">
                {KEYBOARD_SHORTCUTS.map((sc) => (
                  <div
                    key={sc.key}
                    className="flex items-center justify-between px-3 py-2 rounded-xl bg-[#07060A]/80 border border-white/[0.06]"
                  >
                    <span className="text-xs text-[#AAA6B2]">{sc.desc}</span>
                    <kbd className="px-2 py-0.5 rounded bg-white/[0.06] border border-white/[0.08] font-mono text-[10px] text-[var(--accent)] font-semibold">
                      {sc.key}
                    </kbd>
                  </div>
                ))}
              </div>
            </div>
          </div>
        )}
      </div>
    </div>
  );
};
