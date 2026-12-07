package com.coda.player.ui.settings

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.ImageSearch
import androidx.compose.material.icons.rounded.Lyrics
import androidx.compose.material.icons.rounded.Podcasts
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Speaker
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.coda.player.BuildConfig
import com.coda.player.core.model.AccentPreset
import com.coda.player.core.model.AppSettings
import com.coda.player.core.model.AudioOutputDevice
import com.coda.player.core.model.AudioSessionInfo
import com.coda.player.core.model.SmartPlaybackSettings
import com.coda.player.core.model.SmartPlaybackStatus
import com.coda.player.core.model.ThemeAppearance
import com.coda.player.core.model.ThemeConfig
import com.coda.player.core.model.Track
import com.coda.player.core.model.UpdateCheckResult
import com.coda.player.core.model.UpdateStatus
import com.coda.player.core.online.SsrfGuard
import com.coda.player.core.online.listentogether.MqttWebSocketTransport
import com.coda.player.core.ui.theme.CodaPalette
import com.coda.player.core.ui.theme.LocalCodaColors
import com.coda.player.viewmodel.BatchMetadataState
import com.coda.player.viewmodel.OnlineAndSettingsViewModel
import kotlin.math.abs
import kotlin.math.round

private val SPEED_PRESETS = listOf(0.75f, 1.0f, 1.25f, 1.5f, 2.0f)

@Composable
fun SettingsScreen(
    viewModel: OnlineAndSettingsViewModel = hiltViewModel(),
    modifier: Modifier = Modifier,
) {
    val appSettings by viewModel.appSettings.collectAsStateWithLifecycle()
    val smartSettings by viewModel.smartPlaybackSettings.collectAsStateWithLifecycle()
    val audioDevices by viewModel.audioDevices.collectAsStateWithLifecycle()
    val smartStatus by viewModel.smartPlaybackStatus.collectAsStateWithLifecycle()
    val updateResult by viewModel.updateCheckResult.collectAsStateWithLifecycle()
    val libraryTracks by viewModel.libraryTracks.collectAsStateWithLifecycle()
    val isScanning by viewModel.isScanningLibrary.collectAsStateWithLifecycle()
    val playbackState by viewModel.playbackState.collectAsStateWithLifecycle()
    val themeConfig by viewModel.themeConfig.collectAsStateWithLifecycle()
    val batchMetadataState by viewModel.batchMetadataState.collectAsStateWithLifecycle()

    val context = LocalContext.current
    val addMusicFolderLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree(),
    ) { uri: Uri? ->
        if (uri != null) {
            viewModel.addMusicDirectory(uri)
        }
    }

    val downloadFolderLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree(),
    ) { uri: Uri? ->
        if (uri != null) {
            OnlineAndSettingsViewModel.persistTreeUriPermission(context, uri)
            viewModel.setDownloadDirectory(uri)
        }
    }

    SettingsScreenContent(
        appSettings = appSettings,
        themeConfig = themeConfig,
        batchMetadataState = batchMetadataState,
        smartPlaybackSettings = smartSettings,
        audioDevices = audioDevices,
        smartPlaybackStatus = smartStatus,
        updateCheckResult = updateResult,
        libraryTracks = libraryTracks,
        isScanningLibrary = isScanning,
        playbackSpeed = playbackState.playbackSpeed,
        albumAwareCrossfade = playbackState.albumAwareCrossfade,
        onAddMusicDirectoryClick = { addMusicFolderLauncher.launch(null) },
        onRemoveMusicDirectory = { viewModel.removeMusicDirectoryPath(it) },
        onRescanLibrary = { viewModel.rescanLibrary() },
        onFetchMissingArtwork = { viewModel.fetchMissingArtwork() },
        onFetchMissingLyrics = { viewModel.fetchMissingLyrics() },
        onChangeDownloadFolderClick = { downloadFolderLauncher.launch(null) },
        onThemeAppearanceChange = { viewModel.setThemeAppearance(it) },
        onAccentPresetChange = { viewModel.setAccentPreset(it) },
        onDynamicSongAccentChange = { viewModel.setDynamicSongAccent(it) },
        onReduceEffectsChange = { viewModel.setReduceEffects(it) },
        onCrossfadeChange = { viewModel.setCrossfadeSeconds(it) },
        onAlbumAwareCrossfadeChange = { viewModel.setAlbumAwareCrossfade(it) },
        onPlaybackSpeedChange = { viewModel.setPlaybackSpeed(it) },
        onSelectAudioOutput = { viewModel.selectAudioOutput(it) },
        onSetSmartPlaybackEnabled = { viewModel.setSmartPlaybackEnabled(it) },
        onUpdateSmartPlaybackSettings = { viewModel.updateSmartPlaybackSettings(it) },
        onToggleExcludedUsage = { viewModel.toggleExcludedUsage(it) },
        onAddExcludedUsage = { viewModel.addExcludedUsage(it) },
        onRemoveExcludedUsage = { viewModel.removeExcludedUsage(it) },
        onRefreshSmartStatus = { viewModel.refreshSmartPlaybackStatus() },
        onCheckForUpdates = { viewModel.checkForUpdates() },
        onListenTogetherBrokerUrlChange = { viewModel.setListenTogetherBrokerUrl(it) },
        onListenTogetherDisplayNameChange = { viewModel.setListenTogetherDisplayName(it) },
        modifier = modifier,
    )
}

