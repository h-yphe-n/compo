package app.taskdav.domain

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import app.taskdav.calendar.SystemCalendarImport
import app.taskdav.calendar.SystemCalendarMirror
import app.taskdav.calendar.TaskDavCalendarAccount
import app.taskdav.caldav.FriendlyErrors
import app.taskdav.caldav.IcalMapper
import app.taskdav.caldav.SyncEngine
import app.taskdav.caldav.SyncMode
import app.taskdav.data.AccountCredentials
import app.taskdav.data.AccountStore
import app.taskdav.data.CollectionEntity
import app.taskdav.data.EventEntity
import app.taskdav.data.SyncBackend
import app.taskdav.data.TaskDavDatabase
import app.taskdav.data.TaskEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import androidx.room.withTransaction

data class PushOutcome(
    /** True when nothing dirty remains after the attempt. */
    val fullyUploaded: Boolean,
    val message: String,
)

class TaskRepository(
    private val db: TaskDavDatabase,
    private val accountStore: AccountStore,
    private val syncEngine: SyncEngine,
    private val appContext: Context,
    private val systemCalendarMirror: SystemCalendarMirror? = null,
    private val systemCalendarImport: SystemCalendarImport? = null,
) {
    private val localWorkspaceLock = Mutex()

    fun observeCollections(): Flow<List<CollectionEntity>> = db.collections().observeAll()

    /** Global search over tasks, events and notes (title, description, location). */
    suspend fun search(query: String): List<SearchHit> {
        val q = query.trim()
        if (q.length < 2) return emptyList()
        fun hit(vararg fields: String?) = fields.any { it?.contains(q, ignoreCase = true) == true }
        val tasks = db.tasks().getActive()
            .filter { hit(it.summary, it.description) }
            .sortedWith(compareBy({ it.status == "COMPLETED" }, { it.dueMillis ?: Long.MAX_VALUE }))
            .take(40)
            .map { SearchHit(SearchKind.TASK, it.id, it.summary, it.description, it.dueMillis, it.status == "COMPLETED") }
        val now = System.currentTimeMillis()
        val events = db.events().getActive()
            .filter { hit(it.summary, it.description, it.location) }
            .sortedBy { kotlin.math.abs((it.dtStartMillis ?: 0L) - now) }
            .take(40)
            .map { SearchHit(SearchKind.EVENT, it.id, it.summary, it.location ?: it.description, it.dtStartMillis, false) }
        val notes = db.notes().getActive()
            .filter { hit(it.summary, it.description) }
            .take(40)
            .map { SearchHit(SearchKind.NOTE, it.id, it.summary, it.description, null, false) }
        return tasks + events + notes
    }

    fun observeTasks(): Flow<List<TaskEntity>> = db.tasks().observeActive()

    fun observeChildTasks(parentUid: String): Flow<List<TaskEntity>> =
        db.tasks().observeChildren(parentUid)

    fun observeEvents(): Flow<List<EventEntity>> = db.events().observeActive()

    fun observeNotes(): Flow<List<app.taskdav.data.NoteEntity>> = db.notes().observeActive()

    fun observeRecentTasks(limit: Int = 8): Flow<List<TaskEntity>> =
        db.tasks().observeRecent(limit)

    fun observeRecentNotes(limit: Int = 8): Flow<List<app.taskdav.data.NoteEntity>> =
        db.notes().observeRecent(limit)

    fun observeTaskForest(
        collectionFilter: Long?,
        showCompleted: Boolean,
        tagFilter: String? = null,
    ): Flow<List<TaskNode>> {
        return combine(
            db.tasks().observeActive(),
            db.collections().observeAll(),
        ) { tasks, collections ->
            TaskTreeBuilder.buildForest(
                tasks = tasks,
                collections = collections.associateBy { it.id },
                collectionFilter = collectionFilter,
                showCompleted = showCompleted,
                tagFilter = tagFilter,
            )
        }
    }

    suspend fun getTask(id: Long): TaskEntity? = db.tasks().getById(id)

    suspend fun getEventByUid(uid: String): EventEntity? = db.events().getByUid(uid)

    suspend fun getEventById(id: Long): EventEntity? = db.events().getById(id)

    /** Load calendar details for a task that has a link but missing local event row. */
    suspend fun ensureLinkedEvent(taskId: Long): EventEntity? =
        syncEngine.ensureLinkedEventForTask(taskId)

    suspend fun getCollections(): List<CollectionEntity> = db.collections().getAll()

    suspend fun setCollectionEnabled(id: Long, enabled: Boolean) {
        db.collections().setEnabled(id, enabled)
    }

    suspend fun setCollectionColor(id: Long, argb: Int) {
        db.collections().setColor(id, argb)
        (appContext.applicationContext as? app.taskdav.TaskDavApp)?.notifyWidgetsChanged()
    }

    /** Back to the colour the server reports (applied on the next sync). */
    suspend fun resetCollectionColor(id: Long) {
        db.collections().unlockColor(id)
    }

    suspend fun saveAccount(credentials: AccountCredentials) {
        accountStore.saveAccount(credentials)
    }

    fun extraAccounts(): List<AccountCredentials> = accountStore.loadAll().drop(1)

    /**
     * Adds a second (third, …) server account after checking that the login works.
     * Throws if the server is unreachable, the login is wrong, or the server is already configured.
     */
    suspend fun addExtraAccount(credentials: AccountCredentials) {
        val key = credentials.hostKey()
        if (accountStore.loadAll().any { it.hostKey() == key }) {
            throw IllegalStateException("This server is already configured as an account.")
        }
        val created = accountStore.addExtraAccount(credentials)
        try {
            syncEngine.refreshCollectionsFor(created)
        } catch (e: Exception) {
            accountStore.removeExtraAccount(created.accountId)
            throw e
        }
    }

    /** Removes an additional account together with its local copies of calendars, tasks, events and notes. */
    suspend fun removeExtraAccount(accountId: String) {
        if (accountId == app.taskdav.data.DEFAULT_ACCOUNT_ID) return
        for (c in db.collections().getAll().filter { it.accountId == accountId }) {
            db.tasks().deleteAllForCollection(c.id)
            db.events().deleteAllForCollection(c.id)
            db.notes().deleteAllForCollection(c.id)
            db.collections().deleteById(c.id)
        }
        accountStore.removeExtraAccount(accountId)
        (appContext.applicationContext as? app.taskdav.TaskDavApp)?.notifyWidgetsChanged()
        refreshReminders()
    }

    fun accountConfigured(): Boolean = accountStore.isConfigured()

    fun syncBackend() = accountStore.syncBackend()

    fun isCalDavMode(): Boolean = accountStore.isCalDavMode()

    fun setSyncBackend(backend: SyncBackend) {
        accountStore.setSyncBackend(backend)
    }

    fun loadAccount(): AccountCredentials? = accountStore.load()

    fun lastSyncMessage(): String? = accountStore.lastSyncMessage()

    fun lastSyncAt(): Long = accountStore.lastSyncAt()

    /**
     * Ensures a single on-device calendar that accepts tasks, events, and notes.
     * Used when [SyncBackend.LOCAL] is selected.
     */
    suspend fun ensureLocalWorkspace(): Long = localWorkspaceLock.withLock {
        val existing = db.collections().getByHref(LOCAL_COLLECTION_HREF)
        if (existing != null) {
            if (!existing.enabled) {
                db.collections().setEnabled(existing.id, true)
            }
            return@withLock existing.id
        }
        db.collections().upsert(
            CollectionEntity(
                href = LOCAL_COLLECTION_HREF,
                displayName = "On this device",
                colorArgb = 0xFF546E7A.toInt(),
                supportsVtodo = true,
                supportsVevent = true,
                supportsVjournal = true,
                enabled = true,
            ),
        )
    }

    /** Collection that holds events imported from the phone CalendarContract. */
    suspend fun ensurePhoneCalendarCollection(): Long {
        val existing = db.collections().getByHref(PHONE_COLLECTION_HREF)
        if (existing != null) {
            if (!existing.enabled) {
                db.collections().setEnabled(existing.id, true)
            }
            return existing.id
        }
        return db.collections().upsert(
            CollectionEntity(
                href = PHONE_COLLECTION_HREF,
                displayName = "Phone calendar",
                colorArgb = 0xFF1565C0.toInt(),
                supportsVtodo = false,
                supportsVevent = true,
                supportsVjournal = false,
                enabled = true,
            ),
        )
    }

    suspend fun discoverAndSave(): String {
        val result = syncEngine.refreshCollections()
        return "Found ${result.collections.size} collections"
    }

    /** Re-arm the next reminder alarm (and post reminders that just became due). Never throws. */
    suspend fun refreshReminders() {
        try {
            app.taskdav.reminders.ReminderScheduler.processAndReschedule(appContext)
        } catch (_: Exception) {
        }
    }

    suspend fun syncNow(mode: SyncMode = SyncMode.FULL, onlyIfChanged: Boolean = false): String {
        try {
            return syncNowInternal(mode, onlyIfChanged)
        } finally {
            refreshReminders()
        }
    }

    private suspend fun syncNowInternal(mode: SyncMode, onlyIfChanged: Boolean): String {
        val parts = mutableListOf<String>()
        if (isCalDavMode()) {
            parts += syncEngine.syncAll(mode, onlyIfChanged).message
        }
        if (accountStore.phoneCalendarImportEnabled()) {
            val count = importPhoneCalendarEvents()
            parts += "Phone calendar: $count events"
        }
        if (parts.isEmpty()) {
            (appContext.applicationContext as? app.taskdav.TaskDavApp)?.notifyWidgetsChanged()
            return FriendlyErrors.localOnlyNothingToSync()
        }
        val message = parts.joinToString(" · ")
        accountStore.setLastSync(System.currentTimeMillis(), message)
        (appContext.applicationContext as? app.taskdav.TaskDavApp)?.notifyWidgetsChanged()
        return message
    }

    suspend fun pushLocalChanges(): String {
        if (!isCalDavMode()) return FriendlyErrors.localOnlyNothingToSync()
        return syncEngine.syncAll(SyncMode.PUSH_ONLY).message
    }

    /**
     * Best-effort upload after a local edit. Never throws for network errors —
     * local Room rows stay dirty until a later sync succeeds.
     * Returns immediately when local-only or there is no usable network.
     */
    suspend fun tryPushLocalChanges(): PushOutcome {
        if (!isCalDavMode()) {
            return PushOutcome(fullyUploaded = true, message = FriendlyErrors.savedOnDevice())
        }
        if (!hasUsableNetwork()) {
            return PushOutcome(
                fullyUploaded = false,
                message = FriendlyErrors.savedWillSync(),
            )
        }
        return try {
            val result = syncEngine.syncAll(SyncMode.PUSH_ONLY)
            val pending = countPendingUploads()
            PushOutcome(
                fullyUploaded = pending == 0,
                message = when {
                    pending == 0 -> result.message
                    else -> FriendlyErrors.savedWillSync()
                },
            )
        } catch (_: Exception) {
            PushOutcome(
                fullyUploaded = false,
                message = FriendlyErrors.savedWillSync(),
            )
        }
    }

    private fun hasUsableNetwork(): Boolean {
        val cm = appContext.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val network = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(network) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
    }

    companion object {
        const val LOCAL_COLLECTION_HREF = "local://on-device/"
        const val PHONE_COLLECTION_HREF = "local://phone-calendar/"
    }

    suspend fun countPendingUploads(): Int {
        val tasks = db.tasks().getDirty().count { !it.deleted }
        val notes = db.notes().getDirty().count { !it.deleted }
        val events = db.events().getDirty().count { !it.deleted }
        return tasks + notes + events
    }

    suspend fun createOrUpdateTask(state: TaskEditorState): Long {
        require(state.collectionId > 0) { "Pick a task list before saving" }
        val collection = db.collections().getById(state.collectionId)
            ?: throw IllegalStateException("Task list not found")
        require(collection.supportsVtodo) { "Collection “${collection.displayName}” does not support tasks" }

        val existing = state.id?.let { db.tasks().getById(it) }
            ?: db.tasks().getByUid(state.uid)
        val now = System.currentTimeMillis()
        val status = state.status?.takeIf { it.isNotBlank() } ?: "NEEDS-ACTION"
        val percent = state.percentComplete ?: 0
        val priority = state.priority ?: 0
        val completed = status.equals("COMPLETED", ignoreCase = true) || percent >= 100
        val collectionChanged = existing != null && existing.collectionId != state.collectionId
        val entity = TaskEntity(
            id = existing?.id ?: 0,
            uid = existing?.uid ?: state.uid,
            // Moving task lists must not keep the old collection's href/etag
            href = if (collectionChanged) null else existing?.href,
            etag = if (collectionChanged) null else existing?.etag,
            collectionId = state.collectionId,
            summary = state.summary.trim().ifBlank { FriendlyErrors.untitled() },
            description = state.description.trim().ifBlank { null },
            status = status,
            percentComplete = percent,
            priority = priority,
            dtStartMillis = existing?.dtStartMillis,
            dueMillis = state.dueMillis,
            completedMillis = when {
                completed && existing?.completedMillis != null -> existing.completedMillis
                completed -> now
                else -> null
            },
            categories = state.categories?.trim()?.ifBlank { null },
            parentUid = state.parentUid?.takeIf { it.isNotBlank() },
            linkedEventUid = state.linkedEventUid?.takeIf { it.isNotBlank() },
            isCategory = state.isCategory,
            sortOrder = existing?.sortOrder
                ?: nextSortOrder(state.parentUid?.takeIf { it.isNotBlank() }, state.collectionId),
            reminderMinutes = state.reminderMinutes,
            reminderSound = state.reminderSound,
            rrule = state.rrule?.takeIf { it.isNotBlank() && state.dueMillis != null },
            dependsOnUid = existing?.dependsOnUid,
            // Always rebuild ICS from structured fields on next push
            icsRaw = null,
            dirty = true,
            deleted = false,
            updatedAt = now,
        )
        val savedId = if (existing == null) {
            db.tasks().upsert(entity)
        } else {
            db.tasks().upsert(entity.copy(id = existing.id))
            existing.id
        }
        refreshReminders()
        return savedId
    }

    /**
     * Persist order and parent links from the flat task list after drag-and-drop.
     */
    suspend fun persistFlatOrder(flat: List<TaskNode>) {
        db.withTransaction {
            val now = System.currentTimeMillis()
            val counters = mutableMapOf<String?, Int>()
            for (node in flat) {
                val parent = node.task.parentUid
                val order = counters.getOrDefault(parent, 0)
                counters[parent] = order + 1
                val existing = db.tasks().getById(node.task.id) ?: continue
                if (existing.sortOrder != order || existing.parentUid != parent) {
                    db.tasks().update(
                        existing.copy(
                            parentUid = parent,
                            sortOrder = order,
                            icsRaw = null,
                            dirty = true,
                            updatedAt = now,
                        ),
                    )
                }
            }
        }
    }

    private suspend fun nextSortOrder(parentUid: String?, collectionId: Long): Int {
        val siblings = db.tasks().getActive().filter {
            it.collectionId == collectionId && it.parentUid == parentUid
        }
        return (siblings.maxOfOrNull { it.sortOrder } ?: -1) + 1
    }

    suspend fun toggleComplete(taskId: Long) {
        val task = db.tasks().getById(taskId) ?: return
        val completed = TaskTreeBuilder.isCompleted(task)
        val now = System.currentTimeMillis()
        val updated = if (completed) {
            task.copy(
                status = "NEEDS-ACTION",
                percentComplete = 0,
                completedMillis = null,
                dirty = true,
                updatedAt = now,
            )
        } else {
            // Recurring task: jump to the next occurrence instead of closing it
            advanceRecurring(task, now) ?: task.copy(
                status = "COMPLETED",
                percentComplete = 100,
                completedMillis = now,
                dirty = true,
                updatedAt = now,
            )
        }
        db.tasks().update(updated)
        refreshReminders()
        (appContext.applicationContext as? app.taskdav.TaskDavApp)?.notifyWidgetsChanged()
    }

    /**
     * Next state of a recurring task after it was completed, or null when it does not repeat (any more).
     * The due time keeps its local clock time across daylight-saving changes.
     */
    private fun advanceRecurring(task: TaskEntity, now: Long): TaskEntity? {
        val rule = task.rrule?.takeIf { it.isNotBlank() } ?: return null
        val due = task.dueMillis ?: return null
        val remaining = EventRecurrence.afterConsumed(rule) ?: return null
        val engineRule = rule.split(';').filterNot { it.startsWith("COUNT=", ignoreCase = true) }.joinToString(";")
        val next = EventRecurrence.nextOccurrence(engineRule, due, maxOf(due, now)) ?: return null
        val shift = next - due
        return task.copy(
            status = "NEEDS-ACTION",
            percentComplete = 0,
            completedMillis = null,
            dueMillis = next,
            dtStartMillis = task.dtStartMillis?.let { it + shift },
            rrule = remaining,
            icsRaw = null,
            dirty = true,
            updatedAt = now,
        )
    }

    /** Adds a sub-task below [parent] (same list) and returns its id. */
    suspend fun addSubtask(parent: TaskEntity, summary: String): Long {
        val title = summary.trim()
        require(title.isNotEmpty()) { "empty" }
        val id = createOrUpdateTask(
            TaskEditorState(
                uid = IcalMapper.newUid(),
                collectionId = parent.collectionId,
                summary = title,
                parentUid = parent.uid,
            ),
        )
        notifyTaskChange()
        return id
    }

    /** Sets (or clears with null) the task that has to be finished before [taskId]. */
    suspend fun setDependsOn(taskId: Long, dependsOnUid: String?) {
        val task = db.tasks().getById(taskId) ?: return
        if (dependsOnUid == task.uid) return
        db.tasks().update(
            task.copy(
                dependsOnUid = dependsOnUid?.takeIf { it.isNotBlank() },
                icsRaw = null,
                dirty = true,
                updatedAt = System.currentTimeMillis(),
            ),
        )
        notifyTaskChange()
    }

    /** Moves a task below another task, or to the top level with null. */
    suspend fun setParent(taskId: Long, parentUid: String?) {
        val task = db.tasks().getById(taskId) ?: return
        if (parentUid == task.uid) return
        db.tasks().update(
            task.copy(
                parentUid = parentUid?.takeIf { it.isNotBlank() },
                sortOrder = nextSortOrder(parentUid?.takeIf { it.isNotBlank() }, task.collectionId),
                icsRaw = null,
                dirty = true,
                updatedAt = System.currentTimeMillis(),
            ),
        )
        notifyTaskChange()
    }

    private fun notifyTaskChange() {
        (appContext.applicationContext as? app.taskdav.TaskDavApp)?.notifyWidgetsChanged()
    }

    /** Moves the due date (and start date) of a task to a new day, keeping the clock time (09:00 if it had none). */
    suspend fun postponeTask(taskId: Long, option: PostponeOption) {
        val task = db.tasks().getById(taskId) ?: return
        val zone = java.time.ZoneId.systemDefault()
        val today = java.time.LocalDate.now(zone)
        val target = when (option) {
            PostponeOption.TOMORROW -> today.plusDays(1)
            PostponeOption.WEEKEND -> today.with(java.time.temporal.TemporalAdjusters.nextOrSame(java.time.DayOfWeek.SATURDAY))
                .let { if (it == today) it.plusDays(7) else it }
            PostponeOption.NEXT_WEEK -> today.with(java.time.temporal.TemporalAdjusters.next(java.time.DayOfWeek.MONDAY))
        }
        val oldDue = task.dueMillis
        val time = if (oldDue != null) {
            java.time.Instant.ofEpochMilli(oldDue).atZone(zone).toLocalTime()
        } else {
            java.time.LocalTime.of(9, 0)
        }
        val newDue = target.atTime(time).atZone(zone).toInstant().toEpochMilli()
        val shift = oldDue?.let { newDue - it } ?: 0L
        db.tasks().update(
            task.copy(
                dueMillis = newDue,
                dtStartMillis = task.dtStartMillis?.let { it + shift },
                icsRaw = null,
                dirty = true,
                updatedAt = System.currentTimeMillis(),
            ),
        )
        refreshReminders()
        (appContext.applicationContext as? app.taskdav.TaskDavApp)?.notifyWidgetsChanged()
    }

    suspend fun startTask(taskId: Long) {
        val task = db.tasks().getById(taskId) ?: return
        if (task.isCategory) return
        val now = System.currentTimeMillis()
        db.tasks().update(
            task.copy(
                status = "IN-PROCESS",
                percentComplete = if ((task.percentComplete ?: 0) >= 100) 0 else task.percentComplete,
                dtStartMillis = now,
                completedMillis = null,
                dirty = true,
                updatedAt = now,
            ),
        )
    }

    /**
     * Convert a top-level task into a category or the reverse.
     * Subtasks cannot become categories (they have a parent).
     */
    suspend fun setIsCategory(taskId: Long, isCategory: Boolean) {
        val task = db.tasks().getById(taskId) ?: return
        if (!task.parentUid.isNullOrBlank()) return
        if (task.isCategory == isCategory) return
        val now = System.currentTimeMillis()
        db.tasks().update(
            task.copy(
                isCategory = isCategory,
                dueMillis = if (isCategory) null else task.dueMillis,
                priority = if (isCategory) 0 else task.priority,
                linkedEventUid = if (isCategory) null else task.linkedEventUid,
                icsRaw = null,
                dirty = true,
                updatedAt = now,
            ),
        )
    }

    suspend fun endTask(taskId: Long) {
        val task = db.tasks().getById(taskId) ?: return
        if (task.isCategory) return
        val now = System.currentTimeMillis()
        advanceRecurring(task, now)?.let {
            db.tasks().update(it)
            refreshReminders()
            return
        }
        db.tasks().update(
            task.copy(
                status = "COMPLETED",
                percentComplete = 100,
                completedMillis = now,
                dtStartMillis = task.dtStartMillis ?: now,
                dirty = true,
                updatedAt = now,
            ),
        )
    }

    fun observeTask(id: Long): Flow<TaskEntity?> = db.tasks().observeById(id)

    suspend fun deleteTask(taskId: Long) {
        val task = db.tasks().getById(taskId) ?: return
        // Soft-delete children recursively
        val all = db.tasks().getActive()
        val toDelete = mutableListOf(task)
        var i = 0
        while (i < toDelete.size) {
            val uid = toDelete[i].uid
            toDelete += all.filter { it.parentUid == uid && it !in toDelete }
            i++
        }
        val now = System.currentTimeMillis()
        for (t in toDelete) {
            if (t.href.isNullOrBlank()) {
                db.tasks().deleteById(t.id)
            } else {
                db.tasks().update(t.copy(deleted = true, dirty = true, updatedAt = now))
            }
        }
    }

    suspend fun linkEvent(taskId: Long, eventUid: String?) {
        val task = db.tasks().getById(taskId) ?: return
        db.tasks().update(
            task.copy(
                linkedEventUid = eventUid,
                dirty = true,
                updatedAt = System.currentTimeMillis(),
            )
        )
    }

    suspend fun createLinkedEvent(
        taskId: Long,
        collectionId: Long,
        summary: String,
        startMillis: Long,
        endMillis: Long,
        location: String? = null,
    ): String {
        val task = db.tasks().getById(taskId) ?: throw IllegalStateException("Task missing")
        val uid = IcalMapper.newUid()
        val event = EventEntity(
            uid = uid,
            href = null,
            etag = null,
            collectionId = collectionId,
            summary = summary.ifBlank { task.summary },
            description = "Linked from task ${task.uid}",
            location = location?.trim()?.ifBlank { null },
            dtStartMillis = startMillis,
            dtEndMillis = endMillis,
            allDay = false,
            icsRaw = null,
            dirty = true,
            deleted = false,
        )
        db.events().upsert(event)
        val stored = db.events().getByUid(uid) ?: event
        mirrorEvent(stored)
        db.tasks().update(
            task.copy(
                linkedEventUid = uid,
                dirty = true,
                updatedAt = System.currentTimeMillis(),
            )
        )
        return uid
    }

    fun setPhoneCalendarMirrorEnabled(enabled: Boolean) {
        accountStore.setPhoneCalendarMirrorEnabled(enabled)
    }

    fun phoneCalendarMirrorEnabled(): Boolean = accountStore.phoneCalendarMirrorEnabled()

    fun setPhoneCalendarImportEnabled(enabled: Boolean) {
        accountStore.setPhoneCalendarImportEnabled(enabled)
    }

    fun phoneCalendarImportEnabled(): Boolean = accountStore.phoneCalendarImportEnabled()

    fun hasPhoneCalendarPermission(): Boolean =
        systemCalendarMirror?.hasPermission() == true ||
            systemCalendarImport?.hasReadPermission() == true

    fun hasPhoneCalendarReadPermission(): Boolean =
        systemCalendarImport?.hasReadPermission() == true

    /** Push all local events into the phone calendar (after enabling + granting permission). */
    suspend fun backfillPhoneCalendar(): Int = withContext(Dispatchers.IO) {
        publishToPhoneCalendar().published
    }

    data class PublishResult(val published: Int, val message: String)

    /** Ensure TaskDav account + calendar exist, then publish events. */
    suspend fun publishToPhoneCalendar(): PublishResult = withContext(Dispatchers.IO) {
        val mirror = systemCalendarMirror
            ?: return@withContext PublishResult(0, "Phone calendar unavailable.")
        if (!accountStore.phoneCalendarMirrorEnabled()) {
            return@withContext PublishResult(0, "Publishing is off.")
        }
        if (!mirror.hasPermission()) {
            return@withContext PublishResult(0, "Calendar permission required.")
        }
        TaskDavCalendarAccount.ensure(appContext)
        val calId = mirror.ensureCalendarId()
        if (calId == null) {
            return@withContext PublishResult(
                0,
                "Could not create the TaskDav calendar. Try again after reopening the app.",
            )
        }
        var count = 0
        for (event in db.events().getActive()) {
            if (isPhoneImportedCollection(event.collectionId)) continue
            val sysId = runCatching { mirror.upsertEvent(event) }.getOrNull() ?: continue
            if (event.systemEventId != sysId) {
                db.events().update(event.copy(systemEventId = sysId))
            }
            count++
        }
        val status = TaskDavCalendarAccount.status(appContext)
        PublishResult(
            count,
            "Published $count events. ${status.message}",
        )
    }

    fun phoneCalendarPublishStatus(): TaskDavCalendarAccount.Status =
        TaskDavCalendarAccount.status(appContext)

    /** Tear down the published TaskDav calendar account when mirroring is turned off. */
    suspend fun clearPhoneCalendarMirror() = withContext(Dispatchers.IO) {
        for (event in db.events().getActive()) {
            if (event.systemEventId != null) {
                db.events().update(event.copy(systemEventId = null))
            }
        }
        TaskDavCalendarAccount.remove(appContext)
    }

    /**
     * Import events from device calendars into the local "Phone calendar" collection.
     * Skips UIDs already owned by CalDAV / on-device collections to avoid duplicates.
     */
    suspend fun importPhoneCalendarEvents(): Int = withContext(Dispatchers.IO) {
        val importer = systemCalendarImport ?: return@withContext 0
        if (!accountStore.phoneCalendarImportEnabled() || !importer.hasReadPermission()) {
            return@withContext 0
        }
        val collectionId = ensurePhoneCalendarCollection()
        val remote = importer.queryEvents()
        val keepUids = mutableListOf<String>()
        var upserted = 0
        for (sys in remote) {
            keepUids += sys.uid
            val existing = db.events().getByUid(sys.uid)
            if (existing != null && existing.collectionId != collectionId) {
                // Already present from CalDAV or on-device — don't duplicate.
                continue
            }
            if (existing?.dirty == true) {
                // Preserve in-app edits until the user syncs/clears dirty.
                continue
            }
            val entity = EventEntity(
                id = existing?.id ?: 0,
                uid = sys.uid,
                href = null,
                etag = null,
                collectionId = collectionId,
                summary = sys.summary,
                description = sys.description,
                location = sys.location,
                dtStartMillis = sys.dtStartMillis,
                dtEndMillis = sys.dtEndMillis,
                allDay = sys.allDay,
                rrule = sys.rrule,
                systemEventId = sys.systemEventId,
                icsRaw = null,
                dirty = false,
                deleted = false,
                updatedAt = sys.updatedAt,
            )
            if (existing == null) {
                db.events().upsert(entity)
            } else {
                db.events().update(entity.copy(id = existing.id))
            }
            upserted++
        }
        if (keepUids.isEmpty()) {
            db.events().deleteCleanForCollection(collectionId)
        } else {
            db.events().deleteMissingImported(collectionId, keepUids)
        }
        upserted
    }

    /** Remove imported phone events from TaskDav (when import is turned off). */
    suspend fun clearPhoneCalendarImport() = withContext(Dispatchers.IO) {
        val col = db.collections().getByHref(PHONE_COLLECTION_HREF) ?: return@withContext
        db.events().deleteAllForCollection(col.id)
        db.collections().setEnabled(col.id, false)
    }

    private suspend fun isPhoneImportedCollection(collectionId: Long): Boolean {
        val col = db.collections().getById(collectionId) ?: return false
        return col.href.equals(PHONE_COLLECTION_HREF, ignoreCase = true)
    }

    private suspend fun mirrorEvent(event: EventEntity) {
        if (isPhoneImportedCollection(event.collectionId)) {
            writeBackImportedEvent(event)
            return
        }
        val mirror = systemCalendarMirror ?: return
        if (!accountStore.phoneCalendarMirrorEnabled() || !mirror.hasPermission()) return
        val sysId = runCatching { mirror.upsertEvent(event) }.getOrNull() ?: return
        if (event.systemEventId != sysId) {
            db.events().update(event.copy(systemEventId = sysId))
        }
    }

    private suspend fun writeBackImportedEvent(event: EventEntity) {
        val importer = systemCalendarImport ?: return
        val sysId = event.systemEventId ?: return
        val start = event.dtStartMillis ?: return
        val end = event.dtEndMillis ?: (start + 60 * 60 * 1000L)
        importer.updateSystemEvent(
            systemEventId = sysId,
            summary = event.summary,
            description = event.description,
            location = event.location,
            dtStartMillis = start,
            dtEndMillis = end,
            allDay = event.allDay,
            rrule = event.rrule,
        )
    }

    private suspend fun unmirrorEvent(event: EventEntity) {
        if (isPhoneImportedCollection(event.collectionId)) {
            systemCalendarImport?.deleteSystemEvent(event.systemEventId)
            return
        }
        val mirror = systemCalendarMirror ?: return
        if (!mirror.hasPermission()) return
        runCatching {
            if (event.systemEventId != null) mirror.deleteEvent(event.systemEventId)
            else mirror.deleteByUid(event.uid)
        }
    }

    /**
     * Time-zone info for a series: new/edited recurring timed events follow the wall clock of the device
     * (7:00 stays 7:00 in summer and winter, also when the time zone changes); a series with a fixed foreign
     * zone from another client keeps that zone. Non-recurring events need none.
     */
    private fun tzFor(rrule: String?, allDay: Boolean, existing: EventEntity?): Pair<String?, Boolean> {
        if (rrule.isNullOrBlank() || allDay) return null to false
        val keepForeign = existing != null && !existing.floating &&
            !existing.tzid.isNullOrBlank() && !existing.tzid.equals("UTC", true)
        if (keepForeign) return existing?.tzid to false
        return java.time.ZoneId.systemDefault().id to true
    }

    suspend fun updateEvent(
        uid: String,
        summary: String,
        startMillis: Long,
        endMillis: Long,
        location: String?,
        description: String?,
        rrule: String? = null,
        updateRrule: Boolean = false,
        collectionId: Long? = null,
        allDay: Boolean? = null,
        reminderMinutes: Int? = null,
        reminderSound: Boolean = false,
        updateReminder: Boolean = false,
        attendees: String? = null,
        updateAttendees: Boolean = false,
    ) {
        val existing = db.events().getByUid(uid) ?: throw IllegalStateException("Event missing")
        val targetCollectionId = collectionId?.takeIf { it > 0L } ?: existing.collectionId
        val moved = targetCollectionId != existing.collectionId
        val updated = existing.copy(
            collectionId = targetCollectionId,
            summary = summary.trim().ifBlank { existing.summary },
            location = location?.trim()?.ifBlank { null },
            description = description?.trim()?.ifBlank { null },
            dtStartMillis = startMillis,
            dtEndMillis = endMillis,
            allDay = allDay ?: existing.allDay,
            reminderMinutes = if (updateReminder) reminderMinutes else existing.reminderMinutes,
            reminderSound = if (updateReminder) reminderSound else existing.reminderSound,
            attendees = if (updateAttendees) attendees?.trim()?.ifBlank { null } else existing.attendees,
            rrule = if (updateRrule) rrule?.trim()?.ifBlank { null } else existing.rrule,
            tzid = tzFor(if (updateRrule) rrule else existing.rrule, allDay ?: existing.allDay, existing).first,
            floating = tzFor(if (updateRrule) rrule else existing.rrule, allDay ?: existing.allDay, existing).second,
            // Moving calendars forces a fresh upload URL on the next push.
            href = if (moved) null else existing.href,
            etag = if (moved) null else existing.etag,
            icsRaw = null,
            dirty = true,
            updatedAt = System.currentTimeMillis(),
        )
        db.events().update(updated)
        mirrorEvent(updated)
        refreshReminders()
    }

    // ------------------------------------------------------------ single occurrences of a series

    private suspend fun saveSeries(event: EventEntity) {
        val updated = event.copy(icsRaw = null, dirty = true, updatedAt = System.currentTimeMillis())
        db.events().update(updated)
        mirrorEvent(updated)
        refreshReminders()
    }

    /** Changes only the occurrence that originally started at [rid]; the rest of the series stays as it is. */
    suspend fun updateOccurrence(
        uid: String,
        rid: Long,
        summary: String,
        location: String?,
        description: String?,
        startMillis: Long,
        endMillis: Long,
    ) {
        val existing = db.events().getByUid(uid) ?: throw IllegalStateException("Event missing")
        val others = EventExceptions.parseOverrides(existing.overrides).filterNot { it.rid == rid }
        val changed = EventOverride(
            rid = rid,
            summary = summary.trim().ifBlank { existing.summary },
            description = description?.trim()?.ifBlank { null },
            location = location?.trim()?.ifBlank { null },
            startMillis = startMillis,
            endMillis = endMillis,
        )
        saveSeries(
            existing.copy(
                overrides = EventExceptions.encodeOverrides(others + changed),
                exdates = EventExceptions.encodeExdates(EventExceptions.parseExdates(existing.exdates) - rid),
            ),
        )
    }

    /** Cancels only the occurrence that originally started at [rid] (EXDATE). */
    suspend fun deleteOccurrence(uid: String, rid: Long) {
        val existing = db.events().getByUid(uid) ?: return
        saveSeries(
            existing.copy(
                exdates = EventExceptions.encodeExdates(EventExceptions.parseExdates(existing.exdates) + rid),
                overrides = EventExceptions.encodeOverrides(
                    EventExceptions.parseOverrides(existing.overrides).filterNot { it.rid == rid },
                ),
            ),
        )
    }

    /** Ends the series before the occurrence at [rid]; deletes it entirely when [rid] is its first occurrence. */
    suspend fun deleteThisAndFollowing(uid: String, rid: Long) {
        val existing = db.events().getByUid(uid) ?: return
        val start = existing.dtStartMillis
        val rule = existing.rrule
        if (start == null || rule.isNullOrBlank() || rid <= start) {
            deleteEvent(existing.id)
            return
        }
        saveSeries(truncatedBefore(existing, rid))
    }

    private fun truncatedBefore(existing: EventEntity, rid: Long): EventEntity = existing.copy(
        rrule = EventExceptions.endBefore(existing.rrule.orEmpty(), rid, existing.allDay),
        exdates = EventExceptions.encodeExdates(EventExceptions.parseExdates(existing.exdates).filter { it < rid }),
        overrides = EventExceptions.encodeOverrides(EventExceptions.parseOverrides(existing.overrides).filter { it.rid < rid }),
    )

    /**
     * "This and following": the existing series ends before [rid] and a new series, with the edited content,
     * starts at [startMillis]. [rrule] null keeps the old rule. Returns the uid of the new series.
     */
    suspend fun splitSeries(
        uid: String,
        rid: Long,
        summary: String,
        startMillis: Long,
        endMillis: Long,
        location: String?,
        description: String?,
        rrule: String?,
        collectionId: Long,
        allDay: Boolean,
        reminderMinutes: Int?,
        reminderSound: Boolean,
        attendees: String?,
    ): String {
        val existing = db.events().getByUid(uid) ?: throw IllegalStateException("Event missing")
        val oldRule = existing.rrule.orEmpty()
        val seed = existing.dtStartMillis ?: rid
        // COUNT rules: the new part only gets the occurrences that were still left
        var newRule = rrule?.trim()?.ifBlank { null } ?: oldRule
        if (rrule.isNullOrBlank()) {
            val total = EventExceptions.countOf(oldRule)
            if (total != null) {
                val seedZone = EventRecurrence.zoneFor(existing.tzid)
                val target = if (existing.floating) java.time.ZoneId.systemDefault() else seedZone
                val before = EventRecurrence.occurrences(
                    oldRule.split(';').filterNot { it.startsWith("COUNT=", true) }.joinToString(";"),
                    seed, existing.allDay, seedZone, target, seed, rid - 1,
                ).count { it < rid }
                newRule = EventExceptions.withCount(oldRule, (total - before).coerceAtLeast(1))
            }
        }
        val uidNew = createEvent(
            collectionId = collectionId,
            summary = summary,
            startMillis = startMillis,
            endMillis = endMillis,
            location = location,
            description = description,
            rrule = newRule,
            allDay = allDay,
            reminderMinutes = reminderMinutes,
            reminderSound = reminderSound,
            attendees = attendees,
        )
        // Exceptions of the later part move along, as long as the start time of the series did not change
        if (startMillis == rid) {
            val created = db.events().getByUid(uidNew)
            if (created != null) {
                db.events().update(
                    created.copy(
                        exdates = EventExceptions.encodeExdates(EventExceptions.parseExdates(existing.exdates).filter { it >= rid }),
                        overrides = EventExceptions.encodeOverrides(EventExceptions.parseOverrides(existing.overrides).filter { it.rid >= rid }),
                    ),
                )
            }
        }
        saveSeries(truncatedBefore(existing, rid))
        return uidNew
    }

    suspend fun createEvent(
        collectionId: Long,
        summary: String,
        startMillis: Long,
        endMillis: Long,
        location: String? = null,
        description: String? = null,
        rrule: String? = null,
        allDay: Boolean = false,
        reminderMinutes: Int? = null,
        reminderSound: Boolean = false,
        attendees: String? = null,
    ): String {
        val uid = IcalMapper.newUid()
        val entity = EventEntity(
            uid = uid,
            href = null,
            etag = null,
            collectionId = collectionId,
            summary = summary.trim().ifBlank { FriendlyErrors.untitled() },
            description = description?.trim()?.ifBlank { null },
            location = location?.trim()?.ifBlank { null },
            dtStartMillis = startMillis,
            dtEndMillis = endMillis,
            allDay = allDay,
            rrule = rrule?.trim()?.ifBlank { null },
            tzid = tzFor(rrule, allDay, null).first,
            floating = tzFor(rrule, allDay, null).second,
            reminderMinutes = reminderMinutes,
            reminderSound = reminderSound,
            attendees = attendees?.trim()?.ifBlank { null },
            icsRaw = null,
            dirty = true,
            deleted = false,
        )
        val id = db.events().upsert(entity)
        val stored = entity.copy(id = id)
        mirrorEvent(stored)
        refreshReminders()
        return uid
    }

    suspend fun deleteEvent(eventId: Long) {
        val event = db.events().getById(eventId) ?: return
        unmirrorEvent(event)
        // Unlink tasks that pointed at this event
        val linked = db.tasks().getActive().filter {
            it.linkedEventUid.equals(event.uid, ignoreCase = true)
        }
        val now = System.currentTimeMillis()
        for (task in linked) {
            db.tasks().update(
                task.copy(linkedEventUid = null, dirty = true, updatedAt = now),
            )
        }
        if (event.href.isNullOrBlank()) {
            db.events().deleteById(event.id)
        } else {
            db.events().update(
                event.copy(deleted = true, dirty = true, updatedAt = now, systemEventId = null),
            )
        }
    }

    suspend fun getNote(id: Long) = db.notes().getById(id)

    suspend fun createOrUpdateNote(
        id: Long?,
        uid: String,
        collectionId: Long,
        summary: String,
        description: String,
        categories: String?,
    ): Long {
        val existing = id?.let { db.notes().getById(it) }
            ?: db.notes().getByUid(uid)
        val now = System.currentTimeMillis()
        val collectionChanged = existing != null && existing.collectionId != collectionId
        if (collectionChanged && existing != null && !existing.href.isNullOrBlank()) {
            // Leave a tombstone so the next sync deletes the copy in the old collection.
            db.notes().upsert(
                existing.copy(
                    id = 0,
                    uid = "${existing.uid}#moved-$now",
                    deleted = true,
                    dirty = true,
                    updatedAt = now,
                ),
            )
        }
        val newSummary = summary.trim().ifBlank { FriendlyErrors.untitled() }
        val newDescription = description.trim().ifBlank { null }
        val newCategories = categories?.trim()?.ifBlank { null }
        val newUid = existing?.uid ?: uid
        val entity = app.taskdav.data.NoteEntity(
            id = existing?.id ?: 0,
            uid = newUid,
            href = if (collectionChanged) null else existing?.href,
            etag = if (collectionChanged) null else existing?.etag,
            collectionId = collectionId,
            summary = newSummary,
            description = newDescription,
            dtStartMillis = existing?.dtStartMillis ?: now,
            categories = newCategories,
            // Rebuild ICS from current fields, keeping server extension properties (favorite flag)
            icsRaw = existing?.icsRaw?.let { oldIcs ->
                app.taskdav.caldav.IcalMapper.buildNoteIcs(
                    uid = newUid,
                    summary = newSummary,
                    description = newDescription,
                    dtStartMillis = null,
                    categories = newCategories,
                    preserveFromIcs = oldIcs,
                )
            },
            dirty = true,
            deleted = false,
            updatedAt = now,
        )
        return if (existing == null) {
            db.notes().upsert(entity)
        } else {
            db.notes().update(entity.copy(id = existing.id))
            existing.id
        }
    }

    suspend fun deleteNote(noteId: Long) {
        val note = db.notes().getById(noteId) ?: return
        if (note.href.isNullOrBlank()) {
            db.notes().deleteById(note.id)
        } else {
            db.notes().update(
                note.copy(deleted = true, dirty = true, updatedAt = System.currentTimeMillis()),
            )
        }
    }

    /**
     * Turns a note into a task or an event (same title, text and tag) and removes the note.
     * [noteId] may be null for a note that was never saved.
     */
    suspend fun convertNote(
        noteId: Long?,
        summary: String,
        description: String,
        categories: String?,
        noteCollectionId: Long,
        toEvent: Boolean,
    ) {
        val accountId = db.collections().getById(noteCollectionId)?.accountId
        if (toEvent) {
            val cols = db.collections().getEnabled()
                .filter { it.supportsVevent && !it.href.startsWith(PHONE_COLLECTION_HREF) }
            val col = cols.firstOrNull { it.accountId == accountId } ?: cols.firstOrNull()
                ?: throw IllegalStateException("No calendar available for events")
            val hour = 60 * 60 * 1000L
            val start = (System.currentTimeMillis() / hour + 1) * hour
            val text = buildString {
                append(description.trim())
                val tag = parseCategoriesForConvert(categories)
                if (tag.isNotEmpty()) {
                    if (isNotEmpty()) append("\n\n")
                    append(tag.joinToString(" ") { "#$it" })
                }
            }
            createEvent(
                collectionId = col.id,
                summary = summary,
                startMillis = start,
                endMillis = start + hour,
                description = text.ifBlank { null },
            )
        } else {
            val cols = db.collections().getEnabledTodoCollections()
                .filter { !it.href.startsWith(PHONE_COLLECTION_HREF) }
            val col = cols.firstOrNull { it.accountId == accountId } ?: cols.firstOrNull()
                ?: throw IllegalStateException("No task list available for tasks")
            createOrUpdateTask(
                TaskEditorState(
                    uid = IcalMapper.newUid(),
                    collectionId = col.id,
                    summary = summary,
                    description = description,
                    categories = categories,
                ),
            )
        }
        if (noteId != null) deleteNote(noteId)
    }

    private fun parseCategoriesForConvert(raw: String?): List<String> =
        raw?.split(',')?.map { it.trim() }?.filter { it.isNotEmpty() }.orEmpty()
}

/** Quick "move to" choices for the swipe action in the task list. */
enum class PostponeOption { TOMORROW, WEEKEND, NEXT_WEEK }

enum class SearchKind { TASK, EVENT, NOTE }

data class SearchHit(
    val kind: SearchKind,
    val id: Long,
    val title: String,
    val detail: String?,
    val atMillis: Long?,
    val done: Boolean,
)
