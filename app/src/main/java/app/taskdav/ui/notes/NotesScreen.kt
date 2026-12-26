package app.taskdav.ui.notes

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Checklist
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.FormatBold
import androidx.compose.material.icons.filled.FormatListBulleted
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Title
import androidx.compose.material.icons.filled.Visibility
import android.widget.Toast
import androidx.compose.ui.text.TextRange
import app.taskdav.domain.Template
import app.taskdav.domain.TemplateKind
import app.taskdav.domain.TemplateStore
import androidx.compose.ui.text.input.TextFieldValue
import app.taskdav.ui.common.MarkdownView
import app.taskdav.ui.common.toggleChecklistLine
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.runtime.DisposableEffect
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuAnchorType
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.taskdav.R
import app.taskdav.ui.common.CompactHeader
import app.taskdav.ui.common.ConfirmDeleteDialog
import app.taskdav.ui.common.LocalHomeBackEnabled
import app.taskdav.ui.common.SelectionBar
import app.taskdav.ui.common.DockScrollPadding
import app.taskdav.ui.common.ExpressiveEmptyState
import app.taskdav.ui.common.ExpressiveExtendedFab
import app.taskdav.ui.common.ExpressiveFilterChip
import app.taskdav.ui.common.ItemShare
import app.taskdav.ui.common.SwipeRevealAction
import app.taskdav.ui.common.SwipeRevealRow
import app.taskdav.ui.common.SyncLoadingBanner
import app.taskdav.ui.common.TagFilterIconButton
import app.taskdav.ui.common.TagsEditor
import app.taskdav.ui.common.joinCategories
import app.taskdav.ui.common.parseCategories
import app.taskdav.ui.theme.TaskDavRadii

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun NotesScreen(
    viewModel: NotesViewModel,
    onEditNote: (Long?) -> Unit,
) {
    val ui by viewModel.ui.collectAsStateWithLifecycle()
    val collections by viewModel.collections.collectAsStateWithLifecycle()
    val journalCollections = remember(collections) {
        collections.filter { it.enabled && it.supportsVjournal }
    }
    var pendingDeleteId by remember { mutableStateOf<Long?>(null) }
    // Multi-select: long-press a note to start, tap to add or remove notes
    var selected by remember { mutableStateOf(setOf<Long>()) }
    var confirmDeleteSelected by remember { mutableStateOf(false) }
    val selecting = selected.isNotEmpty()
    LaunchedEffect(ui.notes) {
        val present = ui.notes.map { it.id }.toSet()
        if (selected.any { it !in present }) selected = selected.filter { it in present }.toSet()
    }
    BackHandler(enabled = selecting && LocalHomeBackEnabled.current) { selected = emptySet() }
    var searchOpen by remember { mutableStateOf(ui.query.isNotEmpty()) }
    val pendingDeleteNote = remember(ui.notes, pendingDeleteId) {
        ui.notes.find { it.id == pendingDeleteId }
    }

    if (confirmDeleteSelected) {
        ConfirmDeleteDialog(
            title = stringResource(R.string.selection_delete_title),
            body = stringResource(R.string.selection_delete_body_notes, selected.size),
            onConfirm = {
                viewModel.deleteNotes(selected.toList())
                selected = emptySet()
                confirmDeleteSelected = false
            },
            onDismiss = { confirmDeleteSelected = false },
        )
    }

    pendingDeleteNote?.let { note ->
        ConfirmDeleteDialog(
            title = stringResource(R.string.notes_delete_title),
            body = stringResource(R.string.notes_delete_body, note.summary),
            onConfirm = {
                viewModel.deleteNote(note.id)
                pendingDeleteId = null
            },
            onDismiss = { pendingDeleteId = null },
        )
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        floatingActionButton = {
            Box(modifier = Modifier.navigationBarsPadding().padding(bottom = 72.dp)) {
                ExpressiveExtendedFab(
                    text = stringResource(R.string.notes_new),
                    icon = Icons.Default.Add,
                    onClick = { onEditNote(null) },
                )
            }
        },
    ) { _ ->
        Column(
            modifier = Modifier.fillMaxSize(),
        ) {
            if (selecting) {
                SelectionBar(
                    count = selected.size,
                    onClose = { selected = emptySet() },
                    onSelectAll = { selected = ui.notes.map { it.id }.toSet() },
                ) {
                    IconButton(onClick = { confirmDeleteSelected = true }) {
                        Icon(Icons.Default.Delete, contentDescription = stringResource(R.string.selection_delete))
                    }
                }
            } else {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(end = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    CompactHeader(
                        title = stringResource(R.string.notes_title),
                        modifier = Modifier.weight(1f),
                    )
                    IconButton(
                        onClick = {
                            if (searchOpen) viewModel.setQuery("")
                            searchOpen = !searchOpen
                        },
                    ) {
                        Icon(
                            if (searchOpen) Icons.Default.Close else Icons.Default.Search,
                            contentDescription = stringResource(R.string.notes_search),
                        )
                    }
                    TagFilterIconButton(
                        availableTags = ui.availableTags,
                        selectedTag = ui.tagFilter,
                        onSelectTag = viewModel::setTagFilter,
                    )
                    IconButton(onClick = viewModel::syncNow, enabled = !ui.syncing) {
                        Icon(Icons.Default.Refresh, contentDescription = stringResource(R.string.action_sync))
                    }
                }
            }
            if (searchOpen) {
                OutlinedTextField(
                    value = ui.query,
                    onValueChange = viewModel::setQuery,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 4.dp),
                    placeholder = { Text(stringResource(R.string.notes_search_hint)) },
                    leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                    singleLine = true,
                )
            }
            if (ui.syncing) {
                SyncLoadingBanner(
                    message = ui.syncMessage?.takeIf { it.isNotBlank() }
                        ?: stringResource(R.string.notes_syncing),
                )
            }
            if (journalCollections.isNotEmpty()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    ExpressiveFilterChip(
                        label = stringResource(R.string.action_all),
                        selected = ui.collectionFilter == null,
                        onClick = { viewModel.setCollectionFilter(null) },
                    )
                    journalCollections.forEach { col ->
                        ExpressiveFilterChip(
                            label = col.displayName,
                            selected = ui.collectionFilter == col.id,
                            onClick = {
                                viewModel.setCollectionFilter(
                                    if (ui.collectionFilter == col.id) null else col.id,
                                )
                            },
                        )
                    }
                }
            }

            AnimatedContent(
                targetState = ui.notes.isEmpty(),
                transitionSpec = { fadeIn() togetherWith fadeOut() },
                label = "notes_empty",
                modifier = Modifier.fillMaxSize(),
            ) { empty ->
                if (empty) {
                    ExpressiveEmptyState(
                        title = stringResource(R.string.notes_empty_title),
                        body = stringResource(R.string.notes_empty_body),
                        actionLabel = stringResource(R.string.notes_new),
                        onAction = { onEditNote(null) },
                        modifier = Modifier.fillMaxSize(),
                    )
                } else {
                    LazyColumn(
                        contentPadding = DockScrollPadding,
                    ) {
                        items(ui.notes, key = { it.id }) { note ->
                            SwipeRevealRow(
                                modifier = Modifier.animateItem(),
                                contentColor = MaterialTheme.colorScheme.background,
                                cornerRadius = 0.dp,
                                actions = { close ->
                                    SwipeRevealAction(
                                        icon = Icons.Default.Delete,
                                        contentDescription = stringResource(R.string.notes_cd_delete),
                                        onClick = {
                                            pendingDeleteId = note.id
                                            close()
                                        },
                                        containerColor = MaterialTheme.colorScheme.errorContainer,
                                        contentColor = MaterialTheme.colorScheme.onErrorContainer,
                                    )
                                },
                            ) { _ ->
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .background(
                                            if (note.id in selected) {
                                                MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.6f)
                                            } else {
                                                androidx.compose.ui.graphics.Color.Transparent
                                            },
                                        )
                                        .combinedClickable(
                                            onClick = {
                                                if (selecting) {
                                                    selected = if (note.id in selected) selected - note.id else selected + note.id
                                                } else {
                                                    onEditNote(note.id)
                                                }
                                            },
                                            onLongClick = { selected = selected + note.id },
                                        )
                                        .padding(horizontal = 20.dp, vertical = 12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(note.summary, style = MaterialTheme.typography.bodyLarge)
                                        val tags = parseCategories(note.categories)
                                        if (tags.isNotEmpty()) {
                                            Text(
                                                tags.joinToString(", "),
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            )
                                        } else if (!note.description.isNullOrBlank()) {
                                            Text(
                                                note.description,
                                                style = MaterialTheme.typography.bodySmall,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NoteEditorScreen(
    viewModel: NoteEditorViewModel,
    onBack: () -> Unit,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val collections by viewModel.collections.collectAsStateWithLifecycle()
    val knownTags by viewModel.knownTags.collectAsStateWithLifecycle()
    val undoCount by viewModel.undoCount.collectAsStateWithLifecycle()
    var tagDraft by remember { mutableStateOf("") }
    var preview by remember { mutableStateOf(false) }
    var menuOpen by remember { mutableStateOf(false) }
    var convertTo by remember { mutableStateOf<Boolean?>(null) }
    val tags = parseCategories(state.categories)
    val context = LocalContext.current

    convertTo?.let { toEvent ->
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { convertTo = null },
            title = {
                Text(
                    stringResource(
                        if (toEvent) R.string.notes_convert_to_event else R.string.notes_convert_to_task,
                    ),
                )
            },
            text = { Text(stringResource(R.string.notes_convert_body)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        convertTo = null
                        viewModel.convert(toEvent)
                    },
                ) { Text(stringResource(R.string.notes_convert_confirm)) }
            },
            dismissButton = {
                TextButton(onClick = { convertTo = null }) { Text(stringResource(R.string.action_cancel)) }
            },
        )
    }

    // Discard the undo history when the editor is left.
    DisposableEffect(Unit) { onDispose { viewModel.clearUndo() } }

    LaunchedEffect(state.saved) {
        if (state.saved) onBack()
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        if (state.id == null) {
                            stringResource(R.string.notes_new)
                        } else {
                            stringResource(R.string.notes_edit)
                        },
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.back),
                        )
                    }
                },
                actions = {
                    IconButton(onClick = { preview = !preview }) {
                        Icon(
                            if (preview) Icons.Default.Edit else Icons.Default.Visibility,
                            contentDescription = stringResource(
                                if (preview) R.string.notes_edit_mode else R.string.notes_preview,
                            ),
                        )
                    }
                    IconButton(onClick = viewModel::undo, enabled = undoCount > 0 && !preview) {
                        Icon(
                            Icons.AutoMirrored.Filled.Undo,
                            contentDescription = stringResource(R.string.action_undo),
                        )
                    }
                    if (state.ready && state.summary.isNotBlank()) {
                        IconButton(
                            onClick = {
                                ItemShare.shareNoteDraft(
                                    context = context,
                                    uid = state.uid,
                                    summary = state.summary,
                                    description = state.description,
                                    categories = state.categories,
                                    dtStartMillis = null,
                                )
                            },
                        ) {
                            Icon(Icons.Default.Share, contentDescription = stringResource(R.string.action_share))
                        }
                    }
                    TextButton(
                        onClick = { viewModel.save(tagDraft) },
                        enabled = state.ready && !state.saving,
                    ) {
                        Text(stringResource(R.string.action_save))
                    }
                    Box {
                        IconButton(onClick = { menuOpen = true }, enabled = state.ready && !state.saving) {
                            Icon(Icons.Default.MoreVert, contentDescription = stringResource(R.string.notes_more))
                        }
                        androidx.compose.material3.DropdownMenu(
                            expanded = menuOpen,
                            onDismissRequest = { menuOpen = false },
                        ) {
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.templates_save_from_task)) },
                                onClick = {
                                    menuOpen = false
                                    TemplateStore.upsert(
                                        context,
                                        Template(
                                            kind = TemplateKind.NOTE,
                                            name = state.summary,
                                            title = state.summary,
                                            description = state.description,
                                        ),
                                    )
                                    Toast.makeText(context, R.string.templates_saved, Toast.LENGTH_SHORT).show()
                                },
                            )
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.notes_convert_to_task)) },
                                onClick = { menuOpen = false; convertTo = false },
                            )
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.notes_convert_to_event)) },
                                onClick = { menuOpen = false; convertTo = true },
                            )
                        }
                    }
                },
            )
        },
    ) { padding ->
        if (!state.ready) {
            Text(
                stringResource(R.string.loading),
                modifier = Modifier.padding(padding).padding(16.dp),
            )
            return@Scaffold
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .consumeWindowInsets(padding)
                // Keep the text above the on-screen keyboard (edge-to-edge does not resize the window)
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            OutlinedTextField(
                value = state.summary,
                onValueChange = viewModel::updateSummary,
                modifier = Modifier.fillMaxWidth(),
                label = { Text(stringResource(R.string.notes_field_title)) },
                singleLine = true,
            )
            var tfv by remember { mutableStateOf(TextFieldValue(state.description)) }
            LaunchedEffect(state.description) {
                // Undo (or other outside changes) replace the text
                if (tfv.text != state.description) {
                    tfv = TextFieldValue(state.description, TextRange(state.description.length))
                }
            }
            fun applyText(input: TextFieldValue) {
                val v = continueListOnEnter(tfv, input)
                tfv = v
                viewModel.updateDescription(v.text)
            }
            fun wrapSelection(marker: String) {
                val t = tfv.text
                val s = tfv.selection.min
                val e = tfv.selection.max
                val cursor = if (s == e) s + marker.length else e + 2 * marker.length
                applyText(
                    TextFieldValue(
                        t.substring(0, s) + marker + t.substring(s, e) + marker + t.substring(e),
                        TextRange(cursor),
                    ),
                )
            }
            fun prefixLine(prefix: String) {
                val t = tfv.text
                val s = tfv.selection.min
                val lineStart = t.lastIndexOf('\n', s - 1) + 1
                applyText(
                    TextFieldValue(
                        t.substring(0, lineStart) + prefix + t.substring(lineStart),
                        TextRange(tfv.selection.min + prefix.length, tfv.selection.max + prefix.length),
                    ),
                )
            }

            if (preview) {
                if (state.summary.isNotBlank()) {
                    Text(state.summary, style = MaterialTheme.typography.headlineSmall)
                }
                MarkdownView(
                    text = state.description,
                    onToggleCheckbox = { line ->
                        val updated = toggleChecklistLine(state.description, line)
                        tfv = TextFieldValue(updated, TextRange(updated.length))
                        viewModel.updateDescription(updated)
                    },
                )
            } else {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    IconButton(onClick = { wrapSelection("**") }) {
                        Icon(Icons.Default.FormatBold, contentDescription = stringResource(R.string.notes_fmt_bold))
                    }
                    IconButton(onClick = { prefixLine("# ") }) {
                        Icon(Icons.Default.Title, contentDescription = stringResource(R.string.notes_fmt_heading))
                    }
                    IconButton(onClick = { prefixLine("- [ ] ") }) {
                        Icon(Icons.Default.Checklist, contentDescription = stringResource(R.string.notes_fmt_checklist))
                    }
                    IconButton(onClick = { prefixLine("- ") }) {
                        Icon(Icons.Default.FormatListBulleted, contentDescription = stringResource(R.string.notes_fmt_list))
                    }
                }
                OutlinedTextField(
                    value = tfv,
                    onValueChange = { applyText(it) },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text(stringResource(R.string.notes_field_details)) },
                    minLines = 6,
                )
            }

            var expanded by remember { mutableStateOf(false) }
            val journalCols = collections.filter { it.supportsVjournal }
            val selected = journalCols.find { it.id == state.collectionId }
                ?: collections.find { it.id == state.collectionId }
            ExposedDropdownMenuBox(expanded = expanded, onExpandedChange = { expanded = it }) {
                OutlinedTextField(
                    value = selected?.displayName ?: stringResource(R.string.collection_fallback),
                    onValueChange = {},
                    readOnly = true,
                    label = { Text(stringResource(R.string.notes_field_collection)) },
                    trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded) },
                    modifier = Modifier
                        .menuAnchor(MenuAnchorType.PrimaryNotEditable)
                        .fillMaxWidth(),
                )
                ExposedDropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                    (journalCols.ifEmpty { collections }).forEach { col ->
                        DropdownMenuItem(
                            text = { Text(col.displayName) },
                            onClick = {
                                viewModel.updateCollection(col.id)
                                expanded = false
                            },
                        )
                    }
                }
            }

            TagsEditor(
                selected = tags,
                knownTags = knownTags,
                draft = tagDraft,
                onDraftChange = { tagDraft = it },
                onAdd = { tag ->
                    // Nextcloud Notes supports only one category per note: a new tag replaces the old one.
                    viewModel.updateCategories(joinCategories(listOf(tag)))
                },
                onRemove = { tag ->
                    viewModel.updateCategories(joinCategories(tags - tag))
                },
            )

            state.error?.let {
                Text(it, color = MaterialTheme.colorScheme.error)
            }
        }
    }
}

