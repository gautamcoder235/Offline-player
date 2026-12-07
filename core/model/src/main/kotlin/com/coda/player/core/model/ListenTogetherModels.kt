package com.coda.player.core.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * Role of the local device inside a Listen Together room.
 */
@Serializable
enum class ListenTogetherRole {
    NONE,
    HOST,
    GUEST,
}

/**
 * Live transport and synchronization lifecycle state for Listen Together.
 */
@Serializable
enum class ListenTogetherConnectionState {
    DISCONNECTED,
    CONNECTING,
    SYNCING_TRACK,
    CONNECTED,
    RECONNECTING,
    ERROR,
}

/**
 * Lightweight track metadata synced across Listen Together peers (never raw audio bytes).
 */
@Serializable
data class SyncedTrackInfo(
    val title: String,
    val artist: String,
    val album: String = "",
    val onlineId: String? = null,
    val previewUrl: String? = null,
    val artworkUrl: String? = null,
    val durationMs: Long = 0L,
)

/**
 * Lightweight queue entry synced alongside the host's active track.
 */
@Serializable
data class SyncedQueueItem(
    val title: String,
    val artist: String,
    val album: String = "",
    val onlineId: String? = null,
    val previewUrl: String? = null,
    val artworkUrl: String? = null,
    val durationMs: Long = 0L,
)

/**
 * Canonical playback snapshot emitted by the room host on transport changes and heartbeats.
 */
@Serializable
data class ListenTogetherStatePayload(
    val seq: Long,
    val hostId: String,
    val track: SyncedTrackInfo? = null,
    val isPlaying: Boolean = false,
    val positionMs: Long = 0L,
    val sentAtEpochMs: Long = 0L,
    val playbackSpeed: Float = 1.0f,
    val queue: List<SyncedQueueItem> = emptyList(),
)

/**
 * Encrypted JSON wire messages exchanged inside the room's opaque MQTT topic.
 */
@Serializable
sealed interface ListenTogetherWireMessage {
    @Serializable
    @SerialName("state")
    data class StateSync(
        val payload: ListenTogetherStatePayload,
    ) : ListenTogetherWireMessage

    @Serializable
    @SerialName("ping")
    data class Ping(
        val peerId: String,
        val pingId: String,
        val clientSentAtMs: Long,
    ) : ListenTogetherWireMessage

    @Serializable
    @SerialName("pong")
    data class Pong(
        val peerId: String,
        val pingId: String,
        val clientSentAtMs: Long,
        val hostReceivedAtMs: Long,
        val hostSentAtMs: Long,
    ) : ListenTogetherWireMessage

    @Serializable
    @SerialName("join")
    data class Join(
        val peerId: String,
        val sentAtMs: Long,
    ) : ListenTogetherWireMessage

    @Serializable
    @SerialName("leave")
    data class Leave(
        val peerId: String,
        val isHost: Boolean = false,
        val sentAtMs: Long,
    ) : ListenTogetherWireMessage
}

/**
 * UI state surfaced to PlayerBar, TheaterView, ListenTogetherSheet, and SettingsScreen.
 */
@Serializable
data class ListenTogetherUiState(
    val role: ListenTogetherRole = ListenTogetherRole.NONE,
    val connectionState: ListenTogetherConnectionState = ListenTogetherConnectionState.DISCONNECTED,
    val roomCode: String = "",
    val pin: String = "",
    val activeBrokerUrl: String? = null,
    val listenerCount: Int = 0,
    val rttMs: Long? = null,
    val clockOffsetMs: Long = 0L,
    val lastDriftMs: Long? = null,
    val isSpeedNudging: Boolean = false,
    val statusMessage: String? = null,
    val errorMessage: String? = null,
) {
    val isActive: Boolean
        get() = role != ListenTogetherRole.NONE
}
