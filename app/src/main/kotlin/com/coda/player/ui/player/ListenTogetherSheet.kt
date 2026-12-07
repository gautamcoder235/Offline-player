package com.coda.player.ui.player

import android.content.Intent
import android.icu.text.BreakIterator
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items as gridItems
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Backspace
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Keyboard
import androidx.compose.material.icons.rounded.Mood
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material.icons.rounded.Sync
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
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.coda.player.core.model.ListenTogetherConnectionState
import com.coda.player.core.model.ListenTogetherReactionItem
import com.coda.player.core.model.ListenTogetherReactionKind
import com.coda.player.core.model.ListenTogetherRole
import com.coda.player.core.model.ListenTogetherUiState
import com.coda.player.core.online.listentogether.ListenTogetherCrypto
import com.coda.player.core.ui.theme.CodaPalette
import com.coda.player.core.ui.theme.LocalCodaColors
import com.coda.player.core.ui.theme.codaLiquidGlassSurface
import com.coda.player.core.ui.theme.codaSheetContainerColor
import com.coda.player.viewmodel.PlayerViewModel
import com.coda.player.viewmodel.RoomSongSearchResult
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private val QUICK_REACTION_EMOJIS = listOf("🔥", "❤️", "👏", "🎵", "🤯")

private val CHAT_EMOJI_GROUPS: LinkedHashMap<String, List<String>> = linkedMapOf(
    "Vibe" to listOf("🔥", "❤️", "👏", "🎵", "🤯", "💃", "🎧", "✨", "⚡", "🔊", "🎶", "🥳", "🙌", "💯", "🫶", "😎"),
    "Faces" to listOf("😀", "😂", "🥹", "😍", "🤩", "😭", "😤", "🫠", "😮", "🤯", "🫡", "🥳", "😴", "🤔", "😈", "🤠"),
    "Hearts" to listOf("❤️", "🧡", "💛", "💚", "💙", "💜", "🖤", "🤍", "💖", "💘", "💓", "💞", "💕", "💔", "❤️‍🔥", "🫂"),
    "Hands" to listOf("👍", "👎", "👏", "🙌", "🫶", "🙏", "✌️", "🤟", "🤘", "🤙", "💪", "🤝", "🫡", "👌", "👆", "🎉"),
)

