package app.taskdav.caldav

import app.taskdav.domain.EventOverride
import app.taskdav.domain.EventRecurrence
import net.fortuna.ical4j.data.CalendarBuilder
import net.fortuna.ical4j.data.CalendarOutputter
import net.fortuna.ical4j.model.Calendar
import net.fortuna.ical4j.model.Component
import net.fortuna.ical4j.model.Date
import net.fortuna.ical4j.model.DateTime
import net.fortuna.ical4j.model.Parameter
import net.fortuna.ical4j.model.Property
import net.fortuna.ical4j.model.component.VEvent
import net.fortuna.ical4j.model.component.VJournal
import net.fortuna.ical4j.model.component.VToDo
import net.fortuna.ical4j.model.parameter.RelType
import net.fortuna.ical4j.model.parameter.Value
import net.fortuna.ical4j.model.property.Categories
import net.fortuna.ical4j.model.property.Completed
import net.fortuna.ical4j.model.property.Description
import net.fortuna.ical4j.model.property.DtEnd
import net.fortuna.ical4j.model.property.DtStamp
import net.fortuna.ical4j.model.property.DtStart
import net.fortuna.ical4j.model.property.Due
import net.fortuna.ical4j.model.property.LastModified
import net.fortuna.ical4j.model.property.Location
import net.fortuna.ical4j.model.property.PercentComplete
import net.fortuna.ical4j.model.property.Priority
import net.fortuna.ical4j.model.property.ProdId
import net.fortuna.ical4j.model.property.RRule
import net.fortuna.ical4j.model.property.RelatedTo
import net.fortuna.ical4j.model.property.Status
import net.fortuna.ical4j.model.property.Summary
import net.fortuna.ical4j.model.property.Uid
import net.fortuna.ical4j.model.property.Version
import net.fortuna.ical4j.model.property.XProperty
import java.io.StringReader
import java.io.StringWriter
import java.util.TimeZone
import java.util.UUID

const val X_TASKDAV_KIND = "X-TASKDAV-KIND"
const val X_TASKDAV_SORT = "X-TASKDAV-SORT"
/** Marks a repeat rule that skips public holidays from the local holiday calendars (not part of RFC 5545). */
const val X_TASKDAV_SKIP_HOLIDAYS = "X-TASKDAV-SKIP-HOLIDAYS"
const val KIND_CATEGORY = "CATEGORY"

data class ParsedTodo(
    val uid: String,
    val summary: String,
    val description: String?,
    val status: String?,
    val percentComplete: Int?,
    val priority: Int?,
    val dtStartMillis: Long?,
    val dueMillis: Long?,
    val completedMillis: Long?,
    val categories: String?,
    val parentUid: String?,
    val linkedEventUid: String?,
    val isCategory: Boolean = false,
    val sortOrder: Int = 0,
    val lastModifiedMillis: Long? = null,
    val reminderMinutes: Int? = null,
    val reminderSound: Boolean = false,
    val rrule: String? = null,
    val dependsOnUid: String? = null,
    val icsRaw: String,
)

data class ParsedEvent(
    val uid: String,
    val summary: String,
    val description: String?,
    val location: String?,
    val dtStartMillis: Long?,
    val dtEndMillis: Long?,
    val allDay: Boolean,
    val rrule: String?,
    val lastModifiedMillis: Long? = null,
    val reminderMinutes: Int? = null,
    val reminderSound: Boolean = false,
    val attendees: String? = null,
    val tzid: String? = null,
    val floating: Boolean = false,
    val exdates: List<Long> = emptyList(),
    val overrides: List<EventOverride> = emptyList(),
    val icsRaw: String,
)

data class ParsedNote(
    val uid: String,
    val summary: String,
    val description: String?,
    val dtStartMillis: Long?,
    val categories: String?,
    val lastModifiedMillis: Long? = null,
    val icsRaw: String,
)

object IcalMapper {
    init {
        System.setProperty(
            "net.fortuna.ical4j.timezone.cache.impl",
            "net.fortuna.ical4j.util.MapTimeZoneCache",
        )
        System.setProperty("net.fortuna.ical4j.timezone.update.enabled", "false")
        System.setProperty("ical4j.parsing.relaxed", "true")
        System.setProperty("ical4j.unfolding.relaxed", "true")
        System.setProperty("ical4j.validation.relaxed", "true")
    }

