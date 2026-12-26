package app.taskdav.domain

import android.content.Context
import app.taskdav.TaskDavApp
import app.taskdav.calendar.PendingEventCompose
import app.taskdav.caldav.IcalMapper
import kotlinx.coroutines.flow.first
import org.json.JSONArray
import org.json.JSONObject
import java.util.Calendar
import java.util.UUID

enum class TemplateKind { TASK, EVENT, NOTE }

/**
 * A reusable task (with sub-tasks) or event for things that come back irregularly,
 * e.g. packing list, moving checklist, trip planning.
 */
data class Template(
    val id: String = UUID.randomUUID().toString().take(8),
    val kind: TemplateKind,
    val name: String,
    val title: String,
    val description: String = "",
    val location: String = "",
    val durationMinutes: Int = 60,
    /** Sub-tasks, one title per entry (tasks only). */
    val items: List<String> = emptyList(),
    /** Task due date as days from today (null = none). */
    val dueInDays: Int? = null,
    val priority: Int = 0,
)

object TemplateStore {
    private const val PREFS = "templates"
    private const val KEY = "list"

    fun list(context: Context): List<Template> {
        val raw = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY, null)
            ?: return emptyList()
        return fromJson(raw)
    }

    fun save(context: Context, list: List<Template>) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY, toJson(list)).apply()
    }

    fun upsert(context: Context, t: Template) {
        val all = list(context)
        save(context, if (all.any { it.id == t.id }) all.map { if (it.id == t.id) t else it } else all + t)
    }

    fun delete(context: Context, id: String) = save(context, list(context).filterNot { it.id == id })

    fun toJson(list: List<Template>): String {
        val a = JSONArray()
        list.forEach { t ->
            a.put(
                JSONObject()
                    .put("id", t.id).put("kind", t.kind.name).put("name", t.name).put("title", t.title)
                    .put("description", t.description).put("location", t.location)
                    .put("duration", t.durationMinutes).put("priority", t.priority)
                    .put("dueInDays", t.dueInDays ?: JSONObject.NULL)
                    .put("items", JSONArray(t.items)),
            )
        }
        return a.toString()
    }

    fun fromJson(raw: String): List<Template> = runCatching {
        val a = JSONArray(raw)
        List(a.length()) { i ->
            val o = a.getJSONObject(i)
            val items = o.optJSONArray("items")
            Template(
                id = o.optString("id").ifBlank { UUID.randomUUID().toString().take(8) },
                kind = runCatching { TemplateKind.valueOf(o.getString("kind")) }.getOrDefault(TemplateKind.TASK),
                name = o.optString("name"),
                title = o.optString("title"),
                description = o.optString("description"),
                location = o.optString("location"),
                durationMinutes = o.optInt("duration", 60),
                items = if (items == null) emptyList() else List(items.length()) { items.getString(it) },
                dueInDays = if (o.isNull("dueInDays")) null else o.optInt("dueInDays"),
                priority = o.optInt("priority", 0),
            )
        }
    }.getOrDefault(emptyList())

    /** Creates the task and its sub-tasks in the default (or first) task list. Returns the id of the main task. */
    suspend fun createTaskFrom(app: TaskDavApp, t: Template): Long {
        val collections = app.repository.observeCollections().first()
        val defaultHref = app.appearanceStore.defaultTaskListHref.first()
        val targets = collections.forTasks()
        val target = targets.firstOrNull { it.href == defaultHref } ?: targets.firstOrNull()
            ?: throw IllegalStateException("No task list")
        val due = t.dueInDays?.let {
            Calendar.getInstance().apply {
                add(Calendar.DAY_OF_YEAR, it)
                set(Calendar.HOUR_OF_DAY, 9); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
            }.timeInMillis
        }
        val uid = IcalMapper.newUid()
        val id = app.repository.createOrUpdateTask(
            TaskEditorState(
                uid = uid,
                collectionId = target.id,
                summary = t.title.ifBlank { t.name },
                description = t.description,
                priority = t.priority,
                dueMillis = due,
            ),
        )
        t.items.filter { it.isNotBlank() }.forEach { item ->
            app.repository.createOrUpdateTask(
                TaskEditorState(
                    uid = IcalMapper.newUid(),
                    collectionId = target.id,
                    summary = item.trim(),
                    parentUid = uid,
                ),
            )
        }
        app.repository.tryPushLocalChanges()
        return id
    }

    /** Creates a note from the template in the first notes collection and returns its id. */
    suspend fun createNoteFrom(app: TaskDavApp, t: Template): Long {
        val target = app.repository.observeCollections().first().firstOrNull { it.supportsVjournal }
            ?: throw IllegalStateException("No notes collection")
        val id = app.repository.createOrUpdateNote(
            id = null,
            uid = IcalMapper.newUid(),
            collectionId = target.id,
            summary = t.title.ifBlank { t.name },
            description = t.description,
            categories = null,
        )
        app.repository.tryPushLocalChanges()
        return id
    }

    /** Opens the event editor of the calendar, pre-filled from the template (starting at the next full hour). */
    fun composeEventFrom(app: TaskDavApp, t: Template) {
        val hour = 60 * 60 * 1000L
        val start = (System.currentTimeMillis() / hour + 1) * hour
        app.offerPendingEventCompose(
            PendingEventCompose(
                title = t.title.ifBlank { t.name },
                description = t.description,
                location = t.location,
                beginMillis = start,
                endMillis = start + t.durationMinutes * 60_000L,
            ),
        )
    }
}
