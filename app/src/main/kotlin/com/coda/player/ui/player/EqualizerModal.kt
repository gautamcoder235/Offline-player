package com.coda.player.ui.player

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.coda.player.core.model.EqualizerPreset
import com.coda.player.core.model.EqualizerState
import com.coda.player.core.ui.theme.CodaPalette
import com.coda.player.core.ui.theme.LocalCodaColors
import com.coda.player.core.ui.theme.codaGlassCardColor
import com.coda.player.core.ui.theme.codaLiquidGlassSurface
import com.coda.player.core.ui.theme.codaSheetContainerColor
import com.coda.player.viewmodel.PlayerViewModel
import kotlin.math.max
import kotlin.math.min
import kotlin.math.round

private data class EqBandUiMeta(
    val freq: String,
    val label: String,
)

private val EQ_BAND_META = listOf(
    EqBandUiMeta("60Hz", "Sub"),
    EqBandUiMeta("250Hz", "Bass"),
    EqBandUiMeta("1kHz", "Mid"),
    EqBandUiMeta("4kHz", "High"),
    EqBandUiMeta("14kHz", "Air"),
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EqualizerModal(
    isOpen: Boolean,
    onDismiss: () -> Unit,
    viewModel: PlayerViewModel = hiltViewModel(),
) {
    if (!isOpen) return
    val equalizerState by viewModel.equalizerState.collectAsStateWithLifecycle()
    val colors = LocalCodaColors.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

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
        EqualizerModalContent(
            equalizerState = equalizerState,
            onBandGainChange = { bandIdx, gainDb ->
                viewModel.setEqualizerBandGain(bandIdx, gainDb)
            },
            onSelectPreset = { preset ->
                viewModel.selectEqualizerPreset(preset)
            },
            onSetEnabled = { enabled ->
                viewModel.setEqualizerEnabled(enabled)
            },
            onReset = {
                viewModel.resetEqualizer()
            },
            onDismiss = onDismiss,
        )
    }
}