    fun parseTodos(ics: String): List<ParsedTodo> {
        val calendar = CalendarBuilder().build(StringReader(ics))
        val todos = calendar.getComponents<VToDo>(Component.VTODO)
        return todos.map { todo ->
            var parentUid: String? = null
            var linkedEventUid: String? = null
            var dependsOnUid: String? = null
            val relatedProps = mutableListOf<RelatedTo>()
            for (prop in todo.properties) {
                val p = prop as Property
                if (p.name.equals(Property.RELATED_TO, ignoreCase = true)) {
                    relatedProps += p as RelatedTo
                }
            }
            for (relatedTo in relatedProps) {
                val relValue = (relatedTo.getParameter(Parameter.RELTYPE) as? Parameter)?.value?.uppercase()
                val relatedUid = normalizeUid(relatedTo.value) ?: continue
                when (relValue) {
                    "PARENT" -> parentUid = relatedUid
                    "CHILD" -> Unit
                    "DEPENDS-ON" -> dependsOnUid = relatedUid
                    "RELATED", "SIBLING" -> if (linkedEventUid == null) {
                        linkedEventUid = relatedUid
                    }
                    null -> {
                        // RFC default is PARENT; a second untyped RELATED-TO is the linked event
                        if (parentUid == null) parentUid = relatedUid
                        else if (linkedEventUid == null) linkedEventUid = relatedUid
                    }
                    else -> if (linkedEventUid == null) linkedEventUid = relatedUid
                }
            }
            ParsedTodo(
                uid = todo.uid?.value ?: UUID.randomUUID().toString(),
                summary = todo.summary?.value.orEmpty().ifBlank { "(untitled)" },
                description = todo.description?.value
                    ?: (todo.getProperty(Property.DESCRIPTION) as? Description)?.value,
                status = todo.status?.value,
                percentComplete = todo.percentComplete?.percentage,
                priority = todo.priority?.level,
                dtStartMillis = todo.startDate?.date?.toInstantMillis()
                    ?: (todo.getProperty(Property.DTSTART) as? DtStart)?.date?.toInstantMillis(),
                dueMillis = todo.due?.date?.toInstantMillis()
                    ?: (todo.getProperty(Property.DUE) as? Due)?.date?.toInstantMillis(),
                completedMillis = todo.dateCompleted?.date?.toInstantMillis()
                    ?: (todo.getProperty(Property.COMPLETED) as? Completed)?.date?.toInstantMillis(),
                categories = (todo.getProperty(Property.CATEGORIES) as? Categories)?.value,
                parentUid = parentUid,
                linkedEventUid = linkedEventUid,
                dependsOnUid = dependsOnUid,
                isCategory = todo.properties
                    .filterIsInstance<Property>()
                    .any { prop ->
                        prop.name.equals(X_TASKDAV_KIND, ignoreCase = true) &&
                            prop.value.equals(KIND_CATEGORY, ignoreCase = true)
                    },
                sortOrder = todo.properties
                    .filterIsInstance<Property>()
                    .firstOrNull { it.name.equals(X_TASKDAV_SORT, ignoreCase = true) }
                    ?.value
                    ?.toIntOrNull()
                    ?: 0,
                lastModifiedMillis = readLastModifiedMillis(todo.properties),
                reminderMinutes = parseAlarm(ics).first,
                reminderSound = parseAlarm(ics).second,
                rrule = withSkipFlag(
                    (todo.getProperty(Property.RRULE) as? RRule)?.value
                        ?: todo.properties
                            .filterIsInstance<Property>()
                            .firstOrNull { it.name.equals(Property.RRULE, ignoreCase = true) }
                            ?.value,
                    todo.properties.filterIsInstance<Property>()
                        .any { it.name.equals(X_TASKDAV_SKIP_HOLIDAYS, ignoreCase = true) },
                ),
                icsRaw = ics,
            )
        }
    }

    /**
     * One entry per event UID. Changed single occurrences (VEVENTs with RECURRENCE-ID) and cancelled ones
     * (EXDATE) are folded into the series' entry instead of overwriting it.
     */
    fun parseEvents(ics: String): List<ParsedEvent> {
        val pairs = parseEachEvent(ics)
        val result = mutableListOf<ParsedEvent>()
        for ((_, group) in pairs.groupBy { it.second.uid }) {
            val masterPair = group.firstOrNull { it.first.recurrenceId == null } ?: group.first()
            val master = masterPair.second
            if (masterPair.first.recurrenceId != null) {
                // Only exceptions present (no series component): keep the old behaviour
                result += master
                continue
            }
            val masterDuration = (master.dtEndMillis ?: 0L) - (master.dtStartMillis ?: 0L)
            val overrides = group.filter { it.first.recurrenceId != null }.mapNotNull { (event, parsed) ->
                val rid = event.recurrenceId?.date?.toInstantMillis() ?: return@mapNotNull null
                val start = parsed.dtStartMillis ?: return@mapNotNull null
                val end = parsed.dtEndMillis?.takeIf { it > start }
                    ?: (start + masterDuration.coerceAtLeast(60_000L))
                EventOverride(rid, parsed.summary, parsed.description, parsed.location, start, end)
            }
            result += master.copy(
                exdates = parseExdates(masterPair.first),
                overrides = overrides,
            )
        }
        return result
    }

