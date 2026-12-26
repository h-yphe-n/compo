package app.taskdav.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import app.taskdav.ui.theme.DEFAULT_SEED_ARGB
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.appearanceDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "taskdav_appearance",
)

enum class DateOrderPreference(val id: String) {
    SYSTEM("system"),
    DAY_MONTH_YEAR("dmy"),
    MONTH_DAY_YEAR("mdy"),
    ;

    companion object {
        fun fromId(id: String?): DateOrderPreference =
            entries.find { it.id == id } ?: DAY_MONTH_YEAR
    }
}

enum class ThemeModePreference(val id: String) {
    SYSTEM("system"),
    LIGHT("light"),
    DARK("dark"),
    ;

    companion object {
        fun fromId(id: String?): ThemeModePreference =
            entries.find { it.id == id } ?: SYSTEM
    }
}

enum class FontPreference(val id: String) {
    APP(id = "app"),
    SYSTEM(id = "system"),
    ;

    companion object {
        fun fromId(id: String?): FontPreference =
            entries.find { it.id == id } ?: APP
    }
}

enum class CalendarViewMode(val id: String) {
    DAILY("daily"),
    WEEKLY("weekly"),
    MONTHLY("monthly"),
    MONTHLY_AND_DAILY("monthly_daily"),
    /** Full-screen month grid with event chips in every day cell (like Google Calendar). */
    GOOGLE_MONTH("google_month"),
    YEARLY("yearly"),
    EVENT_LIST("event_list"),
    ;

    companion object {
        fun fromId(id: String?): CalendarViewMode =
            entries.find { it.id == id } ?: MONTHLY_AND_DAILY
    }
}

class AppearanceStore(private val context: Context) {
    val seedColorArgb: Flow<Int> = context.appearanceDataStore.data.map { prefs ->
        prefs[KEY_SEED_COLOR] ?: seedFromLegacyTheme(prefs[KEY_THEME])
    }

    val themeMode: Flow<String> = context.appearanceDataStore.data.map { prefs ->
        prefs[KEY_THEME_MODE] ?: ThemeModePreference.SYSTEM.id
    }

    suspend fun setThemeMode(id: String) {
        context.appearanceDataStore.edit { it[KEY_THEME_MODE] = id }
        (context.applicationContext as? app.taskdav.TaskDavApp)?.notifyWidgetsChanged()
    }

    val dateOrder: Flow<String> = context.appearanceDataStore.data.map { prefs ->
        prefs[KEY_DATE_ORDER] ?: DEFAULT_DATE_ORDER
    }

    val fontPreference: Flow<String> = context.appearanceDataStore.data.map { prefs ->
        prefs[KEY_FONT] ?: DEFAULT_FONT
    }

    val calendarViewMode: Flow<String> = context.appearanceDataStore.data.map { prefs ->
        prefs[KEY_CALENDAR_VIEW] ?: DEFAULT_CALENDAR_VIEW
    }

    /** href of the calendar preselected for new events (null = first available). */
    val defaultCalendarHref: Flow<String?> = context.appearanceDataStore.data.map { it[KEY_DEFAULT_CALENDAR] }

    /** href of the task list preselected for new tasks (null = first available). */
    val defaultTaskListHref: Flow<String?> = context.appearanceDataStore.data.map { it[KEY_DEFAULT_TASK_LIST] }

    suspend fun setDefaultCalendarHref(href: String?) {
        context.appearanceDataStore.edit {
            if (href == null) it.remove(KEY_DEFAULT_CALENDAR) else it[KEY_DEFAULT_CALENDAR] = href
        }
    }

    suspend fun setDefaultTaskListHref(href: String?) {
        context.appearanceDataStore.edit {
            if (href == null) it.remove(KEY_DEFAULT_TASK_LIST) else it[KEY_DEFAULT_TASK_LIST] = href
        }
    }

    suspend fun setSeedColorArgb(argb: Int) {
        context.appearanceDataStore.edit {
            it[KEY_SEED_COLOR] = argb
            it.remove(KEY_THEME)
        }
        (context.applicationContext as? app.taskdav.TaskDavApp)?.notifyWidgetsChanged()
    }

