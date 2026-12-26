package app.taskdav.ui.settings

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.taskdav.R
import app.taskdav.TaskDavApp
import app.taskdav.data.CollectionEntity
import app.taskdav.domain.forEvents
import app.taskdav.domain.forTasks
import kotlinx.coroutines.launch

/** Settings block: which calendar / task list is preselected when creating new items. */
@Composable
fun DefaultListsSection(collections: List<CollectionEntity>) {
    val store = (LocalContext.current.applicationContext as TaskDavApp).appearanceStore
    val scope = rememberCoroutineScope()
    val calendarHref by store.defaultCalendarHref.collectAsStateWithLifecycle(initialValue = null)
    val taskListHref by store.defaultTaskListHref.collectAsStateWithLifecycle(initialValue = null)

    Column(modifier = Modifier.padding(bottom = 12.dp)) {
        Text(
            stringResource(R.string.defaults_title),
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.padding(top = 4.dp, bottom = 2.dp),
        )
        Text(
            stringResource(R.string.defaults_hint),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(bottom = 8.dp),
        )
        DefaultPicker(
            label = stringResource(R.string.defaults_calendar),
            options = collections.forEvents(),
            selectedHref = calendarHref,
            onSelect = { href -> scope.launch { store.setDefaultCalendarHref(href) } },
        )
        DefaultPicker(
            label = stringResource(R.string.defaults_task_list),
            options = collections.forTasks(),
            selectedHref = taskListHref,
            onSelect = { href -> scope.launch { store.setDefaultTaskListHref(href) } },
        )
    }
}

@Composable
private fun DefaultPicker(
    label: String,
    options: List<CollectionEntity>,
    selectedHref: String?,
    onSelect: (String?) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    val selected = options.firstOrNull { it.href == selectedHref }
    Text(label, style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(top = 6.dp))
    OutlinedButton(onClick = { expanded = true }, modifier = Modifier.fillMaxWidth()) {
        Text(selected?.displayName ?: stringResource(R.string.defaults_automatic))
    }
    DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
        DropdownMenuItem(
            text = { Text(stringResource(R.string.defaults_automatic)) },
            onClick = { onSelect(null); expanded = false },
        )
        options.forEach { col ->
            DropdownMenuItem(
                text = { Text(col.displayName) },
                onClick = { onSelect(col.href); expanded = false },
            )
        }
    }
}