    private fun parseExdates(event: VEvent): List<Long> =
        event.properties.filterIsInstance<net.fortuna.ical4j.model.property.ExDate>()
            .flatMap { ex -> ex.dates.map { d -> d.toInstantMillis() } }

    private fun parseEachEvent(ics: String): List<Pair<VEvent, ParsedEvent>> {
        val calendar = CalendarBuilder().build(StringReader(ics))
        val events = calendar.getComponents<VEvent>(Component.VEVENT)
        return events.map { event ->
            val start = event.startDate
            val allDay = start != null && start.date !is DateTime
            var tzid: String? = null
            var floating = false
            if (start != null && !allDay) {
                val zone = start.timeZone
                when {
                    start.isUtc -> tzid = "UTC"
                    zone != null -> tzid = zone.id
                    else -> {
                        tzid = java.time.ZoneId.systemDefault().id
                        floating = true
                    }
                }
            }
            event to ParsedEvent(
                uid = event.uid?.value ?: UUID.randomUUID().toString(),
                summary = event.summary?.value.orEmpty().ifBlank { "(untitled)" },
                description = event.description?.value,
                location = event.location?.value
                    ?: (event.getProperty(Property.LOCATION) as? Location)?.value,
                dtStartMillis = start?.date?.toInstantMillis(),
                dtEndMillis = event.endDate?.date?.toInstantMillis(),
                allDay = allDay,
                rrule = withSkipFlag(
                    (event.getProperty(Property.RRULE) as? RRule)?.value
                        ?: event.properties
                            .filterIsInstance<Property>()
                            .firstOrNull { it.name.equals(Property.RRULE, ignoreCase = true) }
                            ?.value,
                    event.properties.filterIsInstance<Property>()
                        .any { it.name.equals(X_TASKDAV_SKIP_HOLIDAYS, ignoreCase = true) },
                ),
                lastModifiedMillis = readLastModifiedMillis(event.properties),
                reminderMinutes = parseAlarm(ics).first,
                reminderSound = parseAlarm(ics).second,
                attendees = parseAttendees(event),
                tzid = tzid,
                floating = floating,
                icsRaw = ics,
            )
        }
    }

    fun parseNotes(ics: String): List<ParsedNote> {
        val calendar = CalendarBuilder().build(StringReader(ics))
        val notes = calendar.getComponents<VJournal>(Component.VJOURNAL)
        return notes.map { note ->
            ParsedNote(
                uid = note.uid?.value ?: UUID.randomUUID().toString(),
                summary = note.summary?.value.orEmpty().ifBlank { "(untitled)" },
                description = note.description?.value,
                dtStartMillis = note.startDate?.date?.toInstantMillis(),
                categories = (note.getProperty(Property.CATEGORIES) as? Categories)?.value,
                lastModifiedMillis = readLastModifiedMillis(note.properties),
                icsRaw = ics,
            )
        }
    }

    fun buildNoteIcs(
        uid: String,
        summary: String,
        description: String?,
        dtStartMillis: Long?,
        categories: String?,
        preserveFromIcs: String? = null,
    ): String {
        val calendar = Calendar()
        calendar.properties.add(ProdId("-//TaskDav//EN"))
        calendar.properties.add(Version.VERSION_2_0)
        // false = do not auto-add DTSTAMP (we add exactly one below)
        val journal = VJournal(false)
        // Keep server-specific extension properties (e.g. X-NEXTCLOUD-FAVORITE) when rebuilding a note.
        preservedXProperties(preserveFromIcs).forEach { journal.properties.add(it) }
        journal.properties.add(Uid(uid))
        journal.properties.add(DtStamp(DateTime(System.currentTimeMillis()).also { it.isUtc = true }))
        journal.properties.add(Summary(summary))
        if (!description.isNullOrBlank()) {
            journal.properties.add(Description(description))
        }
        // Nextcloud Notes rejects VJOURNAL with DTSTART (HTTP 400), so it is intentionally omitted.
        addCategories(journal.properties, categories)
        calendar.components.add(journal)
        return outputCalendar(calendar)
    }

