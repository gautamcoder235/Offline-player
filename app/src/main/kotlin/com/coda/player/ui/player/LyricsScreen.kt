package com.coda.player.ui.player

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.MicNone
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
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
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.coda.player.core.model.LyricsDocument
import com.coda.player.core.model.Track
import com.coda.player.core.online.LrcParser
import com.coda.player.core.online.LyricsRepository
import com.coda.player.core.ui.palette.ArtworkPaletteExtractor
import com.coda.player.core.ui.palette.ExtractedArtworkPalette
import com.coda.player.core.ui.theme.CodaPalette
import com.coda.player.core.ui.theme.FluidArtworkGlassBackdrop
import com.coda.player.core.ui.theme.LocalCodaColors
import com.coda.player.core.ui.theme.codaGlassCardColor
import com.coda.player.core.ui.theme.codaLiquidGlassSurface
import com.coda.player.core.ui.theme.codaSheetContainerColor
import com.coda.player.viewmodel.PlayerViewModel
import kotlin.math.roundToLong

@Composable
fun LyricsScreen(
    viewModel: PlayerViewModel = hiltViewModel(),
    modifier: Modifier = Modifier,
) {
    val playbackState by viewModel.playbackState.collectAsStateWithLifecycle()
    val lyricsDocument by viewModel.lyricsDocument.collectAsStateWithLifecycle()
    val lyricsLoading by viewModel.lyricsLoading.collectAsStateWithLifecycle()
    val useSynthesizedWordTimings by viewModel.useSynthesizedWordTimings.collectAsStateWithLifecycle()
    val lrcSearchResults by viewModel.lrcSearchResults.collectAsStateWithLifecycle()
    val lrcSearching by viewModel.lrcSearching.collectAsStateWithLifecycle()
    val lrcSearchError by viewModel.lrcSearchError.collectAsStateWithLifecycle()
    val artworkPalette by viewModel.artworkPalette.collectAsStateWithLifecycle()
    val context = LocalContext.current

    LyricsScreenContent(
        currentTrack = playbackState.currentTrack,
        positionMs = playbackState.positionMs,
        lyricsDocument = lyricsDocument,
        lyricsLoading = lyricsLoading,
        useSynthesizedWordTimings = useSynthesizedWordTimings,
        lrcSearchResults = lrcSearchResults,
        lrcSearching = lrcSearching,
        lrcSearchError = lrcSearchError,
        artworkPalette = artworkPalette,
        onToggleSynthesizedWordTimings = { viewModel.toggleSynthesizedWordTimings() },
        onSeekSeconds = { viewModel.seekToSeconds(it) },
        onSaveLrc = { track, raw -> viewModel.saveLrc(track, raw) },
        onAdjustOffset = { track, deltaMs -> viewModel.adjustLyricsOffset(track, deltaMs) },
        onResetOffset = { track -> viewModel.resetLyricsOffset(track) },
        onSearchLrcLib = { query, artist -> viewModel.searchLyricsCandidates(query, artist) },
        onApplyCandidate = { track, candidate -> viewModel.applyLyricsCandidate(track, candidate) },
        onClearLrcSearch = { viewModel.clearLyricsSearch() },
        onShareLyrics = { track, doc -> CodaShareHelper.shareLyrics(context, track, doc) },
        modifier = modifier,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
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
    lrcSearchResults: List<LyricsRepository.LrcLibCandidate> = emptyList(),
    lrcSearching: Boolean = false,
    lrcSearchError: String? = null,
    onAdjustOffset: (Track, Int) -> Unit = { _, _ -> },
    onResetOffset: (Track) -> Unit = {},
    onSearchLrcLib: (String, String?) -> Unit = { _, _ -> },
    onApplyCandidate: (Track, LyricsRepository.LrcLibCandidate) -> Unit = { _, _ -> },
    onClearLrcSearch: () -> Unit = {},
    artworkPalette: ExtractedArtworkPalette = ArtworkPaletteExtractor.DEFAULT_PALETTE,
    modifier: Modifier = Modifier,
) {
    val colors = LocalCodaColors.current
    var isEditing by remember(currentTrack?.id) { mutableStateOf(false) }
    var editText by remember(currentTrack?.id) { mutableStateOf("") }
    var showSyncBar by remember(currentTrack?.id) { mutableStateOf(false) }
    var showSearchSheet by remember(currentTrack?.id) { mutableStateOf(false) }

    if (currentTrack == null) {
        Column(
            modifier = modifier
                .fillMaxSize()
                .background(colors.bgOled)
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

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(colors.bgOled),
    ) {
        FluidArtworkGlassBackdrop(
            paletteColors = artworkPalette.colors,
            accentColor = artworkPalette.accent,
            luminance = artworkPalette.luminance,
            appearance = colors.appearance,
            reduceEffects = colors.reduceEffects,
            blurRadius = 56.dp,
            extraLyricsDim = true,
            modifier = Modifier.matchParentSize(),
        )
        Column(
            modifier = Modifier.fillMaxSize(),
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
                            modifier = Modifier.size(40.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.AutoAwesome,
                                contentDescription = "Auto-timing karaoke highlight",
                                tint = if (useSynthesizedWordTimings) colors.accent else CodaMinimalTextMuted,
                                modifier = Modifier.size(19.dp),
                            )
                        }

                        IconButton(
                            onClick = { showSyncBar = !showSyncBar },
                            modifier = Modifier.size(40.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Tune,
                                contentDescription = "Adjust lyric sync offset",
                                tint = if (showSyncBar) colors.accent else CodaMinimalTextSecondary,
                                modifier = Modifier.size(19.dp),
                            )
                        }
                    }

                    IconButton(
                        onClick = {
                            onSearchLrcLib(currentTrack.title, currentTrack.artist)
                            showSearchSheet = true
                        },
                        modifier = Modifier.size(40.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Search,
                            contentDescription = "Search LRCLIB",
                            tint = CodaMinimalTextSecondary,
                            modifier = Modifier.size(19.dp),
                        )
                    }

                    if (hasShareableLyrics) {
                        IconButton(
                            onClick = { onShareLyrics(currentTrack, lyricsDocument) },
                            modifier = Modifier.size(40.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Share,
                                contentDescription = "Share Lyrics",
                                tint = CodaMinimalTextSecondary,
                                modifier = Modifier.size(19.dp),
                            )
                        }
                    }

                    Row(
                        modifier = Modifier
                            .defaultMinSize(minHeight = 36.dp)
                            .codaLiquidGlassSurface(
                                shape = CircleShape,
                                elevated = true,
                                enableRefraction = false,
                            )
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

        if (!isEditing && showSyncBar && lyricsDocument?.isSynced == true) {
            val offsetMs = remember(lyricsDocument.rawText) {
                LrcParser.extractOffsetMs(lyricsDocument.rawText)
            }
            val offsetLabel = when {
                offsetMs > 0 -> "+${"%.1f".format(offsetMs / 1000f)}s"
                offsetMs < 0 -> "${"%.1f".format(offsetMs / 1000f)}s"
                else -> "0.0s"
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(codaGlassCardColor(colors))
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = "Sync Offset: $offsetLabel",
                    style = MaterialTheme.typography.labelLarge.copy(fontFeatureSettings = "tnum"),
                    color = colors.accent,
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    LrcOffsetChip(label = "-0.5s") { onAdjustOffset(currentTrack, -500) }
                    LrcOffsetChip(label = "+0.5s") { onAdjustOffset(currentTrack, 500) }
                    if (offsetMs != 0) {
                        LrcOffsetChip(label = "Reset") { onResetOffset(currentTrack) }
                    }
                }
            }
            HorizontalDivider(color = CodaMinimalHairline)
        }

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
                    emptySubtitle = "Tap Search to fetch from LRCLIB or Edit to add synced lyrics.",
                    edgeFadeColor = if (colors.isAuraGlass) Color.Transparent else CodaMinimalBg,
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }
        }
    }

    if (showSearchSheet) {
        LrcLibSearchSheet(
            initialQuery = "${currentTrack.title} ${currentTrack.artist}".trim(),
            results = lrcSearchResults,
            isSearching = lrcSearching,
            errorMessage = lrcSearchError,
            onSearch = { q -> onSearchLrcLib(q, null) },
            onSelectCandidate = { cand ->
                onApplyCandidate(currentTrack, cand)
                showSearchSheet = false
                onClearLrcSearch()
            },
            onDismiss = {
                showSearchSheet = false
                onClearLrcSearch()
            },
        )
    }
}

