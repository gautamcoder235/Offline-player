package com.coda.player.ui.library

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.automirrored.rounded.PlaylistPlay
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CheckBox
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteForever
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.PhotoCamera
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.RemoveCircleOutline
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import com.coda.player.core.model.Playlist
import com.coda.player.core.model.TagUpdate
import com.coda.player.core.model.Track
import com.coda.player.core.ui.theme.CodaPalette
import com.coda.player.core.ui.theme.LocalCodaColors
import com.coda.player.core.ui.theme.codaGlassCardColor
import com.coda.player.core.ui.theme.codaSheetContainerColor
import com.coda.player.ui.player.CodaShareHelper
import com.coda.player.viewmodel.LibraryViewModel
import com.coda.player.viewmodel.TagEditUiState
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EditTrackTagsDialog(
    track: Track,
    tagEditState: TagEditUiState,
    onDismiss: () -> Unit,
    onSave: (trackId: String, update: TagUpdate, coverBytes: ByteArray?) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val colors = LocalCodaColors.current
    val sheetState = rememberModalBottomSheetState(
        skipPartiallyExpanded = true,
        confirmValueChange = { !tagEditState.isSaving },
    )

    var title by rememberSaveable(track.id) { mutableStateOf(track.title) }
    var artist by rememberSaveable(track.id) { mutableStateOf(track.artist) }
    var album by rememberSaveable(track.id) { mutableStateOf(track.album) }
    var yearText by rememberSaveable(track.id) { mutableStateOf(track.year?.toString() ?: "") }
    var pendingCoverBytes by remember(track.id) { mutableStateOf<ByteArray?>(null) }
    var removeCover by rememberSaveable(track.id) { mutableStateOf(false) }
    var localError by remember(track.id) { mutableStateOf<String?>(null) }

    LaunchedEffect(tagEditState.savedTrackId) {
        if (tagEditState.savedTrackId == track.id && !tagEditState.isSaving) {
            onDismiss()
        }
    }

    val imagePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia(),
    ) { uri: Uri? ->
        if (uri != null) {
            scope.launch {
                val compressed = compressUriImageToJpegBytes(context, uri, maxDimensionPx = 600)
                if (compressed != null) {
                    pendingCoverBytes = compressed
                    removeCover = false
                }
            }
        }
    }

    ModalBottomSheet(
        onDismissRequest = { if (!tagEditState.isSaving) onDismiss() },
        sheetState = sheetState,
        containerColor = codaSheetContainerColor(colors),
        contentColor = CodaPalette.TextPrimary,
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
        dragHandle = {
            BottomSheetDefaults.DragHandle(color = Color.White.copy(alpha = 0.24f))
        },
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = "Edit Track Tags",
                    style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                    color = CodaPalette.TextPrimary,
                )
                IconButton(
                    onClick = onDismiss,
                    enabled = !tagEditState.isSaving,
                    modifier = Modifier.size(48.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = "Close",
                        tint = CodaPalette.TextSecondary,
                    )
                }
            }

            val displayedError = localError ?: tagEditState.errorMessage
            if (!displayedError.isNullOrBlank()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(CodaPalette.Danger.copy(alpha = 0.14f))
                        .border(0.5.dp, CodaPalette.Danger.copy(alpha = 0.35f), RoundedCornerShape(12.dp))
                        .padding(12.dp),
                ) {
                    Text(
                        text = displayedError,
                        style = MaterialTheme.typography.bodyMedium,
                        color = CodaPalette.Danger,
                    )
                }
            }

            // Artwork picker row
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(88.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .clickable(enabled = !tagEditState.isSaving) {
                            imagePicker.launch(
                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
                            )
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    when {
                        pendingCoverBytes != null -> {
                            AsyncImage(
                                model = pendingCoverBytes,
                                contentDescription = "Selected artwork",
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize(),
                            )
                        }
                        removeCover -> {
                            CodaCoverArt(
                                coverArt = null,
                                title = title,
                                artist = artist,
                                modifier = Modifier.fillMaxSize(),
                                cornerRadius = 12.dp,
                                iconSize = 30.dp,
                            )
                        }
                        else -> {
                            CodaCoverArt(
                                coverArt = track.coverArt,
                                title = title,
                                artist = artist,
                                modifier = Modifier.fillMaxSize(),
                                cornerRadius = 12.dp,
                                iconSize = 30.dp,
                            )
                        }
                    }

                    Box(
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .padding(5.dp)
                            .size(26.dp)
                            .clip(CircleShape)
                            .background(Color.Black.copy(alpha = 0.78f))
                            .border(0.5.dp, CodaPalette.BorderElevated, CircleShape),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.PhotoCamera,
                            contentDescription = "Choose image",
                            tint = colors.accent,
                            modifier = Modifier.size(14.dp),
                        )
                    }
                }

                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    OutlinedButton(
                        onClick = {
                            imagePicker.launch(
                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
                            )
                        },
                        enabled = !tagEditState.isSaving,
                        shape = CircleShape,
                        modifier = Modifier.defaultMinSize(minHeight = 42.dp),
                    ) {
                        Text("Choose Image", color = CodaPalette.TextPrimary)
                    }
                    if (pendingCoverBytes != null || (!removeCover && !track.coverArt.isNullOrBlank())) {
                        TextButton(
                            onClick = {
                                pendingCoverBytes = null
                                removeCover = true
                            },
                            enabled = !tagEditState.isSaving,
                            modifier = Modifier.defaultMinSize(minHeight = 40.dp),
                        ) {
                            Text("Remove Artwork", color = CodaPalette.Danger)
                        }
                    }
                }
            }

            OutlinedTextField(
                value = title,
                onValueChange = {
                    title = it
                    localError = null
                },
                label = { Text("Track Title *") },
                singleLine = true,
                enabled = !tagEditState.isSaving,
                shape = RoundedCornerShape(12.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = colors.accent,
                    unfocusedBorderColor = CodaPalette.BorderSubtle,
                    focusedContainerColor = CodaPalette.BgSurfaceElevated,
                    unfocusedContainerColor = CodaPalette.BgSurfaceElevated,
                    focusedTextColor = CodaPalette.TextPrimary,
                    unfocusedTextColor = CodaPalette.TextPrimary,
                ),
                modifier = Modifier.fillMaxWidth(),
            )

            OutlinedTextField(
                value = artist,
                onValueChange = { artist = it },
                label = { Text("Artist") },
                singleLine = true,
                enabled = !tagEditState.isSaving,
                shape = RoundedCornerShape(12.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = colors.accent,
                    unfocusedBorderColor = CodaPalette.BorderSubtle,
                    focusedContainerColor = CodaPalette.BgSurfaceElevated,
                    unfocusedContainerColor = CodaPalette.BgSurfaceElevated,
                    focusedTextColor = CodaPalette.TextPrimary,
                    unfocusedTextColor = CodaPalette.TextPrimary,
                ),
                modifier = Modifier.fillMaxWidth(),
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                OutlinedTextField(
                    value = album,
                    onValueChange = { album = it },
                    label = { Text("Album") },
                    singleLine = true,
                    enabled = !tagEditState.isSaving,
                    shape = RoundedCornerShape(12.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = colors.accent,
                        unfocusedBorderColor = CodaPalette.BorderSubtle,
                        focusedContainerColor = CodaPalette.BgSurfaceElevated,
                        unfocusedContainerColor = CodaPalette.BgSurfaceElevated,
                        focusedTextColor = CodaPalette.TextPrimary,
                        unfocusedTextColor = CodaPalette.TextPrimary,
                    ),
                    modifier = Modifier.weight(2f),
                )
                OutlinedTextField(
                    value = yearText,
                    onValueChange = { raw ->
                        if (raw.length <= 4 && raw.all { it.isDigit() }) {
                            yearText = raw
                        }
                    },
                    label = { Text("Year") },
                    singleLine = true,
                    enabled = !tagEditState.isSaving,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    shape = RoundedCornerShape(12.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = colors.accent,
                        unfocusedBorderColor = CodaPalette.BorderSubtle,
                        focusedContainerColor = CodaPalette.BgSurfaceElevated,
                        unfocusedContainerColor = CodaPalette.BgSurfaceElevated,
                        focusedTextColor = CodaPalette.TextPrimary,
                        unfocusedTextColor = CodaPalette.TextPrimary,
                    ),
                    modifier = Modifier.weight(1f),
                )
            }

            Text(
                text = track.filePath,
                style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                color = CodaPalette.TextMuted,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TextButton(
                    onClick = onDismiss,
                    enabled = !tagEditState.isSaving,
                    modifier = Modifier.defaultMinSize(minHeight = 46.dp),
                ) {
                    Text("Cancel", color = CodaPalette.TextSecondary)
                }
                Spacer(modifier = Modifier.width(8.dp))
                Button(
                    onClick = {
                        val cleanTitle = title.trim()
                        if (cleanTitle.isEmpty()) {
                            localError = "Track title cannot be empty."
                            return@Button
                        }
                        val parsedYear = yearText.trim().toIntOrNull()
                        onSave(
                            track.id,
                            TagUpdate(
                                title = cleanTitle,
                                artist = artist.trim().ifEmpty { "Unknown Artist" },
                                album = album.trim().ifEmpty { "Unknown Album" },
                                albumArtist = track.albumArtist,
                                year = parsedYear,
                                genre = track.genre,
                                trackNumber = track.trackNumber,
                                discNumber = track.discNumber,
                                removeCoverArt = removeCover,
                            ),
                            pendingCoverBytes,
                        )
                    },
                    enabled = !tagEditState.isSaving,
                    shape = CircleShape,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = colors.accent,
                        contentColor = Color.Black,
                    ),
                    modifier = Modifier.defaultMinSize(minHeight = 46.dp),
                ) {
                    if (tagEditState.isSaving) {
                        CircularProgressIndicator(
                            color = Color.Black,
                            strokeWidth = 2.dp,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Saving...", fontWeight = FontWeight.Bold)
                    } else {
                        Text("Save Tags", fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DeleteTrackDialog(
    tracksToDelete: List<Track>,
    onDismiss: () -> Unit,
    onConfirm: (trackIds: List<String>, deleteFromDisk: Boolean) -> Unit,
) {
    val colors = LocalCodaColors.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var deleteFromDisk by rememberSaveable { mutableStateOf(true) }
    val primary = tracksToDelete.firstOrNull() ?: return
    val isBatch = tracksToDelete.size > 1

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = codaSheetContainerColor(colors),
        contentColor = CodaPalette.TextPrimary,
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
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(CodaPalette.Danger.copy(alpha = 0.14f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.WarningAmber,
                        contentDescription = null,
                        tint = CodaPalette.Danger,
                    )
                }
                Column {
                    Text(
                        text = if (isBatch) "Delete ${tracksToDelete.size} Tracks?" else "Delete Track?",
                        style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                        color = CodaPalette.TextPrimary,
                    )
                    Text(
                        text = "Choose how to remove ${if (isBatch) "these songs" else "this song"}",
                        style = MaterialTheme.typography.bodyMedium,
                        color = CodaPalette.TextSecondary,
                    )
                }
            }

            // Track preview
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(codaGlassCardColor(colors, elevated = true))
                    .border(0.5.dp, colors.borderSubtle, RoundedCornerShape(12.dp))
                    .padding(10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                CodaCoverArt(
                    coverArt = primary.coverArt,
                    title = primary.title,
                    artist = primary.artist,
                    modifier = Modifier.size(48.dp),
                    cornerRadius = 8.dp,
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = if (isBatch) {
                            "${primary.title} + ${tracksToDelete.size - 1} more"
                        } else {
                            primary.title
                        },
                        style = MaterialTheme.typography.titleMedium,
                        color = CodaPalette.TextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = if (isBatch) {
                            "${tracksToDelete.size} selected audio files"
                        } else {
                            primary.artist
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = CodaPalette.TextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            DeleteOptionCard(
                selected = deleteFromDisk,
                accentColor = CodaPalette.Danger,
                icon = Icons.Rounded.DeleteForever,
                title = "Delete permanently from device",
                subtitle = "Deletes audio file(s) from storage and removes them from all playlists.",
                onClick = { deleteFromDisk = true },
            )

            DeleteOptionCard(
                selected = !deleteFromDisk,
                accentColor = colors.accent,
                icon = Icons.Rounded.LibraryMusic,
                title = "Remove from library & playlists only",
                subtitle = "Keeps the original audio file(s) safe on your device.",
                onClick = { deleteFromDisk = false },
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TextButton(
                    onClick = onDismiss,
                    modifier = Modifier.defaultMinSize(minHeight = 46.dp),
                ) {
                    Text("Cancel", color = CodaPalette.TextSecondary)
                }
                Spacer(modifier = Modifier.width(8.dp))
                Button(
                    onClick = {
                        onConfirm(tracksToDelete.map { it.id }, deleteFromDisk)
                        onDismiss()
                    },
                    shape = CircleShape,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (deleteFromDisk) CodaPalette.Danger else colors.accent,
                        contentColor = Color.Black,
                    ),
                    modifier = Modifier.defaultMinSize(minHeight = 46.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.DeleteOutline,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = if (deleteFromDisk) "Delete Permanently" else "Remove from Library",
                        fontWeight = FontWeight.Bold,
                    )
                }
            }
        }
    }
}

@Composable
private fun DeleteOptionCard(
    selected: Boolean,
    accentColor: Color,
    icon: ImageVector,
    title: String,
    subtitle: String,
    onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(12.dp)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 56.dp)
            .clip(shape)
            .background(
                if (selected) accentColor.copy(alpha = 0.12f) else CodaPalette.BgSurfaceElevated,
            )
            .border(
                width = 0.5.dp,
                color = if (selected) accentColor.copy(alpha = 0.45f) else CodaPalette.BorderSubtle,
                shape = shape,
            )
            .clickable(onClick = onClick)
            .padding(12.dp),
        verticalAlignment = Alignment.Top,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = if (selected) accentColor else CodaPalette.TextMuted,
            modifier = Modifier
                .padding(top = 2.dp)
                .size(20.dp),
        )
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                color = CodaPalette.TextPrimary,
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodyMedium,
                color = CodaPalette.TextSecondary,
            )
        }
        RadioButton(
            selected = selected,
            onClick = onClick,
            colors = RadioButtonDefaults.colors(
                selectedColor = accentColor,
                unselectedColor = CodaPalette.TextMuted,
            ),
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AddToPlaylistSheet(
    playlists: List<Playlist>,
    tracks: List<Track>,
    selectedTrackCount: Int,
    onDismiss: () -> Unit,
    onSelectPlaylist: (Playlist) -> Unit,
    onCreateNewPlaylist: () -> Unit,
) {
    val colors = LocalCodaColors.current
    val tracksById = remember(tracks) { tracks.associateBy { it.id } }
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val listState = rememberLazyListState()

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = codaSheetContainerColor(colors),
        contentColor = CodaPalette.TextPrimary,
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
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = "Add $selectedTrackCount ${if (selectedTrackCount == 1) "track" else "tracks"} to playlist",
                style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                color = CodaPalette.TextPrimary,
            )

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = 48.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(colors.accentMuted)
                    .border(0.5.dp, colors.accentBorder, RoundedCornerShape(12.dp))
                    .clickable {
                        onDismiss()
                        onCreateNewPlaylist()
                    }
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Add,
                    contentDescription = null,
                    tint = colors.accent,
                )
                Text(
                    text = "Create New Playlist",
                    style = MaterialTheme.typography.titleMedium,
                    color = colors.accent,
                )
            }

            if (playlists.isEmpty()) {
                Text(
                    text = "No custom playlists yet. Tap above to create your first one.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = CodaPalette.TextSecondary,
                    modifier = Modifier.padding(vertical = 12.dp),
                )
            } else {
                LazyColumn(
                    state = listState,
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 360.dp),
                ) {
                    items(
                        items = playlists,
                        key = { it.id },
                        contentType = { "playlist_option" },
                    ) { pl ->
                        val plAccent = parseHexColor(pl.coverColor, colors.accent)
                        val covers = remember(pl.trackIds, tracksById) {
                            pl.trackIds.mapNotNull { tracksById[it]?.coverArt }
                        }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .defaultMinSize(minHeight = 56.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(codaGlassCardColor(colors, elevated = true))
                                .border(0.5.dp, colors.borderSubtle, RoundedCornerShape(12.dp))
                                .clickable {
                                    onSelectPlaylist(pl)
                                    onDismiss()
                                }
                                .padding(10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            CodaMosaicCoverArt(
                                coverArt = pl.coverArt,
                                trackCovers = covers,
                                title = pl.name,
                                subtitle = "",
                                accentColor = plAccent,
                                modifier = Modifier.size(44.dp),
                                cornerRadius = 8.dp,
                                iconSize = 20.dp,
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = pl.name,
                                    style = MaterialTheme.typography.titleMedium,
                                    color = CodaPalette.TextPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = "${pl.trackIds.size} ${if (pl.trackIds.size == 1) "song" else "songs"}",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = CodaPalette.TextSecondary,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TrackContextMenuSheet(
    track: Track,
    isLiked: Boolean,
    isCustomPlaylist: Boolean = false,
    canMoveUp: Boolean = false,
    canMoveDown: Boolean = false,
    onDismiss: () -> Unit,
    onPlayNow: () -> Unit,
    onPlayNext: () -> Unit,
    onAddToQueue: () -> Unit,
    onToggleLike: () -> Unit,
    onAddToPlaylist: () -> Unit,
    onSelectMultiple: () -> Unit,
    onMoveUp: (() -> Unit)? = null,
    onMoveDown: (() -> Unit)? = null,
    onRemoveFromPlaylist: (() -> Unit)? = null,
    onEditTags: () -> Unit,
    onDelete: () -> Unit,
    onShare: (() -> Unit)? = null,
) {
    val colors = LocalCodaColors.current
    val context = LocalContext.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = codaSheetContainerColor(colors),
        contentColor = CodaPalette.TextPrimary,
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
        dragHandle = {
            BottomSheetDefaults.DragHandle(color = Color.White.copy(alpha = 0.24f))
        },
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                CodaCoverArt(
                    coverArt = track.coverArt,
                    title = track.title,
                    artist = track.artist,
                    modifier = Modifier.size(48.dp),
                    cornerRadius = 8.dp,
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = track.title,
                        style = MaterialTheme.typography.titleMedium,
                        color = CodaPalette.TextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = "${track.artist} • ${track.album}",
                        style = MaterialTheme.typography.bodyMedium,
                        color = CodaPalette.TextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            HorizontalDivider(
                color = CodaPalette.BorderSubtle,
                modifier = Modifier.padding(vertical = 6.dp),
            )

            SheetActionRow(
                icon = Icons.Rounded.PlayArrow,
                label = "Play Now",
                tint = colors.accent,
                onClick = {
                    onPlayNow()
                    onDismiss()
                },
            )
            SheetActionRow(
                icon = Icons.AutoMirrored.Rounded.PlaylistPlay,
                label = "Play Next",
                onClick = {
                    onPlayNext()
                    onDismiss()
                },
            )
            SheetActionRow(
                icon = Icons.AutoMirrored.Rounded.QueueMusic,
                label = "Add to Queue",
                onClick = {
                    onAddToQueue()
                    onDismiss()
                },
            )
            SheetActionRow(
                icon = if (isLiked) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                label = if (isLiked) "Remove from Liked Songs" else "Add to Liked Songs",
                tint = if (isLiked) colors.accent else CodaPalette.TextPrimary,
                onClick = {
                    onToggleLike()
                    onDismiss()
                },
            )
            SheetActionRow(
                icon = Icons.AutoMirrored.Rounded.PlaylistAdd,
                label = "Add to Playlist",
                onClick = {
                    onDismiss()
                    onAddToPlaylist()
                },
            )
            SheetActionRow(
                icon = Icons.Rounded.CheckBox,
                label = "Select Multiple",
                onClick = {
                    onSelectMultiple()
                    onDismiss()
                },
            )

            if (isCustomPlaylist) {
                HorizontalDivider(
                    color = CodaPalette.BorderSubtle,
                    modifier = Modifier.padding(vertical = 6.dp),
                )
                if (canMoveUp && onMoveUp != null) {
                    SheetActionRow(
                        icon = Icons.Rounded.KeyboardArrowUp,
                        label = "Move Up in Playlist",
                        onClick = {
                            onMoveUp()
                            onDismiss()
                        },
                    )
                }
                if (canMoveDown && onMoveDown != null) {
                    SheetActionRow(
                        icon = Icons.Rounded.KeyboardArrowDown,
                        label = "Move Down in Playlist",
                        onClick = {
                            onMoveDown()
                            onDismiss()
                        },
                    )
                }
                if (onRemoveFromPlaylist != null) {
                    SheetActionRow(
                        icon = Icons.Rounded.RemoveCircleOutline,
                        label = "Remove from Playlist",
                        tint = CodaPalette.Danger,
                        onClick = {
                            onRemoveFromPlaylist()
                            onDismiss()
                        },
                    )
                }
            }

            HorizontalDivider(
                color = CodaPalette.BorderSubtle,
                modifier = Modifier.padding(vertical = 6.dp),
            )

            SheetActionRow(
                icon = Icons.Rounded.Share,
                label = "Share Track",
                onClick = {
                    onDismiss()
                    if (onShare != null) {
                        onShare()
                    } else {
                        CodaShareHelper.shareTrack(context, track)
                    }
                },
            )
            SheetActionRow(
                icon = Icons.Rounded.Edit,
                label = "Edit Tags & Artwork",
                onClick = {
                    onDismiss()
                    onEditTags()
                },
            )
            SheetActionRow(
                icon = Icons.Rounded.DeleteOutline,
                label = "Delete Track",
                tint = CodaPalette.Danger,
                onClick = {
                    onDismiss()
                    onDelete()
                },
            )
        }
    }
}

@Composable
private fun SheetActionRow(
    icon: ImageVector,
    label: String,
    tint: Color = CodaPalette.TextPrimary,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 48.dp)
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = tint,
            modifier = Modifier.size(20.dp),
        )
        Text(
            text = label,
            style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium),
            color = tint,
        )
    }
}

