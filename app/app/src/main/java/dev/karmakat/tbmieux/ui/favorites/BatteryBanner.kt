package dev.karmakat.tbmieux.ui.favorites

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import dev.karmakat.tbmieux.R
import dev.karmakat.tbmieux.domain.WidgetConfigRepository
import dev.karmakat.tbmieux.widget.BatteryBannerPreferences
import dev.karmakat.tbmieux.widget.BatteryOptimizationStatus
import dev.karmakat.tbmieux.widget.shouldShowBatteryBanner
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/**
 * Bandeau d'aide de l'écran E1 : visible seulement si au moins un widget est configuré, que l'exemption d'optimisation de
 * batterie n'est pas accordée et que l'utilisateur ne l'a pas écarté. L'état de l'exemption est relu à chaque retour
 * au premier plan ([refreshStatus]) : l'utilisateur revient des réglages.
 */
class BatteryBannerViewModel(
    widgetConfig: WidgetConfigRepository,
    private val status: BatteryOptimizationStatus,
    private val preferences: BatteryBannerPreferences,
) : ViewModel() {

    private val exempt = MutableStateFlow(status.isIgnoringBatteryOptimizations())

    val visible: StateFlow<Boolean> = combine(
        widgetConfig.observeConfiguredWidgetIds().map { it.size },
        exempt,
        preferences.dismissed,
    ) { count, exempt, dismissed -> shouldShowBatteryBanner(count, exempt, dismissed) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)

    fun refreshStatus() {
        exempt.value = status.isIgnoringBatteryOptimizations()
    }

    fun dismiss() {
        viewModelScope.launch { preferences.setDismissed() }
    }
}

/** Bandeau + boîte de dialogue d'aide (réglages Xiaomi). [openSettings] ouvre les réglages de batterie. */
@Composable
fun BatteryBannerHost(viewModel: BatteryBannerViewModel, openSettings: () -> Unit) {
    val visible by viewModel.visible.collectAsStateWithLifecycle()
    var helpShown by rememberSaveable { mutableStateOf(false) }
    if (visible) {
        BatteryBanner(onHelp = { helpShown = true }, onDismiss = viewModel::dismiss)
    }
    if (helpShown) {
        BatteryHelpDialog(onOpenSettings = openSettings, onClose = { helpShown = false })
    }
}

@Composable
fun BatteryBanner(onHelp: () -> Unit, onDismiss: () -> Unit, modifier: Modifier = Modifier) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        color = MaterialTheme.colorScheme.tertiaryContainer,
        contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
    ) {
        Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
            Text(stringResource(R.string.battery_banner_title), style = MaterialTheme.typography.titleSmall)
            Text(stringResource(R.string.battery_banner_message), style = MaterialTheme.typography.bodySmall)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TextButton(onClick = onDismiss) { Text(stringResource(R.string.battery_banner_dismiss)) }
                TextButton(onClick = onHelp) { Text(stringResource(R.string.battery_banner_help)) }
            }
        }
    }
}

@Composable
fun BatteryHelpDialog(onOpenSettings: () -> Unit, onClose: () -> Unit) {
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(stringResource(R.string.battery_help_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.battery_help_intro))
                Text(stringResource(R.string.battery_help_step_battery))
                Text(stringResource(R.string.battery_help_step_autostart))
                Text(stringResource(R.string.battery_help_step_lock))
                Text(stringResource(R.string.battery_help_reliable), style = MaterialTheme.typography.bodyMedium)
            }
        },
        confirmButton = { TextButton(onClick = onOpenSettings) { Text(stringResource(R.string.battery_help_open_settings)) } },
        dismissButton = { TextButton(onClick = onClose) { Text(stringResource(R.string.battery_help_close)) } },
    )
}
