package com.lokal.music.nativeapp.ui.theme

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lokal.music.nativeapp.model.AccentTheme
import kotlin.math.abs

data class LokalPalette(
    val obsidianBg: Color = Color(0xFF0A0A0F),
    val surfaceCard: Color = Color(0xFF13131B),
    val surfaceElevated: Color = Color(0xFF1A1A26),
    val glassFillTop: Color = Color(0xD91A1A26),
    val glassFillBottom: Color = Color(0xE6101018),
    val cardBorderTop: Color = Color(0x17FFFFFF),
    val cardBorderBottom: Color = Color(0x05FFFFFF),
    val glassBorderTop: Color = Color(0x2EFFFFFF),
    val glassBorderBottom: Color = Color(0x0AFFFFFF),
    val textPrimary: Color = Color(0xFFF6F7FB),
    val textSecondary: Color = Color(0xFF9498AE),
    val textMuted: Color = Color(0xFF63677E),
    val accent: Color = Color(0xFFD4FF00),
    val secondaryAccent: Color = Color(0xFF00F0FF),
    val hiResGold: Color = Color(0xFFFFD166),
    val losslessCyan: Color = Color(0xFF00E5FF),
    val danger: Color = Color(0xFFFF5370),
    val warning: Color = Color(0xFFFFC145),
    val success: Color = Color(0xFF3BF5A4)
)

val LocalLokalPalette = staticCompositionLocalOf { LokalPalette() }

/**
 * Deterministic rich ambient accent color computed from a track/album seed string.
 * Used for radial ambient halos behind the Home hero banner and Now Playing stage.
 */
fun ambientColorForSeed(seed: String?, fallback: Color): Color {
    if (seed.isNullOrBlank()) return fallback
    var hash = 2166136261L
    for (ch in seed) {
        hash = (hash xor ch.code.toLong()) * 16777619L
    }
    val hue = (abs(hash) % 360L).toFloat()
    val sat = 0.72f
    val lightness = 0.54f
    return Color.hsl(hue, sat, lightness)
}

@Composable
fun LokalNativeTheme(
    accentTheme: AccentTheme = AccentTheme.ACID_LIME,
    content: @Composable () -> Unit
) {
    val isOled = accentTheme == AccentTheme.OLED
    val bg = if (isOled) Color(0xFF000000) else Color(0xFF0A0A0F)
    val card = if (isOled) Color(0xFF0B0B10) else Color(0xFF13131B)
    val elevated = if (isOled) Color(0xFF12121A) else Color(0xFF1A1A26)
    val palette = LokalPalette(
        obsidianBg = bg,
        surfaceCard = card,
        surfaceElevated = elevated,
        accent = Color(accentTheme.hex),
        secondaryAccent = Color(accentTheme.secondaryHex)
    )

    val colorScheme = darkColorScheme(
        primary = palette.accent,
        onPrimary = Color(0xFF0A0A0F),
        secondary = palette.secondaryAccent,
        onSecondary = Color(0xFF0A0A0F),
        background = palette.obsidianBg,
        onBackground = palette.textPrimary,
        surface = palette.surfaceCard,
        onSurface = palette.textPrimary,
        surfaceVariant = palette.surfaceElevated,
        onSurfaceVariant = palette.textSecondary,
        error = palette.danger
    )

    val typography = Typography(
        headlineLarge = TextStyle(fontSize = 30.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.7).sp),
        headlineMedium = TextStyle(fontSize = 22.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.4).sp),
        titleLarge = TextStyle(fontSize = 18.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.2).sp),
        titleMedium = TextStyle(fontSize = 15.sp, fontWeight = FontWeight.SemiBold),
        bodyLarge = TextStyle(fontSize = 15.sp, fontWeight = FontWeight.Normal),
        bodyMedium = TextStyle(fontSize = 13.sp, fontWeight = FontWeight.Normal),
        labelMedium = TextStyle(fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.6.sp)
    )

    CompositionLocalProvider(LocalLokalPalette provides palette) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = typography,
            content = content
        )
    }
}

/**
 * Crisp solid Spatial Obsidian content card with subtle 1px top-edge light catch.
 * Keeps text & artwork razor-sharp (never muddy glass-on-glass).
 */
@Composable
fun Modifier.obsidianCard(
    cornerRadius: Dp = 20.dp,
    highlightAccent: Boolean = false,
    accentOverride: Color? = null
): Modifier {
    val palette = LocalLokalPalette.current
    val shape = RoundedCornerShape(cornerRadius)
    val borderColor = accentOverride ?: palette.accent
    val borderBrush = if (highlightAccent) {
        Brush.linearGradient(
            listOf(
                borderColor.copy(alpha = 0.55f),
                palette.secondaryAccent.copy(alpha = 0.18f)
            )
        )
    } else {
        Brush.verticalGradient(
            listOf(
                palette.cardBorderTop,
                palette.cardBorderBottom
            )
        )
    }
    return this
        .clip(shape)
        .background(palette.surfaceCard)
        .border(width = 1.dp, brush = borderBrush, shape = shape)
}

/**
 * Translucent Frosted Liquid Glass surface — reserved strictly for floating chrome:
 * floating pill navigation dock, floating mini-player capsule, and floating action pills.
 */
@Composable
fun Modifier.liquidGlass(
    cornerRadius: Dp = 28.dp,
    highlightColor: Color? = null
): Modifier {
    val palette = LocalLokalPalette.current
    val shape = RoundedCornerShape(cornerRadius)
    val borderBrush = if (highlightColor != null) {
        Brush.verticalGradient(
            listOf(
                highlightColor.copy(alpha = 0.55f),
                Color.White.copy(alpha = 0.08f)
            )
        )
    } else {
        Brush.verticalGradient(
            listOf(
                palette.glassBorderTop,
                palette.glassBorderBottom
            )
        )
    }
    return this
        .clip(shape)
        .background(
            Brush.verticalGradient(
                listOf(
                    palette.glassFillTop,
                    palette.glassFillBottom
                )
            )
        )
        .border(width = 1.dp, brush = borderBrush, shape = shape)
}

@Composable
fun Modifier.obsidianGlassCard(
    cornerRadius: Dp = 20.dp,
    highlightAccent: Boolean = false
): Modifier = obsidianCard(cornerRadius = cornerRadius, highlightAccent = highlightAccent)

val TabularNumStyle = TextStyle(
    fontSize = 12.sp,
    fontWeight = FontWeight.Medium,
    fontFeatureSettings = "tnum"
)