@Composable
fun SettingsScreenContent(
    appSettings: AppSettings,
    themeConfig: ThemeConfig = ThemeConfig(),
    batchMetadataState: BatchMetadataState = BatchMetadataState(),
    smartPlaybackSettings: SmartPlaybackSettings,
    audioDevices: List<AudioOutputDevice>,
    smartPlaybackStatus: SmartPlaybackStatus,
    updateCheckResult: UpdateCheckResult,
    libraryTracks: List<Track>,
    isScanningLibrary: Boolean,
    playbackSpeed: Float,
    albumAwareCrossfade: Boolean = true,
    onAddMusicDirectoryClick: () -> Unit,
    onRemoveMusicDirectory: (String) -> Unit,
    onRescanLibrary: () -> Unit,
    onFetchMissingArtwork: () -> Unit = {},
    onFetchMissingLyrics: () -> Unit = {},
    onChangeDownloadFolderClick: () -> Unit,
    onThemeAppearanceChange: (ThemeAppearance) -> Unit = {},
    onAccentPresetChange: (AccentPreset) -> Unit = {},
    onDynamicSongAccentChange: (Boolean) -> Unit = {},
    onReduceEffectsChange: (Boolean) -> Unit = {},
    onCrossfadeChange: (Float) -> Unit,
    onAlbumAwareCrossfadeChange: (Boolean) -> Unit = {},
    onPlaybackSpeedChange: (Float) -> Unit,
    onSelectAudioOutput: (String?) -> Unit,
    onSetSmartPlaybackEnabled: (Boolean) -> Unit,
    onUpdateSmartPlaybackSettings: (SmartPlaybackSettings) -> Unit,
    onToggleExcludedUsage: (String) -> Unit,
    onAddExcludedUsage: (String) -> Unit,
    onRemoveExcludedUsage: (String) -> Unit,
    onRefreshSmartStatus: () -> Unit,
    onCheckForUpdates: () -> Unit,
    onListenTogetherBrokerUrlChange: (String) -> Unit = {},
    onListenTogetherDisplayNameChange: (String) -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val totalBytes = remember(libraryTracks) { libraryTracks.sumOf { it.sizeBytes } }
    val missingCoversCount = remember(libraryTracks) { libraryTracks.count { it.coverArt.isNullOrBlank() } }
    val missingLyricsCount = remember(libraryTracks) { libraryTracks.count { !it.isOnline && it.lyrics.isNullOrBlank() } }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .background(CodaPalette.BgOled),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 32.dp),
        verticalArrangement = Arrangement.spacedBy(22.dp),
    ) {
        item(key = "settings_header") {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = "Settings",
                    style = MaterialTheme.typography.headlineMedium,
                    color = CodaPalette.TextPrimary,
                )
                Text(
                    text = "${libraryTracks.size} tracks • ${formatStorageSize(totalBytes)}",
                    style = MaterialTheme.typography.labelLarge,
                    color = CodaPalette.TextSecondary,
                )
            }
        }

        item(key = "group_appearance") {
            SettingsGroup(title = "Appearance & Theme") {
                AppearanceThemeSection(
                    themeConfig = themeConfig,
                    onAppearanceChange = onThemeAppearanceChange,
                    onAccentPresetChange = onAccentPresetChange,
                    onDynamicSongAccentChange = onDynamicSongAccentChange,
                    onReduceEffectsChange = onReduceEffectsChange,
                )
            }
        }

        item(key = "group_library_storage") {
            SettingsGroup(title = "Library & Storage") {
                MusicFoldersSection(
                    directories = appSettings.musicDirectories,
                    isScanning = isScanningLibrary,
                    onAddFolder = onAddMusicDirectoryClick,
                    onRemoveFolder = onRemoveMusicDirectory,
                    onRescan = onRescanLibrary,
                )
                MetadataEnrichmentSection(
                    missingCoversCount = missingCoversCount,
                    missingLyricsCount = missingLyricsCount,
                    batchState = batchMetadataState,
                    onFetchArtwork = onFetchMissingArtwork,
                    onFetchLyrics = onFetchMissingLyrics,
                )
                DownloadFolderSection(
                    downloadDirectory = appSettings.downloadDirectory,
                    onBrowse = onChangeDownloadFolderClick,
                )
            }
        }

        item(key = "group_playback_audio") {
            SettingsGroup(title = "Playback & Audio") {
                CrossfadeSection(
                    crossfadeSec = appSettings.crossfadeDurationSec,
                    onCrossfadeChange = onCrossfadeChange,
                )
                SettingsSwitchRow(
                    title = "Gapless Within Albums",
                    subtitle = "Skip crossfade within albums",
                    checked = albumAwareCrossfade,
                    onCheckedChange = onAlbumAwareCrossfadeChange,
                )
                PlaybackSpeedSection(
                    playbackSpeed = playbackSpeed,
                    onPlaybackSpeedChange = onPlaybackSpeedChange,
                )
                AudioOutputSection(
                    audioDevices = audioDevices,
                    onSelectDevice = onSelectAudioOutput,
                )
            }
        }

        item(key = "group_smart_pause") {
            SettingsGroup(title = "Smart Pause") {
                SmartPauseSection(
                    settings = smartPlaybackSettings,
                    status = smartPlaybackStatus,
                    onSetEnabled = onSetSmartPlaybackEnabled,
                    onUpdateSettings = onUpdateSmartPlaybackSettings,
                    onToggleExcludedUsage = onToggleExcludedUsage,
                    onAddExcludedUsage = onAddExcludedUsage,
                    onRemoveExcludedUsage = onRemoveExcludedUsage,
                    onRefreshStatus = onRefreshSmartStatus,
                )
            }
        }

        item(key = "group_listen_together") {
            SettingsGroup(title = "Listen Together") {
                ListenTogetherBrokerSection(
                    displayName = appSettings.listenTogetherDisplayName,
                    brokerUrl = appSettings.listenTogetherBrokerUrl,
                    onSaveDisplayName = onListenTogetherDisplayNameChange,
                    onSaveBrokerUrl = onListenTogetherBrokerUrlChange,
                )
            }
        }

        item(key = "group_about_updates") {
            SettingsGroup(title = "About & Updates") {
                AboutAndUpdatesSection(
                    result = updateCheckResult,
                    onCheckForUpdates = onCheckForUpdates,
                )
            }
        }
    }
}

