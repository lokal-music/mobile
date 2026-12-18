package com.lokal.music.nativeapp.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitVerticalTouchSlopOrCancellation
import androidx.compose.foundation.gestures.verticalDrag
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.onSizeChanged
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * Finger-driven "pull the sheet down to close it", modelled on the Flutter app's
 * `LokalPullToDismiss`:
 *  - the sheet follows the finger 1:1 for the first 40% of its height, then at 0.5x;
 *  - it closes past 25% of its height, or on a downward fling of 700 dp/s or more;
 *  - otherwise it springs back.
 *
 * Only a downward drag that no child (lyrics, queue, seek bar) has already claimed
 * starts the gesture, so scrollable content keeps working.
 */
@Stable
class PullToDismissState internal constructor(private val scope: CoroutineScope) {
    internal val offsetY = Animatable(0f)
    internal var heightPx by mutableFloatStateOf(0f)

    /** 0 = resting, 1 = pulled a full sheet height. */
    val progress: Float
        get() = if (heightPx <= 0f) 0f else (offsetY.value / heightPx).coerceIn(0f, 1f)

    val translationY: Float get() = offsetY.value

    internal fun resisted(raw: Float): Float {
        val knee = heightPx * RESIST_KNEE
        return if (raw <= knee) raw else knee + (raw - knee) * RESIST_FACTOR
    }

    internal fun dragTo(raw: Float) {
        scope.launch { offsetY.snapTo(resisted(raw)) }
    }

    internal fun release(velocityPxPerSec: Float, flingThresholdPx: Float, onDismiss: () -> Unit) {
        val shouldClose = offsetY.value > heightPx * CLOSE_FRACTION || velocityPxPerSec > flingThresholdPx
        scope.launch {
            if (shouldClose && heightPx > 0f) {
                offsetY.animateTo(heightPx, tween(durationMillis = 180))
                onDismiss()
            } else {
                offsetY.animateTo(
                    0f,
                    spring(dampingRatio = Spring.DampingRatioLowBouncy, stiffness = Spring.StiffnessMedium)
                )
            }
        }
    }

    internal fun interrupt() {
        scope.launch { offsetY.stop() }
    }

    private companion object {
        const val RESIST_KNEE = 0.40f
        const val RESIST_FACTOR = 0.5f
        const val CLOSE_FRACTION = 0.25f
    }
}

@Composable
fun rememberPullToDismissState(): PullToDismissState {
    val scope = rememberCoroutineScope()
    return remember { PullToDismissState(scope) }
}

/** Measures the sheet so thresholds are relative to its height. Put before [pullToDismiss]. */
fun Modifier.trackSheetHeight(state: PullToDismissState): Modifier =
    onSizeChanged { state.heightPx = it.height.toFloat() }

fun Modifier.pullToDismiss(
    state: PullToDismissState,
    onDismiss: () -> Unit,
    flingThresholdDpPerSec: Float = 700f
): Modifier = pointerInput(state) {
    val flingThresholdPx = flingThresholdDpPerSec * density
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = true)
        var raw = 0f
        val slopped = awaitVerticalTouchSlopOrCancellation(down.id) { change, overSlop ->
            // Claim only downward drags; an upward one is left to whoever wants it.
            if (overSlop > 0f) {
                change.consume()
                raw = overSlop
            }
        }
        if (slopped != null) {
            state.interrupt()
            val tracker = VelocityTracker()
            tracker.addPosition(slopped.uptimeMillis, slopped.position)
            state.dragTo(raw)
            val completed = verticalDrag(slopped.id) { change ->
                raw = (raw + change.positionChange().y).coerceAtLeast(0f)
                tracker.addPosition(change.uptimeMillis, change.position)
                change.consume()
                state.dragTo(raw)
            }
            val velocityY = if (completed) tracker.calculateVelocity().y else 0f
            state.release(velocityY, flingThresholdPx, onDismiss)
        }
    }
}
