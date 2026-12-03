package com.coda.player.ui.player

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.MicNone
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.coda.player.core.model.LyricsDocument
import com.coda.player.core.model.Track
import com.coda.player.core.ui.theme.LocalCodaColors
import com.coda.player.viewmodel.PlayerViewModel

@Composable
fun LyricsScreen(
    viewModel: PlayerViewModel = hiltViewModel(),
    modifier: Modifier = Modifier,
) {
    val playbackState by viewModel.playbackState.collectAsStateWithLifecycle()
    val lyricsDocument by viewModel.lyricsDocument.collectAsStateWithLifecycle()
    val lyricsLoading by viewModel.lyricsLoading.collectAsStateWithLifecycle()
    val useSynthesizedWordTimings by viewModel.useSynthesizedWordTimings.collectAsStateWithLifecycle()
    val context = LocalContext.current

    LyricsScreenContent(
        currentTrack = playbackState.currentTrack,
        positionMs = playbackState.positionMs,
        lyricsDocument = lyricsDocument,
        lyricsLoading = lyricsLoading,
        useSynthesizedWordTimings = useSynthesizedWordTimings,
        onToggleSynthesizedWordTimings = { viewModel.toggleSynthesizedWordTimings() },
        onSeekSeconds = { viewModel.seekToSeconds(it) },
        onSaveLrc = { track, raw -> viewModel.saveLrc(track, raw) },
        onShareLyrics = { track, doc -> CodaShareHelper.shareLyrics(context, track, doc) },
        modifier = modifier,
    )
}

