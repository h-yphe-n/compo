package app.taskdav.ui.home

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.text.format.DateUtils
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MicOff
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.runtime.DisposableEffect
import androidx.core.content.ContextCompat
import app.taskdav.domain.VoiceInput
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.taskdav.R
import app.taskdav.ui.common.EqualWidthButtons
import app.taskdav.TaskDavApp
import app.taskdav.domain.QuickCaptureParser
import app.taskdav.domain.QuickCreate
import kotlinx.coroutines.launch
import java.util.Calendar

/**
 * One line to add a task, event or note, e.g. "Zahnarzt morgen um 15 Uhr".
 * Date and time are understood on the device itself, no external service is involved.
 */
@Composable
fun QuickCaptureBar(modifier: Modifier = Modifier, onAdded: () -> Unit = {}, horizontalPadding: Int = 20) {
    val context = LocalContext.current
    val taskApp = context.applicationContext as TaskDavApp
    val scope = rememberCoroutineScope()
    var text by remember { mutableStateOf("") }
    val parsed = remember(text) { if (text.isBlank()) null else QuickCaptureParser.parse(text) }

    // Voice input: visible only when switched on in the settings
    val voiceOn by VoiceInput.enabledFlow(context).collectAsStateWithLifecycle()
    val voiceAvailable = voiceOn == true
    var listening by remember { mutableStateOf(false) }
    var recognizer by remember { mutableStateOf<SpeechRecognizer?>(null) }
    DisposableEffect(Unit) { onDispose { recognizer?.destroy(); recognizer = null } }

    fun stopListening() {
        recognizer?.destroy()
        recognizer = null
        listening = false
    }

    fun fail() {
        stopListening()
        Toast.makeText(context, context.getString(R.string.voice_failed), Toast.LENGTH_LONG).show()
    }

    // Fallback: the system's speech dialog of whatever recogniser app is installed
    val speechActivity = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        listening = false
        r.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()?.let { text = it }
    }

    fun startListening() {
        val speechIntent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, java.util.Locale.getDefault().toLanguageTag())
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
        }
        try {
            val chosen = VoiceInput.selectedComponent(context)
            val r: SpeechRecognizer? = when {
                chosen != null -> SpeechRecognizer.createSpeechRecognizer(context, chosen)
                VoiceInput.hasOnDevice(context) && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S ->
                    SpeechRecognizer.createOnDeviceSpeechRecognizer(context)
                SpeechRecognizer.isRecognitionAvailable(context) -> SpeechRecognizer.createSpeechRecognizer(context)
                else -> null
            }
            if (r == null) {
                // No recognition service: try the system dialog of an installed speech app
                if (speechIntent.resolveActivity(context.packageManager) == null) {
                    fail()
                } else {
                    listening = true
                    speechActivity.launch(speechIntent)
                }
                return
            }
            r.setRecognitionListener(object : RecognitionListener {
                override fun onReadyForSpeech(params: Bundle?) {}
                override fun onBeginningOfSpeech() {}
                override fun onRmsChanged(rmsdB: Float) {}
                override fun onBufferReceived(buffer: ByteArray?) {}
                override fun onEndOfSpeech() {}
                override fun onEvent(eventType: Int, params: Bundle?) {}
                override fun onPartialResults(partialResults: Bundle?) {
                    partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()
                        ?.let { text = it }
                }
                override fun onResults(results: Bundle?) {
                    results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()
                        ?.let { text = it }
                    stopListening()
                }
                override fun onError(error: Int) {
                    if (error == SpeechRecognizer.ERROR_NO_MATCH || error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT) {
                        stopListening()
                    } else {
                        fail()
                    }
                }
            })
            recognizer = r
            listening = true
            r.startListening(speechIntent)
        } catch (_: Exception) {
            fail()
        }
    }

    val micPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) {
            startListening()
        } else {
            Toast.makeText(context, context.getString(R.string.voice_permission_denied), Toast.LENGTH_LONG).show()
        }
    }

    fun add(kind: Int) {
        val input = text.trim()
        val p = QuickCaptureParser.parse(input)
        scope.launch {
            try {
                when (kind) {
                    0 -> QuickCreate.task(taskApp, p.title, dueMillis = p.millis)
                    1 -> {
                        val start = p.millis?.let { ms ->
                            if (p.hasTime) {
                                ms
                            } else {
                                Calendar.getInstance().apply {
                                    timeInMillis = ms
                                    set(Calendar.HOUR_OF_DAY, 9); set(Calendar.MINUTE, 0)
                                }.timeInMillis
                            }
                        } ?: Calendar.getInstance().apply {
                            add(Calendar.HOUR_OF_DAY, 1)
                            set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
                        }.timeInMillis
                        QuickCreate.event(taskApp, p.title, start, start + 60L * 60 * 1000)
                    }
                    else -> QuickCreate.note(taskApp, input)
                }
                text = ""
                onAdded()
                Toast.makeText(context, context.getString(R.string.quick_added), Toast.LENGTH_SHORT).show()
                taskApp.notifyWidgetsChanged()
            } catch (_: IllegalStateException) {
                Toast.makeText(context, context.getString(R.string.share_failed_no_list), Toast.LENGTH_LONG).show()
            }
        }
    }

    Column(modifier.fillMaxWidth().padding(horizontal = horizontalPadding.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        OutlinedTextField(
            value = text,
            onValueChange = { text = it },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            placeholder = { Text(stringResource(R.string.quick_hint)) },
            trailingIcon = if (voiceAvailable) {
                {
                    IconButton(
                        onClick = {
                            when {
                                listening -> stopListening()
                                ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
                                    PackageManager.PERMISSION_GRANTED -> startListening()
                                else -> micPermission.launch(Manifest.permission.RECORD_AUDIO)
                            }
                        },
                    ) {
                        Icon(
                            if (listening) Icons.Default.MicOff else Icons.Default.Mic,
                            contentDescription = stringResource(if (listening) R.string.voice_stop else R.string.voice_start),
                            tint = if (listening) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                        )
                    }
                }
            } else {
                null
            },
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
        )
        if (parsed != null) {
            val whenText = parsed.millis?.let {
                var flags = DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_WEEKDAY or DateUtils.FORMAT_ABBREV_ALL
                if (parsed.hasTime) flags = flags or DateUtils.FORMAT_SHOW_TIME
                DateUtils.formatDateTime(context, it, flags)
            }
            Text(
                if (whenText != null) {
                    stringResource(R.string.quick_preview, parsed.title, whenText)
                } else {
                    stringResource(R.string.quick_preview_no_date, parsed.title)
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            val labels = listOf(
                stringResource(R.string.quick_task),
                stringResource(R.string.quick_event),
                stringResource(R.string.quick_note),
            )
            EqualWidthButtons(labels) { idx, m ->
                FilledTonalButton(onClick = { add(idx) }, modifier = m) { Text(labels[idx], maxLines = 1) }
            }
        }
    }
}