@Composable
private fun SettingsGroup(
    title: String,
    content: @Composable () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            text = title.uppercase(),
            style = MaterialTheme.typography.labelSmall.copy(
                letterSpacing = 0.9.sp,
                fontWeight = FontWeight.SemiBold,
            ),
            color = CodaPalette.TextSecondary,
            modifier = Modifier.padding(horizontal = 4.dp),
        )
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .background(CodaPalette.BgSurface)
                .border(0.5.dp, CodaPalette.BorderSubtle, RoundedCornerShape(16.dp)),
        ) {
            content()
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MusicFoldersSection(
    directories: List<String>,
    isScanning: Boolean,
    onAddFolder: () -> Unit,
    onRemoveFolder: (String) -> Unit,
    onRescan: () -> Unit,
) {
    val colors = LocalCodaColors.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "Music Folders",
                style = MaterialTheme.typography.titleMedium,
                color = CodaPalette.TextPrimary,
                modifier = Modifier.weight(1f),
            )

            Spacer(modifier = Modifier.width(8.dp))

            Row(
                modifier = Modifier
                    .defaultMinSize(minHeight = 40.dp)
                    .clip(RoundedCornerShape(50))
                    .background(CodaPalette.BgSurfaceElevated)
                    .border(0.5.dp, CodaPalette.BorderSubtle, RoundedCornerShape(50))
                    .clickable(enabled = !isScanning, role = Role.Button, onClick = onRescan)
                    .padding(horizontal = 14.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                if (isScanning) {
                    CircularProgressIndicator(
                        color = colors.accent,
                        modifier = Modifier.size(14.dp),
                        strokeWidth = 2.dp,
                    )
                } else {
                    Icon(
                        imageVector = Icons.Rounded.Refresh,
                        contentDescription = null,
                        tint = colors.accent,
                        modifier = Modifier.size(16.dp),
                    )
                }
                Text(
                    text = if (isScanning) "Scanning" else "Rescan",
                    style = MaterialTheme.typography.labelLarge,
                    color = CodaPalette.TextPrimary,
                )
            }
        }

        if (directories.isNotEmpty()) {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                directories.forEach { dir ->
                    Row(
                        modifier = Modifier
                            .defaultMinSize(minHeight = 36.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(CodaPalette.BgSurfaceElevated)
                            .border(0.5.dp, CodaPalette.BorderSubtle, RoundedCornerShape(10.dp))
                            .padding(start = 12.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(
                            text = formatFolderLabel(dir),
                            style = MaterialTheme.typography.labelLarge,
                            color = CodaPalette.TextPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        IconButton(
                            onClick = { onRemoveFolder(dir) },
                            modifier = Modifier.size(36.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.DeleteOutline,
                                contentDescription = "Remove folder",
                                tint = CodaPalette.TextSecondary,
                                modifier = Modifier.size(16.dp),
                            )
                        }
                    }
                }
            }
        }

        Row(
            modifier = Modifier
                .defaultMinSize(minHeight = 40.dp)
                .clip(RoundedCornerShape(50))
                .background(colors.accent)
                .clickable(role = Role.Button, onClick = onAddFolder)
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Icon(
                imageVector = Icons.Rounded.Add,
                contentDescription = null,
                tint = Color.Black,
                modifier = Modifier.size(16.dp),
            )
            Text(
                text = "Add Folder",
                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                color = Color.Black,
            )
        }
    }
}

@Composable
private fun DownloadFolderSection(
    downloadDirectory: String,
    onBrowse: () -> Unit,
) {
    val colors = LocalCodaColors.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(end = 12.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = "Download Folder",
                style = MaterialTheme.typography.titleMedium,
                color = CodaPalette.TextPrimary,
            )
            Text(
                text = downloadDirectory.ifBlank { "App Music Storage (Default)" },
                style = MaterialTheme.typography.bodyMedium,
                color = CodaPalette.TextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }

        Row(
            modifier = Modifier
                .defaultMinSize(minHeight = 40.dp)
                .clip(RoundedCornerShape(50))
                .background(CodaPalette.BgSurfaceElevated)
                .border(0.5.dp, CodaPalette.BorderSubtle, RoundedCornerShape(50))
                .clickable(role = Role.Button, onClick = onBrowse)
                .padding(horizontal = 14.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Icon(
                imageVector = Icons.Rounded.FolderOpen,
                contentDescription = null,
                tint = colors.accent,
                modifier = Modifier.size(16.dp),
            )
            Text(
                text = "Browse",
                style = MaterialTheme.typography.labelLarge,
                color = CodaPalette.TextPrimary,
            )
        }
    }
}

@Composable
private fun CrossfadeSection(
    crossfadeSec: Float,
    onCrossfadeChange: (Float) -> Unit,
) {
    val colors = LocalCodaColors.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "Crossfade",
                style = MaterialTheme.typography.titleMedium,
                color = CodaPalette.TextPrimary,
            )
            Text(
                text = if (crossfadeSec <= 0f) "Off" else "${"%.1f".format(crossfadeSec)}s",
                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                color = colors.accent,
            )
        }

        Slider(
            value = crossfadeSec.coerceIn(0f, 12f),
            onValueChange = { raw ->
                val snapped = (round(raw * 2f) / 2f).coerceIn(0f, 12f)
                onCrossfadeChange(snapped)
            },
            valueRange = 0f..12f,
            steps = 23,
            colors = SliderDefaults.colors(
                thumbColor = colors.accent,
                activeTrackColor = colors.accent,
                inactiveTrackColor = CodaPalette.BgSurfaceElevated,
            ),
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text("Off", style = MaterialTheme.typography.labelSmall, color = CodaPalette.TextMuted)
            Text("6s", style = MaterialTheme.typography.labelSmall, color = CodaPalette.TextMuted)
            Text("12s", style = MaterialTheme.typography.labelSmall, color = CodaPalette.TextMuted)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PlaybackSpeedSection(
    playbackSpeed: Float,
    onPlaybackSpeedChange: (Float) -> Unit,
) {
    val colors = LocalCodaColors.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "Playback Speed",
                style = MaterialTheme.typography.titleMedium,
                color = CodaPalette.TextPrimary,
            )
            Text(
                text = formatSpeed(playbackSpeed),
                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                color = colors.accent,
            )
        }

        Slider(
            value = playbackSpeed.coerceIn(0.5f, 2.0f),
            onValueChange = { raw ->
                val snapped = (round(raw * 20f) / 20f).coerceIn(0.5f, 2.0f)
                onPlaybackSpeedChange(snapped)
            },
            valueRange = 0.5f..2.0f,
            colors = SliderDefaults.colors(
                thumbColor = colors.accent,
                activeTrackColor = colors.accent,
                inactiveTrackColor = CodaPalette.BgSurfaceElevated,
            ),
        )

        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            SPEED_PRESETS.forEach { preset ->
                val selected = abs(playbackSpeed - preset) < 0.03f
                Box(
                    modifier = Modifier
                        .defaultMinSize(minHeight = 36.dp)
                        .clip(RoundedCornerShape(50))
                        .background(if (selected) colors.accent else CodaPalette.BgSurfaceElevated)
                        .border(
                            0.5.dp,
                            if (selected) Color.Transparent else CodaPalette.BorderSubtle,
                            RoundedCornerShape(50),
                        )
                        .clickable(role = Role.Button) { onPlaybackSpeedChange(preset) }
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = formatSpeed(preset),
                        style = MaterialTheme.typography.labelLarge.copy(
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                        ),
                        color = if (selected) Color.Black else CodaPalette.TextSecondary,
                    )
                }
            }
        }
    }
}

