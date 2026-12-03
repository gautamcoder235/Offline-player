package com.coda.player.core.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.coda.player.core.ui.theme.CodaPalette
import com.coda.player.core.ui.theme.LocalCodaColors
import kotlinx.coroutines.delay
import java.util.UUID

@Immutable
data class CodaToastMessage(
    val id: String = UUID.randomUUID().toString(),
    val title: String,
    val subtitle: String = "",
    val coverArt: String? = null,
    val durationMs: Long = 3000L,
)

@Stable
class CodaToastHostState {
    var currentToast by mutableStateOf<CodaToastMessage?>(null)
        private set

    fun show(
        title: String,
        subtitle: String = "",
        coverArt: String? = null,
        durationMs: Long = 3000L,
    ) {
        currentToast = CodaToastMessage(
            title = title,
            subtitle = subtitle,
            coverArt = coverArt,
            durationMs = durationMs,
        )
    }

    fun dismiss() {
        currentToast = null
    }
}

@Composable
fun rememberCodaToastHostState(): CodaToastHostState = remember { CodaToastHostState() }

/**
 * Floating Obsidian glass toast notification with artwork/placeholder thumbnail and
 * shrinking accent progress bar matching `ToastNotification.tsx`.
 */
@Composable
fun CodaToastHost(
    hostState: CodaToastHostState,
    modifier: Modifier = Modifier,
) {
    val toast = hostState.currentToast
    val colors = LocalCodaColors.current

    LaunchedEffect(toast?.id) {
        if (toast != null) {
            delay(toast.durationMs)
            if (hostState.currentToast?.id == toast.id) {
                hostState.dismiss()
            }
        }
    }

    Box(
        modifier = modifier,
        contentAlignment = Alignment.BottomEnd,
    ) {
        AnimatedVisibility(
            visible = toast != null,
            enter = fadeIn(tween(180)) +
                slideInVertically(tween(200)) { it / 2 } +
                scaleIn(initialScale = 0.96f, animationSpec = tween(180)),
            exit = fadeOut(tween(150)) +
                slideOutVertically(tween(150)) { it / 3 } +
                scaleOut(targetScale = 0.96f, animationSpec = tween(150)),
        ) {
            val active = toast ?: return@AnimatedVisibility
            val progress = remember(active.id) { Animatable(1f) }

            LaunchedEffect(active.id) {
                progress.snapTo(1f)
                progress.animateTo(
                    targetValue = 0f,
                    animationSpec = tween(
                        durationMillis = active.durationMs.toInt().coerceAtLeast(300),
                        easing = LinearEasing,
                    ),
                )
            }

            val shape = RoundedCornerShape(CodaPalette.RadiusLg)
            Column(
                modifier = Modifier
                    .widthIn(min = 220.dp, max = 360.dp)
                    .shadow(20.dp, shape, ambientColor = colors.accentGlow)
                    .clip(shape)
                    .background(CodaPalette.BgToast)
                    .border(1.dp, CodaPalette.BorderGlass, shape),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 12.dp, end = 8.dp, top = 10.dp, bottom = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    if (!active.coverArt.isNullOrBlank()) {
                        AsyncImage(
                            model = active.coverArt,
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .size(36.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .border(1.dp, CodaPalette.BorderGlass, RoundedCornerShape(8.dp)),
                        )
                    } else {
                        TrackArtPlaceholder(
                            title = active.title,
                            artist = active.subtitle,
                            modifier = Modifier.size(36.dp),
                            cornerRadius = 8.dp,
                            iconSize = 18.dp,
                            tintOverride = colors.songAccent,
                        )
                    }

                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        Text(
                            text = active.title,
                            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                            color = CodaPalette.TextPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (active.subtitle.isNotBlank()) {
                            Text(
                                text = active.subtitle,
                                style = MaterialTheme.typography.labelSmall,
                                color = CodaPalette.TextSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }

                    IconButton(
                        onClick = { hostState.dismiss() },
                        modifier = Modifier.size(28.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = "Dismiss notification",
                            tint = CodaPalette.TextMuted,
                            modifier = Modifier.size(16.dp),
                        )
                    }
                }

                // Shrinking duration progress bar
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(2.dp)
                        .background(CodaPalette.BorderSubtle),
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(progress.value.coerceIn(0f, 1f))
                            .height(2.dp)
                            .background(colors.songAccent),
                    )
                }
            }
        }
    }
}
