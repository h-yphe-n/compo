package app.taskdav.ui.calendar

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import app.taskdav.domain.isReadOnlyHref
import kotlin.math.roundToInt

/** Only timed events outside of read-only local calendars (holidays) can be dragged. */
fun CalendarDayItem.isMovable(): Boolean =
    !event.allDay &&
        event.dtStartMillis != null &&
        event.dtEndMillis != null &&
        collection?.href?.let { isReadOnlyHref(it) } != true

private const val SNAP_MINUTES = 15

/**
 * Long-press, then drag to move an event. The block follows the finger; on release the
 * offset is converted to a 15-minute-snapped time shift and a whole-day shift.
 * Must be placed before clip/background/clickable so that the whole block moves.
 */
fun Modifier.dragToMove(
    enabled: Boolean,
    hourHeightPx: Float,
    dayWidthPx: Float,
    onDragging: (Boolean) -> Unit,
    onDrop: (minutes: Int, days: Int) -> Unit,
): Modifier = if (!enabled) this else composed {
    var offset by remember { mutableStateOf(Offset.Zero) }
    val currentDragging by rememberUpdatedState(onDragging)
    val currentDrop by rememberUpdatedState(onDrop)
    this
        .pointerInput(hourHeightPx, dayWidthPx) {
            detectDragGesturesAfterLongPress(
                onDragStart = { currentDragging(true) },
                onDragEnd = {
                    val minutes = ((offset.y / hourHeightPx) * 60f / SNAP_MINUTES).roundToInt() * SNAP_MINUTES
                    val days = if (dayWidthPx > 0f) (offset.x / dayWidthPx).roundToInt() else 0
                    offset = Offset.Zero
                    currentDragging(false)
                    if (minutes != 0 || days != 0) currentDrop(minutes, days)
                },
                onDragCancel = {
                    offset = Offset.Zero
                    currentDragging(false)
                },
                onDrag = { change, amount ->
                    change.consume()
                    offset += amount
                },
            )
        }
        .graphicsLayer {
            translationX = offset.x
            translationY = offset.y
        }
}

/** Computes the new start/end of [item] after a drag and hands them to [onMove]. */
fun moveItem(
    item: CalendarDayItem,
    minutes: Int,
    days: Int,
    onMove: (CalendarDayItem, Long, Long) -> Unit,
) {
    val start = item.event.dtStartMillis ?: return
    val end = item.event.dtEndMillis ?: return
    val shifted = CalendarViewModel.addDays(start, days) + minutes * 60_000L
    onMove(item, shifted, shifted + (end - start))
}


/** Live state of a resize drag: how far (in px) the top and bottom edge have been pulled so far. */
class ResizeState {
    var topPx by mutableStateOf(0f)
    var bottomPx by mutableStateOf(0f)

    fun reset() {
        topPx = 0f
        bottomPx = 0f
    }
}

private fun snapMinutes(px: Float, hourHeightPx: Float): Int =
    if (hourHeightPx <= 0f) 0 else ((px / hourHeightPx) * 60f / SNAP_MINUTES).roundToInt() * SNAP_MINUTES

/** Ends a resize drag: converts the pulled distance into snapped minutes and reports them. */
fun ResizeState.finish(hourHeightPx: Float, onResize: (startMinutes: Int, endMinutes: Int) -> Unit) {
    val startMin = snapMinutes(topPx, hourHeightPx)
    val endMin = snapMinutes(bottomPx, hourHeightPx)
    reset()
    if (startMin != 0 || endMin != 0) onResize(startMin, endMin)
}

/**
 * One drag handle (a dot) on the top or bottom edge of an event block. Dragging it moves that edge;
 * [onDelta] gets the vertical distance in px, [onEnd] is called when the finger lifts.
 */
@Composable
fun BoxScope.ResizeHandle(
    atTop: Boolean,
    color: Color,
    dotSize: Dp,
    zoneHeight: Dp,
    onDelta: (Float) -> Unit,
    onEnd: () -> Unit,
) {
    val currentDelta by rememberUpdatedState(onDelta)
    val currentEnd by rememberUpdatedState(onEnd)
    Box(
        modifier = Modifier
            .align(if (atTop) Alignment.TopEnd else Alignment.BottomStart)
            .width(36.dp)
            .height(zoneHeight)
            .pointerInput(Unit) {
                detectDragGestures(
                    onDragEnd = { currentEnd() },
                    onDragCancel = { currentEnd() },
                    onDrag = { change, amount ->
                        change.consume()
                        currentDelta(amount.y)
                    },
                )
            },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .size(dotSize)
                .clip(CircleShape)
                .background(color)
                .border(1.dp, Color.White, CircleShape),
        )
    }
}

/**
 * Resize handles for an event block: a dot at the top (start) and one at the bottom (end).
 * Only the edge that really is the event's start / end is offered, so an event that continues
 * past midnight is not cut off by accident.
 */
@Composable
fun BoxScope.ResizeHandles(
    state: ResizeState,
    height: Dp,
    showTop: Boolean,
    showBottom: Boolean,
    color: Color,
    dotSize: Dp,
    hourHeightPx: Float,
    onResize: (startMinutes: Int, endMinutes: Int) -> Unit,
) {
    val zone = minOf(20.dp, height / 2)
    if (showTop && height >= 36.dp) {
        ResizeHandle(
            atTop = true, color = color, dotSize = dotSize, zoneHeight = zone,
            onDelta = { state.topPx += it },
            onEnd = { state.finish(hourHeightPx, onResize) },
        )
    }
    if (showBottom && height >= 20.dp) {
        ResizeHandle(
            atTop = false, color = color, dotSize = dotSize, zoneHeight = zone,
            onDelta = { state.bottomPx += it },
            onEnd = { state.finish(hourHeightPx, onResize) },
        )
    }
}

/** True when the visible part of [item] on the day starting at [dayStart] contains its real start. */
fun CalendarDayItem.showsStartOn(dayStart: Long): Boolean =
    clampedRange(this, dayStart)?.first == event.dtStartMillis

/** True when the visible part of [item] on the day starting at [dayStart] contains its real end. */
fun CalendarDayItem.showsEndOn(dayStart: Long): Boolean =
    clampedRange(this, dayStart)?.second == event.dtEndMillis

/** Computes the new start/end after pulling the edges by the given minutes (at least 15 minutes long). */
fun resizeItem(
    item: CalendarDayItem,
    startMinutes: Int,
    endMinutes: Int,
    onMove: (CalendarDayItem, Long, Long) -> Unit,
) {
    val start = item.event.dtStartMillis ?: return
    val end = item.event.dtEndMillis ?: return
    val minLength = SNAP_MINUTES * 60_000L
    var newStart = start + startMinutes * 60_000L
    var newEnd = end + endMinutes * 60_000L
    if (newEnd - newStart < minLength) {
        if (startMinutes != 0) newStart = newEnd - minLength else newEnd = newStart + minLength
    }
    onMove(item, newStart, newEnd)
}
