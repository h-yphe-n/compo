package app.taskdav.reminders

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/** Fires reminders and re-arms the next alarm. Also runs after boot, time/zone change and app update. */
class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                if (intent != null && intent.action == ReminderScheduler.ACTION_SNOOZE) {
                    ReminderScheduler.snooze(context, intent)
                } else if (intent != null && intent.action == ReminderScheduler.ACTION_DONE) {
                    ReminderScheduler.markDone(context, intent)
                } else {
                    ReminderScheduler.processAndReschedule(context)
                }
            } catch (_: Exception) {
            } finally {
                pending.finish()
            }
        }
    }
}
