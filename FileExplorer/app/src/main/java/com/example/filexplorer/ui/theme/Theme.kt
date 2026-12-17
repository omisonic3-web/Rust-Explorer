package com.example.filexplorer.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext

enum class ThemeMode { SYSTEM, LIGHT, DARK, AMOLED }
enum class DensityMode { COMPACT, COMFORTABLE }

val LocalDensityMode = compositionLocalOf { DensityMode.COMFORTABLE }

private val FallbackLight = lightColorScheme(primary = Color(0xFF3F5F90), secondary = Color(0xFF565F71), tertiary = Color(0xFF6F5675))
private val FallbackDark = darkColorScheme(primary = Color(0xFFAAC7FF), secondary = Color(0xFFBEC6DC), tertiary = Color(0xFFDDBCE0))

@Composable
fun FileExplorerTheme(mode: ThemeMode, dynamicColor: Boolean, density: DensityMode, content: @Composable () -> Unit) {
    val dark = when (mode) { ThemeMode.SYSTEM -> isSystemInDarkTheme(); ThemeMode.LIGHT -> false; else -> true }
    val ctx = LocalContext.current
    var scheme = when {
        dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S ->
            if (dark) dynamicDarkColorScheme(ctx) else dynamicLightColorScheme(ctx)
        dark -> FallbackDark
        else -> FallbackLight
    }
    if (mode == ThemeMode.AMOLED) {
        scheme = scheme.copy(
            background = Color.Black, surface = Color.Black,
            surfaceContainerLowest = Color.Black, surfaceContainerLow = Color(0xFF080808),
            surfaceContainer = Color(0xFF0D0D0D), surfaceContainerHigh = Color(0xFF141414), surfaceContainerHighest = Color(0xFF1A1A1A),
            outlineVariant = Color(0xFF262626),   // hairline dividers
        )
    }
    CompositionLocalProvider(LocalDensityMode provides density) {
        MaterialTheme(colorScheme = scheme, content = content)
    }
}
