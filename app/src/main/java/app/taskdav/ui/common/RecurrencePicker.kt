package app.taskdav.ui.common

import android.text.format.DateUtils
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import app.taskdav.R
import app.taskdav.domain.EventRecurrence
import app.taskdav.domain.EventRecurrence.EditState
import app.taskdav.domain.EventRecurrence.End
import app.taskdav.domain.EventRecurrence.Freq
import app.taskdav.domain.EventRecurrence.MonthMode
import app.taskdav.domain.EventRecurrence.Preset
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.TextStyle
import java.util.Locale

private fun localDate(millis: Long): LocalDate =
    Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault()).toLocalDate()

private fun dayName(day: DayOfWeek, style: TextStyle = TextStyle.FULL): String =
    day.getDisplayName(style, Locale.getDefault())

@Composable
private fun ordinalText(nth: Int): String = stringResource(
    when (nth) {
        1 -> R.string.ordinal_1
        2 -> R.string.ordinal_2
        3 -> R.string.ordinal_3
        4 -> R.string.ordinal_4
        5 -> R.string.ordinal_5
        else -> R.string.ordinal_last
    },
)

/** "first" … "fifth", "last", then "6th", "7th" … */
@Composable
private fun workdayOrdinal(n: Int): String =
    if (n == -1 || n in 1..5) ordinalText(n) else stringResource(R.string.repeat_nth_number, n)

@Composable
private fun presetLabel(preset: Preset, start: LocalDate, startMillis: Long): String {
    return when (preset) {
        Preset.NONE -> stringResource(R.string.repeat_none)
        Preset.DAILY -> stringResource(R.string.repeat_daily)
        Preset.WEEKDAYS -> stringResource(R.string.repeat_weekdays)
        Preset.WEEKEND -> stringResource(R.string.repeat_weekend)
        Preset.WEEKLY -> stringResource(R.string.repeat_weekly)
        Preset.MONTHLY_DAY -> stringResource(R.string.repeat_monthly)
        Preset.YEARLY -> stringResource(R.string.repeat_yearly)
        Preset.CUSTOM -> stringResource(R.string.repeat_custom)
    }
}

/** Text for the drop-down button: a preset label, or a description of a custom rule. */
@Composable
private fun currentLabel(state: EditState, start: LocalDate, startMillis: Long): String {
    val preset = EventRecurrence.presetOf(state, start)
    if (state.freq == Freq.OTHER) return stringResource(R.string.repeat_other)
    if (preset != Preset.CUSTOM) return presetLabel(preset, start, startMillis)
    val days = state.weekdays.sortedBy { it.value }.joinToString(", ") { dayName(it, TextStyle.SHORT) }
    return when (state.freq) {
        Freq.DAILY -> stringResource(R.string.repeat_every_n_days, state.interval)
        Freq.WEEKLY ->
            if (state.interval == 1) stringResource(R.string.repeat_weekly_on_days, days)
            else stringResource(R.string.repeat_every_n_weeks_on, state.interval, days)
        Freq.MONTHLY -> {
            val detail = when (state.monthMode) {
                MonthMode.DAY_OF_MONTH -> stringResource(R.string.repeat_detail_day, state.monthDay)
                MonthMode.NTH_WEEKDAY -> stringResource(
                    R.string.repeat_detail_nth, ordinalText(state.nth), dayName(state.nthWeekday),
                )
                MonthMode.LAST_DAY -> stringResource(R.string.repeat_detail_last_day)
                MonthMode.NTH_WORKDAY -> stringResource(R.string.repeat_detail_workday, workdayOrdinal(state.nthWorkday))
            }
            stringResource(R.string.repeat_every_n_months, state.interval) + " · " + detail
        }
        Freq.YEARLY -> stringResource(R.string.repeat_every_n_years, state.interval)
        else -> stringResource(R.string.repeat_none)
    }
}

/** String-based variant for editors that store the raw RRULE (tasks). Hidden without a start date. */
@Composable
fun RecurrencePicker(
    rrule: String?,
    startMillis: Long?,
    allDay: Boolean,
    onChange: (String?) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (startMillis == null) return
    val state = remember(rrule) { EventRecurrence.fromRrule(rrule) }
    RecurrencePicker(
        state = state,
        startMillis = startMillis,
        onChange = { onChange(it.toRrule(allDay)) },
        modifier = modifier,
    )
}

