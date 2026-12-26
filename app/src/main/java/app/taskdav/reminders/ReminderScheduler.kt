package app.taskdav.reminders

import android.Manifest
import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.RingtoneManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import app.taskdav.MainActivity
import app.taskdav.TaskDavApp
import app.taskdav.R
import app.taskdav.data.TaskDavDatabase
import app.taskdav.domain.EventRecurrence
import app.taskdav.domain.TaskTreeBuilder
import app.taskdav.sync.CalDavSyncWorker
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONObject
import java.util.Calendar
import java.util.TimeZone
import java.util.concurrent.TimeUnit

/**
 * Local reminders for events and tasks.
 *
 * Only ONE alarm is ever registered with the system: the next due reminder. When it fires (or after boot,
 * app start, sync or an edit) [processAndReschedule] posts everything that became due and registers the next one.
 */
object ReminderScheduler {
    const val ACTION_FIRE = "app.taskdav.action.REMINDER_FIRE"
    const val ACTION_SNOOZE = "app.taskdav.action.REMINDER_SNOOZE"
    const val ACTION_DONE = "app.taskdav.action.REMINDER_DONE"
    private const val EXTRA_KEY = "key"
    private const val EXTRA_TITLE = "title"
    private const val EXTRA_WHEN = "when"
    private const val EXTRA_ALL_DAY = "allDay"
    private const val EXTRA_SOUND = "sound"
    private const val EXTRA_TASK = "task"
    private const val EXTRA_MINUTES = "minutes"
    private const val KEY_SNOOZED = "snoozed"
    /** Snooze lengths of the notification buttons; [SNOOZE_TOMORROW] = next morning at 9:00. */
    private const val SNOOZE_SHORT = 10
    private const val SNOOZE_LONG = 60
    private const val SNOOZE_TOMORROW = -1
    private val lock = Mutex()
    const val CHANNEL_SILENT = "reminders_silent"
    const val CHANNEL_SOUND = "reminders_sound"

    private const val PREFS = "reminders"
    private const val KEY_LAST_PROCESSED = "last_processed"
    private const val REQUEST_CODE = 4711
    /** Reminders missed by more than this (device off, etc.) are skipped instead of spamming. */
    private val MAX_LATE_MS = TimeUnit.HOURS.toMillis(2)
    private val HORIZON_MS = TimeUnit.DAYS.toMillis(400)

    private data class Due(
        val key: String,
        val triggerAt: Long,
        val title: String,
        val whenMillis: Long,
        val allDay: Boolean,
        val sound: Boolean,
        val isTask: Boolean,
    )

