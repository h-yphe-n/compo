package app.taskdav.ui.share

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.taskdav.R
import app.taskdav.ui.common.EqualWidthButtons
import app.taskdav.ui.home.QuickCaptureBar

/**
 * Opened by the first button of the navigation widget: type one line (date and time are understood),
 * or open the normal editor for a new task, event or note.
 */
@Composable
fun QuickAddDialog(
    onDismiss: () -> Unit,
    onTask: () -> Unit,
    onEvent: () -> Unit,
    onNote: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.quick_add_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                QuickCaptureBar(modifier = Modifier.padding(0.dp), onAdded = onDismiss, horizontalPadding = 0)
                Text(
                    stringResource(R.string.quick_add_editor),
                    style = MaterialTheme.typography.labelLarge,
                )
                val labels = listOf(
                    stringResource(R.string.quick_task),
                    stringResource(R.string.quick_event),
                    stringResource(R.string.quick_note),
                )
                val actions = listOf(onTask, onEvent, onNote)
                EqualWidthButtons(labels) { idx, m ->
                    OutlinedButton(onClick = actions[idx], modifier = m) { Text(labels[idx], maxLines = 1) }
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } },
    )
}
