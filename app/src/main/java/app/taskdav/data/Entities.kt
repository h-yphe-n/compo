package app.taskdav.data

import androidx.room.Entity
import androidx.room.Ignore
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(tableName = "collections")
data class CollectionEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val href: String,
    val displayName: String,
    val colorArgb: Int?,
    val supportsVtodo: Boolean,
    val supportsVevent: Boolean,
    val supportsVjournal: Boolean,
    val ctag: String? = null,
    val syncToken: String? = null,
    val enabled: Boolean = true,
    /** Which configured server account this collection belongs to. */
    val accountId: String = DEFAULT_ACCOUNT_ID,
    /** Server ctag at the time of the last successful pull (to skip unchanged collections). */
    val lastPulledCtag: String? = null,
    /** True when the user picked this calendar's colour; sync then keeps it instead of the server colour. */
    val colorLocked: Boolean = false,
)

@Entity(
    tableName = "tasks",
    indices = [
        Index(value = ["uid"], unique = true),
        Index(value = ["collectionId"]),
        Index(value = ["parentUid"]),
    ]
)
data class TaskEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val uid: String,
    val href: String?,
    val etag: String?,
    val collectionId: Long,
    val summary: String,
    val description: String?,
    val status: String?,
    val percentComplete: Int?,
    val priority: Int?,
    val dtStartMillis: Long?,
    val dueMillis: Long?,
    val completedMillis: Long?,
    val categories: String?,
    /** Parent task UID from RELATED-TO;RELTYPE=PARENT */
    val parentUid: String?,
    /** Linked VEVENT UID from RELATED-TO;RELTYPE=RELATED */
    val linkedEventUid: String?,
    /** Manual order among siblings (same parent); lower = higher in list */
    val sortOrder: Int = 0,
    /** Nestable folder VTODO (X-TASKDAV-KIND:CATEGORY) */
    val isCategory: Boolean = false,
    /** Reminder lead time in minutes before due/start (null = no reminder). Synced as VALARM. */
    val reminderMinutes: Int? = null,
    /** true = notification with sound (VALARM ACTION:AUDIO), false = silent notification (DISPLAY). */
    val reminderSound: Boolean = false,
    /** iCalendar RRULE value (without property name); the due date moves on when the task is completed. */
    val rrule: String? = null,
    /** UID of a task that has to be finished first (RELATED-TO;RELTYPE=DEPENDS-ON). */
    val dependsOnUid: String? = null,
    val icsRaw: String?,
    val dirty: Boolean = false,
    val deleted: Boolean = false,
    val updatedAt: Long = System.currentTimeMillis(),
)

@Entity(
    tableName = "events",
    indices = [
        Index(value = ["uid"], unique = true),
        Index(value = ["collectionId"]),
    ]
)
data class EventEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val uid: String,
    val href: String?,
    val etag: String?,
    val collectionId: Long,
    val summary: String,
    val description: String?,
    val location: String? = null,
    val dtStartMillis: Long?,
    val dtEndMillis: Long?,
    val allDay: Boolean = false,
    /** iCalendar RRULE value without the property name, e.g. FREQ=WEEKLY;INTERVAL=2 */
    val rrule: String? = null,
    /** Row id in [android.provider.CalendarContract.Events] when mirrored to the phone calendar. */
    val systemEventId: Long? = null,
    val reminderMinutes: Int? = null,
    val reminderSound: Boolean = false,
    /** Attendees, one per line as "name<TAB>email". Synced as ATTENDEE;CN=…:mailto:… */
    val attendees: String? = null,
    /** Time zone (IANA id) in which a recurring series keeps its wall-clock time; "UTC" for UTC series. */
    val tzid: String? = null,
    /** True: the series has no fixed zone and keeps its clock time in whatever zone the device is in. */
    val floating: Boolean = false,
    /** Cancelled occurrences of a recurring event (EXDATE): original start instants, comma separated. */
    val exdates: String? = null,
    /** Changed single occurrences (VEVENT with RECURRENCE-ID) as a JSON array, see EventExceptions. */
    val overrides: String? = null,
    val icsRaw: String?,
    val dirty: Boolean = false,
    val deleted: Boolean = false,
    val updatedAt: Long = System.currentTimeMillis(),
) {
    /**
     * Not stored. Set on an expanded occurrence whose start was moved by an exception:
     * the start the occurrence originally had in the series (RECURRENCE-ID).
     */
    @Ignore
    var occurrenceRid: Long? = null
}

@Entity(
    tableName = "notes",
    indices = [
        Index(value = ["uid"], unique = true),
        Index(value = ["collectionId"]),
    ]
)
data class NoteEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val uid: String,
    val href: String?,
    val etag: String?,
    val collectionId: Long,
    val summary: String,
    val description: String?,
    val dtStartMillis: Long?,
    val categories: String?,
    val icsRaw: String?,
    val dirty: Boolean = false,
    val deleted: Boolean = false,
    val updatedAt: Long = System.currentTimeMillis(),
)

@Entity(tableName = "sync_meta")
data class SyncMetaEntity(
    @PrimaryKey val key: String,
    val value: String,
)
