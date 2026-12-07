package com.coda.player.core.audio.queue

import com.coda.player.core.model.QueueUiState
import com.coda.player.core.model.RepeatMode
import com.coda.player.core.model.Track
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.UUID
import kotlin.math.max
import kotlin.math.min
import kotlin.random.Random

/**
 * Manages playback queues (`userQueue` + `contextQueue`), preserved `originalQueue` across
 * shuffle toggles, `RepeatMode`, `playHistory` stack, and anti-repeat weighted random selection.
 */
class QueueManager(
    private val randomProvider: () -> Double = { Random.nextDouble() },
    private val nowMsProvider: () -> Long = { System.currentTimeMillis() },
) {
    sealed interface NextOutcome {
        data class PlayTrack(val track: Track) : NextOutcome
        data class RepeatCurrent(val track: Track) : NextOutcome
        data object EndOfQueue : NextOutcome
    }

    sealed interface PreviousOutcome {
        data object RestartCurrent : PreviousOutcome
        data class PlayTrack(val track: Track) : PreviousOutcome
        data object NoOp : PreviousOutcome
    }

    private val lock = Any()

    private var currentTrack: Track? = null
    private val userQueue = mutableListOf<Track>()
    private var originalQueue: List<Track> = emptyList()
    private var contextQueue: List<Track> = emptyList()
    private var currentContextIndex: Int = -1
    private var isShuffle: Boolean = false
    private var repeatMode: RepeatMode = RepeatMode.OFF
    private val playHistory = ArrayDeque<Track>()
    private val recentRandomIds = ArrayDeque<String>()

    private val _queueState = MutableStateFlow(QueueUiState())
    val queueState: StateFlow<QueueUiState> = _queueState.asStateFlow()

    fun setInitialPreferences(shuffle: Boolean, repeat: RepeatMode) {
        synchronized(lock) {
            isShuffle = shuffle
            repeatMode = repeat
            emitStateLocked()
        }
    }

    fun playTrack(
        track: Track,
        newContextQueue: List<Track>? = null,
        pushCurrentToHistory: Boolean = true,
    ): Track {
        synchronized(lock) {
            val prev = currentTrack
            if (pushCurrentToHistory && prev != null && prev.id != track.id) {
                pushHistoryLocked(prev)
            }

            if (newContextQueue != null) {
                originalQueue = newContextQueue.toList()
                contextQueue = if (isShuffle) {
                    buildShuffledContext(originalQueue, anchorTrack = track)
                } else {
                    originalQueue
                }
            } else if (contextQueue.isEmpty()) {
                originalQueue = listOf(track)
                contextQueue = listOf(track)
            }

            currentTrack = track
            val idx = contextQueue.indexOfFirst { it.id == track.id }
            if (idx >= 0) {
                currentContextIndex = idx
            }
            emitStateLocked()
            return track
        }
    }

    fun playQueueTrack(index: Int): Track? {
        synchronized(lock) {
            if (index !in userQueue.indices) return null
            val chosen = userQueue.removeAt(index)
            currentTrack?.let { pushHistoryLocked(it) }
            currentTrack = chosen
            val ctxIdx = contextQueue.indexOfFirst { it.id == chosen.id }
            if (ctxIdx >= 0) {
                currentContextIndex = ctxIdx
            }
            emitStateLocked()
            return chosen
        }
    }

    fun next(isAutoAdvance: Boolean = false): NextOutcome {
        synchronized(lock) {
            val cur = currentTrack
            if (isAutoAdvance && repeatMode == RepeatMode.ONE && cur != null) {
                return NextOutcome.RepeatCurrent(cur)
            }

            if (userQueue.isNotEmpty()) {
                val nextTrack = userQueue.removeAt(0)
                if (cur != null) {
                    pushHistoryLocked(cur)
                }
                currentTrack = nextTrack
                val idx = contextQueue.indexOfFirst { it.id == nextTrack.id }
                if (idx >= 0) currentContextIndex = idx
                emitStateLocked()
                return NextOutcome.PlayTrack(nextTrack)
            }

            if (contextQueue.isEmpty()) {
                return NextOutcome.EndOfQueue
            }

            val resolvedIndex = resolveCurrentIndexLocked()
            val nextIndex = resolvedIndex + 1

            return when {
                nextIndex in contextQueue.indices -> {
                    val nextTrack = contextQueue[nextIndex]
                    if (cur != null) pushHistoryLocked(cur)
                    currentTrack = nextTrack
                    currentContextIndex = nextIndex
                    emitStateLocked()
                    NextOutcome.PlayTrack(nextTrack)
                }
                repeatMode == RepeatMode.ALL -> {
                    val wrapTrack = contextQueue.first()
                    if (cur != null) pushHistoryLocked(cur)
                    currentTrack = wrapTrack
                    currentContextIndex = 0
                    emitStateLocked()
                    NextOutcome.PlayTrack(wrapTrack)
                }
                else -> NextOutcome.EndOfQueue
            }
        }
    }

    fun previous(positionMs: Long): PreviousOutcome {
        synchronized(lock) {
            val cur = currentTrack ?: return PreviousOutcome.NoOp
            if (positionMs > RESTART_THRESHOLD_MS) {
                return PreviousOutcome.RestartCurrent
            }

            if (playHistory.isNotEmpty()) {
                val prevTrack = playHistory.removeLast()
                currentTrack = prevTrack
                val idx = contextQueue.indexOfFirst { it.id == prevTrack.id }
                if (idx >= 0) {
                    currentContextIndex = idx
                }
                emitStateLocked()
                return PreviousOutcome.PlayTrack(prevTrack)
            }

            if (contextQueue.isEmpty()) {
                return PreviousOutcome.RestartCurrent
            }

            val resolvedIndex = resolveCurrentIndexLocked()
            val targetIdx = if (resolvedIndex > 0) {
                resolvedIndex - 1
            } else {
                contextQueue.lastIndex
            }
            val prevTrack = contextQueue[targetIdx]
            if (prevTrack.id == cur.id && contextQueue.size == 1) {
                return PreviousOutcome.RestartCurrent
            }
            currentTrack = prevTrack
            currentContextIndex = targetIdx
            emitStateLocked()
            return PreviousOutcome.PlayTrack(prevTrack)
        }
    }

    fun peekNextTrack(): Track? {
        synchronized(lock) {
            if (repeatMode == RepeatMode.ONE) {
                return currentTrack
            }
            if (userQueue.isNotEmpty()) {
                return userQueue.first()
            }
            if (contextQueue.isEmpty()) return null
            val resolvedIndex = resolveCurrentIndexLocked()
            val nextIdx = resolvedIndex + 1
            return when {
                nextIdx in contextQueue.indices -> contextQueue[nextIdx]
                repeatMode == RepeatMode.ALL && contextQueue.size > 1 -> contextQueue.first()
                repeatMode == RepeatMode.ALL && contextQueue.size == 1 -> contextQueue.first()
                else -> null
            }
        }
    }

    fun enqueueNext(tracks: List<Track>) {
        if (tracks.isEmpty()) return
        synchronized(lock) {
            val stamped = tracks.map(::stampQueueTrack)
            userQueue.addAll(0, stamped)
            emitStateLocked()
        }
    }

    fun enqueueAdd(tracks: List<Track>) {
        if (tracks.isEmpty()) return
        synchronized(lock) {
            val stamped = tracks.map(::stampQueueTrack)
            userQueue.addAll(stamped)
            emitStateLocked()
        }
    }

    fun reorderUserQueue(fromIndex: Int, toIndex: Int) {
        synchronized(lock) {
            if (fromIndex !in userQueue.indices || toIndex !in userQueue.indices || fromIndex == toIndex) {
                return
            }
            val moved = userQueue.removeAt(fromIndex)
            userQueue.add(toIndex, moved)
            emitStateLocked()
        }
    }

    fun removeFromQueue(queueId: String) {
        synchronized(lock) {
            val removed = userQueue.removeAll { it.queueId == queueId || it.id == queueId }
            if (removed) {
                emitStateLocked()
            }
        }
    }

    fun clearUserQueue() {
        synchronized(lock) {
            if (userQueue.isNotEmpty()) {
                userQueue.clear()
                emitStateLocked()
            }
        }
    }

    /**
     * Replaces [userQueue] ("NEXT IN QUEUE") and upcoming [contextQueue] to mirror
     * a synced Listen Together room without restarting audio playback.
     */
    fun replaceSyncedQueues(
        activeTrack: Track? = currentTrack,
        newUserQueue: List<Track>,
        newContextQueue: List<Track>,
    ) {
        synchronized(lock) {
            if (activeTrack != null) {
                currentTrack = activeTrack
            }
            userQueue.clear()
            userQueue.addAll(newUserQueue.map(::stampQueueTrack))
            originalQueue = newContextQueue.toList()
            contextQueue = originalQueue
            val curId = currentTrack?.id
            currentContextIndex = if (curId != null) {
                contextQueue.indexOfFirst { it.id == curId }
            } else {
                -1
            }
            emitStateLocked()
        }
    }

    fun toggleShuffle(forceState: Boolean? = null): Boolean {
        synchronized(lock) {
            val nextShuffle = forceState ?: !isShuffle
            if (nextShuffle == isShuffle) return isShuffle
            isShuffle = nextShuffle

            if (isShuffle) {
                if (originalQueue.isEmpty() && contextQueue.isNotEmpty()) {
                    originalQueue = contextQueue.toList()
                }
                contextQueue = buildShuffledContext(originalQueue, anchorTrack = currentTrack)
                currentContextIndex = currentTrack?.let { cur ->
                    contextQueue.indexOfFirst { it.id == cur.id }
                } ?: -1
            } else {
                contextQueue = originalQueue.toList()
                currentContextIndex = currentTrack?.let { cur ->
                    contextQueue.indexOfFirst { it.id == cur.id }
                } ?: -1
            }

            emitStateLocked()
            return isShuffle
        }
    }

    fun cycleRepeat(): RepeatMode {
        synchronized(lock) {
            repeatMode = repeatMode.next()
            emitStateLocked()
            return repeatMode
        }
    }

    fun setRepeatMode(mode: RepeatMode) {
        synchronized(lock) {
            repeatMode = mode
            emitStateLocked()
        }
    }

    fun setRestoredTrack(track: Track, newContextQueue: List<Track>? = null) {
        synchronized(lock) {
            if (newContextQueue != null && newContextQueue.isNotEmpty()) {
                originalQueue = newContextQueue.toList()
                contextQueue = if (isShuffle) {
                    buildShuffledContext(originalQueue, anchorTrack = track)
                } else {
                    originalQueue
                }
            } else if (contextQueue.isEmpty()) {
                originalQueue = listOf(track)
                contextQueue = listOf(track)
            }
            currentTrack = track
            currentContextIndex = contextQueue.indexOfFirst { it.id == track.id }
            emitStateLocked()
        }
    }

    fun selectFreshRandom(candidates: List<Track>): Track? {
        synchronized(lock) {
            val chosen = pickFreshRandomTrack(
                candidates = candidates,
                currentTrackId = currentTrack?.id,
                recentTrackIds = recentRandomIds.toSet(),
                nowMs = nowMsProvider(),
                randomProvider = randomProvider,
            ) ?: return null

            val maxHistory = max(1, min(25, candidates.size / 2))
            recentRandomIds.remove(chosen.id)
            recentRandomIds.addFirst(chosen.id)
            while (recentRandomIds.size > maxHistory) {
                recentRandomIds.removeLast()
            }
            return chosen
        }
    }

    fun updateTrackMetadata(updated: Track) {
        synchronized(lock) {
            if (currentTrack?.id == updated.id) {
                currentTrack = updated
            }
            for (i in userQueue.indices) {
                if (userQueue[i].id == updated.id) {
                    userQueue[i] = updated.copy(queueId = userQueue[i].queueId)
                }
            }
            originalQueue = originalQueue.map { if (it.id == updated.id) updated else it }
            contextQueue = contextQueue.map { if (it.id == updated.id) updated else it }
            emitStateLocked()
        }
    }

    fun removeTrackById(trackId: String) {
        synchronized(lock) {
            userQueue.removeAll { it.id == trackId }
            originalQueue = originalQueue.filterNot { it.id == trackId }
            contextQueue = contextQueue.filterNot { it.id == trackId }
            currentContextIndex = currentTrack?.let { cur ->
                contextQueue.indexOfFirst { it.id == cur.id }
            } ?: -1
            emitStateLocked()
        }
    }

    fun originalQueueSnapshot(): List<Track> = synchronized(lock) { originalQueue.toList() }

    private fun resolveCurrentIndexLocked(): Int {
        val cur = currentTrack
        if (cur != null) {
            val idx = contextQueue.indexOfFirst { it.id == cur.id }
            if (idx >= 0) {
                currentContextIndex = idx
                return idx
            }
        }
        return currentContextIndex
    }

    private fun pushHistoryLocked(track: Track) {
        playHistory.addLast(track)
        while (playHistory.size > MAX_PLAY_HISTORY) {
            playHistory.removeFirst()
        }
    }

    private fun buildShuffledContext(source: List<Track>, anchorTrack: Track?): List<Track> {
        if (source.size <= 1) return source.toList()
        val rng = Random((randomProvider() * Long.MAX_VALUE).toLong())
        return if (anchorTrack != null && source.any { it.id == anchorTrack.id }) {
            val anchor = source.first { it.id == anchorTrack.id }
            val rest = source.filter { it.id != anchorTrack.id }.shuffled(rng)
            listOf(anchor) + rest
        } else {
            source.shuffled(rng)
        }
    }

    private fun stampQueueTrack(track: Track): Track {
        return if (!track.queueId.isNullOrBlank()) {
            track
        } else {
            track.copy(queueId = "${track.id}-${UUID.randomUUID()}")
        }
    }

    private fun emitStateLocked() {
        _queueState.value = QueueUiState(
            currentTrack = currentTrack,
            userQueue = userQueue.toList(),
            contextQueue = contextQueue.toList(),
            currentContextIndex = currentContextIndex,
            isShuffle = isShuffle,
            repeatMode = repeatMode,
            historyCount = playHistory.size,
        )
    }

    companion object {
        const val RESTART_THRESHOLD_MS = 3000L
        const val MAX_PLAY_HISTORY = 200
        private const val ONE_DAY_MS = 24L * 60L * 60L * 1000L
        private const val SEVEN_DAYS_MS = 7L * ONE_DAY_MS

        /**
         * Direct port of MusicVault's `pickFreshRandomTrack` anti-repeat weighted selection.
         */
        fun pickFreshRandomTrack(
            candidates: List<Track>,
            currentTrackId: String? = null,
            recentTrackIds: Set<String> = emptySet(),
            nowMs: Long = System.currentTimeMillis(),
            randomProvider: () -> Double = { Random.nextDouble() },
        ): Track? {
            if (candidates.isEmpty()) return null
            if (candidates.size == 1) return candidates.first()

            val withoutCurrent = if (currentTrackId != null) {
                candidates.filter { it.id != currentTrackId }
            } else {
                candidates
            }
            val basePool = if (withoutCurrent.isNotEmpty()) withoutCurrent else candidates

            val freshPool = if (recentTrackIds.isNotEmpty()) {
                basePool.filter { it.id !in recentTrackIds }
            } else {
                basePool
            }
            val pool = if (freshPool.isNotEmpty()) freshPool else basePool

            var totalWeight = 0.0
            val weights = DoubleArray(pool.size) { idx ->
                val track = pool[idx]
                val rawTs = track.stats?.lastPlayedAt ?: track.lastPlayed ?: 0L
                val lastMs = if (rawTs > 0L) {
                    if (rawTs > 1_000_000_000_000L) rawTs else rawTs * 1000L
                } else {
                    0L
                }
                val plays = track.stats?.playCount ?: track.playCount

                var weight = when {
                    plays == 0 && lastMs == 0L -> 2.8
                    lastMs == 0L || nowMs - lastMs > SEVEN_DAYS_MS -> 2.1
                    nowMs - lastMs > ONE_DAY_MS -> 1.5
                    else -> 0.7
                }
                if (plays > 15) {
                    weight *= 0.85
                }
                totalWeight += weight
                weight
            }

            var roll = randomProvider().coerceIn(0.0, 0.999999999) * totalWeight
            for (i in pool.indices) {
                roll -= weights[i]
                if (roll <= 0.0) {
                    return pool[i]
                }
            }
            return pool.last()
        }
    }
}
