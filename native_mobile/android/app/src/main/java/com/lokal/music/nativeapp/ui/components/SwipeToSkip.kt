package com.lokal.music.nativeapp.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitHorizontalTouchSlopOrCancellation
import androidx.compose.foundation.gestures.horizontalDrag
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.onSizeChanged
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.sign

/**
 * Cover that follows the finger horizontally; releasing past 22% of its width (or a fast
 * flick) skips to the next / previous track, otherwise it springs back. The incoming cover
 * slides in from the opposite side.
 */
class SwipeToSkipState internal constructor(private val scope: CoroutineScope) {
    internal val offsetX = Animatable(0f)
    internal var widthPx = 0f

    val translationX: Float get() = offsetX.value
    val progress: Float get() = if (widthPx <= 0f) 0f else (abs(offsetX.value) / widthPx).coerceIn(0f, 1f)

    internal fun dragTo(x: Float) {
        scope.launch { offsetX.snapTo(x) }
    }

    internal fun interrupt() {
        scope.launch { offsetX.stop() }
    }

    internal fun release(
        velocityPxPerSec: Float,
        flingThresholdPx: Float,
        onNext: () -> Unit,
        onPrevious: () -> Unit,
        onCommitted: () -> Unit
    ) {
        val x = offsetX.value
        val commit = widthPx > 0f && (abs(x) > widthPx * 0.22f || abs(velocityPxPerSec) > flingThresholdPx)
        val dir = if (abs(velocityPxPerSec) > flingThresholdPx) sign(velocityPxPerSec) else sign(x)
        scope.launch {
            if (commit && dir != 0f) {
                offsetX.animateTo(dir * widthPx, tween(durationMillis = 140))
                onCommitted()
                // Finger moved right (dir > 0) = go back; left = forward.
                if (dir < 0f) onNext() else onPrevious()
                offsetX.snapTo(-dir * widthPx * 0.35f)
                offsetX.animateTo(
                    0f,
                    spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessMediumLow)
                )
            } else {
                offsetX.animateTo(
                    0f,
                    spring(dampingRatio = Spring.DampingRatioLowBouncy, stiffness = Spring.StiffnessMedium)
                )
            }
        }
    }
}

@Composable
fun rememberSwipeToSkipState(): SwipeToSkipState {
    val scope = rememberCoroutineScope()
    return remember { SwipeToSkipState(scope) }
}

fun Modifier.swipeToSkip(
    state: SwipeToSkipState,
    onNext: () -> Unit,
    onPrevious: () -> Unit,
    onCommitted: () -> Unit = {},
    flingThresholdDpPerSec: Float = 550f
): Modifier = composed {
    val latestNext by rememberUpdatedState(onNext)
    val latestPrev by rememberUpdatedState(onPrevious)
    val latestCommitted by rememberUpdatedState(onCommitted)
    this
        .onSizeChanged { state.widthPx = it.width.toFloat() }
        .pointerInput(state) {
            val flingThresholdPx = flingThresholdDpPerSec * density
            awaitEachGesture {
                // requireUnconsumed = false so double-tap / clickable overlays never block cover swipes.
                val down = awaitFirstDown(requireUnconsumed = false)
                var raw = 0f
                val slopped = awaitHorizontalTouchSlopOrCancellation(down.id) { change, overSlop ->
                    change.consume()
                    raw = overSlop
                }
                if (slopped != null) {
                    state.interrupt()
                    val tracker = VelocityTracker()
                    tracker.addPosition(slopped.uptimeMillis, slopped.position)
                    state.dragTo(raw)
                    val completed = horizontalDrag(slopped.id) { change ->
                        raw += change.positionChange().x
                        tracker.addPosition(change.uptimeMillis, change.position)
                        change.consume()
                        state.dragTo(raw)
                    }
                    val vx = if (completed) tracker.calculateVelocity().x else 0f
                    state.release(vx, flingThresholdPx, latestNext, latestPrev, latestCommitted)
                }
            }
        }
        // Applied after pointerInput on purpose: the touch area stays put while the cover moves.
        .graphicsLayer {
            translationX = state.translationX
            val p = state.progress
            rotationZ = (state.translationX / (state.widthPx.coerceAtLeast(1f))) * 6f
            alpha = 1f - 0.55f * p
        }
}


/**
 * Swipe to skip WITHOUT moving anything: for the full-bleed cover, where sliding the whole screen looks wrong.
 * The artwork crossfades instead (like Flutter's full cover); this only decides next/previous.
 */
fun Modifier.swipeToSkipInPlace(
    onNext: () -> Unit,
    onPrevious: () -> Unit,
    onCommitted: () -> Unit = {},
    flingThresholdDpPerSec: Float = 550f
): Modifier = composed {
    val latestNext by rememberUpdatedState(onNext)
    val latestPrev by rememberUpdatedState(onPrevious)
    val latestCommitted by rememberUpdatedState(onCommitted)
    var widthPx by remember { mutableStateOf(1f) }
    this
        .onSizeChanged { widthPx = it.width.toFloat().coerceAtLeast(1f) }
        .pointerInput(Unit) {
            val flingThresholdPx = flingThresholdDpPerSec * density
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false)
                var raw = 0f
                val slopped = awaitHorizontalTouchSlopOrCancellation(down.id) { change, overSlop ->
                    change.consume()
                    raw = overSlop
                }
                if (slopped != null) {
                    val tracker = VelocityTracker()
                    tracker.addPosition(slopped.uptimeMillis, slopped.position)
                    val completed = horizontalDrag(slopped.id) { change ->
                        raw += change.positionChange().x
                        tracker.addPosition(change.uptimeMillis, change.position)
                        change.consume()
                    }
                    val vx = if (completed) tracker.calculateVelocity().x else 0f
                    val fast = abs(vx) > flingThresholdPx
                    if (abs(raw) > widthPx * 0.22f || fast) {
                        val dir = if (fast) sign(vx) else sign(raw)
                        latestCommitted()
                        // Finger moving right = back; left = forward.
                        if (dir < 0f) latestNext() else latestPrev()
                    }
                }
            }
        }
}
