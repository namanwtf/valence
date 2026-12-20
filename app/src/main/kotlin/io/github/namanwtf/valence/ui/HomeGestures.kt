package io.github.namanwtf.valence.ui

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.unit.dp
import kotlin.math.abs

/**
 * The home screen's vertical swipes (D37). Up moves the drawer with the finger when [dragUp] (the drawer is what swipe up was
 * given); otherwise up past a short distance calls [onSwipeUp] once the finger lifts. Down past that distance calls
 * [onSwipeDown]. Both do what the person chose in Settings.
 *
 * Every pointer event counts, the one that lifts the finger included. The stock drag detector drops the movement that comes
 * with the lift, so a quick flick, or the sparse events of an injected swipe, could lose most of its distance and leave the
 * drawer shut. A sideways movement past the touch slop, or one a child already took (the pager), leaves the gesture to it.
 *
 * @param onDrag pixels moved since the last call, negative upwards; only called while the finger is above where it started
 * @param onDragEnd upward velocity in pixels a second when the finger lifts (0 for a downward swipe or a cancelled one)
 */
@Composable
fun Modifier.homeSwipes(
    onDrag: (Float) -> Unit,
    onDragEnd: (Float) -> Unit,
    dragUp: Boolean,
    onSwipeUp: (() -> Unit)?,
    onSwipeDown: (() -> Unit)?,
): Modifier {
    // the gesture outlives compositions: always call the latest callbacks, not the first ones
    val drag by rememberUpdatedState(onDrag)
    val end by rememberUpdatedState(onDragEnd)
    val down by rememberUpdatedState(onSwipeDown)
    val up by rememberUpdatedState(onSwipeUp)
    val follow by rememberUpdatedState(dragUp)
    return pointerInput(Unit) {
        val slop = viewConfiguration.touchSlop
        val downDistance = 48.dp.toPx()
        awaitEachGesture {
            val first = awaitFirstDown(requireUnconsumed = false)
            val tracker = VelocityTracker()
            tracker.addPosition(first.uptimeMillis, first.position)
            var total = 0f // vertical movement since the finger went down, negative upwards
            var dragging = false
            while (true) {
                val event = awaitPointerEvent(PointerEventPass.Main)
                val change = event.changes.firstOrNull { it.id == first.id }
                if (change == null) {
                    if (dragging) end(0f)
                    break
                }
                if (dragging && !change.pressed && change.isConsumed) {
                    // cancelled (the system took the touch back): a cancel comes as a lift already consumed. The drawer
                    // settles where it is, with no fling and no swipe down
                    end(0f)
                    break
                }
                if (!dragging && change.isConsumed) break // a child took this gesture
                val dy = change.position.y - change.previousPosition.y
                tracker.addPosition(change.uptimeMillis, change.position)
                total += dy
                if (!dragging) {
                    val dx = abs(change.position.x - first.position.x)
                    if (abs(total) > slop && abs(total) > dx) {
                        dragging = true
                        if (total < 0 && follow) drag(total)
                    } else if (dx > slop) {
                        break // sideways: the pager's
                    }
                } else if (total < 0 && follow) {
                    drag(maxOf(dy, total)) // only the part above where the finger started
                }
                if (dragging) change.consume()
                if (!change.pressed) {
                    if (dragging) {
                        // the drag settles first: a swipe down that opens the drawer (search) is not then closed by it
                        end(if (total < 0 && follow) -tracker.calculateVelocity().y else 0f)
                        if (total > downDistance) down?.invoke()
                        if (!follow && total < -downDistance) up?.invoke()
                    }
                    break
                }
            }
        }
    }
}