    fun ensureChannels(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val nm = context.getSystemService(NotificationManager::class.java)
        val silent = NotificationChannel(
            CHANNEL_SILENT,
            context.getString(R.string.reminder_channel_silent),
            NotificationManager.IMPORTANCE_DEFAULT,
        ).apply { setSound(null, null) }
        val sound = NotificationChannel(
            CHANNEL_SOUND,
            context.getString(R.string.reminder_channel_sound),
            NotificationManager.IMPORTANCE_HIGH,
        ).apply {
            setSound(
                RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION),
                AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_NOTIFICATION)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build(),
            )
            enableVibration(true)
        }
        nm.createNotificationChannel(silent)
        nm.createNotificationChannel(sound)
    }

    /** Local midnight of the calendar date stored as UTC midnight (all-day events). */
    private fun allDayToLocal(utcMillis: Long): Long {
        val utc = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply { timeInMillis = utcMillis }
        return Calendar.getInstance().apply {
            clear()
            set(utc.get(Calendar.YEAR), utc.get(Calendar.MONTH), utc.get(Calendar.DAY_OF_MONTH))
        }.timeInMillis
    }

    private suspend fun collectDue(context: Context, from: Long, to: Long): List<Due> {
        val db = TaskDavDatabase.get(context)
        val out = mutableListOf<Due>()
        for (event in db.events().getActive()) {
            val lead = event.reminderMinutes ?: continue
            val start = event.dtStartMillis ?: continue
            val leadMs = TimeUnit.MINUTES.toMillis(lead.toLong())
            // Occurrences whose reminder falls into (from, to]
            val occurrences = if (event.rrule.isNullOrBlank()) {
                listOf(event)
            } else {
                EventRecurrence.expandInRange(event, from + leadMs - TimeUnit.DAYS.toMillis(1), to + leadMs + 1)
            }
            for (occ in occurrences) {
                val occStart = occ.dtStartMillis ?: continue
                val eventAt = if (event.allDay) allDayToLocal(occStart) else occStart
                val trigger = eventAt - leadMs
                if (trigger > from && trigger <= to) {
                    out += Due(
                        "e:${event.uid}:$occStart", trigger, event.summary, eventAt,
                        event.allDay, event.reminderSound, false,
                    )
                }
            }
        }
        for (task in db.tasks().getActive()) {
            val lead = task.reminderMinutes ?: continue
            if (task.isCategory || task.completedMillis != null ||
                task.status.equals("COMPLETED", true) || task.status.equals("CANCELLED", true)
            ) continue
            val at = task.dueMillis ?: task.dtStartMillis ?: continue
            val trigger = at - TimeUnit.MINUTES.toMillis(lead.toLong())
            if (trigger > from && trigger <= to) {
                out += Due("t:${task.uid}", trigger, task.summary, at, false, task.reminderSound, true)
            }
        }
        return out.sortedBy { it.triggerAt }
    }

    /** Post reminders that became due since the last run, then arm the alarm for the next one. */
    suspend fun processAndReschedule(context: Context) = lock.withLock { processLocked(context) }

    /** Called by the snooze buttons of a reminder notification. */
    suspend fun snooze(context: Context, intent: Intent) = lock.withLock {
        val app = context.applicationContext
        val key = intent.getStringExtra(EXTRA_KEY) ?: return@withLock
        val minutes = intent.getIntExtra(EXTRA_MINUTES, SNOOZE_SHORT)
        val trigger = if (minutes == SNOOZE_TOMORROW) {
            Calendar.getInstance().apply {
                add(Calendar.DAY_OF_MONTH, 1)
                set(Calendar.HOUR_OF_DAY, 9)
                set(Calendar.MINUTE, 0)
                set(Calendar.SECOND, 0)
                set(Calendar.MILLISECOND, 0)
            }.timeInMillis
        } else {
            System.currentTimeMillis() + TimeUnit.MINUTES.toMillis(minutes.toLong())
        }
        val entry = Due(
            key = key,
            triggerAt = trigger,
            title = intent.getStringExtra(EXTRA_TITLE).orEmpty(),
            whenMillis = intent.getLongExtra(EXTRA_WHEN, trigger),
            allDay = intent.getBooleanExtra(EXTRA_ALL_DAY, false),
            sound = intent.getBooleanExtra(EXTRA_SOUND, false),
            isTask = intent.getBooleanExtra(EXTRA_TASK, false),
        )
        NotificationManagerCompat.from(app).cancel(key.hashCode())
        val prefs = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        saveSnoozed(prefs, loadSnoozed(prefs).filter { it.key != key } + entry)
        processLocked(app)
    }

    /** "Done" button of a task reminder: completes the task, dismisses the notification and drops any snooze. */
    suspend fun markDone(context: Context, intent: Intent) {
        val app = context.applicationContext
        val key = intent.getStringExtra(EXTRA_KEY) ?: return
        NotificationManagerCompat.from(app).cancel(key.hashCode())
        val prefs = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        saveSnoozed(prefs, loadSnoozed(prefs).filter { it.key != key })
        if (!key.startsWith("t:")) return
        val task = TaskDavDatabase.get(app).tasks().getByUid(key.removePrefix("t:")) ?: return
        val taskApp = app as? TaskDavApp ?: return
        if (!TaskTreeBuilder.isCompleted(task)) taskApp.repository.toggleComplete(task.id)
        CalDavSyncWorker.enqueueNow(taskApp)
    }

    private fun loadSnoozed(prefs: android.content.SharedPreferences): List<Due> =
        prefs.getStringSet(KEY_SNOOZED, emptySet()).orEmpty().mapNotNull { raw ->
            runCatching {
                val o = JSONObject(raw)
                Due(
                    o.getString("k"), o.getLong("t"), o.getString("ti"), o.getLong("w"),
                    o.getBoolean("a"), o.getBoolean("s"), o.getBoolean("task"),
                )
            }.getOrNull()
        }

    private fun saveSnoozed(prefs: android.content.SharedPreferences, list: List<Due>) {
        val raw = list.map {
            JSONObject().put("k", it.key).put("t", it.triggerAt).put("ti", it.title).put("w", it.whenMillis)
                .put("a", it.allDay).put("s", it.sound).put("task", it.isTask).toString()
        }.toSet()
        prefs.edit().putStringSet(KEY_SNOOZED, raw).apply()
    }

    private suspend fun processLocked(context: Context) {
        val app = context.applicationContext
        ensureChannels(app)
        val prefs = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val now = System.currentTimeMillis()
        val last = prefs.getLong(KEY_LAST_PROCESSED, 0L)
        if (last == 0L) {
            // First run: do not replay the past
            prefs.edit().putLong(KEY_LAST_PROCESSED, now).apply()
        } else if (now > last) {
            val windowStart = maxOf(last, now - MAX_LATE_MS)
            for (due in collectDue(app, windowStart, now)) post(app, due)
            prefs.edit().putLong(KEY_LAST_PROCESSED, now).apply()
        } else {
            // Clock moved backwards
            prefs.edit().putLong(KEY_LAST_PROCESSED, now).apply()
        }
        // Snoozed reminders: post those that are due again, keep the rest
        val snoozed = loadSnoozed(prefs)
        val dueAgain = snoozed.filter { it.triggerAt <= now }
        if (dueAgain.isNotEmpty()) {
            dueAgain.forEach { post(app, it) }
            saveSnoozed(prefs, snoozed - dueAgain.toSet())
        }
        val nextSnooze = snoozed.filter { it.triggerAt > now }.minOfOrNull { it.triggerAt }
        val next = collectDue(app, now, now + HORIZON_MS).firstOrNull()
        arm(app, listOfNotNull(next?.triggerAt, nextSnooze).minOrNull())
    }

    private fun arm(context: Context, triggerAt: Long?) {
        val am = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val pi = pendingIntent(context)
        am.cancel(pi)
        if (triggerAt == null) return
        val canExact = Build.VERSION.SDK_INT < Build.VERSION_CODES.S || am.canScheduleExactAlarms()
        try {
            if (canExact) {
                am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pi)
            } else {
                am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pi)
            }
        } catch (_: SecurityException) {
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pi)
        }
    }

    private fun pendingIntent(context: Context): PendingIntent {
        val intent = Intent(context, ReminderReceiver::class.java).setAction(ACTION_FIRE)
        return PendingIntent.getBroadcast(
            context, REQUEST_CODE, intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    private fun post(context: Context, due: Due) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) return
        val open = PendingIntent.getActivity(
            context, due.key.hashCode(),
            Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val whenText = if (due.allDay) {
            android.text.format.DateUtils.formatDateTime(
                context, due.whenMillis, android.text.format.DateUtils.FORMAT_SHOW_DATE or
                    android.text.format.DateUtils.FORMAT_SHOW_WEEKDAY,
            )
        } else {
            android.text.format.DateUtils.formatDateTime(
                context, due.whenMillis, android.text.format.DateUtils.FORMAT_SHOW_DATE or
                    android.text.format.DateUtils.FORMAT_SHOW_TIME or android.text.format.DateUtils.FORMAT_SHOW_WEEKDAY,
            )
        }
        val builder = NotificationCompat.Builder(context, if (due.sound) CHANNEL_SOUND else CHANNEL_SILENT)
            .setSmallIcon(R.drawable.ic_stat_reminder)
            .setContentTitle(due.title)
            .setContentText(whenText)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setPriority(if (due.sound) NotificationCompat.PRIORITY_HIGH else NotificationCompat.PRIORITY_DEFAULT)
            .setAutoCancel(true)
            .setContentIntent(open)
        if (!due.sound) builder.setSilent(true)
        // Android shows at most three buttons: tasks get "Done" plus two snooze options
        if (due.isTask) {
            val doneIntent = Intent(context, ReminderReceiver::class.java)
                .setAction(ACTION_DONE)
                .putExtra(EXTRA_KEY, due.key)
            val donePending = PendingIntent.getBroadcast(
                context, due.key.hashCode() * 10 + 4, doneIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            builder.addAction(0, context.getString(R.string.reminder_done), donePending)
        }
        val snoozeOptions = listOf(
            Triple(R.string.reminder_snooze_10, SNOOZE_SHORT, 1),
            Triple(R.string.reminder_snooze_60, SNOOZE_LONG, 2),
            Triple(R.string.reminder_snooze_tomorrow, SNOOZE_TOMORROW, 3),
        ).filter { !due.isTask || it.third != 1 }
        snoozeOptions.forEach { (label, minutes, index) ->
            val snoozeIntent = Intent(context, ReminderReceiver::class.java)
                .setAction(ACTION_SNOOZE)
                .putExtra(EXTRA_KEY, due.key)
                .putExtra(EXTRA_TITLE, due.title)
                .putExtra(EXTRA_WHEN, due.whenMillis)
                .putExtra(EXTRA_ALL_DAY, due.allDay)
                .putExtra(EXTRA_SOUND, due.sound)
                .putExtra(EXTRA_TASK, due.isTask)
                .putExtra(EXTRA_MINUTES, minutes)
            val pending = PendingIntent.getBroadcast(
                context, due.key.hashCode() * 10 + index, snoozeIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            builder.addAction(0, context.getString(label), pending)
        }
        try {
            NotificationManagerCompat.from(context).notify(due.key.hashCode(), builder.build())
        } catch (_: SecurityException) {
        }
    }
}
