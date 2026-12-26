package app.taskdav

import android.content.Intent
import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.compose.BackHandler
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Event
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Event
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import app.taskdav.ui.common.LocalHomeBackEnabled
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.runtime.CompositionLocalProvider
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import app.taskdav.R
import app.taskdav.data.LanguagePreference
import app.taskdav.data.LocaleHelper
import app.taskdav.domain.HolidayService
import app.taskdav.data.SyncBackend
import app.taskdav.sync.CalDavSyncWorker
import app.taskdav.calendar.PendingEventCompose
import androidx.compose.ui.platform.LocalContext
import app.taskdav.ui.share.QuickAddDialog
import app.taskdav.ui.share.ShareDialog
import app.taskdav.domain.SharedText
import app.taskdav.domain.QuickCreate
import android.widget.Toast
import app.taskdav.ui.calendar.CalendarScreen
import app.taskdav.ui.calendar.CalendarViewModel
import app.taskdav.ui.common.BottomEdgeFade
import app.taskdav.ui.common.ProvideAppLocale
import app.taskdav.ui.common.SyncBadgeClearance
import app.taskdav.ui.editor.EditorScreen
import app.taskdav.ui.editor.EditorViewModel
import app.taskdav.ui.home.HomeScreen
import app.taskdav.ui.home.HomeViewModel
import app.taskdav.ui.notes.NoteEditorScreen
import app.taskdav.ui.notes.NoteEditorViewModel
import app.taskdav.ui.notes.NotesScreen
import app.taskdav.ui.notes.NotesViewModel
import app.taskdav.ui.setup.SetupWizardScreen
import app.taskdav.domain.SearchKind
import app.taskdav.ui.search.SearchScreen
import app.taskdav.ui.settings.AccountSettingsScreen
import app.taskdav.ui.settings.AppearanceSettingsScreen
import app.taskdav.ui.settings.CalendarSourcesScreen
import app.taskdav.ui.settings.BackupScreen
import app.taskdav.ui.settings.SyncLogScreen
import app.taskdav.ui.settings.CollectionsSettingsScreen
import app.taskdav.ui.settings.DefaultsSettingsScreen
import app.taskdav.ui.settings.TemplatesScreen
import app.taskdav.ui.settings.CreditsSettingsScreen
import app.taskdav.ui.settings.ExportSettingsScreen
import app.taskdav.ui.settings.HolidaySettingsScreen
import app.taskdav.ui.settings.PrivacySettingsScreen
import app.taskdav.ui.settings.SettingsHubScreen
import app.taskdav.ui.setup.SetupViewModel
import app.taskdav.ui.task.TaskDetailScreen
import app.taskdav.ui.task.TaskDetailViewModel
import app.taskdav.ui.tasks.TasksScreen
import app.taskdav.ui.tasks.TasksViewModel
import app.taskdav.ui.theme.TaskDavRadii
import app.taskdav.ui.theme.TaskDavTheme
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch

