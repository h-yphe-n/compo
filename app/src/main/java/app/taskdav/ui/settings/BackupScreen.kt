package app.taskdav.ui.settings

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import java.text.DateFormat
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.foundation.layout.Row
import androidx.compose.ui.Alignment
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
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
import app.taskdav.R
import app.taskdav.TaskDavApp
import app.taskdav.caldav.FriendlyErrors
import app.taskdav.domain.SettingsBackup
import app.taskdav.sync.AutoBackup
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Save all settings to one file and restore them again (e.g. on a new phone). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BackupScreen(onBack: () -> Unit, onOpenDataExport: () -> Unit) {
    val context = LocalContext.current
    val app = context.applicationContext as TaskDavApp
    val scope = rememberCoroutineScope()
    var message by remember { mutableStateOf<String?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var autoOn by remember { mutableStateOf(AutoBackup.isEnabled(context)) }
    var lastAuto by remember { mutableStateOf(AutoBackup.lastBackupTime(context)) }

    val saveLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json"),
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            error = null
            try {
                val json = SettingsBackup.export(app)
                withContext(Dispatchers.IO) {
                    context.contentResolver.openOutputStream(uri, "wt")?.use { it.write(json.toByteArray(Charsets.UTF_8)) }
                        ?: throw java.io.IOException("cannot write")
                }
                message = context.getString(R.string.backup_saved)
            } catch (e: Exception) {
                error = FriendlyErrors.exception(e)
            }
        }
    }

    val openLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            error = null
            try {
                val text = withContext(Dispatchers.IO) {
                    context.contentResolver.openInputStream(uri)?.use { it.readBytes().toString(Charsets.UTF_8) }
                        ?: throw java.io.IOException("cannot read")
                }
                val r = SettingsBackup.restore(app, text)
                message = context.getString(R.string.backup_restored, r.templates, r.subscriptions)
            } catch (e: IllegalArgumentException) {
                error = context.getString(R.string.backup_invalid)
            } catch (e: Exception) {
                error = FriendlyErrors.exception(e)
            }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.backup_title)) },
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
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(stringResource(R.string.backup_intro), style = MaterialTheme.typography.bodyMedium)
            Text(
                stringResource(R.string.backup_contents),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Button(
                onClick = {
                    val stamp = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
                    saveLauncher.launch("compo-settings-$stamp.json")
                },
                modifier = Modifier.fillMaxWidth(),
            ) { Text(stringResource(R.string.backup_save)) }
            OutlinedButton(
                onClick = { openLauncher.launch(arrayOf("application/json", "text/plain", "*/*")) },
                modifier = Modifier.fillMaxWidth(),
            ) { Text(stringResource(R.string.backup_restore)) }
            Text(stringResource(R.string.autobackup_title), style = MaterialTheme.typography.titleSmall)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    stringResource(R.string.autobackup_switch),
                    modifier = Modifier.weight(1f),
                    style = MaterialTheme.typography.bodyMedium,
                )
                Switch(
                    checked = autoOn,
                    onCheckedChange = {
                        autoOn = it
                        AutoBackup.setEnabled(context, it)
                        if (it) scope.launch { runCatching { AutoBackup.ensure(app) }; lastAuto = AutoBackup.lastBackupTime(context) }
                    },
                )
            }
            Text(
                if (lastAuto > 0L) {
                    stringResource(
                        R.string.autobackup_last,
                        DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(lastAuto)),
                    )
                } else {
                    stringResource(R.string.autobackup_never)
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            OutlinedButton(
                onClick = {
                    scope.launch {
                        try {
                            withContext(Dispatchers.IO) { AutoBackup.runNow(app) }
                            lastAuto = AutoBackup.lastBackupTime(context)
                            message = context.getString(R.string.autobackup_done)
                            error = null
                        } catch (e: Exception) {
                            error = FriendlyErrors.exception(e)
                        }
                    }
                },
                modifier = Modifier.fillMaxWidth(),
            ) { Text(stringResource(R.string.autobackup_now)) }
            OutlinedButton(
                onClick = {
                    scope.launch {
                        try {
                            val text = withContext(Dispatchers.IO) { AutoBackup.latestText(context) }
                            if (text == null) {
                                error = context.getString(R.string.autobackup_none)
                            } else {
                                val r = SettingsBackup.restore(app, text)
                                message = context.getString(R.string.backup_restored, r.templates, r.subscriptions)
                                error = null
                            }
                        } catch (e: IllegalArgumentException) {
                            error = context.getString(R.string.backup_invalid)
                        } catch (e: Exception) {
                            error = FriendlyErrors.exception(e)
                        }
                    }
                },
                modifier = Modifier.fillMaxWidth(),
            ) { Text(stringResource(R.string.autobackup_restore)) }
            Text(
                stringResource(R.string.autobackup_hint),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            message?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
            error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium) }
            Text(
                stringResource(R.string.backup_data_hint),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            OutlinedButton(onClick = onOpenDataExport, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.backup_open_data_export))
            }
        }
    }
}
