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

data class LokalPalette(
    val obsidianBg: Color = Color(0xFF0D0D12),
    val surfaceElevated: Color = Color(0xFF15151E),
    val glassFill: Color = Color(0xCC181824),
    val glassBorderTop: Color = Color(0x33FFFFFF),
    val glassBorderBottom: Color = Color(0x0DFFFFFF),
    val textPrimary: Color = Color(0xFFF5F6FA),
    val textSecondary: Color = Color(0xFF989BB0),
    val accent: Color = Color(0xFFD4FF00),
    val secondaryAccent: Color = Color(0xFF00F0FF),
    val danger: Color = Color(0xFFFF5370),
    val warning: Color = Color(0xFFFFC145),
    val success: Color = Color(0xFF3BF5A4)
)

val LocalLokalPalette = staticCompositionLocalOf { LokalPalette() }

@Composable
fun LokalNativeTheme(
    accentTheme: AccentTheme = AccentTheme.ACID_LIME,
    content: @Composable () -> Unit
) {
    val bg = if (accentTheme == AccentTheme.OLED) Color(0xFF000000) else Color(0xFF0D0D12)
    val palette = LokalPalette(
        obsidianBg = bg,
        accent = Color(accentTheme.hex),
        secondaryAccent = Color(accentTheme.secondaryHex)
    )

    val colorScheme = darkColorScheme(
        primary = palette.accent,
        onPrimary = Color(0xFF0D0D12),
        secondary = palette.secondaryAccent,
        onSecondary = Color(0xFF0D0D12),
        background = palette.obsidianBg,
        onBackground = palette.textPrimary,
        surface = palette.surfaceElevated,
        onSurface = palette.textPrimary,
        surfaceVariant = Color(0xFF1D1D2B),
        onSurfaceVariant = palette.textSecondary,
        error = palette.danger
    )

    val typography = Typography(
        headlineLarge = TextStyle(fontSize = 28.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.5).sp),
        headlineMedium = TextStyle(fontSize = 22.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.3).sp),
        titleLarge = TextStyle(fontSize = 18.sp, fontWeight = FontWeight.SemiBold),
        titleMedium = TextStyle(fontSize = 16.sp, fontWeight = FontWeight.SemiBold),
        bodyLarge = TextStyle(fontSize = 15.sp, fontWeight = FontWeight.Normal),
        bodyMedium = TextStyle(fontSize = 13.sp, fontWeight = FontWeight.Normal),
        labelMedium = TextStyle(fontSize = 11.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 0.5.sp)
    )

    CompositionLocalProvider(LocalLokalPalette provides palette) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = typography,
            content = content
        )
    }
}

@Composable
fun Modifier.obsidianGlassCard(
    cornerRadius: Dp = 20.dp,
    highlightAccent: Boolean = false
): Modifier {
    val palette = LocalLokalPalette.current
    val shape = RoundedCornerShape(cornerRadius)
    val borderBrush = if (highlightAccent) {
        Brush.linearGradient(
            listOf(
                palette.accent.copy(alpha = 0.65f),
                palette.secondaryAccent.copy(alpha = 0.25f)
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
                    palette.glassFill,
                    palette.surfaceElevated.copy(alpha = 0.92f)
                )
            )
        )
        .border(width = 1.dp, brush = borderBrush, shape = shape)
}
