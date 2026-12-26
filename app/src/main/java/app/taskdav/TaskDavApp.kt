package app.taskdav

import android.app.Application
import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import app.taskdav.calendar.CalendarIntentHandler
import app.taskdav.calendar.PendingEventCompose
import app.taskdav.calendar.SystemCalendarImport
import app.taskdav.calendar.SystemCalendarMirror
import app.taskdav.caldav.SyncEngine
import app.taskdav.data.AccountStore
import app.taskdav.data.AppearanceStore
import app.taskdav.data.LocaleHelper
import app.taskdav.data.OnboardingStore
import app.taskdav.data.SyncBackend
import app.taskdav.data.TaskDavDatabase
import app.taskdav.domain.HolidayDates
import app.taskdav.domain.TaskRepository
import app.taskdav.sync.CalDavSyncWorker
import app.taskdav.sync.PhoneCalendarImportWorker
import app.taskdav.widget.WidgetIntents
import app.taskdav.widget.WidgetUpdater
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class WidgetNavigation(
    val tab: String,
    val taskId: Long? = null,
    val noteId: Long? = null,
    val newKind: String? = null,
)

class TaskDavApp : Application() {
    lateinit var database: TaskDavDatabase
        private set
    lateinit var accountStore: AccountStore
        private set
    lateinit var appearanceStore: AppearanceStore
        private set
    lateinit var onboardingStore: OnboardingStore
        private set
    lateinit var repository: TaskRepository
        private set
    lateinit var systemCalendarMirror: SystemCalendarMirror
        private set
    lateinit var systemCalendarImport: SystemCalendarImport
        private set

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var networkCallback: ConnectivityManager.NetworkCallback? = null

    private val _syncBackend = MutableStateFlow(SyncBackend.LOCAL)
    val syncBackend: StateFlow<SyncBackend> = _syncBackend.asStateFlow()

    private val _isOnline = MutableStateFlow(false)
    val isOnline: StateFlow<Boolean> = _isOnline.asStateFlow()

    /** null = unknown/not checked yet, true = CalDAV server answered, false = unreachable. */
    private val _serverReachable = MutableStateFlow<Boolean?>(null)
    val serverReachable: StateFlow<Boolean?> = _serverReachable.asStateFlow()

    private val reachabilityClient by lazy {
        okhttp3.OkHttpClient.Builder()
            .followRedirects(false)
            .connectTimeout(5, java.util.concurrent.TimeUnit.SECONDS)
            .readTimeout(5, java.util.concurrent.TimeUnit.SECONDS)
            .build()
    }

    fun markServerUnreachable() { _serverReachable.value = false }

    /** Light-weight check: any HTTP answer from the server (even 401) means it is reachable. No credentials are sent. */
    suspend fun checkServerReachable() {
        val creds = accountStore.load()
        if (!accountStore.isCalDavMode() || creds == null) {
            _serverReachable.value = null
            return
        }
        _serverReachable.value = withContext(Dispatchers.IO) {
            try {
                val request = okhttp3.Request.Builder().url(creds.baseUrl).method("OPTIONS", null).build()
                reachabilityClient.newCall(request).execute().use { true }
            } catch (_: Exception) {
                false
            }
        }
    }

    private val _pendingEventCompose = MutableSharedFlow<PendingEventCompose>(
        replay = 0,
        extraBufferCapacity = 8,
    )
    val pendingEventCompose: SharedFlow<PendingEventCompose> = _pendingEventCompose.asSharedFlow()

    @Volatile
    private var stickyPendingEvent: PendingEventCompose? = null

    private val _navigateToCalendar = MutableSharedFlow<Unit>(extraBufferCapacity = 8)
    val navigateToCalendar: SharedFlow<Unit> = _navigateToCalendar.asSharedFlow()

    /** A day (start-of-day millis) the calendar should jump to, set by global search. */
    val calendarJumpDay = MutableStateFlow<Long?>(null)

    private val _widgetNavigation = MutableSharedFlow<WidgetNavigation>(extraBufferCapacity = 8)
    val widgetNavigation: SharedFlow<WidgetNavigation> = _widgetNavigation.asSharedFlow()

    private val _phoneCalendarMirror = MutableStateFlow(false)
    val phoneCalendarMirror: StateFlow<Boolean> = _phoneCalendarMirror.asStateFlow()

