package com.coda.player.ui.online

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.StopCircle
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.coda.player.core.model.DownloadStatus
import com.coda.player.core.model.DownloadTaskState
import com.coda.player.core.model.Track
import com.coda.player.core.ui.theme.CodaPalette
import com.coda.player.core.ui.theme.LocalCodaColors
import com.coda.player.ui.player.CodaMinimalBg
import com.coda.player.ui.player.CodaMinimalCardBg
import com.coda.player.ui.player.CodaMinimalHairline
import com.coda.player.ui.player.CodaMinimalSheetBg
import com.coda.player.ui.player.CodaMinimalTextMuted
import com.coda.player.ui.player.CodaMinimalTextPrimary
import com.coda.player.ui.player.CodaMinimalTextSecondary
import com.coda.player.ui.player.TrackArtwork
import com.coda.player.viewmodel.OnlineAndSettingsViewModel
import com.coda.player.viewmodel.PlayerViewModel

private enum class DownloaderTab {
    QUEUE,
    DOWNLOADED,
}

@Composable
fun DownloaderScreen(
    onlineViewModel: OnlineAndSettingsViewModel = hiltViewModel(),
    playerViewModel: PlayerViewModel = hiltViewModel(),
    modifier: Modifier = Modifier,
) {
    val downloadQueue by onlineViewModel.downloadQueue.collectAsStateWithLifecycle()
    val logs by onlineViewModel.logs.collectAsStateWithLifecycle()
    val inputUrlOrQuery by onlineViewModel.inputUrlOrQuery.collectAsStateWithLifecycle()
    val downloadDirectoryUri by onlineViewModel.downloadDirectoryUri.collectAsStateWithLifecycle()
    val libraryTracks by onlineViewModel.libraryTracks.collectAsStateWithLifecycle()

    val context = LocalContext.current
    val folderLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree(),
    ) { uri: Uri? ->
        if (uri != null) {
            OnlineAndSettingsViewModel.persistTreeUriPermission(context, uri)
            onlineViewModel.setDownloadDirectory(uri)
        }
    }

    DownloaderScreenContent(
        inputUrlOrQuery = inputUrlOrQuery,
        downloadDirectoryUri = downloadDirectoryUri,
        downloadQueue = downloadQueue,
        logs = logs,
        libraryTracks = libraryTracks,
        onInputChange = { onlineViewModel.updateInputUrlOrQuery(it) },
        onEnqueueDownload = { onlineViewModel.enqueueDownload() },
        onCancelAll = { onlineViewModel.cancelAll() },
        onRetryTask = { onlineViewModel.retryTask(it) },
        onBrowseDownloadDir = { folderLauncher.launch(null) },
        onPlayTrack = { track, list -> playerViewModel.playTrack(track, list) },
        modifier = modifier,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DownloaderScreenContent(
    inputUrlOrQuery: String,
    downloadDirectoryUri: String,
    downloadQueue: List<DownloadTaskState>,
    logs: List<String>,
    libraryTracks: List<Track>,
    onInputChange: (String) -> Unit,
    onEnqueueDownload: () -> Unit,
    onCancelAll: () -> Unit,
    onRetryTask: (String) -> Unit,
    onBrowseDownloadDir: () -> Unit,
    onPlayTrack: (Track, List<Track>) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = LocalCodaColors.current
    val accentColor = colors.accent
    val clipboard = LocalClipboardManager.current
    var activeTab by rememberSaveable { mutableStateOf(DownloaderTab.QUEUE) }
    var showLogSheet by remember { mutableStateOf(false) }

    val activeTask = remember(downloadQueue) {
        downloadQueue.lastOrNull {
            it.status == DownloadStatus.QUEUED ||
                it.status == DownloadStatus.RESOLVING ||
                it.status == DownloadStatus.DOWNLOADING ||
                it.status == DownloadStatus.TAGGING
        }
    }
    val hasActiveDownloads = activeTask != null
    val reversedQueue = remember(downloadQueue) { downloadQueue.asReversed() }

    val downloadedTracks = remember(libraryTracks, downloadDirectoryUri, downloadQueue) {
        val completedPaths = downloadQueue
            .mapNotNull { it.outputFilePath?.lowercase() }
            .toSet()
        val normDir = downloadDirectoryUri.trim().lowercase().trimEnd('/')
        libraryTracks.filter { track ->
            val pathLower = track.filePath.lowercase()
            pathLower in completedPaths ||
                (normDir.isNotEmpty() && pathLower.startsWith(normDir)) ||
                pathLower.contains("coda") ||
                pathLower.contains("spotify offline")
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(CodaMinimalBg)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        // Minimal Consumer Header
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "Downloads",
                style = MaterialTheme.typography.displaySmall.copy(
                    fontSize = 28.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = (-0.5).sp,
                ),
                color = CodaMinimalTextPrimary,
            )

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(
                    modifier = Modifier
                        .defaultMinSize(minHeight = 36.dp)
                        .clip(CircleShape)
                        .background(CodaMinimalSheetBg)
                        .border(0.5.dp, CodaMinimalHairline, CircleShape)
                        .clickable(onClick = onBrowseDownloadDir)
                        .padding(horizontal = 12.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Folder,
                        contentDescription = "Choose download folder",
                        tint = accentColor,
                        modifier = Modifier.size(16.dp),
                    )
                    Text(
                        text = if (downloadDirectoryUri.isBlank()) "Folder" else "Custom",
                        style = MaterialTheme.typography.labelLarge,
                        color = CodaMinimalTextSecondary,
                    )
                }

                // Collapsed-by-default Download Log Sheet trigger
                Row(
                    modifier = Modifier
                        .defaultMinSize(minHeight = 36.dp)
                        .clip(CircleShape)
                        .background(CodaMinimalSheetBg)
                        .border(0.5.dp, CodaMinimalHairline, CircleShape)
                        .clickable { showLogSheet = true }
                        .padding(horizontal = 12.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Terminal,
                        contentDescription = "Download Log",
                        tint = CodaMinimalTextSecondary,
                        modifier = Modifier.size(15.dp),
                    )
                    Text(
                        text = "Log",
                        style = MaterialTheme.typography.labelLarge,
                        color = CodaMinimalTextSecondary,
                    )
                }
            }
        }

        // Clean URL / Query Input + Paste + Download Pill Button
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            OutlinedTextField(
                value = inputUrlOrQuery,
                onValueChange = onInputChange,
                singleLine = true,
                placeholder = {
                    Text(
                        text = "Paste link or search song...",
                        style = MaterialTheme.typography.bodyMedium,
                        color = CodaMinimalTextMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
                leadingIcon = {
                    Icon(
                        imageVector = Icons.Rounded.Link,
                        contentDescription = null,
                        tint = CodaMinimalTextSecondary,
                        modifier = Modifier.size(20.dp),
                    )
                },
                trailingIcon = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (inputUrlOrQuery.isNotEmpty()) {
                            IconButton(
                                onClick = { onInputChange("") },
                                modifier = Modifier.size(40.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Close,
                                    contentDescription = "Clear",
                                    tint = CodaMinimalTextSecondary,
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                        }
                        IconButton(
                            onClick = {
                                val pasted = clipboard.getText()?.text?.trim()?.trim('"', '\'').orEmpty()
                                if (pasted.isNotEmpty()) {
                                    onInputChange(pasted)
                                }
                            },
                            modifier = Modifier.size(44.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.ContentPaste,
                                contentDescription = "Paste",
                                tint = CodaMinimalTextSecondary,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }
                },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { onEnqueueDownload() }),
                shape = RoundedCornerShape(14.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedContainerColor = CodaMinimalSheetBg,
                    unfocusedContainerColor = CodaMinimalSheetBg,
                    focusedBorderColor = accentColor.copy(alpha = 0.65f),
                    unfocusedBorderColor = CodaMinimalHairline,
                    focusedTextColor = CodaMinimalTextPrimary,
                    unfocusedTextColor = CodaMinimalTextPrimary,
                    cursorColor = accentColor,
                ),
                modifier = Modifier.fillMaxWidth(),
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val canStart = inputUrlOrQuery.isNotBlank()
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .clip(CircleShape)
                        .background(if (canStart) accentColor else accentColor.copy(alpha = 0.35f))
                        .clickable(enabled = canStart, onClick = onEnqueueDownload),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Download,
                        contentDescription = null,
                        tint = Color.Black,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(Modifier.size(8.dp))
                    Text(
                        text = "Download",
                        style = MaterialTheme.typography.labelLarge.copy(
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Bold,
                        ),
                        color = Color.Black,
                    )
                }

                if (hasActiveDownloads) {
                    Row(
                        modifier = Modifier
                            .height(48.dp)
                            .clip(CircleShape)
                            .background(CodaPalette.Danger.copy(alpha = 0.16f))
                            .border(0.5.dp, CodaPalette.Danger.copy(alpha = 0.35f), CircleShape)
                            .clickable(onClick = onCancelAll)
                            .padding(horizontal = 18.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.StopCircle,
                            contentDescription = "Cancel active downloads",
                            tint = CodaPalette.Danger,
                            modifier = Modifier.size(18.dp),
                        )
                        Text(
                            text = "Cancel",
                            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                            color = CodaPalette.Danger,
                        )
                    }
                }
            }
        }

        // Segmented Queue / Downloaded Tabs
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(CodaMinimalSheetBg)
                .border(0.5.dp, CodaMinimalHairline, RoundedCornerShape(12.dp))
                .padding(3.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            DownloaderTabPill(
                label = "Queue (${downloadQueue.size})",
                selected = activeTab == DownloaderTab.QUEUE,
                onClick = { activeTab = DownloaderTab.QUEUE },
                modifier = Modifier.weight(1f),
            )
            DownloaderTabPill(
                label = "Downloaded (${downloadedTracks.size})",
                selected = activeTab == DownloaderTab.DOWNLOADED,
                onClick = { activeTab = DownloaderTab.DOWNLOADED },
                modifier = Modifier.weight(1f),
            )
        }

        // List Body
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
        ) {
            when (activeTab) {
                DownloaderTab.QUEUE -> {
                    if (reversedQueue.isEmpty()) {
                        EmptyDownloaderState(
                            title = "No downloads yet",
                            subtitle = "Paste a Spotify link or enter a song name above to save it offline.",
                        )
                    } else {
                        LazyColumn(
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(bottom = 24.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            itemsIndexed(
                                items = reversedQueue,
                                key = { _, task -> task.id },
                                contentType = { _, _ -> "download_task" },
                            ) { _, task ->
                                DownloadQueueItemCard(
                                    task = task,
                                    accentColor = accentColor,
                                    onCancel = onCancelAll,
                                    onRetry = { onRetryTask(task.id) },
                                )
                            }
                        }
                    }
                }

                DownloaderTab.DOWNLOADED -> {
                    if (downloadedTracks.isEmpty()) {
                        EmptyDownloaderState(
                            title = "No downloaded tracks",
                            subtitle = "Completed downloads appear here automatically.",
                        )
                    } else {
                        LazyColumn(
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(bottom = 24.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            itemsIndexed(
                                items = downloadedTracks,
                                key = { _, track -> track.id },
                                contentType = { _, _ -> "downloaded_track" },
                            ) { _, track ->
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .defaultMinSize(minHeight = 60.dp)
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(CodaMinimalSheetBg)
                                        .border(0.5.dp, CodaMinimalHairline, RoundedCornerShape(12.dp))
                                        .clickable { onPlayTrack(track, downloadedTracks) }
                                        .padding(horizontal = 10.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                ) {
                                    TrackArtwork(
                                        coverArt = track.coverArt,
                                        title = track.title,
                                        artist = track.artist,
                                        cornerRadius = 8.dp,
                                        iconSize = 20.dp,
                                        modifier = Modifier.size(48.dp),
                                    )
                                    Column(
                                        modifier = Modifier.weight(1f),
                                        verticalArrangement = Arrangement.spacedBy(2.dp),
                                    ) {
                                        Text(
                                            text = track.title,
                                            style = MaterialTheme.typography.bodyLarge.copy(
                                                fontSize = 15.sp,
                                                fontWeight = FontWeight.SemiBold,
                                            ),
                                            color = CodaMinimalTextPrimary,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        Text(
                                            text = "${track.artist} • ${track.album}",
                                            style = MaterialTheme.typography.bodyMedium.copy(fontSize = 13.sp),
                                            color = CodaMinimalTextSecondary,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                    Text(
                                        text = track.durationStr,
                                        style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                                        color = CodaMinimalTextMuted,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    // Collapsed-by-default Download Log Sheet
    if (showLogSheet) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { showLogSheet = false },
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
                    .fillMaxHeight(0.65f)
                    .navigationBarsPadding()
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "Download Log",
                        style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                        color = CodaMinimalTextPrimary,
                    )
                    Text(
                        text = "${logs.size} lines",
                        style = MaterialTheme.typography.labelLarge.copy(fontFeatureSettings = "tnum"),
                        color = CodaMinimalTextMuted,
                    )
                }

                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(CodaMinimalBg)
                        .border(0.5.dp, CodaMinimalHairline, RoundedCornerShape(14.dp))
                        .padding(12.dp),
                ) {
                    if (logs.isEmpty()) {
                        Text(
                            text = "No download activity logged yet.",
                            style = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace),
                            color = CodaMinimalTextMuted,
                        )
                    } else {
                        LazyColumn(
                            modifier = Modifier.fillMaxSize(),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            itemsIndexed(
                                items = logs,
                                key = { idx, line -> "${idx}_${line.hashCode()}" },
                                contentType = { _, _ -> "log_line" },
                            ) { _, line ->
                                val logColor = when {
                                    line.contains("[ERROR]") || line.contains("failed", ignoreCase = true) ->
                                        CodaPalette.Danger
                                    line.contains("[DONE]") || line.contains("[COMPLETE]") ->
                                        accentColor
                                    else -> CodaMinimalTextSecondary
                                }
                                Text(
                                    text = line,
                                    fontSize = 11.sp,
                                    fontFamily = FontFamily.Monospace,
                                    lineHeight = 16.sp,
                                    color = logColor,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DownloaderTabPill(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .defaultMinSize(minHeight = 36.dp)
            .clip(RoundedCornerShape(9.dp))
            .background(if (selected) CodaMinimalCardBg else Color.Transparent)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 7.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge.copy(
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                fontFeatureSettings = "tnum",
            ),
            color = if (selected) CodaMinimalTextPrimary else CodaMinimalTextMuted,
            maxLines = 1,
        )
    }
}

@Composable
private fun DownloadQueueItemCard(
    task: DownloadTaskState,
    accentColor: Color,
    onCancel: () -> Unit,
    onRetry: () -> Unit,
) {
    val isFailed = task.status == DownloadStatus.FAILED || task.status == DownloadStatus.CANCELLED
    val isDone = task.status == DownloadStatus.COMPLETED
    val isActive = !isDone && !isFailed

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(CodaMinimalSheetBg)
            .border(0.5.dp, CodaMinimalHairline, RoundedCornerShape(14.dp))
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            TrackArtwork(
                coverArt = task.coverUrl,
                title = task.title.ifBlank { task.queryOrUrl },
                artist = task.artist,
                cornerRadius = 8.dp,
                iconSize = 20.dp,
                modifier = Modifier.size(48.dp),
            )

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = task.playlistName ?: task.title.ifBlank { task.queryOrUrl },
                    style = MaterialTheme.typography.bodyLarge.copy(
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold,
                    ),
                    color = CodaMinimalTextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                val subtitle = buildString {
                    if (task.artist.isNotBlank()) {
                        append(task.artist)
                        append(" • ")
                    }
                    append(task.status.name.lowercase().replaceFirstChar { it.uppercase() })
                    if (task.totalCount > 1) {
                        append(" (${task.currentIndex}/${task.totalCount})")
                    }
                }
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodyMedium.copy(fontSize = 13.sp),
                    color = when {
                        isDone -> accentColor
                        isFailed -> CodaPalette.Danger
                        else -> CodaMinimalTextSecondary
                    },
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (!task.errorMessage.isNullOrBlank()) {
                    Text(
                        text = task.errorMessage.orEmpty(),
                        style = MaterialTheme.typography.labelSmall,
                        color = CodaPalette.Danger,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            when {
                isDone -> {
                    Icon(
                        imageVector = Icons.Rounded.CheckCircle,
                        contentDescription = "Completed",
                        tint = accentColor,
                        modifier = Modifier.size(22.dp),
                    )
                }
                isFailed -> {
                    Row(
                        modifier = Modifier
                            .defaultMinSize(minHeight = 36.dp)
                            .clip(CircleShape)
                            .background(CodaMinimalCardBg)
                            .border(0.5.dp, CodaMinimalHairline, CircleShape)
                            .clickable(onClick = onRetry)
                            .padding(horizontal = 12.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Refresh,
                            contentDescription = "Retry",
                            tint = accentColor,
                            modifier = Modifier.size(15.dp),
                        )
                        Text(
                            text = "Retry",
                            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                            color = accentColor,
                        )
                    }
                }
                else -> {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(
                            text = "${task.progressPercent}%",
                            style = MaterialTheme.typography.labelLarge.copy(
                                fontWeight = FontWeight.Bold,
                                fontFeatureSettings = "tnum",
                            ),
                            color = accentColor,
                        )
                        IconButton(
                            onClick = onCancel,
                            modifier = Modifier.size(36.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = "Cancel",
                                tint = CodaMinimalTextSecondary,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }
                }
            }
        }

        if (isActive) {
            LinearProgressIndicator(
                progress = { (task.progressPercent / 100f).coerceIn(0f, 1f) },
                color = accentColor,
                trackColor = Color.White.copy(alpha = 0.08f),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(4.dp)
                    .clip(CircleShape),
            )
        }
    }
}

@Composable
private fun EmptyDownloaderState(
    title: String,
    subtitle: String,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(28.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(
            imageVector = Icons.Rounded.MusicNote,
            contentDescription = null,
            tint = CodaMinimalTextMuted,
            modifier = Modifier.size(42.dp),
        )
        Spacer(Modifier.height(10.dp))
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
            color = CodaMinimalTextPrimary,
            textAlign = TextAlign.Center,
        )
        Text(
            text = subtitle,
            style = MaterialTheme.typography.bodyMedium,
            color = CodaMinimalTextMuted,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(top = 4.dp),
        )
    }
}
