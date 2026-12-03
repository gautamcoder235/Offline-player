package com.coda.player.core.model

import kotlinx.serialization.Serializable

/**
 * User or smart playlist definition.
 */
@Serializable
data class Playlist(
    val id: String,
    val name: String,
    val description: String? = null,
    val trackIds: List<String> = emptyList(),
    val createdAt: Long = 0L,
    val updatedAt: Long = createdAt,
    val coverColor: String? = null,
    val coverArt: String? = null,
    val isSmart: Boolean = false,
    val smartRule: SmartPlaylistRule? = null,
    val sortOrder: String = "custom",
)

/**
 * Supported SQL-backed smart playlist rule types.
 */
@Serializable
enum class SmartPlaylistRuleType(val wireValue: String, val defaultTitle: String) {
    RECENTLY_ADDED("recently_added", "Recently Added"),
    RECENTLY_PLAYED("recently_played", "Recently Played"),
    NEVER_PLAYED("never_played", "Never Played"),
    MOST_PLAYED("most_played", "Most Played"),
    ;

    companion object {
        fun fromWireValue(value: String?): SmartPlaylistRuleType {
            return entries.firstOrNull { it.wireValue.equals(value, ignoreCase = true) }
                ?: MOST_PLAYED
        }
    }
}

/**
 * Rule descriptor serialized in Room `playlists.smart_rules`.
 */
@Serializable
data class SmartPlaylistRule(
    val ruleType: SmartPlaylistRuleType,
    val limit: Int = 50,
    val windowDays: Int = 30,
)

/**
 * Single parsed entry from an imported M3U/M3U8 playlist file.
 */
@Serializable
data class M3uTrackEntry(
    val durationSec: Double,
    val title: String,
    val artist: String? = null,
    val path: String,
)

/**
 * Parsed M3U/M3U8 playlist document.
 */
@Serializable
data class M3uPlaylist(
    val name: String? = null,
    val entries: List<M3uTrackEntry> = emptyList(),
)
