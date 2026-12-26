package app.taskdav.domain

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.speech.RecognitionService
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * Opt-in voice input for quick capture. The app itself never sends audio anywhere: it hands the microphone
 * to a speech recogniser installed on the phone. Which one is configurable (e.g. a local Whisper app that
 * provides a recognition service); "automatic" prefers the on-device recogniser of the system.
 */
object VoiceInput {
    private const val PREFS = "voice_input"
    private const val KEY = "enabled"
    private const val KEY_ENGINE = "engine"
    const val ENGINE_AUTO = "auto"

    data class Engine(val label: String, val component: ComponentName)

    private val _enabled = MutableStateFlow<Boolean?>(null)

    private fun prefs(c: Context) = c.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** Live value so the start page (kept composed) reacts when the switch is changed in the settings. */
    fun enabledFlow(c: Context): StateFlow<Boolean?> {
        if (_enabled.value == null) _enabled.value = isEnabled(c)
        return _enabled
    }

    fun isEnabled(c: Context): Boolean = prefs(c).getBoolean(KEY, false)

    fun setEnabled(c: Context, on: Boolean) {
        prefs(c).edit().putBoolean(KEY, on).apply()
        _enabled.value = on
    }

    /** [ENGINE_AUTO] or a flattened component name of an installed recognition service. */
    fun engine(c: Context): String = prefs(c).getString(KEY_ENGINE, ENGINE_AUTO) ?: ENGINE_AUTO

    fun setEngine(c: Context, value: String) {
        prefs(c).edit().putString(KEY_ENGINE, value).apply()
    }

    /** Recognition services installed on the phone (system recogniser, Whisper apps, ...). */
    fun installedEngines(c: Context): List<Engine> = try {
        val pm = c.packageManager
        pm.queryIntentServices(Intent(RecognitionService.SERVICE_INTERFACE), 0).map {
            Engine(
                label = "${it.loadLabel(pm)} (${it.serviceInfo.packageName})",
                component = ComponentName(it.serviceInfo.packageName, it.serviceInfo.name),
            )
        }.sortedBy { it.label.lowercase() }
    } catch (_: Exception) {
        emptyList()
    }

    fun selectedComponent(c: Context): ComponentName? {
        val e = engine(c)
        if (e == ENGINE_AUTO) return null
        return ComponentName.unflattenFromString(e)?.takeIf { sel -> installedEngines(c).any { it.component == sel } }
    }

    fun hasOnDevice(c: Context): Boolean =
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && SpeechRecognizer.isOnDeviceRecognitionAvailable(c)

    /** True if the phone has any way to turn speech into text (also on modified Android without Google services). */
    fun anyEngineFound(c: Context): Boolean =
        hasOnDevice(c) || SpeechRecognizer.isRecognitionAvailable(c) || installedEngines(c).isNotEmpty() ||
            Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).resolveActivity(c.packageManager) != null
}
