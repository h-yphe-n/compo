package app.taskdav.ui.setup

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.taskdav.R
import app.taskdav.data.LanguagePreference
import app.taskdav.ui.onboarding.LanguageChipRow
import app.taskdav.ui.settings.DefaultListsSection
import app.taskdav.ui.theme.collectionColorOrDefault

private const val STEP_WHERE = 0
private const val STEP_ACCOUNT = 1
private const val STEP_CALENDARS = 2

/**
 * First start: 1) local or cloud. Local goes straight into the app. Cloud asks for server,
 * user and password, then which collections to sync and the default calendar / task list.
 */
@Composable
fun SetupWizardScreen(
    viewModel: SetupViewModel,
    language: LanguagePreference,
    onLanguageChange: (LanguagePreference) -> Unit,
    onFinished: () -> Unit,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val collections by viewModel.collections.collectAsStateWithLifecycle()
    var step by rememberSaveable { mutableIntStateOf(STEP_WHERE) }

    // After a successful connection move on to the calendar selection.
    LaunchedEffect(state.discovered, step) {
        if (step == STEP_ACCOUNT && state.discovered && collections.isNotEmpty()) step = STEP_CALENDARS
    }
    BackHandler(enabled = step > STEP_WHERE) { step -= 1 }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .statusBarsPadding()
            .navigationBarsPadding(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            when (step) {
                STEP_WHERE -> {
                    Spacer(Modifier.height(12.dp))
                    Text(stringResource(R.string.onboarding_welcome_title), style = MaterialTheme.typography.headlineLarge)
                    Text(
                        stringResource(R.string.wizard_intro),
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(stringResource(R.string.wizard_where), style = MaterialTheme.typography.titleMedium)
                    ChoiceCard(
                        title = stringResource(R.string.wizard_local),
                        body = stringResource(R.string.wizard_local_sub),
                        enabled = !state.busy,
                        onClick = { viewModel.useLocalStorage(onFinished) },
                    )
                    ChoiceCard(
                        title = stringResource(R.string.wizard_cloud),
                        body = stringResource(R.string.wizard_cloud_sub),
                        enabled = !state.busy,
                        onClick = { step = STEP_ACCOUNT },
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(
                        stringResource(R.string.onboarding_welcome_pick_language),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    LanguageChipRow(language = language, onLanguageChange = onLanguageChange)
                }

                STEP_ACCOUNT -> {
                    Text(stringResource(R.string.wizard_account_title), style = MaterialTheme.typography.headlineMedium)
                    Text(
                        stringResource(R.string.setup_subtitle),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    OutlinedTextField(
                        value = state.baseUrl,
                        onValueChange = viewModel::updateUrl,
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text(stringResource(R.string.syncing_server_url)) },
                        placeholder = { Text(stringResource(R.string.syncing_server_url_placeholder)) },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                    )
                    OutlinedTextField(
                        value = state.username,
                        onValueChange = viewModel::updateUser,
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text(stringResource(R.string.syncing_username)) },
                        singleLine = true,
                    )
                    OutlinedTextField(
                        value = state.password,
                        onValueChange = viewModel::updatePassword,
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text(stringResource(R.string.syncing_password)) },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    )
                    state.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                    Button(
                        onClick = viewModel::saveAndDiscover,
                        enabled = !state.busy && state.baseUrl.isNotBlank() && state.username.isNotBlank(),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        if (state.busy) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.dp,
                                color = MaterialTheme.colorScheme.onPrimary,
                            )
                        } else {
                            Text(stringResource(R.string.wizard_connect))
                        }
                    }
                    TextButton(onClick = { step = STEP_WHERE }, modifier = Modifier.fillMaxWidth()) {
                        Text(stringResource(R.string.back))
                    }
                }

                else -> {
                    Text(stringResource(R.string.wizard_calendars_title), style = MaterialTheme.typography.headlineMedium)
                    Text(
                        stringResource(R.string.wizard_calendars_hint),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    collections.forEach { col ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(14.dp)
                                    .background(collectionColorOrDefault(col.colorArgb), CircleShape),
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(col.displayName, style = MaterialTheme.typography.bodyLarge)
                                val caps = buildList {
                                    if (col.supportsVtodo) add(stringResource(R.string.collection_cap_tasks))
                                    if (col.supportsVevent) add(stringResource(R.string.collection_cap_events))
                                    if (col.supportsVjournal) add(stringResource(R.string.collection_cap_journal))
                                }.joinToString(" · ")
                                Text(caps, style = MaterialTheme.typography.bodySmall)
                            }
                            Switch(
                                checked = col.enabled,
                                onCheckedChange = { viewModel.toggleCollection(col.id, it) },
                            )
                        }
                    }
                    DefaultListsSection(collections.filter { it.enabled })
                    Button(onClick = onFinished, modifier = Modifier.fillMaxWidth()) {
                        Text(stringResource(R.string.wizard_finish))
                    }
                }
            }
        }
    }
}

@Composable
private fun ChoiceCard(title: String, body: String, enabled: Boolean, onClick: () -> Unit) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .clickable(enabled = enabled, onClick = onClick),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        shape = RoundedCornerShape(16.dp),
    ) {
        Column(modifier = Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(body, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
