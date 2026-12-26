package app.taskdav.ui.calendar

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.FilterList
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuAnchorType
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material.icons.filled.Place
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.taskdav.R
import app.taskdav.ui.common.LocalHomeBackEnabled
import app.taskdav.data.CalendarViewMode
import app.taskdav.data.CollectionEntity
import app.taskdav.domain.forEvents
import app.taskdav.data.EventEntity
import app.taskdav.domain.EventRecurrence
import app.taskdav.ui.common.RecurrencePicker
import app.taskdav.ui.common.CompactHeader
import app.taskdav.ui.common.DateFormats
import app.taskdav.ui.common.DockScrollPadding
import app.taskdav.ui.common.ExpressiveExtendedFab
import app.taskdav.ui.common.ExpressiveFilterChip
import app.taskdav.ui.common.InlineDateTimePicker
import app.taskdav.ui.common.ItemShare
import app.taskdav.ui.common.ConfirmDeleteDialog
import app.taskdav.ui.common.SwipeRevealAction
import app.taskdav.ui.common.SwipeRevealRow
import app.taskdav.ui.common.SyncLoadingBanner
import app.taskdav.ui.common.openEventLink
import app.taskdav.ui.common.resolveEventLink
import app.taskdav.ui.theme.TaskDavRadii
import app.taskdav.ui.theme.TypeColors
import app.taskdav.ui.theme.collectionColorOrDefault
import java.util.Calendar
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CalendarScreen(
    viewModel: CalendarViewModel,
    onOpenTask: (Long) -> Unit,
) {
    val ui by viewModel.ui.collectAsStateWithLifecycle()
    val dayItems by viewModel.dayItems.collectAsStateWithLifecycle()
    val weekItems by viewModel.weekItems.collectAsStateWithLifecycle()
    val upcomingItems by viewModel.upcomingItems.collectAsStateWithLifecycle()
    val monthCells by viewModel.monthCells.collectAsStateWithLifecycle()
    val yearMonths by viewModel.yearMonths.collectAsStateWithLifecycle()
    val googleMonth by viewModel.googleMonth.collectAsStateWithLifecycle()
    val collections by viewModel.collections.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var showFilterDialog by remember { mutableStateOf(false) }

    val eventCollections = remember(collections) {
        collections.filter { it.enabled && (it.supportsVevent || it.supportsVtodo) }
    }
    val todayStart = remember { CalendarViewModel.startOfDay(System.currentTimeMillis()) }
    val selectedOrToday = ui.selectedDayStartMillis ?: todayStart
    val weekStart = ui.visibleWeekStartMillis
    val weekEventDays = remember(weekItems) {
        weekItems.mapNotNull { it.event.dtStartMillis?.let(CalendarViewModel::startOfDay) }.toSet()
    }

    LaunchedEffect(ui.viewMode, ui.selectedDayStartMillis) {
        if (ui.selectedDayStartMillis == null && ui.viewMode == CalendarViewMode.DAILY) {
            viewModel.goToday()
        }
    }

    if (showFilterDialog) {
        EventFilterDialog(
            initial = ui.eventFilter,
            onApply = {
                viewModel.setEventFilter(it)
                showFilterDialog = false
            },
            onDismiss = { showFilterDialog = false },
        )
    }

    ui.scopeDialog?.let { kind ->
        RecurrenceScopeDialog(
            kind = kind,
            onPick = { scope ->
                when (kind) {
                    ScopeDialogKind.SAVE -> viewModel.saveEditorScoped(scope)
                    ScopeDialogKind.DELETE -> viewModel.deleteEditingScoped(scope)
                    ScopeDialogKind.MOVE -> viewModel.confirmMove(scope)
                }
            },
            onDismiss = viewModel::dismissScopeDialog,
        )
    }

    if (ui.showEditor) {
        EventEditorScreen(
            isNew = ui.editingEventId == null,
            summary = ui.editorSummary,
            description = ui.editorDescription,
            location = ui.editorLocation,
            startMillis = ui.editorStartMillis,
            endMillis = ui.editorEndMillis,
            allDay = ui.editorAllDay,
            reminderMinutes = ui.editorReminderMinutes,
            reminderSound = ui.editorReminderSound,
            attendees = ui.editorAttendees,
            collectionId = ui.editorCollectionId,
            collections = collections.forEvents(keep = ui.editorCollectionId),
            recurrence = ui.editorRecurrence,
            error = ui.error,
            onSummary = viewModel::setEditorSummary,
            onDescription = viewModel::setEditorDescription,
            onLocation = viewModel::setEditorLocation,
            onCollection = viewModel::setEditorCollection,
            onRecurrence = viewModel::setEditorRecurrence,
            onStart = viewModel::setEditorStart,
            onEnd = viewModel::setEditorEnd,
            onAllDay = viewModel::setEditorAllDay,
            onReminder = viewModel::setEditorReminder,
            onAttendees = viewModel::setEditorAttendees,
            onDismiss = viewModel::dismissEditor,
            onSave = viewModel::saveEditor,
            onDelete = if (ui.editingEventId != null) viewModel::deleteEditing else null,
            skipDeleteConfirm = ui.editingOccurrenceRid != null,
            onDuplicate = if (ui.editingEventId != null) viewModel::duplicateEditing else null,
            onShare = {
                val matched = listOf(dayItems, weekItems, upcomingItems)
                    .flatten()
                    .map { it.event }
                    .find { it.id == ui.editingEventId }
                val event = matched ?: EventEntity(
                    id = ui.editingEventId ?: 0,
                    uid = "share-draft",
                    href = null,
                    etag = null,
                    collectionId = ui.editorCollectionId ?: 0,
                    summary = ui.editorSummary.ifBlank { context.getString(R.string.calendar_untitled_event) },
                    description = ui.editorDescription.ifBlank { null },
                    location = ui.editorLocation.ifBlank { null },
                    dtStartMillis = ui.editorStartMillis,
                    dtEndMillis = ui.editorEndMillis,
                    allDay = false,
                    rrule = ui.editorRecurrence.toRrule(ui.editorAllDay),
                    icsRaw = null,
                )
                ItemShare.shareEvent(context, event)
            }.takeIf { ui.editingEventId != null },
        )
        return
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        floatingActionButton = {
            Box(modifier = Modifier.navigationBarsPadding().padding(bottom = 72.dp)) {
                ExpressiveExtendedFab(
                    text = stringResource(R.string.calendar_new_event),
                    icon = Icons.Default.Add,
                    onClick = viewModel::openCreate,
                )
            }
        },
    ) { _ ->
        PullToRefreshBox(
            isRefreshing = ui.syncing,
            onRefresh = viewModel::syncNow,
            modifier = Modifier.fillMaxSize(),
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(end = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    CompactHeader(
                        title = stringResource(R.string.calendar_title),
                        modifier = Modifier.weight(1f),
                    )
                    IconButton(onClick = { showFilterDialog = true }) {
                        Icon(
                            Icons.Default.FilterList,
                            contentDescription = stringResource(R.string.calendar_cd_filter),
                            tint = if (ui.eventFilter.isActive) MaterialTheme.colorScheme.primary
                            else LocalContentColor.current,
                        )
                    }
                    IconButton(onClick = viewModel::openViewPicker) {
                        Icon(Icons.Default.Apps, contentDescription = stringResource(R.string.calendar_cd_view))
                    }
                    IconButton(onClick = viewModel::syncNow, enabled = !ui.syncing) {
                        Icon(Icons.Default.Refresh, contentDescription = stringResource(R.string.action_sync))
                    }
                }
                if (ui.syncing) {
                    SyncLoadingBanner(
                        message = ui.syncMessage?.takeIf { it.isNotBlank() }
                            ?: stringResource(R.string.calendar_syncing),
                    )
                }
                CollectionFilterRow(
                    collections = eventCollections,
                    collectionFilter = ui.collectionFilter,
                    onFilter = viewModel::setCollectionFilter,
                )
                val emptyWeekMessage = stringResource(R.string.calendar_empty_week)
                val emptyListMessage = stringResource(R.string.calendar_empty_list)
                val emptyDayMessage = stringResource(R.string.calendar_empty_day)
                val monthHintMessage = stringResource(R.string.calendar_month_hint)
                val swipeThresholdPx = with(androidx.compose.ui.platform.LocalDensity.current) { 72.dp.toPx() }
                // Swipe left/right to move to the next/previous month, week, day or year (depends on the view)
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .pointerInput(ui.viewMode, swipeThresholdPx) {
                            var total = 0f
                            detectHorizontalDragGestures(
                                onDragStart = { total = 0f },
                                onDragCancel = { total = 0f },
                                onDragEnd = {
                                    val dir = when {
                                        total <= -swipeThresholdPx -> 1
                                        total >= swipeThresholdPx -> -1
                                        else -> 0
                                    }
                                    if (dir != 0) {
                                        when (ui.viewMode) {
                                            CalendarViewMode.YEARLY -> viewModel.shiftYear(dir)
                                            CalendarViewMode.MONTHLY,
                                            CalendarViewMode.MONTHLY_AND_DAILY,
                                            CalendarViewMode.GOOGLE_MONTH,
                                            -> viewModel.shiftMonth(dir)
                                            CalendarViewMode.WEEKLY -> viewModel.shiftWeek(dir)
                                            CalendarViewMode.DAILY -> viewModel.shiftDay(dir)
                                            CalendarViewMode.EVENT_LIST -> Unit
                                        }
                                    }
                                    total = 0f
                                },
                            ) { _, dragAmount -> total += dragAmount }
                        },
                ) {
                if (ui.viewMode == CalendarViewMode.GOOGLE_MONTH) {
                    // The grid ends above the "New event" button (button height 56 + its 72 offset + gap)
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .navigationBarsPadding()
                            .padding(bottom = 140.dp),
                    ) {
                        MonthHeader(
                            visibleMonthStart = ui.visibleMonthStartMillis,
                            onPrevMonth = { viewModel.shiftMonth(-1) },
                            onNextMonth = { viewModel.shiftMonth(1) },
                            onToday = viewModel::goToday,
                            onJumpTo = viewModel::jumpToMonth,
                        )
                        GoogleMonthView(
                            cells = googleMonth,
                            todayStart = todayStart,
                            onDayClick = { viewModel.openHourlyDay(it) },
                            onDayLongClick = { day ->
                                viewModel.openCreate(atMillis = day + 9 * 60 * 60 * 1000L)
                            },
                            modifier = Modifier.weight(1f),
                        )
                    }
                } else if (ui.viewMode == CalendarViewMode.WEEKLY) {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .navigationBarsPadding()
                            .padding(bottom = 140.dp),
                    ) {
                        WeekHeader(
                            weekStart = weekStart,
                            onPrev = { viewModel.shiftWeek(-1) },
                            onNext = { viewModel.shiftWeek(1) },
                            onToday = viewModel::goToday,
                        )
                        WeekGridView(
                            weekStart = weekStart,
                            items = weekItems,
                            todayStart = todayStart,
                            onDayClick = { viewModel.openHourlyDay(it) },
                            onCreateAt = { viewModel.openCreate(atMillis = it) },
                            onEdit = { viewModel.openEdit(it.event) },
                            onMove = viewModel::requestMove,
                            modifier = Modifier.weight(1f),
                        )
                    }
                } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = DockScrollPadding,
                ) {
                    when (ui.viewMode) {
                        CalendarViewMode.GOOGLE_MONTH -> Unit
                        CalendarViewMode.YEARLY -> {
                            item {
                                YearHeader(
                                    year = ui.visibleYear,
                                    onPrev = { viewModel.shiftYear(-1) },
                                    onNext = { viewModel.shiftYear(1) },
                                    onToday = viewModel::goToday,
                                    onPickYear = viewModel::jumpToYear,
                                )
                            }
                            item {
                                YearGrid(
                                    year = ui.visibleYear,
                                    months = yearMonths,
                                    todayStart = todayStart,
                                    selectedDayStart = ui.selectedDayStartMillis,
                                    onSelectDay = { viewModel.selectDay(it, switchToMonthDaily = true) },
                                    onSelectMonth = { month ->
                                        viewModel.openMonth(ui.visibleYear, month)
                                    },
                                )
                            }
                        }
                        CalendarViewMode.MONTHLY -> {
                            item {
                                MonthHeader(
                                    visibleMonthStart = ui.visibleMonthStartMillis,
                                    onPrevMonth = { viewModel.shiftMonth(-1) },
                                    onNextMonth = { viewModel.shiftMonth(1) },
                                    onToday = viewModel::goToday,
                                    onJumpTo = viewModel::jumpToMonth,
                                )
                            }
                            item {
                                MonthGrid(
                                    cells = monthCells,
                                    selectedDayStart = ui.selectedDayStartMillis,
                                    todayStart = todayStart,
                                    onSelect = viewModel::selectDay,
                                )
                            }
                            dayAgenda(
                                selectedDay = ui.selectedDayStartMillis,
                                dayItems = dayItems,
                                onOpenTask = onOpenTask,
                                onEdit = { viewModel.openEdit(it.event) },
                                context = context,
                                emptyDayMessage = emptyDayMessage,
                                monthHintMessage = monthHintMessage,
                            )
                        }
                        CalendarViewMode.MONTHLY_AND_DAILY -> {
                            item {
                                MonthHeader(
                                    visibleMonthStart = ui.visibleMonthStartMillis,
                                    onPrevMonth = { viewModel.shiftMonth(-1) },
                                    onNextMonth = { viewModel.shiftMonth(1) },
                                    onToday = viewModel::goToday,
                                    onJumpTo = viewModel::jumpToMonth,
                                )
                            }
                            item {
                                MonthGrid(
                                    cells = monthCells,
                                    selectedDayStart = ui.selectedDayStartMillis,
                                    todayStart = todayStart,
                                    onSelect = viewModel::selectDay,
                                )
                            }
                            dayAgenda(
                                selectedDay = ui.selectedDayStartMillis,
                                dayItems = dayItems,
                                onOpenTask = onOpenTask,
                                onEdit = { viewModel.openEdit(it.event) },
                                context = context,
                                emptyDayMessage = emptyDayMessage,
                                monthHintMessage = monthHintMessage,
                            )
                        }
                        CalendarViewMode.WEEKLY -> {
                            item {
                                WeekHeader(
                                    weekStart = weekStart,
                                    onPrev = { viewModel.shiftWeek(-1) },
                                    onNext = { viewModel.shiftWeek(1) },
                                    onToday = viewModel::goToday,
                                )
                            }
                            item {
                                WeekStrip(
                                    weekStart = weekStart,
                                    selectedDayStart = ui.selectedDayStartMillis,
                                    todayStart = todayStart,
                                    eventDays = weekEventDays,
                                    onSelect = viewModel::selectDay,
                                )
                            }
                            item {
                                Text(
                                    stringResource(R.string.calendar_section_this_week),
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                                )
                            }
                            eventRows(
                                items = weekItems,
                                emptyMessage = emptyWeekMessage,
                                onOpenTask = onOpenTask,
                                onEdit = { viewModel.openEdit(it.event) },
                                context = context,
                            )
                        }
                        CalendarViewMode.DAILY -> {
                            item {
                                DayNavHeader(
                                    dayStart = selectedOrToday,
                                    onPrev = { viewModel.shiftDay(-1) },
                                    onNext = { viewModel.shiftDay(1) },
                                    onToday = viewModel::goToday,
                                )
                            }
                            dayAgenda(
                                selectedDay = selectedOrToday,
                                dayItems = dayItems,
                                onOpenTask = onOpenTask,
                                onEdit = { viewModel.openEdit(it.event) },
                                context = context,
                                requireSelection = false,
                                emptyDayMessage = emptyDayMessage,
                                monthHintMessage = monthHintMessage,
                            )
                        }
                        CalendarViewMode.EVENT_LIST -> {
                            item {
                                Text(
                                    stringResource(R.string.calendar_section_all_events),
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                                )
                            }
                            eventRows(
                                items = upcomingItems,
                                emptyMessage = emptyListMessage,
                                onOpenTask = onOpenTask,
                                onEdit = { viewModel.openEdit(it.event) },
                                context = context,
                            )
                        }
                    }
                }
                }
                }
            }
        }
    }

    if (ui.showHourlyDay) {
        val day = ui.selectedDayStartMillis
            ?: CalendarViewModel.startOfDay(System.currentTimeMillis())
        HourlyDaySchedule(
            dayStartMillis = day,
            items = dayItems,
            onBack = viewModel::dismissHourlyDay,
            onPrevDay = {
                viewModel.shiftDay(-1)
            },
            onNextDay = {
                viewModel.shiftDay(1)
            },
            onCreateAt = { viewModel.openCreate(atMillis = it) },
            onEdit = { viewModel.openEdit(it.event) },
            onMove = viewModel::requestMove,
        )
    }

    if (ui.showViewPicker) {
        CalendarViewPickerDialog(
            selected = ui.viewMode,
            onSelect = viewModel::setViewMode,
            onDismiss = viewModel::dismissViewPicker,
        )
    }
}

