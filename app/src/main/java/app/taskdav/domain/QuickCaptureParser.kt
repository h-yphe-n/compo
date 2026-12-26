package app.taskdav.domain

import java.util.Calendar

/**
 * Understands short free-text input such as "Zahnarzt morgen um 15 Uhr" or "call mom next monday 3pm".
 * Runs fully on the device (no network, no external service). Recognises German, English, Spanish,
 * Italian and French keywords at the same time, so it also works when the language is mixed.
 */
object QuickCaptureParser {
    data class Result(
        /** What remains of the text after the date and time words were taken out. */
        val title: String,
        /** Start/due moment, or null when no date or time was found. */
        val millis: Long?,
        /** True if a clock time was found (otherwise [millis] is the start of the day). */
        val hasTime: Boolean,
    )

    private const val L = "(?<![\\p{L}\\p{N}])"
    private const val R = "(?![\\p{L}\\p{N}])"
    private val OPT = setOf(RegexOption.IGNORE_CASE)

    private fun rx(p: String) = Regex(p, OPT)
    private fun word(p: String) = rx("$L(?:$p)$R")

    private val dayAfterTomorrow = word("übermorgen|uebermorgen|day after tomorrow|pasado mañana|pasado manana|dopodomani|après-demain|apres-demain|après demain|apres demain")
    private val tomorrow = word("morgen|tomorrow|mañana|manana|domani|demain")
    private val today = word("heute|today|hoy|oggi|aujourd'hui|aujourd’hui")
    private val noon = word("mittags?|noon|mediodía|mediodia|mezzogiorno|midi")

    private val weekdays: List<Pair<Int, String>> = listOf(
        Calendar.MONDAY to "montag|monday|lunes|lunedì|lunedi|lundi",
        Calendar.TUESDAY to "dienstag|tuesday|martes|martedì|martedi|mardi",
        Calendar.WEDNESDAY to "mittwoch|wednesday|miércoles|miercoles|mercoledì|mercoledi|mercredi",
        Calendar.THURSDAY to "donnerstag|thursday|jueves|giovedì|giovedi|jeudi",
        Calendar.FRIDAY to "freitag|friday|viernes|venerdì|venerdi|vendredi",
        Calendar.SATURDAY to "samstag|sonnabend|saturday|sábado|sabado|sabato|samedi",
        Calendar.SUNDAY to "sonntag|sunday|domingo|domenica|dimanche",
    )
    private val nextWord = "nächsten|nächste|naechsten|naechste|kommenden|kommende|next|próximo|proximo|próxima|proxima|prossimo|prossima|prochain|prochaine"
    private val onWord = "am|on|el|il|le|nächsten|nächste|naechsten|naechste|kommenden|kommende|next|próximo|proximo|próxima|proxima|prossimo|prossima|prochain|prochaine"

    private val months: List<Pair<Int, String>> = listOf(
        0 to "januar|january|enero|gennaio|janvier|jan|ene|gen|janv",
        1 to "februar|february|febrero|febbraio|février|fevrier|feb|févr|fevr",
        2 to "märz|maerz|march|marzo|mars",
        3 to "april|abril|aprile|avril|apr|avr",
        4 to "mai|may|mayo|maggio",
        5 to "juni|june|junio|giugno|juin|jun",
        6 to "juli|july|julio|luglio|juillet|jul",
        7 to "august|agosto|août|aout|aug",
        8 to "september|septiembre|settembre|septembre|sept|sep|set",
        9 to "oktober|october|octubre|ottobre|octobre|okt|oct|ott",
        10 to "november|noviembre|novembre|nov",
        11 to "dezember|december|diciembre|dicembre|décembre|decembre|dez|dec|dic|déc",
    )
    private val monthAlt = months.joinToString("|") { it.second }
        .split("|").sortedByDescending { it.length }.joinToString("|")

    private fun monthOf(token: String): Int? {
        val t = token.lowercase()
        return months.firstOrNull { (_, names) -> names.split("|").contains(t) }?.first
    }

