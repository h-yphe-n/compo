package app.taskdav.domain

import android.content.Context
import app.taskdav.R
import app.taskdav.caldav.IcalMapper

/** Display helpers for event attendees ("name<TAB>email" lines). */
object AttendeeFormat {
    /** Names to show: the name, or the part before @ when only an e-mail is known. */
    fun names(raw: String?): List<String> =
        IcalMapper.attendeeList(raw)
            .map { (name, email) -> name.ifBlank { email.substringBefore('@') } }
            .filter { it.isNotBlank() }

    /** "x, y, z" or null when nobody was added. */
    fun joined(raw: String?): String? = names(raw).takeIf { it.isNotEmpty() }?.joinToString(", ")

    /** "With x, y, z" (localized) or null when nobody was added. */
    fun withLine(context: Context, raw: String?): String? =
        joined(raw)?.let { context.getString(R.string.attendees_with, it) }
}
