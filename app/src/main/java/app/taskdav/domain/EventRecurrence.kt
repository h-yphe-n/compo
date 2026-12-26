package app.taskdav.domain

import app.taskdav.data.EventEntity
import net.fortuna.ical4j.model.Date
import net.fortuna.ical4j.model.DateTime
import net.fortuna.ical4j.model.Recur
import net.fortuna.ical4j.model.parameter.Value
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.concurrent.TimeUnit

/**
 * Build / parse RRULEs for the editors and expand occurrences.
 *
 * Wall-clock rule: timed occurrences keep their local clock time (7:00 stays 7:00 in summer and winter).
 * To get that, the rule is evaluated on the local wall-clock time stored as "fake UTC" (UTC has no DST),
 * and every result is converted back to a real instant in the target time zone.
 */
object EventRecurrence {
    /** Local marker part inside a stored rule: skip dates that are public holidays. Never sent as RRULE. */
    const val SKIP_HOLIDAYS_KEY = "X-SKIPHOLIDAYS"

    enum class Freq { NONE, DAILY, WEEKLY, MONTHLY, YEARLY, OTHER }
    enum class MonthMode { DAY_OF_MONTH, NTH_WEEKDAY, LAST_DAY, NTH_WORKDAY }
    enum class End { NEVER, COUNT, UNTIL }

    /** Entries of the repeat drop-down. */
    enum class Preset {
        NONE, DAILY, WEEKDAYS, WEEKEND, WEEKLY, MONTHLY_DAY, YEARLY, CUSTOM
    }

    data class EditState(
        val freq: Freq = Freq.NONE,
        val interval: Int = 1,
        val weekdays: Set<DayOfWeek> = emptySet(),
        val monthMode: MonthMode = MonthMode.DAY_OF_MONTH,
        val monthDay: Int = 1,
        /** 1..5, or -1 for "last" */
        val nth: Int = 1,
        val nthWeekday: DayOfWeek = DayOfWeek.MONDAY,
        /** For [MonthMode.NTH_WORKDAY]: the n-th workday (Mon–Fri) of the month, 1..23, or -1 for the last one. */
        val nthWorkday: Int = 1,
        val end: End = End.NEVER,
        val count: Int = 10,
        /** Local midnight of the last day (inclusive) when [end] == UNTIL. */
        val untilMillis: Long? = null,
        val otherRrule: String? = null,
        /** Skip public holidays from the downloaded holiday calendars (weekday rules only). */
        val skipHolidays: Boolean = false,
    ) {
        /** True for rules the "skip holidays" option makes sense for: Mon–Fri weekly rules and "n-th workday". */
        val supportsSkipHolidays: Boolean
            get() = (freq == Freq.WEEKLY && weekdays.isNotEmpty() && weekdays.all { it.value in 1..5 }) ||
                (freq == Freq.MONTHLY && monthMode == MonthMode.NTH_WORKDAY)

        val repeats: Boolean get() = freq != Freq.NONE

        fun toRrule(allDay: Boolean = false): String? {
            val body = when (freq) {
                Freq.NONE -> return null
                Freq.OTHER -> return otherRrule?.takeIf { it.isNotBlank() }
                Freq.DAILY -> "FREQ=DAILY" + intervalPart()
                Freq.WEEKLY -> "FREQ=WEEKLY" + intervalPart() +
                    if (weekdays.isEmpty()) "" else ";BYDAY=" + weekdays.sortedBy { it.value }.joinToString(",") { dayCode(it) }
                Freq.MONTHLY -> "FREQ=MONTHLY" + intervalPart() + when (monthMode) {
                    MonthMode.DAY_OF_MONTH -> ";BYMONTHDAY=${monthDay.coerceIn(1, 31)}"
                    MonthMode.NTH_WEEKDAY -> ";BYDAY=${if (nth < 0) "-1" else nth.coerceIn(1, 5).toString()}${dayCode(nthWeekday)}"
                    MonthMode.LAST_DAY -> ";BYMONTHDAY=-1"
                    MonthMode.NTH_WORKDAY ->
                        ";BYDAY=MO,TU,WE,TH,FR;BYSETPOS=${if (nthWorkday < 0) -1 else nthWorkday.coerceIn(1, 23)}"
                }
                Freq.YEARLY -> "FREQ=YEARLY" + intervalPart()
            }
            val tail = when (end) {
                End.NEVER -> ""
                End.COUNT -> ";COUNT=${count.coerceAtLeast(1)}"
                End.UNTIL -> untilMillis?.let { ";UNTIL=" + untilString(it, allDay) }.orEmpty()
            }
            return body + tail + if (skipHolidays && supportsSkipHolidays) ";$SKIP_HOLIDAYS_KEY=1" else ""
        }

        private fun intervalPart(): String = if (interval > 1) ";INTERVAL=$interval" else ""
    }

