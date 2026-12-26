package app.taskdav.sync

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import app.taskdav.TaskDavApp
import app.taskdav.domain.SettingsBackup
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit

/**
 * Automatic backup of the app settings into the app's private storage (last [KEEP] copies).
 * Note: these copies are removed together with the app; use the manual export for a copy elsewhere.
 */
object AutoBackup {
    private const val PREFS = "auto_backup"
    private const val KEY_ENABLED = "enabled"
    private const val KEY_LAST = "last"
    private const val KEEP = 5
    private const val MAX_AGE_MS = 7L * 24 * 60 * 60 * 1000
    const val UNIQUE = "compo_auto_backup"

    private fun prefs(c: Context) = c.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun isEnabled(c: Context): Boolean = prefs(c).getBoolean(KEY_ENABLED, true)

    fun setEnabled(c: Context, on: Boolean) {
        prefs(c).edit().putBoolean(KEY_ENABLED, on).apply()
        if (on) schedule(c) else WorkManager.getInstance(c).cancelUniqueWork(UNIQUE)
    }

    fun lastBackupTime(c: Context): Long = prefs(c).getLong(KEY_LAST, 0L)

    private fun dir(c: Context) = File(c.applicationContext.filesDir, "backups")

    fun schedule(c: Context) {
        val req = PeriodicWorkRequestBuilder<AutoBackupWorker>(1, TimeUnit.DAYS).build()
        WorkManager.getInstance(c).enqueueUniquePeriodicWork(UNIQUE, ExistingPeriodicWorkPolicy.KEEP, req)
    }

    /** Called at app start: schedules the worker and makes a copy right away if the last one is old. */
    suspend fun ensure(app: TaskDavApp) {
        if (!isEnabled(app)) return
        schedule(app)
        if (System.currentTimeMillis() - lastBackupTime(app) > MAX_AGE_MS) runNow(app)
    }

    suspend fun runNow(app: TaskDavApp) {
        val text = SettingsBackup.export(app)
        val d = dir(app)
        d.mkdirs()
        val stamp = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())
        File(d, "compo-settings-$stamp.json").writeText(text)
        prefs(app).edit().putLong(KEY_LAST, System.currentTimeMillis()).apply()
        files(app).drop(KEEP).forEach { runCatching { it.delete() } }
    }

    /** Newest first. */
    fun files(c: Context): List<File> =
        dir(c).listFiles { f -> f.name.startsWith("compo-settings-") && f.name.endsWith(".json") }
            ?.sortedByDescending { it.name } ?: emptyList()

    fun latestText(c: Context): String? = files(c).firstOrNull()?.readText()
}

class AutoBackupWorker(appContext: Context, params: WorkerParameters) : CoroutineWorker(appContext, params) {
    override suspend fun doWork(): Result {
        val app = applicationContext as TaskDavApp
        return try {
            if (AutoBackup.isEnabled(app)) AutoBackup.runNow(app)
            Result.success()
        } catch (_: Exception) {
            Result.retry()
        }
    }
}
