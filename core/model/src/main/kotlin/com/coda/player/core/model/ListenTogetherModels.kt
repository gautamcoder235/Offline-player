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
 * Collaborative playback / queue command sent by participants to the room host.
 */
@Serializable
enum class ListenTogetherCommandAction {
    PLAY,
    PAUSE,
    TOGGLE_PLAY_PAUSE,
    SEEK,
    NEXT,
    PREVIOUS,
    SET_SPEED,
    ADD_TO_QUEUE,
    PLAY_TRACK,
}

/**
 * Distinguishes normal chat/reaction messages from WhatsApp-style room event pills.
 */
@Serializable
enum class ListenTogetherReactionKind {
    MESSAGE,
    SYSTEM_JOIN,
    SYSTEM_LEAVE,
    SYSTEM_DISCONNECT,
    SYSTEM_TRACK,
    SYSTEM_SKIP,
}

/**
 * Connected peer metadata inside a Listen Together room.
 */
@Serializable
data class ListenTogetherPeerInfo(
    val peerId: String,
    val displayName: String = "",
    val isHost: Boolean = false,
    val lastSeenAtMs: Long = 0L,
    val rttMs: Long? = null,
)

/**
 * Pending host-handoff ("Pass the Aux") request from a participant.
 */
@Serializable
data class PassAuxRequest(
    val peerId: String,
    val displayName: String,
    val requestedAtMs: Long,
)

/**
 * Floating emoji reaction or short chat message attached to a playback timestamp.
 */
@Serializable
data class ListenTogetherReactionItem(
    val id: String,
    val peerId: String,
    val displayName: String,
    val emoji: String,
    val message: String = "",
    val trackPositionMs: Long = 0L,
    val sentAtMs: Long = 0L,
    val kind: ListenTogetherReactionKind = ListenTogetherReactionKind.MESSAGE,
)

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
    val addedByPeerId: String? = null,
    val addedByName: String? = null,
    val isUserQueued: Boolean = false,
)

/**
 * Canonical playback snapshot emitted by the room host on transport changes and heartbeats.
 */
@Serializable
data class ListenTogetherStatePayload(
    val seq: Long,
    val hostId: String,
    val hostName: String = "",
    val track: SyncedTrackInfo? = null,
    val isPlaying: Boolean = false,
    val positionMs: Long = 0L,
    val sentAtEpochMs: Long = 0L,
    val playbackSpeed: Float = 1.0f,
    val queue: List<SyncedQueueItem> = emptyList(),
    val allowGuestControl: Boolean = false,
    val isRoomLocked: Boolean = false,
    val peers: List<ListenTogetherPeerInfo> = emptyList(),
    val skipVotes: List<String> = emptyList(),
    val kickedPeerIds: List<String> = emptyList(),
    val isKeepalive: Boolean = false,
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
        val displayName: String = "",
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
        val displayName: String = "",
        val sentAtMs: Long,
    ) : ListenTogetherWireMessage

    @Serializable
    @SerialName("leave")
    data class Leave(
        val peerId: String,
        val isHost: Boolean = false,
        val sentAtMs: Long,
    ) : ListenTogetherWireMessage

    @Serializable
    @SerialName("control")
    data class ControlCommand(
        val peerId: String,
        val displayName: String = "",
        val action: ListenTogetherCommandAction,
        val positionMs: Long? = null,
        val speed: Float? = null,
        val queueItem: SyncedQueueItem? = null,
        val contextQueue: List<SyncedQueueItem> = emptyList(),
        val sentAtMs: Long = 0L,
    ) : ListenTogetherWireMessage

    @Serializable
    @SerialName("vote_skip")
    data class VoteSkip(
        val peerId: String,
        val displayName: String = "",
        val isVoting: Boolean = true,
        val sentAtMs: Long = 0L,
    ) : ListenTogetherWireMessage

    @Serializable
    @SerialName("pass_aux_req")
    data class PassAuxRequestMessage(
        val peerId: String,
        val displayName: String = "",
        val sentAtMs: Long = 0L,
    ) : ListenTogetherWireMessage

    @Serializable
    @SerialName("host_transfer")
    data class HostTransfer(
        val previousHostId: String,
        val newHostId: String,
        val newHostName: String = "",
        val sentAtMs: Long = 0L,
    ) : ListenTogetherWireMessage

    @Serializable
    @SerialName("kick")
    data class KickPeer(
        val hostId: String,
        val targetPeerId: String,
        val reason: String = "Removed from room by host",
        val sentAtMs: Long = 0L,
    ) : ListenTogetherWireMessage

    @Serializable
    @SerialName("reaction")
    data class Reaction(
        val id: String,
        val peerId: String,
        val displayName: String = "",
        val emoji: String,
        val message: String = "",
        val trackPositionMs: Long = 0L,
        val sentAtMs: Long = 0L,
        val kind: ListenTogetherReactionKind = ListenTogetherReactionKind.MESSAGE,
    ) : ListenTogetherWireMessage

    @Serializable
    @SerialName("track_unavailable")
    data class TrackUnavailable(
        val peerId: String,
        val displayName: String = "",
        val trackTitle: String,
        val reason: String = "",
        val sentAtMs: Long = 0L,
    ) : ListenTogetherWireMessage
}

/**
 * Warning surfaced when a synced/queued track cannot be played on host or guest devices.
 */
@Serializable
data class ListenTogetherTrackWarning(
    val trackTitle: String,
    val message: String,
    val listenerName: String = "",
    val reportedAtMs: Long = 0L,
)

/**
 * UI state surfaced to PlayerBar, TheaterView, ListenTogetherSheet, and SettingsScreen.
 */
@Serializable
data class ListenTogetherUiState(
    val peerId: String = "",
    val hostId: String = "",
    val displayName: String = "",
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
    val allowGuestControl: Boolean = false,
    val isRoomLocked: Boolean = false,
    val isHostReconnecting: Boolean = false,
    val peers: List<ListenTogetherPeerInfo> = emptyList(),
    val kickedPeerIds: Set<String> = emptySet(),
    val skipVotes: Set<String> = emptySet(),
    val requiredSkipVotes: Int = 1,
    val hasVotedSkip: Boolean = false,
    val pendingAuxRequests: List<PassAuxRequest> = emptyList(),
    val hasRequestedAux: Boolean = false,
    val reactions: List<ListenTogetherReactionItem> = emptyList(),
    val trackWarning: ListenTogetherTrackWarning? = null,
    val statusMessage: String? = null,
    val errorMessage: String? = null,
) {
    val isActive: Boolean
        get() = role != ListenTogetherRole.NONE
}
