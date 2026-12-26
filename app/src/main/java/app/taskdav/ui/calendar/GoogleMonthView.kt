package app.taskdav.ui.calendar

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.taskdav.R
import app.taskdav.ui.theme.TypeColors
import app.taskdav.ui.theme.collectionColorOrDefault
import app.taskdav.ui.theme.contrastingOnColor
import java.util.Calendar
import java.util.Locale

private val ChipHeight = 16.dp
private val ChipGap = 2.dp
private val DayNumberLane = 28.dp

/** Below this row height (e.g. landscape) the month no longer squeezes into the screen but scrolls. */
private val MinFitRowHeight = 72.dp

/** Row height used while the month scrolls: room for the day number and about three entries. */
private val ScrollRowHeight = 92.dp

/**
 * Month grid that fills the screen like Google Calendar: weekday header, equal week rows and columns,
 * the day number at the top of each cell, all-day events as continuous bars across their days and
 * timed events as dot + title lines. Tap a day to open its day view, long-press to create an event.
 */
@Composable
fun GoogleMonthView(
    cells: List<GoogleDayCell>,
    todayStart: Long,
    onDayClick: (Long) -> Unit,
    onDayLongClick: (Long) -> Unit,
    modifier: Modifier = Modifier,
) {
    val weekdays = remember(Locale.getDefault()) {
        val labels = ArrayList<String>(7)
        val cal = Calendar.getInstance()
        cal.set(Calendar.DAY_OF_WEEK, Calendar.MONDAY)
        repeat(7) {
            labels += cal.getDisplayName(Calendar.DAY_OF_WEEK, Calendar.SHORT, Locale.getDefault())
                ?.take(2)
                .orEmpty()
            cal.add(Calendar.DAY_OF_MONTH, 1)
        }
        labels
    }
    val lineColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)
    Column(modifier = modifier.fillMaxSize()) {
        Row(modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
            weekdays.forEach { label ->
                Text(
                    label,
                    modifier = Modifier.weight(1f),
                    textAlign = TextAlign.Center,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        val weeks = remember(cells) { cells.chunked(7) }
        val scrollState = rememberScrollState()
        BoxWithConstraints(modifier = Modifier.fillMaxWidth().weight(1f)) {
            // Portrait: all weeks share the screen height. Landscape / small screens: fixed, readable
            // rows and the whole month scrolls vertically.
            val scrollMode = weeks.isNotEmpty() && maxHeight / weeks.size < MinFitRowHeight
            val rowPx = with(LocalDensity.current) { ScrollRowHeight.toPx() }
            LaunchedEffect(scrollMode, cells) {
                if (scrollMode) {
                    val todayRow = weeks.indexOfFirst { w -> w.any { it.dayStartMillis == todayStart } }
                    scrollState.scrollTo(if (todayRow > 0) (todayRow * rowPx).toInt() else 0)
                }
            }
            if (scrollMode) {
                Column(modifier = Modifier.fillMaxSize().verticalScroll(scrollState)) {
                    weeks.forEach { week ->
                        WeekRow(
                            week = week,
                            todayStart = todayStart,
                            lineColor = lineColor,
                            onDayClick = onDayClick,
                            onDayLongClick = onDayLongClick,
                            fixedHeight = ScrollRowHeight,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            } else {
                Column(modifier = Modifier.fillMaxSize()) {
                    weeks.forEach { week ->
                        WeekRow(
                            week = week,
                            todayStart = todayStart,
                            lineColor = lineColor,
                            onDayClick = onDayClick,
                            onDayLongClick = onDayLongClick,
                            fixedHeight = null,
                            modifier = Modifier.fillMaxWidth().weight(1f),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun WeekRow(
    week: List<GoogleDayCell>,
    todayStart: Long,
    lineColor: Color,
    onDayClick: (Long) -> Unit,
    onDayLongClick: (Long) -> Unit,
    fixedHeight: Dp?,
    modifier: Modifier = Modifier,
) {
    BoxWithConstraints(modifier = modifier) {
        val columnWidth = maxWidth / 7

        // All-day events become one continuous bar per week
        val bars = remember(week) {
            val byEntry = LinkedHashMap<MonthEntry, IntArray>()
            week.forEachIndexed { i, cell ->
                cell.entries.filter { it.allDay }.forEach { entry ->
                    val range = byEntry.getOrPut(entry) { intArrayOf(i, i) }
                    range[0] = minOf(range[0], i)
                    range[1] = maxOf(range[1], i)
                }
            }
            byEntry.map { (entry, r) -> Bar(entry, r[0], r[1]) }
        }
        val laneCount = remember(bars) { assignLanes(bars) }
        val maxTimed = week.maxOf { cell -> cell.entries.count { !it.allDay } }
        // Every event is shown; when they do not fit, the week row scrolls vertically
        val neededHeight = DayNumberLane + (ChipHeight + ChipGap) * (laneCount + maxTimed) + 4.dp
        val contentHeight = if (fixedHeight != null) maxOf(fixedHeight, neededHeight) else maxOf(maxHeight, neededHeight)

        // Fitted rows scroll on their own when crowded; in scrolling mode the whole month scrolls instead
        val boxModifier = if (fixedHeight != null) Modifier.fillMaxWidth()
        else Modifier.fillMaxSize().verticalScroll(rememberScrollState())
        Box(modifier = boxModifier) {
            Box(modifier = Modifier.fillMaxWidth().height(contentHeight)) {
                Row(modifier = Modifier.fillMaxSize()) {
                    week.forEach { cell ->
                        DayCell(
                            cell = cell,
                            isToday = cell.dayStartMillis == todayStart,
                            lineColor = lineColor,
                            reservedLanes = laneCount,
                            timed = cell.entries.filter { !it.allDay },
                            onClick = { onDayClick(cell.dayStartMillis) },
                            onLongClick = { onDayLongClick(cell.dayStartMillis) },
                            modifier = Modifier.weight(1f).fillMaxHeight(),
                        )
                    }
                }

                bars.forEach { bar ->
                    Box(
                        modifier = Modifier
                            .offset(
                                x = columnWidth * bar.startCol,
                                y = DayNumberLane + (ChipHeight + ChipGap) * bar.lane,
                            )
                            .width(columnWidth * (bar.endCol - bar.startCol + 1))
                            .height(ChipHeight)
                            .padding(horizontal = 1.dp),
                    ) {
                        AllDayBar(
                            entry = bar.item,
                            startsHere = bar.item.firstDayMillis >= week.first().dayStartMillis,
                            endsHere = bar.item.lastDayMillis <= week.last().dayStartMillis,
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun DayCell(
    cell: GoogleDayCell,
    isToday: Boolean,
    lineColor: Color,
    reservedLanes: Int,
    timed: List<MonthEntry>,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val muted = !cell.inCurrentMonth
    Column(
        modifier = modifier
            .border(BorderStroke(0.5.dp, lineColor))
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .padding(horizontal = 1.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            modifier = Modifier.fillMaxWidth().height(DayNumberLane),
            contentAlignment = Alignment.Center,
        ) {
            Box(
                modifier = Modifier
                    .size(22.dp)
                    .clip(CircleShape)
                    .then(if (isToday) Modifier.background(MaterialTheme.colorScheme.primary) else Modifier),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    cell.dayOfMonth.toString(),
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = if (isToday) FontWeight.Bold else FontWeight.Medium,
                    color = when {
                        isToday -> MaterialTheme.colorScheme.onPrimary
                        muted -> MaterialTheme.colorScheme.onSurface.copy(alpha = 0.35f)
                        else -> MaterialTheme.colorScheme.onSurface
                    },
                )
            }
        }
        // Space taken by the all-day bars drawn over this row
        Spacer(modifier = Modifier.height((ChipHeight + ChipGap) * reservedLanes))
        timed.forEach { entry ->
            TimedLine(entry, muted)
            Spacer(modifier = Modifier.height(ChipGap))
        }
    }
}

@Composable
private fun AllDayBar(entry: MonthEntry, startsHere: Boolean, endsHere: Boolean) {
    val color = collectionColorOrDefault(entry.colorArgb, TypeColors.event)
    val round = 4.dp
    Box(
        modifier = Modifier
            .fillMaxSize()
            .clip(
                RoundedCornerShape(
                    topStart = if (startsHere) round else 0.dp,
                    bottomStart = if (startsHere) round else 0.dp,
                    topEnd = if (endsHere) round else 0.dp,
                    bottomEnd = if (endsHere) round else 0.dp,
                ),
            )
            .background(color)
            .padding(horizontal = 4.dp),
        contentAlignment = Alignment.CenterStart,
    ) {
        Text(
            entry.event.summary.ifBlank { "·" },
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
            color = color.contrastingOnColor(),
            maxLines = 1,
            overflow = TextOverflow.Clip,
        )
    }
}

@Composable
private fun TimedLine(entry: MonthEntry, muted: Boolean) {
    val color = collectionColorOrDefault(entry.colorArgb, TypeColors.event)
    val alpha = if (muted) 0.45f else 1f
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(ChipHeight)
            .clip(RoundedCornerShape(4.dp))
            .background(color.copy(alpha = 0.14f * alpha))
            .padding(horizontal = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        Box(modifier = Modifier.size(6.dp).clip(CircleShape).background(color.copy(alpha = alpha)))
        Text(
            entry.event.summary.ifBlank { "·" },
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
            color = MaterialTheme.colorScheme.onSurface.copy(alpha = alpha),
            maxLines = 1,
            overflow = TextOverflow.Clip,
        )
    }
}