class MainActivity : AppCompatActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val app = application as TaskDavApp
        val fromCalendarIntent = app.consumeCalendarIntent(intent)
        if (savedInstanceState == null) {
            app.consumeShareIntent(intent)
            app.consumeQuickAddIntent(intent)
        }
        val widgetNav = app.parseWidgetIntent(intent)
        setContent {
            var language by remember { mutableStateOf(LocaleHelper.current(app)) }
            ProvideAppLocale(language = language) {
                TaskDavTheme {
                    TaskDavNav(
                        app = app,
                        preferCalendarTab = fromCalendarIntent,
                        initialWidgetNav = widgetNav,
                        language = language,
                        onLanguageChange = { pref ->
                            language = pref
                            LocaleHelper.persist(app, pref)
                            java.util.Locale.setDefault(LocaleHelper.localeOf(app))
                            app.notifyWidgetsChanged()
                            lifecycleScope.launch {
                                runCatching { HolidayService.renameAll(app) }
                            }
                        },
                    )
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        val app = application as TaskDavApp
        app.consumeCalendarIntent(intent)
        app.consumeShareIntent(intent)
        app.consumeQuickAddIntent(intent)
        app.parseWidgetIntent(intent)?.let { app.offerWidgetNavigation(it) }
    }
}

@Composable
private fun TaskDavNav(
    app: TaskDavApp,
    preferCalendarTab: Boolean = false,
    initialWidgetNav: WidgetNavigation? = null,
    language: LanguagePreference,
    onLanguageChange: (LanguagePreference) -> Unit,
) {
    val onboardingDone by app.onboardingStore.completed.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()

    when (onboardingDone) {
        null -> {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(MaterialTheme.colorScheme.background),
            )
        }
        false -> {
            val wizardVm: SetupViewModel = viewModel(
                factory = SetupViewModel.Factory(app, app.repository),
            )
            SetupWizardScreen(
                viewModel = wizardVm,
                language = language,
                onLanguageChange = onLanguageChange,
                onFinished = {
                    scope.launch {
                        if (app.repository.syncBackend() == SyncBackend.LOCAL) {
                            app.repository.ensureLocalWorkspace()
                            app.notifySyncBackendChanged()
                        }
                        app.onboardingStore.setCompleted(true)
                    }
                },
            )
        }
        true -> {
            TaskDavMainNav(
                app = app,
                preferCalendarTab = preferCalendarTab,
                initialWidgetNav = initialWidgetNav,
                language = language,
                onLanguageChange = onLanguageChange,
            )
        }
    }
}

