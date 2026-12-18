package com.example.filexplorer.ui.theme

import android.os.Build
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

enum class ThemeMode { SYSTEM, LIGHT, DARK, AMOLED, FROSTED, RUST_TECH }
enum class DensityMode { COMPACT, COMFORTABLE }

val LocalDensityMode = compositionLocalOf { DensityMode.COMFORTABLE }
val LocalIsFrostedSkin = compositionLocalOf { false }
val LocalIsRustTechSkin = compositionLocalOf { false }

object RustTechPalette {
    val Background = Color(0xFF0B0D10)
    val GridLine = Color(0xFF181D24)
    val GridDot = Color(0xFF28303B)
    val CardSurface = Color(0xFF12161C)
    val CardSurfaceElevated = Color(0xFF171C24)
    val CardBorder = Color(0xFF28303C)
    val AccentOrange = Color(0xFFF16631)
    val AccentOrangeGlow = Color(0x33F16631)
    val AccentCyan = Color(0xFF45C4D6)
    val TextPrimary = Color(0xFFF2F4F8)
    val TextSecondary = Color(0xFF8B93A1)
}

object FrostedPalette {
    val AccentOrange = Color(0xFFF16631)
    val AccentOrangeSoft = Color(0xFFFFEDE4)
    val AccentBlue = Color(0xFF626BE2)
    val AccentBlueSoft = Color(0xFFEAEBFF)
    val AccentAmber = Color(0xFFF6B94E)
    val AccentAmberSoft = Color(0xFFFFF4DE)
    val AccentMint = Color(0xFF5CC49A)
    val AccentMintSoft = Color(0xFFE5F7EF)
    val AccentRust = Color(0xFFB75D3B)
    val AccentRustSoft = Color(0xFFF8EAE3)

    val AmbientPeach = Color(0xFFFFD8C2)
    val AmbientLavender = Color(0xFFD5DCF8)
    val BaseBackground = Color(0xFFF6F6FA)

    val GlassSurface = Color(0xD9FFFFFF)
    val GlassSurfaceElevated = Color(0xEEFFFFFF)
    val GlassSurfaceSubtle = Color(0xB8FFFFFF)
    val GlassBorder = Color(0xFFFFFFFF)

    val TextPrimary = Color(0xFF1A1B22)
    val TextSecondary = Color(0xFF6C707D)
}

// Rust Explorer brand palette: graphite surfaces, warm metal and signal-orange accents.
private val ExplorerLight = lightColorScheme(
    primary = Color(0xFFF26430),
    onPrimary = Color(0xFF2B130A),
    primaryContainer = Color(0xFFFFE1D4),
    onPrimaryContainer = Color(0xFF3E1605),
    secondary = Color(0xFF67564D),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFF0DED3),
    onSecondaryContainer = Color(0xFF241912),
    tertiary = Color(0xFF386C75),
    onTertiary = Color(0xFFFFFFFF),
    background = Color(0xFFF6F4F2),
    onBackground = Color(0xFF1C1B19),
    surface = Color(0xFFFFFEFA),
    onSurface = Color(0xFF1C1B19),
    surfaceVariant = Color(0xFFE9E4DE),
    onSurfaceVariant = Color(0xFF514A44),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFFAF8F4),
    surfaceContainer = Color(0xFFF1EEEB),
    surfaceContainerHigh = Color(0xFFECE8E4),
    surfaceContainerHighest = Color(0xFFE5E0DC),
    outline = Color(0xFF82766D),
    outlineVariant = Color(0xFFD4CCC3),
)

