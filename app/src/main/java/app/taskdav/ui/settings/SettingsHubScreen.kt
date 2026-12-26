package app.taskdav.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Backup
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Event
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.taskdav.R
import app.taskdav.ui.common.CompactHeader
import app.taskdav.ui.common.DockScrollPadding
import app.taskdav.ui.common.SectionLabel
import app.taskdav.ui.common.SettingsGlyph

@Composable
fun SettingsHubScreen(
    onSyncing: () -> Unit,
    onAppearance: () -> Unit,
    onExport: () -> Unit,
    onHolidays: () -> Unit = {},
    onPrivacy: () -> Unit,
    onCredits: () -> Unit,
    onDefaults: () -> Unit = {},
    onSources: () -> Unit = {},
    onTemplates: () -> Unit = {},
    onBackup: () -> Unit = {},
    onSyncLog: () -> Unit = {},
    onBack: (() -> Unit)? = null,
) {
    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
    ) { _ ->
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = DockScrollPadding,
        ) {
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (onBack != null) {
                        IconButton(onClick = onBack) {
                            Icon(
                                Icons.AutoMirrored.Filled.ArrowBack,
                                contentDescription = stringResource(R.string.back),
                            )
                        }
                    }
                    CompactHeader(
                        title = stringResource(R.string.settings_title),
                        modifier = Modifier.weight(1f),
                    )
                }
            }

            item { SectionLabel(stringResource(R.string.settings_group_account)) }
            item {
                SettingsHubItem(
                    stringResource(R.string.settings_syncing),
                    stringResource(R.string.settings_syncing_sub),
                    Icons.Default.Sync,
                    onSyncing,
                )
            }

            item { SectionLabel(stringResource(R.string.settings_group_planning)) }
            item {
                SettingsHubItem(
                    stringResource(R.string.settings_defaults),
                    stringResource(R.string.settings_defaults_sub),
                    Icons.Default.Tune,
                    onDefaults,
                )
            }
            item {
                SettingsHubItem(
                    stringResource(R.string.settings_sources),
                    stringResource(R.string.settings_sources_sub),
                    Icons.Default.CalendarMonth,
                    onSources,
                )
            }
            item {
                SettingsHubItem(
                    stringResource(R.string.settings_holidays),
                    stringResource(R.string.settings_holidays_sub),
                    Icons.Default.Event,
                    onHolidays,
                )
            }
            item {
                SettingsHubItem(
                    stringResource(R.string.settings_templates),
                    stringResource(R.string.settings_templates_sub),
                    Icons.Default.ContentCopy,
                    onTemplates,
                )
            }

            item { SectionLabel(stringResource(R.string.settings_group_app)) }
            item {
                SettingsHubItem(
                    stringResource(R.string.settings_appearance),
                    stringResource(R.string.settings_appearance_sub),
                    Icons.Default.Palette,
                    onAppearance,
                )
            }

            item { SectionLabel(stringResource(R.string.settings_group_data)) }
            item {
                SettingsHubItem(
                    stringResource(R.string.settings_backup),
                    stringResource(R.string.settings_backup_sub),
                    Icons.Default.Backup,
                    onBackup,
                )
            }
            item {
                SettingsHubItem(
                    stringResource(R.string.settings_synclog),
                    stringResource(R.string.settings_synclog_sub),
                    Icons.Default.Sync,
                    onSyncLog,
                )
            }
            item {
                SettingsHubItem(
                    stringResource(R.string.settings_export),
                    stringResource(R.string.settings_export_sub),
                    Icons.Default.Share,
                    onExport,
                )
            }

            item { SectionLabel(stringResource(R.string.settings_group_about)) }
            item {
                SettingsHubItem(
                    stringResource(R.string.settings_privacy),
                    stringResource(R.string.settings_privacy_sub),
                    Icons.Default.Lock,
                    onPrivacy,
                )
            }
            item {
                SettingsHubItem(
                    stringResource(R.string.settings_credits),
                    stringResource(R.string.settings_credits_sub),
                    Icons.Default.Info,
                    onCredits,
                )
            }
        }
    }
}

@Composable
private fun SettingsHubItem(
    title: String,
    subtitle: String,
    icon: ImageVector,
    onClick: () -> Unit,
) {
    Surface(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
        color = MaterialTheme.colorScheme.background,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            SettingsGlyph(icon = icon)
            Column(modifier = Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.bodyLarge)
                Text(
                    subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Icon(
                Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier,
            )
        }
    }
}
