package com.lmline.app

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

/**
 * Central brand palette for LM Line.
 * Keep screen-level colors out of individual composables where practical.
 */
object LMLinePalette {
    val primary = Color(0xFF1463D8)
    val accent = Color(0xFF2F9BFF)
    val midnight = Color(0xFF071A35)
    val canvas = Color(0xFFF5F8FE)
    val surface = Color(0xFFFFFFFF)
    val surfaceVariant = Color(0xFFEAF1FC)
    val textPrimary = Color(0xFF17243A)
    val textSecondary = Color(0xFF64748B)
    val outgoingBubble = Color(0xFFDCEBFF)
    val divider = Color(0xFFD8E2F0)
}

private val LMLineLightColorScheme = lightColorScheme(
    primary = LMLinePalette.primary,
    onPrimary = Color.White,
    secondary = LMLinePalette.accent,
    onSecondary = Color.White,
    background = LMLinePalette.canvas,
    onBackground = LMLinePalette.textPrimary,
    surface = LMLinePalette.surface,
    onSurface = LMLinePalette.textPrimary,
    surfaceVariant = LMLinePalette.surfaceVariant,
    onSurfaceVariant = LMLinePalette.textSecondary,
    outline = LMLinePalette.divider
)

@Composable
fun LMLineTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = LMLineLightColorScheme,
        content = content
    )
}