    private val relative = rx(
        "$L(?:in|en|tra|fra|dans)\\s+(\\d{1,3})\\s*" +
            "(minuten|minute|minutes|min|minutos|minuto|minuti|" +
            "stunden|stunde|std|hours|hour|hrs|hr|h|horas|hora|ore|ora|heures|heure|" +
            "tagen|tage|tag|days|day|días|dias|día|dia|giorni|giorno|jours|jour|" +
            "wochen|woche|weeks|week|semanas|semana|settimane|settimana|semaines|semaine)$R",
    )
    private val isoDate = rx("$L(\\d{4})-(\\d{1,2})-(\\d{1,2})$R")
    private val dotDate = rx("$L(\\d{1,2})\\.(\\d{1,2})\\.(\\d{2,4})?(?![\\p{L}\\p{N}:])")
    private val slashDate = rx("$L(\\d{1,2})/(\\d{1,2})(?:/(\\d{2,4}))?$R")
    private val dayMonthName = rx(
        "$L(\\d{1,2})(?:st|nd|rd|th|º|°)?\\.?\\s*(?:de\\s+|of\\s+|d['’])?($monthAlt)\\.?(?:\\s+(?:de\\s+)?(\\d{4}))?$R",
    )
    private val monthNameDay = rx("$L($monthAlt)\\.?\\s+(\\d{1,2})(?:st|nd|rd|th)?(?:,?\\s+(\\d{4}))?$R")

    private val timePrefixed = rx("$L(?:um|at|a las|a la|alle ore|alle|all'|à|@)\\s*(\\d{1,2})[:.h](\\d{2})\\s*(am|pm|uhr|h)?$R")
    private val timeColon = rx("$L(\\d{1,2})[:h](\\d{2})\\s*(am|pm|uhr|h)?$R")
    private val timeHourPrefixed = rx("$L(?:um|at|a las|a la|alle ore|alle|all'|à|@)\\s*(\\d{1,2})\\s*(uhr|h|am|pm|o'clock)?$R")
    private val timeHourSuffix = rx("$L(\\d{1,2})\\s*(uhr|am|pm|h)$R")

