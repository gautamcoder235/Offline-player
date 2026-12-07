package com.coda.player.core.audio.queue

import com.coda.player.core.model.RepeatMode
import com.coda.player.core.model.Track
import com.google.common.truth.Truth.assertThat
import org.junit.Test

class QueueManagerTest {

    private fun track(id: String, playCount: Int = 0, lastPlayed: Long? = null): Track = Track(
        id = id,
        filePath = "/music/$id.mp3",
        title = "Title $id",
        artist = "Artist $id",
        album = "Album",
        durationSec = 200.0,
        playCount = playCount,
        lastPlayed = lastPlayed,
    )

    @Test
    fun `shuffle toggle preserves originalQueue and restores index when disabled`() {
        val qm = QueueManager(randomProvider = { 0.42 })
        val tracks = (1..6).map { track("t$it") }
        qm.playTrack(tracks[2], tracks)

        assertThat(qm.toggleShuffle()).isTrue()
        val shuffledState = qm.queueState.value
        assertThat(shuffledState.contextQueue.first().id).isEqualTo("t3")
        assertThat(shuffledState.contextQueue.map { it.id }).containsExactlyElementsIn(tracks.map { it.id })
        assertThat(qm.originalQueueSnapshot().map { it.id }).isEqualTo(tracks.map { it.id })

        assertThat(qm.toggleShuffle()).isFalse()
        val unshuffledState = qm.queueState.value
        assertThat(unshuffledState.contextQueue.map { it.id }).isEqualTo(tracks.map { it.id })
        assertThat(unshuffledState.currentContextIndex).isEqualTo(2)
    }

    @Test
    fun `userQueue takes priority over contextQueue and supports reorder and remove`() {
        val qm = QueueManager()
        val ctx = listOf(track("c1"), track("c2"), track("c3"))
        qm.playTrack(ctx[0], ctx)

        qm.enqueueAdd(listOf(track("u1"), track("u2")))
        qm.enqueueNext(listOf(track("u0")))
        assertThat(qm.queueState.value.userQueue.map { it.id }).containsExactly("u0", "u1", "u2").inOrder()

        qm.reorderUserQueue(0, 2)
        assertThat(qm.queueState.value.userQueue.map { it.id }).containsExactly("u1", "u2", "u0").inOrder()

        val removeQueueId = qm.queueState.value.userQueue[1].queueId!!
        qm.removeFromQueue(removeQueueId)
        assertThat(qm.queueState.value.userQueue.map { it.id }).containsExactly("u1", "u0").inOrder()

        val next1 = qm.next() as QueueManager.NextOutcome.PlayTrack
        assertThat(next1.track.id).isEqualTo("u1")
        val next2 = qm.next() as QueueManager.NextOutcome.PlayTrack
        assertThat(next2.track.id).isEqualTo("u0")
        val next3 = qm.next() as QueueManager.NextOutcome.PlayTrack
        assertThat(next3.track.id).isEqualTo("c2")
    }

    @Test
    fun `previous restarts over 3s and walks playHistory under or equal 3s`() {
        val qm = QueueManager()
        val tracks = listOf(track("a"), track("b"), track("c"))
        qm.playTrack(tracks[0], tracks)
        qm.next() // -> b
        qm.next() // -> c

        assertThat(qm.previous(positionMs = 3001L)).isEqualTo(QueueManager.PreviousOutcome.RestartCurrent)

        val prev1 = qm.previous(positionMs = 3000L) as QueueManager.PreviousOutcome.PlayTrack
        assertThat(prev1.track.id).isEqualTo("b")

        val prev2 = qm.previous(positionMs = 1000L) as QueueManager.PreviousOutcome.PlayTrack
        assertThat(prev2.track.id).isEqualTo("a")
    }

    @Test
    fun `repeat OFF stops at end, ALL wraps, ONE repeats current on auto-advance`() {
        val qm = QueueManager()
        val tracks = listOf(track("a"), track("b"))
        qm.playTrack(tracks[1], tracks)

        assertThat(qm.next(isAutoAdvance = true)).isEqualTo(QueueManager.NextOutcome.EndOfQueue)

        qm.setRepeatMode(RepeatMode.ALL)
        val wrapped = qm.next(isAutoAdvance = true) as QueueManager.NextOutcome.PlayTrack
        assertThat(wrapped.track.id).isEqualTo("a")

        qm.setRepeatMode(RepeatMode.ONE)
        val repeated = qm.next(isAutoAdvance = true) as QueueManager.NextOutcome.RepeatCurrent
        assertThat(repeated.track.id).isEqualTo("a")
    }

    @Test
    fun `pickFreshRandomTrack avoids current and recent tracks`() {
        val tracks = listOf(track("t1"), track("t2"), track("t3"))
        val picked = QueueManager.pickFreshRandomTrack(
            candidates = tracks,
            currentTrackId = "t1",
            recentTrackIds = setOf("t2"),
            nowMs = 1_700_000_000_000L,
            randomProvider = { 0.5 },
        )
        assertThat(picked?.id).isEqualTo("t3")
    }

    @Test
    fun `replaceSyncedQueues updates userQueue and contextQueue cleanly`() {
        val qm = QueueManager()
        val a = track("a")
        val b = track("b")
        val c = track("c")

        qm.replaceSyncedQueues(
            activeTrack = a,
            newUserQueue = listOf(b),
            newContextQueue = listOf(a, c),
        )

        val state = qm.queueState.value
        assertThat(state.currentTrack?.id).isEqualTo("a")
        assertThat(state.userQueue.map { it.id }).containsExactly("b")
        assertThat(state.contextQueue.map { it.id }).containsExactly("a", "c").inOrder()
        assertThat(state.currentContextIndex).isEqualTo(0)
    }
}
