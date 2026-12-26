package app.taskdav.ui.search

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Event
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.TaskAlt
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.taskdav.R
import app.taskdav.domain.SearchHit
import app.taskdav.domain.SearchKind
import app.taskdav.domain.TaskRepository
import app.taskdav.ui.common.DateFormats
import kotlinx.coroutines.delay

/** One search box over tasks, events and notes. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SearchScreen(
    repository: TaskRepository,
    onBack: () -> Unit,
    onOpen: (SearchHit) -> Unit,
) {
    val context = LocalContext.current
    var query by rememberSaveable { mutableStateOf("") }
    var hits by remember { mutableStateOf<List<SearchHit>>(emptyList()) }
    val focus = remember { FocusRequester() }

    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    LaunchedEffect(query) {
        delay(200)
        hits = repository.search(query)
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.search_title)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.back))
                    }
                },
            )
        },
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
    ) { padding ->
        Column(modifier = Modifier.fillMaxSize().padding(padding)) {
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp)
                    .focusRequester(focus),
                singleLine = true,
                leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                trailingIcon = {
                    if (query.isNotEmpty()) {
                        IconButton(onClick = { query = "" }) {
                            Icon(Icons.Default.Close, contentDescription = stringResource(R.string.search_clear))
                        }
                    }
                },
                placeholder = { Text(stringResource(R.string.search_hint)) },
            )
            if (query.trim().length >= 2 && hits.isEmpty()) {
                Text(
                    stringResource(R.string.search_empty),
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            LazyColumn(contentPadding = PaddingValues(bottom = 24.dp)) {
                items(hits, key = { "${it.kind}-${it.id}" }) { hit ->
                    val kindLabel = when (hit.kind) {
                        SearchKind.TASK -> stringResource(R.string.search_kind_task)
                        SearchKind.EVENT -> stringResource(R.string.search_kind_event)
                        SearchKind.NOTE -> stringResource(R.string.search_kind_note)
                    }
                    val whenText = hit.atMillis?.let {
                        if (hit.kind == SearchKind.EVENT) {
                            DateFormats.date(context, it) + " " + DateFormats.time(context, it)
                        } else DateFormats.date(context, it)
                    }
                    ListItem(
                        modifier = Modifier.fillMaxWidth().clickableHit { onOpen(hit) },
                        headlineContent = {
                            Text(hit.title.ifBlank { "·" }, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        },
                        supportingContent = {
                            val line = listOfNotNull(
                                kindLabel,
                                whenText,
                                hit.detail?.lineSequence()?.firstOrNull { it.isNotBlank() }?.take(80),
                            ).joinToString(" · ")
                            Text(line, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        },
                        leadingContent = {
                            Icon(
                                when (hit.kind) {
                                    SearchKind.TASK -> Icons.Default.TaskAlt
                                    SearchKind.EVENT -> Icons.Default.Event
                                    SearchKind.NOTE -> Icons.Default.Description
                                },
                                contentDescription = null,
                            )
                        },
                    )
                }
            }
        }
    }
}

private fun Modifier.clickableHit(onClick: () -> Unit): Modifier =
    this.then(Modifier.clickable(onClick = onClick))
