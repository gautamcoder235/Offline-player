package com.coda.player.ui.player

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.MicNone
import androidx.compose.material.icons.rounded.Replay
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.coda.player.core.audio.timer.SleepTimerController
import com.coda.player.core.model.LyricsDocument
import com.coda.player.core.online.LrcParser
import com.coda.player.core.ui.components.TrackArtPlaceholder
import com.coda.player.core.ui.theme.CodaPalette
import com.coda.player.core.ui.theme.LocalCodaColors
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.round

internal val CodaMinimalBg = Color(0xFF09090B)
internal val CodaMinimalSheetBg = Color(0xFF131317)
internal val CodaMinimalElevatedBg = Color(0xFF191920)
internal val CodaMinimalCardBg = Color(0xFF1B1B21)
internal val CodaMinimalHairline = Color.White.copy(alpha = 0.06f)
internal val CodaMinimalTextPrimary = Color(0xFFFFFFFF)
internal val CodaMinimalTextSecondary = Color(0xFFA1A1AA)
internal val CodaMinimalTextMuted = Color(0xFF71717A)

internal val PLAYBACK_SPEED_PRESETS = listOf(0.5f, 0.75f, 1.0f, 1.25f, 1.5f, 2.0f)

internal fun formatPlaybackSpeedLabel(speed: Float): String {
    val snapped = (round(speed * 20f) / 20f).coerceIn(0.5f, 2.0f)
    return if (abs(snapped - snapped.toInt()) < 0.01f) {
        "${snapped.toInt()}.0x"
    } else if (abs((snapped * 10f) - (snapped * 10f).toInt()) < 0.01f) {
        "${"%.1f".format(snapped)}x"
    } else {
        "${"%.2f".format(snapped)}x"
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun PlaybackTuningControls(
    playbackSpeed: Float,
    skipSilenceEnabled: Boolean,
    onPlaybackSpeedChange: (Float) -> Unit,
    onSkipSilenceChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    playbackPitch: Float? = null,
    onPlaybackPitchChange: ((Float) -> Unit)? = null,
) {
    val colors = LocalCodaColors.current
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Speed,
                        contentDescription = null,
                        tint = colors.accent,
                        modifier = Modifier.size(18.dp),
                    )
                    Text(
                        text = "Playback Speed",
                        style = MaterialTheme.typography.titleMedium,
                        color = CodaMinimalTextPrimary,
                    )
                }
                Text(
                    text = formatPlaybackSpeedLabel(playbackSpeed),
                    style = MaterialTheme.typography.labelLarge.copy(
                        fontWeight = FontWeight.Bold,
                        fontFeatureSettings = "tnum",
                    ),
                    color = colors.accent,
                    modifier = Modifier
                        .clip(CircleShape)
                        .clickable { onPlaybackSpeedChange(1.0f) }
                        .padding(horizontal = 6.dp, vertical = 2.dp),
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
                    thumbColor = CodaMinimalTextPrimary,
                    activeTrackColor = colors.accent,
                    inactiveTrackColor = Color.White.copy(alpha = 0.12f),
                ),
            )

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                PLAYBACK_SPEED_PRESETS.forEach { preset ->
                    val selected = abs(playbackSpeed - preset) < 0.03f
                    Box(
                        modifier = Modifier
                            .defaultMinSize(minHeight = 36.dp)
                            .clip(CircleShape)
                            .background(if (selected) colors.accent else CodaMinimalCardBg)
                            .border(
                                0.5.dp,
                                if (selected) colors.accent else CodaMinimalHairline,
                                CircleShape,
                            )
                            .clickable { onPlaybackSpeedChange(preset) }
                            .padding(horizontal = 14.dp, vertical = 8.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = formatPlaybackSpeedLabel(preset),
                            style = MaterialTheme.typography.labelLarge.copy(
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                fontFeatureSettings = "tnum",
                            ),
                            color = if (selected) Color.Black else CodaMinimalTextSecondary,
                        )
                    }
                }
            }
        }

        if (playbackPitch != null && onPlaybackPitchChange != null) {
            HorizontalDivider(color = CodaMinimalHairline)
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.GraphicEq,
                            contentDescription = null,
                            tint = colors.accent,
                            modifier = Modifier.size(18.dp),
                        )
                        Text(
                            text = "Playback Pitch",
                            style = MaterialTheme.typography.titleMedium,
                            color = CodaMinimalTextPrimary,
                        )
                    }
                    Text(
                        text = formatPlaybackSpeedLabel(playbackPitch),
                        style = MaterialTheme.typography.labelLarge.copy(
                            fontWeight = FontWeight.Bold,
                            fontFeatureSettings = "tnum",
                        ),
                        color = colors.accent,
                        modifier = Modifier
                            .clip(CircleShape)
                            .clickable { onPlaybackPitchChange(1.0f) }
                            .padding(horizontal = 6.dp, vertical = 2.dp),
                    )
                }

                Slider(
                    value = playbackPitch.coerceIn(0.5f, 2.0f),
                    onValueChange = { raw ->
                        val snapped = (round(raw * 20f) / 20f).coerceIn(0.5f, 2.0f)
                        onPlaybackPitchChange(snapped)
                    },
                    valueRange = 0.5f..2.0f,
                    colors = SliderDefaults.colors(
                        thumbColor = CodaMinimalTextPrimary,
                        activeTrackColor = colors.accent,
                        inactiveTrackColor = Color.White.copy(alpha = 0.12f),
                    ),
                )
            }
        }

        HorizontalDivider(color = CodaMinimalHairline)

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .defaultMinSize(minHeight = 48.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(end = 12.dp),
            ) {
                Text(
                    text = "Skip Silence",
                    style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium),
                    color = CodaMinimalTextPrimary,
                )
                Text(
                    text = "Trim silent pauses automatically",
                    style = MaterialTheme.typography.bodyMedium,
                    color = CodaMinimalTextSecondary,
                )
            }
            Switch(
                checked = skipSilenceEnabled,
                onCheckedChange = onSkipSilenceChange,
                colors = SwitchDefaults.colors(
                    checkedThumbColor = Color.Black,
                    checkedTrackColor = colors.accent,
                    uncheckedThumbColor = CodaMinimalTextSecondary,
                    uncheckedTrackColor = CodaMinimalCardBg,
                ),
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SleepTimerSheet(
    isOpen: Boolean,
    sleepTimerPreset: Int?,
    sleepTimerRemainingMs: Long?,
    endOfTrack: Boolean,
    onSelectSleepTimer: (Int?) -> Unit,
    onDismiss: () -> Unit,
) {
    if (!isOpen) return
    val colors = LocalCodaColors.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val hasTimer = sleepTimerPreset != null || endOfTrack

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = CodaMinimalSheetBg,
        contentColor = CodaMinimalTextPrimary,
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
        dragHandle = {
            BottomSheetDefaults.DragHandle(color = Color.White.copy(alpha = 0.24f))
        },
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 10.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Bedtime,
                        contentDescription = null,
                        tint = colors.accent,
                        modifier = Modifier.size(20.dp),
                    )
                    Text(
                        text = "Sleep Timer",
                        style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                        color = CodaMinimalTextPrimary,
                    )
                }
                if (hasTimer) {
                    val label = if (endOfTrack || sleepTimerPreset == SleepTimerController.END_OF_TRACK) {
                        "End of track"
                    } else if (sleepTimerRemainingMs != null) {
                        formatCountdownDetailed(sleepTimerRemainingMs)
                    } else {
                        "${sleepTimerPreset}m"
                    }
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelLarge.copy(
                            fontWeight = FontWeight.SemiBold,
                            fontFeatureSettings = "tnum",
                        ),
                        color = colors.accent,
                    )
                }
            }

            val options = listOf(
                15 to "15 minutes",
                30 to "30 minutes",
                45 to "45 minutes",
                60 to "60 minutes",
                SleepTimerController.END_OF_TRACK to "End of track",
            )
            options.forEach { (preset, label) ->
                val selected = sleepTimerPreset == preset ||
                    (preset == SleepTimerController.END_OF_TRACK && endOfTrack)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = 52.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(if (selected) CodaMinimalCardBg else Color.Transparent)
                        .clickable {
                            onSelectSleepTimer(preset)
                            onDismiss()
                        }
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = label,
                        style = MaterialTheme.typography.bodyLarge.copy(
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                        ),
                        color = if (selected) colors.accent else CodaMinimalTextPrimary,
                    )
                    if (selected) {
                        Icon(
                            imageVector = Icons.Rounded.Check,
                            contentDescription = "Active",
                            tint = colors.accent,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }
            }

            if (hasTimer) {
                Spacer(Modifier.height(6.dp))
                HorizontalDivider(color = CodaMinimalHairline)
                Spacer(Modifier.height(6.dp))
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = 48.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .clickable {
                            onSelectSleepTimer(null)
                            onDismiss()
                        }
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    contentAlignment = Alignment.CenterStart,
                ) {
                    Text(
                        text = "Turn off timer",
                        style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.SemiBold),
                        color = CodaPalette.Danger,
                    )
                }
            }
        }
    }
}

