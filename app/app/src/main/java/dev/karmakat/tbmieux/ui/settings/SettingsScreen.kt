package dev.karmakat.tbmieux.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.karmakat.tbmieux.R
import dev.karmakat.tbmieux.data.api.DemoMode
import dev.karmakat.tbmieux.domain.ParisZone
import dev.karmakat.tbmieux.domain.ReferentielDownloadState
import dev.karmakat.tbmieux.domain.formatClock
import dev.karmakat.tbmieux.widget.BatteryOptimizationHelper
import dev.karmakat.tbmieux.widget.WidgetClickInfo
import dev.karmakat.tbmieux.widget.WidgetClickOutcome
import dev.karmakat.tbmieux.widget.WidgetRunInfo
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale
import kotlinx.coroutines.launch

/** @param openBatterySettings ouvre les réglages de batterie ; renvoie faux si rien ne s'ouvre (message affiché). */
@Composable
fun SettingsRoute(
    viewModel: SettingsViewModel,
    versionName: String,
    onBack: () -> Unit,
    openBatterySettings: (() -> Boolean)? = null,
    debugSection: (@Composable () -> Unit)? = null,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val helper = remember(context) { BatteryOptimizationHelper(context) }
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val openFailed = stringResource(R.string.settings_battery_open_failed)
    // Retour des réglages système : l'exemption a pu être accordée.
    LifecycleEventEffect(Lifecycle.Event.ON_START) { viewModel.refreshBatteryStatus() }
    SettingsScreen(
        state = state,
        versionName = versionName,
        snackbarHostState = snackbarHostState,
        onBack = onBack,
        onUpdateNow = viewModel::updateNow,
        onOpenBatterySettings = {
            val opened = (openBatterySettings ?: helper::openSettings).invoke()
            if (!opened) scope.launch { snackbarHostState.showSnackbar(openFailed) }
        },
        onRestoreBanner = viewModel::restoreBanner,
        onSelectLiveRefresh = viewModel::setLiveRefreshSeconds,
        debugSection = debugSection,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    state: SettingsUiState,
    versionName: String,
    snackbarHostState: SnackbarHostState,
    onBack: () -> Unit,
    onUpdateNow: () -> Unit,
    onOpenBatterySettings: () -> Unit,
    onRestoreBanner: () -> Unit,
    onSelectLiveRefresh: (Int) -> Unit,
    debugSection: (@Composable () -> Unit)? = null,
) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.settings_title)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.action_back))
                    }
                },
            )
        },
        snackbarHost = { SnackbarHost(snackbarHostState) },
    ) { innerPadding ->
        Column(
            modifier = Modifier.fillMaxSize().padding(innerPadding).verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            ReferentielSection(state, onUpdateNow)
            HorizontalDivider()
            LiveRefreshSection(state.liveRefreshSeconds, onSelectLiveRefresh)
            HorizontalDivider()
            WidgetsSection(state.widgetRun, state.widgetClick)
            HorizontalDivider()
            BatterySection(state, onOpenBatterySettings, onRestoreBanner)
            HorizontalDivider()
            AboutSection(versionName)
            if (debugSection != null) {
                HorizontalDivider()
                debugSection()
            }
        }
    }
}

@Composable
private fun SectionHeading(text: String) {
    Text(text, style = MaterialTheme.typography.titleMedium, modifier = Modifier.semantics { heading() })
}

@Composable
private fun Body(text: String, modifier: Modifier = Modifier) {
    Text(text, style = MaterialTheme.typography.bodyMedium, modifier = modifier)
}

@Composable
private fun ReferentielSection(state: SettingsUiState, onUpdateNow: () -> Unit) {
    SectionHeading(stringResource(R.string.settings_section_referentiel))
    Body(
        stringResource(
            R.string.settings_referentiel_counts,
            pluralStringResource(R.plurals.settings_lines_count, state.lineCount, state.lineCount),
            pluralStringResource(R.plurals.settings_stops_count, state.stopPointCount, state.stopPointCount),
        ),
    )
    val updated = state.referentielUpdated
    Body(
        if (updated == null) {
            stringResource(R.string.settings_referentiel_never)
        } else {
            val formatted = DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM).withLocale(Locale.FRANCE).withZone(ParisZone).format(updated)
            stringResource(R.string.settings_referentiel_updated, formatted)
        },
    )
    Body(stringResource(R.string.settings_referentiel_hint))
    when (state.download) {
        ReferentielDownloadState.Downloading -> Body(stringResource(R.string.settings_update_downloading))
        ReferentielDownloadState.WaitingForNetwork -> Body(stringResource(R.string.settings_update_waiting))
        ReferentielDownloadState.Failed -> Body(stringResource(R.string.settings_update_failed))
        ReferentielDownloadState.Unknown -> Unit
    }
    Button(onClick = onUpdateNow, enabled = !state.updating, modifier = Modifier.fillMaxWidth()) {
        Text(stringResource(R.string.settings_update_now))
    }
}

