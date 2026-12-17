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

// Rust Explorer brand palette: graphite surfaces, warm metal and signal-orange accents.
private val ExplorerLight = lightColorScheme(
    primary = Color(0xFFB94F1D),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFFFDCCB),
    onPrimaryContainer = Color(0xFF3E1605),
    secondary = Color(0xFF67564D),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFF0DED3),
    onSecondaryContainer = Color(0xFF241912),
    tertiary = Color(0xFF386C75),
    onTertiary = Color(0xFFFFFFFF),
    background = Color(0xFFF4F2EE),
    onBackground = Color(0xFF1C1B19),
    surface = Color(0xFFFFFEFA),
    onSurface = Color(0xFF1C1B19),
    surfaceVariant = Color(0xFFE9E4DE),
    onSurfaceVariant = Color(0xFF514A44),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFFAF8F4),
    surfaceContainer = Color(0xFFF1EEE8),
    surfaceContainerHigh = Color(0xFFEAE6DF),
    surfaceContainerHighest = Color(0xFFE2DED7),
    outline = Color(0xFF82766D),
    outlineVariant = Color(0xFFD4CCC3),
)

private val ExplorerDark = darkColorScheme(
    primary = Color(0xFFFF8A4C),
    onPrimary = Color(0xFF351200),
    primaryContainer = Color(0xFF71300F),
    onPrimaryContainer = Color(0xFFFFDBCA),
    secondary = Color(0xFFD6B6A2),
    onSecondary = Color(0xFF39291F),
    secondaryContainer = Color(0xFF514034),
    onSecondaryContainer = Color(0xFFF3DED0),
    tertiary = Color(0xFF91C9D2),
    onTertiary = Color(0xFF00363D),
    background = Color(0xFF0B0D0F),
    onBackground = Color(0xFFE8E6E2),
    surface = Color(0xFF111416),
    onSurface = Color(0xFFE8E6E2),
    surfaceVariant = Color(0xFF292D30),
    onSurfaceVariant = Color(0xFFC0B9B2),
    surfaceContainerLowest = Color(0xFF080A0B),
    surfaceContainerLow = Color(0xFF141719),
    surfaceContainer = Color(0xFF191D20),
    surfaceContainerHigh = Color(0xFF202528),
    surfaceContainerHighest = Color(0xFF292E32),
    outline = Color(0xFF8C8178),
    outlineVariant = Color(0xFF3B4145),
)

@Composable
fun FileExplorerTheme(mode: ThemeMode, dynamicColor: Boolean, density: DensityMode, content: @Composable () -> Unit) {
    val dark = when (mode) {
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
        ThemeMode.LIGHT -> false
        else -> true
    }
    val ctx = LocalContext.current
    var scheme = when {
        dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S ->
            if (dark) dynamicDarkColorScheme(ctx) else dynamicLightColorScheme(ctx)
        dark -> ExplorerDark
        else -> ExplorerLight
    }
    if (mode == ThemeMode.AMOLED) {
        scheme = scheme.copy(
            background = Color.Black,
            surface = Color.Black,
            surfaceContainerLowest = Color.Black,
            surfaceContainerLow = Color(0xFF080808),
            surfaceContainer = Color(0xFF0D0D0D),
            surfaceContainerHigh = Color(0xFF141414),
            surfaceContainerHighest = Color(0xFF1A1A1A),
            outlineVariant = Color(0xFF262626),
        )
    }
    CompositionLocalProvider(LocalDensityMode provides density) {
        MaterialTheme(colorScheme = scheme, content = content)
    }
}