    fun buildTodoIcs(
        uid: String,
        summary: String,
        description: String?,
        status: String?,
        percentComplete: Int?,
        priority: Int?,
        dtStartMillis: Long?,
        dueMillis: Long?,
        completedMillis: Long?,
        categories: String?,
        parentUid: String?,
        linkedEventUid: String?,
        existingRaw: String?,
        isCategory: Boolean = false,
        sortOrder: Int = 0,
        reminderMinutes: Int? = null,
        reminderSound: Boolean = false,
        rrule: String? = null,
        dependsOnUid: String? = null,
    ): String {
        val calendar = Calendar()
        calendar.properties.add(ProdId("-//TaskDav//EN"))
        calendar.properties.add(Version.VERSION_2_0)

        // false = do not auto-add DTSTAMP; duplicate DTSTAMP → Radicale HTTP 400
        val todo = VToDo(false)
        val now = System.currentTimeMillis()
        todo.properties.add(Uid(uid))
        todo.properties.add(DtStamp(DateTime(now).also { it.isUtc = true }))
        todo.properties.add(Summary(summary))
        if (!description.isNullOrBlank()) {
            todo.properties.add(Description(description))
        }
        todoStatus(status)?.let { todo.properties.add(it) }
        if (percentComplete != null) todo.properties.add(PercentComplete(percentComplete))
        if (priority != null && priority > 0) {
            todo.properties.add(Priority(priority.coerceIn(1, 9)))
        }
        val taskRule = rrule?.trim()?.takeIf { it.isNotEmpty() }
        // A recurring VTODO needs a DTSTART (RFC 5545): fall back to the due date
        val startForTodo = dtStartMillis ?: if (taskRule != null) dueMillis else null
        if (startForTodo != null) {
            todo.properties.add(DtStart(DateTime(startForTodo).also { it.isUtc = true }))
        }
        if (dueMillis != null) {
            todo.properties.add(Due(DateTime(dueMillis).also { it.isUtc = true }))
        }
        if (taskRule != null) {
            val (plain, skip) = splitSkipFlag(taskRule)
            todo.properties.add(RRule(plain))
            if (skip) todo.properties.add(XProperty(X_TASKDAV_SKIP_HOLIDAYS, "1"))
        }
        if (completedMillis != null) {
            todo.properties.add(Completed(DateTime(completedMillis).also { it.isUtc = true }))
        }
        addCategories(todo.properties, categories)
        if (!parentUid.isNullOrBlank()) {
            val related = RelatedTo(parentUid)
            related.parameters.add(RelType.PARENT)
            todo.properties.add(related)
        }
        if (!dependsOnUid.isNullOrBlank()) {
            val related = RelatedTo(dependsOnUid)
            related.parameters.add(RelType("DEPENDS-ON"))
            todo.properties.add(related)
        }
        if (!linkedEventUid.isNullOrBlank()) {
            val related = RelatedTo(linkedEventUid)
            // SIBLING is a standard RELTYPE; servers keep it reliably next to PARENT
            related.parameters.add(RelType.SIBLING)
            todo.properties.add(related)
        }
        if (isCategory) {
            todo.properties.add(XProperty(X_TASKDAV_KIND, KIND_CATEGORY))
        }
        todo.properties.add(XProperty(X_TASKDAV_SORT, sortOrder.toString()))

        // Only preserve unknown X-properties / extras; never revive cleared DUE/DESCRIPTION/etc.
        if (!existingRaw.isNullOrBlank()) {
            try {
                val old = CalendarBuilder().build(StringReader(existingRaw))
                val oldTodo = old.getComponents<VToDo>(Component.VTODO).firstOrNull()
                if (oldTodo != null) {
                    @Suppress("UNCHECKED_CAST")
                    val props = ArrayList<Property>().apply {
                        addAll(oldTodo.properties as Collection<Property>)
                    }
                    for (prop in props) {
                        val name = prop.name
                        if (name in PRESERVE_SKIP) continue
                        if (name.equals(X_TASKDAV_KIND, ignoreCase = true)) continue
                        if (!name.startsWith("X-", ignoreCase = true)) continue
                        val exists = todo.properties.any { p ->
                            (p as Property).name.equals(name, ignoreCase = true)
                        }
                        if (!exists) todo.properties.add(prop)
                    }
                }
            } catch (_: Exception) {
                // ignore preserve failures
            }
        }

        calendar.components.add(todo)
        return injectAlarm(outputCalendar(calendar), "VTODO", summary, reminderMinutes, reminderSound)
    }