    // ---------------------------------------------------------------- presets

    fun stateFor(preset: Preset, start: LocalDate): EditState {
        val weekday = start.dayOfWeek
        return when (preset) {
            Preset.NONE -> EditState()
            Preset.DAILY -> EditState(Freq.DAILY)
            Preset.WEEKDAYS -> EditState(
                Freq.WEEKLY,
                weekdays = setOf(
                    DayOfWeek.MONDAY, DayOfWeek.TUESDAY, DayOfWeek.WEDNESDAY, DayOfWeek.THURSDAY, DayOfWeek.FRIDAY,
                ),
            )
            Preset.WEEKEND -> EditState(Freq.WEEKLY, weekdays = setOf(DayOfWeek.SATURDAY, DayOfWeek.SUNDAY))
            Preset.WEEKLY -> EditState(Freq.WEEKLY, weekdays = setOf(weekday))
            Preset.MONTHLY_DAY -> EditState(Freq.MONTHLY, monthMode = MonthMode.DAY_OF_MONTH, monthDay = start.dayOfMonth)
            Preset.YEARLY -> EditState(Freq.YEARLY)
            Preset.CUSTOM -> EditState(Freq.WEEKLY, weekdays = setOf(weekday))
        }
    }

    /** Which drop-down entry matches [state] (ignoring how it ends). */
    fun presetOf(state: EditState, start: LocalDate): Preset {
        if (state.freq == Freq.NONE) return Preset.NONE
        if (state.freq == Freq.OTHER) return Preset.CUSTOM
        val mine = state.copy(end = End.NEVER, untilMillis = null, skipHolidays = false).toRrule()
        return Preset.values().firstOrNull { p ->
            p != Preset.CUSTOM && p != Preset.NONE && stateFor(p, start).toRrule() == mine
        } ?: Preset.CUSTOM
    }

    // ---------------------------------------------------------------- parsing

