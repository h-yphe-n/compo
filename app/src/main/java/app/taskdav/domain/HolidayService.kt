package app.taskdav.domain

import android.content.Context
import app.taskdav.TaskDavApp
import app.taskdav.data.CollectionEntity
import app.taskdav.data.EventEntity
import app.taskdav.data.LocaleHelper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import java.time.LocalDate
import java.time.ZoneOffset
import java.util.Locale
import java.util.concurrent.TimeUnit

data class Holiday(
    val date: String,
    val localName: String,
    val name: String,
    /** True when the holiday applies to the whole country. */
    val global: Boolean,
    /** Subdivision codes such as "DE-BY"; empty for nationwide holidays. */
    val regions: List<String>,
)

/**
 * Optional public-holiday download. Nothing happens unless the user taps the download button.
 * Only the year and the ISO country code are sent (public API date.nager.at, no account, no key).
 * The holidays are stored in a local-only calendar that is never synced to the CalDAV server.
 */
object HolidayService {
    const val HREF_PREFIX = "local://holidays/"
    private const val BASE_URL = "https://date.nager.at/api/v3/PublicHolidays"
    private const val DEFAULT_COLOR = 0xFF2E7D32.toInt()

    /** Countries offered by the API. */
    val countries: List<String> = (
        "AD AL AR AT AU AX BA BB BE BG BJ BO BR BS BW BY BZ CA CH CL CN CO CR CU CY CZ DE DK DO EC EE EG ES FI " +
            "FO FR GA GB GD GL GM GR GT GY HN HR HT HU ID IE IM IS IT JE JM JP KR LI LS LT LU LV MA MC MD ME MG " +
            "MK MT MX MZ NA NE NG NI NL NO NZ PA PE PL PR PT PY RO RS RU SE SG SI SJ SK SM SR SV TN TR UA US UY " +
            "VA VE VN ZA"
        ).split(' ')

    fun countryName(code: String, locale: Locale = Locale.getDefault()): String =
        Locale("", code).getDisplayCountry(locale).ifBlank { code }

    private val germanStates = listOf(
        Triple("DE-BW", "Baden-Württemberg", "Baden-Württemberg"),
        Triple("DE-BY", "Bayern", "Bavaria"),
        Triple("DE-BE", "Berlin", "Berlin"),
        Triple("DE-BB", "Brandenburg", "Brandenburg"),
        Triple("DE-HB", "Bremen", "Bremen"),
        Triple("DE-HH", "Hamburg", "Hamburg"),
        Triple("DE-HE", "Hessen", "Hesse"),
        Triple("DE-MV", "Mecklenburg-Vorpommern", "Mecklenburg-Western Pomerania"),
        Triple("DE-NI", "Niedersachsen", "Lower Saxony"),
        Triple("DE-NW", "Nordrhein-Westfalen", "North Rhine-Westphalia"),
        Triple("DE-RP", "Rheinland-Pfalz", "Rhineland-Palatinate"),
        Triple("DE-SL", "Saarland", "Saarland"),
        Triple("DE-SN", "Sachsen", "Saxony"),
        Triple("DE-ST", "Sachsen-Anhalt", "Saxony-Anhalt"),
        Triple("DE-SH", "Schleswig-Holstein", "Schleswig-Holstein"),
        Triple("DE-TH", "Thüringen", "Thuringia"),
    )

    fun regionName(code: String, locale: Locale = Locale.getDefault()): String {
        val german = locale.language == "de"
        return germanStates.firstOrNull { it.first == code }?.let { if (german) it.second else it.third } ?: code
    }

