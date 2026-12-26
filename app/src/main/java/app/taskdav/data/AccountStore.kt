package app.taskdav.data

import android.content.Context
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey

const val DEFAULT_ACCOUNT_ID = "default"

data class AccountCredentials(
    val baseUrl: String,
    val username: String,
    val password: String,
    val calendarHome: String? = null,
    val accountId: String = DEFAULT_ACCOUNT_ID,
    /** Optional user-facing name ("Work", "Private"). */
    val label: String = "",
) {
    /** Host (and port, if any) used to tell servers apart. */
    fun hostKey(): String? = runCatching {
        val u = java.net.URI(baseUrl.trim())
        val port = if (u.port > 0) u.port else if (u.scheme.equals("http", true)) 80 else 443
        "${u.host?.lowercase()}:$port"
    }.getOrNull()

    fun displayName(): String = label.ifBlank {
        runCatching { java.net.URI(baseUrl.trim()).host }.getOrNull() ?: baseUrl
    }
}

enum class SyncBackend(val id: String, val badgeLabel: String) {
    LOCAL("local", "LOCAL"),
    CALDAV("caldav", "CALDAV"),
    ;

    companion object {
        fun fromId(id: String?): SyncBackend =
            entries.find { it.id == id } ?: LOCAL
    }
}

class AccountStore(context: Context) {
    private val prefs = EncryptedSharedPreferences.create(
        context,
        "taskdav_account",
        MasterKey.Builder(context).setKeyScheme(MasterKey.KeyScheme.AES256_GCM).build(),
        EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
        EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
    )

    /**
     * Where data lives. Defaults to CalDAV if credentials already exist (upgrade path),
     * otherwise Local-only.
     */
    fun syncBackend(): SyncBackend {
        val stored = prefs.getString(KEY_SYNC_BACKEND, null)
        if (stored != null) return SyncBackend.fromId(stored)
        return if (isConfigured()) SyncBackend.CALDAV else SyncBackend.LOCAL
    }

    fun setSyncBackend(backend: SyncBackend) {
        prefs.edit().putString(KEY_SYNC_BACKEND, backend.id).apply()
    }

    fun isCalDavMode(): Boolean = syncBackend() == SyncBackend.CALDAV

    fun phoneCalendarMirrorEnabled(): Boolean =
        prefs.getBoolean(KEY_PHONE_CALENDAR_MIRROR, false)

    fun setPhoneCalendarMirrorEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_PHONE_CALENDAR_MIRROR, enabled).apply()
    }

    /** Pull events from the phone CalendarContract into TaskDav. */
    fun phoneCalendarImportEnabled(): Boolean =
        prefs.getBoolean(KEY_PHONE_CALENDAR_IMPORT, false)

    fun setPhoneCalendarImportEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_PHONE_CALENDAR_IMPORT, enabled).apply()
    }

    fun isConfigured(): Boolean {
        val url = prefs.getString(KEY_BASE_URL, null)
        val user = prefs.getString(KEY_USERNAME, null)
        return !url.isNullOrBlank() && !user.isNullOrBlank()
    }

    fun load(): AccountCredentials? {
        if (!isConfigured()) return null
        return AccountCredentials(
            baseUrl = prefs.getString(KEY_BASE_URL, "")!!.trim().trimEnd('/'),
            username = prefs.getString(KEY_USERNAME, "")!!,
            password = prefs.getString(KEY_PASSWORD, "")!!,
            calendarHome = prefs.getString(KEY_CALENDAR_HOME, null),
            accountId = DEFAULT_ACCOUNT_ID,
            label = prefs.getString(KEY_LABEL, "") ?: "",
        )
    }

    /** Main account plus any additional servers. */
    fun loadAll(): List<AccountCredentials> = buildList {
        load()?.let { add(it) }
        addAll(loadExtras())
    }

    fun loadById(id: String): AccountCredentials? = loadAll().find { it.accountId == id }

    private fun loadExtras(): List<AccountCredentials> {
        val raw = prefs.getString(KEY_EXTRA_ACCOUNTS, null) ?: return emptyList()
        return runCatching {
            val arr = org.json.JSONArray(raw)
            (0 until arr.length()).map { i ->
                val o = arr.getJSONObject(i)
                AccountCredentials(
                    baseUrl = o.getString("baseUrl"),
                    username = o.getString("username"),
                    password = o.getString("password"),
                    calendarHome = o.optString("calendarHome", "").ifBlank { null },
                    accountId = o.getString("id"),
                    label = o.optString("label", ""),
                )
            }
        }.getOrDefault(emptyList())
    }

    private fun saveExtras(list: List<AccountCredentials>) {
        val arr = org.json.JSONArray()
        list.forEach { c ->
            arr.put(
                org.json.JSONObject()
                    .put("id", c.accountId)
                    .put("baseUrl", c.baseUrl.trim().trimEnd('/'))
                    .put("username", c.username)
                    .put("password", c.password)
                    .put("calendarHome", c.calendarHome ?: "")
                    .put("label", c.label),
            )
        }
        prefs.edit().putString(KEY_EXTRA_ACCOUNTS, arr.toString()).apply()
    }

    /** Adds an additional account and returns it with its new id. */
    fun addExtraAccount(credentials: AccountCredentials): AccountCredentials {
        val created = credentials.copy(accountId = java.util.UUID.randomUUID().toString())
        saveExtras(loadExtras() + created)
        return created
    }

    /** Saves changes to any account (main or additional). */
    fun saveAccount(credentials: AccountCredentials) {
        if (credentials.accountId == DEFAULT_ACCOUNT_ID) {
            save(credentials)
        } else {
            saveExtras(loadExtras().map { if (it.accountId == credentials.accountId) credentials else it })
        }
    }

    fun removeExtraAccount(id: String) {
        saveExtras(loadExtras().filter { it.accountId != id })
    }

    fun save(credentials: AccountCredentials) {
        prefs.edit()
            .putString(KEY_BASE_URL, credentials.baseUrl.trim().trimEnd('/'))
            .putString(KEY_USERNAME, credentials.username)
            .putString(KEY_PASSWORD, credentials.password)
            .putString(KEY_CALENDAR_HOME, credentials.calendarHome)
            .putString(KEY_LABEL, credentials.label)
            .apply()
    }

    fun saveCalendarHome(home: String?) {
        prefs.edit().putString(KEY_CALENDAR_HOME, home).apply()
    }

    fun clear() {
        prefs.edit().clear().apply()
    }

    fun lastSyncMessage(): String? = prefs.getString(KEY_LAST_SYNC_MSG, null)

    fun lastSyncAt(): Long = prefs.getLong(KEY_LAST_SYNC_AT, 0L)

    fun setLastSync(at: Long, message: String) {
        prefs.edit()
            .putLong(KEY_LAST_SYNC_AT, at)
            .putString(KEY_LAST_SYNC_MSG, message)
            .apply()
    }

    companion object {
        private const val KEY_BASE_URL = "base_url"
        private const val KEY_USERNAME = "username"
        private const val KEY_PASSWORD = "password"
        private const val KEY_CALENDAR_HOME = "calendar_home"
        private const val KEY_LABEL = "label"
        private const val KEY_EXTRA_ACCOUNTS = "extra_accounts"
        private const val KEY_LAST_SYNC_AT = "last_sync_at"
        private const val KEY_LAST_SYNC_MSG = "last_sync_msg"
        private const val KEY_SYNC_BACKEND = "sync_backend"
        private const val KEY_PHONE_CALENDAR_MIRROR = "phone_calendar_mirror"
        private const val KEY_PHONE_CALENDAR_IMPORT = "phone_calendar_import"
    }
}
