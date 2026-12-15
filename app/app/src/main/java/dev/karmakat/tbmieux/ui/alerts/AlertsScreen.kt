package dev.karmakat.tbmieux.ui.alerts

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.karmakat.tbmieux.R
import dev.karmakat.tbmieux.domain.RefreshProblem
import dev.karmakat.tbmieux.ui.common.AlertCard
import dev.karmakat.tbmieux.ui.common.AlertTextFormatter
import dev.karmakat.tbmieux.ui.common.DepartureTextFormatter
import dev.karmakat.tbmieux.ui.common.LineBadge
import dev.karmakat.tbmieux.ui.common.SectionTitle
import dev.karmakat.tbmieux.ui.common.UnavailableNotice
import androidx.compose.ui.platform.testTag
import dev.karmakat.tbmieux.ui.common.rememberAlertTextFormatter
import dev.karmakat.tbmieux.ui.common.rememberDepartureTextFormatter

@Composable
fun AlertsRoute(viewModel: AlertsViewModel, onBack: () -> Unit) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    // Ouverture de l'écran : actualisation limitée par le plafond de 5 min (le tirer pour rafraîchir le contourne).
    LifecycleEventEffect(Lifecycle.Event.ON_START) { viewModel.onScreenStarted() }
    AlertsScreen(
        state = state,
        formatter = rememberDepartureTextFormatter(),
        alertFormatter = rememberAlertTextFormatter(),
        onBack = onBack,
        onRefresh = viewModel::refresh,
        onShowAllLines = viewModel::setShowAllLines,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AlertsScreen(
    state: AlertsUiState,
    formatter: DepartureTextFormatter,
    alertFormatter: AlertTextFormatter,
    onBack: () -> Unit,
    onRefresh: () -> Unit,
    onShowAllLines: (Boolean) -> Unit,
) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.alerts_title)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.action_back))
                    }
                },
            )
        },
    ) { innerPadding ->
        if (!state.loaded) {
            Box(Modifier.fillMaxSize().padding(innerPadding), contentAlignment = Alignment.Center) {
                val loading = stringResource(R.string.favorites_loading)
                CircularProgressIndicator(modifier = Modifier.semantics { contentDescription = loading })
            }
            return@Scaffold
        }
        val layoutDirection = LocalLayoutDirection.current
        Column(
            modifier = Modifier.fillMaxSize().padding(
                start = innerPadding.calculateStartPadding(layoutDirection),
                end = innerPadding.calculateEndPadding(layoutDirection),
                top = innerPadding.calculateTopPadding(),
            ),
        ) {
            AllLinesSwitch(state.showAllLines, onShowAllLines)
            StatusHeader(state, formatter)
            PullToRefreshBox(
                isRefreshing = state.refreshing,
                onRefresh = onRefresh,
                modifier = Modifier.weight(1f).fillMaxWidth(),
            ) {
                AlertsList(state, alertFormatter, PaddingValues(bottom = innerPadding.calculateBottomPadding() + 16.dp), onRetry = onRefresh)
            }
        }
    }
}

/** Interrupteur « Toutes les lignes du réseau » : une seule cible, annoncée comme interrupteur par TalkBack. */
@Composable
private fun AllLinesSwitch(checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .toggleable(value = checked, role = Role.Switch, onValueChange = onCheckedChange)
            .heightIn(min = 48.dp)
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = stringResource(R.string.alerts_all_lines),
            modifier = Modifier.weight(1f),
            style = MaterialTheme.typography.bodyLarge,
        )
        Switch(checked = checked, onCheckedChange = null)
    }
}

/** Repère de test de l'état « Données indisponibles » de E4. */
internal const val ALERTS_UNAVAILABLE_TAG = "alerts-unavailable"