@Composable
private fun TaskDavMainNav(
    app: TaskDavApp,
    preferCalendarTab: Boolean = false,
    initialWidgetNav: WidgetNavigation? = null,
    language: LanguagePreference,
    onLanguageChange: (LanguagePreference) -> Unit,
) {
    val navController = rememberNavController()
    val configured = app.repository.syncBackend() == SyncBackend.LOCAL ||
        app.repository.accountConfigured()
    val start = if (configured) "home" else "settings/account"
    val initialTab = when {
        preferCalendarTab && configured -> "calendar"
        initialWidgetNav != null && configured -> initialWidgetNav.tab
        else -> "home"
    }
    // Tab switches stay in local state so HomeScaffold is never remounted (no blank flash).
    var homeTab by rememberSaveable { mutableStateOf(initialTab) }

    fun goHome(tab: String = homeTab) {
        homeTab = tab
        if (!navController.popBackStack("home", inclusive = false)) {
            navController.navigate("home") {
                launchSingleTop = true
            }
        }
    }

    LaunchedEffect(Unit) {
        app.navigateToCalendar.collect {
            goHome("calendar")
        }
    }

    LaunchedEffect(Unit) {
        fun applyWidgetNav(nav: WidgetNavigation) {
            goHome(nav.tab)
            when {
                nav.taskId != null -> navController.navigate("task/${nav.taskId}")
                nav.noteId != null -> navController.navigate("noteEditor?noteId=${nav.noteId}")
                nav.newKind == "task" -> navController.navigate("editor?taskId=-1")
                nav.newKind == "note" -> navController.navigate("noteEditor?noteId=-1")
                nav.newKind == "event" -> {
                    val hour = 60 * 60 * 1000L
                    val start = (System.currentTimeMillis() / hour + 1) * hour
                    app.offerPendingEventCompose(
                        PendingEventCompose(beginMillis = start, endMillis = start + hour),
                    )
                }
            }
        }
        if (initialWidgetNav?.taskId != null || initialWidgetNav?.noteId != null ||
            initialWidgetNav?.newKind != null
        ) {
            applyWidgetNav(initialWidgetNav)
        }
        app.widgetNavigation.collect { applyWidgetNav(it) }
    }

    // Text shared from another app: ask whether it becomes a note, task or event
    val shared by app.pendingShare.collectAsStateWithLifecycle()
    val shareScope = rememberCoroutineScope()
    val shareContext = LocalContext.current
    fun handleShare(s: SharedText, kind: String) {
        app.pendingShare.value = null
        if (kind == "event") {
            val hour = 60 * 60 * 1000L
            val begin = (System.currentTimeMillis() / hour + 1) * hour
            app.offerPendingEventCompose(
                PendingEventCompose(title = s.title, description = s.body, beginMillis = begin, endMillis = begin + hour),
            )
            goHome("calendar")
            return
        }
        shareScope.launch {
            try {
                if (kind == "note") {
                    val id = QuickCreate.note(app, s.title, s.body)
                    navController.navigate("noteEditor?noteId=$id")
                } else {
                    val id = QuickCreate.task(app, s.title, s.body)
                    navController.navigate("task/$id")
                }
            } catch (e: IllegalStateException) {
                Toast.makeText(shareContext, R.string.share_failed_no_list, Toast.LENGTH_LONG).show()
            }
        }
    }
    shared?.let { s ->
        ShareDialog(
            shared = s,
            onNote = { handleShare(s, "note") },
            onTask = { handleShare(s, "task") },
            onEvent = { handleShare(s, "event") },
            onDismiss = { app.pendingShare.value = null },
        )
    }

    // Quick add dialog from the navigation widget
    val quickAddOpen by app.showQuickAdd.collectAsStateWithLifecycle()
    if (quickAddOpen) {
        fun openEditor(kind: String, tab: String) {
            app.showQuickAdd.value = false
            app.offerWidgetNavigation(WidgetNavigation(tab = tab, taskId = null, noteId = null, newKind = kind))
        }
        QuickAddDialog(
            onDismiss = { app.showQuickAdd.value = false },
            onTask = { openEditor("task", "tasks") },
            onEvent = { openEditor("event", "calendar") },
            onNote = { openEditor("note", "notes") },
        )
    }

    val backStackEntry by navController.currentBackStackEntryAsState()
    val atHome = (backStackEntry?.destination?.route ?: start) == "home"
    // Once shown, the home screen stays composed under every other page: going back no longer rebuilds it
    var homeShown by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(atHome) { if (atHome) homeShown = true }

    Box(modifier = Modifier.fillMaxSize()) {
        if (atHome || homeShown) {
            CompositionLocalProvider(LocalHomeBackEnabled provides atHome) {
            HomeScaffold(
                app = app,
                selectedTab = homeTab,
                onSelectTab = { homeTab = it },
                onOpenSettingsPage = { route -> navController.navigate(route) },
                onEditTask = { id, isCategory, collectionId ->
                    when {
                        id != null -> navController.navigate("task/$id")
                        else -> {
                            val parts = mutableListOf("taskId=-1")
                            if (isCategory) parts += "isCategory=1"
                            if (collectionId != null) parts += "collectionId=$collectionId"
                            navController.navigate("editor?${parts.joinToString("&")}")
                        }
                    }
                },
                onAddSubtask = { parentUid, collectionId ->
                    navController.navigate(
                        "editor?taskId=-1&parentUid=$parentUid&collectionId=$collectionId",
                    )
                },
                onEditNote = { id ->
                    if (id == null) navController.navigate("noteEditor?noteId=-1")
                    else navController.navigate("noteEditor?noteId=$id")
                },
                onSearch = { navController.navigate("search") },
            )
            }
        }
        Box(
            modifier = Modifier
                .fillMaxSize()
                .then(
                    if (atHome) Modifier
                    else Modifier
                        .background(MaterialTheme.colorScheme.background)
                        .pointerInput(Unit) {},
                ),
        ) {
        NavHost(
            navController = navController,
            startDestination = start,
            enterTransition = { EnterTransition.None },
            exitTransition = { ExitTransition.None },
            popEnterTransition = { EnterTransition.None },
            popExitTransition = { ExitTransition.None },
        ) {
            composable("home") {
                // The home screen is kept composed outside the NavHost (see TaskDavMainNav): going back is instant.
            }

            composable("search") {
                SearchScreen(
                    repository = app.repository,
                    onBack = { navController.popBackStack() },
                    onOpen = { hit ->
                        when (hit.kind) {
                            SearchKind.TASK -> navController.navigate("task/${hit.id}")
                            SearchKind.NOTE -> navController.navigate("noteEditor?noteId=${hit.id}")
                            SearchKind.EVENT -> {
                                hit.atMillis?.let { app.calendarJumpDay.value = CalendarViewModel.startOfDay(it) }
                                goHome("calendar")
                            }
                        }
                    },
                )
            }

            composable(
                route = "task/{taskId}",
                arguments = listOf(
                    navArgument("taskId") { type = NavType.LongType },
                ),
            ) { entry ->
                val taskId = entry.arguments?.getLong("taskId") ?: return@composable
                val factory = remember(taskId) {
                    TaskDetailViewModel.Factory(app, app.repository, taskId)
                }
                val vm: TaskDetailViewModel = viewModel(factory = factory)
                TaskDetailScreen(
                    viewModel = vm,
                    onBack = { navController.popBackStack() },
                    onEdit = { navController.navigate("editor?taskId=$taskId") },
                    onOpenSubtask = { id -> navController.navigate("task/$id") },
                )
            }

            composable("settings/account") {
                val vm: SetupViewModel = viewModel(
                    factory = SetupViewModel.Factory(app, app.repository),
                )
                AccountSettingsScreen(
                    viewModel = vm,
                    onBack = {
                        if (!navController.popBackStack()) {
                            goHome("settings")
                        }
                    },
                    onOpenCollections = {
                        navController.navigate("settings/collections") {
                            popUpTo("settings/account") { inclusive = false }
                        }
                    },
                    onLocalReady = {
                        homeTab = "home"
                        navController.navigate("home") {
                            popUpTo("settings/account") { inclusive = true }
                            launchSingleTop = true
                        }
                    },
                )
            }
            composable("settings/collections") {
                val vm: SetupViewModel = viewModel(
                    factory = SetupViewModel.Factory(app, app.repository),
                )
                CollectionsSettingsScreen(
                    viewModel = vm,
                    onBack = {
                        if (app.repository.accountConfigured()) {
                            homeTab = "settings"
                            navController.navigate("home") {
                                popUpTo("settings/account") { inclusive = true }
                                launchSingleTop = true
                            }
                        } else {
                            navController.popBackStack()
                        }
                    },
                    onDone = {
                        CalDavSyncWorker.enqueueNow(app)
                        homeTab = "home"
                        navController.navigate("home") {
                            popUpTo("settings/account") { inclusive = true }
                            launchSingleTop = true
                        }
                    },
                )
            }
            composable("settings/appearance") {
                AppearanceSettingsScreen(
                    language = language,
                    onLanguageChange = onLanguageChange,
                    onBack = { navController.popBackStack() },
                )
            }
            composable("settings/export") {
                ExportSettingsScreen(onBack = { navController.popBackStack() })
            }
            composable("settings/defaults") {
                DefaultsSettingsScreen(onBack = { navController.popBackStack() })
            }
            composable("settings/templates") {
                TemplatesScreen(
                    onBack = { navController.popBackStack() },
                    onOpenTask = { id -> navController.navigate("task/$id") },
                    onOpenCalendar = { goHome("calendar") },
                    onOpenNote = { id -> navController.navigate("noteEditor?noteId=$id") },
                )
            }
            composable("settings/backup") {
                BackupScreen(
                    onBack = { navController.popBackStack() },
                    onOpenDataExport = { navController.navigate("settings/export") },
                )
            }
            composable("settings/synclog") {
                SyncLogScreen(onBack = { navController.popBackStack() })
            }
            composable("settings/sources") {
                CalendarSourcesScreen(onBack = { navController.popBackStack() })
            }
            composable("settings/holidays") {
                HolidaySettingsScreen(onBack = { navController.popBackStack() })
            }
            composable("settings/privacy") {
                PrivacySettingsScreen(onBack = { navController.popBackStack() })
            }
            composable("settings/credits") {
                CreditsSettingsScreen(onBack = { navController.popBackStack() })
            }

            composable(
                route = "editor?taskId={taskId}&parentUid={parentUid}&collectionId={collectionId}&isCategory={isCategory}",
                arguments = listOf(
                    navArgument("taskId") { type = NavType.LongType; defaultValue = -1L },
                    navArgument("parentUid") {
                        type = NavType.StringType
                        nullable = true
                        defaultValue = null
                    },
                    navArgument("collectionId") { type = NavType.LongType; defaultValue = -1L },
                    navArgument("isCategory") { type = NavType.IntType; defaultValue = 0 },
                ),
            ) { entry ->
                val taskId = (entry.arguments?.getLong("taskId") ?: -1L).takeIf { it >= 0 }
                val parentUid = entry.arguments?.getString("parentUid")
                val collectionId = (entry.arguments?.getLong("collectionId") ?: -1L).takeIf { it >= 0 }
                val isCategory = (entry.arguments?.getInt("isCategory") ?: 0) == 1
                val factory = remember(taskId, parentUid, collectionId, isCategory) {
                    EditorViewModel.Factory(app, app.repository, taskId, parentUid, collectionId, isCategory)
                }
                val vm: EditorViewModel = viewModel(factory = factory)
                EditorScreen(viewModel = vm, onBack = { navController.popBackStack() })
            }

            composable(
                route = "noteEditor?noteId={noteId}",
                arguments = listOf(
                    navArgument("noteId") { type = NavType.LongType; defaultValue = -1L },
                ),
            ) { entry ->
                val noteId = (entry.arguments?.getLong("noteId") ?: -1L).takeIf { it >= 0 }
                val factory = remember(noteId) {
                    NoteEditorViewModel.Factory(app, app.repository, noteId)
                }
                val vm: NoteEditorViewModel = viewModel(factory = factory)
                NoteEditorScreen(viewModel = vm, onBack = { navController.popBackStack() })
            }
        }
        }
    }
}