private val SENDER_NAME_COLORS = listOf(
    Color(0xFF60A5FA),
    Color(0xFFF59E0B),
    Color(0xFFC084FC),
    Color(0xFF34D399),
    Color(0xFFF472B6),
)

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
    val density = LocalDensity.current

    var activeTab by rememberSaveable { mutableStateOf(ListenTogetherActiveTab.ROOM) }
    var chatHeightDp by remember { mutableStateOf(230f) }
    var isDraggingTopBar by remember { mutableStateOf(false) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = codaSheetContainerColor(colors),
        contentColor = CodaMinimalTextPrimary,
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
        dragHandle = {
            // Dragging top pill UP/DOWN stretches or shrinks the scrolling Chat height directly
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .pointerInput(state.isActive, activeTab) {
                        if (!state.isActive || activeTab != ListenTogetherActiveTab.CHAT) return@pointerInput
                        detectVerticalDragGestures(
                            onDragStart = { isDraggingTopBar = true },
                            onDragEnd = { isDraggingTopBar = false },
                            onDragCancel = { isDraggingTopBar = false },
                        ) { change, dragAmount ->
                            change.consume()
                            val deltaDp = with(density) { (-dragAmount).toDp().value }
                            chatHeightDp = (chatHeightDp + deltaDp).coerceIn(150f, 460f)
                        }
                    }
                    .padding(top = 12.dp, bottom = 6.dp),
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    modifier = Modifier
                        .width(42.dp)
                        .height(4.dp)
                        .clip(CircleShape)
                        .background(
                            if (isDraggingTopBar) colors.accent else Color.White.copy(alpha = 0.28f),
                        ),
                )
            }
        },
    ) {
        ListenTogetherSheetContent(
            state = state,
            activeTab = activeTab,
            onSelectTab = { activeTab = it },
            chatPanelHeight = chatHeightDp.dp,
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
            onSearchRoomSongs = { query -> viewModel.searchRoomSongs(query) },
            onPlayRoomSong = { song -> viewModel.playRoomSong(song) },
            onQueueRoomSong = { song -> viewModel.queueRoomSong(song) },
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
private fun ListenTogetherSheetContent(
    state: ListenTogetherUiState,
    activeTab: ListenTogetherActiveTab,
    onSelectTab: (ListenTogetherActiveTab) -> Unit,
    chatPanelHeight: Dp,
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
    onSearchRoomSongs: suspend (String) -> List<RoomSongSearchResult> = { emptyList() },
    onPlayRoomSong: (RoomSongSearchResult) -> Boolean = { false },
    onQueueRoomSong: (RoomSongSearchResult) -> Boolean = { false },
    onDismissTrackWarning: () -> Unit = {},
    onCopyCode: (String) -> Unit,
    onShareCode: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = LocalCodaColors.current
    val accent = colors.accent
    var setupMode by rememberSaveable { mutableStateOf(ListenTogetherSetupMode.HOST) }
    var roomCodeInput by rememberSaveable { mutableStateOf("") }
    var pinInput by rememberSaveable { mutableStateOf("") }
    var editingName by rememberSaveable { mutableStateOf(false) }
    var nameDraft by rememberSaveable(state.displayName) { mutableStateOf(state.displayName) }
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

    val isChatTab = state.isActive && activeTab == ListenTogetherActiveTab.CHAT
    val rootModifier = modifier
        .fillMaxWidth()
        .navigationBarsPadding()
        .imePadding()
        .let { base ->
            if (isChatTab) base else base.verticalScroll(rememberScrollState())
        }
        .padding(horizontal = 20.dp)
        .padding(bottom = if (isChatTab) 14.dp else 26.dp)

    Column(
        modifier = rootModifier,
        verticalArrangement = Arrangement.spacedBy(10.dp),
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
                        roomCodeInput = raw.uppercase().take(100)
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
            // Compact transient alerts & room code bar (collapsed neatly in Chat tab unless alert active)
            if (state.role == ListenTogetherRole.GUEST && state.isHostReconnecting) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(Color(0xFFF59E0B).copy(alpha = 0.14f))
                        .padding(horizontal = 12.dp, vertical = 8.dp),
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
                        modifier = Modifier.size(30.dp),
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

            // Room Code Bar shown in Room/Listeners tabs cleanly (frees height for Chat)
            if (!isChatTab) {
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
                    onClick = { onSelectTab(ListenTogetherActiveTab.ROOM) },
                    modifier = Modifier.weight(1f),
                )
                MinimalSegmentPill(
                    label = "Listeners (${state.peers.size.coerceAtLeast(1)})",
                    selected = activeTab == ListenTogetherActiveTab.LISTENERS,
                    accent = Color.White,
                    subtleFill = true,
                    onClick = { onSelectTab(ListenTogetherActiveTab.LISTENERS) },
                    modifier = Modifier.weight(1f),
                )
                MinimalSegmentPill(
                    label = "Chat",
                    selected = activeTab == ListenTogetherActiveTab.CHAT,
                    accent = Color.White,
                    subtleFill = true,
                    onClick = { onSelectTab(ListenTogetherActiveTab.CHAT) },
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
                    ListenTogetherWhatsAppChatPanel(
                        state = state,
                        chatHeight = chatPanelHeight,
                        accent = accent,
                        onSendReaction = onSendReaction,
                        onVoteSkip = onVoteSkip,
                        onSearchRoomSongs = onSearchRoomSongs,
                        onPlayRoomSong = onPlayRoomSong,
                        onQueueRoomSong = onQueueRoomSong,
                    )
                }
            }
        }
    }
}