/** Repeat drop-down (presets derived from the start date + custom dialog) and "ends" controls. */
@Composable
fun RecurrencePicker(
    state: EditState,
    startMillis: Long,
    onChange: (EditState) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val start = localDate(startMillis)
    var menuOpen by remember { mutableStateOf(false) }
    var showCustom by remember { mutableStateOf(false) }
    var showUntilPicker by remember { mutableStateOf(false) }

    fun choose(preset: Preset) {
        menuOpen = false
        if (preset == Preset.CUSTOM) {
            showCustom = true
            return
        }
        val fresh = EventRecurrence.stateFor(preset, start)
        onChange(
            if (preset == Preset.NONE) fresh
            else fresh.copy(
                end = state.end, count = state.count, untilMillis = state.untilMillis,
                skipHolidays = state.skipHolidays && preset == Preset.WEEKDAYS,
            ),
        )
    }

    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            stringResource(R.string.event_editor_repeat),
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        androidx.compose.foundation.layout.Box {
            OutlinedButton(onClick = { menuOpen = true }, modifier = Modifier.fillMaxWidth()) {
                Text(currentLabel(state, start, startMillis), modifier = Modifier.weight(1f))
                Text("▾")
            }
            DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                Preset.values().forEach { preset ->
                    DropdownMenuItem(
                        text = { Text(presetLabel(preset, start, startMillis)) },
                        onClick = { choose(preset) },
                    )
                }
            }
        }
        if (state.supportsSkipHolidays) {
            Row(
                modifier = Modifier.fillMaxWidth().clickable { onChange(state.copy(skipHolidays = !state.skipHolidays)) },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Checkbox(
                    checked = state.skipHolidays,
                    onCheckedChange = { onChange(state.copy(skipHolidays = it)) },
                )
                Text(stringResource(R.string.repeat_skip_holidays), style = MaterialTheme.typography.bodyMedium)
            }
        }
        if (state.freq == Freq.OTHER) {
            Text(
                state.otherRrule.orEmpty(),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f),
            )
        }
        if (state.repeats && state.freq != Freq.OTHER) {
            TextButton(onClick = { showCustom = true }) { Text(stringResource(R.string.repeat_edit_custom)) }
            Text(
                stringResource(R.string.repeat_ends),
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                FilterChip(
                    selected = state.end == End.NEVER,
                    onClick = { onChange(state.copy(end = End.NEVER)) },
                    label = { Text(stringResource(R.string.event_editor_ends_never)) },
                )
                FilterChip(
                    selected = state.end == End.COUNT,
                    onClick = { onChange(state.copy(end = End.COUNT)) },
                    label = { Text(stringResource(R.string.event_editor_ends_after_n)) },
                )
                FilterChip(
                    selected = state.end == End.UNTIL,
                    onClick = {
                        val until = state.untilMillis
                            ?: start.plusMonths(3).atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
                        onChange(state.copy(end = End.UNTIL, untilMillis = until))
                    },
                    label = { Text(stringResource(R.string.repeat_ends_on_date)) },
                )
            }
            if (state.end == End.COUNT) {
                OutlinedTextField(
                    value = state.count.toString(),
                    onValueChange = { raw ->
                        val n = raw.filter { it.isDigit() }.toIntOrNull()?.coerceIn(1, 999) ?: 1
                        onChange(state.copy(count = n))
                    },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text(stringResource(R.string.event_editor_occurrences)) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                )
            }
            if (state.end == End.UNTIL) {
                OutlinedButton(onClick = { showUntilPicker = true }) {
                    Text(DateFormats.date(context, state.untilMillis ?: startMillis))
                }
            }
        }
    }

    if (showUntilPicker) {
        AppDatePickerDialog(
            initialMillis = state.untilMillis ?: startMillis,
            onDismiss = { showUntilPicker = false },
            onConfirmUtcMidnight = { utc ->
                showUntilPicker = false
                val day = java.time.Instant.ofEpochMilli(utc).atZone(java.time.ZoneOffset.UTC).toLocalDate()
                onChange(
                    state.copy(
                        end = End.UNTIL,
                        untilMillis = day.atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli(),
                    ),
                )
            },
        )
    }

    if (showCustom) {
        CustomRecurrenceDialog(
            initial = if (state.repeats && state.freq != Freq.OTHER) state
            else EventRecurrence.stateFor(Preset.CUSTOM, start),
            start = start,
            onDismiss = { showCustom = false },
            onConfirm = {
                showCustom = false
                onChange(it)
            },
        )
    }
}

@Composable
private fun <T> MiniDropdown(
    options: List<Pair<T, String>>,
    selected: T,
    onSelect: (T) -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    androidx.compose.foundation.layout.Box {
        OutlinedButton(onClick = { open = true }) {
            Text(options.firstOrNull { it.first == selected }?.second.orEmpty() + " ▾")
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            options.forEach { (value, label) ->
                DropdownMenuItem(text = { Text(label) }, onClick = { open = false; onSelect(value) })
            }
        }
    }
}