    suspend fun setDateOrder(id: String) {
        context.appearanceDataStore.edit { it[KEY_DATE_ORDER] = id }
    }

    suspend fun setFontPreference(id: String) {
        context.appearanceDataStore.edit { it[KEY_FONT] = id }
    }

    suspend fun setCalendarViewMode(id: String) {
        context.appearanceDataStore.edit { it[KEY_CALENDAR_VIEW] = id }
    }

    /** All stored appearance/default settings as JSON, each value tagged with its type. */
    suspend fun exportAll(): org.json.JSONObject {
        val out = org.json.JSONObject()
        context.appearanceDataStore.data.first().asMap().forEach { (key, value) ->
            val e = org.json.JSONObject()
            when (value) {
                is String -> e.put("t", "s").put("v", value)
                is Int -> e.put("t", "i").put("v", value)
                is Long -> e.put("t", "l").put("v", value)
                is Boolean -> e.put("t", "b").put("v", value)
                is Float -> e.put("t", "f").put("v", value.toDouble())
                is Set<*> -> e.put("t", "ss").put("v", org.json.JSONArray(value.map { it.toString() }))
                else -> return@forEach
            }
            out.put(key.name, e)
        }
        return out
    }

    /** Restores values written by [exportAll]; unknown or malformed entries are skipped. */
    suspend fun importAll(json: org.json.JSONObject) {
        context.appearanceDataStore.edit { prefs ->
            val names = json.keys()
            while (names.hasNext()) {
                val name = names.next()
                val e = json.optJSONObject(name) ?: continue
                try {
                    when (e.optString("t")) {
                        "s" -> prefs[stringPreferencesKey(name)] = e.getString("v")
                        "i" -> prefs[intPreferencesKey(name)] = e.getInt("v")
                        "l" -> prefs[longPreferencesKey(name)] = e.getLong("v")
                        "b" -> prefs[booleanPreferencesKey(name)] = e.getBoolean("v")
                        "f" -> prefs[floatPreferencesKey(name)] = e.getDouble("v").toFloat()
                        "ss" -> {
                            val a = e.getJSONArray("v")
                            prefs[stringSetPreferencesKey(name)] = (0 until a.length()).map { a.getString(it) }.toSet()
                        }
                    }
                } catch (_: Exception) {
                }
            }
        }
        (context.applicationContext as? app.taskdav.TaskDavApp)?.notifyWidgetsChanged()
    }

    companion object {
        val DEFAULT_SEED_COLOR: Int = DEFAULT_SEED_ARGB
        /** Day-first matches common EU usage; override with Phone default if needed. */
        const val DEFAULT_DATE_ORDER = "dmy"
        const val DEFAULT_FONT = "app"
        const val DEFAULT_CALENDAR_VIEW = "monthly_daily"
        private val KEY_SEED_COLOR = intPreferencesKey("seed_color_argb")
        private val KEY_THEME = stringPreferencesKey("theme_id")
        private val KEY_DEFAULT_CALENDAR = stringPreferencesKey("default_calendar_href")
        private val KEY_DEFAULT_TASK_LIST = stringPreferencesKey("default_task_list_href")
        private val KEY_THEME_MODE = stringPreferencesKey("theme_mode")
        private val KEY_DATE_ORDER = stringPreferencesKey("date_order")
        private val KEY_FONT = stringPreferencesKey("font_preference")
        private val KEY_CALENDAR_VIEW = stringPreferencesKey("calendar_view_mode")

        private fun seedFromLegacyTheme(themeId: String?): Int = when (themeId) {
            "ocean" -> (0xFF shl 24) or (0x15 shl 16) or (0x65 shl 8) or 0xA0
            "sand" -> (0xFF shl 24) or (0x7A shl 16) or (0x5C shl 8) or 0x00
            "slate" -> (0xFF shl 24) or (0x3F shl 16) or (0x4A shl 8) or 0x5A
            "high_contrast" -> (0xFF shl 24)
            else -> DEFAULT_SEED_COLOR
        }
    }
}
