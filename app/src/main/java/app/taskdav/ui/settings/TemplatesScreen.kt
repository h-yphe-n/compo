package app.taskdav.ui.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.taskdav.R
import app.taskdav.ui.common.EqualWidthButtons
import app.taskdav.TaskDavApp
import app.taskdav.caldav.FriendlyErrors
import app.taskdav.domain.Template
import app.taskdav.domain.TemplateKind
import app.taskdav.domain.TemplateStore
import kotlinx.coroutines.launch

/** Templates for tasks (with sub-tasks) and events that return irregularly. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TemplatesScreen(
    onBack: () -> Unit,
    onOpenTask: (Long) -> Unit,
    onOpenCalendar: () -> Unit,
    onOpenNote: (Long) -> Unit = {},
) {
    val context = LocalContext.current
    val app = context.applicationContext as TaskDavApp
    val scope = rememberCoroutineScope()
    var templates by remember { mutableStateOf(TemplateStore.list(context)) }
    var editing by remember { mutableStateOf<Template?>(null) }
    var error by remember { mutableStateOf<String?>(null) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.templates_title)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.back))
                    }
                },
            )
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                stringResource(R.string.templates_intro),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            val newLabels = listOf(
                stringResource(R.string.templates_new_task),
                stringResource(R.string.templates_new_event),
                stringResource(R.string.templates_new_note),
            )
            val newKinds = listOf(TemplateKind.TASK, TemplateKind.EVENT, TemplateKind.NOTE)
            EqualWidthButtons(newLabels) { idx, m ->
                OutlinedButton(
                    onClick = { editing = Template(kind = newKinds[idx], name = "", title = "") },
                    modifier = m,
                ) { Text(newLabels[idx], maxLines = 1) }
            }
            error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            if (templates.isEmpty()) {
                Text(stringResource(R.string.templates_empty), style = MaterialTheme.typography.bodyMedium)
            }
            templates.forEach { t ->
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .clickable { editing = t },
                    ) {
                        Text(t.name.ifBlank { t.title }, style = MaterialTheme.typography.bodyLarge)
                        Text(
                            stringResource(
                                when (t.kind) {
                                    TemplateKind.TASK -> R.string.templates_kind_task
                                    TemplateKind.EVENT -> R.string.templates_kind_event
                                    TemplateKind.NOTE -> R.string.templates_kind_note
                                },
                            ) + if (t.items.isNotEmpty()) " · " + stringResource(R.string.templates_n_subtasks, t.items.size) else "",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Button(onClick = {
                        error = null
                        scope.launch {
                            try {
                                when (t.kind) {
                                    TemplateKind.TASK -> onOpenTask(TemplateStore.createTaskFrom(app, t))
                                    TemplateKind.NOTE -> onOpenNote(TemplateStore.createNoteFrom(app, t))
                                    TemplateKind.EVENT -> {
                                        TemplateStore.composeEventFrom(app, t)
                                        onOpenCalendar()
                                    }
                                }
                            } catch (e: Exception) {
                                error = FriendlyErrors.exception(e)
                            }
                        }
                    }) { Text(stringResource(R.string.templates_use)) }
                    IconButton(onClick = {
                        TemplateStore.delete(context, t.id)
                        templates = TemplateStore.list(context)
                    }) { Icon(Icons.Default.Delete, contentDescription = stringResource(R.string.action_delete)) }
                }
            }
        }
    }

    editing?.let { current ->
        TemplateDialog(
            initial = current,
            onDismiss = { editing = null },
            onSave = {
                TemplateStore.upsert(context, it)
                templates = TemplateStore.list(context)
                editing = null
            },
        )
    }
}

@Composable
private fun TemplateDialog(initial: Template, onDismiss: () -> Unit, onSave: (Template) -> Unit) {
    var name by remember { mutableStateOf(initial.name) }
    var title by remember { mutableStateOf(initial.title) }
    var description by remember { mutableStateOf(initial.description) }
    var location by remember { mutableStateOf(initial.location) }
    var duration by remember { mutableStateOf(initial.durationMinutes.toString()) }
    var items by remember { mutableStateOf(initial.items.joinToString("\n")) }
    var due by remember { mutableStateOf(initial.dueInDays?.toString().orEmpty()) }
    val isTask = initial.kind == TemplateKind.TASK

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                stringResource(
                    when (initial.kind) {
                        TemplateKind.TASK -> R.string.templates_new_task
                        TemplateKind.EVENT -> R.string.templates_new_event
                        TemplateKind.NOTE -> R.string.templates_new_note
                    },
                ),
            )
        },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedTextField(name, { name = it }, label = { Text(stringResource(R.string.templates_name)) },
                    singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(title, { title = it }, label = { Text(stringResource(R.string.templates_title_field)) },
                    singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(description, { description = it }, label = { Text(stringResource(R.string.templates_description)) },
                    minLines = 2, modifier = Modifier.fillMaxWidth())
                if (isTask) {
                    OutlinedTextField(items, { items = it }, label = { Text(stringResource(R.string.templates_subtasks)) },
                        supportingText = { Text(stringResource(R.string.templates_subtasks_hint)) },
                        minLines = 3, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(due, { due = it.filter(Char::isDigit).take(4) },
                        label = { Text(stringResource(R.string.templates_due_in_days)) },
                        singleLine = true, modifier = Modifier.fillMaxWidth())
                } else if (initial.kind == TemplateKind.EVENT) {
                    OutlinedTextField(location, { location = it }, label = { Text(stringResource(R.string.templates_location)) },
                        singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(duration, { duration = it.filter(Char::isDigit).take(4) },
                        label = { Text(stringResource(R.string.templates_duration)) },
                        singleLine = true, modifier = Modifier.fillMaxWidth())
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = name.isNotBlank() || title.isNotBlank(),
                onClick = {
                    onSave(
                        initial.copy(
                            name = name.trim().ifBlank { title.trim() },
                            title = title.trim(),
                            description = description.trim(),
                            location = location.trim(),
                            durationMinutes = duration.toIntOrNull()?.coerceAtLeast(5) ?: 60,
                            items = items.lines().map { it.trim() }.filter { it.isNotEmpty() },
                            dueInDays = due.toIntOrNull(),
                        ),
                    )
                },
            ) { Text(stringResource(R.string.templates_save)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } },
    )
}
