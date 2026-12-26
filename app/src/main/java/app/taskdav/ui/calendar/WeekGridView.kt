package app.taskdav.ui.calendar

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.zIndex
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.taskdav.ui.common.DateFormats
import app.taskdav.ui.theme.TypeColors
import app.taskdav.ui.theme.collectionColorOrDefault
import app.taskdav.ui.theme.contrastingOnColor
import java.util.Calendar
import java.util.Locale

private val WeekHourHeight = 48.dp
private val WeekGutter = 40.dp
private val BarHeight = 18.dp
private const val MAX_ALL_DAY_LANES = 4

/**
 * Google-style week grid: seven equally wide day columns and 24 equally high hour rows.
 * Overlapping events sit side by side, multi-day all-day events are continuous bars on top.
 */
@Composable
fun WeekGridView(
    weekStart: Long,
    items: List<CalendarDayItem>,
    todayStart: Long,
    onDayClick: (Long) -> Unit,
    onCreateAt: (Long) -> Unit,
    onEdit: (CalendarDayItem) -> Unit,
    onMove: (CalendarDayItem, Long, Long) -> Unit = { _, _, _ -> },
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    var draggingDay by remember { mutableStateOf<Long?>(null) }
    val density = LocalDensity.current
    val days = remember(weekStart) { List(7) { CalendarViewModel.addDays(weekStart, it) } }
    val lineColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
    val scroll = rememberScrollState()
    val hourPx = with(density) { WeekHourHeight.toPx() }

    LaunchedEffect(weekStart) {
        val hour = if (todayStart in days) Calendar.getInstance().get(Calendar.HOUR_OF_DAY) - 1 else 7
        scroll.scrollTo((hour.coerceAtLeast(0) * hourPx).toInt())
    }

    // All-day events as bars over the columns
    val bars = remember(items, weekStart) {
        items.filter { it.event.allDay }.mapNotNull { item ->
            val (s, e) = CalendarViewModel.displayRange(item.event) ?: return@mapNotNull null
            val first = days.indexOfFirst { CalendarViewModel.addDays(it, 1) > s }.coerceAtLeast(0)
            val last = days.indexOfLast { it < e }
            if (last < first) null else Bar(item, first, last)
        }
    }
    val laneCount = remember(bars) { assignLanes(bars) }
    val lanesShown = minOf(laneCount, MAX_ALL_DAY_LANES)

    Column(modifier = modifier.fillMaxSize()) {
        // Weekday header
        Row(modifier = Modifier.fillMaxWidth()) {
            Spacer(modifier = Modifier.width(WeekGutter))
            days.forEach { day ->
                val isToday = day == todayStart
                val cal = remember(day) { Calendar.getInstance().apply { timeInMillis = day } }
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .clickable { onDayClick(day) }
                        .padding(vertical = 4.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(
                        cal.getDisplayName(Calendar.DAY_OF_WEEK, Calendar.SHORT, Locale.getDefault())
                            ?.take(2).orEmpty(),
                        style = MaterialTheme.typography.labelSmall,
                        color = if (isToday) MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Box(
                        modifier = Modifier
                            .size(28.dp)
                            .clip(CircleShape)
                            .then(if (isToday) Modifier.background(MaterialTheme.colorScheme.primary) else Modifier),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            cal.get(Calendar.DAY_OF_MONTH).toString(),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = if (isToday) MaterialTheme.colorScheme.onPrimary
                            else MaterialTheme.colorScheme.onSurface,
                        )
                    }
                }
            }
        }

        if (lanesShown > 0) {
            BoxWithConstraints(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = WeekGutter)
                    .height((BarHeight + 2.dp) * lanesShown + 4.dp),
            ) {
                val columnWidth = maxWidth / 7
                bars.filter { it.lane < lanesShown }.forEach { bar ->
                    val color = collectionColorOrDefault(bar.item.collection?.colorArgb, TypeColors.event)
                    Box(
                        modifier = Modifier
                            .offset(x = columnWidth * bar.startCol + 1.dp, y = (BarHeight + 2.dp) * bar.lane + 2.dp)
                            .width(columnWidth * (bar.endCol - bar.startCol + 1) - 2.dp)
                            .height(BarHeight)
                            .clip(RoundedCornerShape(4.dp))
                            .background(color)
                            .clickable { onEdit(bar.item) }
                            .padding(horizontal = 4.dp),
                        contentAlignment = Alignment.CenterStart,
                    ) {
                        Text(
                            bar.item.event.summary.ifBlank { "·" },
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                            color = color.contrastingOnColor(),
                            maxLines = 1,
                            overflow = TextOverflow.Clip,
                        )
                    }
                }
            }
        }
        HorizontalDivider(color = lineColor)

        Row(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(scroll),
        ) {
            Column(modifier = Modifier.width(WeekGutter)) {
                repeat(24) { hour ->
                    val label = remember(hour) {
                        Calendar.getInstance().apply {
                            set(Calendar.HOUR_OF_DAY, hour)
                            set(Calendar.MINUTE, 0)
                        }.timeInMillis
                    }
                    Text(
                        DateFormats.time(context, label),
                        modifier = Modifier
                            .height(WeekHourHeight)
                            .fillMaxWidth()
                            .padding(end = 4.dp),
                        textAlign = TextAlign.End,
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp),
                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.5f),
                    )
                }
            }
            days.forEach { day ->
                WeekDayColumn(
                    day = day,
                    items = items,
                    isToday = day == todayStart,
                    lineColor = lineColor,
                    onCreateAt = onCreateAt,
                    onEdit = onEdit,
                    onMove = onMove,
                    onDraggingChange = { draggingDay = if (it) day else null },
                    modifier = Modifier.weight(1f).zIndex(if (draggingDay == day) 1f else 0f),
                )
            }
        }
    }
}