@Composable
fun LyricsScreenContent(
    currentTrack: Track?,
    positionMs: Long,
    lyricsDocument: LyricsDocument?,
    lyricsLoading: Boolean,
    useSynthesizedWordTimings: Boolean,
    onToggleSynthesizedWordTimings: () -> Unit,
    onSeekSeconds: (Double) -> Unit,
    onSaveLrc: (Track, String) -> Unit,
    onShareLyrics: (Track, LyricsDocument?) -> Unit = { _, _ -> },
    modifier: Modifier = Modifier,
) {
    val colors = LocalCodaColors.current
    var isEditing by remember(currentTrack?.id) { mutableStateOf(false) }
    var editText by remember(currentTrack?.id) { mutableStateOf("") }

    if (currentTrack == null) {
        Column(
            modifier = modifier
                .fillMaxSize()
                .background(CodaMinimalBg)
                .padding(32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Icon(
                imageVector = Icons.Rounded.MicNone,
                contentDescription = null,
                tint = CodaMinimalTextMuted,
                modifier = Modifier.size(44.dp),
            )
            Spacer(Modifier.height(12.dp))
            Text(
                text = "No Song Playing",
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                color = CodaMinimalTextSecondary,
            )
            Text(
                text = "Play a track to read synchronized lyrics",
                style = MaterialTheme.typography.bodyMedium,
                color = CodaMinimalTextMuted,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(top = 4.dp),
            )
        }
        return
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(CodaMinimalBg),
    ) {
        // Minimal Clean Top Header
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, end = 12.dp, top = 12.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            TrackArtwork(
                coverArt = currentTrack.coverArt,
                title = currentTrack.title,
                artist = currentTrack.artist,
                cornerRadius = 8.dp,
                iconSize = 18.dp,
                modifier = Modifier.size(40.dp),
            )

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = currentTrack.title,
                    style = MaterialTheme.typography.titleMedium.copy(
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold,
                    ),
                    color = CodaMinimalTextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = currentTrack.artist,
                    style = MaterialTheme.typography.bodyMedium.copy(fontSize = 13.sp),
                    color = CodaMinimalTextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            if (isEditing) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    IconButton(
                        onClick = { isEditing = false },
                        modifier = Modifier.size(44.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = "Cancel editing",
                            tint = CodaMinimalTextSecondary,
                            modifier = Modifier.size(20.dp),
                        )
                    }

                    Row(
                        modifier = Modifier
                            .defaultMinSize(minHeight = 36.dp)
                            .clip(CircleShape)
                            .background(colors.accent)
                            .clickable {
                                onSaveLrc(currentTrack, editText)
                                isEditing = false
                            }
                            .padding(horizontal = 14.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Check,
                            contentDescription = "Save LRC",
                            tint = Color.Black,
                            modifier = Modifier.size(16.dp),
                        )
                        Text(
                            text = "Save",
                            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                            color = Color.Black,
                        )
                    }
                }
            } else {
                val hasShareableLyrics = remember(currentTrack, lyricsDocument) {
                    CodaShareHelper.formatLyricsShareText(currentTrack, lyricsDocument) != null
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    if (lyricsDocument?.isSynced == true) {
                        IconButton(
                            onClick = onToggleSynthesizedWordTimings,
                            modifier = Modifier.size(44.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.AutoAwesome,
                                contentDescription = "Auto-timing karaoke highlight",
                                tint = if (useSynthesizedWordTimings) colors.accent else CodaMinimalTextMuted,
                                modifier = Modifier.size(20.dp),
                            )
                        }
                    }

                    if (hasShareableLyrics) {
                        IconButton(
                            onClick = { onShareLyrics(currentTrack, lyricsDocument) },
                            modifier = Modifier.size(44.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Share,
                                contentDescription = "Share Lyrics",
                                tint = CodaMinimalTextSecondary,
                                modifier = Modifier.size(20.dp),
                            )
                        }
                    }

                    Row(
                        modifier = Modifier
                            .defaultMinSize(minHeight = 36.dp)
                            .clip(CircleShape)
                            .background(CodaMinimalCardBg)
                            .border(0.5.dp, CodaMinimalHairline, CircleShape)
                            .clickable {
                                editText = lyricsDocument?.rawText.orEmpty()
                                isEditing = true
                            }
                            .padding(horizontal = 12.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Edit,
                            contentDescription = "Edit LRC",
                            tint = CodaMinimalTextPrimary,
                            modifier = Modifier.size(14.dp),
                        )
                        Text(
                            text = "Edit",
                            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                            color = CodaMinimalTextPrimary,
                        )
                    }
                }
            }
        }

        HorizontalDivider(color = CodaMinimalHairline)

        // Full-bleed Reading Body OR LRC Editor
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
        ) {
            if (isEditing) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text(
                        text = "Paste or edit LRC or Enhanced LRC timestamps (e.g. [00:15.30] <00:15.30>Word):",
                        style = MaterialTheme.typography.bodyMedium,
                        color = CodaMinimalTextSecondary,
                    )

                    OutlinedTextField(
                        value = editText,
                        onValueChange = { editText = it },
                        placeholder = {
                            Text(
                                text = "[00:10.00] First lyric line\n[00:14.50] <00:14.50>Word <00:15.00>by <00:15.40>word...",
                                style = TextStyle(
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 13.sp,
                                ),
                                color = CodaMinimalTextMuted,
                            )
                        },
                        textStyle = TextStyle(
                            fontFamily = FontFamily.Monospace,
                            fontSize = 13.sp,
                            lineHeight = 20.sp,
                            color = CodaMinimalTextPrimary,
                        ),
                        shape = RoundedCornerShape(14.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedContainerColor = CodaMinimalSheetBg,
                            unfocusedContainerColor = CodaMinimalSheetBg,
                            focusedBorderColor = colors.accent.copy(alpha = 0.6f),
                            unfocusedBorderColor = CodaMinimalHairline,
                            cursorColor = colors.accent,
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth(),
                    )
                }
            } else {
                SyncedLyricsView(
                    lyricsDocument = lyricsDocument,
                    isLoading = lyricsLoading,
                    positionMs = positionMs,
                    useSynthesizedWordTimings = useSynthesizedWordTimings,
                    onSeekSeconds = onSeekSeconds,
                    emptyTitle = "No lyrics available",
                    emptySubtitle = "Tap Edit above to add synced or plain lyrics for this track.",
                    edgeFadeColor = CodaMinimalBg,
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }
    }
}
