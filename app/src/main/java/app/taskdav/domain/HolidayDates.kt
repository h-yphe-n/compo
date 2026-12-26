package app.taskdav.domain

import app.taskdav.data.TaskDavDatabase
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

/**
 * Dates of the holidays in the downloaded (local-only) holiday calendars. Repeat rules marked
 * "skip holidays" read this set; it is refreshed at app start and whenever holidays are saved or removed.
 */
object HolidayDates {
    @Volatile
    var dates: Set<LocalDate> = emptySet()
        private set

    suspend fun reload(db: TaskDavDatabase) {
        val result = HashSet<LocalDate>()
        db.collections().getAll()
            .filter { it.enabled && it.href.startsWith(HolidayService.HREF_PREFIX, ignoreCase = true) }
            .forEach { collection ->
                db.events().getByCollection(collection.id).forEach { event ->
                    event.dtStartMillis?.let {
                        // Holidays are stored as all-day events at UTC midnight
                        result += Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate()
                    }
                }
            }
        dates = result
    }
}
