package com.lokal.music.nativeapp.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lokal.music.nativeapp.model.HomeMode
import com.lokal.music.nativeapp.ui.theme.DMMonoFontFamily
import com.lokal.music.nativeapp.ui.theme.LocalLokalPalette

/**
 * Shared Flutter-matched top bar geometry (`LokalPageGeometry`):
 * 20dp start, 16dp end, 12dp top, 44dp bar height with circular glass action buttons.
 */
@Composable
fun LokalGlassCircleButton(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: Dp = 44.dp,
    iconSize: Dp = 21.dp,
    tint: Color? = null,
    activeTint: Boolean = false
) {
    val palette = LocalLokalPalette.current
    val bg = when {
        activeTint -> palette.accent.copy(alpha = 0.20f)
        else -> palette.surfaceCard.copy(alpha = 0.88f)
    }
    val border = when {
        activeTint -> palette.accent.copy(alpha = 0.45f)
        else -> palette.border
    }
    Box(
        modifier = modifier
            .size(size)
            .clip(CircleShape)
            .background(bg)
            .border(1.dp, border, CircleShape)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = tint ?: if (activeTint) palette.accent else palette.textPrimary,
            modifier = Modifier.size(iconSize)
        )
    }
}

/**
 * Floating glass capsule segmented selector matching Flutter's `_HomeModeSelector`.
 */
@Composable
fun LokalHomeModePill(
    selected: HomeMode,
    onSelect: (HomeMode) -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = LocalLokalPalette.current
    Row(
        modifier = modifier
            .height(44.dp)
            .clip(RoundedCornerShape(50))
            .background(palette.surfaceCard.copy(alpha = 0.90f))
            .border(1.dp, palette.border, RoundedCornerShape(50))
            .padding(horizontal = 4.dp, vertical = 4.dp)
            .horizontalScroll(rememberScrollState()),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        HomeMode.entries.forEach { mode ->
            val active = mode == selected
            Box(
                modifier = Modifier
                    .fillMaxHeight()
                    .clip(RoundedCornerShape(50))
                    .background(if (active) palette.accent else Color.Transparent)
                    .clickable { onSelect(mode) }
                    .padding(horizontal = 13.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = mode.label.uppercase(),
                    fontFamily = DMMonoFontFamily,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 0.6.sp,
                    color = if (active) palette.onAccent else palette.textSecondary,
                    maxLines = 1
                )
            }
        }
    }
}
