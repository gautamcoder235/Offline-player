package com.coda.player.ui.player

import android.content.Intent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import com.coda.player.core.ui.theme.codaLiquidGlassSurface
import com.coda.player.core.ui.theme.codaSheetContainerColor
import com.coda.player.viewmodel.PlayerViewModel

private val QUICK_REACTION_EMOJIS = listOf("🔥", "❤️", "👏", "🎵", "🤯")

private enum class ListenTogetherSetupMode { HOST, JOIN }
private enum class ListenTogetherActiveTab { ROOM, LISTENERS, CHAT }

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
    val pendingInvite by viewModel.pendingListenTogetherInvite.collectAsStateWithLifecycle()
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
            prefillRoomCode = pendingInvite?.roomCode,
            prefillPin = pendingInvite?.pin,
            onPrefillConsumed = { viewModel.consumePendingListenTogetherInvite() },
            onSaveDisplayName = { name -> viewModel.setListenTogetherDisplayName(name) },
            onHostRoom = { pin -> viewModel.hostListenTogetherRoom(pin) },
            onJoinRoom = { code, pin -> viewModel.joinListenTogetherRoom(code, pin) },
            onLeaveRoom = { viewModel.leaveListenTogetherRoom() },
            onSetAllowGuestControl = { allow -> viewModel.setAllowGuestControl(allow) },
            onSetRoomLocked = { locked -> viewModel.setListenTogetherRoomLocked(locked) },
            onKickPeer = { peerId -> viewModel.kickListenTogetherPeer(peerId) },
            onVoteSkip = { viewModel.voteListenTogetherSkip() },
            onRequestPassAux = { viewModel.requestPassAux() },
            onApprovePassAux = { peerId -> viewModel.approvePassAux(peerId) },
            onDeclinePassAux = { peerId -> viewModel.declinePassAux(peerId) },
            onPassHostToPeer = { peerId -> viewModel.passHostToPeer(peerId) },
            onSendReaction = { emoji, msg -> viewModel.sendListenTogetherReaction(emoji, msg) },
            onDismissTrackWarning = { viewModel.dismissListenTogetherTrackWarning() },
            onCopyCode = { code -> clipboard.setText(AnnotatedString(code)) },
            onShareCode = { code ->
                val shareUrl = ListenTogetherCrypto.buildShareUrl(
                    roomCode = code,
                    pin = state.pin,
                    includePin = state.pin.isNotBlank(),
                )
                val shareText = buildString {
                    append("Join my CODA Listen Together session!\n")
                    append(shareUrl)
                    append("\nRoom Code: ")
                    append(code)
                    if (state.pin.isNotBlank()) {
                        append("\nPIN: ")
                        append(state.pin)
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
    val dotColor = when {
        state.isHostReconnecting -> Color(0xFFF59E0B)
        state.connectionState == ListenTogetherConnectionState.CONNECTED -> accent
        state.connectionState == ListenTogetherConnectionState.CONNECTING ||
            state.connectionState == ListenTogetherConnectionState.SYNCING_TRACK ||
            state.connectionState == ListenTogetherConnectionState.RECONNECTING -> Color(0xFFF59E0B)
        state.connectionState == ListenTogetherConnectionState.ERROR -> CodaPalette.Danger
        else -> CodaMinimalTextMuted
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
        if (state.isHostReconnecting ||
            state.connectionState == ListenTogetherConnectionState.CONNECTING ||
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
    prefillRoomCode: String? = null,
    prefillPin: String? = null,
    onPrefillConsumed: () -> Unit = {},
    onSaveDisplayName: (String) -> Unit = {},
    onHostRoom: (pin: String) -> Unit,
    onJoinRoom: (roomCode: String, pin: String) -> Unit,
    onLeaveRoom: () -> Unit,
    onSetAllowGuestControl: (Boolean) -> Unit = {},
    onSetRoomLocked: (Boolean) -> Unit = {},
    onKickPeer: (String) -> Unit = {},
    onVoteSkip: () -> Unit = {},
    onRequestPassAux: () -> Unit = {},
    onApprovePassAux: (String) -> Unit = {},
    onDeclinePassAux: (String) -> Unit = {},
    onPassHostToPeer: (String) -> Unit = {},
    onSendReaction: (emoji: String, message: String) -> Unit = { _, _ -> },
    onDismissTrackWarning: () -> Unit = {},
    onCopyCode: (String) -> Unit,
    onShareCode: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = LocalCodaColors.current
    val accent = colors.accent
    var setupMode by rememberSaveable { mutableStateOf(ListenTogetherSetupMode.HOST) }
    var activeTab by rememberSaveable { mutableStateOf(ListenTogetherActiveTab.ROOM) }
    var roomCodeInput by rememberSaveable { mutableStateOf("") }
    var pinInput by rememberSaveable { mutableStateOf("") }
    var editingName by rememberSaveable { mutableStateOf(false) }
    var nameDraft by rememberSaveable(state.displayName) { mutableStateOf(state.displayName) }
    var chatDraft by rememberSaveable { mutableStateOf("") }
    var copiedFeedback by remember { mutableStateOf(false) }
    var showQrCard by rememberSaveable(state.roomCode) { mutableStateOf(false) }
    var showQrScanner by remember { mutableStateOf(false) }

    LaunchedEffect(prefillRoomCode, prefillPin) {
        if (!prefillRoomCode.isNullOrBlank()) {
            setupMode = ListenTogetherSetupMode.JOIN
            roomCodeInput = prefillRoomCode
            if (!prefillPin.isNullOrBlank()) {
                pinInput = prefillPin
            }
            onPrefillConsumed()
        }
    }

    if (showQrScanner) {
        ListenTogetherQrScannerDialog(
            onDismiss = { showQrScanner = false },
            onInviteScanned = { invite ->
                setupMode = ListenTogetherSetupMode.JOIN
                roomCodeInput = invite.roomCode
                val effectivePin = invite.pin.ifBlank { pinInput.trim() }
                if (invite.pin.isNotBlank()) {
                    pinInput = invite.pin
                }
                onJoinRoom(invite.roomCode, effectivePin)
            },
        )
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp)
            .padding(bottom = 26.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // Minimal Header
        val statusDotColor = when {
            !state.isActive -> CodaMinimalTextMuted
            state.isHostReconnecting -> Color(0xFFF59E0B)
            state.connectionState == ListenTogetherConnectionState.CONNECTED -> accent
            state.connectionState == ListenTogetherConnectionState.ERROR -> CodaPalette.Danger
            else -> Color(0xFFF59E0B)
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.weight(1f),
            ) {
                Box(
                    modifier = Modifier
                        .size(8.dp)
                        .clip(CircleShape)
                        .background(statusDotColor),
                )
                Text(
                    text = "Listen Together",
                    style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                    color = CodaMinimalTextPrimary,
                    maxLines = 1,
                )
                if (state.isActive) {
                    val badge = when {
                        state.isHostReconnecting -> "• Reconnecting"
                        state.role == ListenTogetherRole.HOST -> "• ${state.listenerCount} listening"
                        state.rttMs != null -> "• ${state.rttMs}ms"
                        else -> ""
                    }
                    if (badge.isNotEmpty()) {
                        Text(
                            text = badge,
                            style = MaterialTheme.typography.labelLarge.copy(fontFeatureSettings = "tnum"),
                            color = CodaMinimalTextSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
            if (state.isActive) {
                Box(
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(CodaPalette.Danger.copy(alpha = 0.14f))
                        .clickable(onClick = onLeaveRoom)
                        .padding(horizontal = 13.dp, vertical = 6.dp),
                ) {
                    Text(
                        text = if (state.role == ListenTogetherRole.HOST) "End" else "Leave",
                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                        color = CodaPalette.Danger,
                    )
                }
            }
        }

        if (!state.isActive) {
            // Segmented Host | Join Toggle
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(CircleShape)
                    .background(CodaMinimalBg)
                    .border(0.5.dp, CodaMinimalHairline, CircleShape)
                    .padding(4.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                MinimalSegmentPill(
                    label = "Host",
                    selected = setupMode == ListenTogetherSetupMode.HOST,
                    accent = accent,
                    onClick = { setupMode = ListenTogetherSetupMode.HOST },
                    modifier = Modifier.weight(1f),
                )
                MinimalSegmentPill(
                    label = "Join",
                    selected = setupMode == ListenTogetherSetupMode.JOIN,
                    accent = accent,
                    onClick = { setupMode = ListenTogetherSetupMode.JOIN },
                    modifier = Modifier.weight(1f),
                )
            }

            if (setupMode == ListenTogetherSetupMode.HOST) {
                OutlinedTextField(
                    value = pinInput,
                    onValueChange = { if (it.length <= 16) pinInput = it },
                    singleLine = true,
                    placeholder = { Text("Optional PIN", color = CodaMinimalTextMuted) },
                    shape = RoundedCornerShape(14.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = accent,
                        unfocusedBorderColor = CodaMinimalHairline,
                        focusedTextColor = CodaMinimalTextPrimary,
                        unfocusedTextColor = CodaMinimalTextPrimary,
                    ),
                    modifier = Modifier.fillMaxWidth(),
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
                        text = "Start Room",
                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                        color = Color.Black,
                    )
                }
            } else {
                OutlinedTextField(
                    value = roomCodeInput,
                    onValueChange = { raw ->
                        roomCodeInput = raw.uppercase().take(80)
                    },
                    singleLine = true,
                    placeholder = { Text("CODA-XXXX-XXXX", color = CodaMinimalTextMuted) },
                    trailingIcon = {
                        Box(
                            modifier = Modifier
                                .padding(end = 6.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(accent.copy(alpha = 0.14f))
                                .clickable { showQrScanner = true }
                                .padding(horizontal = 10.dp, vertical = 6.dp),
                        ) {
                            Text(
                                text = "Scan",
                                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                color = accent,
                            )
                        }
                    },
                    keyboardOptions = KeyboardOptions(
                        capitalization = KeyboardCapitalization.Characters,
                        imeAction = ImeAction.Go,
                    ),
                    keyboardActions = KeyboardActions(
                        onGo = {
                            val parsed = ListenTogetherCrypto.parseDeepLink(roomCodeInput)
                            if (parsed != null) {
                                onJoinRoom(parsed.roomCode, parsed.pin.ifBlank { pinInput.trim() })
                            }
                        },
                    ),
                    shape = RoundedCornerShape(14.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = accent,
                        unfocusedBorderColor = CodaMinimalHairline,
                        focusedTextColor = CodaMinimalTextPrimary,
                        unfocusedTextColor = CodaMinimalTextPrimary,
                    ),
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = pinInput,
                    onValueChange = { if (it.length <= 16) pinInput = it },
                    singleLine = true,
                    placeholder = { Text("PIN (optional)", color = CodaMinimalTextMuted) },
                    shape = RoundedCornerShape(14.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = accent,
                        unfocusedBorderColor = CodaMinimalHairline,
                        focusedTextColor = CodaMinimalTextPrimary,
                        unfocusedTextColor = CodaMinimalTextPrimary,
                    ),
                    modifier = Modifier.fillMaxWidth(),
                )
                val parsedJoin = ListenTogetherCrypto.parseDeepLink(roomCodeInput)
                val canJoin = parsedJoin != null
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = 46.dp)
                        .clip(CircleShape)
                        .background(if (canJoin) accent else CodaMinimalCardBg)
                        .clickable(enabled = canJoin) {
                            if (parsedJoin != null) {
                                onJoinRoom(
                                    parsedJoin.roomCode,
                                    parsedJoin.pin.ifBlank { pinInput.trim() },
                                )
                            }
                        }
                        .padding(vertical = 12.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = "Join Room",
                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                        color = if (canJoin) Color.Black else CodaMinimalTextMuted,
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
            // Transient Status / Warning Banners (only shown when triggered)
            if (state.role == ListenTogetherRole.GUEST && state.isHostReconnecting) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(Color(0xFFF59E0B).copy(alpha = 0.14f))
                        .padding(horizontal = 12.dp, vertical = 9.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Sync,
                        contentDescription = null,
                        tint = Color(0xFFF59E0B),
                        modifier = Modifier.size(16.dp),
                    )
                    Text(
                        text = "Host reconnecting…",
                        style = MaterialTheme.typography.bodySmall,
                        color = CodaMinimalTextPrimary,
                    )
                }
            }

            val warning = state.trackWarning
            if (warning != null) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(Color(0xFFF59E0B).copy(alpha = 0.14f))
                        .padding(start = 12.dp, top = 7.dp, bottom = 7.dp, end = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.ErrorOutline,
                        contentDescription = null,
                        tint = Color(0xFFF59E0B),
                        modifier = Modifier.size(16.dp),
                    )
                    Text(
                        text = warning.message,
                        style = MaterialTheme.typography.bodySmall,
                        color = CodaMinimalTextPrimary,
                        modifier = Modifier.weight(1f),
                    )
                    IconButton(
                        onClick = onDismissTrackWarning,
                        modifier = Modifier.size(32.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = "Dismiss warning",
                            tint = CodaMinimalTextSecondary,
                            modifier = Modifier.size(15.dp),
                        )
                    }
                }
            }

            if (state.role == ListenTogetherRole.HOST && state.pendingAuxRequests.isNotEmpty()) {
                state.pendingAuxRequests.forEach { req ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(accent.copy(alpha = 0.12f))
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = "${req.displayName} requested Host",
                            style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
                            color = CodaMinimalTextPrimary,
                            modifier = Modifier.weight(1f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Box(
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .background(accent)
                                    .clickable { onApprovePassAux(req.peerId) }
                                    .padding(horizontal = 11.dp, vertical = 5.dp),
                            ) {
                                Text(
                                    text = "Pass",
                                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                                    color = Color.Black,
                                )
                            }
                            Box(
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .background(CodaMinimalCardBg)
                                    .clickable { onDeclinePassAux(req.peerId) }
                                    .padding(horizontal = 9.dp, vertical = 5.dp),
                            ) {
                                Text(
                                    text = "Decline",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = CodaMinimalTextSecondary,
                                )
                            }
                        }
                    }
                }
            }

            // Compact Room Code Bar + Inline Expandable QR
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(CodaMinimalCardBg.copy(alpha = 0.72f))
                    .border(0.5.dp, CodaMinimalHairline, RoundedCornerShape(16.dp))
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = state.roomCode,
                        style = MaterialTheme.typography.titleMedium.copy(
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 1.sp,
                        ),
                        color = CodaMinimalTextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        MinimalActionChip(
                            label = "QR",
                            highlighted = showQrCard,
                            accent = accent,
                            onClick = { showQrCard = !showQrCard },
                        )
                        MinimalActionChip(
                            label = if (copiedFeedback) "Copied" else "Copy",
                            highlighted = copiedFeedback,
                            accent = accent,
                            onClick = {
                                onCopyCode(state.roomCode)
                                copiedFeedback = true
                            },
                        )
                        MinimalActionChip(
                            label = "Share",
                            highlighted = false,
                            accent = accent,
                            accentText = true,
                            onClick = { onShareCode(state.roomCode) },
                        )
                    }
                }

                AnimatedVisibility(visible = showQrCard) {
                    val qrLink = remember(state.roomCode, state.pin) {
                        ListenTogetherCrypto.buildDeepLink(
                            roomCode = state.roomCode,
                            pin = state.pin,
                            includePin = state.pin.isNotBlank(),
                        )
                    }
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 4.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        ListenTogetherQrImage(
                            deepLinkUrl = qrLink,
                            modifier = Modifier.size(156.dp),
                        )
                    }
                }
            }

            // Inner Segmented Tabs: Room | Listeners (N) | Chat
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(CircleShape)
                    .background(CodaMinimalBg)
                    .border(0.5.dp, CodaMinimalHairline, CircleShape)
                    .padding(4.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                MinimalSegmentPill(
                    label = "Room",
                    selected = activeTab == ListenTogetherActiveTab.ROOM,
                    accent = Color.White,
                    subtleFill = true,
                    onClick = { activeTab = ListenTogetherActiveTab.ROOM },
                    modifier = Modifier.weight(1f),
                )
                MinimalSegmentPill(
                    label = "Listeners (${state.peers.size.coerceAtLeast(1)})",
                    selected = activeTab == ListenTogetherActiveTab.LISTENERS,
                    accent = Color.White,
                    subtleFill = true,
                    onClick = { activeTab = ListenTogetherActiveTab.LISTENERS },
                    modifier = Modifier.weight(1f),
                )
                MinimalSegmentPill(
                    label = "Chat",
                    selected = activeTab == ListenTogetherActiveTab.CHAT,
                    accent = Color.White,
                    subtleFill = true,
                    onClick = { activeTab = ListenTogetherActiveTab.CHAT },
                    modifier = Modifier.weight(1f),
                )
            }

            when (activeTab) {
                ListenTogetherActiveTab.ROOM -> {
                    if (state.role == ListenTogetherRole.HOST) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 4.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Text(
                                    text = "Allow Guest Control",
                                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                                    color = CodaMinimalTextPrimary,
                                )
                                Switch(
                                    checked = state.allowGuestControl,
                                    onCheckedChange = onSetAllowGuestControl,
                                    colors = SwitchDefaults.colors(
                                        checkedThumbColor = Color.Black,
                                        checkedTrackColor = accent,
                                    ),
                                )
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Text(
                                    text = "Lock Room",
                                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                                    color = CodaMinimalTextPrimary,
                                )
                                Switch(
                                    checked = state.isRoomLocked,
                                    onCheckedChange = onSetRoomLocked,
                                    colors = SwitchDefaults.colors(
                                        checkedThumbColor = Color.Black,
                                        checkedTrackColor = Color(0xFFF59E0B),
                                    ),
                                )
                            }
                        }
                    } else {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .defaultMinSize(minHeight = 40.dp)
                                    .clip(CircleShape)
                                    .background(if (state.hasVotedSkip) accent.copy(alpha = 0.18f) else CodaMinimalCardBg)
                                    .border(
                                        0.5.dp,
                                        if (state.hasVotedSkip) accent else CodaMinimalHairline,
                                        CircleShape,
                                    )
                                    .clickable(onClick = onVoteSkip)
                                    .padding(vertical = 9.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    text = "Vote Skip (${state.skipVotes.size}/${state.requiredSkipVotes})",
                                    style = MaterialTheme.typography.labelLarge.copy(
                                        fontWeight = FontWeight.SemiBold,
                                        fontFeatureSettings = "tnum",
                                    ),
                                    color = if (state.hasVotedSkip) accent else CodaMinimalTextPrimary,
                                )
                            }
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .defaultMinSize(minHeight = 40.dp)
                                    .clip(CircleShape)
                                    .background(if (state.hasRequestedAux) accent.copy(alpha = 0.12f) else CodaMinimalCardBg)
                                    .border(0.5.dp, CodaMinimalHairline, CircleShape)
                                    .clickable(enabled = !state.hasRequestedAux, onClick = onRequestPassAux)
                                    .padding(vertical = 9.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    text = if (state.hasRequestedAux) "Requested Host" else "Pass the Aux",
                                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                                    color = if (state.hasRequestedAux) accent else CodaMinimalTextPrimary,
                                )
                            }
                        }
                    }

                    // Minimal Quick Emoji Strip
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        QUICK_REACTION_EMOJIS.forEach { emoji ->
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .defaultMinSize(minHeight = 40.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(CodaMinimalCardBg.copy(alpha = 0.72f))
                                    .clickable { onSendReaction(emoji, "") }
                                    .padding(vertical = 6.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(text = emoji, fontSize = 18.sp)
                            }
                        }
                    }
                }

                ListenTogetherActiveTab.LISTENERS -> {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        if (editingName) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                OutlinedTextField(
                                    value = nameDraft,
                                    onValueChange = { if (it.length <= 24) nameDraft = it },
                                    singleLine = true,
                                    placeholder = { Text("Display name", color = CodaMinimalTextMuted) },
                                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                                    keyboardActions = KeyboardActions(
                                        onDone = {
                                            onSaveDisplayName(nameDraft)
                                            editingName = false
                                        },
                                    ),
                                    shape = RoundedCornerShape(12.dp),
                                    colors = OutlinedTextFieldDefaults.colors(
                                        focusedBorderColor = accent,
                                        unfocusedBorderColor = CodaMinimalHairline,
                                        focusedTextColor = CodaMinimalTextPrimary,
                                        unfocusedTextColor = CodaMinimalTextPrimary,
                                    ),
                                    modifier = Modifier.weight(1f),
                                )
                                Box(
                                    modifier = Modifier
                                        .clip(CircleShape)
                                        .background(accent)
                                        .clickable {
                                            onSaveDisplayName(nameDraft)
                                            editingName = false
                                        }
                                        .padding(horizontal = 14.dp, vertical = 10.dp),
                                ) {
                                    Text(
                                        text = "Save",
                                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                                        color = Color.Black,
                                    )
                                }
                            }
                        }

                        state.peers.forEach { peer ->
                            val isSelf = peer.peerId == state.peerId
                            val labelName = buildString {
                                append(peer.displayName.ifBlank { if (peer.isHost) "Host" else "Listener" })
                                if (isSelf) append(" (You)")
                            }
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(CodaMinimalCardBg.copy(alpha = 0.6f))
                                    .padding(horizontal = 12.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Text(
                                    text = labelName,
                                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                                    color = CodaMinimalTextPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f),
                                )
                                if (peer.isHost) {
                                    Text(
                                        text = "Host",
                                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                                        color = accent,
                                    )
                                }
                                if (isSelf) {
                                    IconButton(
                                        onClick = { editingName = !editingName },
                                        modifier = Modifier.size(30.dp),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.Edit,
                                            contentDescription = "Edit display name",
                                            tint = CodaMinimalTextSecondary,
                                            modifier = Modifier.size(15.dp),
                                        )
                                    }
                                }
                                if (state.role == ListenTogetherRole.HOST && !isSelf && !peer.isHost) {
                                    IconButton(
                                        onClick = { onPassHostToPeer(peer.peerId) },
                                        modifier = Modifier.size(30.dp),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.SwapHoriz,
                                            contentDescription = "Make host",
                                            tint = accent,
                                            modifier = Modifier.size(17.dp),
                                        )
                                    }
                                    IconButton(
                                        onClick = { onKickPeer(peer.peerId) },
                                        modifier = Modifier.size(30.dp),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.Block,
                                            contentDescription = "Kick participant",
                                            tint = CodaPalette.Danger,
                                            modifier = Modifier.size(15.dp),
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                ListenTogetherActiveTab.CHAT -> {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (state.reactions.isNotEmpty()) {
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                state.reactions.takeLast(5).forEach { reaction ->
                                    val timeTag = formatReactionTimestamp(reaction.trackPositionMs)
                                    val line = buildString {
                                        append(reaction.emoji)
                                        append(' ')
                                        append(reaction.displayName)
                                        if (reaction.message.isNotBlank()) {
                                            append(": ")
                                            append(reaction.message)
                                        }
                                        append(" • ")
                                        append(timeTag)
                                    }
                                    Text(
                                        text = line,
                                        style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                                        color = CodaMinimalTextSecondary,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(10.dp))
                                            .background(CodaMinimalCardBg.copy(alpha = 0.55f))
                                            .padding(horizontal = 10.dp, vertical = 6.dp),
                                    )
                                }
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            OutlinedTextField(
                                value = chatDraft,
                                onValueChange = { if (it.length <= 120) chatDraft = it },
                                singleLine = true,
                                placeholder = { Text("Message…", color = CodaMinimalTextMuted) },
                                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                                keyboardActions = KeyboardActions(
                                    onSend = {
                                        val trimmed = chatDraft.trim()
                                        if (trimmed.isNotEmpty()) {
                                            onSendReaction("💬", trimmed)
                                            chatDraft = ""
                                        }
                                    },
                                ),
                                shape = CircleShape,
                                colors = OutlinedTextFieldDefaults.colors(
                                    focusedBorderColor = accent,
                                    unfocusedBorderColor = CodaMinimalHairline,
                                    focusedTextColor = CodaMinimalTextPrimary,
                                    unfocusedTextColor = CodaMinimalTextPrimary,
                                ),
                                modifier = Modifier.weight(1f),
                            )
                            IconButton(
                                onClick = {
                                    val trimmed = chatDraft.trim()
                                    if (trimmed.isNotEmpty()) {
                                        onSendReaction("💬", trimmed)
                                        chatDraft = ""
                                    }
                                },
                                enabled = chatDraft.trim().isNotEmpty(),
                                modifier = Modifier
                                    .size(44.dp)
                                    .clip(CircleShape)
                                    .background(
                                        if (chatDraft.trim().isNotEmpty()) accent else CodaMinimalCardBg,
                                    ),
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Rounded.Send,
                                    contentDescription = "Send reaction message",
                                    tint = if (chatDraft.trim().isNotEmpty()) Color.Black else CodaMinimalTextMuted,
                                    modifier = Modifier.size(18.dp),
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
private fun MinimalSegmentPill(
    label: String,
    selected: Boolean,
    accent: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    subtleFill: Boolean = false,
) {
    val bg = when {
        selected && subtleFill -> Color.White.copy(alpha = 0.12f)
        selected -> accent
        else -> Color.Transparent
    }
    val fg = when {
        selected && subtleFill -> CodaMinimalTextPrimary
        selected -> Color.Black
        else -> CodaMinimalTextSecondary
    }
    Box(
        modifier = modifier
            .clip(CircleShape)
            .background(bg)
            .clickable(onClick = onClick)
            .padding(vertical = 7.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
            color = fg,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun MinimalActionChip(
    label: String,
    highlighted: Boolean,
    accent: Color,
    onClick: () -> Unit,
    accentText: Boolean = false,
) {
    val bg = when {
        highlighted -> accent
        accentText -> accent.copy(alpha = 0.14f)
        else -> Color.White.copy(alpha = 0.07f)
    }
    val fg = when {
        highlighted -> Color.Black
        accentText -> accent
        else -> CodaMinimalTextPrimary
    }
    Box(
        modifier = Modifier
            .clip(CircleShape)
            .background(bg)
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 5.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
            color = fg,
            maxLines = 1,
        )
    }
}

private fun formatReactionTimestamp(positionMs: Long): String {
    val totalSec = (positionMs / 1000L).coerceAtLeast(0L)
    val mins = totalSec / 60L
    val secs = totalSec % 60L
    return "%d:%02d".format(mins, secs)
}

internal fun formatListenTogetherPillLabel(state: ListenTogetherUiState): String = when {
    state.isHostReconnecting -> "Host reconnecting…"
    state.connectionState == ListenTogetherConnectionState.CONNECTING -> "Connecting…"
    state.connectionState == ListenTogetherConnectionState.SYNCING_TRACK -> "Syncing track…"
    state.connectionState == ListenTogetherConnectionState.RECONNECTING -> "Reconnecting…"
    state.connectionState == ListenTogetherConnectionState.ERROR -> "Sync error"
    state.connectionState == ListenTogetherConnectionState.DISCONNECTED -> "Disconnected"
    state.role == ListenTogetherRole.HOST -> {
        if (state.listenerCount > 0) {
            "HOSTING • ${state.listenerCount} listening"
        } else {
            "HOSTING • Live"
        }
    }
    state.allowGuestControl -> "SYNCED • Co-Control"
    else -> "SYNCED"
}