    fun fromRrule(rrule: String?): EditState {
        if (rrule.isNullOrBlank()) return EditState()
        val parts = parseParts(rrule)
        val freq = parts["FREQ"]?.uppercase()
        val interval = parts["INTERVAL"]?.toIntOrNull()?.coerceAtLeast(1) ?: 1
        val count = parts["COUNT"]?.toIntOrNull()
        val until = parts["UNTIL"]?.let { parseUntilDay(it) }
        val end = when {
            count != null && count > 0 -> End.COUNT
            until != null -> End.UNTIL
            else -> End.NEVER
        }
        val byDay = parts["BYDAY"]?.split(',')?.map { it.trim().uppercase() }?.filter { it.isNotEmpty() }.orEmpty()
        val byMonthDay = parts["BYMONTHDAY"]?.split(',')?.mapNotNull { it.trim().toIntOrNull() }.orEmpty()
        val bySetPos = parts["BYSETPOS"]?.toIntOrNull()
        val allowed = setOf("FREQ", "INTERVAL", "COUNT", "UNTIL", "BYDAY", "BYMONTHDAY", "BYSETPOS", "WKST", SKIP_HOLIDAYS_KEY)
        val unsupportedKeys = parts.keys.any { it !in allowed }
        val other = EditState(Freq.OTHER, otherRrule = rrule)
        if (unsupportedKeys) return other

        fun base(freqValue: Freq, extra: EditState.() -> EditState = { this }) =
            EditState(
                freq = freqValue, interval = interval,
                end = end, count = count ?: 10, untilMillis = until,
                skipHolidays = parts.containsKey(SKIP_HOLIDAYS_KEY),
            ).extra()

        return when (freq) {
            "DAILY" -> if (byDay.isEmpty() && byMonthDay.isEmpty() && bySetPos == null) base(Freq.DAILY) else other
            "WEEKLY" -> {
                if (byMonthDay.isNotEmpty() || bySetPos != null) return other
                val days = byDay.map { codeToDay(it) ?: return other }.toSet()
                base(Freq.WEEKLY) { copy(weekdays = days) }
            }
            "MONTHLY" -> when {
                byMonthDay.isEmpty() && bySetPos != null && bySetPos != 0 &&
                    byDay.toSet() == setOf("MO", "TU", "WE", "TH", "FR") ->
                    base(Freq.MONTHLY) { copy(monthMode = MonthMode.NTH_WORKDAY, nthWorkday = bySetPos) }
                byDay.isEmpty() && byMonthDay.size == 1 && bySetPos == null -> {
                    val d = byMonthDay[0]
                    when {
                        d == -1 -> base(Freq.MONTHLY) { copy(monthMode = MonthMode.LAST_DAY) }
                        d in 1..31 -> base(Freq.MONTHLY) { copy(monthMode = MonthMode.DAY_OF_MONTH, monthDay = d) }
                        else -> other
                    }
                }
                byDay.size == 1 && byMonthDay.isEmpty() -> {
                    val m = Regex("^([+-]?\\d)?([A-Z]{2})$").matchEntire(byDay[0]) ?: return other
                    val day = codeToDay(m.groupValues[2]) ?: return other
                    val ordinal = m.groupValues[1].takeIf { it.isNotEmpty() }?.toIntOrNull() ?: bySetPos
                    if (ordinal == null || ordinal == 0 || ordinal !in -1..5) return other
                    base(Freq.MONTHLY) { copy(monthMode = MonthMode.NTH_WEEKDAY, nth = ordinal, nthWeekday = day) }
                }
                byDay.isEmpty() && byMonthDay.isEmpty() && bySetPos == null -> base(Freq.MONTHLY)
                else -> other
            }
            "YEARLY" -> if (byDay.isEmpty() && byMonthDay.isEmpty() && bySetPos == null) base(Freq.YEARLY) else other
            else -> other
        }
    }

    private fun parseParts(rrule: String): Map<String, String> =
        rrule.split(';')
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .associate { part ->
                val idx = part.indexOf('=')
                if (idx <= 0) part.uppercase() to "" else part.substring(0, idx).uppercase() to part.substring(idx + 1)
            }

    private fun dayCode(day: DayOfWeek): String = when (day) {
        DayOfWeek.MONDAY -> "MO"
        DayOfWeek.TUESDAY -> "TU"
        DayOfWeek.WEDNESDAY -> "WE"
        DayOfWeek.THURSDAY -> "TH"
        DayOfWeek.FRIDAY -> "FR"
        DayOfWeek.SATURDAY -> "SA"
        DayOfWeek.SUNDAY -> "SU"
    }

    private fun codeToDay(code: String): DayOfWeek? = DayOfWeek.values().firstOrNull { dayCode(it) == code }

    private val UNTIL_FMT = DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss")
    private val DAY_FMT = DateTimeFormatter.ofPattern("yyyyMMdd")

    private fun untilString(localMidnight: Long, allDay: Boolean): String {
        val date = Instant.ofEpochMilli(localMidnight).atZone(ZoneId.systemDefault()).toLocalDate()
        return if (allDay) date.format(DAY_FMT) else date.atTime(23, 59, 59).format(UNTIL_FMT)
    }

