package app.taskdav.domain

import app.taskdav.TaskDavApp
import app.taskdav.caldav.IcalMapper
import kotlinx.coroutines.flow.first

/**
 * Creates items in the default (or first suitable) list. Shared by quick capture and sharing into the app.
 * Throws [IllegalStateException] when no suitable list exists.
 */
object QuickCreate {
    suspend fun task(app: TaskDavApp, title: String, description: String = "", dueMillis: Long? = null): Long {
        val collections = app.repository.observeCollections().first()
        val defaultHref = app.appearanceStore.defaultTaskListHref.first()
        val targets = collections.forTasks()
        val target = targets.firstOrNull { it.href == defaultHref } ?: targets.firstOrNull()
            ?: throw IllegalStateException("No task list")
        val id = app.repository.createOrUpdateTask(
            TaskEditorState(
                uid = IcalMapper.newUid(),
                collectionId = target.id,
                summary = title.trim(),
                description = description,
                dueMillis = dueMillis,
            ),
        )
        app.repository.tryPushLocalChanges()
        return id
    }

    suspend fun note(app: TaskDavApp, title: String, description: String = ""): Long {
        val target = app.repository.observeCollections().first().firstOrNull { it.supportsVjournal }
            ?: throw IllegalStateException("No notes collection")
        val id = app.repository.createOrUpdateNote(
            id = null,
            uid = IcalMapper.newUid(),
            collectionId = target.id,
            summary = title.trim(),
            description = description,
            categories = null,
        )
        app.repository.tryPushLocalChanges()
        return id
    }

    suspend fun event(
        app: TaskDavApp,
        title: String,
        startMillis: Long,
        endMillis: Long,
        description: String = "",
    ): String {
        val collections = app.repository.observeCollections().first()
        val defaultHref = app.appearanceStore.defaultCalendarHref.first()
        val targets = collections.forEvents()
        val target = targets.firstOrNull { it.href == defaultHref } ?: targets.firstOrNull()
            ?: throw IllegalStateException("No calendar")
        val uid = app.repository.createEvent(
            collectionId = target.id,
            summary = title.trim(),
            startMillis = startMillis,
            endMillis = endMillis,
            description = description.ifBlank { null },
        )
        app.repository.tryPushLocalChanges()
        return uid
    }
}
