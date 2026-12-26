package app.taskdav.domain

import android.content.Context
import app.taskdav.TaskDavApp
import app.taskdav.caldav.IcalMapper
import app.taskdav.data.CollectionEntity
import app.taskdav.data.EventEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID
import java.util.concurrent.TimeUnit

data class CalendarSubscription(val id: String, val name: String, val url: String)

/**
 * Calendar subscriptions by URL (.ics / webcal://). Each subscription becomes a local-only,
 * read-only calendar that is refreshed on demand and about once a day after a sync.
 * Nothing is written back to the feed, and the feed is never synced to the CalDAV server.
 */
object SubscriptionService {
    const val HREF_PREFIX = "local://subscription/"
    private const val PREFS = "subscriptions"
    private const val KEY_LIST = "list"
    private const val KEY_LAST_REFRESH = "last_refresh"
    private const val DEFAULT_COLOR = 0xFF0277BD.toInt()
    private const val MAX_BYTES = 8L * 1024 * 1024

    fun list(context: Context): List<CalendarSubscription> {
        val raw = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_LIST, null)
            ?: return emptyList()
        return runCatching {
            val a = JSONArray(raw)
            List(a.length()) {
                val o = a.getJSONObject(it)
                CalendarSubscription(o.getString("id"), o.getString("name"), o.getString("url"))
            }
        }.getOrDefault(emptyList())
    }

    fun saveList(context: Context, list: List<CalendarSubscription>) {
        val a = JSONArray()
        list.forEach { a.put(JSONObject().put("id", it.id).put("name", it.name).put("url", it.url)) }
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY_LIST, a.toString()).apply()
    }

    fun normalizeUrl(input: String): String {
        val t = input.trim()
        return when {
            t.startsWith("webcal://", true) -> "https://" + t.substring(9)
            t.startsWith("webcals://", true) -> "https://" + t.substring(10)
            else -> t
        }
    }

    fun isValidUrl(input: String): Boolean {
        val u = normalizeUrl(input)
        return u.startsWith("https://", true) || u.startsWith("http://", true)
    }

    /** Adds a subscription and loads it once. Throws on network or format errors (nothing is stored then). */
    suspend fun add(app: TaskDavApp, name: String, url: String): Int {
        val sub = CalendarSubscription(UUID.randomUUID().toString().take(8), name.trim().ifBlank { hostOf(url) }, normalizeUrl(url))
        val count = load(app, sub)
        saveList(app, list(app) + sub)
        return count
    }

    suspend fun refresh(app: TaskDavApp, sub: CalendarSubscription): Int = load(app, sub)

    /** Refreshes all subscriptions; returns the error text of the last failure, or null. */
    suspend fun refreshAll(app: TaskDavApp): Exception? {
        var error: Exception? = null
        for (sub in list(app)) {
            try { load(app, sub) } catch (e: Exception) { error = e }
        }
        app.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putLong(KEY_LAST_REFRESH, System.currentTimeMillis()).apply()
        return error
    }

    suspend fun refreshIfDue(app: TaskDavApp) {
        if (list(app).isEmpty()) return
        val last = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getLong(KEY_LAST_REFRESH, 0L)
        if (System.currentTimeMillis() - last < TimeUnit.DAYS.toMillis(1)) return
        refreshAll(app)
    }

    suspend fun remove(app: TaskDavApp, id: String) = withContext(Dispatchers.IO) {
        val db = app.database
        db.collections().getByHref("$HREF_PREFIX$id/")?.let {
            db.events().deleteAllForCollection(it.id)
            db.collections().deleteById(it.id)
        }
        saveList(app, list(app).filterNot { it.id == id })
        app.notifyWidgetsChanged()
    }

    private fun hostOf(url: String) =
        runCatching { java.net.URI(normalizeUrl(url)).host }.getOrNull()?.removePrefix("www.") ?: url

    private suspend fun load(app: TaskDavApp, sub: CalendarSubscription): Int = withContext(Dispatchers.IO) {
        val client = OkHttpClient.Builder()
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .build()
        val request = Request.Builder().url(sub.url).header("Accept", "text/calendar, */*").build()
        val text = client.newCall(request).execute().use { r ->
            if (!r.isSuccessful) throw java.io.IOException("HTTP ${r.code}")
            val body = r.body ?: throw java.io.IOException("empty")
            if (body.contentLength() > MAX_BYTES) throw java.io.IOException("too large")
            body.string()
        }
        if (!text.contains("BEGIN:VCALENDAR", ignoreCase = true)) {
            throw IllegalArgumentException("not an iCalendar feed")
        }
        val events = IcalMapper.parseEvents(text)

        val db = app.database
        val href = "$HREF_PREFIX${sub.id}/"
        val existing = db.collections().getByHref(href)
        val entity = CollectionEntity(
            id = existing?.id ?: 0,
            href = href,
            displayName = sub.name,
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
        events.forEach { p ->
            db.events().upsert(
                EventEntity(
                    uid = "sub-${sub.id}-${p.uid}",
                    href = null,
                    etag = null,
                    collectionId = collectionId,
                    summary = p.summary,
                    description = p.description,
                    location = p.location,
                    dtStartMillis = p.dtStartMillis,
                    dtEndMillis = p.dtEndMillis,
                    allDay = p.allDay,
                    rrule = p.rrule,
                    tzid = p.tzid,
                    floating = p.floating,
                    exdates = EventExceptions.encodeExdates(p.exdates),
                    overrides = EventExceptions.encodeOverrides(p.overrides),
                    icsRaw = null,
                    dirty = false,
                ),
            )
        }
        app.notifyWidgetsChanged()
        events.size
    }
}
