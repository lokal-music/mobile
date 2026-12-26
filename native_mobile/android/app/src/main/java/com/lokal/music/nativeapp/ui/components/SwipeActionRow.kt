package com.lokal.music.nativeapp.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitHorizontalTouchSlopOrCancellation
import androidx.compose.foundation.gestures.horizontalDrag
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.dp
import com.lokal.music.nativeapp.ui.theme.LokalRadius
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.sign

/** One side of a [SwipeActionRow]: what the swipe does and how it is hinted behind the row. */
class SwipeAction(
    val icon: ImageVector,
    val label: String,
    val tint: Color,
    val onTrigger: () -> Unit
)

/**
 * Row that follows the finger sideways (up to ~1.6x the trigger distance) and reveals an
 * action icon behind it. Releasing past 72 dp runs the action and springs the row back;
 * a haptic tick marks the moment the threshold is crossed (as in the Flutter app's
 * `LokalSwipeToQueue`). Vertical scrolling of the parent list is untouched.
 */
@Composable
fun SwipeActionRow(
    modifier: Modifier = Modifier,
    startToEnd: SwipeAction? = null,
    endToStart: SwipeAction? = null,
    cornerRadius: androidx.compose.ui.unit.Dp = LokalRadius.Lg,
    content: @Composable () -> Unit
) {
    val scope = rememberCoroutineScope()
    val haptic = LocalHapticFeedback.current
    val offsetX = remember { Animatable(0f) }
    val currentStart by rememberUpdatedState(startToEnd)
    val currentEnd by rememberUpdatedState(endToStart)

    Box(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(cornerRadius))
            .pointerInput(Unit) {
                val trigger = 72.dp.toPx()
                val maxTravel = trigger * 1.6f
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    var raw = 0f
                    val slopped = awaitHorizontalTouchSlopOrCancellation(down.id) { change, over ->
                        val allowed = (over > 0f && currentStart != null) || (over < 0f && currentEnd != null)
                        if (allowed) {
                            change.consume()
                            raw = over
                        }
                    }
                    if (slopped != null) {
                        scope.launch { offsetX.stop() }
                        var armed = false
                        fun apply(r: Float) {
                            val limited = when {
                                r > 0f && currentStart == null -> 0f
                                r < 0f && currentEnd == null -> 0f
                                else -> r.coerceIn(-maxTravel, maxTravel)
                            }
                            val past = abs(limited) >= trigger
                            if (past != armed) {
                                armed = past
                                if (past) haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            }
                            scope.launch { offsetX.snapTo(limited) }
                        }
                        apply(raw)
                        horizontalDrag(slopped.id) { change ->
                            raw += change.positionChange().x
                            change.consume()
                            apply(raw)
                        }
                        val fired = armed
                        val dir = sign(offsetX.value)
                        scope.launch {
                            offsetX.animateTo(
                                0f,
                                spring(dampingRatio = Spring.DampingRatioLowBouncy, stiffness = Spring.StiffnessMedium)
                            )
                        }
                        if (fired) {
                            if (dir > 0f) currentStart?.onTrigger() else currentEnd?.onTrigger()
                        }
                    }
                }
            }
    ) {
        // Hint layer uses derivedStateOf + drawBehind/graphicsLayer so dragging never recomposes row content!
        val swipeDir by remember { derivedStateOf { sign(offsetX.value) } }
        val triggerPx = with(LocalDensity.current) { 72.dp.toPx() }
        if (swipeDir != 0f) {
            val action = if (swipeDir > 0f) currentStart else currentEnd
            if (action != null) {
                Box(
                    modifier = Modifier
                        .matchParentSize()
                        .drawBehind {
                            val p = (abs(offsetX.value) / triggerPx).coerceIn(0f, 1f)
                            drawRect(color = action.tint.copy(alpha = 0.16f + 0.14f * p))
                        },
                    contentAlignment = if (swipeDir > 0f) Alignment.CenterStart else Alignment.CenterEnd
                ) {
                    Icon(
                        imageVector = action.icon,
                        contentDescription = action.label,
                        tint = action.tint,
                        modifier = Modifier
                            .padding(horizontal = 22.dp)
                            .size(22.dp)
                            .graphicsLayer {
                                val p = (abs(offsetX.value) / triggerPx).coerceIn(0f, 1f)
                                alpha = p
                                val s = 0.7f + 0.3f * p
                                scaleX = s
                                scaleY = s
                            }
                    )
                }
            }
        }
        Box(modifier = Modifier.graphicsLayer { translationX = offsetX.value }) {
            content()
        }
    }
}