internal fun formatDurationMs(ms: Long): String {
    if (ms <= 0L) return "0:00"
    val totalSec = ms / 1000L
    val mins = totalSec / 60L
    val secs = totalSec % 60L
    return "$mins:${secs.toString().padStart(2, '0')}"
}

internal fun formatCountdownBadge(remainingMs: Long?, endOfTrack: Boolean): String {
    if (endOfTrack) return "1tr"
    val ms = remainingMs ?: return ""
    val mins = ceil(ms / 60_000.0).toInt().coerceAtLeast(1)
    return "${mins}m"
}

internal fun formatCountdownDetailed(remainingMs: Long): String {
    val totalSec = (remainingMs / 1000L).coerceAtLeast(0L)
    val mins = totalSec / 60L
    val secs = totalSec % 60L
    return "${mins}m ${secs.toString().padStart(2, '0')}s"
}

@Composable
internal fun TrackArtwork(
    coverArt: String?,
    title: String,
    artist: String,
    modifier: Modifier = Modifier,
    cornerRadius: Dp = 8.dp,
    shape: Shape = RoundedCornerShape(cornerRadius),
    iconSize: Dp = 20.dp,
) {
    if (!coverArt.isNullOrBlank()) {
        AsyncImage(
            model = coverArt,
            contentDescription = title,
            contentScale = ContentScale.Crop,
            modifier = modifier
                .clip(shape)
                .background(CodaMinimalCardBg, shape)
                .border(0.5.dp, CodaMinimalHairline, shape),
        )
    } else {
        TrackArtPlaceholder(
            title = title,
            artist = artist,
            modifier = modifier.clip(shape),
            cornerRadius = cornerRadius,
            iconSize = iconSize,
        )
    }
}