@Composable
private fun LiveRefreshSection(selectedSeconds: Int, onSelect: (Int) -> Unit) {
    SectionHeading(stringResource(R.string.settings_section_live_refresh))
    Body(stringResource(R.string.settings_live_refresh_help))
    Column(modifier = Modifier.selectableGroup()) {
        for (seconds in LIVE_REFRESH_CHOICES) {
            val label = stringResource(liveRefreshLabel(seconds))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .selectable(selected = seconds == selectedSeconds, role = Role.RadioButton, onClick = { onSelect(seconds) }),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                RadioButton(selected = seconds == selectedSeconds, onClick = null)
                Text(label, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(start = 12.dp))
            }
        }
    }
}

private fun liveRefreshLabel(seconds: Int): Int = when (seconds) {
    0 -> R.string.settings_live_refresh_off
    15 -> R.string.settings_live_refresh_15s
    30 -> R.string.settings_live_refresh_30s
    60 -> R.string.settings_live_refresh_1min
    120 -> R.string.settings_live_refresh_2min
    else -> R.string.settings_live_refresh_5min
}

@Composable
private fun WidgetsSection(run: WidgetRunInfo?, click: WidgetClickInfo?) {
    SectionHeading(stringResource(R.string.settings_section_widgets))
    Body(stringResource(R.string.settings_widgets_info))
    Body(
        if (click == null) {
            stringResource(R.string.settings_widgets_click_never)
        } else {
            val time = click.at.atZone(ParisZone).toLocalTime().withNano(0).toString()
            val outcome = stringResource(
                when (click.outcome) {
                    WidgetClickOutcome.RECEIVED -> R.string.settings_widgets_click_received
                    WidgetClickOutcome.STARTED -> R.string.settings_widgets_click_started
                    WidgetClickOutcome.IGNORED_BUSY -> R.string.settings_widgets_click_busy
                },
            )
            stringResource(R.string.settings_widgets_click, time, outcome)
        },
    )
    Body(
        if (run == null) {
            stringResource(R.string.settings_widgets_run_never)
        } else {
            val time = run.at.atZone(ParisZone).toLocalTime().withSecond(0).withNano(0).formatClock()
            val origin = stringResource(if (run.forced) R.string.settings_widgets_run_manual else R.string.settings_widgets_run_auto)
            val result = stringResource(if (run.succeeded) R.string.settings_widgets_run_ok else R.string.settings_widgets_run_failed)
            stringResource(R.string.settings_widgets_run, time, origin, result)
        },
    )
}

@Composable
private fun BatterySection(state: SettingsUiState, onOpenSettings: () -> Unit, onRestoreBanner: () -> Unit) {
    SectionHeading(stringResource(R.string.settings_section_battery))
    Body(stringResource(if (state.batteryExempt) R.string.settings_battery_exempt else R.string.settings_battery_not_exempt))
    Body(stringResource(R.string.battery_help_intro))
    Body(stringResource(R.string.battery_help_step_battery))
    Body(stringResource(R.string.battery_help_step_autostart))
    Body(stringResource(R.string.battery_help_step_lock))
    Body(stringResource(R.string.battery_help_reliable))
    OutlinedButton(onClick = onOpenSettings, modifier = Modifier.fillMaxWidth()) {
        Text(stringResource(R.string.settings_battery_open))
    }
    Body(stringResource(R.string.settings_banner_visible_rule))
    if (state.bannerDismissed) {
        Body(stringResource(R.string.settings_banner_hidden))
        OutlinedButton(onClick = onRestoreBanner, modifier = Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.settings_banner_restore))
        }
    }
}

@Composable
private fun AboutSection(versionName: String) {
    SectionHeading(stringResource(R.string.settings_section_about))
    Body(stringResource(R.string.settings_about_version, versionName))
    Body(stringResource(R.string.settings_about_data))
    Body(stringResource(R.string.settings_about_license))
    Body(stringResource(R.string.settings_about_disclaimer))
}

/** Build debug seulement : interrupteur du mode démo hors ligne (réponses d'exemple de `specs/exemples`, aucun appel à TBM). */
@Composable
fun DemoModeSection(onChanged: () -> Unit) {
    val context = LocalContext.current
    val demo = remember(context) { DemoMode(context) }
    var enabled by remember { mutableStateOf(demo.enabled) }
    SectionHeading(stringResource(R.string.settings_demo_title))
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(stringResource(R.string.settings_demo_switch), modifier = Modifier.weight(1f))
        Switch(
            checked = enabled,
            onCheckedChange = {
                enabled = it
                demo.enabled = it
                onChanged()
            },
        )
    }
    Body(stringResource(R.string.settings_demo_help))
}
