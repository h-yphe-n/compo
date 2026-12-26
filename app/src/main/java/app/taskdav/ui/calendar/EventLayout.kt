package app.taskdav.ui.calendar

/** An item together with its column in a group of overlapping items (for side-by-side drawing). */
internal data class Placed<T>(val item: T, val column: Int, val columns: Int)

private const val MIN_SLOT_MS = 20 * 60 * 1000L

/**
 * Places items that overlap in time next to each other: every group of (transitively) overlapping
 * items shares the width equally, each item gets the first free column.
 */
internal fun <T> layoutOverlaps(
    items: List<T>,
    startOf: (T) -> Long,
    endOf: (T) -> Long,
): List<Placed<T>> {
    val sorted = items.sortedWith(compareBy<T>({ startOf(it) }, { -endOf(it) }))
    val result = ArrayList<Placed<T>>()
    var cluster = ArrayList<Pair<T, Int>>()
    var columnEnds = ArrayList<Long>()
    var clusterEnd = Long.MIN_VALUE

    fun flush() {
        val n = columnEnds.size
        cluster.forEach { (item, col) -> result += Placed(item, col, n) }
        cluster = ArrayList()
        columnEnds = ArrayList()
        clusterEnd = Long.MIN_VALUE
    }

    for (item in sorted) {
        val s = startOf(item)
        val e = maxOf(endOf(item), s + MIN_SLOT_MS)
        if (cluster.isNotEmpty() && s >= clusterEnd) flush()
        var col = columnEnds.indexOfFirst { end -> end <= s }
        if (col < 0) {
            col = columnEnds.size
            columnEnds.add(e)
        } else {
            columnEnds[col] = e
        }
        cluster.add(item to col)
        clusterEnd = maxOf(clusterEnd, e)
    }
    flush()
    return result
}

/** A horizontal bar over day columns [startCol]..[endCol] (inclusive) placed in [lane]. */
internal class Bar<T>(val item: T, val startCol: Int, val endCol: Int) {
    var lane: Int = 0
}

/** Gives every bar the lowest lane that is free over its columns; returns the number of lanes used. */
internal fun <T> assignLanes(bars: List<Bar<T>>): Int {
    val laneEnds = ArrayList<Int>()
    bars.sortedWith(compareBy<Bar<T>>({ it.startCol }, { -it.endCol })).forEach { bar ->
        var lane = laneEnds.indexOfFirst { end -> end < bar.startCol }
        if (lane < 0) {
            lane = laneEnds.size
            laneEnds.add(bar.endCol)
        } else {
            laneEnds[lane] = bar.endCol
        }
        bar.lane = lane
    }
    return laneEnds.size
}

/** Event start/end clamped to the given day, or null if it does not touch the day. */
internal fun clampedRange(item: CalendarDayItem, dayStart: Long): Pair<Long, Long>? {
    val start = item.event.dtStartMillis ?: return null
    val dayEnd = dayStart + CalendarViewModel.DAY_MS
    val end = when {
        item.event.dtEndMillis != null && item.event.dtEndMillis > start -> item.event.dtEndMillis
        else -> start + CalendarViewModel.DEFAULT_DURATION_MS
    }
    val s = start.coerceIn(dayStart, dayEnd)
    val e = end.coerceIn(dayStart, dayEnd)
    if (e <= dayStart || s >= dayEnd) return null
    return s to e
}
