package app.taskdav.ui.calendar

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.taskdav.R
import app.taskdav.data.EventEntity

enum class TimeFilter { ALL, ALL_DAY, TIMED }

/** Criteria for the events shown in every calendar view. */
data class EventFilter(
    val query: String = "",
    val time: TimeFilter = TimeFilter.ALL,
    val recurringOnly: Boolean = false,
    val withAttendees: Boolean = false,
    val withLocation: Boolean = false,
    val withReminder: Boolean = false,
) {
    val isActive: Boolean
        get() = query.isNotBlank() || time != TimeFilter.ALL || recurringOnly ||
            withAttendees || withLocation || withReminder

    fun matches(event: EventEntity): Boolean {
        if (query.isNotBlank()) {
            val q = query.trim()
            val hit = listOf(event.summary, event.location, event.description, event.attendees)
                .any { it?.contains(q, ignoreCase = true) == true }
            if (!hit) return false
        }
        when (time) {
            TimeFilter.ALL -> Unit
            TimeFilter.ALL_DAY -> if (!event.allDay) return false
            TimeFilter.TIMED -> if (event.allDay) return false
        }
        if (recurringOnly && event.rrule.isNullOrBlank()) return false
        if (withAttendees && event.attendees.isNullOrBlank()) return false
        if (withLocation && event.location.isNullOrBlank()) return false
        if (withReminder && event.reminderMinutes == null) return false
        return true
    }
}

@Composable
fun EventFilterDialog(
    initial: EventFilter,
    onApply: (EventFilter) -> Unit,
    onDismiss: () -> Unit,
) {
    var draft by remember { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.calendar_filter_title)) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                OutlinedTextField(
                    value = draft.query,
                    onValueChange = { draft = draft.copy(query = it) },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text(stringResource(R.string.calendar_filter_search)) },
                    singleLine = true,
                )
                Text(stringResource(R.string.calendar_filter_time), style = MaterialTheme.typography.labelLarge)
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    listOf(
                        TimeFilter.ALL to R.string.calendar_filter_all,
                        TimeFilter.ALL_DAY to R.string.calendar_filter_all_day,
                        TimeFilter.TIMED to R.string.calendar_filter_timed,
                    ).forEach { (value, label) ->
                        FilterChip(
                            selected = draft.time == value,
                            onClick = { draft = draft.copy(time = value) },
                            label = { Text(stringResource(label)) },
                        )
                    }
                }
                Text(stringResource(R.string.calendar_filter_only), style = MaterialTheme.typography.labelLarge)
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    FilterChip(
                        selected = draft.recurringOnly,
                        onClick = { draft = draft.copy(recurringOnly = !draft.recurringOnly) },
                        label = { Text(stringResource(R.string.calendar_filter_recurring)) },
                    )
                    FilterChip(
                        selected = draft.withAttendees,
                        onClick = { draft = draft.copy(withAttendees = !draft.withAttendees) },
                        label = { Text(stringResource(R.string.calendar_filter_attendees)) },
                    )
                }
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    FilterChip(
                        selected = draft.withLocation,
                        onClick = { draft = draft.copy(withLocation = !draft.withLocation) },
                        label = { Text(stringResource(R.string.calendar_filter_location)) },
                    )
                    FilterChip(
                        selected = draft.withReminder,
                        onClick = { draft = draft.copy(withReminder = !draft.withReminder) },
                        label = { Text(stringResource(R.string.calendar_filter_reminder)) },
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onApply(draft) }) { Text(stringResource(R.string.calendar_filter_apply)) }
        },
        dismissButton = {
            TextButton(onClick = { onApply(EventFilter()) }) { Text(stringResource(R.string.calendar_filter_reset)) }
        },
    )
}