    /** Local midnight of the UNTIL day (calendar day in the zone the value was written in). */
    private fun parseUntilDay(value: String): Long? = try {
        val v = value.trim()
        val date = LocalDate.parse(v.take(8), DAY_FMT)
        val day = if (v.length > 8 && v.endsWith("Z")) {
            LocalDateTime.parse(v.dropLast(1), UNTIL_FMT).atOffset(ZoneOffset.UTC)
                .atZoneSameInstant(ZoneId.systemDefault()).toLocalDate()
        } else date
        day.atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
    } catch (_: Exception) {
        null
    }

    // ---------------------------------------------------------------- expansion

    fun zoneFor(tzid: String?): ZoneId =
        tzid?.takeIf { it.isNotBlank() }?.let { runCatching { ZoneId.of(it) }.getOrNull() } ?: ZoneId.systemDefault()

    /**
     * Returns event copies with occurrence start/end in [rangeStart, rangeEnd).
     * Non-recurring events are returned as-is when they overlap the range.
     */
    fun expandInRange(
        event: EventEntity,
        rangeStart: Long,
        rangeEnd: Long,
        defaultDurationMs: Long = TimeUnit.HOURS.toMillis(1),
    ): List<EventEntity> {
        val start = event.dtStartMillis ?: return emptyList()
        val end = event.dtEndMillis?.takeIf { it > start }
            ?: if (event.allDay) start + TimeUnit.DAYS.toMillis(1) else start + defaultDurationMs
        val duration = end - start
        val rrule = event.rrule?.takeIf { it.isNotBlank() }
        if (rrule == null) {
            return if (start < rangeEnd && end > rangeStart) listOf(event) else emptyList()
        }
        return try {
            val seedZone = zoneFor(event.tzid)
            val targetZone = if (event.floating) ZoneId.systemDefault() else seedZone
            val cancelled = EventExceptions.parseExdates(event.exdates)
            val overrides = EventExceptions.parseOverrides(event.overrides)
            val changed = overrides.associateBy { it.rid }
            val regular = occurrences(rrule, start, event.allDay, seedZone, targetZone, rangeStart, rangeEnd)
                .mapNotNull { occStart ->
                    // Cancelled or individually changed occurrences are not shown at their regular time
                    if (occStart in cancelled || occStart in changed) return@mapNotNull null
                    val occEnd = occStart + duration
                    if (occStart < rangeEnd && occEnd > rangeStart) {
                        event.copy(dtStartMillis = occStart, dtEndMillis = occEnd)
                    } else {
                        null
                    }
                }
            // Changed occurrences appear where they were moved to (also when that is another day or month)
            val moved = overrides.mapNotNull { ov ->
                if (ov.startMillis < rangeEnd && ov.endMillis > rangeStart) {
                    event.copy(
                        summary = ov.summary,
                        description = ov.description,
                        location = ov.location,
                        dtStartMillis = ov.startMillis,
                        dtEndMillis = ov.endMillis,
                    ).also { it.occurrenceRid = ov.rid }
                } else {
                    null
                }
            }
            regular + moved
        } catch (_: Exception) {
            if (start < rangeEnd && end > rangeStart) listOf(event) else emptyList()
        }
    }

    fun expandAll(
        events: List<EventEntity>,
        rangeStart: Long,
        rangeEnd: Long,
        defaultDurationMs: Long = TimeUnit.HOURS.toMillis(1),
    ): List<EventEntity> =
        events.flatMap { expandInRange(it, rangeStart, rangeEnd, defaultDurationMs) }
            .sortedBy { it.dtStartMillis ?: Long.MAX_VALUE }

