package com.coda.player.core.database

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import com.coda.player.core.model.AccentPreset
import com.coda.player.core.model.EqualizerPreset
import com.coda.player.core.model.RepeatMode
import com.coda.player.core.model.SmartPlaybackSettings
import com.coda.player.core.model.ThemeAppearance
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class SettingsRepositoryTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private fun createRepository(): SettingsRepository {
        val file = tempFolder.newFile("test_settings.preferences_pb")
        val dataStore = PreferenceDataStoreFactory.create(produceFile = { file })
        return SettingsRepository(dataStore)
    }

    @Test
    fun settingsRepository_persistsDirectoriesEqThemeAndLastTrack() = runTest {
        val repo = createRepository()

        repo.addMusicDirectory("content://tree/music1")
        repo.addMusicDirectory("content://tree/music1") // deduplicated
        repo.addMusicDirectory("content://tree/music2")
        repo.removeMusicDirectory("content://tree/music1")

        val appSettings = repo.appSettings.first()
        assertThat(appSettings.musicDirectories).containsExactly("content://tree/music2")

        repo.selectEqualizerPreset(EqualizerPreset.BASS_BOOST)
        assertThat(repo.equalizerState.first().bandGainsDb)
            .containsExactly(7f, 5f, -1f, 1f, 2f).inOrder()

        repo.setEqualizerBandGain(bandIndex = 2, gainDb = 4.3f)
        val customEq = repo.equalizerState.first()
        assertThat(customEq.preset).isEqualTo(EqualizerPreset.CUSTOM)
        assertThat(customEq.bandGainsDb[2]).isEqualTo(4.5f)

        repo.updateThemeConfig {
            it.copy(
                appearance = ThemeAppearance.AURA_GLASS,
                accentPreset = AccentPreset.CYAN,
                dynamicSongAccent = true,
            )
        }
        val theme = repo.themeConfig.first()
        assertThat(theme.appearance).isEqualTo(ThemeAppearance.AURA_GLASS)
        assertThat(theme.accentPreset).isEqualTo(AccentPreset.CYAN)
        assertThat(theme.dynamicSongAccent).isTrue()

        repo.updateSmartPlaybackSettings(SmartPlaybackSettings(minAudioDurationMs = 200L))
        assertThat(repo.smartPlaybackSettings.first().minAudioDurationMs).isEqualTo(1200L)

        repo.updatePlaybackPreferences {
            it.copy(
                isShuffle = true,
                repeatMode = RepeatMode.ALL,
                crossfadeSeconds = 4.5f,
                albumAwareCrossfade = false,
                playbackSpeed = 1.5f,
            )
        }
        repo.setLastTrack("trk_42", positionMs = 95_000L)
        val prefs = repo.playbackPreferences.first()
        assertThat(prefs.isShuffle).isTrue()
        assertThat(prefs.repeatMode).isEqualTo(RepeatMode.ALL)
        assertThat(prefs.crossfadeSeconds).isEqualTo(4.5f)
        assertThat(prefs.albumAwareCrossfade).isFalse()
        assertThat(prefs.playbackSpeed).isEqualTo(1.5f)
        assertThat(prefs.lastTrackId).isEqualTo("trk_42")
        assertThat(prefs.lastPositionMs).isEqualTo(95_000L)
    }
}
