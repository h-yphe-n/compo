package app.taskdav.ui.settings

import android.app.Application
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import app.taskdav.R
import app.taskdav.TaskDavApp
import app.taskdav.data.CollectionEntity
import app.taskdav.domain.Holiday
import app.taskdav.caldav.FriendlyErrors
import app.taskdav.domain.HolidayService
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.Calendar
import java.util.Locale

data class HolidayUiState(
    val country: String = HolidayService.countries.firstOrNull { it == Locale.getDefault().country } ?: "DE",
    val loading: Boolean = false,
    /** Holidays of the last download, waiting to be saved. */
    val downloaded: List<Holiday>? = null,
    val regions: List<String> = emptyList(),
    val region: String? = null,
    val message: String? = null,
    val error: String? = null,
)

class HolidayViewModel(application: Application) : AndroidViewModel(application) {
    private val db = (application as TaskDavApp).database
    private val _ui = MutableStateFlow(HolidayUiState())
    val ui: StateFlow<HolidayUiState> = _ui

    val installed: StateFlow<List<CollectionEntity>> = db.collections().observeAll()
        .map { list -> list.filter { HolidayService.isHolidayCollection(it) } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    fun setCountry(code: String) {
        _ui.update { HolidayUiState(country = code) }
    }

    fun setRegion(region: String?) = _ui.update { it.copy(region = region) }

    /** Only called from the download button: this is the single place that talks to the network. */
    fun download() {
        val country = _ui.value.country
        _ui.update { it.copy(loading = true, error = null, message = null, downloaded = null) }
        viewModelScope.launch {
            try {
                val year = Calendar.getInstance().get(Calendar.YEAR)
                val holidays = HolidayService.download(country, (year..year + 5).toList())
                val regions = HolidayService.regionsIn(holidays)
                _ui.update {
                    it.copy(loading = false, downloaded = holidays, regions = regions, region = null)
                }
                // Without regional holidays there is nothing to choose: store right away
                if (regions.isEmpty()) save()
            } catch (e: Exception) {
                _ui.update { it.copy(loading = false, error = FriendlyErrors.exception(e)) }
            }
        }
    }

    fun save() {
        val state = _ui.value
        val holidays = state.downloaded ?: return
        viewModelScope.launch {
            val count = HolidayService.save(getApplication(), state.country, state.region, holidays)
            _ui.update { it.copy(downloaded = null, regions = emptyList(), region = null, message = count.toString()) }
        }
    }

    fun remove(id: Long) {
        viewModelScope.launch { HolidayService.remove(getApplication(), id) }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HolidaySettingsScreen(onBack: () -> Unit) {
    val vm: HolidayViewModel = viewModel()
    val ui by vm.ui.collectAsState()
    val installed by vm.installed.collectAsState()
    var countryMenu by remember { mutableStateOf(false) }
    var regionMenu by remember { mutableStateOf(false) }
    val locale = androidx.compose.ui.platform.LocalConfiguration.current.locales[0]
    val countries = remember(locale) {
        HolidayService.countries.sortedBy { HolidayService.countryName(it, locale) }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.holidays_title)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.back))
                    }
                },
            )
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                stringResource(R.string.holidays_privacy_note),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            Text(stringResource(R.string.holidays_country), style = MaterialTheme.typography.titleSmall)
            Box {
                OutlinedButton(onClick = { countryMenu = true }, modifier = Modifier.fillMaxWidth()) {
                    Text(HolidayService.countryName(ui.country, locale), modifier = Modifier.weight(1f))
                    Text("▾")
                }
                DropdownMenu(expanded = countryMenu, onDismissRequest = { countryMenu = false }) {
                    countries.forEach { code ->
                        DropdownMenuItem(
                            text = { Text(HolidayService.countryName(code, locale)) },
                            onClick = {
                                countryMenu = false
                                vm.setCountry(code)
                            },
                        )
                    }
                }
            }

            Button(onClick = vm::download, enabled = !ui.loading, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(if (ui.loading) R.string.holidays_loading else R.string.holidays_download))
            }

            ui.error?.let {
                Text(
                    stringResource(R.string.holidays_error, it),
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
            ui.message?.let {
                Text(stringResource(R.string.holidays_saved, it), style = MaterialTheme.typography.bodyMedium)
            }

            if (ui.downloaded != null && ui.regions.isNotEmpty()) {
                Text(stringResource(R.string.holidays_region), style = MaterialTheme.typography.titleSmall)
                Box {
                    OutlinedButton(onClick = { regionMenu = true }, modifier = Modifier.fillMaxWidth()) {
                        Text(
                            ui.region?.let { HolidayService.regionName(it, locale) }
                                ?: stringResource(R.string.holidays_region_nationwide),
                            modifier = Modifier.weight(1f),
                        )
                        Text("▾")
                    }
                    DropdownMenu(expanded = regionMenu, onDismissRequest = { regionMenu = false }) {
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.holidays_region_nationwide)) },
                            onClick = {
                                regionMenu = false
                                vm.setRegion(null)
                            },
                        )
                        ui.regions.forEach { code ->
                            DropdownMenuItem(
                                text = { Text(HolidayService.regionName(code, locale)) },
                                onClick = {
                                    regionMenu = false
                                    vm.setRegion(code)
                                },
                            )
                        }
                    }
                }
                Button(onClick = vm::save, modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.holidays_save))
                }
            }

            if (installed.isNotEmpty()) {
                HorizontalDivider()
                Text(stringResource(R.string.holidays_installed), style = MaterialTheme.typography.titleSmall)
                installed.forEach { collection ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(collection.displayName, modifier = Modifier.weight(1f))
                        TextButton(onClick = { vm.remove(collection.id) }) {
                            Text(stringResource(R.string.holidays_remove), color = MaterialTheme.colorScheme.error)
                        }
                    }
                }
            }
        }
    }
}