@Composable
private fun LrcOffsetChip(
    label: String,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .defaultMinSize(minHeight = 32.dp)
            .codaLiquidGlassSurface(
                shape = CircleShape,
                elevated = true,
                enableRefraction = false,
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 6.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge.copy(
                fontWeight = FontWeight.SemiBold,
                fontFeatureSettings = "tnum",
            ),
            color = CodaMinimalTextPrimary,
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun LrcLibSearchSheet(
    initialQuery: String,
    results: List<LyricsRepository.LrcLibCandidate>,
    isSearching: Boolean,
    errorMessage: String?,
    onSearch: (String) -> Unit,
    onSelectCandidate: (LyricsRepository.LrcLibCandidate) -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = LocalCodaColors.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var query by remember(initialQuery) { mutableStateOf(initialQuery) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = codaSheetContainerColor(colors),
        contentColor = CodaMinimalTextPrimary,
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
        dragHandle = {
            BottomSheetDefaults.DragHandle(color = Color.White.copy(alpha = 0.24f))
        },
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.75f)
                .navigationBarsPadding()
                .padding(horizontal = 20.dp)
                .padding(bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = "Search LRCLIB Lyrics",
                style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                color = CodaMinimalTextPrimary,
            )

            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                singleLine = true,
                placeholder = {
                    Text("Song title & artist...", color = CodaMinimalTextMuted)
                },
                trailingIcon = {
                    IconButton(onClick = { onSearch(query) }) {
                        Icon(
                            imageVector = Icons.Rounded.Search,
                            contentDescription = "Search",
                            tint = colors.accent,
                        )
                    }
                },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { onSearch(query) }),
                shape = RoundedCornerShape(12.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedContainerColor = CodaMinimalBg,
                    unfocusedContainerColor = CodaMinimalBg,
                    focusedBorderColor = colors.accent,
                    unfocusedBorderColor = CodaMinimalHairline,
                    focusedTextColor = CodaMinimalTextPrimary,
                    unfocusedTextColor = CodaMinimalTextPrimary,
                ),
                modifier = Modifier.fillMaxWidth(),
            )

            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
            ) {
                when {
                    isSearching -> {
                        CircularProgressIndicator(
                            color = colors.accent,
                            modifier = Modifier.align(Alignment.Center),
                        )
                    }
                    !errorMessage.isNullOrBlank() -> {
                        Text(
                            text = errorMessage,
                            style = MaterialTheme.typography.bodyMedium,
                            color = CodaPalette.Danger,
                            modifier = Modifier.align(Alignment.Center),
                        )
                    }
                    results.isEmpty() -> {
                        Text(
                            text = "No matching lyrics found. Try refining the title or artist.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = CodaMinimalTextMuted,
                            textAlign = TextAlign.Center,
                            modifier = Modifier
                                .align(Alignment.Center)
                                .padding(horizontal = 20.dp),
                        )
                    }
                    else -> {
                        LazyColumn(
                            contentPadding = PaddingValues(vertical = 4.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            items(results, key = { it.id }) { cand ->
                                val durLabel = cand.durationSec?.let { formatDurationMs((it * 1000.0).roundToLong()) }
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(codaGlassCardColor(colors, elevated = true))
                                        .border(0.5.dp, colors.borderSubtle, RoundedCornerShape(12.dp))
                                        .clickable { onSelectCandidate(cand) }
                                        .padding(12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    Column(
                                        modifier = Modifier.weight(1f),
                                        verticalArrangement = Arrangement.spacedBy(2.dp),
                                    ) {
                                        Text(
                                            text = cand.trackName,
                                            style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.SemiBold),
                                            color = CodaMinimalTextPrimary,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        Text(
                                            text = buildString {
                                                append(cand.artistName)
                                                if (!cand.albumName.isNullOrBlank()) append(" • ${cand.albumName}")
                                                if (durLabel != null) append(" • $durLabel")
                                            },
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = CodaMinimalTextSecondary,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                    Box(
                                        modifier = Modifier
                                            .clip(CircleShape)
                                            .background(if (cand.isSynced) colors.accentMuted else CodaMinimalBg)
                                            .border(
                                                0.5.dp,
                                                if (cand.isSynced) colors.accentBorder else CodaMinimalHairline,
                                                CircleShape,
                                            )
                                            .padding(horizontal = 10.dp, vertical = 4.dp),
                                    ) {
                                        Text(
                                            text = if (cand.isSynced) "Synced" else "Plain",
                                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                            color = if (cand.isSynced) colors.accent else CodaMinimalTextSecondary,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
