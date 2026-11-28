use notify::{Event, EventKind, RecommendedWatcher, RecursiveMode, Result as NotifyResult, Watcher};
use std::collections::HashSet;
use std::path::{Path, PathBuf};
use std::sync::mpsc;
use std::sync::{LazyLock, Mutex};
use std::thread;
use std::time::{Duration, Instant};
use tauri::{AppHandle, Emitter};

static WATCHED_DIRS_SENDER: LazyLock<Mutex<Option<mpsc::Sender<Vec<PathBuf>>>>> =
    LazyLock::new(|| Mutex::new(None));

fn is_relevant_audio_event(event: &Event) -> bool {
    match event.kind {
        EventKind::Create(_) | EventKind::Remove(_) | EventKind::Modify(_) => {}
        _ => return false,
    }

    if event.paths.is_empty() {
        return false;
    }

    event.paths.iter().any(|p| {
        if crate::streamer::is_audio_extension(p) {
            return true;
        }
        // Directory creation/removal/rename can add or remove entire albums
        p.extension().is_none()
    })
}

fn sync_watcher_dirs(
    watcher: &mut RecommendedWatcher,
    current_dirs: &mut HashSet<PathBuf>,
    desired_dirs: Vec<PathBuf>,
) {
    let desired_set: HashSet<PathBuf> = desired_dirs
        .into_iter()
        .filter(|p| p.exists() && p.is_dir())
        .collect();

    for old in current_dirs.difference(&desired_set) {
        let _ = watcher.unwatch(old);
    }

    for new_dir in desired_set.difference(current_dirs) {
        if let Err(err) = watcher.watch(new_dir, RecursiveMode::Recursive) {
            eprintln!("Folder watcher failed for {}: {}", new_dir.display(), err);
        }
    }

    *current_dirs = desired_set;
}

pub fn update_watched_directories(directories: &[String]) {
    let paths: Vec<PathBuf> = directories
        .iter()
        .filter(|d| !d.trim().is_empty())
        .map(PathBuf::from)
        .collect();

    if let Ok(guard) = WATCHED_DIRS_SENDER.lock() {
        if let Some(ref tx) = *guard {
            let _ = tx.send(paths);
        }
    }
}

pub fn start_library_watcher(app: AppHandle, initial_directories: Vec<String>) {
    let (dir_tx, dir_rx) = mpsc::channel::<Vec<PathBuf>>();
    if let Ok(mut guard) = WATCHED_DIRS_SENDER.lock() {
        *guard = Some(dir_tx);
    }

    let initial_paths: Vec<PathBuf> = initial_directories
        .iter()
        .filter(|d| !d.trim().is_empty())
        .map(PathBuf::from)
        .collect();

    thread::spawn(move || {
        let (event_tx, event_rx) = mpsc::channel::<()>();

        let mut watcher = match notify::recommended_watcher(move |res: NotifyResult<Event>| {
            if let Ok(event) = res {
                if is_relevant_audio_event(&event) {
                    let _ = event_tx.send(());
                }
            }
        }) {
            Ok(w) => w,
            Err(e) => {
                eprintln!("Failed to initialize filesystem watcher: {}", e);
                return;
            }
        };

        let mut current_dirs: HashSet<PathBuf> = HashSet::new();
        sync_watcher_dirs(&mut watcher, &mut current_dirs, initial_paths);

        let mut pending_emit = false;
        let mut last_event_at = Instant::now();
        let debounce_window = Duration::from_millis(900);

        loop {
            // Check for directory configuration updates
            while let Ok(new_dirs) = dir_rx.try_recv() {
                sync_watcher_dirs(&mut watcher, &mut current_dirs, new_dirs);
            }

            // Drain filesystem events with short timeout for low-overhead debouncing
            match event_rx.recv_timeout(Duration::from_millis(250)) {
                Ok(()) => {
                    pending_emit = true;
                    last_event_at = Instant::now();
                    while event_rx.try_recv().is_ok() {}
                }
                Err(mpsc::RecvTimeoutError::Timeout) => {
                    if pending_emit && last_event_at.elapsed() >= debounce_window {
                        pending_emit = false;
                        let _ = app.emit("library://files-changed", ());
                    }
                }
                Err(mpsc::RecvTimeoutError::Disconnected) => break,
            }
        }

        // Keep watcher alive until thread exits
        let _ = Path::new(".");
        drop(watcher);
    });
}