@Composable
private fun CollectionFilterRow(
    collections: List<CollectionEntity>,
    collectionFilter: Long?,
    onFilter: (Long?) -> Unit,
) {
    if (collections.isEmpty()) return
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 12.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        ExpressiveFilterChip(
            label = stringResource(R.string.action_all),
            selected = collectionFilter == null,
            onClick = { onFilter(null) },
        )
        collections.forEach { col ->
            ExpressiveFilterChip(
                label = col.displayName,
                selected = collectionFilter == col.id,
                onClick = {
                    onFilter(if (collectionFilter == col.id) null else col.id)
                },
            )
        }
    }
}

private fun LazyListScope.dayAgenda(
    selectedDay: Long?,
    dayItems: List<CalendarDayItem>,
    onOpenTask: (Long) -> Unit,
    onEdit: (CalendarDayItem) -> Unit,
    context: android.content.Context,
    emptyDayMessage: String,
    monthHintMessage: String,
    requireSelection: Boolean = true,
) {
    if (requireSelection && selectedDay == null) {
        item {
            Text(
                monthHintMessage,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f),
            )
        }
        return
    }
    val day = selectedDay ?: return
    item {
        Text(
            formatDayTitle(context, day),
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
        )
    }
    eventRows(
        items = dayItems,
        emptyMessage = emptyDayMessage,
        onOpenTask = onOpenTask,
        onEdit = onEdit,
        context = context,
    )
}

