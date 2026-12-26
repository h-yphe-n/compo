package app.taskdav.ui.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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
import app.taskdav.domain.VoiceInput

/** Switch that makes the microphone button in quick capture visible (off by default) plus the choice of recogniser. */
@Composable
fun VoiceInputSection() {
    val context = LocalContext.current
    var on by remember { mutableStateOf(VoiceInput.isEnabled(context)) }
    var engine by remember { mutableStateOf(VoiceInput.engine(context)) }
    val engines = remember { VoiceInput.installedEngines(context) }
    val found = remember { VoiceInput.anyEngineFound(context) }
    Column(Modifier.fillMaxWidth().padding(top = 24.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(stringResource(R.string.voice_title), style = MaterialTheme.typography.titleSmall)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                stringResource(R.string.voice_switch),
                modifier = Modifier.weight(1f),
                style = MaterialTheme.typography.bodyMedium,
            )
            Switch(
                checked = on,
                onCheckedChange = {
                    on = it
                    VoiceInput.setEnabled(context, it)
                },
            )
        }
        Text(
            stringResource(R.string.voice_hint),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (on) {
            Text(stringResource(R.string.voice_engine), style = MaterialTheme.typography.labelLarge)
            fun pick(value: String) {
                engine = value
                VoiceInput.setEngine(context, value)
            }
            Row(
                Modifier.fillMaxWidth().clickable { pick(VoiceInput.ENGINE_AUTO) },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                RadioButton(selected = engine == VoiceInput.ENGINE_AUTO, onClick = { pick(VoiceInput.ENGINE_AUTO) })
                Text(stringResource(R.string.voice_engine_auto), style = MaterialTheme.typography.bodyMedium)
            }
            engines.forEach { e ->
                val value = e.component.flattenToString()
                Row(
                    Modifier.fillMaxWidth().clickable { pick(value) },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    RadioButton(selected = engine == value, onClick = { pick(value) })
                    Text(e.label, style = MaterialTheme.typography.bodyMedium)
                }
            }
            Text(
                stringResource(R.string.voice_engine_hint),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (!found) {
                Text(
                    stringResource(R.string.voice_unsupported),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }
        }
    }
}
