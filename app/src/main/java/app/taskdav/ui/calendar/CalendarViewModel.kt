package app.taskdav.ui.calendar

import android.app.Application
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import app.taskdav.R
import app.taskdav.caldav.FriendlyErrors
import app.taskdav.TaskDavApp
import app.taskdav.data.CalendarViewMode
import app.taskdav.data.CollectionEntity
import app.taskdav.data.EventEntity
import app.taskdav.data.TaskEntity
import app.taskdav.domain.EventRecurrence
import app.taskdav.domain.forEvents
import app.taskdav.domain.TaskRepository
import app.taskdav.sync.CalDavSyncWorker
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.Calendar
import java.util.TimeZone

/** Which part of a recurring event a change applies to. */
enum class RecurrenceScope { THIS, FOLLOWING, ALL }

/** What the "this / following / all" question is about. */
enum class ScopeDialogKind { SAVE, DELETE, MOVE }

/** An occurrence that was dragged to a new time and waits for the scope answer. */
data class PendingMove(
    val uid: String,
    val rid: Long,
    val shownStart: Long,
    val newStart: Long,
    val newEnd: Long,
    val summary: String,
    val location: String?,
    val description: String?,
)

data class CalendarUiState(
    val viewMode: CalendarViewMode = CalendarViewMode.MONTHLY_AND_DAILY,
    val showViewPicker: Boolean = false,
    /** First day of the month currently shown in the grid. */
    val visibleMonthStartMillis: Long = CalendarViewModel.startOfMonthMillis(),
    /** Monday of the week currently shown in weekly view. */
    val visibleWeekStartMillis: Long = CalendarViewModel.startOfWeekMillis(),
    /** Year shown in yearly view. */
    val visibleYear: Int = CalendarViewModel.currentYear(),
    /** Selected day, or null after changing months/weeks until the user picks a day. */
    val selectedDayStartMillis: Long? = CalendarViewModel.startOfDayMillis(),
    val collectionFilter: Long? = null,
    val eventFilter: EventFilter = EventFilter(),
    val syncMessage: String? = null,
    val syncing: Boolean = false,
    val error: String? = null,
    val showEditor: Boolean = false,
    val editingEventId: Long? = null,
    /** Set while a recurring event is open: the start this occurrence originally had in the series. */
    val editingOccurrenceRid: Long? = null,
    /** Raw start (as stored) of the occurrence that was opened, to shift the whole series by the same amount. */
    val editingOccurrenceStart: Long? = null,
    val scopeDialog: ScopeDialogKind? = null,
    val pendingMove: PendingMove? = null,
    val editorSummary: String = "",
    val editorStartMillis: Long = System.currentTimeMillis(),
    val editorEndMillis: Long = System.currentTimeMillis() + CalendarViewModel.DEFAULT_DURATION_MS,
    val editorLocation: String = "",
    val editorDescription: String = "",
    val editorCollectionId: Long? = null,
    val editorRecurrence: EventRecurrence.EditState = EventRecurrence.EditState(),
    /** All-day event: editor start/end hold local midnight of the first and last day (inclusive). */
    val editorAllDay: Boolean = false,
    val editorReminderMinutes: Int? = null,
    val editorReminderSound: Boolean = false,
    /** Attendees as "name<TAB>email" lines. */
    val editorAttendees: String = "",
    /** Full-day hourly timeline (opened by tapping the already-selected date). */
    val showHourlyDay: Boolean = false,
)

data class CalendarDayItem(
    val event: EventEntity,
    val collection: CollectionEntity?,
    val linkedTask: TaskEntity?,
)

data class MonthDayCell(
    val dayStartMillis: Long,
    val dayOfMonth: Int,
    val inCurrentMonth: Boolean,
    /** Calendar colors for events on this day (ARGB), capped for the grid dots. */
    val eventColorsArgb: List<Int>,
    /** Calendar colors of all-day events on this day (ARGB), drawn as bars under the dots. */
    val allDayColorsArgb: List<Int> = emptyList(),
)

/** One line inside a day cell of the Google-style month grid. */
data class MonthEntry(
    val event: EventEntity,
    val colorArgb: Int?,
    val allDay: Boolean,
    /** Local midnight of the first / last day the event covers. */
    val firstDayMillis: Long,
    val lastDayMillis: Long,
)

data class GoogleDayCell(
    val dayStartMillis: Long,
    val dayOfMonth: Int,
    val inCurrentMonth: Boolean,
    val entries: List<MonthEntry>,
)