private fun LazyListScope.eventRows(
    items: List<CalendarDayItem>,
    emptyMessage: String,
    onOpenTask: (Long) -> Unit,
    onEdit: (CalendarDayItem) -> Unit,
    context: android.content.Context,
) {
    if (items.isEmpty()) {
        item {
            Text(
                emptyMessage,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f),
            )
        }
    } else {
        items(items, key = { "${it.event.id}-${it.event.dtStartMillis}" }) { item ->
            EventRow(
                item = item,
                onEdit = { onEdit(item) },
                onOpenTask = item.linkedTask?.let { task -> { onOpenTask(task.id) } },
                onShare = { ItemShare.shareEvent(context, item.event) },
                modifier = Modifier.padding(horizontal = 12.dp),
            )
        }
    }
}

@Composable
private fun WeekHeader(
    weekStart: Long,
    onPrev: () -> Unit,
    onNext: () -> Unit,
    onToday: () -> Unit,
) {
    val context = LocalContext.current
    val end = weekStart + 6 * CalendarViewModel.DAY_MS
    val label = "${DateFormats.date(context, weekStart)} – ${DateFormats.date(context, end)}"
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(onClick = onPrev) {
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, contentDescription = stringResource(R.string.calendar_cd_prev_week))
        }
        Column(
            modifier = Modifier.weight(1f),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(label, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            TextButton(onClick = onToday) { Text(stringResource(R.string.today)) }
        }
        IconButton(onClick = onNext) {
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = stringResource(R.string.calendar_cd_next_week))
        }
    }
}

