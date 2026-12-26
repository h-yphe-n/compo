package app.taskdav.ui.common

import android.Manifest
import android.os.Build
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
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
import androidx.core.content.ContextCompat
import app.taskdav.R

private enum class ReminderUnit(val minutes: Int) {
    MINUTES(1), HOURS(60), DAYS(1440), WEEKS(10080);

    companion object {
        fun forMinutes(total: Int): ReminderUnit = when {
            total > 0 && total % WEEKS.minutes == 0 -> WEEKS
            total > 0 && total % DAYS.minutes == 0 -> DAYS
            total > 0 && total % HOURS.minutes == 0 -> HOURS
            else -> MINUTES
        }
    }
}

/**
 * Reminder settings: on/off, lead time (minutes/hours/days/weeks) and notification mode
 * (silent notification or notification with sound). [minutes] == null means no reminder.
 */
@Composable
fun ReminderPicker(
    minutes: Int?,
    sound: Boolean,
    onChange: (minutes: Int?, sound: Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    fun askNotificationPermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            permissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    var unit by remember { mutableStateOf(ReminderUnit.forMinutes(minutes ?: 15)) }
    var amountText by remember { mutableStateOf(((minutes ?: 15) / unit.minutes).toString()) }

    fun emit(newUnit: ReminderUnit, text: String, newSound: Boolean) {
        val amount = (text.toIntOrNull() ?: 0).coerceIn(0, 999)
        onChange((amount * newUnit.minutes).coerceAtMost(60 * 24 * 365), newSound)
    }

    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                stringResource(R.string.reminder_title),
                style = MaterialTheme.typography.bodyLarge,
                modifier = Modifier.weight(1f),
            )
            Switch(
                checked = minutes != null,
                onCheckedChange = { on ->
                    if (on) {
                        askNotificationPermission()
                        emit(unit, amountText, sound)
                    } else {
                        onChange(null, sound)
                    }
                },
            )
        }
        if (minutes != null) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedTextField(
                    value = amountText,
                    onValueChange = { v ->
                        val clean = v.filter { it.isDigit() }.take(3)
                        amountText = clean
                        emit(unit, clean, sound)
                    },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.width(84.dp),
                )
                Text(
                    stringResource(R.string.reminder_before),
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                ReminderUnit.values().forEach { u ->
                    FilterChip(
                        selected = unit == u,
                        onClick = {
                            unit = u
                            emit(u, amountText, sound)
                        },
                        label = {
                            Text(
                                stringResource(
                                    when (u) {
                                        ReminderUnit.MINUTES -> R.string.reminder_unit_minutes
                                        ReminderUnit.HOURS -> R.string.reminder_unit_hours
                                        ReminderUnit.DAYS -> R.string.reminder_unit_days
                                        ReminderUnit.WEEKS -> R.string.reminder_unit_weeks
                                    },
                                ),
                            )
                        },
                    )
                }
            }
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                FilterChip(
                    selected = !sound,
                    onClick = { emit(unit, amountText, false) },
                    label = { Text(stringResource(R.string.reminder_mode_silent)) },
                )
                FilterChip(
                    selected = sound,
                    onClick = {
                        askNotificationPermission()
                        emit(unit, amountText, true)
                    },
                    label = { Text(stringResource(R.string.reminder_mode_sound)) },
                )
            }
        }
    }
}
