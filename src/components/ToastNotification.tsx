import React, { useState } from 'react';
import { AnimatePresence, motion } from 'framer-motion';
import { Disc3, X } from 'lucide-react';
import { usePlayer } from '../context/PlayerContext';
import { getTrackColor } from '../utils/helpers';

export const ToastNotification: React.FC = () => {
  const { toast } = usePlayer();
  const [dismissedId, setDismissedId] = useState<string | null>(null);

  const visibleToast = toast && toast.id !== dismissedId ? toast : null;
  const trackColor = visibleToast ? getTrackColor(visibleToast.title, visibleToast.subtitle) : null;

  return (
    <div className="fixed bottom-[88px] right-6 z-50 pointer-events-none select-none">
      <AnimatePresence mode="popLayout">
        {visibleToast && trackColor && (
          <motion.div
            key={visibleToast.id}
            initial={{ opacity: 0, y: 12, scale: 0.96 }}
            animate={{ opacity: 1, y: 0, scale: 1 }}
            exit={{ opacity: 0, y: 8, scale: 0.96 }}
            transition={{ duration: 0.18, ease: [0.23, 1, 0.32, 1] }}
            className="pointer-events-auto group flex flex-col rounded-xl bg-[#121217]/95 backdrop-blur-2xl border border-white/[0.09] shadow-[inset_0_1px_0_rgba(255,255,255,0.08),0_16px_40px_rgba(0,0,0,0.75)] max-w-sm overflow-hidden"
          >
            <div className="flex items-center gap-3 pl-3.5 pr-2.5 py-2.5">
              <div className="w-9 h-9 rounded-lg overflow-hidden shrink-0 border border-white/[0.08] bg-[#08080B]">
                {visibleToast.cover ? (
                  <img src={visibleToast.cover} alt="" className="w-full h-full object-cover" />
                ) : (
                  <div
                    className="w-full h-full flex items-center justify-center font-bold text-xs"
                    style={{ background: trackColor.bg, color: trackColor.text }}
                  >
                    <Disc3 className="w-4 h-4" style={{ color: 'var(--song-accent, var(--accent))' }} />
                  </div>
                )}
              </div>

              <div className="flex flex-col min-w-0 flex-1 pr-1">
                <span className="text-xs font-semibold text-[#F8FAFC] truncate">{visibleToast.title}</span>
                <span className="text-[11px] text-[#94A3B8] truncate">{visibleToast.subtitle}</span>
              </div>

              <button
                type="button"
                onClick={() => setDismissedId(visibleToast.id)}
                className="p-1 rounded-md text-[#64748B] hover:text-[#F8FAFC] hover:bg-white/[0.08] opacity-60 group-hover:opacity-100 transition-[opacity,background-color,color] duration-150 cursor-pointer shrink-0"
                aria-label="Dismiss notification"
              >
                <X className="w-3.5 h-3.5" />
              </button>
            </div>

            {/* Shrinking duration progress bar at the bottom */}
            <div className="w-full h-0.5 bg-white/[0.05] overflow-hidden">
              <div
                className="h-full animate-toast-progress"
                style={{ backgroundColor: 'var(--song-accent, var(--accent))' }}
              />
            </div>
          </motion.div>
        )}
      </AnimatePresence>
    </div>
  );
};