@Composable
private fun DayNavHeader(
    dayStart: Long,
    onPrev: () -> Unit,
    onNext: () -> Unit,
    onToday: () -> Unit,
) {
    val context = LocalContext.current
    val isToday = dayStart == CalendarViewModel.startOfDay(System.currentTimeMillis())
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(onClick = onPrev) {
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, contentDescription = stringResource(R.string.calendar_cd_prev_day))
        }
        Column(
            modifier = Modifier.weight(1f),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                formatDayTitle(context, dayStart),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
            )
            if (!isToday) {
                TextButton(onClick = onToday) { Text(stringResource(R.string.today)) }
            }
        }
        IconButton(onClick = onNext) {
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = stringResource(R.string.calendar_cd_next_day))
        }
    }
}

@Composable
private fun MonthHeader(
    visibleMonthStart: Long,
    onPrevMonth: () -> Unit,
    onNextMonth: () -> Unit,
    onToday: () -> Unit,
    onJumpTo: (year: Int, monthIndex: Int) -> Unit,
) {
    var showPicker by remember { mutableStateOf(false) }
    val title = remember(visibleMonthStart, Locale.getDefault()) {
        val cal = Calendar.getInstance().apply { timeInMillis = visibleMonthStart }
        val month = cal.getDisplayName(Calendar.MONTH, Calendar.LONG, Locale.getDefault())
        val year = cal.get(Calendar.YEAR)
        "$month $year"
    }
    val isCurrentMonth = remember(visibleMonthStart) {
        val sel = Calendar.getInstance().apply { timeInMillis = visibleMonthStart }
        val now = Calendar.getInstance()
        sel.get(Calendar.YEAR) == now.get(Calendar.YEAR) &&
            sel.get(Calendar.MONTH) == now.get(Calendar.MONTH)
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(onClick = onPrevMonth) {
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, contentDescription = stringResource(R.string.calendar_cd_prev_month))
        }
        Column(
            modifier = Modifier.weight(1f),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            // Tap the month/year to jump to another month quickly
            Text(
                title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.clickable { showPicker = true }.padding(horizontal = 12.dp, vertical = 6.dp),
            )
            if (!isCurrentMonth) {
                TextButton(onClick = onToday) { Text(stringResource(R.string.today)) }
            }
        }
        IconButton(onClick = onNextMonth) {
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = stringResource(R.string.calendar_cd_next_month))
        }
    }
    if (showPicker) {
        val cal = remember(visibleMonthStart) { Calendar.getInstance().apply { timeInMillis = visibleMonthStart } }
        MonthYearPickerDialog(
            initialYear = cal.get(Calendar.YEAR),
            initialMonth = cal.get(Calendar.MONTH),
            showMonths = true,
            onPick = { year, month ->
                showPicker = false
                onJumpTo(year, month)
            },
            onDismiss = { showPicker = false },
        )
    }
}