    fun buildEventIcs(
        uid: String,
        summary: String,
        description: String?,
        location: String?,
        dtStartMillis: Long,
        dtEndMillis: Long,
        allDay: Boolean,
        rrule: String? = null,
        reminderMinutes: Int? = null,
        reminderSound: Boolean = false,
        attendees: String? = null,
        tzid: String? = null,
        floating: Boolean = false,
        exdates: List<Long> = emptyList(),
        overrides: List<EventOverride> = emptyList(),
    ): String {
        val calendar = Calendar()
        calendar.properties.add(ProdId("-//TaskDav//EN"))
        calendar.properties.add(Version.VERSION_2_0)
        // How DTSTART is written decides how EXDATE / RECURRENCE-ID of the same series must be written
        var floatingZone: java.time.ZoneId? = null
        var tzZone: java.time.ZoneId? = null

        val event = VEvent(false)
        event.properties.add(Uid(uid))
        event.properties.add(DtStamp(DateTime(System.currentTimeMillis()).also { it.isUtc = true }))
        event.properties.add(Summary(summary))
        if (!description.isNullOrBlank()) event.properties.add(Description(description))
        if (!location.isNullOrBlank()) event.properties.add(Location(location.trim()))
        if (allDay) {
            val start = DtStart(Date(dtStartMillis))
            start.parameters.add(Value.DATE)
            event.properties.add(start)
            val end = DtEnd(Date(dtEndMillis))
            end.parameters.add(Value.DATE)
            event.properties.add(end)
        } else {
            val rule0 = rrule?.trim()?.takeIf { it.isNotEmpty() }
            val zoneId = tzid?.takeIf { it.isNotBlank() && !it.equals("UTC", true) }
                ?.let { runCatching { java.time.ZoneId.of(it) }.getOrNull() }
            when {
                // Recurring series keep their wall-clock time: write local time instead of a fixed UTC instant
                rule0 != null && floating && zoneId != null -> {
                    floatingZone = zoneId
                    event.properties.add(DtStart(floatingDateTime(dtStartMillis, zoneId)))
                    event.properties.add(DtEnd(floatingDateTime(dtEndMillis, zoneId)))
                }
                rule0 != null && zoneId != null -> {
                    val zone = try {
                        net.fortuna.ical4j.model.TimeZoneRegistryFactory.getInstance().createRegistry()
                            .getTimeZone(zoneId.id)
                    } catch (_: Exception) {
                        null
                    }
                    if (zone != null) {
                        tzZone = zoneId
                        calendar.components.add(zone.vTimeZone)
                        event.properties.add(DtStart(DateTime(dtStartMillis).also { it.timeZone = zone }))
                        event.properties.add(DtEnd(DateTime(dtEndMillis).also { it.timeZone = zone }))
                    } else {
                        event.properties.add(DtStart(DateTime(dtStartMillis).also { it.isUtc = true }))
                        event.properties.add(DtEnd(DateTime(dtEndMillis).also { it.isUtc = true }))
                    }
                }
                else -> {
                    event.properties.add(DtStart(DateTime(dtStartMillis).also { it.isUtc = true }))
                    event.properties.add(DtEnd(DateTime(dtEndMillis).also { it.isUtc = true }))
                }
            }
        }
        val rule = rrule?.trim()?.takeIf { it.isNotEmpty() }
        if (rule != null) {
            val (plain, skip) = splitSkipFlag(rule)
            event.properties.add(RRule(plain))
            if (skip) event.properties.add(XProperty(X_TASKDAV_SKIP_HOLIDAYS, "1"))
        }
        // No ORGANIZER on purpose: attendees are informational only, servers must not send invitations.
        for ((name, email) in attendeeList(attendees)) {
            // Persons without e-mail are written like Apple/Nextcloud do: ATTENDEE;CN=Name:invalid:nomail
            val uri = if (email.isBlank()) "invalid:nomail" else "mailto:$email"
            val attendee = net.fortuna.ical4j.model.property.Attendee(java.net.URI.create(uri))
            if (name.isNotBlank()) attendee.parameters.add(net.fortuna.ical4j.model.parameter.Cn(name))
            event.properties.add(attendee)
        }
        calendar.components.add(event)
        val base = injectAlarm(outputCalendar(calendar), "VEVENT", summary, reminderMinutes, reminderSound)
        if (rule == null || (exdates.isEmpty() && overrides.isEmpty())) return base
        return addExceptions(base, uid, allDay, floatingZone, tzZone, exdates, overrides)
    }