    /**
     * Start instants of all occurrences that may fall into [from, to] (callers filter exactly).
     * Timed seeds are evaluated on the wall clock of [seedZone] and mapped back through [targetZone].
     */
    fun occurrences(
        rrule: String,
        seedMillis: Long,
        allDay: Boolean,
        seedZone: ZoneId,
        targetZone: ZoneId,
        from: Long,
        to: Long,
    ): List<Long> {
        val parts = rrule.split(';').filter { it.isNotBlank() }
        val skip = parts.any { it.startsWith("$SKIP_HOLIDAYS_KEY=", ignoreCase = true) }
        if (!skip) return plainOccurrences(rrule, seedMillis, allDay, seedZone, targetZone, from, to)
        val plain = parts.filterNot { it.startsWith("$SKIP_HOLIDAYS_KEY=", ignoreCase = true) }.joinToString(";")
        val holidays = HolidayDates.dates
        if (isNthWorkdayRule(plain)) {
            return nthWorkdayOccurrences(plain, seedMillis, allDay, seedZone, targetZone, from, to, holidays)
        }
        val base = plainOccurrences(plain, seedMillis, allDay, seedZone, targetZone, from, to)
        if (holidays.isEmpty()) return base
        return base.filter { millis ->
            val zone = if (allDay) ZoneOffset.UTC else targetZone
            Instant.ofEpochMilli(millis).atZone(zone).toLocalDate() !in holidays
        }
    }

    private fun isNthWorkdayRule(rule: String): Boolean {
        val p = parseParts(rule)
        return p["FREQ"].equals("MONTHLY", ignoreCase = true) && p.containsKey("BYSETPOS") &&
            p["BYDAY"]?.split(',')?.map { it.trim().uppercase() }?.toSet() == setOf("MO", "TU", "WE", "TH", "FR")
    }

    /** n-th workday (Mon–Fri, public holidays excluded) of every [INTERVAL]-th month. */
    private fun nthWorkdayOccurrences(
        rule: String,
        seedMillis: Long,
        allDay: Boolean,
        seedZone: ZoneId,
        targetZone: ZoneId,
        from: Long,
        to: Long,
        holidays: Set<LocalDate>,
    ): List<Long> {
        val p = parseParts(rule)
        val interval = p["INTERVAL"]?.toIntOrNull()?.coerceAtLeast(1) ?: 1
        val count = p["COUNT"]?.toIntOrNull()
        val until = p["UNTIL"]?.takeIf { it.length >= 8 }?.let { runCatching { LocalDate.parse(it.take(8), DAY_FMT) }.getOrNull() }
        val nth = p["BYSETPOS"]?.toIntOrNull() ?: 1
        val seedLocal = if (allDay) {
            LocalDateTime.ofInstant(Instant.ofEpochMilli(seedMillis), ZoneOffset.UTC)
        } else {
            LocalDateTime.ofInstant(Instant.ofEpochMilli(seedMillis), seedZone)
        }
        val seedDate = seedLocal.toLocalDate()
        val zone = if (allDay) ZoneOffset.UTC else targetZone
        val limit = Instant.ofEpochMilli(to).atZone(zone).toLocalDate().plusDays(2)
        val pad = TimeUnit.DAYS.toMillis(2)
        val result = ArrayList<Long>()
        var month = java.time.YearMonth.from(seedDate)
        var produced = 0
        var guard = 0
        while (!month.atDay(1).isAfter(limit) && guard++ < 12 * 300) {
            val days = (1..month.lengthOfMonth()).map { month.atDay(it) }
                .filter { it.dayOfWeek.value in 1..5 && it !in holidays }
            val pick = if (nth > 0) days.getOrNull(nth - 1) else days.getOrNull(days.size + nth)
            if (pick != null && !pick.isBefore(seedDate)) {
                if (until != null && pick.isAfter(until)) break
                produced++
                if (count != null && produced > count) break
                val millis = if (allDay) {
                    pick.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
                } else {
                    pick.atTime(seedLocal.toLocalTime()).atZone(targetZone).toInstant().toEpochMilli()
                }
                if (millis in (from - pad)..(to + pad)) result += millis
            }
            month = month.plusMonths(interval.toLong())
        }
        return result
    }