@Composable
private fun MonthGrid(
    cells: List<MonthDayCell>,
    selectedDayStart: Long?,
    todayStart: Long,
    onSelect: (Long) -> Unit,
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
    Column(modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)) {
        Row(modifier = Modifier.fillMaxWidth()) {
            weekdays.forEach { label ->
                Text(
                    label,
                    modifier = Modifier.weight(1f),
                    textAlign = TextAlign.Center,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.55f),
                )
            }
        }
        Spacer(modifier = Modifier.height(4.dp))
        cells.chunked(7).forEach { week ->
            Row(modifier = Modifier.fillMaxWidth()) {
                week.forEach { cell ->
                    MonthDayCellView(
                        cell = cell,
                        selected = cell.dayStartMillis == selectedDayStart,
                        isToday = cell.dayStartMillis == todayStart,
                        onClick = { onSelect(cell.dayStartMillis) },
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
    }
}

@Composable
private fun MonthDayCellView(
    cell: MonthDayCell,
    selected: Boolean,
    isToday: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val muted = !cell.inCurrentMonth
    Box(
        modifier = modifier
            .aspectRatio(1f)
            .padding(2.dp)
            .clip(RoundedCornerShape(TaskDavRadii.chip))
            .then(
                when {
                    isToday -> Modifier.background(MaterialTheme.colorScheme.primary)
                    selected -> Modifier.background(MaterialTheme.colorScheme.primaryContainer)
                    else -> Modifier.background(MaterialTheme.colorScheme.surfaceContainerLowest)
                },
            )
            .clickable(onClick = onClick),
    ) {
        // Day number is always dead-center in the cell (same for every day).
        Box(
            modifier = Modifier
                .align(Alignment.Center)
                .size(32.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                cell.dayOfMonth.toString(),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = if (isToday || selected) FontWeight.Bold else FontWeight.Medium,
                textAlign = TextAlign.Center,
                color = when {
                    isToday -> MaterialTheme.colorScheme.onPrimary
                    selected -> MaterialTheme.colorScheme.onPrimaryContainer
                    muted -> MaterialTheme.colorScheme.onSurface.copy(alpha = 0.28f)
                    else -> MaterialTheme.colorScheme.onSurface
                },
            )
        }
        // Bottom lane: timed events as dots, all-day events as bars below the dots.
        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .padding(bottom = 2.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Row(
                modifier = Modifier.height(5.dp),
                horizontalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                cell.eventColorsArgb.forEach { argb ->
                    val color = collectionColorOrDefault(argb)
                    Box(
                        modifier = Modifier
                            .size(5.dp)
                            .clip(CircleShape)
                            .background(
                                when {
                                    isToday -> color
                                    muted -> color.copy(alpha = 0.35f)
                                    else -> color
                                },
                            ),
                    )
                }
            }
            cell.allDayColorsArgb.forEach { argb ->
                val color = collectionColorOrDefault(argb)
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 6.dp)
                        .height(3.dp)
                        .clip(RoundedCornerShape(2.dp))
                        .background(if (muted) color.copy(alpha = 0.35f) else color),
                )
            }
        }
    }
}

