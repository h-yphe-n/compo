package app.taskdav.domain

import app.taskdav.TaskDavApp
import app.taskdav.data.LanguagePreference
import app.taskdav.data.LocaleHelper
import app.taskdav.data.SyncSettings
import app.taskdav.sync.CalDavSyncWorker
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject

/**
 * One JSON file with all app settings: appearance, colours, default lists, view mode, language,
 * sync interval, templates, calendar subscriptions and the birthdays switch.
 * Passwords and account data are never part of it; tasks, events and notes are exported separately.
 */
object SettingsBackup {
    private const val FORMAT = "compo-settings"
    private const val VERSION = 1

    data class Result(val templates: Int, val subscriptions: Int)

    suspend fun export(app: TaskDavApp): String {
        val sync = SyncSettings(app)
        val root = JSONObject()
            .put("format", FORMAT)
            .put("version", VERSION)
            .put("exportedAt", System.currentTimeMillis())
            .put("appearance", app.appearanceStore.exportAll())
            .put("language", LocaleHelper.current(app).id)
            .put("syncIntervalMinutes", sync.intervalMinutes())
            .put("syncWifiOnly", sync.wifiOnly())
            .put("templates", JSONArray(TemplateStore.toJson(TemplateStore.list(app))))
            .put("birthdays", BirthdayService.isEnabled(app))
        val subs = JSONArray()
        SubscriptionService.list(app).forEach {
            subs.put(JSONObject().put("id", it.id).put("name", it.name).put("url", it.url))
        }
        root.put("subscriptions", subs)
        return root.toString(2)
    }

    /** Throws [IllegalArgumentException] if [text] is not a settings file of this app. */
    suspend fun restore(app: TaskDavApp, text: String): Result {
        val root = try { JSONObject(text) } catch (e: Exception) { throw IllegalArgumentException("not json") }
        require(root.optString("format") == FORMAT) { "wrong format" }

        root.optJSONObject("appearance")?.let { app.appearanceStore.importAll(it) }
        if (root.has("language")) {
            LocaleHelper.persist(app, LanguagePreference.fromId(root.optString("language")))
        }
        val sync = SyncSettings(app)
        if (root.has("syncIntervalMinutes")) sync.setIntervalMinutes(root.optInt("syncIntervalMinutes", SyncSettings.DEFAULT_INTERVAL))
        if (root.has("syncWifiOnly")) sync.setWifiOnly(root.optBoolean("syncWifiOnly", false))
        if (app.repository.isCalDavMode() && app.repository.accountConfigured()) {
            CalDavSyncWorker.enqueuePeriodic(app)
        }

        val templates = root.optJSONArray("templates")?.let { TemplateStore.fromJson(it.toString()) } ?: emptyList()
        if (root.has("templates")) TemplateStore.save(app, templates)

        val subs = root.optJSONArray("subscriptions")?.let { a ->
            List(a.length()) { i ->
                val o = a.getJSONObject(i)
                CalendarSubscription(o.getString("id"), o.getString("name"), o.getString("url"))
            }
        } ?: emptyList()
        if (root.has("subscriptions")) SubscriptionService.saveList(app, subs)

        // Network-dependent parts run in the background; failures just leave the lists empty until the next refresh.
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        if (subs.isNotEmpty()) scope.launch { runCatching { SubscriptionService.refreshAll(app) } }
        if (root.optBoolean("birthdays", false)) scope.launch { runCatching { BirthdayService.enable(app) } }

        return Result(templates.size, subs.size)
    }
}