/**
 * Shared minimal synced lyrics & karaoke list with tap-to-seek and manual scroll Resume sync pill.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun SyncedLyricsView(
    lyricsDocument: LyricsDocument?,
    isLoading: Boolean,
    positionMs: Long,
    useSynthesizedWordTimings: Boolean,
    onSeekSeconds: (Double) -> Unit,
    modifier: Modifier = Modifier,
    emptyTitle: String = "No synchronized lyrics",
    emptySubtitle: String = "",
    edgeFadeColor: Color = CodaMinimalBg,
    centerAligned: Boolean = false,
) {
    val colors = LocalCodaColors.current
    val currentTimeSec = positionMs / 1000.0
    val listState = rememberLazyListState()
    val coroutineScope = rememberCoroutineScope()

    var autoScrollPaused by remember(lyricsDocument?.rawText) { mutableStateOf(false) }

    val lines = lyricsDocument?.lines.orEmpty()
    val isSynced = lyricsDocument?.isSynced == true
    val activeLineIndex = remember(lines, currentTimeSec, isSynced) {
        if (isSynced) LrcParser.findActiveLyricIndex(lines, currentTimeSec) else -1
    }

    LaunchedEffect(listState.isScrollInProgress) {
        if (listState.isScrollInProgress && isSynced) {
            autoScrollPaused = true
        }
    }

    LaunchedEffect(autoScrollPaused) {
        if (autoScrollPaused) {
            delay(6000L)
            autoScrollPaused = false
        }
    }

    LaunchedEffect(activeLineIndex, autoScrollPaused, isSynced) {
        if (isSynced && !autoScrollPaused && activeLineIndex >= 0 && activeLineIndex < lines.size) {
            listState.animateScrollToItem(index = activeLineIndex)
        }
    }

    Box(modifier = modifier) {
        when {
            isLoading -> {
                Column(
                    modifier = Modifier.fillMaxSize(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    CircularProgressIndicator(
                        color = colors.songAccent,
                        modifier = Modifier.size(28.dp),
                        strokeWidth = 2.5.dp,
                    )
                    Text(
                        text = "Loading lyrics...",
                        style = MaterialTheme.typography.bodyMedium,
                        color = CodaMinimalTextSecondary,
                        modifier = Modifier.padding(top = 12.dp),
                    )
                }
            }

            lyricsDocument == null || lines.isEmpty() -> {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(28.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.MicNone,
                        contentDescription = null,
                        tint = CodaMinimalTextMuted,
                        modifier = Modifier.size(40.dp),
                    )
                    Text(
                        text = emptyTitle,
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = CodaMinimalTextSecondary,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(top = 12.dp),
                    )
                    if (emptySubtitle.isNotBlank()) {
                        Text(
                            text = emptySubtitle,
                            style = MaterialTheme.typography.bodyMedium,
                            color = CodaMinimalTextMuted,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.padding(top = 6.dp),
                        )
                    }
                }
            }

            else -> {
                val horizontalAlignment = if (centerAligned) Alignment.CenterHorizontally else Alignment.Start
                val textAlignment = if (centerAligned) TextAlign.Center else TextAlign.Start

                LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(horizontal = 24.dp, vertical = 48.dp),
                    verticalArrangement = Arrangement.spacedBy(20.dp),
                    horizontalAlignment = horizontalAlignment,
                ) {
                    itemsIndexed(
                        items = lines,
                        key = { idx, line -> "${idx}_${line.timeSec}" },
                        contentType = { _, line ->
                            if (!line.words.isNullOrEmpty() || useSynthesizedWordTimings) "karaoke_line" else "lyric_line"
                        },
                    ) { idx, line ->
                        val isActive = isSynced && idx == activeLineIndex
                        val distance = if (activeLineIndex >= 0) abs(idx - activeLineIndex) else 2
                        val lineAlpha = when {
                            !isSynced -> 0.90f
                            isActive -> 1.0f
                            distance == 1 -> 0.85f
                            else -> 0.60f
                        }

                        val nextTimeSec = if (idx + 1 < lines.size) {
                            lines[idx + 1].timeSec
                        } else {
                            line.timeSec + 4.0
                        }

                        val karaokeWords = remember(line, nextTimeSec, isSynced, useSynthesizedWordTimings) {
                            when {
                                !isSynced -> null
                                !line.words.isNullOrEmpty() -> line.words
                                useSynthesizedWordTimings -> LrcParser.synthesizeWordTimings(line, nextTimeSec)
                                else -> null
                            }
                        }

                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .graphicsLayer { alpha = lineAlpha }
                                .clip(RoundedCornerShape(10.dp))
                                .clickable(enabled = isSynced) {
                                    onSeekSeconds(line.timeSec)
                                    autoScrollPaused = false
                                }
                                .padding(vertical = 4.dp),
                            contentAlignment = if (centerAligned) Alignment.Center else Alignment.CenterStart,
                        ) {
                            if (isActive && !karaokeWords.isNullOrEmpty()) {
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(
                                        6.dp,
                                        if (centerAligned) Alignment.CenterHorizontally else Alignment.Start,
                                    ),
                                    verticalArrangement = Arrangement.spacedBy(4.dp),
                                ) {
                                    karaokeWords.forEach { word ->
                                        val isWordActive = currentTimeSec >= word.timeSec &&
                                            (word.endTimeSec == null || currentTimeSec < word.endTimeSec!!)
                                        val isWordSung = word.endTimeSec != null && currentTimeSec >= word.endTimeSec!!

                                        val wordColor = when {
                                            isWordActive -> CodaMinimalTextPrimary
                                            isWordSung -> CodaMinimalTextPrimary.copy(alpha = 0.88f)
                                            else -> CodaMinimalTextPrimary.copy(alpha = 0.45f)
                                        }
                                        Text(
                                            text = word.text,
                                            color = wordColor,
                                            fontSize = 24.sp,
                                            fontWeight = FontWeight.Bold,
                                            lineHeight = 32.sp,
                                            letterSpacing = (-0.3).sp,
                                            modifier = Modifier.clickable {
                                                onSeekSeconds(word.timeSec)
                                                autoScrollPaused = false
                                            },
                                        )
                                    }
                                }
                            } else {
                                Text(
                                    text = line.text,
                                    color = if (isActive) CodaMinimalTextPrimary else CodaMinimalTextMuted,
                                    fontSize = if (isActive) 24.sp else 20.sp,
                                    fontWeight = if (isActive) FontWeight.Bold else FontWeight.Medium,
                                    lineHeight = if (isActive) 32.sp else 28.sp,
                                    letterSpacing = if (isActive) (-0.3).sp else (-0.1).sp,
                                    textAlign = textAlignment,
                                )
                            }
                        }
                    }
                }

                if (edgeFadeColor != Color.Transparent) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(28.dp)
                            .align(Alignment.TopCenter)
                            .background(
                                Brush.verticalGradient(
                                    listOf(edgeFadeColor.copy(alpha = 0.85f), Color.Transparent),
                                ),
                            ),
                    )
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(28.dp)
                            .align(Alignment.BottomCenter)
                            .background(
                                Brush.verticalGradient(
                                    listOf(Color.Transparent, edgeFadeColor.copy(alpha = 0.85f)),
                                ),
                            ),
                    )
                }
            }
        }

        AnimatedVisibility(
            visible = autoScrollPaused && isSynced,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 16.dp),
        ) {
            Row(
                modifier = Modifier
                    .defaultMinSize(minHeight = 40.dp)
                    .clip(CircleShape)
                    .background(CodaMinimalElevatedBg)
                    .border(0.5.dp, Color.White.copy(alpha = 0.12f), CircleShape)
                    .clickable {
                        autoScrollPaused = false
                        if (activeLineIndex >= 0 && activeLineIndex < lines.size) {
                            coroutineScope.launch {
                                listState.animateScrollToItem(activeLineIndex)
                            }
                        }
                    }
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Replay,
                    contentDescription = "Resume sync",
                    tint = colors.accent,
                    modifier = Modifier.size(16.dp),
                )
                Text(
                    text = "Resume sync",
                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                    color = CodaMinimalTextPrimary,
                )
            }
        }
    }
}