@Composable
private fun EventRow(
    item: CalendarDayItem,
    onEdit: () -> Unit,
    onOpenTask: (() -> Unit)?,
    onShare: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val event = item.event
    val color = collectionColorOrDefault(item.collection?.colorArgb, TypeColors.event)
    val linkAction = remember(event.location, event.description, context) {
        resolveEventLink(context, event.location, event.description)
    }

    SwipeRevealRow(
        modifier = modifier,
        actions = { close ->
            SwipeRevealAction(
                icon = Icons.Default.Edit,
                contentDescription = stringResource(R.string.action_edit),
                onClick = {
                    onEdit()
                    close()
                },
                containerColor = MaterialTheme.colorScheme.primaryContainer,
                contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
            )
            if (onShare != null) {
                SwipeRevealAction(
                    icon = Icons.Default.Share,
                    contentDescription = stringResource(R.string.action_share),
                    onClick = {
                        onShare()
                        close()
                    },
                )
            }
            if (linkAction != null) {
                SwipeRevealAction(
                    icon = linkAction.icon,
                    contentDescription = linkAction.label,
                    onClick = {
                        openEventLink(context, event.location, event.description)
                        close()
                    },
                )
            }
        },
        content = { toggleReveal ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(onClick = toggleReveal)
                    .padding(vertical = 8.dp, horizontal = 12.dp),
                verticalAlignment = Alignment.Top,
            ) {
                Box(
                    modifier = Modifier
                        .padding(top = 2.dp, end = 12.dp)
                        .width(5.dp)
                        .clip(RoundedCornerShape(2.dp))
                        .background(color)
                        .padding(vertical = 28.dp),
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(event.summary, style = MaterialTheme.typography.titleMedium, maxLines = 2)
                    app.taskdav.domain.AttendeeFormat.withLine(context, event.attendees)?.let { withText ->
                        Text(
                            withText,
                            style = MaterialTheme.typography.bodyMedium,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Text(
                        timeLabel(context, event),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.75f),
                    )
                    event.description?.takeIf { it.isNotBlank() }?.let { details ->
                        Text(
                            details,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f),
                            maxLines = 3,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    val linkedTaskMeta = item.linkedTask?.let { task ->
                        context.getString(R.string.calendar_linked_task, task.summary)
                    }
                    val meta = buildList {
                        item.collection?.displayName?.let { add(it) }
                        linkedTaskMeta?.let { add(it) }
                    }.joinToString(" · ")
                    if (meta.isNotEmpty()) {
                        Text(
                            meta,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    event.location?.takeIf { it.isNotBlank() }?.let { loc ->
                        Text(
                            loc,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.clickable { openEventLink(context, loc, null) },
                        )
                    }
                    if (onOpenTask != null) {
                        TextButton(
                            onClick = onOpenTask,
                            contentPadding = PaddingValues(horizontal = 0.dp, vertical = 0.dp),
                        ) {
                            Text(stringResource(R.string.calendar_open_task))
                        }
                    }
                }
            }
        },
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun EventEditorScreen(
    isNew: Boolean,
    summary: String,
    description: String,
    location: String,
    startMillis: Long,
    endMillis: Long,
    allDay: Boolean,
    reminderMinutes: Int?,
    reminderSound: Boolean,
    attendees: String,
    collectionId: Long?,
    collections: List<CollectionEntity>,
    recurrence: EventRecurrence.EditState,
    error: String?,
    onSummary: (String) -> Unit,
    onDescription: (String) -> Unit,
    onLocation: (String) -> Unit,
    onCollection: (Long) -> Unit,
    onRecurrence: (EventRecurrence.EditState) -> Unit,
    onStart: (Long) -> Unit,
    onEnd: (Long) -> Unit,
    onAllDay: (Boolean) -> Unit,
    onReminder: (Int?, Boolean) -> Unit,
    onAttendees: (String) -> Unit,
    onDismiss: () -> Unit,
    onSave: () -> Unit,
    onDelete: (() -> Unit)?,
    skipDeleteConfirm: Boolean = false,
    onDuplicate: (() -> Unit)? = null,
    onShare: (() -> Unit)? = null,
) {
    var collectionExpanded by remember { mutableStateOf(false) }
    var showDeleteConfirm by remember { mutableStateOf(false) }
    val selected = collections.find { it.id == collectionId }

    BackHandler(enabled = LocalHomeBackEnabled.current) {
        if (showDeleteConfirm) {
            showDeleteConfirm = false
        } else {
            onDismiss()
        }
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = { Text(stringResource(if (isNew) R.string.calendar_new_event else R.string.calendar_edit_event)) },
                navigationIcon = {
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.back))
                    }
                },
                actions = {
                    if (onShare != null) {
                        IconButton(onClick = onShare) {
                            Icon(Icons.Default.Share, contentDescription = stringResource(R.string.action_share))
                        }
                    }
                    TextButton(onClick = onSave) {
                        Text(stringResource(R.string.action_save))
                    }
                },
            )
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            OutlinedTextField(
                value = summary,
                onValueChange = onSummary,
                modifier = Modifier.fillMaxWidth(),
                label = { Text(stringResource(R.string.event_editor_title)) },
                singleLine = true,
            )
            OutlinedTextField(
                value = description,
                onValueChange = onDescription,
                modifier = Modifier.fillMaxWidth(),
                label = { Text(stringResource(R.string.event_editor_description)) },
                minLines = 3,
            )
            if (collections.isNotEmpty()) {
                ExposedDropdownMenuBox(
                    expanded = collectionExpanded,
                    onExpandedChange = { collectionExpanded = it },
                ) {
                    OutlinedTextField(
                        value = selected?.displayName ?: stringResource(R.string.linked_calendar),
                        onValueChange = {},
                        readOnly = true,
                        label = { Text(stringResource(R.string.event_editor_calendar)) },
                        trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(collectionExpanded) },
                        modifier = Modifier
                            .menuAnchor(MenuAnchorType.PrimaryNotEditable)
                            .fillMaxWidth(),
                    )
                    ExposedDropdownMenu(
                        expanded = collectionExpanded,
                        onDismissRequest = { collectionExpanded = false },
                    ) {
                        collections.forEach { col ->
                            DropdownMenuItem(
                                text = { Text(col.displayName) },
                                onClick = {
                                    onCollection(col.id)
                                    collectionExpanded = false
                                },
                            )
                        }
                    }
                }
            }

            Text(
                stringResource(R.string.event_editor_when),
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    stringResource(R.string.all_day),
                    style = MaterialTheme.typography.bodyLarge,
                    modifier = Modifier.weight(1f),
                )
                androidx.compose.material3.Switch(
                    checked = allDay,
                    onCheckedChange = onAllDay,
                )
            }
            InlineDateTimePicker(
                label = stringResource(R.string.event_editor_starts),
                valueMillis = startMillis,
                onValueChange = onStart,
                showTime = !allDay,
            )
            InlineDateTimePicker(
                label = stringResource(R.string.event_editor_ends),
                valueMillis = endMillis,
                onValueChange = onEnd,
                showTime = !allDay,
            )
            app.taskdav.ui.common.ReminderPicker(
                minutes = reminderMinutes,
                sound = reminderSound,
                onChange = onReminder,
            )
            app.taskdav.ui.contacts.AttendeePicker(
                attendees = attendees,
                onChange = onAttendees,
            )

            Text(
                stringResource(R.string.event_editor_location),
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            OutlinedTextField(
                value = location,
                onValueChange = onLocation,
                modifier = Modifier.fillMaxWidth(),
                label = { Text(stringResource(R.string.event_editor_location_label)) },
                singleLine = true,
                placeholder = { Text(stringResource(R.string.event_editor_location_placeholder)) },
                trailingIcon = {
                    if (location.isNotBlank()) {
                        val ctx = androidx.compose.ui.platform.LocalContext.current
                        IconButton(onClick = { openEventLink(ctx, location, null) }) {
                            Icon(
                                Icons.Default.Place,
                                contentDescription = stringResource(R.string.link_open_maps),
                            )
                        }
                    }
                },
            )

            RecurrencePicker(
                state = recurrence,
                startMillis = startMillis,
                onChange = onRecurrence,
            )

            error?.let {
                Text(it, color = MaterialTheme.colorScheme.error)
            }
            if (onDuplicate != null) {
                Spacer(modifier = Modifier.height(8.dp))
                OutlinedButton(onClick = onDuplicate, modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.event_editor_duplicate))
                }
            }
            if (onDelete != null) {
                Spacer(modifier = Modifier.height(8.dp))
                TextButton(onClick = { if (skipDeleteConfirm) onDelete() else showDeleteConfirm = true }) {
                    Text(stringResource(R.string.event_editor_delete), color = MaterialTheme.colorScheme.error)
                }
            }
            Spacer(modifier = Modifier.height(48.dp))
        }
    }

    if (showDeleteConfirm && onDelete != null) {
        ConfirmDeleteDialog(
            title = stringResource(R.string.event_delete_title),
            body = stringResource(R.string.event_delete_body),
            onConfirm = {
                showDeleteConfirm = false
                onDelete()
            },
            onDismiss = { showDeleteConfirm = false },
        )
    }
}

