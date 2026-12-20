package com.lokal.music.nativeapp.ui.components

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitVerticalTouchSlopOrCancellation
import androidx.compose.foundation.gestures.verticalDrag
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.pointer.util.VelocityTracker

/**
 * Finger-driven downward sheet pull gesture wired directly to the parent's shared
 * `sheetProgress` (0 = sunk into the mini player, 1 = open).
 *
 * Uses `requireUnconsumed = false` so taps/clickables on the player surface never block
 * pulling the sheet back down to Home, while claiming ONLY downward drags after vertical
 * touch slop (leaving horizontal artwork swipes, seek bar, volume slider, and upward drags alone).
 */
fun Modifier.sheetPullDown(
    enabled: Boolean,
    onStart: () -> Unit,
    onDragDown: (Float) -> Unit,
    onEnd: (velocityDownPxPerSec: Float) -> Unit
): Modifier = pointerInput(enabled) {
    if (!enabled) return@pointerInput
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false)
        var rawDown = 0f
        val slopped = awaitVerticalTouchSlopOrCancellation(down.id) { change, overSlop ->
            if (overSlop > 0f && !change.isConsumed) {
                change.consume()
                rawDown = overSlop
            }
        }
        if (slopped != null && rawDown > 0f) {
            onStart()
            val tracker = VelocityTracker()
            tracker.addPosition(slopped.uptimeMillis, slopped.position)
            onDragDown(rawDown)
            val completed = verticalDrag(slopped.id) { change ->
                rawDown = (rawDown + change.positionChange().y).coerceAtLeast(0f)
                tracker.addPosition(change.uptimeMillis, change.position)
                change.consume()
                onDragDown(rawDown)
            }
            val velocityY = if (completed) tracker.calculateVelocity().y else 0f
            onEnd(velocityY)
        }
    }
}
