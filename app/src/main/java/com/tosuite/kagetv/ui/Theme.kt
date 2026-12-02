package com.tosuite.kagetv.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

object KageColors {
    val Bg = Color(0xFF1A1B26)
    val Surface = Color(0xFF24283B)
    val SurfaceAlt = Color(0xFF1F2335)
    val Border = Color(0xFF3B4261)
    val Primary = Color(0xFF7AA2F7)
    val Focus = Color(0xFF9ECE6A)
    val Accent = Color(0xFF7DCFFF)
    val Rating = Color(0xFFE0AF68)
    val Error = Color(0xFFF7768E)
    val Text = Color(0xFFC0CAF5)
    val TextDim = Color(0xFF737AA2)
    val OnFocus = Color(0xFF1A1B26)
}

private val KageDarkScheme = darkColorScheme(
    primary = KageColors.Primary,
    secondary = KageColors.Focus,
    background = KageColors.Bg,
    surface = KageColors.Surface,
    error = KageColors.Error,
    onPrimary = KageColors.OnFocus,
    onBackground = KageColors.Text,
    onSurface = KageColors.Text
)

@Composable
fun KageTvTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = KageDarkScheme,
        content = content
    )
}
