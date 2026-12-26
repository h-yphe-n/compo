package app.taskdav.ui.calendar

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.taskdav.R

/** "Only this event / this and following / all events": asked when a change or deletion touches a series. */
@Composable
fun RecurrenceScopeDialog(
    kind: ScopeDialogKind,
    onPick: (RecurrenceScope) -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.scope_title)) },
        text = {
            Column {
                Text(
                    stringResource(
                        when (kind) {
                            ScopeDialogKind.SAVE -> R.string.scope_body_save
                            ScopeDialogKind.DELETE -> R.string.scope_body_delete
                            ScopeDialogKind.MOVE -> R.string.scope_body_move
                        },
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                )
                Spacer(Modifier.height(8.dp))
                listOf(
                    RecurrenceScope.THIS to R.string.scope_this,
                    RecurrenceScope.FOLLOWING to R.string.scope_following,
                    RecurrenceScope.ALL to R.string.scope_all,
                ).forEach { (scope, label) ->
                    TextButton(onClick = { onPick(scope) }, modifier = Modifier.fillMaxWidth()) {
                        Text(stringResource(label))
                    }
                }
                if (kind == ScopeDialogKind.SAVE) {
                    Text(
                        stringResource(R.string.scope_hint_this),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } },
    )
}