@Composable
private fun WeekDayColumn(
    day: Long,
    items: List<CalendarDayItem>,
    isToday: Boolean,
    lineColor: Color,
    onCreateAt: (Long) -> Unit,
    onEdit: (CalendarDayItem) -> Unit,
    onMove: (CalendarDayItem, Long, Long) -> Unit,
    onDraggingChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    val hourPx = with(LocalDensity.current) { WeekHourHeight.toPx() }
    val timed = remember(items, day) {
        items.filter { !it.event.allDay && clampedRange(it, day) != null }
    }
    val placed = remember(timed, day) {
        layoutOverlaps(
            items = timed,
            startOf = { clampedRange(it, day)!!.first },
            endOf = { clampedRange(it, day)!!.second },
        )
    }
    BoxWithConstraints(
        modifier = modifier
            .height(WeekHourHeight * 24)
            .border(BorderStroke(0.5.dp, lineColor))
            .pointerInput(day) {
                detectTapGestures { offset ->
                    val hour = (offset.y / hourPx).toInt().coerceIn(0, 23)
                    onCreateAt(day + hour * 60L * 60L * 1000L)
                }
            },
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            repeat(24) {
                Box(modifier = Modifier.fillMaxWidth().height(WeekHourHeight)) {
                    HorizontalDivider(color = lineColor)
                }
            }
        }
        placed.forEach { p ->
            val (s, e) = clampedRange(p.item, day)!!
            val top = WeekHourHeight * ((s - day).toFloat() / (60f * 60f * 1000f))
            val height = (WeekHourHeight * ((e - s).toFloat() / (60f * 60f * 1000f))).coerceAtLeast(16.dp)
            val columnWidth = maxWidth / p.columns
            val color = collectionColorOrDefault(p.item.collection?.colorArgb, TypeColors.event)
            var dragging by remember { mutableStateOf(false) }
            val resize = remember { ResizeState() }
            val density = LocalDensity.current
            val topShift = with(density) { resize.topPx.toDp() }
            val bottomShift = with(density) { resize.bottomPx.toDp() }
            val shownTop = top + topShift
            val shownHeight = (height + bottomShift - topShift).coerceAtLeast(12.dp)
            Box(
                modifier = Modifier
                    .offset(x = columnWidth * p.column, y = shownTop)
                    .width(columnWidth - 1.dp)
                    .height(shownHeight - 1.dp)
                    .zIndex(if (dragging) 1f else 0f)
                    .dragToMove(
                        enabled = p.item.isMovable(),
                        hourHeightPx = hourPx,
                        dayWidthPx = with(LocalDensity.current) { maxWidth.toPx() },
                        onDragging = { dragging = it; onDraggingChange(it) },
                        onDrop = { m, d -> moveItem(p.item, m, d, onMove) },
                    )
                    .clip(RoundedCornerShape(4.dp))
                    .background(color.copy(alpha = 0.28f))
                    .clickable { onEdit(p.item) },
            ) {
                Box(modifier = Modifier.width(3.dp).fillMaxHeight().background(color))
                Text(
                    p.item.event.summary.ifBlank { "·" },
                    modifier = Modifier.padding(start = 5.dp, end = 1.dp, top = 1.dp),
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = if (shownHeight >= 40.dp) 3 else 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (p.item.isMovable()) {
                    ResizeHandles(
                        state = resize,
                        height = shownHeight,
                        showTop = p.item.showsStartOn(day),
                        showBottom = p.item.showsEndOn(day),
                        color = color,
                        dotSize = 8.dp,
                        hourHeightPx = hourPx,
                        onResize = { sm, em -> resizeItem(p.item, sm, em, onMove) },
                    )
                }
            }
        }
        if (isToday) {
            val minutes = Calendar.getInstance().let { it.get(Calendar.HOUR_OF_DAY) * 60 + it.get(Calendar.MINUTE) }
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .offset(y = WeekHourHeight * (minutes / 60f))
                    .height(2.dp)
                    .background(MaterialTheme.colorScheme.tertiary),
            )
        }
    }
}