@Composable
private fun ListenTogetherWhatsAppChatPanel(
    state: ListenTogetherUiState,
    chatHeight: Dp,
    accent: Color,
    onSendReaction: (emoji: String, message: String) -> Unit,
    onVoteSkip: () -> Unit,
    onSearchRoomSongs: suspend (String) -> List<RoomSongSearchResult>,
    onPlayRoomSong: (RoomSongSearchResult) -> Boolean,
    onQueueRoomSong: (RoomSongSearchResult) -> Boolean,
) {
    val listState = rememberLazyListState()
    val coroutineScope = rememberCoroutineScope()
    val keyboardController = LocalSoftwareKeyboardController.current
    val focusManager = LocalFocusManager.current
    val inputFocusRequester = remember { FocusRequester() }

    var chatDraft by rememberSaveable { mutableStateOf("") }
    var showEmojiKeyboard by remember { mutableStateOf(false) }
    var activeEmojiCat by remember { mutableStateOf("Vibe") }

    var searchResults by remember { mutableStateOf<List<RoomSongSearchResult>>(emptyList()) }
    var isSearchingSongs by remember { mutableStateOf(false) }

    val slashPlayQuery = remember(chatDraft) {
        val m = Regex("""^/play(?:\s+(.*))?$""", RegexOption.IGNORE_CASE).matchEntire(chatDraft.trimStart())
        m?.groupValues?.getOrNull(1)
    }
    val showCommandHints = remember(chatDraft, slashPlayQuery) {
        chatDraft.trimStart().startsWith("/") && slashPlayQuery == null
    }

    LaunchedEffect(slashPlayQuery) {
        if (slashPlayQuery == null) {
            searchResults = emptyList()
            isSearchingSongs = false
            return@LaunchedEffect
        }
        isSearchingSongs = true
        delay(220L)
        searchResults = onSearchRoomSongs(slashPlayQuery)
        isSearchingSongs = false
    }

    val isNearBottom by remember {
        derivedStateOf {
            val total = state.reactions.size
            if (total == 0) true
            else {
                val lastVisible = listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
                lastVisible >= total - 2
            }
        }
    }

    LaunchedEffect(state.reactions.size) {
        if (state.reactions.isNotEmpty() && isNearBottom) {
            listState.animateScrollToItem(state.reactions.lastIndex)
        }
    }

    val canInstantPlay = state.role == ListenTogetherRole.HOST || state.allowGuestControl

    fun handleSubmitInput() {
        val trimmed = chatDraft.trim()
        if (trimmed.isEmpty()) return
        if (trimmed.equals("/skip", ignoreCase = true)) {
            chatDraft = ""
            onVoteSkip()
            return
        }
        if (slashPlayQuery != null) {
            val firstMatch = searchResults.firstOrNull()
            if (firstMatch != null) {
                val handled = if (canInstantPlay) onPlayRoomSong(firstMatch) else onQueueRoomSong(firstMatch)
                if (handled) chatDraft = ""
            }
            return
        }
        onSendReaction("💬", trimmed)
        chatDraft = ""
    }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        // Scrollable Chat Box (height controlled cleanly by top panel drag bar)
        val effectiveFeedHeight = if (showEmojiKeyboard) {
            (chatHeight - 90.dp).coerceAtLeast(120.dp)
        } else {
            chatHeight
        }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(effectiveFeedHeight)
                .clip(RoundedCornerShape(16.dp))
                .background(Color(0xFF0B0B0F))
                .border(0.5.dp, CodaMinimalHairline, RoundedCornerShape(16.dp)),
        ) {
            if (state.reactions.isEmpty()) {
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = "Say hi, drop emojis, /play <song>, or /skip",
                        style = MaterialTheme.typography.bodySmall,
                        color = CodaMinimalTextMuted,
                    )
                }
            } else {
                LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    itemsIndexed(
                        items = state.reactions,
                        key = { _, item -> item.id },
                    ) { idx, item ->
                        val prev = if (idx > 0) state.reactions[idx - 1] else null
                        ChatTimelineRow(
                            item = item,
                            prevItem = prev,
                            isSelf = item.peerId == state.peerId,
                            accent = accent,
                        )
                    }
                }
            }

            if (!isNearBottom && state.reactions.isNotEmpty()) {
                IconButton(
                    onClick = {
                        coroutineScope.launch {
                            listState.animateScrollToItem(state.reactions.lastIndex)
                        }
                    },
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(8.dp)
                        .size(30.dp)
                        .clip(CircleShape)
                        .background(accent),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.ArrowDownward,
                        contentDescription = "Jump to latest",
                        tint = Color.Black,
                        modifier = Modifier.size(16.dp),
                    )
                }
            }
        }

        // Slash Command Autocomplete Bar (/play | /skip)
        AnimatedVisibility(visible = showCommandHints) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                MinimalActionChip(
                    label = "/play <song>",
                    highlighted = false,
                    accent = accent,
                    accentText = true,
                    onClick = { chatDraft = "/play " },
                )
                MinimalActionChip(
                    label = "/skip (${state.skipVotes.size}/${state.requiredSkipVotes})",
                    highlighted = state.hasVotedSkip,
                    accent = accent,
                    onClick = {
                        chatDraft = ""
                        onVoteSkip()
                    },
                )
            }
        }

        // Live /play Song Search Picker Docked Above Composer
        AnimatedVisibility(visible = slashPlayQuery != null) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(CodaMinimalCardBg)
                    .border(0.5.dp, accent.copy(alpha = 0.3f), RoundedCornerShape(14.dp))
                    .padding(10.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    val headerText = if (slashPlayQuery.isNullOrBlank()) {
                        "Type a song name…"
                    } else {
                        "Results for \"${slashPlayQuery.trim()}\""
                    }
                    Text(
                        text = headerText,
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = CodaMinimalTextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    if (isSearchingSongs) {
                        CircularProgressIndicator(
                            color = accent,
                            strokeWidth = 2.dp,
                            modifier = Modifier.size(14.dp),
                        )
                    } else {
                        IconButton(
                            onClick = { chatDraft = "" },
                            modifier = Modifier.size(24.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = "Close song picker",
                                tint = CodaMinimalTextMuted,
                                modifier = Modifier.size(14.dp),
                            )
                        }
                    }
                }

                if (!isSearchingSongs && searchResults.isEmpty() && !slashPlayQuery.isNullOrBlank()) {
                    Text(
                        text = "No matching songs found",
                        style = MaterialTheme.typography.bodySmall,
                        color = CodaMinimalTextMuted,
                        modifier = Modifier.padding(vertical = 6.dp),
                    )
                } else if (searchResults.isNotEmpty()) {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 172.dp),
                        verticalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        itemsIndexed(
                            items = searchResults,
                            key = { _, item -> item.id },
                        ) { _, song ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(Color(0xFF0E0E13))
                                    .padding(horizontal = 8.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                TrackArtwork(
                                    coverArt = song.coverArt,
                                    title = song.title,
                                    artist = song.artist,
                                    cornerRadius = 6.dp,
                                    iconSize = 14.dp,
                                    modifier = Modifier.size(34.dp),
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = song.title,
                                        style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold),
                                        color = CodaMinimalTextPrimary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        text = "${song.artist} • ${if (song.isLocal) "Local" else "Online"} • ${song.durationStr}",
                                        style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                                        color = CodaMinimalTextSecondary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Box(
                                        modifier = Modifier
                                            .clip(CircleShape)
                                            .background(Color.White.copy(alpha = 0.08f))
                                            .clickable {
                                                if (onQueueRoomSong(song)) chatDraft = ""
                                            }
                                            .padding(horizontal = 9.dp, vertical = 5.dp),
                                    ) {
                                        Text(
                                            text = "+ Queue",
                                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                            color = CodaMinimalTextPrimary,
                                        )
                                    }
                                    Box(
                                        modifier = Modifier
                                            .clip(CircleShape)
                                            .background(if (canInstantPlay) accent else Color.White.copy(alpha = 0.06f))
                                            .clickable {
                                                if (onPlayRoomSong(song)) chatDraft = ""
                                            }
                                            .padding(horizontal = 9.dp, vertical = 5.dp),
                                    ) {
                                        Text(
                                            text = "▶ Play",
                                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                            color = if (canInstantPlay) Color.Black else CodaMinimalTextMuted,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // Docked WhatsApp-Style Composer Row
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            IconButton(
                onClick = {
                    if (showEmojiKeyboard) {
                        showEmojiKeyboard = false
                        inputFocusRequester.requestFocus()
                        keyboardController?.show()
                    } else {
                        keyboardController?.hide()
                        focusManager.clearFocus()
                        showEmojiKeyboard = true
                    }
                },
                modifier = Modifier
                    .size(42.dp)
                    .clip(CircleShape)
                    .background(CodaMinimalCardBg)
                    .border(
                        0.5.dp,
                        if (showEmojiKeyboard) accent else CodaMinimalHairline,
                        CircleShape,
                    ),
            ) {
                Icon(
                    imageVector = if (showEmojiKeyboard) Icons.Rounded.Keyboard else Icons.Rounded.Mood,
                    contentDescription = if (showEmojiKeyboard) "Show keyboard" else "Show emojis",
                    tint = if (showEmojiKeyboard) accent else CodaMinimalTextSecondary,
                    modifier = Modifier.size(20.dp),
                )
            }

            OutlinedTextField(
                value = chatDraft,
                onValueChange = { if (it.length <= 120) chatDraft = it },
                singleLine = true,
                placeholder = {
                    Text(
                        text = "Message, /play song, /skip…",
                        style = MaterialTheme.typography.bodySmall,
                        color = CodaMinimalTextMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                keyboardActions = KeyboardActions(onSend = { handleSubmitInput() }),
                shape = CircleShape,
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = accent,
                    unfocusedBorderColor = CodaMinimalHairline,
                    focusedTextColor = CodaMinimalTextPrimary,
                    unfocusedTextColor = CodaMinimalTextPrimary,
                ),
                modifier = Modifier
                    .weight(1f)
                    .focusRequester(inputFocusRequester)
                    .onFocusChanged { focusState ->
                        if (focusState.isFocused && showEmojiKeyboard) {
                            showEmojiKeyboard = false
                        }
                    },
            )

            IconButton(
                onClick = { handleSubmitInput() },
                enabled = chatDraft.trim().isNotEmpty(),
                modifier = Modifier
                    .size(42.dp)
                    .clip(CircleShape)
                    .background(
                        if (chatDraft.trim().isNotEmpty()) accent else CodaMinimalCardBg,
                    ),
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.Send,
                    contentDescription = "Send",
                    tint = if (chatDraft.trim().isNotEmpty()) Color.Black else CodaMinimalTextMuted,
                    modifier = Modifier.size(18.dp),
                )
            }
        }

        // Expandable WhatsApp-Style Emoji Keyboard
        AnimatedVisibility(visible = showEmojiKeyboard) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(Color(0xFF0C0C10))
                    .border(0.5.dp, CodaMinimalHairline, RoundedCornerShape(16.dp))
                    .padding(10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        CHAT_EMOJI_GROUPS.keys.forEach { cat ->
                            val selected = cat == activeEmojiCat
                            Box(
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .background(if (selected) accent else CodaMinimalCardBg)
                                    .clickable { activeEmojiCat = cat }
                                    .padding(horizontal = 10.dp, vertical = 5.dp),
                            ) {
                                Text(
                                    text = cat,
                                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                    color = if (selected) Color.Black else CodaMinimalTextSecondary,
                                )
                            }
                        }
                    }
                    IconButton(
                        onClick = { chatDraft = removeLastGraphemeCluster(chatDraft) },
                        modifier = Modifier.size(32.dp),
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.Backspace,
                            contentDescription = "Backspace",
                            tint = CodaMinimalTextSecondary,
                            modifier = Modifier.size(16.dp),
                        )
                    }
                }

                val emojis = CHAT_EMOJI_GROUPS[activeEmojiCat].orEmpty()
                LazyVerticalGrid(
                    columns = GridCells.Fixed(8),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(92.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    gridItems(emojis) { emoji ->
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .clickable { chatDraft = (chatDraft + emoji).take(120) }
                                .padding(vertical = 4.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(text = emoji, fontSize = 20.sp)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ChatTimelineRow(
    item: ListenTogetherReactionItem,
    prevItem: ListenTogetherReactionItem?,
    isSelf: Boolean,
    accent: Color,
) {
    if (item.kind != ListenTogetherReactionKind.MESSAGE) {
        val pillBg = when (item.kind) {
            ListenTogetherReactionKind.SYSTEM_JOIN -> accent.copy(alpha = 0.11f)
            ListenTogetherReactionKind.SYSTEM_LEAVE -> CodaPalette.Danger.copy(alpha = 0.11f)
            ListenTogetherReactionKind.SYSTEM_DISCONNECT -> Color(0xFFF59E0B).copy(alpha = 0.13f)
            ListenTogetherReactionKind.SYSTEM_SKIP,
            ListenTogetherReactionKind.SYSTEM_TRACK,
            ListenTogetherReactionKind.MESSAGE,
            -> Color.White.copy(alpha = 0.05f)
        }
        val pillFg = when (item.kind) {
            ListenTogetherReactionKind.SYSTEM_JOIN -> accent
            ListenTogetherReactionKind.SYSTEM_LEAVE -> CodaPalette.Danger
            ListenTogetherReactionKind.SYSTEM_DISCONNECT -> Color(0xFFFBBF24)
            ListenTogetherReactionKind.SYSTEM_SKIP,
            ListenTogetherReactionKind.SYSTEM_TRACK,
            ListenTogetherReactionKind.MESSAGE,
            -> CodaMinimalTextSecondary
        }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 3.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = item.message,
                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium),
                color = pillFg,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .clip(CircleShape)
                    .background(pillBg)
                    .padding(horizontal = 10.dp, vertical = 3.dp),
            )
        }
        return
    }

    val groupedWithPrev = prevItem != null &&
        prevItem.kind == ListenTogetherReactionKind.MESSAGE &&
        prevItem.peerId == item.peerId
    val displayBody = when {
        item.message.isNotBlank() && item.emoji.isNotBlank() && item.emoji != "💬" ->
            "${item.emoji} ${item.message}"
        item.message.isNotBlank() -> item.message
        else -> item.emoji
    }
    val emojiOnly = item.message.isBlank() && item.emoji.isNotBlank()
    val bubbleBg = if (isSelf) accent.copy(alpha = 0.16f) else Color(0xFF1A1A22)
    val bubbleBorder = if (isSelf) accent.copy(alpha = 0.28f) else CodaMinimalHairline
    val bubbleShape = when {
        groupedWithPrev -> RoundedCornerShape(16.dp)
        isSelf -> RoundedCornerShape(topStart = 16.dp, topEnd = 4.dp, bottomStart = 16.dp, bottomEnd = 16.dp)
        else -> RoundedCornerShape(topStart = 4.dp, topEnd = 16.dp, bottomStart = 16.dp, bottomEnd = 16.dp)
    }
    val senderColor = remember(item.peerId) {
        val idx = (item.peerId.hashCode() and 0x7FFFFFFF) % SENDER_NAME_COLORS.size
        SENDER_NAME_COLORS[idx]
    }
    val timeStamp = formatReactionTimestamp(item.trackPositionMs) + if (isSelf) " ✓" else ""

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = if (groupedWithPrev) 0.dp else 4.dp),
        horizontalArrangement = if (isSelf) Arrangement.End else Arrangement.Start,
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = 270.dp)
                .clip(bubbleShape)
                .background(bubbleBg)
                .border(0.5.dp, bubbleBorder, bubbleShape)
                .padding(horizontal = 11.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            if (!isSelf && !groupedWithPrev) {
                Text(
                    text = item.displayName,
                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                    color = senderColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Row(
                verticalAlignment = Alignment.Bottom,
                horizontalArrangement = Arrangement.spacedBy(7.dp),
            ) {
                Text(
                    text = displayBody,
                    style = if (emojiOnly) {
                        MaterialTheme.typography.titleLarge.copy(fontSize = 22.sp)
                    } else {
                        MaterialTheme.typography.bodySmall.copy(lineHeight = 17.sp)
                    },
                    color = CodaMinimalTextPrimary,
                    modifier = Modifier.weight(1f, fill = false),
                )
                Text(
                    text = timeStamp,
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontSize = 10.sp,
                        fontFeatureSettings = "tnum",
                    ),
                    color = CodaMinimalTextSecondary,
                )
            }
        }
    }
}

private fun removeLastGraphemeCluster(text: String): String {
    if (text.isEmpty()) return text
    val iterator = BreakIterator.getCharacterInstance()
    iterator.setText(text)
    val end = iterator.last()
    val start = iterator.previous()
    return if (start != BreakIterator.DONE && start in 0 until end) {
        text.substring(0, start)
    } else {
        text.dropLast(1)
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
