package app.taskdav.ui.share

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.taskdav.R
import app.taskdav.domain.SharedText

/** Asks what a text shared from another app should become. */
@Composable
fun ShareDialog(
    shared: SharedText,
    onNote: () -> Unit,
    onTask: () -> Unit,
    onEvent: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.share_dialog_title)) },
        text = {
            Column {
                Text(
                    shared.title,
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                if (shared.body.isNotBlank()) {
                    Text(
                        shared.body,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 4,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                }
                TextButton(onClick = onNote, modifier = Modifier.fillMaxWidth().padding(top = 8.dp)) {
                    Text(stringResource(R.string.share_as_note))
                }
                TextButton(onClick = onTask, modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.share_as_task))
                }
                TextButton(onClick = onEvent, modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.share_as_event))
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) }
        },
    )
}