private fun timeLabel(context: android.content.Context, event: EventEntity): String {
    if (event.allDay) return context.getString(R.string.all_day)
    val start = event.dtStartMillis ?: return context.getString(R.string.no_time)
    val end = event.dtEndMillis
    return buildString {
        append(DateFormats.dateTime(context, start))
        if (end != null) {
            append(" – ")
            val sameDay = CalendarViewModel.startOfDay(start) == CalendarViewModel.startOfDay(end)
            if (sameDay) append(DateFormats.time(context, end))
            else append(DateFormats.dateTime(context, end))
        }
    }
}

private fun formatDayTitle(context: android.content.Context, dayStart: Long): String {
    val cal = Calendar.getInstance().apply { timeInMillis = dayStart }
    val today = CalendarViewModel.startOfDay(System.currentTimeMillis())
    return when (dayStart) {
        today -> context.getString(R.string.today)
        today - CalendarViewModel.DAY_MS -> context.getString(R.string.yesterday)
        today + CalendarViewModel.DAY_MS -> context.getString(R.string.tomorrow)
        else -> {
            val day = cal.getDisplayName(Calendar.DAY_OF_WEEK, Calendar.LONG, Locale.getDefault())
            val month = cal.getDisplayName(Calendar.MONTH, Calendar.SHORT, Locale.getDefault())
            val d = cal.get(Calendar.DAY_OF_MONTH)
            "$day, $d $month"
        }
    }
}