class CalendarViewModel(
    private val app: Application,
    private val repository: TaskRepository,
) : ViewModel() {
    private val appearanceStore = (app as TaskDavApp).appearanceStore

    /** Calendar chosen in Settings for new events (href), kept in sync with the store. */
    private var defaultCalendarHref: String? = null

    init {
        viewModelScope.launch { appearanceStore.defaultCalendarHref.collect { defaultCalendarHref = it } }
    }

    private val _ui = MutableStateFlow(
        CalendarUiState(syncMessage = repository.lastSyncMessage()),
    )
    val ui: StateFlow<CalendarUiState> = combine(
        _ui,
        appearanceStore.calendarViewMode,
    ) { state, modeId ->
        state.copy(viewMode = CalendarViewMode.fromId(modeId))
    }.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5_000),
        CalendarUiState(syncMessage = repository.lastSyncMessage()),
    )

    val collections: StateFlow<List<CollectionEntity>> = repository.observeCollections()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private val filteredEvents = combine(
        repository.observeEvents(),
        _ui,
    ) { events, state ->
        events.filter {
            (state.collectionFilter == null || it.collectionId == state.collectionFilter) &&
                state.eventFilter.matches(it)
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val monthCells: StateFlow<List<MonthDayCell>> = combine(
        filteredEvents,
        collections,
        _ui,
    ) { events, collections, state ->
        val expanded = expandForMonthGrid(events, state.visibleMonthStartMillis)
        buildMonthCells(state.visibleMonthStartMillis, expanded, collections)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** Month grid with the events of every day (Google-style view); only as many weeks as the month needs. */
    val googleMonth: StateFlow<List<GoogleDayCell>> = combine(
        filteredEvents,
        collections,
        _ui,
    ) { events, collections, state ->
        val expanded = expandForMonthGrid(events, state.visibleMonthStartMillis)
        buildGoogleMonth(state.visibleMonthStartMillis, expanded, collections)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** 12 mini-month grids for the visible year. */
    val yearMonths: StateFlow<List<List<MonthDayCell>>> = combine(
        filteredEvents,
        collections,
        _ui,
    ) { events, collections, state ->
        (Calendar.JANUARY..Calendar.DECEMBER).map { month ->
            val monthStart = Calendar.getInstance().apply {
                set(Calendar.YEAR, state.visibleYear)
                set(Calendar.MONTH, month)
                set(Calendar.DAY_OF_MONTH, 1)
                set(Calendar.HOUR_OF_DAY, 0)
                set(Calendar.MINUTE, 0)
                set(Calendar.SECOND, 0)
                set(Calendar.MILLISECOND, 0)
            }.timeInMillis
            val expanded = expandForMonthGrid(events, monthStart)
            buildMonthCells(monthStart, expanded, collections)
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val dayItems: StateFlow<List<CalendarDayItem>> = combine(
        filteredEvents,
        repository.observeCollections(),
        repository.observeTasks(),
        _ui,
    ) { events, collections, tasks, state ->
        val dayStart = state.selectedDayStartMillis ?: return@combine emptyList()
        val expanded = EventRecurrence.expandAll(events, dayStart, dayStart + DAY_MS, DEFAULT_DURATION_MS)
        mapDayItems(expanded, collections, tasks, dayStart, dayStart + DAY_MS)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** Events for the week currently shown. */
    val weekItems: StateFlow<List<CalendarDayItem>> = combine(
        filteredEvents,
        repository.observeCollections(),
        repository.observeTasks(),
        _ui,
    ) { events, collections, tasks, state ->
        val weekStart = state.visibleWeekStartMillis
        val weekEnd = weekStart + 7 * DAY_MS
        val expanded = EventRecurrence.expandAll(events, weekStart, weekEnd, DEFAULT_DURATION_MS)
        mapDayItems(expanded, collections, tasks, weekStart, weekEnd)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** Upcoming / all events for the simple list view. */
    val upcomingItems: StateFlow<List<CalendarDayItem>> = combine(
        filteredEvents,
        repository.observeCollections(),
        repository.observeTasks(),
    ) { events, collections, tasks ->
        val now = startOfDay(System.currentTimeMillis())
        val rangeEnd = now + 90 * DAY_MS
        val expanded = EventRecurrence.expandAll(events, now, rangeEnd, DEFAULT_DURATION_MS)
        val byCollection = collections.associateBy { it.id }
        val taskByEventUid = tasks
            .filter { !it.linkedEventUid.isNullOrBlank() }
            .associateBy { it.linkedEventUid!!.lowercase() }
        expanded
            .sortedWith(
                compareBy(
                    { it.dtStartMillis ?: Long.MAX_VALUE },
                    { it.summary.lowercase() },
                ),
            )
            .map { event ->
                CalendarDayItem(
                    event = event,
                    collection = byCollection[event.collectionId],
                    linkedTask = taskByEventUid[event.uid.lowercase()],
                )
            }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    init {
        val appRef = app as TaskDavApp
        appRef.takeStickyPendingEvent()?.let { pending ->
            openCreatePrefilled(
                title = pending.title,
                description = pending.description,
                location = pending.location,
                beginMillis = pending.beginMillis,
                endMillis = pending.endMillis,
            )
        }
        viewModelScope.launch {
            appRef.calendarJumpDay.collect { day ->
                if (day != null) {
                    appRef.calendarJumpDay.value = null
                    selectDay(day)
                }
            }
        }
        viewModelScope.launch {
            appRef.pendingEventCompose.collect { pending ->
                openCreatePrefilled(
                    title = pending.title,
                    description = pending.description,
                    location = pending.location,
                    beginMillis = pending.beginMillis,
                    endMillis = pending.endMillis,
                )
            }
        }
    }

    fun openViewPicker() = _ui.update { it.copy(showViewPicker = true) }
    fun dismissViewPicker() = _ui.update { it.copy(showViewPicker = false) }

    fun setViewMode(mode: CalendarViewMode) {
        viewModelScope.launch {
            appearanceStore.setCalendarViewMode(mode.id)
            _ui.update { state ->
                val needsDay = state.selectedDayStartMillis == null &&
                    mode != CalendarViewMode.YEARLY &&
                    mode != CalendarViewMode.EVENT_LIST &&
                    mode != CalendarViewMode.MONTHLY &&
                    mode != CalendarViewMode.GOOGLE_MONTH &&
                    mode != CalendarViewMode.WEEKLY
                val today = startOfDay(System.currentTimeMillis())
                state.copy(
                    showViewPicker = false,
                    selectedDayStartMillis = if (needsDay) today else state.selectedDayStartMillis,
                    visibleMonthStartMillis = if (needsDay) {
                        startOfMonth(today)
                    } else {
                        state.visibleMonthStartMillis
                    },
                    visibleWeekStartMillis = if (mode == CalendarViewMode.WEEKLY &&
                        state.selectedDayStartMillis == null
                    ) {
                        startOfWeek(today)
                    } else if (needsDay) {
                        startOfWeek(today)
                    } else {
                        state.visibleWeekStartMillis
                    },
                    visibleYear = if (needsDay) yearOf(today) else state.visibleYear,
                )
            }
        }
    }

    fun selectDay(dayStartMillis: Long, switchToMonthDaily: Boolean = false) {
        val day = startOfDay(dayStartMillis)
        viewModelScope.launch {
            if (switchToMonthDaily) {
                appearanceStore.setCalendarViewMode(CalendarViewMode.MONTHLY_AND_DAILY.id)
            }
            val alreadySelected = _ui.value.selectedDayStartMillis == day
            _ui.update {
                it.copy(
                    selectedDayStartMillis = day,
                    visibleMonthStartMillis = startOfMonth(day),
                    visibleWeekStartMillis = startOfWeek(day),
                    visibleYear = yearOf(day),
                    showHourlyDay = alreadySelected,
                    error = null,
                )
            }
        }
    }

    fun dismissHourlyDay() {
        _ui.update { it.copy(showHourlyDay = false) }
    }

    fun openHourlyDay(dayStartMillis: Long? = null) {
        val day = startOfDay(dayStartMillis ?: _ui.value.selectedDayStartMillis
            ?: System.currentTimeMillis())
        _ui.update {
            it.copy(
                selectedDayStartMillis = day,
                visibleMonthStartMillis = startOfMonth(day),
                visibleWeekStartMillis = startOfWeek(day),
                visibleYear = yearOf(day),
                showHourlyDay = true,
                error = null,
            )
        }
    }

    fun shiftMonth(deltaMonths: Int) {
        _ui.update { state ->
            val cal = Calendar.getInstance().apply {
                timeInMillis = state.visibleMonthStartMillis
                set(Calendar.DAY_OF_MONTH, 1)
                add(Calendar.MONTH, deltaMonths)
            }
            state.copy(
                visibleMonthStartMillis = startOfDay(cal.timeInMillis),
                visibleYear = cal.get(Calendar.YEAR),
                selectedDayStartMillis = null,
                showHourlyDay = false,
                error = null,
            )
        }
    }

    /** Jumps to a month in the current view mode (from the month/year picker). */
    fun jumpToMonth(year: Int, monthIndex: Int) {
        val monthStart = Calendar.getInstance().apply {
            set(Calendar.YEAR, year)
            set(Calendar.MONTH, monthIndex)
            set(Calendar.DAY_OF_MONTH, 1)
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis
        _ui.update {
            it.copy(
                visibleMonthStartMillis = monthStart,
                visibleYear = year,
                selectedDayStartMillis = null,
                showHourlyDay = false,
                error = null,
            )
        }
    }

    fun jumpToYear(year: Int) {
        _ui.update { it.copy(visibleYear = year, selectedDayStartMillis = null, showHourlyDay = false, error = null) }
    }

    fun shiftYear(deltaYears: Int) {
        _ui.update { state ->
            state.copy(
                visibleYear = state.visibleYear + deltaYears,
                selectedDayStartMillis = null,
                showHourlyDay = false,
                error = null,
            )
        }
    }

    fun shiftDay(deltaDays: Int) {
        _ui.update { state ->
            val base = state.selectedDayStartMillis ?: startOfDay(System.currentTimeMillis())
            val day = base + deltaDays * DAY_MS
            state.copy(
                selectedDayStartMillis = day,
                visibleMonthStartMillis = startOfMonth(day),
                visibleWeekStartMillis = startOfWeek(day),
                visibleYear = yearOf(day),
                // Keep hourly schedule open while flipping days
            )
        }
    }

    fun shiftWeek(deltaWeeks: Int) {
        _ui.update { state ->
            val weekStart = state.visibleWeekStartMillis + deltaWeeks * 7 * DAY_MS
            state.copy(
                visibleWeekStartMillis = weekStart,
                visibleMonthStartMillis = startOfMonth(weekStart),
                visibleYear = yearOf(weekStart),
                selectedDayStartMillis = null,
                showHourlyDay = false,
                error = null,
            )
        }
    }

    fun goToday() {
        val today = startOfDay(System.currentTimeMillis())
        _ui.update {
            it.copy(
                selectedDayStartMillis = today,
                visibleMonthStartMillis = startOfMonth(today),
                visibleWeekStartMillis = startOfWeek(today),
                visibleYear = yearOf(today),
                error = null,
            )
        }
    }

    fun openMonth(year: Int, monthIndex: Int) {
        val monthStart = Calendar.getInstance().apply {
            set(Calendar.YEAR, year)
            set(Calendar.MONTH, monthIndex)
            set(Calendar.DAY_OF_MONTH, 1)
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis
        viewModelScope.launch {
            appearanceStore.setCalendarViewMode(CalendarViewMode.MONTHLY_AND_DAILY.id)
            _ui.update {
                it.copy(
                    visibleMonthStartMillis = monthStart,
                    visibleYear = year,
                    selectedDayStartMillis = null,
                    error = null,
                )
            }
        }
    }

    fun setEventFilter(filter: EventFilter) {
        _ui.update { it.copy(eventFilter = filter) }
    }

    fun setCollectionFilter(id: Long?) {
        _ui.update { it.copy(collectionFilter = id) }
    }

    fun syncNow() {
        viewModelScope.launch {
            _ui.update { it.copy(syncing = true, error = null) }
            try {
                val msg = repository.syncNow()
                _ui.update { it.copy(syncing = false, syncMessage = msg) }
            } catch (e: Exception) {
                _ui.update {
                    it.copy(
                        syncing = false,
                        error = FriendlyErrors.exception(e),
                        syncMessage = repository.lastSyncMessage(),
                    )
                }
            }
        }
    }

    fun openCreate(atMillis: Long? = null) {
        val day = _ui.value.selectedDayStartMillis
            ?: startOfDay(System.currentTimeMillis())
        val start = atMillis ?: (day + 10 * 60 * 60 * 1000L) // default 10:00
        openCreatePrefilled(
            title = "",
            description = "",
            location = "",
            beginMillis = start,
            endMillis = start + DEFAULT_DURATION_MS,
        )
    }

    fun openCreatePrefilled(
        title: String = "",
        description: String = "",
        location: String = "",
        beginMillis: Long? = null,
        endMillis: Long? = null,
    ) {
        val day = _ui.value.selectedDayStartMillis
            ?: startOfDay(System.currentTimeMillis())
        val start = beginMillis ?: (day + 10 * 60 * 60 * 1000L)
        val end = endMillis?.coerceAtLeast(start + MIN_DURATION_MS) ?: (start + DEFAULT_DURATION_MS)
        val cols = collections.value.forEvents()
        _ui.update {
            it.copy(
                showEditor = true,
                editingEventId = null,
                editorSummary = title,
                editorStartMillis = start,
                editorEndMillis = end,
                editorLocation = location,
                editorDescription = description,
                editorCollectionId = it.collectionFilter?.takeIf { f -> cols.any { c -> c.id == f } }
                    ?: cols.firstOrNull { c -> c.href == defaultCalendarHref }?.id
                    ?: cols.firstOrNull()?.id,
                editorRecurrence = EventRecurrence.EditState(),
                editorAllDay = false,
                editorReminderMinutes = null,
                editorReminderSound = false,
                editorAttendees = "",
                error = if (cols.isEmpty()) {
                    app.getString(R.string.calendar_error_no_calendar)
                } else {
                    null
                },
                selectedDayStartMillis = startOfDay(start),
                showHourlyDay = false,
            )
        }
    }

    fun openEdit(event: EventEntity) {
        viewModelScope.launch {
            val master = repository.getEventByUid(event.uid) ?: event
            // Recurring: the editor shows the tapped occurrence (its own time and, if changed, its own text)
            val recurring = !master.rrule.isNullOrBlank()
            val shown = if (recurring) event else master
            var start = shown.dtStartMillis ?: System.currentTimeMillis()
            var end = shown.dtEndMillis ?: (start + DEFAULT_DURATION_MS)
            if (master.allDay) {
                // Stored as UTC midnight with exclusive end; editor shows local first/last day.
                val rawStart = start
                start = utcDateToLocalMidnight(rawStart)
                end = if (shown.dtEndMillis != null && shown.dtEndMillis > rawStart) {
                    addDays(utcDateToLocalMidnight(shown.dtEndMillis), -1).coerceAtLeast(start)
                } else {
                    start
                }
            }
            _ui.update {
                it.copy(
                    showEditor = true,
                    editingEventId = master.id,
                    editingOccurrenceRid = if (recurring) (event.occurrenceRid ?: event.dtStartMillis) else null,
                    editingOccurrenceStart = if (recurring) event.dtStartMillis else null,
                    scopeDialog = null,
                    editorSummary = shown.summary,
                    editorStartMillis = start,
                    editorEndMillis = end,
                    editorLocation = shown.location.orEmpty(),
                    editorDescription = shown.description.orEmpty(),
                    editorCollectionId = master.collectionId,
                    editorRecurrence = EventRecurrence.fromRrule(master.rrule),
                    editorAllDay = master.allDay,
                    editorReminderMinutes = master.reminderMinutes,
                    editorReminderSound = master.reminderSound,
                    editorAttendees = master.attendees.orEmpty(),
                    error = null,
                )
            }
        }
    }

    /** Turns the open editor into a new event with the same content; saving creates the copy. */
    fun duplicateEditing() {
        _ui.update { it.copy(editingEventId = null, editingOccurrenceRid = null, editingOccurrenceStart = null, error = null) }
    }

    fun dismissEditor() {
        _ui.update {
            it.copy(
                showEditor = false, editingEventId = null, editingOccurrenceRid = null,
                editingOccurrenceStart = null, scopeDialog = null, error = null,
            )
        }
    }

    fun dismissScopeDialog() = _ui.update { it.copy(scopeDialog = null, pendingMove = null) }

    fun setEditorSummary(v: String) = _ui.update { it.copy(editorSummary = v) }
    fun setEditorLocation(v: String) = _ui.update { it.copy(editorLocation = v) }
    fun setEditorDescription(v: String) = _ui.update { it.copy(editorDescription = v) }
    fun setEditorCollection(id: Long) = _ui.update { it.copy(editorCollectionId = id) }
    fun setEditorRecurrence(state: EventRecurrence.EditState) =
        _ui.update { it.copy(editorRecurrence = state) }
    fun setEditorStart(millis: Long) = _ui.update {
        if (it.editorAllDay) {
            val day = startOfDay(millis)
            it.copy(editorStartMillis = day, editorEndMillis = it.editorEndMillis.coerceAtLeast(day))
        } else {
            it.copy(
                editorStartMillis = millis,
                editorEndMillis = millis + DEFAULT_DURATION_MS,
            )
        }
    }
    fun setEditorEnd(millis: Long) = _ui.update {
        if (it.editorAllDay) {
            it.copy(editorEndMillis = startOfDay(millis).coerceAtLeast(it.editorStartMillis))
        } else {
            it.copy(editorEndMillis = millis.coerceAtLeast(it.editorStartMillis + MIN_DURATION_MS))
        }
    }
    fun setEditorReminder(minutes: Int?, sound: Boolean) =
        _ui.update { it.copy(editorReminderMinutes = minutes, editorReminderSound = sound) }
    fun setEditorAttendees(attendees: String) = _ui.update { it.copy(editorAttendees = attendees) }
    fun setEditorAllDay(allDay: Boolean) = _ui.update {
        if (allDay == it.editorAllDay) return@update it
        if (allDay) {
            val startDay = startOfDay(it.editorStartMillis)
            it.copy(
                editorAllDay = true,
                editorStartMillis = startDay,
                editorEndMillis = startOfDay(it.editorEndMillis).coerceAtLeast(startDay),
            )
        } else {
            val start = startOfDay(it.editorStartMillis) + 10 * 60 * 60 * 1000L // 10:00
            it.copy(
                editorAllDay = false,
                editorStartMillis = start,
                editorEndMillis = start + DEFAULT_DURATION_MS,
            )
        }
    }

    fun saveEditor() = performSave(null)

    /** Answer of the "this / following / all" question after tapping save on a recurring event. */
    fun saveEditorScoped(scope: RecurrenceScope) = performSave(scope)

    private fun performSave(scope: RecurrenceScope?) {
        viewModelScope.launch {
            val state = _ui.value
            val collectionId = state.editorCollectionId
            if (collectionId == null || collectionId <= 0L) {
                _ui.update { it.copy(error = app.getString(R.string.calendar_error_pick_calendar)) }
                return@launch
            }
            if (state.editorEndMillis < state.editorStartMillis) {
                _ui.update { it.copy(error = app.getString(R.string.calendar_error_end_after_start)) }
                return@launch
            }
            val rrule = state.editorRecurrence.toRrule(state.editorAllDay)
            val allDay = state.editorAllDay
            // All-day: DTSTART = first day, DTEND = day after the last day (exclusive), as UTC midnight dates.
            val startMillis = if (allDay) localDateToUtcMidnight(state.editorStartMillis) else state.editorStartMillis
            val endMillis = if (allDay) {
                localDateToUtcMidnight(addDays(state.editorEndMillis, 1))
            } else {
                state.editorEndMillis
            }
            try {
                val editId = state.editingEventId
                if (editId == null) {
                    repository.createEvent(
                        collectionId = collectionId,
                        summary = state.editorSummary,
                        startMillis = startMillis,
                        endMillis = endMillis,
                        location = state.editorLocation,
                        description = state.editorDescription,
                        rrule = rrule,
                        allDay = allDay,
                        reminderMinutes = state.editorReminderMinutes,
                        reminderSound = state.editorReminderSound,
                        attendees = state.editorAttendees,
                    )
                } else {
                    val existing = repository.getEventByUid(
                        dayItems.value.find { it.event.id == editId }?.event?.uid
                            ?: filteredEvents.value.find { it.id == editId }?.uid
                            ?: return@launch,
                    ) ?: return@launch
                    val rid = state.editingOccurrenceRid
                    val inSeries = rid != null && !existing.rrule.isNullOrBlank()
                    if (inSeries && scope == null) {
                        _ui.update { it.copy(scopeDialog = ScopeDialogKind.SAVE) }
                        return@launch
                    }
                    val seedStart = existing.dtStartMillis ?: startMillis
                    // "This and following" on the first occurrence is the same as "all"
                    val effective = if (inSeries && scope == RecurrenceScope.FOLLOWING && rid!! <= seedStart) {
                        RecurrenceScope.ALL
                    } else {
                        scope
                    }
                    when {
                        inSeries && effective == RecurrenceScope.THIS -> repository.updateOccurrence(
                            uid = existing.uid,
                            rid = rid!!,
                            summary = state.editorSummary,
                            location = state.editorLocation,
                            description = state.editorDescription,
                            startMillis = startMillis,
                            endMillis = endMillis,
                        )
                        inSeries && effective == RecurrenceScope.FOLLOWING -> repository.splitSeries(
                            uid = existing.uid,
                            rid = rid!!,
                            summary = state.editorSummary,
                            startMillis = startMillis,
                            endMillis = endMillis,
                            location = state.editorLocation,
                            description = state.editorDescription,
                            // untouched rule: keep the old one (so COUNT is shared correctly)
                            rrule = if (state.editorRecurrence != EventRecurrence.fromRrule(existing.rrule)) rrule else null,
                            collectionId = collectionId,
                            allDay = allDay,
                            reminderMinutes = state.editorReminderMinutes,
                            reminderSound = state.editorReminderSound,
                            attendees = state.editorAttendees,
                        )
                        else -> {
                            // whole series: shift the series start by what the opened occurrence was moved by
                            val shownRaw = state.editingOccurrenceStart
                            val delta = if (inSeries && shownRaw != null) startMillis - shownRaw else 0L
                            val newStart = if (inSeries) seedStart + delta else startMillis
                            repository.updateEvent(
                                uid = existing.uid,
                                summary = state.editorSummary,
                                startMillis = newStart,
                                endMillis = newStart + (endMillis - startMillis),
                                location = state.editorLocation,
                                description = state.editorDescription,
                                rrule = rrule,
                                updateRrule = true,
                                allDay = allDay,
                                reminderMinutes = state.editorReminderMinutes,
                                reminderSound = state.editorReminderSound,
                                updateReminder = true,
                                attendees = state.editorAttendees,
                                updateAttendees = true,
                                collectionId = collectionId,
                            )
                        }
                    }
                }
                CalDavSyncWorker.enqueueNow(app)
                dismissEditor()
                repository.tryPushLocalChanges()
            } catch (e: Exception) {
                _ui.update { it.copy(error = FriendlyErrors.exception(e)) }
            }
        }
    }

    fun deleteEditing() = performDelete(null)

    fun deleteEditingScoped(scope: RecurrenceScope) = performDelete(scope)

    private fun performDelete(scope: RecurrenceScope?) {
        viewModelScope.launch {
            val state = _ui.value
            val id = state.editingEventId ?: return@launch
            try {
                val rid = state.editingOccurrenceRid
                if (rid != null && scope == null) {
                    _ui.update { it.copy(scopeDialog = ScopeDialogKind.DELETE) }
                    return@launch
                }
                val master = if (rid != null) repository.getEventById(id) else null
                when {
                    rid != null && master != null && scope == RecurrenceScope.THIS ->
                        repository.deleteOccurrence(master.uid, rid)
                    rid != null && master != null && scope == RecurrenceScope.FOLLOWING ->
                        repository.deleteThisAndFollowing(master.uid, rid)
                    else -> repository.deleteEvent(id)
                }
                CalDavSyncWorker.enqueueNow(app)
                dismissEditor()
                repository.tryPushLocalChanges()
            } catch (e: Exception) {
                _ui.update { it.copy(error = FriendlyErrors.exception(e)) }
            }
        }
    }

    /**
     * An event was dragged to a new time. Plain events move right away; for a recurring one the user is asked
     * whether only this occurrence, this and the following, or the whole series moves.
     */
    fun requestMove(item: CalendarDayItem, newStart: Long, newEnd: Long) {
        viewModelScope.launch {
            val master = repository.getEventByUid(item.event.uid) ?: return@launch
            val shownStart = item.event.dtStartMillis ?: return@launch
            if (master.rrule.isNullOrBlank()) {
                try {
                    repository.updateEvent(
                        uid = master.uid,
                        summary = master.summary,
                        startMillis = newStart,
                        endMillis = newEnd,
                        location = master.location,
                        description = master.description,
                    )
                    CalDavSyncWorker.enqueueNow(app)
                    repository.tryPushLocalChanges()
                } catch (e: Exception) {
                    _ui.update { it.copy(error = FriendlyErrors.exception(e)) }
                }
                return@launch
            }
            _ui.update {
                it.copy(
                    scopeDialog = ScopeDialogKind.MOVE,
                    pendingMove = PendingMove(
                        uid = master.uid,
                        rid = item.event.occurrenceRid ?: shownStart,
                        shownStart = shownStart,
                        newStart = newStart,
                        newEnd = newEnd,
                        summary = item.event.summary,
                        location = item.event.location,
                        description = item.event.description,
                    ),
                )
            }
        }
    }

    fun confirmMove(scope: RecurrenceScope) {
        viewModelScope.launch {
            val move = _ui.value.pendingMove ?: return@launch
            _ui.update { it.copy(scopeDialog = null, pendingMove = null) }
            try {
                val master = repository.getEventByUid(move.uid) ?: return@launch
                val seedStart = master.dtStartMillis ?: move.shownStart
                val effective = if (scope == RecurrenceScope.FOLLOWING && move.rid <= seedStart) {
                    RecurrenceScope.ALL
                } else {
                    scope
                }
                when (effective) {
                    RecurrenceScope.THIS -> repository.updateOccurrence(
                        uid = move.uid, rid = move.rid, summary = move.summary, location = move.location,
                        description = move.description, startMillis = move.newStart, endMillis = move.newEnd,
                    )
                    RecurrenceScope.FOLLOWING -> repository.splitSeries(
                        uid = move.uid, rid = move.rid, summary = move.summary,
                        startMillis = move.newStart, endMillis = move.newEnd,
                        location = move.location, description = move.description, rrule = null,
                        collectionId = master.collectionId, allDay = master.allDay,
                        reminderMinutes = master.reminderMinutes, reminderSound = master.reminderSound,
                        attendees = master.attendees,
                    )
                    RecurrenceScope.ALL -> {
                        val delta = move.newStart - move.shownStart
                        repository.updateEvent(
                            uid = move.uid, summary = master.summary,
                            startMillis = seedStart + delta,
                            // keeps the (possibly resized) length of the dragged occurrence
                            endMillis = seedStart + delta + (move.newEnd - move.newStart),
                            location = master.location, description = master.description,
                        )
                    }
                }
                CalDavSyncWorker.enqueueNow(app)
                repository.tryPushLocalChanges()
            } catch (e: Exception) {
                _ui.update { it.copy(error = FriendlyErrors.exception(e)) }
            }
        }
    }

    class Factory(
        private val app: Application,
        private val repository: TaskRepository,
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return CalendarViewModel(app, repository) as T
        }
    }

    companion object {
        const val DAY_MS = 24 * 60 * 60 * 1000L
        const val DEFAULT_DURATION_MS = 60 * 60 * 1000L
        private const val MIN_DURATION_MS = 60 * 1000L

        fun startOfDayMillis(millis: Long = System.currentTimeMillis()): Long = startOfDay(millis)

        fun startOfMonthMillis(millis: Long = System.currentTimeMillis()): Long = startOfMonth(millis)

        fun startOfWeekMillis(millis: Long = System.currentTimeMillis()): Long = startOfWeek(millis)

        fun currentYear(): Int = Calendar.getInstance().get(Calendar.YEAR)

        fun yearOf(millis: Long): Int {
            return Calendar.getInstance().apply { timeInMillis = millis }.get(Calendar.YEAR)
        }

        fun startOfDay(millis: Long): Long {
            val cal = Calendar.getInstance()
            cal.timeInMillis = millis
            cal.set(Calendar.HOUR_OF_DAY, 0)
            cal.set(Calendar.MINUTE, 0)
            cal.set(Calendar.SECOND, 0)
            cal.set(Calendar.MILLISECOND, 0)
            return cal.timeInMillis
        }

        fun startOfMonth(millis: Long): Long {
            val cal = Calendar.getInstance()
            cal.timeInMillis = millis
            cal.set(Calendar.DAY_OF_MONTH, 1)
            cal.set(Calendar.HOUR_OF_DAY, 0)
            cal.set(Calendar.MINUTE, 0)
            cal.set(Calendar.SECOND, 0)
            cal.set(Calendar.MILLISECOND, 0)
            return cal.timeInMillis
        }

        fun startOfWeek(millis: Long): Long {
            val cal = Calendar.getInstance()
            cal.timeInMillis = startOfDay(millis)
            val offset = (cal.get(Calendar.DAY_OF_WEEK) - Calendar.MONDAY + 7) % 7
            cal.add(Calendar.DAY_OF_MONTH, -offset)
            return cal.timeInMillis
        }

        private fun expandForMonthGrid(
            events: List<EventEntity>,
            monthStartMillis: Long,
        ): List<EventEntity> {
            val cal = Calendar.getInstance().apply {
                timeInMillis = monthStartMillis
                set(Calendar.DAY_OF_MONTH, 1)
                set(Calendar.HOUR_OF_DAY, 0)
                set(Calendar.MINUTE, 0)
                set(Calendar.SECOND, 0)
                set(Calendar.MILLISECOND, 0)
            }
            val firstDow = cal.get(Calendar.DAY_OF_WEEK)
            val offset = (firstDow - Calendar.MONDAY + 7) % 7
            cal.add(Calendar.DAY_OF_MONTH, -offset)
            val rangeStart = cal.timeInMillis
            val rangeEnd = rangeStart + 42 * DAY_MS
            return EventRecurrence.expandAll(events, rangeStart, rangeEnd, DEFAULT_DURATION_MS)
        }

        private fun mapDayItems(
            events: List<EventEntity>,
            collections: List<CollectionEntity>,
            tasks: List<TaskEntity>,
            rangeStart: Long,
            rangeEnd: Long,
        ): List<CalendarDayItem> {
            val byCollection = collections.associateBy { it.id }
            val taskByEventUid = tasks
                .filter { !it.linkedEventUid.isNullOrBlank() }
                .associateBy { it.linkedEventUid!!.lowercase() }
            return events
                .asSequence()
                .filter { overlapsDay(it, rangeStart, rangeEnd) }
                .sortedWith(
                    compareBy(
                        { it.allDay },
                        { it.dtStartMillis ?: Long.MAX_VALUE },
                        { it.summary.lowercase() },
                    ),
                )
                .map { event ->
                    CalendarDayItem(
                        event = event,
                        collection = byCollection[event.collectionId],
                        linkedTask = taskByEventUid[event.uid.lowercase()],
                    )
                }
                .toList()
        }

        /** All-day events are stored as UTC midnight of their date; map to local midnight of that date. */
        fun utcDateToLocalMidnight(utcMillis: Long): Long {
            val utc = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply { timeInMillis = utcMillis }
            return Calendar.getInstance().apply {
                clear()
                set(utc.get(Calendar.YEAR), utc.get(Calendar.MONTH), utc.get(Calendar.DAY_OF_MONTH))
            }.timeInMillis
        }

        /** Local date of [localMillis] as UTC midnight (iCalendar DATE value). */
        fun localDateToUtcMidnight(localMillis: Long): Long {
            val local = Calendar.getInstance().apply { timeInMillis = localMillis }
            return Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply {
                clear()
                set(local.get(Calendar.YEAR), local.get(Calendar.MONTH), local.get(Calendar.DAY_OF_MONTH))
            }.timeInMillis
        }

        fun addDays(localMillis: Long, days: Int): Long =
            Calendar.getInstance().apply {
                timeInMillis = localMillis
                add(Calendar.DAY_OF_MONTH, days)
            }.timeInMillis

        /** Local [start, endExclusive) range used to place an event on days. */
        fun displayRange(event: EventEntity): Pair<Long, Long>? {
            val start = event.dtStartMillis ?: return null
            if (event.allDay) {
                val s = utcDateToLocalMidnight(start)
                val e = event.dtEndMillis?.takeIf { it > start }?.let { utcDateToLocalMidnight(it) }
                    ?: addDays(s, 1)
                return s to e.coerceAtLeast(addDays(s, 1))
            }
            val end = if (event.dtEndMillis != null && event.dtEndMillis > start) {
                event.dtEndMillis
            } else {
                start + DEFAULT_DURATION_MS
            }
            return start to end
        }

        fun overlapsDay(event: EventEntity, dayStart: Long, dayEnd: Long): Boolean {
            val (s, e) = displayRange(event) ?: return false
            return s < dayEnd && e > dayStart
        }

        fun buildMonthCells(
            selectedDayMillis: Long,
            events: List<EventEntity>,
            collections: List<CollectionEntity>,
        ): List<MonthDayCell> {
            val cal = Calendar.getInstance().apply {
                timeInMillis = selectedDayMillis
                set(Calendar.DAY_OF_MONTH, 1)
                set(Calendar.HOUR_OF_DAY, 0)
                set(Calendar.MINUTE, 0)
                set(Calendar.SECOND, 0)
                set(Calendar.MILLISECOND, 0)
            }
            val month = cal.get(Calendar.MONTH)
            val year = cal.get(Calendar.YEAR)
            // Align grid to week start (Monday = Calendar.MONDAY)
            val firstDow = cal.get(Calendar.DAY_OF_WEEK)
            val offset = (firstDow - Calendar.MONDAY + 7) % 7
            cal.add(Calendar.DAY_OF_MONTH, -offset)

            val colorByCollection = collections.associate { it.id to (it.colorArgb ?: DEFAULT_CALENDAR_COLOR) }
            val colorsByDay = HashMap<Long, MutableList<Int>>()
            val allDayByDay = HashMap<Long, MutableList<Int>>()
            for (event in events) {
                val (start, endExclusive) = displayRange(event) ?: continue
                val color = colorByCollection[event.collectionId] ?: DEFAULT_CALENDAR_COLOR
                var day = startOfDay(start)
                val last = startOfDay(endExclusive - 1)
                while (day <= last) {
                    val list = (if (event.allDay) allDayByDay else colorsByDay).getOrPut(day) { mutableListOf() }
                    if (list.size < (if (event.allDay) MAX_ALL_DAY_BARS else MAX_EVENT_DOTS)) {
                        list += color
                    }
                    day = addDays(day, 1)
                }
            }

            return List(42) {
                val dayStart = cal.timeInMillis
                val inMonth =
                    cal.get(Calendar.MONTH) == month && cal.get(Calendar.YEAR) == year
                val cell = MonthDayCell(
                    dayStartMillis = dayStart,
                    dayOfMonth = cal.get(Calendar.DAY_OF_MONTH),
                    inCurrentMonth = inMonth,
                    eventColorsArgb = colorsByDay[dayStart].orEmpty(),
                    allDayColorsArgb = allDayByDay[dayStart].orEmpty(),
                )
                cal.add(Calendar.DAY_OF_MONTH, 1)
                cell
            }
        }

        fun buildGoogleMonth(
            monthStartMillis: Long,
            events: List<EventEntity>,
            collections: List<CollectionEntity>,
        ): List<GoogleDayCell> {
            val cal = Calendar.getInstance().apply {
                timeInMillis = monthStartMillis
                set(Calendar.DAY_OF_MONTH, 1)
                set(Calendar.HOUR_OF_DAY, 0)
                set(Calendar.MINUTE, 0)
                set(Calendar.SECOND, 0)
                set(Calendar.MILLISECOND, 0)
            }
            val month = cal.get(Calendar.MONTH)
            val year = cal.get(Calendar.YEAR)
            val offset = (cal.get(Calendar.DAY_OF_WEEK) - Calendar.MONDAY + 7) % 7
            // Always 6 week rows so the grid keeps the same size in every month
            val weeks = 6
            cal.add(Calendar.DAY_OF_MONTH, -offset)

            val colorByCollection = collections.associate { it.id to it.colorArgb }
            val byDay = HashMap<Long, MutableList<MonthEntry>>()
            for (event in events) {
                val (start, endExclusive) = displayRange(event) ?: continue
                var day = startOfDay(start)
                val last = startOfDay(endExclusive - 1)
                val entry = MonthEntry(event, colorByCollection[event.collectionId], event.allDay, day, last)
                while (day <= last) {
                    byDay.getOrPut(day) { mutableListOf() } += entry
                    day = addDays(day, 1)
                }
            }
            return List(weeks * 7) {
                val dayStart = cal.timeInMillis
                val cell = GoogleDayCell(
                    dayStartMillis = dayStart,
                    dayOfMonth = cal.get(Calendar.DAY_OF_MONTH),
                    inCurrentMonth = cal.get(Calendar.MONTH) == month && cal.get(Calendar.YEAR) == year,
                    entries = byDay[dayStart].orEmpty().sortedWith(
                        compareBy(
                            { !it.allDay },
                            { it.event.dtStartMillis ?: Long.MAX_VALUE },
                            { it.event.summary.lowercase() },
                        ),
                    ),
                )
                cal.add(Calendar.DAY_OF_MONTH, 1)
                cell
            }
        }

        private const val MAX_EVENT_DOTS = 3
        private const val MAX_ALL_DAY_BARS = 2
        private const val DEFAULT_CALENDAR_COLOR = 0xFF2B6A4F.toInt()
    }
}