    /** Downloads the public holidays of [country] for the given years. Throws on network or server errors. */
    suspend fun download(country: String, years: List<Int>): List<Holiday> = withContext(Dispatchers.IO) {
        val client = OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .build()
        val result = ArrayList<Holiday>()
        for (year in years) {
            val request = Request.Builder()
                .url("$BASE_URL/$year/$country")
                .header("Accept", "application/json")
                .build()
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    throw java.io.IOException("HTTP ${response.code}")
                }
                val body = response.body?.string().orEmpty()
                val array = JSONArray(body)
                for (i in 0 until array.length()) {
                    val o = array.getJSONObject(i)
                    val counties = o.optJSONArray("counties")
                    val regions = buildList {
                        if (counties != null) for (j in 0 until counties.length()) add(counties.getString(j))
                    }
                    result += Holiday(
                        date = o.getString("date"),
                        localName = o.optString("localName"),
                        name = o.optString("name"),
                        global = o.optBoolean("global", regions.isEmpty()),
                        regions = regions,
                    )
                }
            }
        }
        result
    }

    /** Subdivisions that have their own holidays in [holidays], sorted by display name. */
    fun regionsIn(holidays: List<Holiday>): List<String> =
        holidays.flatMap { it.regions }.distinct().sortedBy { regionName(it) }

    /** Display name of the holiday calendar for [key] (country code or region code) in the app language. */
    private fun calendarName(context: Context, key: String): String {
        val locale = LocaleHelper.localeOf(context)
        val country = key.substringBefore('-')
        val region = if ('-' in key) key else null
        val title = countryName(country, locale) + (region?.let { " (${regionName(it, locale)})" } ?: "")
        return LocaleHelper.wrap(context).getString(app.taskdav.R.string.holidays_calendar_name, title)
    }

    /** Renames stored holiday calendars to the current app language (called at start and on language change). */
    suspend fun renameAll(context: Context) = withContext(Dispatchers.IO) {
        val db = (context.applicationContext as TaskDavApp).database
        db.collections().getAll().filter { isHolidayCollection(it) }.forEach { c ->
            val key = c.href.removePrefix(HREF_PREFIX).trimEnd('/')
            val name = calendarName(context, key)
            if (name != c.displayName) db.collections().update(c.copy(displayName = name))
        }
    }

    fun isHolidayCollection(collection: CollectionEntity): Boolean =
        collection.href.startsWith(HREF_PREFIX, ignoreCase = true)

    /**
     * Replaces the holiday calendar of [country]/[region] with [holidays] (nationwide ones plus those of the region).
     * Returns the number of stored holidays.
     */
    suspend fun save(context: Context, country: String, region: String?, holidays: List<Holiday>): Int =
        withContext(Dispatchers.IO) {
            val db = (context.applicationContext as TaskDavApp).database
            val key = region ?: country
            val href = "$HREF_PREFIX$key/"
            val selected = holidays.filter { it.global || (region != null && region in it.regions) }
                .distinctBy { it.date + it.localName }
            val name = calendarName(context, key)

            val existing = db.collections().getByHref(href)
            val entity = CollectionEntity(
                id = existing?.id ?: 0,
                href = href,
                displayName = name,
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
            selected.forEachIndexed { index, h ->
                val start = LocalDate.parse(h.date).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
                db.events().upsert(
                    EventEntity(
                        uid = "holiday-$key-${h.date}-$index@taskdav.local",
                        href = null,
                        etag = null,
                        collectionId = collectionId,
                        summary = h.localName.ifBlank { h.name },
                        description = h.name.takeIf { it.isNotBlank() && it != h.localName },
                        dtStartMillis = start,
                        dtEndMillis = start + TimeUnit.DAYS.toMillis(1),
                        allDay = true,
                        icsRaw = null,
                        dirty = false,
                    ),
                )
            }
            HolidayDates.reload(db)
            selected.size
        }

    suspend fun remove(context: Context, collectionId: Long) = withContext(Dispatchers.IO) {
        val db = (context.applicationContext as TaskDavApp).database
        db.events().deleteAllForCollection(collectionId)
        db.collections().deleteById(collectionId)
        HolidayDates.reload(db)
    }
}