/** Âge de la dernière récupération, et bandeau non bloquant « hors ligne » / « données anciennes » (cache conservé). */
@Composable
private fun StatusHeader(state: AlertsUiState, formatter: DepartureTextFormatter) {
    val age = state.age
    val banner = when {
        // Rien de chargé : l'état « Données indisponibles » de la liste dit déjà tout.
        state.unavailable -> null
        state.problem != null -> formatter.refreshProblem(RefreshProblem(state.problem, partial = false), age)
        state.stale && age != null -> stringResource(R.string.alerts_stale, formatter.age(age))
        else -> null
    }
    Column(modifier = Modifier.fillMaxWidth()) {
        if (banner != null) {
            Surface(
                modifier = Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite },
                color = MaterialTheme.colorScheme.errorContainer,
                contentColor = MaterialTheme.colorScheme.onErrorContainer,
            ) {
                Text(banner, modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp), style = MaterialTheme.typography.bodySmall)
            }
        }
        if (age != null) {
            val spoken = formatter.updatedSpoken(age)
            Text(
                text = formatter.updated(age),
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp).semantics { contentDescription = spoken },
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.End,
            )
        }
    }
}

@Composable
private fun AlertsList(state: AlertsUiState, formatter: AlertTextFormatter, contentPadding: PaddingValues, onRetry: () -> Unit) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = contentPadding,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (state.groups.isEmpty() && state.messages.isEmpty()) {
            if (state.unavailable) {
                item { UnavailableNotice(checkNotNull(state.problem), onRetry = onRetry, retryEnabled = !state.refreshing, modifier = Modifier.testTag(ALERTS_UNAVAILABLE_TAG)) }
            } else {
                item { EmptyState(state) }
            }
            return@LazyColumn
        }
        if (state.messages.isNotEmpty()) {
            // Mode réseau : section dédiée ; mode favoris : liste unique de messages sans en-tête.
            if (state.showAllLines) {
                item(key = "section-multi") { SectionTitle(stringResource(R.string.alerts_section_multi), Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) }
            }
            items(state.messages, key = { "message-${it.alert.id}" }) { message ->
                AlertCard(message.alert, state.now, formatter, Modifier.padding(horizontal = 16.dp), lineCodes = message.lineCodes)
            }
        }
        val firstOther = state.groups.indexOfFirst { !it.isFavoriteLine }
        state.groups.forEachIndexed { index, group ->
            // Les en-têtes de section n'ont de sens que lorsque les deux familles de lignes sont présentes.
            if (index == 0 && group.isFavoriteLine) {
                item(key = "section-favorites") { SectionTitle(stringResource(R.string.alerts_section_favorites), Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) }
            }
            if (index == firstOther) {
                item(key = "section-others") { SectionTitle(stringResource(R.string.alerts_section_others), Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) }
            }
            item(key = "line-${group.lineRef}") { LineHeader(group) }
            items(group.alerts, key = { "alert-${it.id}-${it.lineRef}" }) { alert ->
                AlertCard(alert, state.now, formatter, Modifier.padding(horizontal = 16.dp))
            }
        }
    }
}

@Composable
private fun LineHeader(group: LineAlerts) {
    val title = stringResource(if (group.known) R.string.alerts_line_title else R.string.alerts_line_unknown, group.code)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp)
            .semantics(mergeDescendants = true) { heading() },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        LineBadge(code = group.code)
        Column(modifier = Modifier.padding(start = 12.dp)) {
            Text(text = title, style = MaterialTheme.typography.titleMedium)
            group.name?.takeIf { it.isNotBlank() }?.let {
                Text(text = it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

/** Liste vide : jamais chargé, pas de favori, ou vraiment rien à signaler. Reste défilable pour tirer pour rafraîchir. */
@Composable
private fun EmptyState(state: AlertsUiState) {
    val (title, hint) = when {
        state.age == null -> stringResource(R.string.alerts_not_loaded) to stringResource(R.string.alerts_not_loaded_hint)
        state.showAllLines -> stringResource(R.string.alerts_empty_all) to null
        !state.hasFavorites -> stringResource(R.string.alerts_empty_favorites) to stringResource(R.string.alerts_no_favorites)
        else -> stringResource(R.string.alerts_empty_favorites) to null
    }
    Column(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 32.dp, vertical = 48.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(text = title, modifier = Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center)
        hint?.let {
            Text(text = it, modifier = Modifier.padding(top = 8.dp), style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center)
        }
    }
}