@Composable
private fun CustomRecurrenceDialog(
    initial: EditState,
    start: LocalDate,
    onDismiss: () -> Unit,
    onConfirm: (EditState) -> Unit,
) {
    var draft by remember { mutableStateOf(initial) }
    val defaultNth = ((start.dayOfMonth - 1) / 7 + 1).coerceAtMost(4)

    fun setFreq(freq: Freq) {
        draft = when (freq) {
            Freq.WEEKLY -> draft.copy(
                freq = freq,
                weekdays = draft.weekdays.ifEmpty { setOf(start.dayOfWeek) },
            )
            Freq.MONTHLY -> draft.copy(
                freq = freq,
                monthDay = start.dayOfMonth,
                nth = defaultNth,
                nthWeekday = start.dayOfWeek,
            )
            else -> draft.copy(freq = freq)
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.repeat_custom_title)) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(stringResource(R.string.repeat_every))
                    OutlinedTextField(
                        value = draft.interval.toString(),
                        onValueChange = { raw ->
                            val n = raw.filter { it.isDigit() }.take(3).toIntOrNull()?.coerceIn(1, 999) ?: 1
                            draft = draft.copy(interval = n)
                        },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.width(80.dp),
                    )
                }
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    listOf(
                        Freq.DAILY to R.string.repeat_unit_days,
                        Freq.WEEKLY to R.string.repeat_unit_weeks,
                        Freq.MONTHLY to R.string.repeat_unit_months,
                        Freq.YEARLY to R.string.repeat_unit_years,
                    ).forEach { (freq, label) ->
                        FilterChip(
                            selected = draft.freq == freq,
                            onClick = { setFreq(freq) },
                            label = { Text(stringResource(label)) },
                        )
                    }
                }
                if (draft.freq == Freq.WEEKLY) {
                    Text(stringResource(R.string.repeat_on_days), style = MaterialTheme.typography.labelLarge)
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        DayOfWeek.values().forEach { day ->
                            FilterChip(
                                selected = day in draft.weekdays,
                                onClick = {
                                    val next = if (day in draft.weekdays) draft.weekdays - day else draft.weekdays + day
                                    if (next.isNotEmpty()) draft = draft.copy(weekdays = next)
                                },
                                label = { Text(dayName(day, TextStyle.SHORT)) },
                            )
                        }
                    }
                }
                if (draft.freq == Freq.MONTHLY) {
                    MonthModeRow(
                        selected = draft.monthMode == MonthMode.DAY_OF_MONTH,
                        onSelect = { draft = draft.copy(monthMode = MonthMode.DAY_OF_MONTH) },
                    ) {
                        Text(stringResource(R.string.repeat_opt_day_of_month))
                        MiniDropdown(
                            options = (1..31).map { it to it.toString() },
                            selected = draft.monthDay,
                            onSelect = { draft = draft.copy(monthMode = MonthMode.DAY_OF_MONTH, monthDay = it) },
                        )
                    }
                    MonthModeRow(
                        selected = draft.monthMode == MonthMode.NTH_WEEKDAY,
                        onSelect = { draft = draft.copy(monthMode = MonthMode.NTH_WEEKDAY) },
                    ) {
                        MiniDropdown(
                            options = listOf(1, 2, 3, 4, 5, -1).map { it to ordinalText(it) },
                            selected = draft.nth,
                            onSelect = { draft = draft.copy(monthMode = MonthMode.NTH_WEEKDAY, nth = it) },
                        )
                        MiniDropdown(
                            options = DayOfWeek.values().map { it to dayName(it) },
                            selected = draft.nthWeekday,
                            onSelect = { draft = draft.copy(monthMode = MonthMode.NTH_WEEKDAY, nthWeekday = it) },
                        )
                        Text(stringResource(R.string.repeat_opt_of_month))
                    }
                    MonthModeRow(
                        selected = draft.monthMode == MonthMode.NTH_WORKDAY,
                        onSelect = { draft = draft.copy(monthMode = MonthMode.NTH_WORKDAY) },
                    ) {
                        MiniDropdown(
                            options = ((1..23).toList() + -1).map { it to workdayOrdinal(it) },
                            selected = draft.nthWorkday,
                            onSelect = { draft = draft.copy(monthMode = MonthMode.NTH_WORKDAY, nthWorkday = it) },
                        )
                        Text(stringResource(R.string.repeat_opt_workday_of_month))
                    }
                    MonthModeRow(
                        selected = draft.monthMode == MonthMode.LAST_DAY,
                        onSelect = { draft = draft.copy(monthMode = MonthMode.LAST_DAY) },
                    ) { Text(stringResource(R.string.repeat_detail_last_day_full)) }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(draft) }) { Text(stringResource(R.string.action_ok)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) }
        },
    )
}

@Composable
private fun MonthModeRow(
    selected: Boolean,
    onSelect: () -> Unit,
    content: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit,
) {
    Row(
        modifier = Modifier.horizontalScroll(rememberScrollState()),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        RadioButton(selected = selected, onClick = onSelect)
        content()
    }
}
