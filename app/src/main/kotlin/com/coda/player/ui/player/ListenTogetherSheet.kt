package com.coda.player.ui.player

import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Group
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Podcasts
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.coda.player.core.model.ListenTogetherConnectionState
import com.coda.player.core.model.ListenTogetherRole
import com.coda.player.core.model.ListenTogetherUiState
import com.coda.player.core.online.listentogether.ListenTogetherCrypto
import com.coda.player.core.ui.theme.CodaPalette
import com.coda.player.core.ui.theme.LocalCodaColors
import com.coda.player.core.ui.theme.codaGlassCardColor
import com.coda.player.core.ui.theme.codaLiquidGlassSurface
import com.coda.player.core.ui.theme.codaSheetContainerColor
import com.coda.player.viewmodel.PlayerViewModel

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ListenTogetherModalSheet(
    isOpen: Boolean,
    onDismiss: () -> Unit,
    viewModel: PlayerViewModel = hiltViewModel(),
) {
    if (!isOpen) return
    val colors = LocalCodaColors.current
    val state by viewModel.listenTogetherState.collectAsStateWithLifecycle()
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val clipboard = LocalClipboardManager.current
    val context = LocalContext.current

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
        ListenTogetherSheetContent(
            state = state,
            onHostRoom = { pin -> viewModel.hostListenTogetherRoom(pin) },
            onJoinRoom = { code, pin -> viewModel.joinListenTogetherRoom(code, pin) },
            onLeaveRoom = { viewModel.leaveListenTogetherRoom() },
            onCopyCode = { code -> clipboard.setText(AnnotatedString(code)) },
            onShareCode = { code ->
                val shareText = buildString {
                    append("Join my CODA Listen Together session!\nRoom Code: $code")
                    if (state.pin.isNotBlank()) {
                        append("\nPIN: ${state.pin}")
                    }
                }
                val intent = Intent(Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    putExtra(Intent.EXTRA_SUBJECT, "CODA Listen Together • $code")
                    putExtra(Intent.EXTRA_TEXT, shareText)
                }
                context.startActivity(Intent.createChooser(intent, "Share Listen Together Room"))
            },
        )
    }
}