    /** "name;params" suffix and value text of a date-time in the same style as the series' DTSTART. */
    private fun icsDate(
        millis: Long,
        allDay: Boolean,
        floatingZone: java.time.ZoneId?,
        tzZone: java.time.ZoneId?,
    ): Pair<String, String> {
        val instant = java.time.Instant.ofEpochMilli(millis)
        return when {
            allDay -> ";VALUE=DATE" to java.time.format.DateTimeFormatter.ofPattern("yyyyMMdd")
                .withZone(java.time.ZoneOffset.UTC).format(instant)
            floatingZone != null -> "" to java.time.format.DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss")
                .withZone(floatingZone).format(instant)
            tzZone != null -> ";TZID=${tzZone.id}" to java.time.format.DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss")
                .withZone(tzZone).format(instant)
            else -> "" to java.time.format.DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss'Z'")
                .withZone(java.time.ZoneOffset.UTC).format(instant)
        }
    }

    private fun escapeText(text: String): String =
        text.replace("\\", "\\\\").replace(";", "\\;").replace(",", "\\,")
            .replace("\r\n", "\\n").replace("\n", "\\n").replace("\r", "")

    /** RFC 5545 line folding at 75 octets (counted in characters; continuation lines start with a space). */
    private fun foldLine(line: String): String {
        if (line.length <= 73) return line + "\r\n"
        val sb = StringBuilder()
        var i = 0
        var first = true
        while (i < line.length) {
            val size = if (first) 73 else 72
            val end = minOf(line.length, i + size)
            if (!first) sb.append(' ')
            sb.append(line, i, end).append("\r\n")
            i = end
            first = false
        }
        return sb.toString()
    }

    /**
     * Adds EXDATE lines to the series component and one VEVENT with RECURRENCE-ID per changed occurrence.
     * Done on the text so the date style (UTC / floating / TZID) stays identical to the series' DTSTART.
     */
    private fun addExceptions(
        ics: String,
        uid: String,
        allDay: Boolean,
        floatingZone: java.time.ZoneId?,
        tzZone: java.time.ZoneId?,
        exdates: List<Long>,
        overrides: List<EventOverride>,
    ): String {
        val endEvent = "END:VEVENT"
        val firstEnd = ics.indexOf(endEvent)
        val lastCal = ics.lastIndexOf("END:VCALENDAR")
        if (firstEnd < 0 || lastCal < 0) return ics
        val exLines = StringBuilder()
        for (ms in exdates.distinct().sorted()) {
            val (param, value) = icsDate(ms, allDay, floatingZone, tzZone)
            exLines.append(foldLine("EXDATE$param:$value"))
        }
        val stamp = java.time.format.DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss'Z'")
            .withZone(java.time.ZoneOffset.UTC).format(java.time.Instant.now())
        val overrideText = StringBuilder()
        for (ov in overrides.sortedBy { it.rid }) {
            overrideText.append("BEGIN:VEVENT\r\n")
            overrideText.append(foldLine("UID:$uid"))
            overrideText.append("DTSTAMP:$stamp\r\n")
            val (ridParam, ridValue) = icsDate(ov.rid, allDay, floatingZone, tzZone)
            overrideText.append(foldLine("RECURRENCE-ID$ridParam:$ridValue"))
            overrideText.append(foldLine("SUMMARY:${escapeText(ov.summary)}"))
            if (!ov.description.isNullOrBlank()) overrideText.append(foldLine("DESCRIPTION:${escapeText(ov.description)}"))
            if (!ov.location.isNullOrBlank()) overrideText.append(foldLine("LOCATION:${escapeText(ov.location)}"))
            val (sp, sv) = icsDate(ov.startMillis, allDay, floatingZone, tzZone)
            overrideText.append(foldLine("DTSTART$sp:$sv"))
            val (ep, evv) = icsDate(ov.endMillis, allDay, floatingZone, tzZone)
            overrideText.append(foldLine("DTEND$ep:$evv"))
            overrideText.append("END:VEVENT\r\n")
        }
        // exceptions go behind the series' END:VEVENT, the EXDATE lines in front of it
        val afterSeries = firstEnd + endEvent.length
        val lineEnd = ics.indexOf("\n", afterSeries).let { if (it < 0) afterSeries else it + 1 }
        return ics.substring(0, firstEnd) + exLines + ics.substring(firstEnd, lineEnd) +
            overrideText + ics.substring(lineEnd)
    }

    /** Splits the local "skip holidays" marker off a stored rule: (plain RRULE, skip flag). */
    private fun splitSkipFlag(rule: String): Pair<String, Boolean> {
        val parts = rule.split(';').filter { it.isNotBlank() }
        val skip = parts.any { it.startsWith(EventRecurrence.SKIP_HOLIDAYS_KEY + "=", ignoreCase = true) }
        return parts.filterNot { it.startsWith(EventRecurrence.SKIP_HOLIDAYS_KEY + "=", ignoreCase = true) }
            .joinToString(";") to skip
    }

