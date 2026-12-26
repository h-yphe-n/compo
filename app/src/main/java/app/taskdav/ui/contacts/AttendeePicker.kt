package app.taskdav.ui.contacts

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.outlined.PersonAdd
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.InputChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.taskdav.R
import app.taskdav.caldav.FriendlyErrors
import app.taskdav.TaskDavApp
import app.taskdav.caldav.Contact
import app.taskdav.caldav.ContactsClient
import app.taskdav.caldav.IcalMapper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Same person: equal e-mail, or (when there is no e-mail) equal name. */
private fun samePerson(a: Pair<String, String>, name: String, email: String): Boolean =
    if (email.isNotBlank() || a.second.isNotBlank()) a.second.equals(email, true) else a.first.equals(name, true)

private fun encode(list: List<Pair<String, String>>): String =
    list.joinToString("\n") { (name, email) -> "${name.replace('\t', ' ').replace('\n', ' ')}\t$email" }

/** People attached to an event, chosen from the Nextcloud address book (CardDAV). [attendees] = "name<TAB>email" lines. */
@Composable
fun AttendeePicker(
    attendees: String,
    onChange: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val selected = IcalMapper.attendeeList(attendees)
    var showDialog by remember { mutableStateOf(false) }

    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(stringResource(R.string.attendees_title), style = MaterialTheme.typography.bodyLarge)
        if (selected.isNotEmpty()) {
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                selected.forEach { person ->
                    InputChip(
                        selected = false,
                        onClick = { onChange(encode(selected - person)) },
                        label = { Text(person.first.ifBlank { person.second }) },
                        trailingIcon = { Icon(Icons.Filled.Close, contentDescription = stringResource(R.string.attendees_remove)) },
                    )
                }
            }
        }
        OutlinedButton(onClick = { showDialog = true }) {
            Icon(Icons.Outlined.PersonAdd, contentDescription = null)
            Text(stringResource(R.string.attendees_add), modifier = Modifier.padding(start = 8.dp))
        }
    }

    if (showDialog) {
        ContactPickerDialog(
            initial = selected,
            onDismiss = { showDialog = false },
            onConfirm = {
                onChange(encode(it))
                showDialog = false
            },
        )
    }
}

@Composable
private fun ContactPickerDialog(
    initial: List<Pair<String, String>>,
    onDismiss: () -> Unit,
    onConfirm: (List<Pair<String, String>>) -> Unit,
) {
    val app = LocalContext.current.applicationContext as TaskDavApp
    var contacts by remember { mutableStateOf<List<Contact>?>(ContactsClient.cached()) }
    var error by remember { mutableStateOf<String?>(null) }
    var query by remember { mutableStateOf("") }
    var chosen by remember { mutableStateOf(initial) }

    LaunchedEffect(Unit) {
        if (contacts != null) return@LaunchedEffect
        val accounts = app.accountStore.loadAll()
        if (accounts.isEmpty()) {
            error = app.getString(R.string.attendees_no_account)
            return@LaunchedEffect
        }
        // Contacts of every configured server, merged
        val merged = mutableListOf<Contact>()
        var lastError: String? = null
        var anyOk = false
        for (creds in accounts) {
            try {
                merged += withContext(Dispatchers.IO) { ContactsClient().load(creds) }
                anyOk = true
            } catch (e: Exception) {
                lastError = FriendlyErrors.exception(e)
            }
        }
        if (anyOk) {
            val list = merged
                .distinctBy { (it.name.lowercase() + "|" + it.email.lowercase()) }
                .sortedBy { it.name.lowercase() }
            ContactsClient.remember(list)
            contacts = list
        } else {
            error = lastError
        }
    }

    val q = query.trim()
    val filtered = contacts.orEmpty().filter {
        q.isEmpty() || it.name.contains(q, ignoreCase = true) || it.email.contains(q, ignoreCase = true)
    }
    // Free entry: "name@mail" → e-mail only, anything else → a person known by name only.
    val manualIsEmail = q.contains('@') && !q.contains(' ')
    val manualName = q.takeIf { it.isNotEmpty() && contacts.orEmpty().none { c -> c.name.equals(it, true) || c.email.equals(it, true) } }

    fun toggle(name: String, email: String) {
        chosen = if (chosen.any { samePerson(it, name, email) }) {
            chosen.filterNot { samePerson(it, name, email) }
        } else {
            chosen + (name to email)
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.attendees_add)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    singleLine = true,
                    label = { Text(stringResource(R.string.attendees_search)) },
                    modifier = Modifier.fillMaxWidth(),
                )
                when {
                    error != null -> Text(
                        stringResource(R.string.attendees_error, error.orEmpty()),
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    contacts == null -> CircularProgressIndicator()
                    else -> LazyColumn(modifier = Modifier.heightIn(max = 320.dp)) {
                        if (manualName != null) {
                            item {
                                val mName = if (manualIsEmail) "" else manualName
                                val mEmail = if (manualIsEmail) manualName else ""
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable { toggle(mName, mEmail) }
                                        .padding(vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Checkbox(
                                        checked = chosen.any { samePerson(it, mName, mEmail) },
                                        onCheckedChange = { toggle(mName, mEmail) },
                                    )
                                    Text(stringResource(R.string.attendees_add_typed, manualName))
                                }
                            }
                        }
                        items(filtered, key = { it.email + "|" + it.name }) { c ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { toggle(c.name, c.email) }
                                    .padding(vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Checkbox(
                                    checked = chosen.any { samePerson(it, c.name, c.email) },
                                    onCheckedChange = { toggle(c.name, c.email) },
                                )
                                Column {
                                    Text(c.name, style = MaterialTheme.typography.bodyLarge)
                                    if (c.email.isNotBlank()) {
                                        Text(
                                            c.email,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f),
                                        )
                                    }
                                }
                            }
                        }
                        if (filtered.isEmpty() && manualName == null) {
                            item { Text(stringResource(R.string.attendees_none), style = MaterialTheme.typography.bodyMedium) }
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = { onConfirm(chosen) }) { Text(stringResource(R.string.attendees_done)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } },
    )
}
