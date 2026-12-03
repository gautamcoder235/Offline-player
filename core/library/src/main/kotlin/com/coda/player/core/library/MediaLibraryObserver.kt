package com.coda.player.core.library

import android.content.Context
import android.database.ContentObserver
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * Observes `MediaStore.Audio.Media.EXTERNAL_CONTENT_URI` via [ContentObserver] and triggers
 * an incremental rescan after a 900ms coroutine debounce window (matching `watcher.rs`).
 */
class MediaLibraryObserver(
    private val context: Context,
    private val scope: CoroutineScope,
    private val debounceMs: Long = DEFAULT_DEBOUNCE_MS,
    private val onMediaChanged: suspend () -> Unit,
) {

    @Inject
    constructor(
        @ApplicationContext context: Context,
        @LibraryScope scope: CoroutineScope,
        libraryRepository: LibraryRepository,
    ) : this(
        context = context,
        scope = scope,
        debounceMs = DEFAULT_DEBOUNCE_MS,
        onMediaChanged = { libraryRepository.scanLibrary() },
    )

    private var debounceJob: Job? = null
    private var isRegistered = false

    internal val contentObserver: ContentObserver = object : ContentObserver(
        Handler(Looper.getMainLooper()),
    ) {
        override fun onChange(selfChange: Boolean) {
            onChange(selfChange, null)
        }

        override fun onChange(selfChange: Boolean, uri: Uri?) {
            scheduleDebouncedRescan()
        }
    }

    fun startObserving() {
        if (isRegistered) return
        context.contentResolver.registerContentObserver(
            MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
            true,
            contentObserver,
        )
        isRegistered = true
    }

    fun stopObserving() {
        if (isRegistered) {
            runCatching { context.contentResolver.unregisterContentObserver(contentObserver) }
            isRegistered = false
        }
        debounceJob?.cancel()
        debounceJob = null
    }

    internal fun scheduleDebouncedRescan() {
        debounceJob?.cancel()
        debounceJob = scope.launch {
            delay(debounceMs)
            onMediaChanged()
        }
    }

    companion object {
        const val DEFAULT_DEBOUNCE_MS: Long = 900L
    }
}