    private fun plainOccurrences(
        rrule: String,
        seedMillis: Long,
        allDay: Boolean,
        seedZone: ZoneId,
        targetZone: ZoneId,
        from: Long,
        to: Long,
    ): List<Long> {
        val recur = Recur(rrule)
        if (allDay) {
            @Suppress("DEPRECATION")
            val dates = recur.getDates(Date(seedMillis), Date(from), Date(to), Value.DATE)
            return dates.map { (it as java.util.Date).time }
        }
        val pad = TimeUnit.DAYS.toMillis(2)
        val seedLocal = LocalDateTime.ofInstant(Instant.ofEpochMilli(seedMillis), seedZone)
        val fromFake = fake(LocalDateTime.ofInstant(Instant.ofEpochMilli(from), targetZone)) - pad
        val toFake = fake(LocalDateTime.ofInstant(Instant.ofEpochMilli(to), targetZone)) + pad
        val fakeRule = Recur(untilToFake(rrule, seedZone))
        @Suppress("DEPRECATION")
        val dates = fakeRule.getDates(utcDateTime(fake(seedLocal)), utcDateTime(fromFake), utcDateTime(toFake), Value.DATE_TIME)
        return dates.map { d ->
            LocalDateTime.ofInstant(Instant.ofEpochMilli((d as java.util.Date).time), ZoneOffset.UTC)
                .atZone(targetZone).toInstant().toEpochMilli()
        }
    }

    /**
     * First occurrence strictly after [afterMillis] for a seed on the device's wall clock
     * (used to advance recurring tasks). Returns null when the series is over.
     */
    fun nextOccurrence(
        rrule: String,
        seedMillis: Long,
        afterMillis: Long,
        zone: ZoneId = ZoneId.systemDefault(),
    ): Long? {
        val window = TimeUnit.DAYS.toMillis(400)
        var from = afterMillis + 1
        repeat(6) {
            val found = try {
                occurrences(rrule, seedMillis, false, zone, zone, from, from + window)
            } catch (_: Exception) {
                return null
            }
            found.filter { it > afterMillis }.minOrNull()?.let { return it }
            from += window
        }
        return null
    }

    /** The rule after one occurrence was consumed (COUNT-1); null when nothing is left. */
    fun afterConsumed(rrule: String): String? {
        val parts = rrule.split(';').map { it.trim() }.filter { it.isNotEmpty() }
        val countIdx = parts.indexOfFirst { it.startsWith("COUNT=", true) }
        if (countIdx < 0) return rrule
        val left = parts[countIdx].substringAfter('=').toIntOrNull() ?: return rrule
        if (left <= 1) return null
        return parts.toMutableList().also { it[countIdx] = "COUNT=${left - 1}" }.joinToString(";")
    }

    private fun fake(local: LocalDateTime): Long = local.toInstant(ZoneOffset.UTC).toEpochMilli()

    private fun utcDateTime(millis: Long): DateTime = DateTime(millis).also { it.isUtc = true }

    /** Rewrites UNTIL into the same "fake UTC" wall-clock domain the occurrences are computed in. */
    private fun untilToFake(rrule: String, seedZone: ZoneId): String =
        rrule.split(';').joinToString(";") { part ->
            if (!part.trim().startsWith("UNTIL=", ignoreCase = true)) return@joinToString part
            val v = part.substringAfter('=').trim()
            val local: LocalDateTime = try {
                when {
                    v.length <= 8 -> LocalDate.parse(v, DAY_FMT).atTime(23, 59, 59)
                    v.endsWith("Z") -> LocalDateTime.parse(v.dropLast(1), UNTIL_FMT).atOffset(ZoneOffset.UTC)
                        .atZoneSameInstant(seedZone).toLocalDateTime()
                    else -> LocalDateTime.parse(v, UNTIL_FMT)
                }
            } catch (_: Exception) {
                return@joinToString part
            }
            "UNTIL=" + local.format(UNTIL_FMT) + "Z"
        }
}
