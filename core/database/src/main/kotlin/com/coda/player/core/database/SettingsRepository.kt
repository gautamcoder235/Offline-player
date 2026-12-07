package com.coda.player.core.database

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import com.coda.player.core.model.AccentPreset
import com.coda.player.core.model.AppSettings
import com.coda.player.core.model.EqualizerPreset
import com.coda.player.core.model.EqualizerState
import com.coda.player.core.model.PlaybackPreferences
import com.coda.player.core.model.RepeatMode
import com.coda.player.core.model.SmartPlaybackSettings
import com.coda.player.core.model.ThemeAppearance
import com.coda.player.core.model.ThemeConfig
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Jetpack DataStore-backed repository for all user preferences and playback settings.
 */
@Singleton
class SettingsRepository @Inject constructor(
    private val dataStore: DataStore<Preferences>,
) {
    private val json = Json { ignoreUnknownKeys = true }

    private object Keys {
        val MUSIC_DIRECTORIES_JSON = stringPreferencesKey("music_directories_json")
        val DOWNLOAD_DIRECTORY = stringPreferencesKey("download_directory")
        val APP_VOLUME = floatPreferencesKey("app_volume")
        val EQ_PRESET = stringPreferencesKey("eq_preset")
        val EQ_GAINS_JSON = stringPreferencesKey("eq_gains_json")
        val EQ_ENABLED = booleanPreferencesKey("eq_enabled")
        val CROSSFADE_SEC = floatPreferencesKey("crossfade_sec")
        val SMART_PLAYBACK_JSON = stringPreferencesKey("smart_playback_json")
        val THEME_APPEARANCE = stringPreferencesKey("theme_appearance")
        val ACCENT_PRESET = stringPreferencesKey("accent_preset")
        val REDUCE_EFFECTS = booleanPreferencesKey("reduce_effects")
        val DYNAMIC_SONG_ACCENT = booleanPreferencesKey("dynamic_song_accent")
        val IS_MUTED = booleanPreferencesKey("is_muted")
        val IS_SHUFFLE = booleanPreferencesKey("is_shuffle")
        val REPEAT_MODE = stringPreferencesKey("repeat_mode")
        val LAST_TRACK_ID = stringPreferencesKey("last_track_id")
        val LAST_POSITION_MS = longPreferencesKey("last_position_ms")
        val SELECTED_OUTPUT_DEVICE_ID = stringPreferencesKey("selected_output_device_id")
        val PLAYBACK_SPEED = floatPreferencesKey("playback_speed")
        val ALBUM_AWARE_CROSSFADE = booleanPreferencesKey("album_aware_crossfade")
        val LISTEN_TOGETHER_BROKER_URL = stringPreferencesKey("listen_together_broker_url")
        val LISTEN_TOGETHER_DISPLAY_NAME = stringPreferencesKey("listen_together_display_name")
    }

    private val safeData: Flow<Preferences> = dataStore.data.catch { exception ->
        if (exception is IOException) {
            emit(emptyPreferences())
        } else {
            throw exception
        }
    }

    val appSettings: Flow<AppSettings> = safeData.map { prefs ->
        val dirs = prefs[Keys.MUSIC_DIRECTORIES_JSON]?.let { raw ->
            runCatching { json.decodeFromString<List<String>>(raw) }.getOrNull()
        } ?: emptyList()

        AppSettings(
            musicDirectories = dirs,
            downloadDirectory = prefs[Keys.DOWNLOAD_DIRECTORY] ?: "",
            volume = (prefs[Keys.APP_VOLUME] ?: 0.8f).coerceIn(0f, 1f),
            equalizerPreset = EqualizerPreset.fromDisplayName(prefs[Keys.EQ_PRESET]),
            crossfadeDurationSec = (prefs[Keys.CROSSFADE_SEC] ?: 0f).coerceIn(0f, 12f),
            albumAwareCrossfade = prefs[Keys.ALBUM_AWARE_CROSSFADE] ?: true,
            listenTogetherBrokerUrl = prefs[Keys.LISTEN_TOGETHER_BROKER_URL] ?: "",
            listenTogetherDisplayName = prefs[Keys.LISTEN_TOGETHER_DISPLAY_NAME] ?: "",
        )
    }

    val smartPlaybackSettings: Flow<SmartPlaybackSettings> = safeData.map { prefs ->
        val decoded = prefs[Keys.SMART_PLAYBACK_JSON]?.let { raw ->
            runCatching { json.decodeFromString<SmartPlaybackSettings>(raw) }.getOrNull()
        } ?: SmartPlaybackSettings()
        decoded.normalized()
    }

    val equalizerState: Flow<EqualizerState> = safeData.map { prefs ->
        val preset = EqualizerPreset.fromDisplayName(prefs[Keys.EQ_PRESET])
        val gains = prefs[Keys.EQ_GAINS_JSON]?.let { raw ->
            runCatching { json.decodeFromString<List<Float>>(raw) }.getOrNull()
        } ?: preset.defaultGainsDb
        val enabled = prefs[Keys.EQ_ENABLED] ?: true
        EqualizerState(preset = preset, bandGainsDb = gains, enabled = enabled).clamped()
    }

    val themeConfig: Flow<ThemeConfig> = safeData.map { prefs ->
        val appearance = prefs[Keys.THEME_APPEARANCE]?.let { raw ->
            ThemeAppearance.entries.firstOrNull { it.name == raw || it.id == raw }
        } ?: ThemeAppearance.CLASSIC_OBSIDIAN
        val accent = prefs[Keys.ACCENT_PRESET]?.let { raw ->
            AccentPreset.entries.firstOrNull { it.name == raw || it.id == raw }
        } ?: AccentPreset.EMERALD
        ThemeConfig(
            appearance = appearance,
            accentPreset = accent,
            reduceEffects = prefs[Keys.REDUCE_EFFECTS] ?: false,
            dynamicSongAccent = prefs[Keys.DYNAMIC_SONG_ACCENT] ?: false,
        )
    }

    val playbackPreferences: Flow<PlaybackPreferences> = safeData.map { prefs ->
        val repeatMode = prefs[Keys.REPEAT_MODE]?.let { raw ->
            RepeatMode.entries.firstOrNull { it.name == raw }
        } ?: RepeatMode.OFF
        PlaybackPreferences(
            volume = (prefs[Keys.APP_VOLUME] ?: 0.8f).coerceIn(0f, 1f),
            isMuted = prefs[Keys.IS_MUTED] ?: false,
            isShuffle = prefs[Keys.IS_SHUFFLE] ?: false,
            repeatMode = repeatMode,
            crossfadeSeconds = (prefs[Keys.CROSSFADE_SEC] ?: 0f).coerceIn(0f, 12f),
            albumAwareCrossfade = prefs[Keys.ALBUM_AWARE_CROSSFADE] ?: true,
            playbackSpeed = (prefs[Keys.PLAYBACK_SPEED] ?: 1.0f).coerceIn(0.25f, 3.0f),
            lastTrackId = prefs[Keys.LAST_TRACK_ID],
            lastPositionMs = prefs[Keys.LAST_POSITION_MS] ?: 0L,
            selectedOutputDeviceId = prefs[Keys.SELECTED_OUTPUT_DEVICE_ID],
        )
    }

    suspend fun updateAppSettings(transform: (AppSettings) -> AppSettings) {
        dataStore.edit { prefs ->
            val currentDirs = prefs[Keys.MUSIC_DIRECTORIES_JSON]?.let { raw ->
                runCatching { json.decodeFromString<List<String>>(raw) }.getOrNull()
            } ?: emptyList()
            val current = AppSettings(
                musicDirectories = currentDirs,
                downloadDirectory = prefs[Keys.DOWNLOAD_DIRECTORY] ?: "",
                volume = prefs[Keys.APP_VOLUME] ?: 0.8f,
                equalizerPreset = EqualizerPreset.fromDisplayName(prefs[Keys.EQ_PRESET]),
                crossfadeDurationSec = prefs[Keys.CROSSFADE_SEC] ?: 0f,
                albumAwareCrossfade = prefs[Keys.ALBUM_AWARE_CROSSFADE] ?: true,
                listenTogetherBrokerUrl = prefs[Keys.LISTEN_TOGETHER_BROKER_URL] ?: "",
                listenTogetherDisplayName = prefs[Keys.LISTEN_TOGETHER_DISPLAY_NAME] ?: "",
            )
            val updated = transform(current)
            prefs[Keys.MUSIC_DIRECTORIES_JSON] = json.encodeToString(updated.musicDirectories.distinct())
            prefs[Keys.DOWNLOAD_DIRECTORY] = updated.downloadDirectory
            prefs[Keys.APP_VOLUME] = updated.volume.coerceIn(0f, 1f)
            prefs[Keys.EQ_PRESET] = updated.equalizerPreset.name
            prefs[Keys.CROSSFADE_SEC] = updated.crossfadeDurationSec.coerceIn(0f, 12f)
            prefs[Keys.ALBUM_AWARE_CROSSFADE] = updated.albumAwareCrossfade
            val cleanBroker = updated.listenTogetherBrokerUrl.trim()
            if (cleanBroker.isNotEmpty()) {
                prefs[Keys.LISTEN_TOGETHER_BROKER_URL] = cleanBroker
            } else {
                prefs.remove(Keys.LISTEN_TOGETHER_BROKER_URL)
            }
            val cleanDisplayName = updated.listenTogetherDisplayName.trim().take(24)
            if (cleanDisplayName.isNotEmpty()) {
                prefs[Keys.LISTEN_TOGETHER_DISPLAY_NAME] = cleanDisplayName
            } else {
                prefs.remove(Keys.LISTEN_TOGETHER_DISPLAY_NAME)
            }
        }
    }

    suspend fun setListenTogetherBrokerUrl(url: String) {
        updateAppSettings { it.copy(listenTogetherBrokerUrl = url.trim()) }
    }

    suspend fun setListenTogetherDisplayName(displayName: String) {
        updateAppSettings { it.copy(listenTogetherDisplayName = displayName.trim().take(24)) }
    }

    suspend fun addMusicDirectory(uriString: String) {
        updateAppSettings { current ->
            if (current.musicDirectories.any { it.equals(uriString, ignoreCase = true) }) {
                current
            } else {
                current.copy(musicDirectories = current.musicDirectories + uriString)
            }
        }
    }

    suspend fun removeMusicDirectory(uriString: String) {
        updateAppSettings { current ->
            current.copy(
                musicDirectories = current.musicDirectories.filterNot {
                    it.equals(uriString, ignoreCase = true)
                },
            )
        }
    }

    suspend fun setDownloadDirectory(uriString: String) {
        dataStore.edit { prefs ->
            prefs[Keys.DOWNLOAD_DIRECTORY] = uriString
        }
    }

    suspend fun updateSmartPlaybackSettings(settings: SmartPlaybackSettings) {
        val normalized = settings.normalized()
        dataStore.edit { prefs ->
            prefs[Keys.SMART_PLAYBACK_JSON] = json.encodeToString(normalized)
        }
    }

    suspend fun selectEqualizerPreset(preset: EqualizerPreset) {
        dataStore.edit { prefs ->
            prefs[Keys.EQ_PRESET] = preset.name
            if (preset != EqualizerPreset.CUSTOM) {
                prefs[Keys.EQ_GAINS_JSON] = json.encodeToString(preset.defaultGainsDb)
            }
        }
    }

    suspend fun updateEqualizerState(state: EqualizerState) {
        val clamped = state.clamped()
        dataStore.edit { prefs ->
            prefs[Keys.EQ_PRESET] = clamped.preset.name
            prefs[Keys.EQ_GAINS_JSON] = json.encodeToString(clamped.bandGainsDb)
            prefs[Keys.EQ_ENABLED] = clamped.enabled
        }
    }

    suspend fun setEqualizerBandGain(bandIndex: Int, gainDb: Float) {
        if (bandIndex !in 0..4) return
        dataStore.edit { prefs ->
            val currentPreset = EqualizerPreset.fromDisplayName(prefs[Keys.EQ_PRESET])
            val currentGains = (prefs[Keys.EQ_GAINS_JSON]?.let { raw ->
                runCatching { json.decodeFromString<List<Float>>(raw) }.getOrNull()
            } ?: currentPreset.defaultGainsDb).toMutableList()
            while (currentGains.size < 5) currentGains.add(0f)
            currentGains[bandIndex] = gainDb
            val clamped = EqualizerState(
                preset = EqualizerPreset.CUSTOM,
                bandGainsDb = currentGains,
                enabled = prefs[Keys.EQ_ENABLED] ?: true,
            ).clamped()
            prefs[Keys.EQ_PRESET] = EqualizerPreset.CUSTOM.name
            prefs[Keys.EQ_GAINS_JSON] = json.encodeToString(clamped.bandGainsDb)
        }
    }

    suspend fun updateThemeConfig(transform: (ThemeConfig) -> ThemeConfig) {
        dataStore.edit { prefs ->
            val appearance = prefs[Keys.THEME_APPEARANCE]?.let { raw ->
                ThemeAppearance.entries.firstOrNull { it.name == raw || it.id == raw }
            } ?: ThemeAppearance.CLASSIC_OBSIDIAN
            val accent = prefs[Keys.ACCENT_PRESET]?.let { raw ->
                AccentPreset.entries.firstOrNull { it.name == raw || it.id == raw }
            } ?: AccentPreset.EMERALD
            val current = ThemeConfig(
                appearance = appearance,
                accentPreset = accent,
                reduceEffects = prefs[Keys.REDUCE_EFFECTS] ?: false,
                dynamicSongAccent = prefs[Keys.DYNAMIC_SONG_ACCENT] ?: false,
            )
            val next = transform(current)
            prefs[Keys.THEME_APPEARANCE] = next.appearance.name
            prefs[Keys.ACCENT_PRESET] = next.accentPreset.name
            prefs[Keys.REDUCE_EFFECTS] = next.reduceEffects
            prefs[Keys.DYNAMIC_SONG_ACCENT] = next.dynamicSongAccent
        }
    }

    suspend fun updatePlaybackPreferences(transform: (PlaybackPreferences) -> PlaybackPreferences) {
        dataStore.edit { prefs ->
            val repeatMode = prefs[Keys.REPEAT_MODE]?.let { raw ->
                RepeatMode.entries.firstOrNull { it.name == raw }
            } ?: RepeatMode.OFF
            val current = PlaybackPreferences(
                volume = prefs[Keys.APP_VOLUME] ?: 0.8f,
                isMuted = prefs[Keys.IS_MUTED] ?: false,
                isShuffle = prefs[Keys.IS_SHUFFLE] ?: false,
                repeatMode = repeatMode,
                crossfadeSeconds = prefs[Keys.CROSSFADE_SEC] ?: 0f,
                albumAwareCrossfade = prefs[Keys.ALBUM_AWARE_CROSSFADE] ?: true,
                playbackSpeed = (prefs[Keys.PLAYBACK_SPEED] ?: 1.0f).coerceIn(0.25f, 3.0f),
                lastTrackId = prefs[Keys.LAST_TRACK_ID],
                lastPositionMs = prefs[Keys.LAST_POSITION_MS] ?: 0L,
                selectedOutputDeviceId = prefs[Keys.SELECTED_OUTPUT_DEVICE_ID],
            )
            val next = transform(current)
            prefs[Keys.APP_VOLUME] = next.volume.coerceIn(0f, 1f)
            prefs[Keys.IS_MUTED] = next.isMuted
            prefs[Keys.IS_SHUFFLE] = next.isShuffle
            prefs[Keys.REPEAT_MODE] = next.repeatMode.name
            prefs[Keys.CROSSFADE_SEC] = next.crossfadeSeconds.coerceIn(0f, 12f)
            prefs[Keys.ALBUM_AWARE_CROSSFADE] = next.albumAwareCrossfade
            prefs[Keys.PLAYBACK_SPEED] = next.playbackSpeed.coerceIn(0.25f, 3.0f)
            val lastTrackId = next.lastTrackId
            if (lastTrackId != null) {
                prefs[Keys.LAST_TRACK_ID] = lastTrackId
            } else {
                prefs.remove(Keys.LAST_TRACK_ID)
            }
            prefs[Keys.LAST_POSITION_MS] = next.lastPositionMs.coerceAtLeast(0L)
            val outputDeviceId = next.selectedOutputDeviceId
            if (outputDeviceId != null) {
                prefs[Keys.SELECTED_OUTPUT_DEVICE_ID] = outputDeviceId
            } else {
                prefs.remove(Keys.SELECTED_OUTPUT_DEVICE_ID)
            }
        }
    }

    suspend fun setLastTrack(trackId: String?, positionMs: Long = 0L) {
        updatePlaybackPreferences {
            it.copy(lastTrackId = trackId, lastPositionMs = positionMs)
        }
    }
}
