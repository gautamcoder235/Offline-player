package com.coda.player.core.model

import kotlinx.serialization.Serializable

/**
 * Visual appearance style: Classic Velvet Obsidian vs translucent Vibrant Aura Glass.
 */
@Serializable
enum class ThemeAppearance(val id: String, val label: String) {
    CLASSIC_OBSIDIAN("default", "Classic Obsidian"),
    AURA_GLASS("aura_glass", "Aura Glass"),
}

/**
 * Four curated studio accent presets matching MusicVault's theme tokens.
 */
@Serializable
enum class AccentPreset(
    val id: String,
    val label: String,
    val primaryHex: Long,
    val secondaryHex: Long,
    val hoverHex: Long,
) {
    EMERALD("emerald", "Emerald", 0xFF19E6A0L, 0xFF1DB954L, 0xFF34D399L),
    GOLD("gold", "Champagne Gold", 0xFFE5B869L, 0xFFFDE68AL, 0xFFFDE68AL),
    SLATE("slate", "Slate Silver", 0xFF94A3B8L, 0xFFCBD5E1L, 0xFFCBD5E1L),
    CYAN("cyan", "Electric Cyan", 0xFF00C2FFL, 0xFF00E5FFL, 0xFF38BDF8L),
}

/**
 * Combined appearance & accent configuration stored in DataStore.
 */
@Serializable
data class ThemeConfig(
    val appearance: ThemeAppearance = ThemeAppearance.CLASSIC_OBSIDIAN,
    val accentPreset: AccentPreset = AccentPreset.EMERALD,
    val reduceEffects: Boolean = false,
    val dynamicSongAccent: Boolean = false,
)

/**
 * Smoked-quartz Liquid Glass Play button optical parameters.
 */
@Serializable
data class LiquidGlassSettings(
    val borderRadiusDp: Float = 22f,
    val frostPercent: Float = 2f,
    val blurDp: Float = 0.5f,
    val refraction: Float = 12.5f,
    val bezelDepthDp: Float = 5f,
    val dispersion: Float = 1f,
)