@Composable
fun ListenTogetherStatusPill(
    state: ListenTogetherUiState,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = LocalCodaColors.current
    val accent = colors.accent
    val dotColor = when (state.connectionState) {
        ListenTogetherConnectionState.CONNECTED -> accent
        ListenTogetherConnectionState.CONNECTING,
        ListenTogetherConnectionState.SYNCING_TRACK,
        ListenTogetherConnectionState.RECONNECTING,
        -> Color(0xFFF59E0B)
        ListenTogetherConnectionState.ERROR -> CodaPalette.Danger
        ListenTogetherConnectionState.DISCONNECTED -> CodaMinimalTextMuted
    }
    val label = formatListenTogetherPillLabel(state)

    Row(
        modifier = modifier
            .clip(CircleShape)
            .codaLiquidGlassSurface(
                shape = CircleShape,
                elevated = true,
                tintColor = dotColor,
                enableRefraction = false,
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 11.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        if (state.connectionState == ListenTogetherConnectionState.CONNECTING ||
            state.connectionState == ListenTogetherConnectionState.SYNCING_TRACK ||
            state.connectionState == ListenTogetherConnectionState.RECONNECTING
        ) {
            CircularProgressIndicator(
                color = dotColor,
                strokeWidth = 1.8.dp,
                modifier = Modifier.size(10.dp),
            )
        } else {
            Box(
                modifier = Modifier
                    .size(7.dp)
                    .clip(CircleShape)
                    .background(dotColor),
            )
        }
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium.copy(
                fontWeight = FontWeight.Bold,
                letterSpacing = 0.4.sp,
                fontFeatureSettings = "tnum",
            ),
            color = if (state.connectionState == ListenTogetherConnectionState.ERROR) {
                CodaPalette.Danger
            } else {
                CodaMinimalTextPrimary
            },
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
fun ListenTogetherSheetContent(
    state: ListenTogetherUiState,
    onHostRoom: (pin: String) -> Unit,
    onJoinRoom: (roomCode: String, pin: String) -> Unit,
    onLeaveRoom: () -> Unit,
    onCopyCode: (String) -> Unit,
    onShareCode: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = LocalCodaColors.current
    val accent = colors.accent
    var roomCodeInput by rememberSaveable { mutableStateOf("") }
    var pinInput by rememberSaveable { mutableStateOf("") }
    var copiedFeedback by remember { mutableStateOf(false) }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(horizontal = 20.dp)
            .padding(bottom = 26.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        // Header
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .background(accent.copy(alpha = 0.16f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Rounded.Podcasts,
                    contentDescription = null,
                    tint = accent,
                    modifier = Modifier.size(21.dp),
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Listen Together",
                    style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                    color = CodaMinimalTextPrimary,
                )
                Text(
                    text = "End-to-end encrypted real-time sync • Zero signup",
                    style = MaterialTheme.typography.bodySmall,
                    color = CodaMinimalTextSecondary,
                )
            }
        }

        if (!state.isActive) {
            // Optional Room PIN shared by Host & Join
            OutlinedTextField(
                value = pinInput,
                onValueChange = { if (it.length <= 16) pinInput = it },
                singleLine = true,
                label = { Text("Optional PIN (adds extra key protection)") },
                leadingIcon = {
                    Icon(
                        imageVector = Icons.Rounded.Lock,
                        contentDescription = null,
                        tint = CodaMinimalTextSecondary,
                        modifier = Modifier.size(18.dp),
                    )
                },
                shape = RoundedCornerShape(12.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = accent,
                    unfocusedBorderColor = CodaMinimalHairline,
                    focusedTextColor = CodaMinimalTextPrimary,
                    unfocusedTextColor = CodaMinimalTextPrimary,
                ),
                modifier = Modifier.fillMaxWidth(),
            )

            // Host Card
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(codaGlassCardColor(colors, elevated = true))
                    .border(0.5.dp, CodaMinimalHairline, RoundedCornerShape(16.dp))
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    text = "Host a Room",
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = CodaMinimalTextPrimary,
                )
                Text(
                    text = "Share a room code so friends on any Wi-Fi or mobile network listen in sync with your playback.",
                    style = MaterialTheme.typography.bodySmall,
                    color = CodaMinimalTextSecondary,
                )
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = 46.dp)
                        .clip(CircleShape)
                        .background(accent)
                        .clickable { onHostRoom(pinInput.trim()) }
                        .padding(vertical = 12.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = "Start Hosting",
                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                        color = Color.Black,
                    )
                }
            }

            // Join Card
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(codaGlassCardColor(colors, elevated = false))
                    .border(0.5.dp, CodaMinimalHairline, RoundedCornerShape(16.dp))
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    text = "Join a Room",
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = CodaMinimalTextPrimary,
                )
                OutlinedTextField(
                    value = roomCodeInput,
                    onValueChange = { raw ->
                        roomCodeInput = raw.uppercase().take(16)
                    },
                    singleLine = true,
                    placeholder = { Text("CODA-XXXX-XXXX", color = CodaMinimalTextMuted) },
                    keyboardOptions = KeyboardOptions(
                        capitalization = KeyboardCapitalization.Characters,
                        imeAction = ImeAction.Go,
                    ),
                    keyboardActions = KeyboardActions(
                        onGo = {
                            val normalized = ListenTogetherCrypto.normalizeRoomCode(roomCodeInput)
                            if (ListenTogetherCrypto.isValidRoomCode(normalized)) {
                                onJoinRoom(normalized, pinInput.trim())
                            }
                        },
                    ),
                    shape = RoundedCornerShape(12.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = accent,
                        unfocusedBorderColor = CodaMinimalHairline,
                        focusedTextColor = CodaMinimalTextPrimary,
                        unfocusedTextColor = CodaMinimalTextPrimary,
                    ),
                    modifier = Modifier.fillMaxWidth(),
                )
                val canJoin = ListenTogetherCrypto.isValidRoomCode(roomCodeInput)
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = 46.dp)
                        .clip(CircleShape)
                        .background(if (canJoin) CodaMinimalElevatedBg else CodaMinimalSheetBg)
                        .border(
                            0.5.dp,
                            if (canJoin) accent.copy(alpha = 0.55f) else CodaMinimalHairline,
                            CircleShape,
                        )
                        .clickable(enabled = canJoin) {
                            onJoinRoom(ListenTogetherCrypto.normalizeRoomCode(roomCodeInput), pinInput.trim())
                        }
                        .padding(vertical = 12.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = "Join Room",
                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                        color = if (canJoin) accent else CodaMinimalTextMuted,
                    )
                }
            }

            val errMsg = state.errorMessage
            if (!errMsg.isNullOrBlank()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(CodaPalette.Danger.copy(alpha = 0.14f))
                        .padding(horizontal = 12.dp, vertical = 10.dp),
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
                        text = errMsg,
                        style = MaterialTheme.typography.bodySmall,
                        color = CodaPalette.Danger,
                    )
                }
            }
        } else {
            // Active Room State (Hosting or Joined)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                ListenTogetherStatusPill(
                    state = state,
                    onClick = {},
                )
                if (state.role == ListenTogetherRole.HOST) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Group,
                            contentDescription = null,
                            tint = accent,
                            modifier = Modifier.size(16.dp),
                        )
                        Text(
                            text = "${state.listenerCount} listening",
                            style = MaterialTheme.typography.labelLarge.copy(fontFeatureSettings = "tnum"),
                            color = CodaMinimalTextPrimary,
                        )
                    }
                } else if (state.rttMs != null) {
                    val driftText = state.lastDriftMs?.let { " • drift ${it}ms" }.orEmpty()
                    Text(
                        text = "${state.rttMs} ms RTT$driftText",
                        style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                        color = CodaMinimalTextSecondary,
                    )
                }
            }

            // Room Code + Copy / Share Card
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(codaGlassCardColor(colors, elevated = true))
                    .border(0.5.dp, accent.copy(alpha = 0.35f), RoundedCornerShape(16.dp))
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    text = if (state.role == ListenTogetherRole.HOST) "ROOM CODE" else "CONNECTED ROOM",
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 0.9.sp,
                    ),
                    color = CodaMinimalTextMuted,
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = state.roomCode,
                        style = MaterialTheme.typography.headlineSmall.copy(
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 1.2.sp,
                        ),
                        color = CodaMinimalTextPrimary,
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(
                            onClick = {
                                onCopyCode(state.roomCode)
                                copiedFeedback = true
                            },
                            modifier = Modifier.size(44.dp),
                        ) {
                            Icon(
                                imageVector = if (copiedFeedback) Icons.Rounded.Check else Icons.Rounded.ContentCopy,
                                contentDescription = "Copy room code",
                                tint = if (copiedFeedback) accent else CodaMinimalTextPrimary,
                                modifier = Modifier.size(20.dp),
                            )
                        }
                        IconButton(
                            onClick = { onShareCode(state.roomCode) },
                            modifier = Modifier.size(44.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Share,
                                contentDescription = "Share room code",
                                tint = accent,
                                modifier = Modifier.size(20.dp),
                            )
                        }
                    }
                }

                val brokerLabel = state.activeBrokerUrl
                    ?.removePrefix("wss://")
                    ?.substringBefore('/')
                    ?.takeIf { it.isNotBlank() }
                val metaSummary = buildString {
                    append(state.statusMessage ?: "Encrypted session active")
                    if (brokerLabel != null) {
                        append(" • via $brokerLabel")
                    }
                    if (state.pin.isNotBlank()) {
                        append(" • PIN locked")
                    }
                }
                Text(
                    text = metaSummary,
                    style = MaterialTheme.typography.bodySmall,
                    color = CodaMinimalTextSecondary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            // Leave / End Session Button
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = 48.dp)
                    .clip(CircleShape)
                    .background(CodaPalette.Danger.copy(alpha = 0.16f))
                    .border(0.5.dp, CodaPalette.Danger.copy(alpha = 0.45f), CircleShape)
                    .clickable(onClick = onLeaveRoom)
                    .padding(vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center,
            ) {
                Icon(
                    imageVector = Icons.Rounded.Close,
                    contentDescription = null,
                    tint = CodaPalette.Danger,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    text = if (state.role == ListenTogetherRole.HOST) "End Session" else "Leave Room",
                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                    color = CodaPalette.Danger,
                )
            }
        }
    }
}

internal fun formatListenTogetherPillLabel(state: ListenTogetherUiState): String = when (state.connectionState) {
    ListenTogetherConnectionState.CONNECTING -> "Connecting…"
    ListenTogetherConnectionState.SYNCING_TRACK -> "Syncing track…"
    ListenTogetherConnectionState.RECONNECTING -> "Reconnecting…"
    ListenTogetherConnectionState.ERROR -> "Sync error"
    ListenTogetherConnectionState.DISCONNECTED -> "Disconnected"
    ListenTogetherConnectionState.CONNECTED -> {
        if (state.role == ListenTogetherRole.HOST) {
            if (state.listenerCount > 0) {
                "HOSTING • ${state.listenerCount} listening"
            } else {
                "HOSTING • Live"
            }
        } else {
            "SYNCED"
        }
    }
}
