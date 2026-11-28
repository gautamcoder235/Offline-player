import React from 'react';

interface ErrorBoundaryProps {
  children: React.ReactNode;
}

interface ErrorBoundaryState {
  hasError: boolean;
  error: Error | null;
}

export class ErrorBoundary extends React.Component<ErrorBoundaryProps, ErrorBoundaryState> {
  constructor(props: ErrorBoundaryProps) {
    super(props);
    this.state = { hasError: false, error: null };
  }

  static getDerivedStateFromError(error: Error): ErrorBoundaryState {
    return { hasError: true, error };
  }

  componentDidCatch(error: Error, info: React.ErrorInfo): void {
    console.error('MusicVault UI ErrorBoundary caught:', error, info);
  }

  render() {
    if (this.state.hasError) {
      return (
        <div className="h-screen w-screen flex flex-col items-center justify-center bg-[#08080B] text-[#F4F2F7] p-6 select-none">
          <div className="max-w-md w-full rounded-2xl bg-[#13121A] border border-white/[0.08] p-6 shadow-2xl space-y-4 text-center">
            <div className="w-12 h-12 mx-auto rounded-xl bg-[#FF667A]/15 border border-[#FF667A]/30 flex items-center justify-center text-[#FF667A] text-lg font-bold">
              !
            </div>
            <div>
              <h2 className="text-base font-bold text-[#F4F2F7]">MusicVault Encountered an Error</h2>
              <p className="text-xs text-[#9A96A5] mt-1.5 break-words">
                {this.state.error?.message || 'An unexpected rendering error occurred.'}
              </p>
            </div>
            <div className="flex items-center justify-center gap-2.5 pt-2">
              <button
                type="button"
                onClick={() => window.location.reload()}
                className="px-4 py-2 rounded-xl bg-[var(--accent,#19E6A0)] text-black text-xs font-bold hover:opacity-90 transition cursor-pointer"
              >
                Restart Player
              </button>
              <button
                type="button"
                onClick={() => this.setState({ hasError: false, error: null })}
                className="px-4 py-2 rounded-xl bg-white/[0.06] hover:bg-white/[0.1] border border-white/[0.08] text-xs font-medium text-[#F4F2F7] transition cursor-pointer"
              >
                Try Recover
              </button>
            </div>
          </div>
        </div>
      );
    }

    return this.props.children;
  }
}