private val ExplorerFrosted = lightColorScheme(
    primary = FrostedPalette.AccentOrange,
    onPrimary = Color.White,
    primaryContainer = FrostedPalette.AccentOrangeSoft,
    onPrimaryContainer = Color(0xFF4A1804),
    secondary = FrostedPalette.AccentBlue,
    onSecondary = Color.White,
    secondaryContainer = FrostedPalette.AccentBlueSoft,
    onSecondaryContainer = Color(0xFF1B1E59),
    tertiary = FrostedPalette.AccentMint,
    onTertiary = Color.White,
    tertiaryContainer = FrostedPalette.AccentMintSoft,
    onTertiaryContainer = Color(0xFF0E3D2A),
    background = FrostedPalette.BaseBackground,
    onBackground = FrostedPalette.TextPrimary,
    surface = FrostedPalette.GlassSurface,
    onSurface = FrostedPalette.TextPrimary,
    surfaceVariant = Color(0xFFECEEF6),
    onSurfaceVariant = FrostedPalette.TextSecondary,
    surfaceContainerLowest = FrostedPalette.GlassSurfaceElevated,
    surfaceContainerLow = FrostedPalette.GlassSurface,
    surfaceContainer = FrostedPalette.GlassSurfaceSubtle,
    surfaceContainerHigh = Color(0xFFF0F1F8),
    surfaceContainerHighest = Color(0xFFE8EAF4),
    outline = Color(0xFFC2C6D6),
    outlineVariant = Color(0xFFE4E6F0),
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

private val ExplorerRustTech = darkColorScheme(
    primary = RustTechPalette.AccentOrange,
    onPrimary = Color.White,
    primaryContainer = Color(0xFF3A1A0D),
    onPrimaryContainer = Color(0xFFFFD8C7),
    secondary = RustTechPalette.AccentCyan,
    onSecondary = Color(0xFF002A30),
    secondaryContainer = Color(0xFF142D35),
    onSecondaryContainer = Color(0xFFB6F0F8),
    tertiary = RustTechPalette.AccentCyan,
    onTertiary = Color(0xFF002A30),
    background = RustTechPalette.Background,
    onBackground = RustTechPalette.TextPrimary,
    surface = RustTechPalette.CardSurface,
    onSurface = RustTechPalette.TextPrimary,
    surfaceVariant = RustTechPalette.CardSurfaceElevated,
    onSurfaceVariant = RustTechPalette.TextSecondary,
    surfaceContainerLowest = Color(0xFF080A0C),
    surfaceContainerLow = RustTechPalette.CardSurface,
    surfaceContainer = RustTechPalette.CardSurfaceElevated,
    surfaceContainerHigh = Color(0xFF1E242E),
    surfaceContainerHighest = Color(0xFF252C38),
    outline = Color(0xFF3B4554),
    outlineVariant = RustTechPalette.CardBorder,
)

@Composable
fun FileExplorerTheme(mode: ThemeMode, dynamicColor: Boolean, density: DensityMode, content: @Composable () -> Unit) {
    val isFrosted = mode == ThemeMode.FROSTED
    val isRustTech = mode == ThemeMode.RUST_TECH
    val dark = when (mode) {
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
        ThemeMode.LIGHT, ThemeMode.FROSTED -> false
        else -> true
    }
    val ctx = LocalContext.current
    var scheme = when {
        isFrosted -> ExplorerFrosted
        isRustTech -> ExplorerRustTech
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
    CompositionLocalProvider(
        LocalDensityMode provides density,
        LocalIsFrostedSkin provides isFrosted,
        LocalIsRustTechSkin provides isRustTech,
    ) {
        MaterialTheme(colorScheme = scheme, content = content)
    }
}

/**
 * Ambient background for active skins:
 * - Frosted Glass: warm peach & periwinkle radial mesh gradient
 * - Rust Tech SYS.V2: dark obsidian technical grid with subtle intersection nodes
 */
@Composable
fun FrostedBackground(modifier: Modifier = Modifier, content: @Composable BoxScope.() -> Unit) {
    val isFrosted = LocalIsFrostedSkin.current
    val isRustTech = LocalIsRustTechSkin.current
    if (isRustTech) {
        Box(modifier.fillMaxSize().background(RustTechPalette.Background)) {
            Canvas(Modifier.fillMaxSize()) {
                val step = 32.dp.toPx()
                var x = 0f
                while (x <= size.width) {
                    drawLine(RustTechPalette.GridLine, Offset(x, 0f), Offset(x, size.height), strokeWidth = 1f)
                    x += step
                }
                var y = 0f
                while (y <= size.height) {
                    drawLine(RustTechPalette.GridLine, Offset(0f, y), Offset(size.width, y), strokeWidth = 1f)
                    y += step
                }
                x = step
                while (x < size.width) {
                    y = step
                    while (y < size.height) {
                        drawCircle(RustTechPalette.GridDot, radius = 1.5f, center = Offset(x, y))
                        y += step * 2f
                    }
                    x += step * 2f
                }
            }
            content()
        }
        return
    }
    if (!isFrosted) {
        Box(modifier.fillMaxSize().background(MaterialTheme.colorScheme.background), content = content)
        return
    }
    Box(modifier.fillMaxSize().background(FrostedPalette.BaseBackground)) {
        Canvas(Modifier.fillMaxSize()) {
            drawRect(
                brush = Brush.radialGradient(
                    colors = listOf(FrostedPalette.AmbientPeach.copy(alpha = 0.62f), Color.Transparent),
                    center = Offset(size.width * 0.18f, size.height * 0.22f),
                    radius = size.maxDimension * 0.62f,
                ),
            )
            drawRect(
                brush = Brush.radialGradient(
                    colors = listOf(FrostedPalette.AmbientLavender.copy(alpha = 0.72f), Color.Transparent),
                    center = Offset(size.width * 0.85f, size.height * 0.42f),
                    radius = size.maxDimension * 0.65f,
                ),
            )
            drawRect(
                brush = Brush.radialGradient(
                    colors = listOf(FrostedPalette.AmbientPeach.copy(alpha = 0.45f), Color.Transparent),
                    center = Offset(size.width * 0.30f, size.height * 0.85f),
                    radius = size.maxDimension * 0.55f,
                ),
            )
        }
        content()
    }
}

@Composable
fun FrostedSurface(
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(24.dp),
    color: Color = FrostedPalette.GlassSurface,
    elevation: Dp = 2.dp,
    content: @Composable () -> Unit,
) {
    Surface(
        modifier = modifier,
        shape = shape,
        color = color,
        border = BorderStroke(1.dp, FrostedPalette.GlassBorder.copy(alpha = 0.9f)),
        shadowElevation = elevation,
        content = content,
    )
}