    private fun withSkipFlag(rule: String?, skip: Boolean): String? =
        if (rule.isNullOrBlank() || !skip) rule else rule + ";" + EventRecurrence.SKIP_HOLIDAYS_KEY + "=1"

    /** Floating date-time (no zone, no Z) showing the wall-clock time of [millis] in [zone]. */
    private fun floatingDateTime(millis: Long, zone: java.time.ZoneId): DateTime {
        val text = java.time.LocalDateTime.ofInstant(java.time.Instant.ofEpochMilli(millis), zone)
            .format(java.time.format.DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss"))
        return DateTime(text)
    }

    fun newUid(): String = UUID.randomUUID().toString()

    /** "name<TAB>email" lines → list of (name, email). */
    fun attendeeList(raw: String?): List<Pair<String, String>> =
        raw.orEmpty().lines().mapNotNull { line ->
            val parts = line.split('\t')
            val name = parts[0].trim()
            val email = parts.getOrNull(1)?.trim().orEmpty()
            if (name.isBlank() && email.isBlank()) null else name to email
        }

    private fun parseAttendees(event: VEvent): String? {
        val lines = event.properties
            .filterIsInstance<Property>()
            .filter { it.name.equals("ATTENDEE", ignoreCase = true) }
            .mapNotNull { p ->
                val raw = p.value.orEmpty().trim().removePrefix("mailto:").removePrefix("MAILTO:").trim()
                // "invalid:nomail" (and other non-mail URIs) mean: a person known by name only
                val email = if (raw.contains('@')) raw else ""
                val cn = (p.getParameter(Parameter.CN) as? Parameter)?.value.orEmpty()
                    .replace('\t', ' ').replace('\n', ' ').trim()
                if (email.isBlank() && cn.isBlank()) return@mapNotNull null
                "$cn\t$email"
            }
        return lines.takeIf { it.isNotEmpty() }?.joinToString("\n")
    }

    /**
     * Inserts a VALARM before END:VEVENT / END:VTODO. TRIGGER is relative to the start/due time.
     * ACTION:AUDIO = notification with sound, ACTION:DISPLAY = silent notification.
     */
    private fun injectAlarm(ics: String, component: String, summary: String, minutes: Int?, sound: Boolean): String {
        if (minutes == null || minutes < 0) return ics
        val trigger = if (minutes == 0) "PT0S" else "-PT${minutes}M"
        val alarm = buildString {
            append("BEGIN:VALARM\r\n")
            append("ACTION:").append(if (sound) "AUDIO" else "DISPLAY").append("\r\n")
            if (!sound) append("DESCRIPTION:Reminder\r\n")
            append("TRIGGER:").append(trigger).append("\r\n")
            append("END:VALARM\r\n")
        }
        val marker = "END:$component"
        val idx = ics.lastIndexOf(marker)
        if (idx < 0) return ics
        return ics.substring(0, idx) + alarm + ics.substring(idx)
    }

    /** First VALARM: (minutes before start/due, sound). Only relative negative/zero triggers are supported. */
    fun parseAlarm(ics: String): Pair<Int?, Boolean> {
        val unfolded = ics.replace("\r\n ", "").replace("\n ", "")
        val start = unfolded.indexOf("BEGIN:VALARM")
        if (start < 0) return null to false
        val end = unfolded.indexOf("END:VALARM", start).takeIf { it > 0 } ?: unfolded.length
        val block = unfolded.substring(start, end)
        val sound = Regex("(?m)^ACTION:\\s*AUDIO", RegexOption.IGNORE_CASE).containsMatchIn(block)
        val line = Regex("(?m)^TRIGGER([^:\\r\\n]*):\\s*(\\S+)", RegexOption.IGNORE_CASE).find(block)
            ?: return null to sound
        val params = line.groupValues[1]
        if (params.contains("DATE-TIME", ignoreCase = true) || params.contains("RELATED=END", ignoreCase = true)) {
            return null to sound
        }
        val m = Regex("^([+-]?)P(?:(\\d+)W)?(?:(\\d+)D)?(?:T(?:(\\d+)H)?(?:(\\d+)M)?(?:(\\d+)S)?)?$", RegexOption.IGNORE_CASE)
            .find(line.groupValues[2]) ?: return null to sound
        val g = m.groupValues
        val total = (g[2].toLongOrNull() ?: 0) * 10080 + (g[3].toLongOrNull() ?: 0) * 1440 +
            (g[4].toLongOrNull() ?: 0) * 60 + (g[5].toLongOrNull() ?: 0)
        val negative = g[1] == "-"
        // Positive offsets (after the start) are not supported; zero means "at the time".
        if (!negative && total != 0L) return null to sound
        return total.coerceAtMost(Int.MAX_VALUE.toLong()).toInt() to sound
    }

    fun normalizeUid(raw: String?): String? {
        if (raw.isNullOrBlank()) return null
        return raw.trim()
            .removePrefix("<")
            .removeSuffix(">")
            .trim()
            .takeIf { it.isNotEmpty() }
    }

    fun extractUid(ics: String): String? =
        normalizeUid(
            Regex("""(?im)^UID:([^\r\n]+)""")
                .find(ics)
                ?.groupValues
                ?.getOrNull(1),
        )

    private fun todoStatus(status: String?): Status? {
        if (status.isNullOrBlank()) return Status.VTODO_NEEDS_ACTION
        return when (status.trim().uppercase()) {
            "NEEDS-ACTION", "NEEDS_ACTION" -> Status.VTODO_NEEDS_ACTION
            "COMPLETED" -> Status.VTODO_COMPLETED
            "IN-PROCESS", "IN_PROCESS" -> Status.VTODO_IN_PROCESS
            "CANCELLED", "CANCELED" -> Status.VTODO_CANCELLED
            else -> Status.VTODO_NEEDS_ACTION
        }
    }

    private fun preservedXProperties(ics: String?): List<Property> {
        if (ics.isNullOrBlank()) return emptyList()
        return runCatching {
            val old = CalendarBuilder().build(StringReader(ics))
                .getComponents<VJournal>(Component.VJOURNAL)
                .firstOrNull() ?: return emptyList()
            old.properties.filter { it.name.startsWith("X-", ignoreCase = true) }
        }.getOrDefault(emptyList())
    }

    private fun addCategories(properties: MutableList<Property>, categories: String?) {
        val categoryList = categories.orEmpty()
            .split(',', ';')
            .map { it.trim() }
            .filter { it.isNotEmpty() }
        if (categoryList.isEmpty()) return
        properties.add(Categories(net.fortuna.ical4j.model.TextList(categoryList.toTypedArray())))
    }

    /** LAST-MODIFIED, else DTSTAMP — used for offline last-write-wins. */
    fun readLastModifiedMillis(properties: Iterable<*>): Long? {
        var lastMod: Long? = null
        var dtStamp: Long? = null
        for (prop in properties) {
            val p = prop as? Property ?: continue
            when {
                p.name.equals(Property.LAST_MODIFIED, ignoreCase = true) -> {
                    lastMod = (p as? LastModified)?.date?.toInstantMillis()
                        ?: p.value?.let { parseIcalDateMillis(it) }
                }
                p.name.equals(Property.DTSTAMP, ignoreCase = true) -> {
                    dtStamp = (p as? DtStamp)?.date?.toInstantMillis()
                        ?: p.value?.let { parseIcalDateMillis(it) }
                }
            }
        }
        return lastMod ?: dtStamp
    }

    private fun parseIcalDateMillis(raw: String): Long? {
        return try {
            val trimmed = raw.trim()
            if (trimmed.length == 8 && trimmed.all { it.isDigit() }) {
                Date(trimmed).toInstantMillis()
            } else {
                DateTime(trimmed).toInstantMillis()
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun outputCalendar(calendar: Calendar): String {
        val writer = StringWriter()
        CalendarOutputter(false).output(calendar, writer)
        return writer.toString()
    }

    private val PRESERVE_SKIP = setOf(
        Property.UID, Property.SUMMARY, Property.DESCRIPTION, Property.STATUS,
        Property.PERCENT_COMPLETE, Property.PRIORITY, Property.DTSTART, Property.DUE,
        Property.COMPLETED, Property.CATEGORIES, Property.RELATED_TO, Property.CREATED,
        Property.LAST_MODIFIED, Property.DTSTAMP, Property.SEQUENCE,
        X_TASKDAV_KIND, X_TASKDAV_SORT, X_TASKDAV_SKIP_HOLIDAYS, Property.RRULE,
    )
}

private fun java.util.Date.toInstantMillis(): Long {
    return if (this is DateTime) {
        time
    } else {
        val cal = java.util.Calendar.getInstance(TimeZone.getTimeZone("UTC"))
        cal.time = this
        cal.timeInMillis
    }
}
