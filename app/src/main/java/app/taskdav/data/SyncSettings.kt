package app.taskdav.data

import android.content.Context

/** User-adjustable background sync behaviour (interval, Wi-Fi only). */
class SyncSettings(context: Context) {
    private val prefs = context.applicationContext
        .getSharedPreferences("taskdav_sync_settings", Context.MODE_PRIVATE)

    /** Minutes between background syncs; 0 = only manual / on change. */
    fun intervalMinutes(): Int = prefs.getInt(KEY_INTERVAL, DEFAULT_INTERVAL)

    fun setIntervalMinutes(minutes: Int) {
        prefs.edit().putInt(KEY_INTERVAL, minutes).apply()
    }

    fun wifiOnly(): Boolean = prefs.getBoolean(KEY_WIFI_ONLY, false)

    fun setWifiOnly(value: Boolean) {
        prefs.edit().putBoolean(KEY_WIFI_ONLY, value).apply()
    }

    companion object {
        const val DEFAULT_INTERVAL = 15
        /** 0 means "manual only". */
        val INTERVAL_OPTIONS = listOf(15, 30, 60, 120, 360, 720, 1440, 0)
        private const val KEY_INTERVAL = "interval_minutes"
        private const val KEY_WIFI_ONLY = "wifi_only"
    }
}
