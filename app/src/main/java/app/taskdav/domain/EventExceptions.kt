package app.taskdav.domain

import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

/** A single occurrence of a recurring event that was changed (a VEVENT with RECURRENCE-ID on the server). */
data class EventOverride(
    /** Start the occurrence originally had in the series (RECURRENCE-ID), epoch millis. */
    val rid: Long,
    val summary: String,
    val description: String?,
    val location: String?,
    val startMillis: Long,
    val endMillis: Long,
)

/** Storage helpers for the exceptions of a recurring event (cancelled and changed occurrences). */
object EventExceptions {
    fun parseExdates(raw: String?): Set<Long> =
        raw.orEmpty().split(',').mapNotNull { it.trim().toLongOrNull() }.toSet()

    fun encodeExdates(dates: Collection<Long>): String? =
        dates.distinct().sorted().takeIf { it.isNotEmpty() }?.joinToString(",")

    fun parseOverrides(raw: String?): List<EventOverride> {
        if (raw.isNullOrBlank()) return emptyList()
        return try {
            val array = JSONArray(raw)
            (0 until array.length()).map { i ->
                val o = array.getJSONObject(i)
                EventOverride(
                    rid = o.getLong("rid"),
                    summary = o.optString("summary"),
                    description = if (o.isNull("description")) null else o.optString("description").ifBlank { null },
                    location = if (o.isNull("location")) null else o.optString("location").ifBlank { null },
                    startMillis = o.getLong("start"),
                    endMillis = o.getLong("end"),
                )
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun encodeOverrides(list: Collection<EventOverride>): String? {
        if (list.isEmpty()) return null
        val array = JSONArray()
        list.sortedBy { it.rid }.forEach { ov ->
            array.put(
                JSONObject()
                    .put("rid", ov.rid)
                    .put("summary", ov.summary)
                    .put("description", ov.description ?: JSONObject.NULL)
                    .put("location", ov.location ?: JSONObject.NULL)
                    .put("start", ov.startMillis)
                    .put("end", ov.endMillis),
            )
        }
        return array.toString()
    }

    private val untilTimed: DateTimeFormatter =
        DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss'Z'").withZone(ZoneOffset.UTC)
    private val untilDate: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyyMMdd").withZone(ZoneOffset.UTC)

    /**
     * The rule ends right before the occurrence that starts at [rid]: UNTIL replaces COUNT/UNTIL.
     * All-day series store UTC-midnight dates, timed series use a UTC instant.
     */
    fun endBefore(rule: String, rid: Long, allDay: Boolean): String {
        val kept = rule.split(';').filter {
            it.isNotBlank() && !it.startsWith("COUNT=", true) && !it.startsWith("UNTIL=", true)
        }
        val until = if (allDay) {
            untilDate.format(Instant.ofEpochMilli(rid - 24L * 3600 * 1000))
        } else {
            untilTimed.format(Instant.ofEpochMilli(rid - 1000))
        }
        return (kept + "UNTIL=$until").joinToString(";")
    }

    /** Series rule for the part that starts at an occurrence: [remaining] counts the occurrences left (COUNT rules). */
    fun withCount(rule: String, remaining: Int): String {
        val kept = rule.split(';').filter { it.isNotBlank() && !it.startsWith("COUNT=", true) }
        return (kept + "COUNT=$remaining").joinToString(";")
    }

    fun countOf(rule: String): Int? =
        rule.split(';').firstOrNull { it.startsWith("COUNT=", true) }?.substringAfter('=')?.toIntOrNull()
}