@Composable
private fun HomeScaffold(
    app: TaskDavApp,
    selectedTab: String,
    onSelectTab: (String) -> Unit,
    onOpenSettingsPage: (String) -> Unit,
    onEditTask: (Long?, Boolean, Long?) -> Unit,
    onAddSubtask: (String, Long) -> Unit,
    onEditNote: (Long?) -> Unit,
    onSearch: () -> Unit = {},
) {
    val syncBackend by app.syncBackend.collectAsStateWithLifecycle()
    val isOnline by app.isOnline.collectAsStateWithLifecycle()
    val serverReachable by app.serverReachable.collectAsStateWithLifecycle()

    // Check server reachability while the app is visible: on start, on network change, then every 60 s.
    LaunchedEffect(isOnline, syncBackend) {
        if (syncBackend != SyncBackend.CALDAV) return@LaunchedEffect
        if (!isOnline) { app.markServerUnreachable(); return@LaunchedEffect }
        while (true) {
            app.checkServerReachable()
            kotlinx.coroutines.delay(60_000)
        }
    }

    // Tabs aren't Nav destinations — send system back to Home before exiting the app.
    BackHandler(enabled = LocalHomeBackEnabled.current && selectedTab != "home") {
        onSelectTab("home")
    }

    val homeVm: HomeViewModel = viewModel(factory = HomeViewModel.Factory(app.repository))
    val calendarVm: CalendarViewModel = viewModel(
        factory = CalendarViewModel.Factory(app, app.repository),
    )
    val tasksVm: TasksViewModel = viewModel(factory = TasksViewModel.Factory(app, app.repository))
    val notesVm: NotesViewModel = viewModel(factory = NotesViewModel.Factory(app, app.repository))

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
    ) { _ ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding(),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(top = SyncBadgeClearance),
            ) {
                // Always keep every tab composed so switches only crossfade (no remount blank).
                KeepAliveTab(visible = selectedTab == "home") {
                    HomeScreen(
                        viewModel = homeVm,
                        onOpenTask = { onEditTask(it, false, null) },
                        onOpenNote = { onEditNote(it) },
                        onSeeAllTasks = { onSelectTab("tasks") },
                        onSeeAllNotes = { onSelectTab("notes") },
                        onSeeCalendar = { onSelectTab("calendar") },
                        onSearch = onSearch,
                    )
                }
                KeepAliveTab(visible = selectedTab == "calendar") {
                    CalendarScreen(
                        viewModel = calendarVm,
                        onOpenTask = { id -> onEditTask(id, false, null) },
                    )
                }
                KeepAliveTab(visible = selectedTab == "tasks") {
                    TasksScreen(
                        viewModel = tasksVm,
                        onEditTask = { id, isCategory, collectionId ->
                            onEditTask(id, isCategory, collectionId)
                        },
                        onAddSubtask = onAddSubtask,
                    )
                }
                KeepAliveTab(visible = selectedTab == "notes") {
                    NotesScreen(
                        viewModel = notesVm,
                        onEditNote = onEditNote,
                    )
                }
                KeepAliveTab(visible = selectedTab == "settings") {
                    SettingsHubScreen(
                        onBack = null,
                        onSyncing = { onOpenSettingsPage("settings/account") },
                        onAppearance = { onOpenSettingsPage("settings/appearance") },
                        onExport = { onOpenSettingsPage("settings/export") },
                        onHolidays = { onOpenSettingsPage("settings/holidays") },
                        onDefaults = { onOpenSettingsPage("settings/defaults") },
                        onSources = { onOpenSettingsPage("settings/sources") },
                        onTemplates = { onOpenSettingsPage("settings/templates") },
                        onBackup = { onOpenSettingsPage("settings/backup") },
                        onSyncLog = { onOpenSettingsPage("settings/synclog") },
                        onPrivacy = { onOpenSettingsPage("settings/privacy") },
                        onCredits = { onOpenSettingsPage("settings/credits") },
                    )
                }
            }

            BottomEdgeFade(
                modifier = Modifier.align(Alignment.BottomCenter),
                height = 120.dp,
            )

            ExpressiveBottomNav(
                selectedTab = selectedTab,
                onSelectTab = onSelectTab,
                modifier = Modifier.align(Alignment.BottomCenter),
            )

            SyncModeBadge(
                backend = syncBackend,
                isOnline = isOnline,
                modifier = Modifier.align(Alignment.TopCenter),
            )
            if (syncBackend == SyncBackend.CALDAV) {
                ServerStatusChip(
                    reachable = serverReachable,
                    modifier = Modifier.align(Alignment.TopEnd),
                )
            }
        }
    }
}

