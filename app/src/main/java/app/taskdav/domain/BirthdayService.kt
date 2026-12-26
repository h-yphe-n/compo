package app.taskdav.domain

import android.content.Context
import app.taskdav.R
import app.taskdav.TaskDavApp
import app.taskdav.caldav.Birthday
import app.taskdav.caldav.ContactsClient
import app.taskdav.data.CollectionEntity
import app.taskdav.data.EventEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.ZoneOffset
import java.util.concurrent.TimeUnit

/**
 * Birthdays from the CardDAV contacts of the configured account(s), shown in a local-only,
 * read-only calendar with yearly repeating all-day events. The switch in the settings creates
 * or removes that calendar; nothing is ever written back to the contacts or synced to the server.
 */
object BirthdayService {
    const val HREF = "local://birthdays/"
    private const val DEFAULT_COLOR = 0xFFD81B60.toInt()
    private const val PREFS = "birthdays"
    private const val KEY_LAST_REFRESH = "last_refresh"

    fun isBirthdayCollection(c: CollectionEntity) = c.href.startsWith(HREF, ignoreCase = true)

    suspend fun isEnabled(app: TaskDavApp): Boolean = withContext(Dispatchers.IO) {
        app.database.collections().getByHref(HREF) != null
    }

    /** Loads the contacts and (re)creates the birthday calendar. Returns the number of birthdays. */
    suspend fun enable(app: TaskDavApp): Int = withContext(Dispatchers.IO) {
        val accounts = app.accountStore.loadAll()
        if (accounts.isEmpty()) throw IllegalStateException(app.getString(R.string.attendees_no_account))
        val all = ArrayList<Birthday>()
        var lastError: Exception? = null
        var anyOk = false
        for (creds in accounts) {
            try {
                all += ContactsClient().loadBirthdays(creds)
                anyOk = true
            } catch (e: Exception) {
                lastError = e
            }
        }
        if (!anyOk) throw lastError ?: IllegalStateException("No contacts")
        save(app, all.distinctBy { it.name.lowercase() + "|" + it.month + "-" + it.day })
    }

    suspend fun disable(app: TaskDavApp) = withContext(Dispatchers.IO) {
        val db = app.database
        val existing = db.collections().getByHref(HREF) ?: return@withContext
        db.events().deleteAllForCollection(existing.id)
        db.collections().deleteById(existing.id)
        app.notifyWidgetsChanged()
    }

    /** Called after a sync: refreshes at most once a day, and only while the switch is on. */
    suspend fun refreshIfDue(app: TaskDavApp) {
        if (!isEnabled(app)) return
        val prefs = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val last = prefs.getLong(KEY_LAST_REFRESH, 0L)
        if (System.currentTimeMillis() - last < TimeUnit.DAYS.toMillis(1)) return
        try {
            enable(app)
        } catch (_: Exception) {
            // keep the old list; try again after the next sync
        }
    }

    private suspend fun save(app: TaskDavApp, birthdays: List<Birthday>): Int {
        val db = app.database
        val existing = db.collections().getByHref(HREF)
        val entity = CollectionEntity(
            id = existing?.id ?: 0,
            href = HREF,
            displayName = app.getString(R.string.birthdays_calendar_name),
            colorArgb = existing?.colorArgb ?: DEFAULT_COLOR,
            supportsVtodo = false,
            supportsVevent = true,
            supportsVjournal = false,
            enabled = existing?.enabled ?: true,
            colorLocked = existing?.colorLocked ?: false,
        )
        val collectionId = if (existing == null) {
            db.collections().upsert(entity)
        } else {
            db.collections().update(entity)
            existing.id
        }
        db.events().deleteAllForCollection(collectionId)
        birthdays.forEachIndexed { index, b ->
            val year = b.year ?: 2000
            val date = runCatching { LocalDate.of(year, b.month, b.day) }.getOrNull()
                ?: LocalDate.of(2000, b.month, minOf(b.day, 28))
            val start = date.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
            db.events().upsert(
                EventEntity(
                    uid = "birthday-${b.name.hashCode()}-${b.month}${b.day}-$index@taskdav.local",
                    href = null,
                    etag = null,
                    collectionId = collectionId,
                    summary = "🎂 " + b.name,
                    description = b.year?.let { app.getString(R.string.birthdays_born_in, it) },
                    dtStartMillis = start,
                    dtEndMillis = start + TimeUnit.DAYS.toMillis(1),
                    allDay = true,
                    rrule = "FREQ=YEARLY",
                    icsRaw = null,
                    dirty = false,
                ),
            )
        }
        app.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putLong(KEY_LAST_REFRESH, System.currentTimeMillis()).apply()
        app.notifyWidgetsChanged()
        return birthdays.size
    }
}