    private val _phoneCalendarImport = MutableStateFlow(false)
    val phoneCalendarImport: StateFlow<Boolean> = _phoneCalendarImport.asStateFlow()

    fun notifySyncBackendChanged() {
        _syncBackend.value = accountStore.syncBackend()
    }

    fun notifyPhoneCalendarMirrorChanged() {
        _phoneCalendarMirror.value = accountStore.phoneCalendarMirrorEnabled()
    }

    fun notifyPhoneCalendarImportChanged() {
        _phoneCalendarImport.value = accountStore.phoneCalendarImportEnabled()
        if (accountStore.phoneCalendarImportEnabled()) {
            PhoneCalendarImportWorker.enqueuePeriodic(this)
            PhoneCalendarImportWorker.enqueueNow(this)
        } else {
            PhoneCalendarImportWorker.cancelAll(this)
        }
    }

    /** Birthdays and URL subscriptions: each refreshes itself at most once a day. */
    suspend fun refreshFeeds() {
        runCatching { app.taskdav.domain.HolidayService.renameAll(this) }
        app.taskdav.domain.BirthdayService.refreshIfDue(this)
        app.taskdav.domain.SubscriptionService.refreshIfDue(this)
    }

    fun notifyWidgetsChanged() {
        WidgetUpdater.updateAll(this)
    }

    fun offerPendingEventCompose(pending: PendingEventCompose) {
        stickyPendingEvent = pending
        _pendingEventCompose.tryEmit(pending)
    }

    /** Consume a sticky pending compose once (for ViewModels that start after the intent). */
    fun takeStickyPendingEvent(): PendingEventCompose? {
        val value = stickyPendingEvent
        stickyPendingEvent = null
        return value
    }

    fun consumeCalendarIntent(intent: Intent?): Boolean {
        val pending = CalendarIntentHandler.fromIntent(contentResolver, intent) ?: return false
        offerPendingEventCompose(pending)
        _navigateToCalendar.tryEmit(Unit)
        return true
    }

    /** Text shared from another app, waiting for the user to pick what it becomes. */
    val pendingShare = kotlinx.coroutines.flow.MutableStateFlow<app.taskdav.domain.SharedText?>(null)

    /** Set by the navigation widget's first button: show the quick add dialog. */
    val showQuickAdd = kotlinx.coroutines.flow.MutableStateFlow(false)

    fun consumeQuickAddIntent(intent: Intent?) {
        if (intent?.getBooleanExtra(WidgetIntents.EXTRA_QUICK_ADD, false) == true) {
            showQuickAdd.value = true
            intent.removeExtra(WidgetIntents.EXTRA_QUICK_ADD)
        }
    }

    /** Reads text sent via the share sheet or "process text"; returns true when there was some. */
    fun consumeShareIntent(intent: Intent?): Boolean {
        val i = intent ?: return false
        val text = when (i.action) {
            Intent.ACTION_SEND -> i.getStringExtra(Intent.EXTRA_TEXT)
            Intent.ACTION_PROCESS_TEXT -> i.getCharSequenceExtra(Intent.EXTRA_PROCESS_TEXT)?.toString()
            else -> null
        }?.trim().orEmpty()
        if (text.isEmpty()) return false
        pendingShare.value = app.taskdav.domain.SharedText.from(i.getStringExtra(Intent.EXTRA_SUBJECT), text)
        return true
    }

    /** Parse widget extras without enqueueing (cold start). */
    fun parseWidgetIntent(intent: Intent?): WidgetNavigation? {
        val tab = intent?.getStringExtra(WidgetIntents.EXTRA_NAV_TAB) ?: return null
        val taskId = intent.getLongExtra(WidgetIntents.EXTRA_TASK_ID, -1L).takeIf { it >= 0 }
        val noteId = intent.getLongExtra(WidgetIntents.EXTRA_NOTE_ID, -1L).takeIf { it >= 0 }
        val newKind = intent.getStringExtra(WidgetIntents.EXTRA_NEW_KIND)
        return WidgetNavigation(tab = tab, taskId = taskId, noteId = noteId, newKind = newKind)
    }

    /** Enqueue widget navigation for an already-running activity (warm start). */
    fun offerWidgetNavigation(nav: WidgetNavigation) {
        _widgetNavigation.tryEmit(nav)
    }