    fun parse(input: String, now: Long = System.currentTimeMillis()): Result {
        var text = input
        val today0 = Calendar.getInstance().apply {
            timeInMillis = now
            set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
        }
        var date: Calendar? = null
        var hour: Int? = null
        var minute = 0
        var exact: Long? = null // "in 2 hours" etc.

        fun cut(m: MatchResult) {
            text = text.removeRange(m.range)
        }
        fun day(offset: Int): Calendar = (today0.clone() as Calendar).apply { add(Calendar.DAY_OF_YEAR, offset) }
        fun ymd(y: Int, mo: Int, d: Int): Calendar? {
            if (mo !in 0..11 || d !in 1..31) return null
            val c = (today0.clone() as Calendar)
            c.isLenient = false
            return try {
                c.set(y, mo, d)
                c.timeInMillis
                c
            } catch (_: Exception) {
                null
            }
        }
        fun yearOf(raw: String?): Int? = raw?.toIntOrNull()?.let { if (it < 100) 2000 + it else it }
        fun fillYear(mo: Int, d: Int, rawYear: String?): Calendar? {
            val y = yearOf(rawYear)
            if (y != null) return ymd(y, mo, d)
            val thisYear = today0.get(Calendar.YEAR)
            val c = ymd(thisYear, mo, d) ?: return null
            return if (c.before(today0)) ymd(thisYear + 1, mo, d) else c
        }

        // 1. "in 2 hours / in 3 Tagen"
        relative.find(text)?.let { m ->
            val n = m.groupValues[1].toInt()
            val u = m.groupValues[2].lowercase()
            val cal = Calendar.getInstance().apply { timeInMillis = now }
            when {
                u.startsWith("min") -> { cal.add(Calendar.MINUTE, n); exact = cal.timeInMillis }
                u.startsWith("h") || u.startsWith("std") || u.startsWith("stund") || u.startsWith("hor") ||
                    u.startsWith("ore") || u == "ora" || u.startsWith("heure") -> {
                    cal.add(Calendar.HOUR_OF_DAY, n); exact = cal.timeInMillis
                }
                u.startsWith("w") || u.startsWith("sem") || u.startsWith("sett") -> date = day(7 * n)
                else -> date = day(n)
            }
            cut(m)
        }

        // 2. explicit dates
        if (date == null && exact == null) {
            isoDate.find(text)?.let { m ->
                val c = ymd(m.groupValues[1].toInt(), m.groupValues[2].toInt() - 1, m.groupValues[3].toInt())
                if (c != null) { date = c; cut(m) }
            }
        }
        if (date == null && exact == null) {
            dayMonthName.find(text)?.let { m ->
                val mo = monthOf(m.groupValues[2])
                val c = mo?.let { fillYear(it, m.groupValues[1].toInt(), m.groupValues[3].ifBlank { null }) }
                if (c != null) { date = c; cut(m) }
            }
        }
        if (date == null && exact == null) {
            monthNameDay.find(text)?.let { m ->
                val mo = monthOf(m.groupValues[1])
                val c = mo?.let { fillYear(it, m.groupValues[2].toInt(), m.groupValues[3].ifBlank { null }) }
                if (c != null) { date = c; cut(m) }
            }
        }
        if (date == null && exact == null) {
            dotDate.find(text)?.let { m ->
                val c = fillYear(m.groupValues[2].toInt() - 1, m.groupValues[1].toInt(), m.groupValues[3].ifBlank { null })
                if (c != null) { date = c; cut(m) }
            }
        }
        if (date == null && exact == null) {
            slashDate.find(text)?.let { m ->
                val a = m.groupValues[1].toInt()
                val b = m.groupValues[2].toInt()
                val english = java.util.Locale.getDefault().language == "en"
                val (mo, d) = if (english) (a - 1) to b else (b - 1) to a
                val c = fillYear(mo, d, m.groupValues[3].ifBlank { null })
                if (c != null) { date = c; cut(m) }
            }
        }

        // 3. words: day after tomorrow / tomorrow / today / weekdays
        if (date == null && exact == null) {
            dayAfterTomorrow.find(text)?.let { date = day(2); cut(it) }
        }
        if (date == null && exact == null) {
            tomorrow.find(text)?.let { date = day(1); cut(it) }
        }
        if (date == null && exact == null) {
            today.find(text)?.let { date = day(0); cut(it) }
        }
        if (date == null && exact == null) {
            for ((dow, names) in weekdays) {
                val re = rx("(?:$L(?:$onWord)\\s+)?$L(?:$names)$R")
                val m = re.find(text) ?: continue
                val isNext = rx("^(?:$nextWord)\\s").containsMatchIn(m.value)
                var diff = (dow - today0.get(Calendar.DAY_OF_WEEK) + 7) % 7
                if (diff == 0 && isNext) diff = 7
                date = day(diff)
                cut(m)
                break
            }
        }

        // 4. clock time
        if (exact == null) {
            fun setTime(h: Int, mi: Int, suffix: String): Boolean {
                var hh = h
                val s = suffix.lowercase()
                if (s == "pm" && hh < 12) hh += 12
                if (s == "am" && hh == 12) hh = 0
                if (hh !in 0..23 || mi !in 0..59) return false
                hour = hh; minute = mi
                return true
            }
            var done = false
            timePrefixed.find(text)?.let { m ->
                if (setTime(m.groupValues[1].toInt(), m.groupValues[2].toInt(), m.groupValues[3])) { cut(m); done = true }
            }
            if (!done) timeColon.find(text)?.let { m ->
                if (setTime(m.groupValues[1].toInt(), m.groupValues[2].toInt(), m.groupValues[3])) { cut(m); done = true }
            }
            if (!done) timeHourPrefixed.find(text)?.let { m ->
                if (setTime(m.groupValues[1].toInt(), 0, m.groupValues[2])) { cut(m); done = true }
            }
            if (!done) timeHourSuffix.find(text)?.let { m ->
                if (setTime(m.groupValues[1].toInt(), 0, m.groupValues[2])) { cut(m); done = true }
            }
            if (!done) noon.find(text)?.let { m -> hour = 12; minute = 0; cut(m); done = true }
        }

        val title = text
            .replace(Regex("\\s{2,}"), " ")
            .trim()
            .trim(',', ';', '-', '–', ':')
            .trim()
            .let { cleanTrailingFiller(it) }
            .ifBlank { input.trim() }

        exact?.let { return Result(title, it, true) }

        val d = date
        val h = hour
        return when {
            d == null && h == null -> Result(title, null, false)
            h == null -> Result(title, d!!.timeInMillis, false)
            else -> {
                val c = (d ?: today0.clone() as Calendar).clone() as Calendar
                c.set(Calendar.HOUR_OF_DAY, h)
                c.set(Calendar.MINUTE, minute)
                if (d == null && c.timeInMillis <= now) c.add(Calendar.DAY_OF_YEAR, 1)
                Result(title, c.timeInMillis, true)
            }
        }
    }

    /** Removes a dangling preposition left behind, e.g. "Zahnarzt um" or "Dentist on". */
    private fun cleanTrailingFiller(s: String): String {
        val re = Regex("(?:\\s+|^)(?:um|am|at|on|el|il|le|a|à|de|en|in|für|bis|ab)$", RegexOption.IGNORE_CASE)
        var out = s
        while (true) {
            val next = re.replace(out, "").trim()
            if (next == out) return out
            out = next
        }
    }
}
