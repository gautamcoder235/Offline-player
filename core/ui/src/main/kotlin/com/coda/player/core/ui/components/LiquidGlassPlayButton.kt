package com.coda.player.core.ui.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.coda.player.core.ui.theme.LocalCodaColors

/**
 * Smoked-quartz Liquid Glass Play/Pause orb button ported from `LiquidGlassPlayButton.tsx`.
 */
@Composable
fun LiquidGlassPlayButton(
    isPlaying: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: Dp = 44.dp,
    bassEnergy: Float = 0f,
    accentOverride: Color? = null,
) {
    val colors = LocalCodaColors.current
    val accent = accentOverride ?: colors.songAccent
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()

    val pressScale by animateFloatAsState(
        targetValue = if (isPressed) 0.90f else 1f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMedium,
        ),
        label = "liquidPlayPressScale",
    )

    val infiniteTransition = rememberInfiniteTransition(label = "liquidCaustic")
    val rimAngle by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 11_000, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "rimOrbit",
    )

    val effectiveBass = if (isPlaying) bassEnergy.coerceIn(0f, 1f) else 0f
    val ringScale = 0.95f + effectiveBass * 0.14f
    val ringAlpha = if (isPlaying) 0.72f + effectiveBass * 0.25f else 0.45f
    val haloAlpha = if (isPlaying) 0.45f + effectiveBass * 0.45f else 0.25f

    Box(
        modifier = modifier
            .size(size + 16.dp)
            .semantics {
                contentDescription = if (isPlaying) "Pause" else "Play"
            },
        contentAlignment = Alignment.Center,
    ) {
        // Soft wide ambient glow behind the orb
        Canvas(modifier = Modifier.size(size + 16.dp)) {
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        accent.copy(alpha = 0.36f * haloAlpha),
                        Color.White.copy(alpha = 0.05f * haloAlpha),
                        Color.Transparent,
                    ),
                    center = center,
                    radius = this.size.minDimension * 0.5f,
                ),
            )
        }

        // Main smoked-quartz refractive orb
        Box(
            modifier = Modifier
                .size(size)
                .scale(pressScale)
                .clip(CircleShape)
                .background(
                    brush = Brush.linearGradient(
                        colors = listOf(
                            Color(0xD612151C),
                            Color(0xEB0B0D12),
                        ),
                        start = Offset.Zero,
                        end = Offset.Infinite,
                    ),
                )
                .border(
                    width = 1.dp,
                    brush = Brush.linearGradient(
                        colors = listOf(
                            Color.White.copy(alpha = 0.60f),
                            Color.White.copy(alpha = 0.12f),
                            Color.White.copy(alpha = 0.04f),
                            Color.White.copy(alpha = 0.26f),
                        ),
                    ),
                    shape = CircleShape,
                )
                .clickable(
                    interactionSource = interactionSource,
                    indication = null,
                    role = Role.Button,
                    onClick = onClick,
                ),
            contentAlignment = Alignment.Center,
        ) {
            // Inside-orb caustic contour ring
            Canvas(modifier = Modifier.size(size - 6.dp)) {
                val r = (this.size.minDimension / 2f) * ringScale
                rotate(degrees = if (isPlaying) rimAngle else 0f) {
                    drawCircle(
                        brush = Brush.sweepGradient(
                            colors = listOf(
                                accent.copy(alpha = 0.50f * ringAlpha),
                                Color.White.copy(alpha = 0.48f * ringAlpha),
                                accent.copy(alpha = 0.18f * ringAlpha),
                                Color.White.copy(alpha = 0.15f * ringAlpha),
                                accent.copy(alpha = 0.50f * ringAlpha),
                            ),
                        ),
                        radius = r,
                        style = Stroke(width = 1.5.dp.toPx()),
                    )
                }
            }

            // Frosted Play / Pause glyph with soft glow echo
            AnimatedContent(
                targetState = isPlaying,
                transitionSpec = {
                    (fadeIn(tween(140, easing = FastOutSlowInEasing)) + scaleIn(initialScale = 0.8f))
                        .togetherWith(
                            fadeOut(tween(120)) + scaleOut(targetScale = 0.8f),
                        )
                },
                label = "playPauseGlyph",
            ) { playing ->
                val icon = if (playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = Color.White.copy(alpha = 0.35f),
                        modifier = Modifier
                            .size(size * 0.48f)
                            .scale(1.08f),
                    )
                    Icon(
                        imageVector = icon,
                        contentDescription = if (playing) "Pause" else "Play",
                        tint = Color.White.copy(alpha = 0.96f),
                        modifier = Modifier.size(size * 0.46f),
                    )
                }
            }
        }
    }
}