/**
 * Shared host for per-track context menu, add-to-playlist, inline create playlist,
 * tag editor, and delete confirmation sheets across library track lists.
 */
@Composable
internal fun LibraryTrackModalsHost(
    viewModel: LibraryViewModel,
    displayTracks: List<Track>,
    sourcePlaylistId: String?,
    customPlaylist: Playlist?,
    canReorder: Boolean,
    contextMenuTrack: Track?,
    onDismissContextMenu: () -> Unit,
    tracksForPlaylistSheet: List<Track>,
    onUpdateTracksForPlaylistSheet: (List<Track>) -> Unit,
    tracksToDelete: List<Track>,
    onUpdateTracksToDelete: (List<Track>) -> Unit,
) {
    val allLibraryTracks by viewModel.tracks.collectAsStateWithLifecycle()
    val playlists by viewModel.playlists.collectAsStateWithLifecycle()
    val likedIds by viewModel.likedIds.collectAsStateWithLifecycle()
    val tagEditState by viewModel.tagEditState.collectAsStateWithLifecycle()
    val albumGroups by viewModel.albumGroups.collectAsStateWithLifecycle()
    val artistGroups by viewModel.artistGroups.collectAsStateWithLifecycle()

    var showCreatePlaylistDialog by rememberSaveable { mutableStateOf(false) }
    var pendingNewPlaylistTrackIds by remember { mutableStateOf<List<String>>(emptyList()) }
    var trackToEditTags by remember { mutableStateOf<Track?>(null) }

    contextMenuTrack?.let { target ->
        val idx = displayTracks.indexOfFirst { it.id == target.id }
        TrackContextMenuSheet(
            track = target,
            isLiked = target.id in likedIds,
            isCustomPlaylist = customPlaylist != null,
            canMoveUp = canReorder && idx > 0,
            canMoveDown = canReorder && idx in 0 until displayTracks.lastIndex,
            onDismiss = onDismissContextMenu,
            onPlayNow = { viewModel.playTrack(target, displayTracks, sourcePlaylistId) },
            onPlayNext = { viewModel.enqueueNext(listOf(target)) },
            onAddToQueue = { viewModel.enqueueAdd(listOf(target)) },
            onToggleLike = { viewModel.toggleLike(target.id) },
            onAddToPlaylist = { onUpdateTracksForPlaylistSheet(listOf(target)) },
            onSelectMultiple = { viewModel.toggleTrackSelection(target.id) },
            onMoveUp = customPlaylist?.let { pl ->
                { if (idx > 0) viewModel.movePlaylistTrack(pl.id, idx, idx - 1) }
            },
            onMoveDown = customPlaylist?.let { pl ->
                { if (idx in 0 until displayTracks.lastIndex) viewModel.movePlaylistTrack(pl.id, idx, idx + 1) }
            },
            onRemoveFromPlaylist = customPlaylist?.let { pl ->
                { viewModel.removeTrackFromPlaylist(pl.id, target.id) }
            },
            onEditTags = {
                viewModel.clearTagEditState()
                trackToEditTags = target
            },
            onDelete = { onUpdateTracksToDelete(listOf(target)) },
        )
    }

    if (tracksForPlaylistSheet.isNotEmpty()) {
        val targetTracks = tracksForPlaylistSheet
        AddToPlaylistSheet(
            playlists = playlists,
            tracks = allLibraryTracks,
            selectedTrackCount = targetTracks.size,
            onDismiss = { onUpdateTracksForPlaylistSheet(emptyList()) },
            onSelectPlaylist = { playlist ->
                viewModel.addTracksToPlaylist(playlist.id, targetTracks.map { it.id })
                viewModel.clearSelection()
            },
            onCreateNewPlaylist = {
                pendingNewPlaylistTrackIds = targetTracks.map { it.id }
                showCreatePlaylistDialog = true
            },
        )
    }

    if (showCreatePlaylistDialog) {
        CreateEditPlaylistDialog(
            playlist = null,
            tracks = allLibraryTracks,
            albums = albumGroups,
            artists = artistGroups,
            initialTrackIds = pendingNewPlaylistTrackIds,
            onDismiss = {
                showCreatePlaylistDialog = false
                pendingNewPlaylistTrackIds = emptyList()
            },
            onCreate = { name, desc, ids, colorHex, coverBytes ->
                viewModel.createPlaylist(
                    name = name,
                    description = desc,
                    trackIds = ids,
                    coverColor = colorHex,
                    coverImageBytes = coverBytes,
                )
                viewModel.clearSelection()
            },
            onUpdate = { _, _, _, _, _, _ -> },
        )
    }

    trackToEditTags?.let { target ->
        EditTrackTagsDialog(
            track = target,
            tagEditState = tagEditState,
            onDismiss = {
                viewModel.clearTagEditState()
                trackToEditTags = null
            },
            onSave = { trackId, update, coverBytes ->
                viewModel.updateTrackTags(trackId, update, coverBytes)
            },
        )
    }

    if (tracksToDelete.isNotEmpty()) {
        val pendingIds = tracksToDelete
        DeleteTrackDialog(
            tracksToDelete = pendingIds,
            onDismiss = { onUpdateTracksToDelete(emptyList()) },
            onConfirm = { ids, deleteFromDisk ->
                if (deleteFromDisk) {
                    viewModel.deleteTrackFiles(ids)
                } else {
                    viewModel.removeTracksFromLibrary(ids)
                }
                viewModel.clearSelection()
            },
        )
    }
}