@Composable
private fun KeepAliveTab(
    visible: Boolean,
    content: @Composable () -> Unit,
) {
    val alpha by animateFloatAsState(
        targetValue = if (visible) 1f else 0f,
        animationSpec = tween(durationMillis = 220, easing = FastOutSlowInEasing),
        label = "tabAlpha",
    )
    val slide by animateFloatAsState(
        targetValue = if (visible) 0f else 12f,
        animationSpec = tween(durationMillis = 220, easing = FastOutSlowInEasing),
        label = "tabSlide",
    )
    Box(
        modifier = Modifier
            .fillMaxSize()
            .zIndex(if (visible) 1f else 0f)
            .graphicsLayer {
                this.alpha = alpha
                translationY = slide
            },
    ) {
        // Keep composition mounted; only the top tab receives input via zIndex.
        content()
    }
}

private data class NavDest(
    val id: String,
    val label: String,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
)

@Composable
private fun ExpressiveBottomNav(
    selectedTab: String,
    onSelectTab: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val destinations = listOf(
        NavDest("home", stringResource(R.string.tab_home), Icons.Filled.Home, Icons.Outlined.Home),
        NavDest("calendar", stringResource(R.string.tab_calendar), Icons.Filled.Event, Icons.Outlined.Event),
        NavDest("tasks", stringResource(R.string.tab_tasks), Icons.Filled.CheckCircle, Icons.Outlined.CheckCircle),
        NavDest("notes", stringResource(R.string.tab_notes), Icons.Filled.Description, Icons.Outlined.Description),
        NavDest("settings", stringResource(R.string.tab_more), Icons.Filled.Settings, Icons.Outlined.Settings),
    )
    Box(
        modifier = modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(horizontal = 20.dp, vertical = 10.dp),
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .align(Alignment.Center),
            shape = RoundedCornerShape(TaskDavRadii.nav),
            color = MaterialTheme.colorScheme.surfaceContainerLowest,
            shadowElevation = 10.dp,
            tonalElevation = 0.dp,
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 6.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                destinations.forEach { dest ->
                    val selected = selectedTab == dest.id
                    val container by animateColorAsState(
                        targetValue = if (selected) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            Color.Transparent
                        },
                        animationSpec = spring(stiffness = Spring.StiffnessMedium),
                        label = "navBg",
                    )
                    val content by animateColorAsState(
                        targetValue = if (selected) {
                            MaterialTheme.colorScheme.onPrimary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        animationSpec = spring(stiffness = Spring.StiffnessMedium),
                        label = "navFg",
                    )
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(TaskDavRadii.pill))
                            .background(container)
                            .semantics {
                                this.selected = selected
                                role = Role.Tab
                            }
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                                onClick = { onSelectTab(dest.id) },
                            )
                            .padding(vertical = 12.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            if (selected) dest.selectedIcon else dest.unselectedIcon,
                            contentDescription = dest.label,
                            tint = content,
                            modifier = Modifier.size(22.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ServerStatusChip(
    reachable: Boolean?,
    modifier: Modifier = Modifier,
) {
    val color = when (reachable) {
        true -> Color(0xFF2E7D32)
        false -> Color(0xFFD32F2F)
        null -> Color(0xFF9E9E9E)
    }
    val label = when (reachable) {
        true -> stringResource(R.string.server_online)
        false -> stringResource(R.string.server_offline)
        null -> "…"
    }
    Surface(
        modifier = modifier.padding(top = 10.dp, end = 12.dp),
        shape = RoundedCornerShape(TaskDavRadii.pill),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Box(
                Modifier
                    .size(8.dp)
                    .background(color, androidx.compose.foundation.shape.CircleShape),
            )
            Text(label, style = MaterialTheme.typography.labelSmall)
        }
    }
}

@Composable
private fun SyncModeBadge(
    backend: SyncBackend,
    isOnline: Boolean,
    modifier: Modifier = Modifier,
) {
    val container = when (backend) {
        SyncBackend.LOCAL -> MaterialTheme.colorScheme.tertiaryContainer
        SyncBackend.CALDAV -> MaterialTheme.colorScheme.primaryContainer
    }
    val content = when (backend) {
        SyncBackend.LOCAL -> MaterialTheme.colorScheme.onTertiaryContainer
        SyncBackend.CALDAV -> MaterialTheme.colorScheme.onPrimaryContainer
    }
    val showOffline = backend == SyncBackend.CALDAV && !isOnline
    Surface(
        modifier = modifier.padding(top = 10.dp),
        shape = RoundedCornerShape(TaskDavRadii.pill),
        color = container,
        tonalElevation = 0.dp,
        shadowElevation = 0.dp,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            Text(
                backend.badgeLabel,
                style = MaterialTheme.typography.labelSmall,
                color = content,
                textAlign = TextAlign.Center,
            )
            if (showOffline) {
                Icon(
                    Icons.Filled.CloudOff,
                    contentDescription = stringResource(R.string.offline),
                    tint = Color(0xFFD32F2F),
                    modifier = Modifier.size(14.dp),
                )
            }
        }
    }
}
