package com.soroushfathi.walkingcompanion.presentation.theme

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.wear.compose.material3.ColorScheme
import androidx.wear.compose.material3.MaterialTheme

// Walk = green (primary), rest = sky blue (tertiary). The two phases must be tellable apart at a glance.
private val colors = ColorScheme(
    primary = Color(0xFF8EE6A0),
    onPrimary = Color(0xFF00391A),
    primaryContainer = Color(0xFF1F5130),
    onPrimaryContainer = Color(0xFFA9F5B8),
    tertiary = Color(0xFF8FD3FF),
    onTertiary = Color(0xFF00344F),
    tertiaryContainer = Color(0xFF004B70),
    onTertiaryContainer = Color(0xFFCAE6FF),
)

@Composable
fun WalkingCompanionTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = colors, content = content)
}