@Composable
private fun SettingsSwitchRow(
    title: String,
    subtitle: String? = null,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = LocalCodaColors.current
    Row(
        modifier = modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 56.dp)
            .clickable(role = Role.Switch) { onCheckedChange(!checked) }
            .padding(horizontal = 16.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(end = 12.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                color = CodaPalette.TextPrimary,
            )
            if (!subtitle.isNullOrBlank()) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodyMedium,
                    color = CodaPalette.TextSecondary,
                )
            }
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = Color.Black,
                checkedTrackColor = colors.accent,
                uncheckedThumbColor = CodaPalette.TextSecondary,
                uncheckedTrackColor = CodaPalette.BgSurfaceElevated,
                uncheckedBorderColor = CodaPalette.BorderSubtle,
            ),
        )
    }
}

@Composable
private fun AudioOutputSection(
    audioDevices: List<AudioOutputDevice>,
    onSelectDevice: (String?) -> Unit,
) {
    val colors = LocalCodaColors.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(
                imageVector = Icons.Rounded.Speaker,
                contentDescription = null,
                tint = CodaPalette.TextSecondary,
                modifier = Modifier.size(18.dp),
            )
            Text(
                text = "Audio Output",
                style = MaterialTheme.typography.titleMedium,
                color = CodaPalette.TextPrimary,
            )
        }

        if (audioDevices.isEmpty()) {
            Text(
                text = "System Default",
                style = MaterialTheme.typography.bodyMedium,
                color = CodaPalette.TextSecondary,
            )
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                audioDevices.forEach { device ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 48.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(if (device.isActive) colors.accentMuted else CodaPalette.BgSurfaceElevated)
                            .border(
                                0.5.dp,
                                if (device.isActive) colors.accentBorder else CodaPalette.BorderSubtle,
                                RoundedCornerShape(12.dp),
                            )
                            .clickable(role = Role.RadioButton) { onSelectDevice(device.id) }
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = device.name,
                                style = MaterialTheme.typography.bodyLarge.copy(
                                    fontWeight = if (device.isActive) FontWeight.SemiBold else FontWeight.Normal,
                                ),
                                color = if (device.isActive) colors.accent else CodaPalette.TextPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = device.type.uppercase(),
                                style = MaterialTheme.typography.labelSmall,
                                color = CodaPalette.TextSecondary,
                            )
                        }
                        if (device.isActive) {
                            Icon(
                                imageVector = Icons.Rounded.Check,
                                contentDescription = "Active output",
                                tint = colors.accent,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SmartPauseSection(
    settings: SmartPlaybackSettings,
    status: SmartPlaybackStatus,
    onSetEnabled: (Boolean) -> Unit,
    onUpdateSettings: (SmartPlaybackSettings) -> Unit,
    onToggleExcludedUsage: (String) -> Unit,
    onAddExcludedUsage: (String) -> Unit,
    onRemoveExcludedUsage: (String) -> Unit,
    onRefreshStatus: () -> Unit,
) {
    val colors = LocalCodaColors.current
    var newExcludedInput by rememberSaveable { mutableStateOf("") }
    var showSessions by rememberSaveable { mutableStateOf(false) }

    fun isUsageExcluded(key: String): Boolean {
        val stem = key.trim().lowercase().removeSuffix(".exe")
        return settings.excludedApplications.any {
            it.trim().lowercase().removeSuffix(".exe") == stem
        }
    }

    Column(modifier = Modifier.fillMaxWidth()) {
        SettingsSwitchRow(
            title = if (status.isExternalAudioActive) "Smart Pause • External Audio" else "Smart Pause",
            checked = settings.enabled,
            onCheckedChange = onSetEnabled,
        )

        SettingsSwitchRow(
            title = "Auto-Pause",
            checked = settings.autoPause,
            onCheckedChange = { onUpdateSettings(settings.copy(autoPause = it)) },
        )

        SettingsSwitchRow(
            title = "Auto-Resume",
            checked = settings.autoResume,
            onCheckedChange = { onUpdateSettings(settings.copy(autoResume = it)) },
        )

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "Resume Delay",
                        style = MaterialTheme.typography.bodyLarge,
                        color = CodaPalette.TextPrimary,
                    )
                    Text(
                        text = "${"%.1f".format(settings.resumeDelayMs / 1000f)}s",
                        style = MaterialTheme.typography.labelLarge,
                        color = colors.accent,
                    )
                }
                Slider(
                    value = settings.resumeDelayMs.toFloat().coerceIn(0f, 6000f),
                    onValueChange = { v ->
                        val snapped = (round(v / 250f) * 250f).toLong().coerceIn(0L, 6000L)
                        onUpdateSettings(settings.copy(resumeDelayMs = snapped))
                    },
                    valueRange = 0f..6000f,
                    colors = SliderDefaults.colors(
                        thumbColor = colors.accent,
                        activeTrackColor = colors.accent,
                        inactiveTrackColor = CodaPalette.BgSurfaceElevated,
                    ),
                )
            }

            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "Trigger Duration",
                        style = MaterialTheme.typography.bodyLarge,
                        color = CodaPalette.TextPrimary,
                    )
                    Text(
                        text = "${settings.minAudioDurationMs}ms",
                        style = MaterialTheme.typography.labelLarge,
                        color = colors.accent,
                    )
                }
                Slider(
                    value = settings.minAudioDurationMs.toFloat().coerceIn(800f, 3000f),
                    onValueChange = { v ->
                        val snapped = (round(v / 100f) * 100f).toLong().coerceIn(800L, 3000L)
                        onUpdateSettings(settings.copy(minAudioDurationMs = snapped))
                    },
                    valueRange = 800f..3000f,
                    colors = SliderDefaults.colors(
                        thumbColor = colors.accent,
                        activeTrackColor = colors.accent,
                        inactiveTrackColor = CodaPalette.BgSurfaceElevated,
                    ),
                )
            }

            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "Sensitivity",
                    style = MaterialTheme.typography.bodyLarge,
                    color = CodaPalette.TextPrimary,
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    val options = listOf(
                        Triple("High", 0.002f, settings.activityThreshold <= 0.003f),
                        Triple(
                            "Normal",
                            0.005f,
                            settings.activityThreshold > 0.003f && settings.activityThreshold < 0.01f,
                        ),
                        Triple("Low", 0.015f, settings.activityThreshold >= 0.01f),
                    )
                    options.forEach { (label, value, active) ->
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .defaultMinSize(minHeight = 40.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(if (active) colors.accentMuted else CodaPalette.BgSurfaceElevated)
                                .border(
                                    0.5.dp,
                                    if (active) colors.accentBorder else CodaPalette.BorderSubtle,
                                    RoundedCornerShape(10.dp),
                                )
                                .clickable(role = Role.RadioButton) {
                                    onUpdateSettings(settings.copy(activityThreshold = value))
                                },
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = label,
                                style = MaterialTheme.typography.labelLarge.copy(
                                    fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
                                ),
                                color = if (active) colors.accent else CodaPalette.TextSecondary,
                            )
                        }
                    }
                }
            }
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                text = "Excluded Audio Usages",
                style = MaterialTheme.typography.titleMedium,
                color = CodaPalette.TextPrimary,
            )

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OnlineAndSettingsViewModel.QUICK_EXCLUDED_USAGES.forEach { usage ->
                    val excluded = isUsageExcluded(usage)
                    Box(
                        modifier = Modifier
                            .defaultMinSize(minHeight = 36.dp)
                            .clip(RoundedCornerShape(50))
                            .background(if (excluded) colors.accentMuted else CodaPalette.BgSurfaceElevated)
                            .border(
                                0.5.dp,
                                if (excluded) colors.accentBorder else CodaPalette.BorderSubtle,
                                RoundedCornerShape(50),
                            )
                            .clickable(role = Role.Checkbox) { onToggleExcludedUsage(usage) }
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = if (excluded) "× $usage" else "+ $usage",
                            style = MaterialTheme.typography.labelLarge,
                            color = if (excluded) colors.accent else CodaPalette.TextSecondary,
                        )
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                OutlinedTextField(
                    value = newExcludedInput,
                    onValueChange = { newExcludedInput = it },
                    singleLine = true,
                    placeholder = {
                        Text(
                            text = "Exclude app...",
                            style = MaterialTheme.typography.bodyMedium,
                            color = CodaPalette.TextMuted,
                        )
                    },
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(
                        onDone = {
                            if (newExcludedInput.isNotBlank()) {
                                onAddExcludedUsage(newExcludedInput)
                                newExcludedInput = ""
                            }
                        },
                    ),
                    shape = RoundedCornerShape(12.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedContainerColor = CodaPalette.BgOled,
                        unfocusedContainerColor = CodaPalette.BgOled,
                        focusedBorderColor = colors.accent,
                        unfocusedBorderColor = CodaPalette.BorderSubtle,
                        focusedTextColor = CodaPalette.TextPrimary,
                        unfocusedTextColor = CodaPalette.TextPrimary,
                    ),
                    modifier = Modifier.weight(1f),
                )

                val canAdd = newExcludedInput.isNotBlank()
                Box(
                    modifier = Modifier
                        .defaultMinSize(minHeight = 48.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(if (canAdd) CodaPalette.BgSurfaceElevated else CodaPalette.BgHover)
                        .border(0.5.dp, CodaPalette.BorderSubtle, RoundedCornerShape(12.dp))
                        .clickable(enabled = canAdd, role = Role.Button) {
                            onAddExcludedUsage(newExcludedInput)
                            newExcludedInput = ""
                        }
                        .padding(horizontal = 14.dp, vertical = 14.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = "Exclude",
                        style = MaterialTheme.typography.labelLarge,
                        color = if (canAdd) CodaPalette.TextPrimary else CodaPalette.TextMuted,
                    )
                }
            }

            if (settings.excludedApplications.isNotEmpty()) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    settings.excludedApplications.forEach { app ->
                        Row(
                            modifier = Modifier
                                .defaultMinSize(minHeight = 36.dp)
                                .clip(RoundedCornerShape(50))
                                .background(colors.accentMuted)
                                .border(0.5.dp, colors.accentBorder, RoundedCornerShape(50))
                                .clickable(role = Role.Button) { onRemoveExcludedUsage(app) }
                                .padding(horizontal = 12.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Text(
                                text = app,
                                style = MaterialTheme.typography.labelLarge,
                                color = colors.accent,
                            )
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = "Remove $app",
                                tint = colors.accent,
                                modifier = Modifier.size(14.dp),
                            )
                        }
                    }
                }
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .defaultMinSize(minHeight = 48.dp)
                .clickable(role = Role.Button) { showSessions = !showSessions }
                .padding(horizontal = 16.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "Live Audio Sessions (${status.activeSessions.size})",
                style = MaterialTheme.typography.bodyMedium,
                color = CodaPalette.TextSecondary,
            )
            Icon(
                imageVector = if (showSessions) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                contentDescription = if (showSessions) "Collapse sessions" else "Expand sessions",
                tint = CodaPalette.TextSecondary,
                modifier = Modifier.size(20.dp),
            )
        }

        AnimatedVisibility(visible = showSessions) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 16.dp, end = 16.dp, bottom = 14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                ) {
                    Row(
                        modifier = Modifier
                            .defaultMinSize(minHeight = 36.dp)
                            .clip(RoundedCornerShape(50))
                            .clickable(role = Role.Button, onClick = onRefreshStatus)
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Refresh,
                            contentDescription = null,
                            tint = colors.accent,
                            modifier = Modifier.size(14.dp),
                        )
                        Text(
                            text = "Refresh",
                            style = MaterialTheme.typography.labelLarge,
                            color = colors.accent,
                        )
                    }
                }

                if (status.activeSessions.isEmpty()) {
                    Text(
                        text = "None active",
                        style = MaterialTheme.typography.bodyMedium,
                        color = CodaPalette.TextMuted,
                    )
                } else {
                    status.activeSessions.forEach { sess ->
                        LiveSessionRow(
                            session = sess,
                            onToggleExclude = { onToggleExcludedUsage(sess.processName) },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun LiveSessionRow(
    session: AudioSessionInfo,
    onToggleExclude: () -> Unit,
) {
    val colors = LocalCodaColors.current
    val dotColor = when {
        session.isExcluded -> CodaPalette.Gold
        session.isProducingAudio -> colors.accent
        else -> CodaPalette.TextMuted
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(CodaPalette.BgSurfaceElevated)
            .border(0.5.dp, CodaPalette.BorderSubtle, RoundedCornerShape(10.dp))
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box(
            modifier = Modifier
                .size(8.dp)
                .clip(CircleShape)
                .background(dotColor),
        )
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = session.displayName.ifBlank { session.processName },
                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                color = CodaPalette.TextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = session.processName,
                style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                color = CodaPalette.TextMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Text(
            text = if (session.isExcluded) "Include" else "Exclude",
            style = MaterialTheme.typography.labelLarge,
            color = if (session.isExcluded) colors.accent else CodaPalette.TextPrimary,
            modifier = Modifier
                .clip(RoundedCornerShape(50))
                .background(CodaPalette.BgOled)
                .border(0.5.dp, CodaPalette.BorderSubtle, RoundedCornerShape(50))
                .clickable(role = Role.Button, onClick = onToggleExclude)
                .padding(horizontal = 10.dp, vertical = 6.dp),
        )
    }
}

@Composable
private fun AboutAndUpdatesSection(
    result: UpdateCheckResult,
    onCheckForUpdates: () -> Unit,
) {
    val colors = LocalCodaColors.current
    val uriHandler = LocalUriHandler.current
    val isChecking = result.status == UpdateStatus.CHECKING

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "CODA v${result.currentVersion.ifBlank { BuildConfig.VERSION_NAME }}",
                style = MaterialTheme.typography.titleMedium,
                color = CodaPalette.TextPrimary,
                modifier = Modifier.weight(1f),
            )

            Row(
                modifier = Modifier
                    .defaultMinSize(minHeight = 40.dp)
                    .clip(RoundedCornerShape(50))
                    .background(CodaPalette.BgSurfaceElevated)
                    .border(0.5.dp, CodaPalette.BorderSubtle, RoundedCornerShape(50))
                    .clickable(enabled = !isChecking, role = Role.Button, onClick = onCheckForUpdates)
                    .padding(horizontal = 14.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                if (isChecking) {
                    CircularProgressIndicator(
                        color = colors.accent,
                        modifier = Modifier.size(14.dp),
                        strokeWidth = 2.dp,
                    )
                } else {
                    Icon(
                        imageVector = Icons.Rounded.Refresh,
                        contentDescription = null,
                        tint = colors.accent,
                        modifier = Modifier.size(16.dp),
                    )
                }
                Text(
                    text = if (isChecking) "Checking" else "Check Updates",
                    style = MaterialTheme.typography.labelLarge,
                    color = CodaPalette.TextPrimary,
                )
            }
        }

        when (result.status) {
            UpdateStatus.UP_TO_DATE -> {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(colors.accentMuted)
                        .border(0.5.dp, colors.accentBorder, RoundedCornerShape(10.dp))
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Check,
                        contentDescription = null,
                        tint = colors.accent,
                        modifier = Modifier.size(16.dp),
                    )
                    Text(
                        text = "Up to date (v${result.latestVersion ?: result.currentVersion})",
                        style = MaterialTheme.typography.labelLarge,
                        color = colors.accent,
                    )
                }
            }

            UpdateStatus.UPDATE_AVAILABLE -> {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(CodaPalette.BgSurfaceElevated)
                        .border(0.5.dp, colors.accentBorder, RoundedCornerShape(12.dp))
                        .padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = "Update Available: v${result.latestVersion.orEmpty()}",
                        style = MaterialTheme.typography.titleMedium,
                        color = colors.accent,
                    )
                    if (!result.releaseNotes.isNullOrBlank()) {
                        Text(
                            text = result.releaseNotes.orEmpty(),
                            style = MaterialTheme.typography.bodyMedium,
                            color = CodaPalette.TextSecondary,
                        )
                    }
                    val url = result.downloadUrl
                    if (!url.isNullOrBlank()) {
                        Row(
                            modifier = Modifier
                                .defaultMinSize(minHeight = 40.dp)
                                .clip(RoundedCornerShape(50))
                                .background(colors.accent)
                                .clickable(role = Role.Button) {
                                    runCatching { uriHandler.openUri(url) }
                                }
                                .padding(horizontal = 16.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.OpenInNew,
                                contentDescription = null,
                                tint = Color.Black,
                                modifier = Modifier.size(15.dp),
                            )
                            Text(
                                text = "Download v${result.latestVersion.orEmpty()}",
                                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                                color = Color.Black,
                            )
                        }
                    }
                }
            }

            UpdateStatus.ERROR -> {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(CodaPalette.Danger.copy(alpha = 0.12f))
                        .border(0.5.dp, CodaPalette.Danger.copy(alpha = 0.28f), RoundedCornerShape(10.dp))
                        .padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.ErrorOutline,
                        contentDescription = null,
                        tint = CodaPalette.Danger,
                        modifier = Modifier.size(18.dp),
                    )
                    Text(
                        text = result.errorMessage ?: "Failed to check for updates",
                        style = MaterialTheme.typography.bodyMedium,
                        color = CodaPalette.Danger,
                    )
                }
            }

            UpdateStatus.IDLE, UpdateStatus.CHECKING -> Unit
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AppearanceThemeSection(
    themeConfig: ThemeConfig,
    onAppearanceChange: (ThemeAppearance) -> Unit,
    onAccentPresetChange: (AccentPreset) -> Unit,
    onDynamicSongAccentChange: (Boolean) -> Unit,
    onReduceEffectsChange: (Boolean) -> Unit,
) {
    val colors = LocalCodaColors.current
    Column(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = "Visual Style",
                style = MaterialTheme.typography.titleMedium,
                color = CodaPalette.TextPrimary,
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                ThemeAppearance.entries.forEach { style ->
                    val selected = themeConfig.appearance == style
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .defaultMinSize(minHeight = 42.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(if (selected) colors.accentMuted else CodaPalette.BgSurfaceElevated)
                            .border(
                                0.5.dp,
                                if (selected) colors.accentBorder else CodaPalette.BorderSubtle,
                                RoundedCornerShape(12.dp),
                            )
                            .clickable(role = Role.RadioButton) { onAppearanceChange(style) }
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = style.label,
                            style = MaterialTheme.typography.labelLarge.copy(
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                            ),
                            color = if (selected) colors.accent else CodaPalette.TextSecondary,
                            maxLines = 1,
                        )
                    }
                }
            }

            Text(
                text = "Accent Color",
                style = MaterialTheme.typography.titleMedium,
                color = CodaPalette.TextPrimary,
                modifier = Modifier.padding(top = 4.dp),
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                AccentPreset.entries.forEach { preset ->
                    val selected = !themeConfig.dynamicSongAccent && themeConfig.accentPreset == preset
                    val swatchColor = Color(preset.primaryHex)
                    Row(
                        modifier = Modifier
                            .defaultMinSize(minHeight = 38.dp)
                            .clip(CircleShape)
                            .background(if (selected) swatchColor.copy(alpha = 0.18f) else CodaPalette.BgSurfaceElevated)
                            .border(
                                width = if (selected) 1.dp else 0.5.dp,
                                color = if (selected) swatchColor else CodaPalette.BorderSubtle,
                                shape = CircleShape,
                            )
                            .clickable(role = Role.RadioButton) {
                                if (themeConfig.dynamicSongAccent) {
                                    onDynamicSongAccentChange(false)
                                }
                                onAccentPresetChange(preset)
                            }
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(7.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(12.dp)
                                .clip(CircleShape)
                                .background(swatchColor),
                        )
                        Text(
                            text = preset.label,
                            style = MaterialTheme.typography.labelLarge.copy(
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                            ),
                            color = if (selected) swatchColor else CodaPalette.TextSecondary,
                        )
                    }
                }
            }
        }

        SettingsSwitchRow(
            title = "Dynamic Song Accent",
            checked = themeConfig.dynamicSongAccent,
            onCheckedChange = onDynamicSongAccentChange,
        )

        SettingsSwitchRow(
            title = "Reduce Visual Effects",
            checked = themeConfig.reduceEffects,
            onCheckedChange = onReduceEffectsChange,
        )
    }
}