@Suppress("UNUSED_PARAMETER")
@Composable
fun EqualizerModalContent(
    equalizerState: EqualizerState,
    onBandGainChange: (Int, Float) -> Unit,
    onSelectPreset: (EqualizerPreset) -> Unit,
    onSetEnabled: (Boolean) -> Unit,
    onReset: () -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = LocalCodaColors.current
    val gains = remember(equalizerState.bandGainsDb) {
        List(5) { idx -> equalizerState.bandGainsDb.getOrElse(idx) { 0f } }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp)
            .padding(bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        // Minimal Sheet Header
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Equalizer",
                    style = MaterialTheme.typography.titleLarge.copy(
                        fontSize = 20.sp,
                        fontWeight = FontWeight.Bold,
                    ),
                    color = CodaMinimalTextPrimary,
                )
                Text(
                    text = if (equalizerState.enabled) equalizerState.preset.displayName else "Bypassed",
                    style = MaterialTheme.typography.bodyMedium,
                    color = CodaMinimalTextSecondary,
                )
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(
                    modifier = Modifier
                        .defaultMinSize(minHeight = 36.dp)
                        .codaLiquidGlassSurface(
                            shape = CircleShape,
                            elevated = true,
                            enableRefraction = false,
                        )
                        .clickable(onClick = onReset)
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Refresh,
                        contentDescription = "Reset Equalizer",
                        tint = CodaMinimalTextPrimary,
                        modifier = Modifier.size(15.dp),
                    )
                    Text(
                        text = "Reset",
                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                        color = CodaMinimalTextPrimary,
                    )
                }

                Switch(
                    checked = equalizerState.enabled,
                    onCheckedChange = onSetEnabled,
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = Color.Black,
                        checkedTrackColor = colors.accent,
                        uncheckedThumbColor = CodaMinimalTextSecondary,
                        uncheckedTrackColor = CodaMinimalCardBg,
                    ),
                )
            }
        }

        // Smooth 5-Band Response Curve
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .codaLiquidGlassSurface(
                    shape = RoundedCornerShape(16.dp),
                    elevated = false,
                    enableRefraction = false,
                )
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "20 Hz",
                    style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                    color = CodaMinimalTextMuted,
                )
                Text(
                    text = "RESPONSE CURVE",
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontWeight = FontWeight.SemiBold,
                        letterSpacing = 0.8.sp,
                    ),
                    color = CodaMinimalTextSecondary,
                )
                Text(
                    text = "20 kHz",
                    style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                    color = CodaMinimalTextMuted,
                )
            }

            EqualizerSplineCurveCanvas(
                gains = gains,
                enabled = equalizerState.enabled,
                accent = colors.accent,
                accentHover = colors.accentHover,
            )
        }

        // 5 Vertical Faders (double-tap resets band to 0 dB)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .codaLiquidGlassSurface(
                    shape = RoundedCornerShape(16.dp),
                    elevated = false,
                    enableRefraction = false,
                )
                .padding(horizontal = 8.dp, vertical = 14.dp),
            horizontalArrangement = Arrangement.SpaceEvenly,
        ) {
            EQ_BAND_META.forEachIndexed { idx, meta ->
                EqualizerBandFader(
                    bandKey = idx,
                    meta = meta,
                    gainDb = gains[idx],
                    accent = colors.accent,
                    onGainChange = { newGain -> onBandGainChange(idx, newGain) },
                    modifier = Modifier.weight(1f),
                )
            }
        }

        // Horizontal Preset Chips
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "PRESETS",
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontWeight = FontWeight.SemiBold,
                        letterSpacing = 0.8.sp,
                    ),
                    color = CodaMinimalTextSecondary,
                )
                Text(
                    text = "Double-tap fader to reset",
                    style = MaterialTheme.typography.labelSmall,
                    color = CodaMinimalTextMuted,
                )
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                EqualizerPreset.entries.forEach { preset ->
                    val isActive = equalizerState.preset == preset
                    val presetModifier = if (isActive) {
                        Modifier
                            .defaultMinSize(minHeight = 36.dp)
                            .clip(CircleShape)
                            .background(colors.accent)
                            .border(0.5.dp, colors.accent, CircleShape)
                    } else {
                        Modifier
                            .defaultMinSize(minHeight = 36.dp)
                            .codaLiquidGlassSurface(
                                shape = CircleShape,
                                elevated = true,
                                enableRefraction = false,
                            )
                    }
                    Box(
                        modifier = presetModifier
                            .clickable { onSelectPreset(preset) }
                            .padding(horizontal = 14.dp, vertical = 8.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = preset.displayName,
                            style = MaterialTheme.typography.labelLarge.copy(
                                fontWeight = if (isActive) FontWeight.Bold else FontWeight.Medium,
                            ),
                            color = if (isActive) Color.Black else CodaMinimalTextSecondary,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun EqualizerSplineCurveCanvas(
    gains: List<Float>,
    enabled: Boolean,
    accent: Color,
    accentHover: Color,
) {
    val dashEffect = remember { PathEffect.dashPathEffect(floatArrayOf(6f, 6f), 0f) }
    val curvePath = remember { Path() }
    val areaPath = remember { Path() }

    Canvas(
        modifier = Modifier
            .fillMaxWidth()
            .height(108.dp),
    ) {
        val w = size.width
        val h = size.height
        val centerY = h * 0.5f
        val maxDeviationY = h * 0.37f

        fun dbToY(db: Float): Float {
            val clamped = db.coerceIn(-12f, 12f)
            return centerY - (clamped / 12f) * maxDeviationY
        }

        for (db in floatArrayOf(12f, 6f, -6f, -12f)) {
            val y = dbToY(db)
            drawLine(
                color = Color.White.copy(alpha = 0.05f),
                start = Offset(0f, y),
                end = Offset(w, y),
                strokeWidth = 1.dp.toPx(),
                pathEffect = dashEffect,
            )
        }

        // 0 dB baseline
        drawLine(
            color = Color.White.copy(alpha = 0.14f),
            start = Offset(0f, centerY),
            end = Offset(w, centerY),
            strokeWidth = 1.dp.toPx(),
        )

        val bandXs = FloatArray(5) { idx -> w * ((idx + 0.5f) / 5f) }
        for (x in bandXs) {
            drawLine(
                color = Color.White.copy(alpha = 0.04f),
                start = Offset(x, 6f),
                end = Offset(x, h - 6f),
                strokeWidth = 1.dp.toPx(),
            )
        }

        val ptsX = floatArrayOf(0f, bandXs[0], bandXs[1], bandXs[2], bandXs[3], bandXs[4], w)
        val ptsY = floatArrayOf(
            dbToY(gains[0] * 0.7f),
            dbToY(gains[0]),
            dbToY(gains[1]),
            dbToY(gains[2]),
            dbToY(gains[3]),
            dbToY(gains[4]),
            dbToY(gains[4] * 0.7f),
        )

        curvePath.rewind()
        curvePath.moveTo(ptsX[0], ptsY[0])
        for (i in 0 until ptsX.size - 1) {
            val p0i = max(0, i - 1)
            val p3i = min(ptsX.size - 1, i + 2)
            val cp1x = ptsX[i] + (ptsX[i + 1] - ptsX[p0i]) / 6f
            val cp1y = ptsY[i] + (ptsY[i + 1] - ptsY[p0i]) / 6f
            val cp2x = ptsX[i + 1] - (ptsX[p3i] - ptsX[i]) / 6f
            val cp2y = ptsY[i + 1] - (ptsY[p3i] - ptsY[i]) / 6f
            curvePath.cubicTo(cp1x, cp1y, cp2x, cp2y, ptsX[i + 1], ptsY[i + 1])
        }

        areaPath.rewind()
        areaPath.addPath(curvePath)
        areaPath.lineTo(w, centerY)
        areaPath.lineTo(0f, centerY)
        areaPath.close()

        val effectiveAlpha = if (enabled) 1f else 0.4f
        drawPath(
            path = areaPath,
            brush = Brush.verticalGradient(
                colors = listOf(
                    accent.copy(alpha = 0.24f * effectiveAlpha),
                    accent.copy(alpha = 0.06f * effectiveAlpha),
                    Color.Transparent,
                ),
            ),
        )

        drawPath(
            path = curvePath,
            brush = Brush.horizontalGradient(listOf(accent, accentHover, accent)),
            alpha = effectiveAlpha,
            style = Stroke(width = 2.5.dp.toPx(), cap = StrokeCap.Round),
        )

        for (idx in 0 until 5) {
            val x = bandXs[idx]
            val gain = gains[idx]
            val cy = dbToY(gain)
            val nodeColor = when {
                gain > 0f -> accent
                gain < 0f -> CodaPalette.Danger
                else -> CodaMinimalTextMuted
            }
            val coreColor = when {
                gain > 0f -> accent
                gain < 0f -> CodaPalette.Danger
                else -> CodaMinimalTextPrimary
            }
            drawCircle(
                color = nodeColor.copy(alpha = (if (gain != 0f) 0.30f else 0.14f) * effectiveAlpha),
                radius = if (gain != 0f) 8.dp.toPx() else 5.dp.toPx(),
                center = Offset(x, cy),
            )
            drawCircle(
                color = coreColor.copy(alpha = effectiveAlpha),
                radius = 4.dp.toPx(),
                center = Offset(x, cy),
            )
        }
    }
}

@Composable
private fun EqualizerBandFader(
    bandKey: Int,
    meta: EqBandUiMeta,
    gainDb: Float,
    accent: Color,
    onGainChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
) {
    val isBoost = gainDb > 0f
    val isCut = gainDb < 0f
    val badgeColor = when {
        isBoost -> accent
        isCut -> CodaPalette.Danger
        else -> CodaMinimalTextSecondary
    }

    val faderHeight = 132.dp
    val density = LocalDensity.current
    val faderHeightPx = with(density) { faderHeight.toPx() }
    val thumbHeightPx = with(density) { 18.dp.toPx() }
    var trackHeightPx by remember { mutableFloatStateOf(faderHeightPx) }

    fun yToSnappedDb(yPx: Float): Float {
        val ratio = (yPx / trackHeightPx.coerceAtLeast(1f)).coerceIn(0f, 1f)
        val rawDb = 12f - ratio * 24f
        return (round(rawDb * 2f) / 2f).coerceIn(-12f, 12f)
    }

    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        val formatted = if (gainDb > 0f) "+${"%.1f".format(gainDb)}" else "%.1f".format(gainDb)
        Text(
            text = "${formatted}dB",
            fontSize = 10.sp,
            fontWeight = FontWeight.SemiBold,
            style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
            color = badgeColor,
            maxLines = 1,
            softWrap = false,
        )

        Box(
            modifier = Modifier
                .width(44.dp)
                .height(faderHeight)
                .pointerInput(bandKey) {
                    detectTapGestures(
                        onDoubleTap = { onGainChange(0f) },
                        onTap = { offset -> onGainChange(yToSnappedDb(offset.y)) },
                    )
                }
                .pointerInput(bandKey) {
                    detectVerticalDragGestures { change, _ ->
                        change.consume()
                        onGainChange(yToSnappedDb(change.position.y))
                    }
                },
            contentAlignment = Alignment.TopCenter,
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                trackHeightPx = size.height
                val slotW = 6.dp.toPx()
                val slotLeft = (size.width - slotW) / 2f
                val midY = size.height / 2f

                drawRoundRect(
                    color = Color.White.copy(alpha = 0.08f),
                    topLeft = Offset(slotLeft, 0f),
                    size = Size(slotW, size.height),
                    cornerRadius = CornerRadius(slotW / 2f, slotW / 2f),
                )

                drawLine(
                    color = Color.White.copy(alpha = 0.25f),
                    start = Offset(slotLeft - 3.dp.toPx(), midY),
                    end = Offset(slotLeft + slotW + 3.dp.toPx(), midY),
                    strokeWidth = 1.5.dp.toPx(),
                )

                if (isBoost) {
                    val fillH = (gainDb / 12f) * midY
                    drawRoundRect(
                        color = accent,
                        topLeft = Offset(slotLeft, midY - fillH),
                        size = Size(slotW, fillH),
                        cornerRadius = CornerRadius(slotW / 2f, slotW / 2f),
                    )
                } else if (isCut) {
                    val fillH = (-gainDb / 12f) * midY
                    drawRoundRect(
                        color = CodaPalette.Danger,
                        topLeft = Offset(slotLeft, midY),
                        size = Size(slotW, fillH),
                        cornerRadius = CornerRadius(slotW / 2f, slotW / 2f),
                    )
                }
            }

            val thumbFraction = ((12f - gainDb.coerceIn(-12f, 12f)) / 24f).coerceIn(0f, 1f)
            val thumbY = (thumbFraction * (faderHeightPx - thumbHeightPx)).toInt()

            Box(
                modifier = Modifier
                    .offset { IntOffset(0, thumbY) }
                    .size(width = 24.dp, height = 18.dp)
                    .clip(CircleShape)
                    .background(CodaMinimalElevatedBg)
                    .border(
                        width = 1.5.dp,
                        color = when {
                            isBoost -> accent
                            isCut -> CodaPalette.Danger
                            else -> Color.White.copy(alpha = 0.55f)
                        },
                        shape = CircleShape,
                    ),
            )
        }

        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                text = meta.freq,
                style = MaterialTheme.typography.labelLarge.copy(
                    fontWeight = FontWeight.Bold,
                    fontFeatureSettings = "tnum",
                ),
                color = CodaMinimalTextPrimary,
                textAlign = TextAlign.Center,
            )
            Text(
                text = meta.label,
                fontSize = 10.sp,
                fontWeight = FontWeight.Medium,
                color = CodaMinimalTextMuted,
                textAlign = TextAlign.Center,
            )
        }
    }
}
