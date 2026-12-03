package com.coda.player.ui.library

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowDropDown
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.FileDownload
import androidx.compose.material.icons.rounded.PhotoCamera
import androidx.compose.material.icons.rounded.Restore
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.coda.player.core.library.ArtistUtils
import com.coda.player.core.model.AlbumGroup
import com.coda.player.core.model.ArtistGroup
import com.coda.player.core.model.Playlist
import com.coda.player.core.model.Track
import com.coda.player.core.ui.theme.CodaPalette
import com.coda.player.core.ui.theme.LocalCodaColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CreateEditPlaylistDialog(
    playlist: Playlist?,
    tracks: List<Track>,
    albums: List<AlbumGroup> = emptyList(),
    artists: List<ArtistGroup> = emptyList(),
    initialTrackIds: List<String> = emptyList(),
    onDismiss: () -> Unit,
    onCreate: (
        name: String,
        description: String?,
        trackIds: List<String>,
        coverColor: String?,
        coverBytes: ByteArray?,
    ) -> Unit,
    onUpdate: (
        playlistId: String,
        name: String,
        description: String?,
        coverColor: String?,
        coverBytes: ByteArray?,
        clearCoverArt: Boolean,
    ) -> Unit,
    onExport: ((Playlist) -> Unit)? = null,
    onDelete: ((Playlist) -> Unit)? = null,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val colors = LocalCodaColors.current
    val isEdit = playlist != null
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    var name by rememberSaveable(playlist?.id) { mutableStateOf(playlist?.name ?: "") }
    var description by rememberSaveable(playlist?.id) { mutableStateOf(playlist?.description ?: "") }
    var selectedColorHex by rememberSaveable(playlist?.id) {
        mutableStateOf(playlist?.coverColor ?: PRESET_PLAYLIST_COLORS.first())
    }
    var autoIncludeTracks by rememberSaveable(playlist?.id) { mutableStateOf(true) }
    var pendingCoverBytes by remember(playlist?.id) { mutableStateOf<ByteArray?>(null) }
    var clearExistingCover by rememberSaveable(playlist?.id) { mutableStateOf(false) }
    var showAutoFillMenu by remember { mutableStateOf(false) }

    val selectedColor = parseHexColor(selectedColorHex, colors.accent)
    val playlistTracks = remember(playlist, tracks) {
        if (playlist == null) {
            emptyList()
        } else {
            val idSet = playlist.trackIds.toSet()
            tracks.filter { it.id in idSet }
        }
    }
    val availableTrackCovers = remember(playlistTracks) {
        playlistTracks.mapNotNull { it.coverArt?.takeIf(String::isNotBlank) }.distinct()
    }

    val matchingAlbum = remember(name, albums, isEdit) {
        if (isEdit || name.isBlank()) {
            null
        } else {
            albums.firstOrNull { it.name.equals(name.trim(), ignoreCase = true) }
        }
    }
    val matchingArtistTracks = remember(name, tracks, isEdit) {
        if (isEdit || name.isBlank()) {
            emptyList()
        } else {
            ArtistUtils.getArtistTracks(tracks, name.trim()).first
        }
    }

    val imagePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia(),
    ) { uri: Uri? ->
        if (uri != null) {
            scope.launch {
                val compressed = compressUriImageToJpegBytes(context, uri, maxDimensionPx = 400)
                if (compressed != null) {
                    pendingCoverBytes = compressed
                    clearExistingCover = false
                }
            }
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = CodaPalette.BgSurface,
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
            // Header
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = if (isEdit) "Edit Playlist" else "Create Playlist",
                    style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                    color = CodaPalette.TextPrimary,
                )
                IconButton(onClick = onDismiss, modifier = Modifier.size(48.dp)) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = "Close",
                        tint = CodaPalette.TextSecondary,
                    )
                }
            }

            // Cover Art Picker Section
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(CodaPalette.BgSurfaceElevated)
                    .border(0.5.dp, CodaPalette.BorderSubtle, RoundedCornerShape(14.dp))
                    .padding(12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(84.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .clickable {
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
                                contentDescription = "Selected cover",
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize(),
                            )
                        }
                        !clearExistingCover && !playlist?.coverArt.isNullOrBlank() -> {
                            CodaCoverArt(
                                coverArt = playlist?.coverArt,
                                title = name.ifBlank { "Playlist" },
                                artist = "",
                                modifier = Modifier.fillMaxSize(),
                                cornerRadius = 12.dp,
                            )
                        }
                        else -> {
                            CodaMosaicCoverArt(
                                coverArt = null,
                                trackCovers = availableTrackCovers,
                                title = name.ifBlank { "Playlist" },
                                subtitle = "",
                                accentColor = selectedColor,
                                modifier = Modifier.fillMaxSize(),
                                cornerRadius = 12.dp,
                                iconSize = 30.dp,
                            )
                        }
                    }

                    Box(
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .padding(4.dp)
                            .size(24.dp)
                            .clip(CircleShape)
                            .background(Color.Black.copy(alpha = 0.78f))
                            .border(0.5.dp, CodaPalette.BorderElevated, CircleShape),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.PhotoCamera,
                            contentDescription = "Pick artwork",
                            tint = selectedColor,
                            modifier = Modifier.size(13.dp),
                        )
                    }
                }

                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = "Playlist Artwork",
                        style = MaterialTheme.typography.titleMedium,
                        color = CodaPalette.TextPrimary,
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        OutlinedButton(
                            onClick = {
                                imagePicker.launch(
                                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
                                )
                            },
                            shape = CircleShape,
                            modifier = Modifier.defaultMinSize(minHeight = 40.dp),
                        ) {
                            Text("Choose Photo", style = MaterialTheme.typography.labelLarge)
                        }
                        if (pendingCoverBytes != null || (!clearExistingCover && !playlist?.coverArt.isNullOrBlank())) {
                            IconButton(
                                onClick = {
                                    pendingCoverBytes = null
                                    clearExistingCover = true
                                },
                                modifier = Modifier.size(44.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Restore,
                                    contentDescription = "Reset cover",
                                    tint = CodaPalette.TextSecondary,
                                )
                            }
                        }
                    }
                    if (availableTrackCovers.isNotEmpty()) {
                        Row(
                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            availableTrackCovers.take(6).forEach { artPath ->
                                CodaCoverArt(
                                    coverArt = artPath,
                                    title = "",
                                    artist = "",
                                    modifier = Modifier
                                        .size(32.dp)
                                        .clickable {
                                            scope.launch {
                                                val bytes = withContext(Dispatchers.IO) {
                                                    val parsed = Uri.parse(artPath)
                                                    if (parsed.scheme == "content") {
                                                        compressUriImageToJpegBytes(context, parsed, 400)
                                                    } else {
                                                        val file = File(artPath)
                                                        if (file.exists()) {
                                                            compressUriImageToJpegBytes(
                                                                context,
                                                                Uri.fromFile(file),
                                                                400,
                                                            )
                                                        } else {
                                                            null
                                                        }
                                                    }
                                                }
                                                if (bytes != null) {
                                                    pendingCoverBytes = bytes
                                                    clearExistingCover = false
                                                }
                                            }
                                        },
                                    cornerRadius = 6.dp,
                                    iconSize = 14.dp,
                                )
                            }
                        }
                    }
                }
            }

            // Title + optional artist/album auto-fill dropdown
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = "TITLE",
                        style = MaterialTheme.typography.labelSmall,
                        color = CodaPalette.TextSecondary,
                    )
                    if (!isEdit && (artists.isNotEmpty() || albums.isNotEmpty())) {
                        Box {
                            Row(
                                modifier = Modifier
                                    .defaultMinSize(minHeight = 32.dp)
                                    .clip(CircleShape)
                                    .background(CodaPalette.BgSurfaceElevated)
                                    .border(0.5.dp, CodaPalette.BorderSubtle, CircleShape)
                                    .clickable { showAutoFillMenu = true }
                                    .padding(horizontal = 10.dp, vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = "Fill from artist/album",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = colors.accent,
                                )
                                Icon(
                                    imageVector = Icons.Rounded.ArrowDropDown,
                                    contentDescription = null,
                                    tint = colors.accent,
                                    modifier = Modifier.size(16.dp),
                                )
                            }
                            DropdownMenu(
                                expanded = showAutoFillMenu,
                                onDismissRequest = { showAutoFillMenu = false },
                                containerColor = CodaPalette.BgSurfaceElevated,
                            ) {
                                artists.take(15).forEach { artist ->
                                    DropdownMenuItem(
                                        text = {
                                            Text(
                                                "${artist.name} (${artist.tracks.size} songs)",
                                                color = CodaPalette.TextPrimary,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        },
                                        onClick = {
                                            name = artist.name
                                            showAutoFillMenu = false
                                        },
                                    )
                                }
                                if (artists.isNotEmpty() && albums.isNotEmpty()) {
                                    HorizontalDivider(color = CodaPalette.BorderSubtle)
                                }
                                albums.take(15).forEach { album ->
                                    DropdownMenuItem(
                                        text = {
                                            Text(
                                                "${album.name} (${album.tracks.size} tracks)",
                                                color = CodaPalette.TextPrimary,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        },
                                        onClick = {
                                            name = album.name
                                            showAutoFillMenu = false
                                        },
                                    )
                                }
                            }
                        }
                    }
                }

                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    placeholder = { Text("My Awesome Playlist", color = CodaPalette.TextMuted) },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = selectedColor,
                        unfocusedBorderColor = CodaPalette.BorderSubtle,
                        focusedContainerColor = CodaPalette.BgSurfaceElevated,
                        unfocusedContainerColor = CodaPalette.BgSurfaceElevated,
                        focusedTextColor = CodaPalette.TextPrimary,
                        unfocusedTextColor = CodaPalette.TextPrimary,
                    ),
                    modifier = Modifier.fillMaxWidth(),
                )

                // Smart artist/album match pill with Auto-include toggle
                if (!isEdit && (matchingAlbum != null || matchingArtistTracks.isNotEmpty())) {
                    val matchMessage = if (matchingAlbum != null) {
                        "Album detected: ${matchingAlbum.tracks.size} tracks in \"${matchingAlbum.name}\""
                    } else {
                        "Artist detected: ${matchingArtistTracks.size} songs found"
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(colors.accentMuted)
                            .border(0.5.dp, colors.accentBorder, RoundedCornerShape(12.dp))
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.AutoAwesome,
                            contentDescription = null,
                            tint = colors.accent,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = matchMessage,
                            style = MaterialTheme.typography.labelLarge,
                            color = colors.accent,
                            modifier = Modifier.weight(1f),
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Checkbox(
                            checked = autoIncludeTracks,
                            onCheckedChange = { autoIncludeTracks = it },
                            colors = CheckboxDefaults.colors(
                                checkedColor = colors.accent,
                                checkmarkColor = Color.Black,
                            ),
                        )
                        Text(
                            text = "Auto-include",
                            style = MaterialTheme.typography.labelSmall,
                            color = colors.accent,
                        )
                    }
                }
            }

            // Description
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = "DESCRIPTION (OPTIONAL)",
                    style = MaterialTheme.typography.labelSmall,
                    color = CodaPalette.TextSecondary,
                )
                OutlinedTextField(
                    value = description,
                    onValueChange = { description = it },
                    placeholder = { Text("Late night obsidian vibes...", color = CodaPalette.TextMuted) },
                    maxLines = 2,
                    shape = RoundedCornerShape(12.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = selectedColor,
                        unfocusedBorderColor = CodaPalette.BorderSubtle,
                        focusedContainerColor = CodaPalette.BgSurfaceElevated,
                        unfocusedContainerColor = CodaPalette.BgSurfaceElevated,
                        focusedTextColor = CodaPalette.TextPrimary,
                        unfocusedTextColor = CodaPalette.TextPrimary,
                    ),
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            // Color Picker
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "ACCENT COLOR",
                    style = MaterialTheme.typography.labelSmall,
                    color = CodaPalette.TextSecondary,
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    PRESET_PLAYLIST_COLORS.forEach { hex ->
                        val swatchColor = parseHexColor(hex, colors.accent)
                        val isPicked = selectedColorHex.equals(hex, ignoreCase = true)
                        Box(
                            modifier = Modifier
                                .size(38.dp)
                                .clip(CircleShape)
                                .clickable { selectedColorHex = hex },
                            contentAlignment = Alignment.Center,
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(28.dp)
                                    .clip(CircleShape)
                                    .background(swatchColor)
                                    .then(
                                        if (isPicked) {
                                            Modifier.border(2.dp, Color.White, CircleShape)
                                        } else {
                                            Modifier
                                        },
                                    ),
                                contentAlignment = Alignment.Center,
                            ) {
                                if (isPicked) {
                                    Icon(
                                        imageVector = Icons.Rounded.Check,
                                        contentDescription = "Selected color",
                                        tint = contrastOnColor(swatchColor),
                                        modifier = Modifier.size(15.dp),
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Footer Actions
            if (playlist != null && (onExport != null || onDelete != null)) {
                HorizontalDivider(color = CodaPalette.BorderSubtle)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (onExport != null) {
                        OutlinedButton(
                            onClick = { onExport(playlist) },
                            shape = CircleShape,
                            modifier = Modifier
                                .weight(1f)
                                .defaultMinSize(minHeight = 44.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.FileDownload,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Export .m3u8")
                        }
                    }
                    if (onDelete != null) {
                        OutlinedButton(
                            onClick = {
                                onDismiss()
                                onDelete(playlist)
                            },
                            shape = CircleShape,
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = CodaPalette.Danger),
                            modifier = Modifier
                                .weight(1f)
                                .defaultMinSize(minHeight = 44.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.DeleteOutline,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Delete")
                        }
                    }
                }
            }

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
                        val trimmedName = name.trim()
                        if (trimmedName.isEmpty()) return@Button
                        if (playlist != null) {
                            onUpdate(
                                playlist.id,
                                trimmedName,
                                description.trim().takeIf { it.isNotEmpty() },
                                selectedColorHex,
                                pendingCoverBytes,
                                clearExistingCover,
                            )
                        } else {
                            val autoIds = when {
                                initialTrackIds.isNotEmpty() -> initialTrackIds
                                autoIncludeTracks && matchingAlbum != null -> matchingAlbum.tracks.map { it.id }
                                autoIncludeTracks && matchingArtistTracks.isNotEmpty() -> matchingArtistTracks.map { it.id }
                                else -> emptyList()
                            }
                            val resolvedDesc = description.trim().takeIf { it.isNotEmpty() } ?: when {
                                autoIncludeTracks && matchingAlbum != null ->
                                    "${matchingAlbum.releaseType.label} by ${matchingAlbum.artist} • ${autoIds.size} tracks"
                                autoIncludeTracks && matchingArtistTracks.isNotEmpty() ->
                                    "Complete collection of ${autoIds.size} songs including $trimmedName"
                                else -> null
                            }
                            onCreate(
                                trimmedName,
                                resolvedDesc,
                                autoIds,
                                selectedColorHex,
                                pendingCoverBytes,
                            )
                        }
                        onDismiss()
                    },
                    enabled = name.isNotBlank(),
                    shape = CircleShape,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = selectedColor,
                        contentColor = contrastOnColor(selectedColor),
                    ),
                    modifier = Modifier.defaultMinSize(minHeight = 46.dp),
                ) {
                    Text(
                        text = if (isEdit) "Save Changes" else "Create",
                        fontWeight = FontWeight.Bold,
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DeletePlaylistDialog(
    playlist: Playlist,
    tracks: List<Track>,
    onDismiss: () -> Unit,
    onConfirm: (Playlist) -> Unit,
) {
    val colors = LocalCodaColors.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val accentColor = parseHexColor(playlist.coverColor, colors.accent)
    val trackCovers = remember(playlist, tracks) {
        val idSet = playlist.trackIds.toSet()
        tracks.filter { it.id in idSet }.mapNotNull { it.coverArt?.takeIf(String::isNotBlank) }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = CodaPalette.BgSurface,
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
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Delete Playlist?",
                        style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                        color = CodaPalette.TextPrimary,
                    )
                    Text(
                        text = "This action cannot be undone.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = CodaPalette.TextSecondary,
                    )
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(CodaPalette.BgSurfaceElevated)
                    .border(0.5.dp, CodaPalette.BorderSubtle, RoundedCornerShape(12.dp))
                    .padding(10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                CodaMosaicCoverArt(
                    coverArt = playlist.coverArt,
                    trackCovers = trackCovers,
                    title = playlist.name,
                    subtitle = "",
                    accentColor = accentColor,
                    modifier = Modifier.size(48.dp),
                    cornerRadius = 8.dp,
                    iconSize = 22.dp,
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = playlist.name,
                        style = MaterialTheme.typography.titleMedium,
                        color = CodaPalette.TextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = "${playlist.trackIds.size} ${if (playlist.trackIds.size == 1) "song" else "songs"} in collection",
                        style = MaterialTheme.typography.bodyMedium,
                        color = CodaPalette.TextSecondary,
                    )
                }
            }

            Text(
                text = "Are you sure you want to delete \"${playlist.name}\"? The playlist will be removed from your library, and none of your audio files on disk will be touched.",
                style = MaterialTheme.typography.bodyMedium,
                color = CodaPalette.TextSecondary,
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
                        onConfirm(playlist)
                        onDismiss()
                    },
                    shape = CircleShape,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = CodaPalette.Danger,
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
                    Text("Delete Playlist", fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}