@Composable
private fun MetadataEnrichmentSection(
    missingCoversCount: Int,
    missingLyricsCount: Int,
    batchState: BatchMetadataState,
    onFetchArtwork: () -> Unit,
    onFetchLyrics: () -> Unit,
) {
    val colors = LocalCodaColors.current
    val busy = batchState.isFetchingArtwork || batchState.isFetchingLyrics

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(
                imageVector = Icons.Rounded.AutoAwesome,
                contentDescription = null,
                tint = colors.accent,
                modifier = Modifier.size(18.dp),
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Metadata & Lyrics",
                    style = MaterialTheme.typography.titleMedium,
                    color = CodaPalette.TextPrimary,
                )
                Text(
                    text = "$missingCoversCount missing art • $missingLyricsCount missing lyrics",
                    style = MaterialTheme.typography.bodyMedium,
                    color = CodaPalette.TextSecondary,
                )
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier
                    .weight(1f)
                    .defaultMinSize(minHeight = 40.dp)
                    .clip(RoundedCornerShape(50))
                    .background(CodaPalette.BgSurfaceElevated)
                    .border(0.5.dp, CodaPalette.BorderSubtle, RoundedCornerShape(50))
                    .clickable(enabled = !busy, role = Role.Button, onClick = onFetchArtwork)
                    .padding(horizontal = 12.dp, vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center,
            ) {
                if (batchState.isFetchingArtwork) {
                    CircularProgressIndicator(
                        color = colors.accent,
                        modifier = Modifier.size(14.dp),
                        strokeWidth = 2.dp,
                    )
                } else {
                    Icon(
                        imageVector = Icons.Rounded.ImageSearch,
                        contentDescription = null,
                        tint = colors.accent,
                        modifier = Modifier.size(16.dp),
                    )
                }
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = "Fetch Artwork",
                    style = MaterialTheme.typography.labelLarge,
                    color = CodaPalette.TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            Row(
                modifier = Modifier
                    .weight(1f)
                    .defaultMinSize(minHeight = 40.dp)
                    .clip(RoundedCornerShape(50))
                    .background(CodaPalette.BgSurfaceElevated)
                    .border(0.5.dp, CodaPalette.BorderSubtle, RoundedCornerShape(50))
                    .clickable(enabled = !busy, role = Role.Button, onClick = onFetchLyrics)
                    .padding(horizontal = 12.dp, vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center,
            ) {
                if (batchState.isFetchingLyrics) {
                    CircularProgressIndicator(
                        color = colors.accent,
                        modifier = Modifier.size(14.dp),
                        strokeWidth = 2.dp,
                    )
                } else {
                    Icon(
                        imageVector = Icons.Rounded.Lyrics,
                        contentDescription = null,
                        tint = colors.accent,
                        modifier = Modifier.size(16.dp),
                    )
                }
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = "Fetch Lyrics",
                    style = MaterialTheme.typography.labelLarge,
                    color = CodaPalette.TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }

        val statusMsg = batchState.progressText ?: batchState.lastSummary
        if (!statusMsg.isNullOrBlank()) {
            Text(
                text = statusMsg,
                style = MaterialTheme.typography.labelLarge,
                color = colors.accent,
            )
        }
    }
}

@Composable
private fun ListenTogetherBrokerSection(
    displayName: String,
    brokerUrl: String,
    onSaveDisplayName: (String) -> Unit,
    onSaveBrokerUrl: (String) -> Unit,
) {
    val colors = LocalCodaColors.current
    var nameDraft by rememberSaveable(displayName) { mutableStateOf(displayName) }
    var draft by rememberSaveable(brokerUrl) { mutableStateOf(brokerUrl) }
    var validationError by remember { mutableStateOf<String?>(null) }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(
            text = "Display Name (Optional)",
            style = MaterialTheme.typography.titleMedium,
            color = CodaPalette.TextPrimary,
        )
        OutlinedTextField(
            value = nameDraft,
            onValueChange = { if (it.length <= 24) nameDraft = it },
            singleLine = true,
            placeholder = {
                Text(
                    text = "e.g. Alex",
                    color = CodaPalette.TextMuted,
                )
            },
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(
                onDone = { onSaveDisplayName(nameDraft.trim()) },
            ),
            shape = RoundedCornerShape(12.dp),
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = colors.accent,
                unfocusedBorderColor = CodaPalette.BorderSubtle,
                focusedTextColor = CodaPalette.TextPrimary,
                unfocusedTextColor = CodaPalette.TextPrimary,
            ),
            modifier = Modifier.fillMaxWidth(),
        )
        if (nameDraft.trim() != displayName.trim()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = 38.dp)
                    .clip(CircleShape)
                    .background(CodaPalette.BgSurfaceElevated)
                    .border(0.5.dp, colors.accent.copy(alpha = 0.5f), CircleShape)
                    .clickable { onSaveDisplayName(nameDraft.trim()) }
                    .padding(vertical = 8.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = "Save Display Name",
                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                    color = colors.accent,
                )
            }
        }

        Spacer(Modifier.height(4.dp))
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(
                imageVector = Icons.Rounded.Podcasts,
                contentDescription = null,
                tint = colors.accent,
                modifier = Modifier.size(18.dp),
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Custom MQTT Broker URL (Optional)",
                    style = MaterialTheme.typography.titleMedium,
                    color = CodaPalette.TextPrimary,
                )
                Text(
                    text = "Default failover: ${MqttWebSocketTransport.DEFAULT_BROKERS.first()}",
                    style = MaterialTheme.typography.bodySmall,
                    color = CodaPalette.TextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }

        OutlinedTextField(
            value = draft,
            onValueChange = {
                draft = it
                validationError = null
            },
            singleLine = true,
            placeholder = {
                Text(
                    text = "wss://broker.emqx.io:8084/mqtt",
                    color = CodaPalette.TextMuted,
                )
            },
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(
                onDone = {
                    val trimmed = draft.trim()
                    if (trimmed.isEmpty() || SsrfGuard.isSafeWebSocketUrl(trimmed)) {
                        validationError = null
                        onSaveBrokerUrl(trimmed)
                    } else {
                        validationError = "Enter a valid public wss:// URL"
                    }
                },
            ),
            shape = RoundedCornerShape(12.dp),
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = colors.accent,
                unfocusedBorderColor = CodaPalette.BorderSubtle,
                focusedTextColor = CodaPalette.TextPrimary,
                unfocusedTextColor = CodaPalette.TextPrimary,
            ),
            modifier = Modifier.fillMaxWidth(),
        )

        if (!validationError.isNullOrBlank()) {
            Text(
                text = validationError.orEmpty(),
                style = MaterialTheme.typography.bodySmall,
                color = CodaPalette.Danger,
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .defaultMinSize(minHeight = 40.dp)
                    .clip(CircleShape)
                    .background(colors.accent)
                    .clickable {
                        val trimmed = draft.trim()
                        if (trimmed.isEmpty() || SsrfGuard.isSafeWebSocketUrl(trimmed)) {
                            validationError = null
                            onSaveBrokerUrl(trimmed)
                        } else {
                            validationError = "Enter a valid public wss:// URL"
                        }
                    }
                    .padding(vertical = 9.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = "Save Override",
                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                    color = Color.Black,
                )
            }
            if (brokerUrl.isNotBlank() || draft.isNotBlank()) {
                Box(
                    modifier = Modifier
                        .defaultMinSize(minHeight = 40.dp)
                        .clip(CircleShape)
                        .background(CodaPalette.BgSurfaceElevated)
                        .border(0.5.dp, CodaPalette.BorderSubtle, CircleShape)
                        .clickable {
                            draft = ""
                            validationError = null
                            onSaveBrokerUrl("")
                        }
                        .padding(horizontal = 16.dp, vertical = 9.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = "Reset",
                        style = MaterialTheme.typography.labelLarge,
                        color = CodaPalette.TextPrimary,
                    )
                }
            }
        }
    }
}

private fun formatSpeed(speed: Float): String {
    val snapped = round(speed * 20f) / 20f
    return if (abs(snapped - round(snapped * 10f) / 10f) < 0.01f) {
        "${"%.1f".format(snapped)}x"
    } else {
        "${"%.2f".format(snapped)}x"
    }
}

private fun formatFolderLabel(raw: String): String {
    val decoded = runCatching { Uri.decode(raw) }.getOrDefault(raw)
    val segment = decoded.substringAfterLast('/').substringAfterLast(':').trim()
    return segment.ifEmpty { decoded }
}

private fun formatStorageSize(bytes: Long): String {
    if (bytes <= 0L) return "0 B"
    val kb = bytes / 1024.0
    val mb = kb / 1024.0
    val gb = mb / 1024.0
    return when {
        gb >= 1.0 -> "${"%.2f".format(gb)} GB"
        mb >= 1.0 -> "${"%.1f".format(mb)} MB"
        else -> "${"%.0f".format(kb)} KB"
    }
}