private val listLineRegex = Regex("""^(\s*)(- \[[ xX]\] |[-*] |(\d+)\. )(.*)$""")

/**
 * Word-like list behaviour: after Enter at the end of a list line the next line starts with the
 * same marker (numbers count up, checklists get an empty box). Enter on an empty item ends the list.
 */
private fun continueListOnEnter(old: TextFieldValue, new: TextFieldValue): TextFieldValue {
    if (new.text.length != old.text.length + 1 || !new.selection.collapsed) return new
    val pos = new.selection.start
    if (pos < 1 || new.text[pos - 1] != '\n') return new
    if (new.text.removeRange(pos - 1, pos) != old.text) return new
    val lineStart = new.text.lastIndexOf('\n', pos - 2) + 1
    val line = new.text.substring(lineStart, pos - 1)
    val m = listLineRegex.matchEntire(line) ?: return new
    val indent = m.groupValues[1]
    val marker = m.groupValues[2]
    val number = m.groupValues[3]
    val rest = m.groupValues[4]
    if (rest.isBlank()) {
        // empty item: remove the marker and end the list
        val text = new.text.substring(0, lineStart) + "\n" + new.text.substring(pos)
        return TextFieldValue(text, TextRange(lineStart + 1))
    }
    val next = when {
        number.isNotEmpty() -> indent + (number.toInt() + 1) + ". "
        marker.startsWith("- [") -> indent + "- [ ] "
        else -> indent + marker
    }
    val text = new.text.substring(0, pos) + next + new.text.substring(pos)
    return TextFieldValue(text, TextRange(pos + next.length))
}