    override fun onCreate() {
        super.onCreate()
        LocaleHelper.applyStored(this)
        // Dates, weekday names and plain-language errors read Locale.getDefault(): keep it on the app language
        java.util.Locale.setDefault(LocaleHelper.localeOf(this))
        app.taskdav.caldav.SyncLog.init(this)
        database = TaskDavDatabase.get(this)
        accountStore = AccountStore(this)
        appearanceStore = AppearanceStore(this)
        onboardingStore = OnboardingStore(this)
        systemCalendarMirror = SystemCalendarMirror(this)
        systemCalendarImport = SystemCalendarImport(this)
        val syncEngine = SyncEngine(database, accountStore)
        repository = TaskRepository(
            database,
            accountStore,
            syncEngine,
            this,
            systemCalendarMirror,
            systemCalendarImport,
        )
        _syncBackend.value = accountStore.syncBackend()
        _phoneCalendarMirror.value = accountStore.phoneCalendarMirrorEnabled()
        _phoneCalendarImport.value = accountStore.phoneCalendarImportEnabled()
        appScope.launch { onboardingStore.migrateIfNeeded(database) }
        when (accountStore.syncBackend()) {
            SyncBackend.LOCAL -> {
                CalDavSyncWorker.cancelAll(this)
                appScope.launch { repository.ensureLocalWorkspace() }
            }
            SyncBackend.CALDAV -> {
                if (accountStore.isConfigured()) {
                    CalDavSyncWorker.enqueuePeriodic(this)
                    CalDavSyncWorker.enqueueNow(this)
                }
            }
        }
        if (accountStore.phoneCalendarImportEnabled()) {
            PhoneCalendarImportWorker.enqueuePeriodic(this)
            PhoneCalendarImportWorker.enqueueNow(this)
        }
        registerWidgetRefreshOnScreenOn()
        app.taskdav.reminders.ReminderScheduler.ensureChannels(this)
        appScope.launch { HolidayDates.reload(database) }
        appScope.launch { repository.refreshReminders() }
        appScope.launch { runCatching { refreshFeeds() } }
        appScope.launch { runCatching { app.taskdav.sync.AutoBackup.ensure(this@TaskDavApp) } }
        registerReconnectSync()
        observeSeedForWidgets()
    }

    private fun observeSeedForWidgets() {
        appScope.launch {
            appearanceStore.seedColorArgb
                .distinctUntilChanged()
                .collect {
                    WidgetUpdater.updateAllNow(this@TaskDavApp)
                }
        }
    }

    /** When connectivity returns, push any dirty local edits and pull updates. */
    /**
     * Rebuild the widgets whenever the screen turns on / the phone is unlocked, so every list starts at the top
     * with the nearest entries (and finished entries drop out). Best effort while the app process is alive.
     */
    private fun registerWidgetRefreshOnScreenOn() {
        var last = 0L
        val receiver = object : android.content.BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                val now = System.currentTimeMillis()
                if (now - last < 3_000L) return
                last = now
                notifyWidgetsChanged()
            }
        }
        val filter = android.content.IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_USER_PRESENT)
        }
        androidx.core.content.ContextCompat.registerReceiver(
            this, receiver, filter, androidx.core.content.ContextCompat.RECEIVER_NOT_EXPORTED,
        )
    }

    private fun registerReconnectSync() {
        val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        fun refreshOnline(caps: NetworkCapabilities? = cm.getNetworkCapabilities(cm.activeNetwork)) {
            _isOnline.value = caps != null &&
                caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        }
        refreshOnline()
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                refreshOnline(cm.getNetworkCapabilities(network))
                if (accountStore.isCalDavMode() && accountStore.isConfigured()) {
                    CalDavSyncWorker.enqueueNow(this@TaskDavApp)
                }
            }

            override fun onLost(network: Network) {
                // Default network may have switched; re-check active.
                refreshOnline()
            }

            override fun onCapabilitiesChanged(
                network: Network,
                networkCapabilities: NetworkCapabilities,
            ) {
                refreshOnline(networkCapabilities)
            }

            override fun onUnavailable() {
                _isOnline.value = false
            }
        }
        networkCallback = callback
        // Default-network callback reliably reports the network apps actually use.
        runCatching { cm.registerDefaultNetworkCallback(callback) }
            .onFailure {
                runCatching {
                    cm.registerNetworkCallback(
                        NetworkRequest.Builder()
                            .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                            .build(),
                        callback,
                    )
                }
            }
    }
}
