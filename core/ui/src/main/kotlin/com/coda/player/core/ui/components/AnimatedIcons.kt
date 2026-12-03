package com.coda.player.core.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.EaseInOut
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.coda.player.core.ui.theme.CodaPalette
import com.coda.player.core.ui.theme.LocalCodaColors
import kotlinx.coroutines.delay

/**
 * Animated heart toggle button with spring pop and 4 radial spark particles,
 * matching `AnimatedHeart.tsx`.
 */
@Composable
fun AnimatedHeart(
    isLiked: Boolean,
    onToggle: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
    size: Dp = 20.dp,
    activeColor: Color = LocalCodaColors.current.accent,
    inactiveColor: Color = CodaPalette.TextSecondary,
) {
    var burstVisible by remember { mutableStateOf(false) }
    var previousLiked by remember { mutableStateOf(isLiked) }

    LaunchedEffect(isLiked) {
        if (isLiked && !previousLiked) {
            burstVisible = true
            delay(380)
            burstVisible = false
        }
        previousLiked = isLiked
    }

    val tint by animateColorAsState(
        targetValue = if (isLiked) activeColor else inactiveColor,
        animationSpec = tween(180),
        label = "heartTint",
    )

    val popScale by animateFloatAsState(
        targetValue = if (burstVisible) 1.26f else 1f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMediumLow,
        ),
        label = "heartScale",
    )

    val sparkAlpha by animateFloatAsState(
        targetValue = if (burstVisible) 1f else 0f,
        animationSpec = tween(220),
        label = "heartSparks",
    )

    val baseModifier = if (onToggle != null) {
        modifier.clickable(
            interactionSource = remember { MutableInteractionSource() },
            indication = null,
            role = Role.Checkbox,
            onClick = onToggle,
        )
    } else {
        modifier
    }

    Box(
        modifier = baseModifier.size(size + 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        if (sparkAlpha > 0.01f) {
            Canvas(modifier = Modifier.size(size + 8.dp)) {
                val r = 1.6.dp.toPx()
                val pad = 3.dp.toPx()
                val color = activeColor.copy(alpha = sparkAlpha)
                drawCircle(color, radius = r, center = Offset(this.size.width - pad, pad))
                drawCircle(color, radius = r, center = Offset(this.size.width - pad, this.size.height - pad))
                drawCircle(color, radius = r, center = Offset(pad, this.size.height - pad))
                drawCircle(color, radius = r, center = Offset(pad, pad))
            }
        }

        Icon(
            imageVector = if (isLiked) Icons.Rounded.Favorite else Icons.Outlined.FavoriteBorder,
            contentDescription = if (isLiked) "Unlike" else "Like",
            tint = tint,
            modifier = Modifier
                .size(size)
                .scale(popScale),
        )
    }
}

/**
 * Three staggered oscillating vertical bars for active playing rows and sidebar items,
 * matching `.animate-eq-bar-1/2/3` in `App.css`.
 */
@Composable
fun AnimatedEqualizerBars(
    isPlaying: Boolean,
    modifier: Modifier = Modifier,
    barColor: Color = LocalCodaColors.current.songAccent,
    barWidth: Dp = 2.5.dp,
    height: Dp = 14.dp,
) {
    val transition = rememberInfiniteTransition(label = "eqBars")
    val bar1 by transition.animateFloat(
        initialValue = 0.25f,
        targetValue = 1.0f,
        animationSpec = infiniteRepeatable(
            animation = tween(425, easing = EaseInOut),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "bar1",
    )
    val bar2 by transition.animateFloat(
        initialValue = 1.0f,
        targetValue = 0.30f,
        animationSpec = infiniteRepeatable(
            animation = tween(325, easing = EaseInOut),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "bar2",
    )
    val bar3 by transition.animateFloat(
        initialValue = 0.45f,
        targetValue = 0.95f,
        animationSpec = infiniteRepeatable(
            animation = tween(390, easing = EaseInOut),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "bar3",
    )

    val fractions = if (isPlaying) {
        listOf(bar1, bar2, bar3)
    } else {
        listOf(0.35f, 0.55f, 0.40f)
    }

    Row(
        modifier = modifier.height(height),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
        verticalAlignment = Alignment.Bottom,
    ) {
        fractions.forEach { frac ->
            Canvas(
                modifier = Modifier
                    .width(barWidth)
                    .height(height),
            ) {
                val barHeight = size.height * frac.coerceIn(0.2f, 1f)
                drawRoundRect(
                    color = barColor,
                    topLeft = Offset(0f, size.height - barHeight),
                    size = Size(size.width, barHeight),
                    cornerRadius = CornerRadius(size.width / 2f, size.width / 2f),
                )
            }
        }
    }
}

/**
 * 3-track equalizer fader icon matching `AnimatedEqualizer.tsx`.
 */
@Composable
fun AnimatedEqualizerFaderIcon(
    modifier: Modifier = Modifier,
    size: Dp = 20.dp,
    tint: Color = CodaPalette.TextSecondary,
) {
    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val trackStroke = 1.3.dp.toPx()
        val knobStroke = 2.4.dp.toPx()
        val xPositions = listOf(w * 0.20f, w * 0.50f, w * 0.80f)
        val knobY = listOf(h * 0.58f, h * 0.34f, h * 0.66f)
        val halfKnob = w * 0.11f

        xPositions.forEachIndexed { idx, x ->
            drawLine(
                color = tint.copy(alpha = 0.38f),
                start = Offset(x, h * 0.14f),
                end = Offset(x, h * 0.86f),
                strokeWidth = trackStroke,
                cap = StrokeCap.Round,
            )
            val y = knobY[idx]
            drawLine(
                color = tint,
                start = Offset(x - halfKnob, y),
                end = Offset(x + halfKnob, y),
                strokeWidth = knobStroke,
                cap = StrokeCap.Round,
            )
        }
    }
}
