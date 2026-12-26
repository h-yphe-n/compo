package app.taskdav.widget

import android.content.Context
import android.content.Intent
import app.taskdav.MainActivity

object WidgetIntents {
    const val EXTRA_NAV_TAB = "app.taskdav.EXTRA_NAV_TAB"
    const val EXTRA_TASK_ID = "app.taskdav.EXTRA_TASK_ID"
    const val EXTRA_NOTE_ID = "app.taskdav.EXTRA_NOTE_ID"
    const val EXTRA_NEW_KIND = "app.taskdav.EXTRA_NEW_KIND"
    const val EXTRA_QUICK_ADD = "app.taskdav.EXTRA_QUICK_ADD"

    /** Opens the quick add dialog (natural-language line plus the normal editors). */
    fun quickAdd(context: Context): Intent =
        Intent(context, MainActivity::class.java).apply {
            action = "app.taskdav.action.QUICK_ADD"
            data = android.net.Uri.parse("taskdav://quickadd")
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                Intent.FLAG_ACTIVITY_CLEAR_TOP or
                Intent.FLAG_ACTIVITY_SINGLE_TOP
            putExtra(EXTRA_QUICK_ADD, true)
        }

    /** Like [openTab] but with its own data URI so the widget buttons get distinct PendingIntents. */
    fun openTabDistinct(context: Context, tab: String): Intent =
        openTab(context, tab).apply {
            action = "app.taskdav.action.OPEN_$tab"
            data = android.net.Uri.parse("taskdav://tab/$tab")
        }

    /** Opens the editor for a new "task", "event" or "note" (quick capture widget). */
    fun newItem(context: Context, kind: String): Intent =
        Intent(context, MainActivity::class.java).apply {
            action = "app.taskdav.action.NEW_$kind"
            data = android.net.Uri.parse("taskdav://new/$kind")
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                Intent.FLAG_ACTIVITY_CLEAR_TOP or
                Intent.FLAG_ACTIVITY_SINGLE_TOP
            putExtra(
                EXTRA_NAV_TAB,
                when (kind) {
                    "task" -> "tasks"
                    "event" -> "calendar"
                    else -> "notes"
                },
            )
            putExtra(EXTRA_NEW_KIND, kind)
        }

    fun openTab(context: Context, tab: String): Intent =
        Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                Intent.FLAG_ACTIVITY_CLEAR_TOP or
                Intent.FLAG_ACTIVITY_SINGLE_TOP
            putExtra(EXTRA_NAV_TAB, tab)
        }

    fun openTask(context: Context, taskId: Long): Intent =
        Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                Intent.FLAG_ACTIVITY_CLEAR_TOP or
                Intent.FLAG_ACTIVITY_SINGLE_TOP
            putExtra(EXTRA_NAV_TAB, "tasks")
            putExtra(EXTRA_TASK_ID, taskId)
        }

    fun openNote(context: Context, noteId: Long): Intent =
        Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                Intent.FLAG_ACTIVITY_CLEAR_TOP or
                Intent.FLAG_ACTIVITY_SINGLE_TOP
            putExtra(EXTRA_NAV_TAB, "notes")
            putExtra(EXTRA_NOTE_ID, noteId)
        }
}
