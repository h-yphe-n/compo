package app.taskdav.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import app.taskdav.R
import app.taskdav.TaskDavApp
import app.taskdav.data.AccountCredentials
import app.taskdav.data.SyncSettings
import app.taskdav.sync.CalDavSyncWorker
import kotlinx.coroutines.launch

/** Additional Nextcloud / CalDAV servers whose data is merged into the app. */
@Composable
fun ExtraAccountsSection(onChanged: () -> Unit = {}) {
    val app = LocalContext.current.applicationContext as TaskDavApp
    val scope = rememberCoroutineScope()
    var accounts by remember { mutableStateOf(app.repository.extraAccounts()) }
    var showAdd by remember { mutableStateOf(false) }
    var removing by remember { mutableStateOf<AccountCredentials?>(null) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))
        Text(stringResource(R.string.accounts_more_title), style = MaterialTheme.typography.titleSmall)
        Text(
            stringResource(R.string.accounts_more_body),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f),
        )
        accounts.forEach { acc ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(acc.displayName(), style = MaterialTheme.typography.bodyLarge)
                    Text(
                        "${acc.username} · ${acc.baseUrl}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                TextButton(onClick = { removing = acc }) {
                    Text(stringResource(R.string.accounts_remove))
                }
            }
        }
        error?.let {
            Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
        }
        OutlinedButton(
            onClick = { showAdd = true },
            enabled = !busy,
            modifier = Modifier.fillMaxWidth(),
        ) { Text(stringResource(R.string.accounts_add)) }
    }

    if (showAdd) {
        var label by remember { mutableStateOf("") }
        var url by remember { mutableStateOf("") }
        var user by remember { mutableStateOf("") }
        var pass by remember { mutableStateOf("") }
        var dialogError by remember { mutableStateOf<String?>(null) }
        AlertDialog(
            onDismissRequest = { if (!busy) showAdd = false },
            title = { Text(stringResource(R.string.accounts_add)) },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OutlinedTextField(
                        value = label, onValueChange = { label = it },
                        label = { Text(stringResource(R.string.accounts_name)) },
                        singleLine = true, modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = url, onValueChange = { url = it },
                        label = { Text(stringResource(R.string.syncing_server_url)) },
                        placeholder = { Text(stringResource(R.string.syncing_server_url_placeholder)) },
                        singleLine = true, modifier = Modifier.fillMaxWidth(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                    )
                    OutlinedTextField(
                        value = user, onValueChange = { user = it },
                        label = { Text(stringResource(R.string.syncing_username)) },
                        singleLine = true, modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = pass, onValueChange = { pass = it },
                        label = { Text(stringResource(R.string.syncing_password)) },
                        singleLine = true, modifier = Modifier.fillMaxWidth(),
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    )
                    dialogError?.let {
                        Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                    }
                }
            },
            confirmButton = {
                TextButton(
                    enabled = !busy && url.isNotBlank() && user.isNotBlank(),
                    onClick = {
                        busy = true
                        dialogError = null
                        scope.launch {
                            try {
                                app.repository.addExtraAccount(
                                    AccountCredentials(
                                        baseUrl = url.trim(),
                                        username = user.trim(),
                                        password = pass,
                                        label = label.trim(),
                                    ),
                                )
                                accounts = app.repository.extraAccounts()
                                showAdd = false
                                CalDavSyncWorker.enqueueNow(app)
                                onChanged()
                            } catch (e: Exception) {
                                dialogError = e.message ?: e.javaClass.simpleName
                            } finally {
                                busy = false
                            }
                        }
                    },
                ) { Text(if (busy) stringResource(R.string.working) else stringResource(R.string.accounts_add_confirm)) }
            },
            dismissButton = {
                TextButton(onClick = { showAdd = false }, enabled = !busy) {
                    Text(stringResource(R.string.action_cancel))
                }
            },
        )
    }

    removing?.let { acc ->
        AlertDialog(
            onDismissRequest = { removing = null },
            title = { Text(stringResource(R.string.accounts_remove)) },
            text = { Text(stringResource(R.string.accounts_remove_body, acc.displayName())) },
            confirmButton = {
                TextButton(
                    onClick = {
                        removing = null
                        scope.launch {
                            try {
                                app.repository.removeExtraAccount(acc.accountId)
                                accounts = app.repository.extraAccounts()
                                onChanged()
                            } catch (e: Exception) {
                                error = e.message ?: e.javaClass.simpleName
                            }
                        }
                    },
                ) { Text(stringResource(R.string.accounts_remove)) }
            },
            dismissButton = {
                TextButton(onClick = { removing = null }) { Text(stringResource(R.string.action_cancel)) }
            },
        )
    }
}

/** Background sync interval and Wi-Fi-only switch. */
@Composable
fun SyncOptionsSection() {
    val context = LocalContext.current
    val settings = remember { SyncSettings(context) }
    var interval by remember { mutableStateOf(settings.intervalMinutes()) }
    var wifiOnly by remember { mutableStateOf(settings.wifiOnly()) }

    fun apply() {
        CalDavSyncWorker.enqueuePeriodic(context)
    }

    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))
        Text(stringResource(R.string.sync_options_title), style = MaterialTheme.typography.titleSmall)
        Text(
            stringResource(R.string.sync_options_body),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f),
        )
        SyncSettings.INTERVAL_OPTIONS.forEach { minutes ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .selectable(
                        selected = interval == minutes,
                        role = Role.RadioButton,
                        onClick = {
                            interval = minutes
                            settings.setIntervalMinutes(minutes)
                            apply()
                        },
                    )
                    .padding(vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                RadioButton(selected = interval == minutes, onClick = null)
                Text(
                    intervalLabel(minutes),
                    modifier = Modifier.padding(start = 12.dp),
                    style = MaterialTheme.typography.bodyLarge,
                )
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(stringResource(R.string.sync_wifi_only))
                Text(
                    stringResource(R.string.sync_wifi_only_body),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.65f),
                )
            }
            Switch(
                checked = wifiOnly,
                onCheckedChange = {
                    wifiOnly = it
                    settings.setWifiOnly(it)
                    apply()
                },
            )
        }
    }
}

@Composable
private fun intervalLabel(minutes: Int): String = when {
    minutes <= 0 -> stringResource(R.string.sync_interval_manual)
    minutes < 60 -> stringResource(R.string.sync_interval_minutes, minutes)
    minutes < 1440 -> stringResource(R.string.sync_interval_hours, minutes / 60)
    else -> stringResource(R.string.sync_interval_day)
}
