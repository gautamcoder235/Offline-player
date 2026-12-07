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
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Group
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Podcasts
import androidx.compose.material.icons.rounded.QrCode2
import androidx.compose.material.icons.rounded.QrCodeScanner
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.SkipNext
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
import com.coda.player.core.ui.theme.codaGlassCardColor
import com.coda.player.core.ui.theme.codaLiquidGlassSurface
import com.coda.player.core.ui.theme.codaSheetContainerColor
import com.coda.player.viewmodel.PlayerViewModel

private val QUICK_REACTION_EMOJIS = listOf("🔥", "❤️", "👏", "🎵", "🤯")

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
                val link = ListenTogetherCrypto.buildDeepLink(
                    roomCode = code,
                    pin = state.pin,
                    includePin = state.pin.isNotBlank(),
                )
                val shareText = buildString {
                    append("Join my CODA Listen Together session!\n")
                    append("Tap link: $link\n")
                    append("Room Code: $code")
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
    var roomCodeInput by rememberSaveable { mutableStateOf("") }
    var pinInput by rememberSaveable { mutableStateOf("") }
    var nameDraft by rememberSaveable(state.displayName) { mutableStateOf(state.displayName) }
    var chatDraft by rememberSaveable { mutableStateOf("") }
    var copiedFeedback by remember { mutableStateOf(false) }
    var showQrCard by rememberSaveable(state.roomCode) { mutableStateOf(false) }
    var showQrScanner by remember { mutableStateOf(false) }

    LaunchedEffect(prefillRoomCode, prefillPin) {
        if (!prefillRoomCode.isNullOrBlank()) {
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
                    text = "Encrypted real-time sync • Zero signup",
                    style = MaterialTheme.typography.bodySmall,
                    color = CodaMinimalTextSecondary,
                )
            }
            if (state.isActive) {
                ListenTogetherStatusPill(state = state, onClick = {})
            }
        }

        // Participant Display Name
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            OutlinedTextField(
                value = nameDraft,
                onValueChange = { if (it.length <= 24) nameDraft = it },
                singleLine = true,
                label = { Text("Your Display Name (optional)") },
                placeholder = { Text("e.g. Alex", color = CodaMinimalTextMuted) },
                leadingIcon = {
                    Icon(
                        imageVector = Icons.Rounded.Person,
                        contentDescription = null,
                        tint = CodaMinimalTextSecondary,
                        modifier = Modifier.size(18.dp),
                    )
                },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { onSaveDisplayName(nameDraft) }),
                shape = RoundedCornerShape(12.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = accent,
                    unfocusedBorderColor = CodaMinimalHairline,
                    focusedTextColor = CodaMinimalTextPrimary,
                    unfocusedTextColor = CodaMinimalTextPrimary,
                ),
                modifier = Modifier.weight(1f),
            )
            if (nameDraft.trim() != state.displayName.trim()) {
                Box(
                    modifier = Modifier
                        .defaultMinSize(minHeight = 46.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(accent)
                        .clickable { onSaveDisplayName(nameDraft) }
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = "Save",
                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                        color = Color.Black,
                    )
                }
            }
        }

        if (!state.isActive) {
            // Optional Room PIN
            OutlinedTextField(
                value = pinInput,
                onValueChange = { if (it.length <= 16) pinInput = it },
                singleLine = true,
                label = { Text("Optional PIN (extra key lock)") },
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
                    text = "Share a room code, QR code, or link so friends listen in sync on any Wi-Fi or mobile network.",
                    style = MaterialTheme.typography.bodySmall,
                    color = CodaMinimalTextSecondary,
                )
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = 46.dp)
                        .clip(CircleShape)
                        .background(accent)
                        .clickable {
                            if (nameDraft.trim() != state.displayName.trim()) {
                                onSaveDisplayName(nameDraft)
                            }
                            onHostRoom(pinInput.trim())
                        }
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
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "Join a Room",
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = CodaMinimalTextPrimary,
                    )
                    Row(
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(CodaMinimalCardBg)
                            .border(0.5.dp, accent.copy(alpha = 0.45f), CircleShape)
                            .clickable { showQrScanner = true }
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.QrCodeScanner,
                            contentDescription = "Scan room QR code",
                            tint = accent,
                            modifier = Modifier.size(15.dp),
                        )
                        Text(
                            text = "Scan QR",
                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                            color = accent,
                        )
                    }
                }

                OutlinedTextField(
                    value = roomCodeInput,
                    onValueChange = { raw ->
                        roomCodeInput = raw.uppercase().take(32)
                    },
                    singleLine = true,
                    placeholder = { Text("CODA-XXXX-XXXX", color = CodaMinimalTextMuted) },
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
                    shape = RoundedCornerShape(12.dp),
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
                        .background(if (canJoin) CodaMinimalElevatedBg else CodaMinimalSheetBg)
                        .border(
                            0.5.dp,
                            if (canJoin) accent.copy(alpha = 0.55f) else CodaMinimalHairline,
                            CircleShape,
                        )
                        .clickable(enabled = canJoin) {
                            if (nameDraft.trim() != state.displayName.trim()) {
                                onSaveDisplayName(nameDraft)
                            }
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
            // Host Reconnecting Grace Banner
            if (state.role == ListenTogetherRole.GUEST && state.isHostReconnecting) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(Color(0xFFF59E0B).copy(alpha = 0.14f))
                        .border(0.5.dp, Color(0xFFF59E0B).copy(alpha = 0.45f), RoundedCornerShape(12.dp))
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Sync,
                        contentDescription = null,
                        tint = Color(0xFFF59E0B),
                        modifier = Modifier.size(18.dp),
                    )
                    Text(
                        text = "Host switched networks — keeping room alive while waiting for reconnect.",
                        style = MaterialTheme.typography.bodySmall,
                        color = CodaMinimalTextPrimary,
                    )
                }
            }

            // Two-Way Unplayable Track Warning Banner
            val warning = state.trackWarning
            if (warning != null) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(Color(0xFFF59E0B).copy(alpha = 0.14f))
                        .border(0.5.dp, Color(0xFFF59E0B).copy(alpha = 0.45f), RoundedCornerShape(12.dp))
                        .padding(start = 12.dp, top = 8.dp, bottom = 8.dp, end = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.ErrorOutline,
                        contentDescription = null,
                        tint = Color(0xFFF59E0B),
                        modifier = Modifier.size(18.dp),
                    )
                    Text(
                        text = warning.message,
                        style = MaterialTheme.typography.bodySmall,
                        color = CodaMinimalTextPrimary,
                        modifier = Modifier.weight(1f),
                    )
                    IconButton(
                        onClick = onDismissTrackWarning,
                        modifier = Modifier.size(34.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = "Dismiss warning",
                            tint = CodaMinimalTextSecondary,
                            modifier = Modifier.size(16.dp),
                        )
                    }
                }
            }

            // Host Pending "Pass the Aux" Requests
            if (state.role == ListenTogetherRole.HOST && state.pendingAuxRequests.isNotEmpty()) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(accent.copy(alpha = 0.12f))
                        .border(0.5.dp, accent.copy(alpha = 0.45f), RoundedCornerShape(14.dp))
                        .padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = "Pass the Aux Requests",
                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                        color = accent,
                    )
                    state.pendingAuxRequests.forEach { req ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(
                                text = "${req.displayName} asked to host",
                                style = MaterialTheme.typography.bodyMedium,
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
                                        .padding(horizontal = 12.dp, vertical = 6.dp),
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
                                        .padding(horizontal = 10.dp, vertical = 6.dp),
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
            }

            // Room Code, Copy, Share, and QR Invite Card
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(codaGlassCardColor(colors, elevated = true))
                    .border(0.5.dp, accent.copy(alpha = 0.35f), RoundedCornerShape(16.dp))
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = if (state.role == ListenTogetherRole.HOST) "ROOM CODE" else "CONNECTED ROOM",
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 0.9.sp,
                        ),
                        color = CodaMinimalTextMuted,
                    )
                    if (state.isRoomLocked) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Lock,
                                contentDescription = null,
                                tint = Color(0xFFF59E0B),
                                modifier = Modifier.size(13.dp),
                            )
                            Text(
                                text = "Locked",
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                color = Color(0xFFF59E0B),
                            )
                        }
                    }
                }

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
                            onClick = { showQrCard = !showQrCard },
                            modifier = Modifier.size(40.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.QrCode2,
                                contentDescription = if (showQrCard) "Hide QR code" else "Show QR code",
                                tint = if (showQrCard) accent else CodaMinimalTextPrimary,
                                modifier = Modifier.size(20.dp),
                            )
                        }
                        IconButton(
                            onClick = {
                                onCopyCode(state.roomCode)
                                copiedFeedback = true
                            },
                            modifier = Modifier.size(40.dp),
                        ) {
                            Icon(
                                imageVector = if (copiedFeedback) Icons.Rounded.Check else Icons.Rounded.ContentCopy,
                                contentDescription = "Copy room code",
                                tint = if (copiedFeedback) accent else CodaMinimalTextPrimary,
                                modifier = Modifier.size(19.dp),
                            )
                        }
                        IconButton(
                            onClick = { onShareCode(state.roomCode) },
                            modifier = Modifier.size(40.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Share,
                                contentDescription = "Share room link",
                                tint = accent,
                                modifier = Modifier.size(19.dp),
                            )
                        }
                    }
                }

                AnimatedVisibility(visible = showQrCard) {
                    val deepLink = remember(state.roomCode, state.pin) {
                        ListenTogetherCrypto.buildDeepLink(
                            roomCode = state.roomCode,
                            pin = state.pin,
                            includePin = state.pin.isNotBlank(),
                        )
                    }
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 6.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        ListenTogetherQrImage(
                            deepLinkUrl = deepLink,
                            modifier = Modifier.size(168.dp),
                        )
                        Text(
                            text = "Scan to join ($deepLink)",
                            style = MaterialTheme.typography.labelSmall,
                            color = CodaMinimalTextSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }

                val brokerLabel = state.activeBrokerUrl
                    ?.removePrefix("wss://")
                    ?.substringBefore('/')
                    ?.takeIf { it.isNotBlank() }
                val rttLabel = state.rttMs?.let { "$it ms RTT" }
                val metaSummary = buildString {
                    append(state.statusMessage ?: "Encrypted session active")
                    if (rttLabel != null) append(" • $rttLabel")
                    if (brokerLabel != null) append(" • $brokerLabel")
                    if (state.pin.isNotBlank()) append(" • PIN locked")
                }
                Text(
                    text = metaSummary,
                    style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                    color = CodaMinimalTextSecondary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            // Host Settings (Allow Guests to Control + Lock Room) or Guest Action Pills
            if (state.role == ListenTogetherRole.HOST) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .background(codaGlassCardColor(colors, elevated = false))
                        .border(0.5.dp, CodaMinimalHairline, RoundedCornerShape(16.dp))
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Allow Guests to Control",
                                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                                color = CodaMinimalTextPrimary,
                            )
                            Text(
                                text = "Let listeners play, pause, seek, skip & adjust room speed",
                                style = MaterialTheme.typography.bodySmall,
                                color = CodaMinimalTextSecondary,
                            )
                        }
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
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Lock Room",
                                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                                color = CodaMinimalTextPrimary,
                            )
                            Text(
                                text = "Block new listeners from joining",
                                style = MaterialTheme.typography.bodySmall,
                                color = CodaMinimalTextSecondary,
                            )
                        }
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
                // Guest actions: Vote to Skip + Pass the Aux + Permission badge
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .defaultMinSize(minHeight = 42.dp)
                            .clip(CircleShape)
                            .background(if (state.hasVotedSkip) accent.copy(alpha = 0.20f) else CodaMinimalCardBg)
                            .border(
                                0.5.dp,
                                if (state.hasVotedSkip) accent else CodaMinimalHairline,
                                CircleShape,
                            )
                            .clickable(onClick = onVoteSkip)
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.SkipNext,
                            contentDescription = null,
                            tint = if (state.hasVotedSkip) accent else CodaMinimalTextPrimary,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(Modifier.width(5.dp))
                        Text(
                            text = "Vote Skip (${state.skipVotes.size}/${state.requiredSkipVotes})",
                            style = MaterialTheme.typography.labelMedium.copy(
                                fontWeight = FontWeight.SemiBold,
                                fontFeatureSettings = "tnum",
                            ),
                            color = if (state.hasVotedSkip) accent else CodaMinimalTextPrimary,
                            maxLines = 1,
                        )
                    }

                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .defaultMinSize(minHeight = 42.dp)
                            .clip(CircleShape)
                            .background(if (state.hasRequestedAux) accent.copy(alpha = 0.14f) else CodaMinimalCardBg)
                            .border(0.5.dp, CodaMinimalHairline, CircleShape)
                            .clickable(enabled = !state.hasRequestedAux, onClick = onRequestPassAux)
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.SwapHoriz,
                            contentDescription = null,
                            tint = if (state.hasRequestedAux) accent else CodaMinimalTextSecondary,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(Modifier.width(5.dp))
                        Text(
                            text = if (state.hasRequestedAux) "Aux Requested" else "Pass the Aux",
                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                            color = if (state.hasRequestedAux) accent else CodaMinimalTextPrimary,
                            maxLines = 1,
                        )
                    }
                }

                Text(
                    text = if (state.allowGuestControl) {
                        "Guest controls ON • Your play/pause/seek/skip & speed apply to room (EQ & volume stay local)"
                    } else {
                        "Host-only controls • Use Vote Skip, Add to Room Queue, Reactions, or keep your EQ/volume personal"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = CodaMinimalTextSecondary,
                )
            }

            // Listeners / Participants Roster
            if (state.peers.isNotEmpty()) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .background(codaGlassCardColor(colors, elevated = false))
                        .border(0.5.dp, CodaMinimalHairline, RoundedCornerShape(16.dp))
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Group,
                            contentDescription = null,
                            tint = accent,
                            modifier = Modifier.size(16.dp),
                        )
                        Text(
                            text = "Participants (${state.peers.size})",
                            style = MaterialTheme.typography.labelLarge.copy(
                                fontWeight = FontWeight.Bold,
                                fontFeatureSettings = "tnum",
                            ),
                            color = CodaMinimalTextPrimary,
                        )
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
                                .clip(RoundedCornerShape(10.dp))
                                .background(CodaMinimalCardBg.copy(alpha = 0.65f))
                                .padding(horizontal = 10.dp, vertical = 7.dp),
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
                            Text(
                                text = if (peer.isHost) "HOST" else "LISTENER",
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                color = if (peer.isHost) accent else CodaMinimalTextSecondary,
                            )
                            if (state.role == ListenTogetherRole.HOST && !isSelf && !peer.isHost) {
                                IconButton(
                                    onClick = { onPassHostToPeer(peer.peerId) },
                                    modifier = Modifier.size(32.dp),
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
                                    modifier = Modifier.size(32.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Block,
                                        contentDescription = "Kick participant",
                                        tint = CodaPalette.Danger,
                                        modifier = Modifier.size(16.dp),
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Reactions & Quick Chat Card
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(codaGlassCardColor(colors, elevated = false))
                    .border(0.5.dp, CodaMinimalHairline, RoundedCornerShape(16.dp))
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    text = "Reactions & Quick Chat",
                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                    color = CodaMinimalTextPrimary,
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    QUICK_REACTION_EMOJIS.forEach { emoji ->
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .defaultMinSize(minHeight = 38.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(CodaMinimalCardBg)
                                .clickable { onSendReaction(emoji, "") }
                                .padding(vertical = 6.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(text = emoji, fontSize = 18.sp)
                        }
                    }
                }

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
                        placeholder = { Text("Send a quick vibe…", color = CodaMinimalTextMuted) },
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
                        shape = RoundedCornerShape(12.dp),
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
