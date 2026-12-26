package app.taskdav.ui.calendar

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.taskdav.R
import java.util.Calendar
import java.util.Locale

/**
 * Jump dialog: pick a year and (optionally) a month. Tap the year to get a grid of years.
 * [onPick] receives the month index 0..11, or -1 when only a year is picked ([showMonths] = false).
 */
@Composable
fun MonthYearPickerDialog(
    initialYear: Int,
    initialMonth: Int,
    showMonths: Boolean,
    onPick: (year: Int, monthIndex: Int) -> Unit,
    onDismiss: () -> Unit,
) {
    var year by remember { mutableIntStateOf(initialYear) }
    var yearGrid by remember { mutableStateOf(!showMonths) }
    var gridStart by remember { mutableIntStateOf(initialYear - 5) }
    val monthNames = remember {
        val cal = Calendar.getInstance()
        (Calendar.JANUARY..Calendar.DECEMBER).map { m ->
            cal.set(Calendar.DAY_OF_MONTH, 1)
            cal.set(Calendar.MONTH, m)
            cal.getDisplayName(Calendar.MONTH, Calendar.SHORT, Locale.getDefault()).orEmpty()
        }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                IconButton(onClick = { if (yearGrid) gridStart -= 12 else year -= 1 }) {
                    Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, contentDescription = null)
                }
                Text(
                    if (yearGrid) "${gridStart}–${gridStart + 11}" else year.toString(),
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier
                        .clickable(enabled = showMonths && !yearGrid) {
                            gridStart = year - 5
                            yearGrid = true
                        }
                        .padding(8.dp),
                )
                IconButton(onClick = { if (yearGrid) gridStart += 12 else year += 1 }) {
                    Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null)
                }
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (yearGrid) {
                    (0 until 12).chunked(4).forEach { row ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            row.forEach { i ->
                                val y = gridStart + i
                                FilterChip(
                                    selected = y == year,
                                    onClick = {
                                        year = y
                                        if (showMonths) yearGrid = false else onPick(y, -1)
                                    },
                                    label = { Text(y.toString()) },
                                    modifier = Modifier.weight(1f),
                                )
                            }
                        }
                    }
                } else {
                    (0 until 12).chunked(3).forEach { row ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            row.forEach { m ->
                                FilterChip(
                                    selected = year == initialYear && m == initialMonth,
                                    onClick = { onPick(year, m) },
                                    label = { Text(monthNames[m]) },
                                    modifier = Modifier.weight(1f),
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) }
        },
    )
}
