package app.taskdav.ui.settings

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
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.taskdav.R
import app.taskdav.TaskDavApp
import app.taskdav.caldav.FriendlyErrors
import app.taskdav.domain.BirthdayService
import app.taskdav.domain.CalendarSubscription
import app.taskdav.domain.SubscriptionService
import kotlinx.coroutines.launch

/** Birthdays from contacts (switch) and calendar subscriptions by URL. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CalendarSourcesScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val app = context.applicationContext as TaskDavApp
    val scope = rememberCoroutineScope()

    var birthdaysOn by remember { mutableStateOf(false) }
    var birthdayBusy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var subs by remember { mutableStateOf(SubscriptionService.list(context)) }
    var busySub by remember { mutableStateOf<String?>(null) }
    var showAdd by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) { birthdaysOn = BirthdayService.isEnabled(app) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.sources_title)) },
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
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(stringResource(R.string.sources_birthdays), style = MaterialTheme.typography.titleMedium)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(stringResource(R.string.sources_birthdays_switch), style = MaterialTheme.typography.bodyLarge)
                    Text(
                        stringResource(R.string.sources_birthdays_hint),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(
                    checked = birthdaysOn,
                    enabled = !birthdayBusy,
                    onCheckedChange = { on ->
                        error = null
                        message = null
                        scope.launch {
                            birthdayBusy = true
                            try {
                                if (on) {
                                    val n = BirthdayService.enable(app)
                                    birthdaysOn = true
                                    message = context.getString(R.string.sources_birthdays_loaded, n)
                                } else {
                                    BirthdayService.disable(app)
                                    birthdaysOn = false
                                }
                            } catch (e: Exception) {
                                birthdaysOn = BirthdayService.isEnabled(app)
                                error = FriendlyErrors.exception(e)
                            } finally {
                                birthdayBusy = false
                            }
                        }
                    },
                )
            }
            if (birthdaysOn) {
                TextButton(
                    enabled = !birthdayBusy,
                    onClick = {
                        scope.launch {
                            birthdayBusy = true
                            error = null
                            try {
                                val n = BirthdayService.enable(app)
                                message = context.getString(R.string.sources_birthdays_loaded, n)
                            } catch (e: Exception) {
                                error = FriendlyErrors.exception(e)
                            } finally {
                                birthdayBusy = false
                            }
                        }
                    },
                ) { Text(stringResource(R.string.sources_refresh)) }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))

            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    stringResource(R.string.sources_subscriptions),
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.weight(1f),
                )
                IconButton(onClick = { showAdd = true }) {
                    Icon(Icons.Default.Add, contentDescription = stringResource(R.string.sources_add))
                }
            }
            Text(
                stringResource(R.string.sources_subscriptions_hint),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (subs.isEmpty()) {
                Text(stringResource(R.string.sources_none), style = MaterialTheme.typography.bodyMedium)
            }
            subs.forEach { sub ->
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(sub.name, style = MaterialTheme.typography.bodyLarge)
                        Text(
                            sub.url,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    IconButton(
                        enabled = busySub == null,
                        onClick = {
                            scope.launch {
                                busySub = sub.id
                                error = null
                                try {
                                    val n = SubscriptionService.refresh(app, sub)
                                    message = context.getString(R.string.sources_loaded, n)
                                } catch (e: Exception) {
                                    error = FriendlyErrors.exception(e)
                                } finally {
                                    busySub = null
                                }
                            }
                        },
                    ) { Icon(Icons.Default.Refresh, contentDescription = stringResource(R.string.sources_refresh)) }
                    IconButton(
                        enabled = busySub == null,
                        onClick = {
                            scope.launch {
                                SubscriptionService.remove(app, sub.id)
                                subs = SubscriptionService.list(context)
                            }
                        },
                    ) { Icon(Icons.Default.Delete, contentDescription = stringResource(R.string.sources_remove)) }
                }
            }
            if (busySub != null || birthdayBusy) {
                Text(stringResource(R.string.sources_working), style = MaterialTheme.typography.bodySmall)
            }
            message?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
            error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium) }
        }
    }

    if (showAdd) {
        AddSubscriptionDialog(
            onDismiss = { showAdd = false },
            onAdd = { name, url ->
                showAdd = false
                scope.launch {
                    busySub = "new"
                    error = null
                    message = null
                    try {
                        val n = SubscriptionService.add(app, name, url)
                        subs = SubscriptionService.list(context)
                        message = context.getString(R.string.sources_loaded, n)
                    } catch (e: Exception) {
                        error = if (e is IllegalArgumentException) {
                            context.getString(R.string.sources_not_ical)
                        } else FriendlyErrors.exception(e)
                    } finally {
                        busySub = null
                    }
                }
            },
        )
    }
}

@Composable
private fun AddSubscriptionDialog(onDismiss: () -> Unit, onAdd: (String, String) -> Unit) {
    var name by remember { mutableStateOf("") }
    var url by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.sources_add)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = url,
                    onValueChange = { url = it },
                    label = { Text(stringResource(R.string.sources_url)) },
                    placeholder = { Text("https://… / webcal://…") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text(stringResource(R.string.sources_name)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            TextButton(
                enabled = SubscriptionService.isValidUrl(url),
                onClick = { onAdd(name, url) },
            ) { Text(stringResource(R.string.sources_add_confirm)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } },
    )
}
