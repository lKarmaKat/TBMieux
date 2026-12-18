package dev.karmakat.tbmieux.ui.detail

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.ui.res.painterResource
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.semantics.heading
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.karmakat.tbmieux.R
import dev.karmakat.tbmieux.domain.AlertChannel
import dev.karmakat.tbmieux.domain.DepartureDisplay
import dev.karmakat.tbmieux.domain.EmptyReason
import dev.karmakat.tbmieux.domain.Favorite
import dev.karmakat.tbmieux.domain.FavoriteDepartures
import dev.karmakat.tbmieux.domain.TimeLabel
import dev.karmakat.tbmieux.widget.PinResult
import dev.karmakat.tbmieux.domain.formatClock
import dev.karmakat.tbmieux.ui.common.AlertCard
import dev.karmakat.tbmieux.ui.common.AlertTextFormatter
import dev.karmakat.tbmieux.ui.common.DepartureTextFormatter
import dev.karmakat.tbmieux.ui.common.SectionTitle
import dev.karmakat.tbmieux.ui.common.rememberAlertTextFormatter
import dev.karmakat.tbmieux.ui.common.LineBadge
import dev.karmakat.tbmieux.ui.common.UnavailableNotice
import dev.karmakat.tbmieux.ui.common.rememberDepartureTextFormatter
import dev.karmakat.tbmieux.ui.favorites.DirectionSuspectLabel
import dev.karmakat.tbmieux.domain.RefreshProblem

@Composable
fun FavoriteDetailRoute(viewModel: FavoriteDetailViewModel, onClose: () -> Unit, onShowOnMap: (Favorite) -> Unit = {}) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val formatter = rememberDepartureTextFormatter()
    val alertFormatter = rememberAlertTextFormatter()

    LifecycleEventEffect(Lifecycle.Event.ON_START) { viewModel.onScreenStarted() }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { viewModel.onScreenStopped() }
    // Favori supprimé (ici ou ailleurs) : l'écran se referme une seule fois, par ce chemin unique.
    LaunchedEffect(state is FavoriteDetailUiState.NotFound) {
        if (state is FavoriteDetailUiState.NotFound) onClose()
    }

    FavoriteDetailScreen(
        state = state,
        formatter = formatter,
        alertFormatter = alertFormatter,
        onBack = onClose,
        onRefresh = viewModel::refresh,
        onDelete = viewModel::delete,
        onAddWidget = viewModel::addWidget,
        onShowOnMap = { (state as? FavoriteDetailUiState.Content)?.let { onShowOnMap(it.favorite) } },
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FavoriteDetailScreen(
    state: FavoriteDetailUiState,
    formatter: DepartureTextFormatter,
    alertFormatter: AlertTextFormatter,
    onBack: () -> Unit,
    onRefresh: () -> Unit,
    onDelete: () -> Unit,
    onAddWidget: () -> Unit = {},
    onShowOnMap: () -> Unit = {},
) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.detail_title)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.action_back))
                    }
                },
            )
        },
    ) { innerPadding ->
        when (state) {
            FavoriteDetailUiState.Loading -> Box(Modifier.fillMaxSize().padding(innerPadding), contentAlignment = Alignment.Center) {
                val loading = stringResource(R.string.favorites_loading)
                CircularProgressIndicator(modifier = Modifier.semantics { contentDescription = loading })
            }
            FavoriteDetailUiState.NotFound -> Box(Modifier.fillMaxSize().padding(innerPadding), contentAlignment = Alignment.Center) {
                Text(stringResource(R.string.detail_not_found))
            }
            is FavoriteDetailUiState.Content -> PullToRefreshBox(
                isRefreshing = state.refreshing,
                onRefresh = onRefresh,
                modifier = Modifier.fillMaxSize().padding(innerPadding),
            ) {
                DetailContent(state, formatter, alertFormatter, onDelete, onAddWidget, onRefresh, onShowOnMap)
            }
        }
    }
}

@Composable
private fun DetailContent(
    state: FavoriteDetailUiState.Content,
    formatter: DepartureTextFormatter,
    alertFormatter: AlertTextFormatter,
    onDelete: () -> Unit,
    onAddWidget: () -> Unit,
    onRetry: () -> Unit,
    onShowOnMap: () -> Unit,
) {
    val favorite = state.favorite
    val departures = state.departures
    var confirming by rememberSaveable { mutableStateOf(false) }

    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        FavoriteHeader(favorite)
        if (favorite.obsolete) ObsoleteNotice(onDelete = { confirming = true })
        departures.age?.takeIf { !favorite.obsolete }?.let { age ->
            val spokenUpdate = formatter.updatedSpoken(age)
            Text(
                text = formatter.updated(age),
                modifier = Modifier.semantics { contentDescription = spokenUpdate },
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        // Rien en cache et la récupération échoue : « Données indisponibles » + « Réessayer » (la donnée en cache, elle, reste affichée sans bloquer).
        val unavailable = !favorite.obsolete && state.problem != null && !departures.hasData
        if (unavailable) {
            UnavailableNotice(state.problem!!.failure, onRetry = onRetry, modifier = Modifier.testTag(DETAIL_UNAVAILABLE_TAG))
        } else if (!favorite.obsolete) {
            state.problem?.let { RefreshProblemBanner(it, departures, formatter) }
        }
        if (departures.directionSuspect && !favorite.obsolete) {
            Surface(shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.errorContainer) {
                Column(Modifier.padding(12.dp)) {
                    DirectionSuspectLabel(Modifier.padding(top = 0.dp))
                    Text(
                        text = stringResource(R.string.detail_suspect_message, favorite.directionLabel),
                        modifier = Modifier.padding(top = 4.dp),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                    )
                }
            }
        }
        // Une perturbation active passe avant les passages (elle peut les rendre caducs) ; sinon la section vient après.
        val perturbed = state.alerts.any { it.channel == AlertChannel.Perturbation }
        if (perturbed) AlertsSection(state, alertFormatter)
        if (!favorite.obsolete && !unavailable) {
            Text(
                stringResource(R.string.detail_next_departures),
                modifier = Modifier.semantics { heading() },
                style = MaterialTheme.typography.titleMedium,
            )
            DepartureList(departures, formatter)
        }
        if (!perturbed) AlertsSection(state, alertFormatter)
        if (!favorite.obsolete) {
            val mapDescription = stringResource(R.string.detail_show_on_map_description, favorite.stopName)
            OutlinedButton(
                onClick = onShowOnMap,
                modifier = Modifier.fillMaxWidth().defaultMinSize(minHeight = 48.dp).testTag(DETAIL_SHOW_ON_MAP_TAG).clearAndSetSemantics {
                    contentDescription = mapDescription
                    role = Role.Button
                    onClick { onShowOnMap(); true }
                },
            ) {
                Text(stringResource(R.string.detail_show_on_map))
            }
            OutlinedButton(onClick = onAddWidget, modifier = Modifier.fillMaxWidth().padding(top = 8.dp)) {
                Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.padding(end = 8.dp))
                Text(stringResource(R.string.detail_add_widget))
            }
        }
        state.widgetPinProblem?.let { problem ->
            Text(
                text = stringResource(if (problem == PinResult.Unsupported) R.string.detail_add_widget_unsupported else R.string.detail_add_widget_failed),
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.error,
            )
        }
        OutlinedButton(
            onClick = { confirming = true },
            modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
        ) {
            Icon(Icons.Default.Delete, contentDescription = null, modifier = Modifier.padding(end = 8.dp))
            Text(stringResource(R.string.detail_delete))
        }
    }

    if (confirming) {
        AlertDialog(
            onDismissRequest = { confirming = false },
            title = { Text(stringResource(R.string.detail_delete_confirm_title)) },
            text = {
                Text(
                    stringResource(
                        R.string.detail_delete_confirm_message,
                        favorite.lineCode,
                        favorite.stopName,
                        favorite.directionLabel,
                    ),
                )
            },
            confirmButton = {
                TextButton(onClick = { confirming = false; onDelete() }) { Text(stringResource(R.string.detail_delete_confirm)) }
            },
            dismissButton = {
                TextButton(onClick = { confirming = false }) { Text(stringResource(R.string.action_cancel)) }
            },
        )
    }
}

/** Messages actifs sur la ligne du favori (une ligne entière : un message peut toucher un autre tronçon). */
@Composable
private fun AlertsSection(state: FavoriteDetailUiState.Content, formatter: AlertTextFormatter) {
    val age = state.alertAge
    val stale = age?.dimmed == true
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SectionTitle(stringResource(R.string.detail_alerts_title))
        // Messages de plus de 15 min : âge affiché, grisé ; « rien à signaler » n'est plus présenté comme à jour.
        if (stale && age != null && state.alerts.isNotEmpty()) {
            val spoken = formatter.messagesUpdatedSpoken(age)
            Text(
                text = formatter.messagesUpdated(age),
                modifier = Modifier.alpha(0.8f).semantics { contentDescription = spoken },
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        when {
            state.alerts.isNotEmpty() -> {
                state.alerts.forEach { alert -> AlertCard(alert, state.now, formatter) }
                Text(
                    text = stringResource(R.string.detail_alerts_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            state.alertsLoaded -> Text(
                text = if (stale && age != null) formatter.noneKnownStale(age) else stringResource(R.string.detail_alerts_none),
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            else -> Text(
                text = stringResource(R.string.detail_alerts_not_loaded),
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/** Repère de test de l'état « Données indisponibles » de E3. */
internal const val DETAIL_UNAVAILABLE_TAG = "detail-unavailable"
const val DETAIL_SHOW_ON_MAP_TAG = "detail_show_on_map"

/** Favori obsolète : message et proposition de suppression (avec la confirmation habituelle) ; aucune requête réseau. */
@Composable
private fun ObsoleteNotice(onDelete: () -> Unit) {
    Surface(shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.errorContainer) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                text = stringResource(R.string.favorite_obsolete),
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onErrorContainer,
            )
            Text(
                text = stringResource(R.string.favorite_obsolete_hint),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onErrorContainer,
            )
            Button(onClick = onDelete, modifier = Modifier.padding(top = 4.dp)) { Text(stringResource(R.string.detail_delete)) }
        }
    }
}

@Composable
private fun FavoriteHeader(favorite: Favorite) {
    val description = stringResource(
        R.string.favorites_item_description,
        favorite.lineCode,
        favorite.stopName,
        favorite.directionLabel,
    )
    Row(
        modifier = Modifier.fillMaxWidth().semantics(mergeDescendants = true) { contentDescription = description },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        LineBadge(code = favorite.lineCode)
        Column(modifier = Modifier.padding(start = 12.dp)) {
            Text(favorite.stopName, style = MaterialTheme.typography.titleLarge)
            Text(
                favorite.directionLabel,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun RefreshProblemBanner(problem: RefreshProblem, departures: FavoriteDepartures, formatter: DepartureTextFormatter) {
    val message = formatter.refreshProblem(problem, departures.age)
    Surface(
        modifier = Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite },
        shape = MaterialTheme.shapes.small,
        color = MaterialTheme.colorScheme.errorContainer,
        contentColor = MaterialTheme.colorScheme.onErrorContainer,
    ) {
        Text(message, modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp), style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
private fun DepartureList(departures: FavoriteDepartures, formatter: DepartureTextFormatter) {
    val dimmed = departures.age?.dimmed == true
    if (departures.departures.isEmpty()) {
        val text = when {
            !departures.hasData -> stringResource(R.string.departure_no_data)
            departures.emptyReason == EmptyReason.OutOfDate -> stringResource(R.string.departure_out_of_date)
            else -> stringResource(R.string.departure_none)
        }
        Text(text, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        return
    }
    Column(modifier = Modifier.alpha(if (dimmed) 0.8f else 1f)) {
        departures.departures.forEachIndexed { index, departure ->
            if (index > 0) HorizontalDivider()
            DepartureRow(departure, formatter)
        }
    }
}

/** Heure prévue en grand, minutes restantes, écart avec le théorique ; ou horaire théorique seul, signalé. */
@Composable
private fun DepartureRow(departure: DepartureDisplay, formatter: DepartureTextFormatter) {
    val clock = departure.clockTime.formatClock()
    val spoken = stringResource(R.string.detail_row_time, clock) + ", " + formatter.spoken(departure)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 10.dp)
            .clearAndSetSemantics { contentDescription = spoken },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (departure.realTime) {
            Text(
                text = clock,
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(end = 16.dp),
            )
        } else {
            // Horaire théorique seul : icône « pas de suivi » + heure en petit (le texte « Horaire théorique… » suit).
            Row(modifier = Modifier.padding(end = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    painter = painterResource(R.drawable.ic_no_tracking),
                    contentDescription = null,
                    modifier = Modifier.size(16.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = clock,
                    modifier = Modifier.padding(start = 4.dp),
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Column(modifier = Modifier.weight(1f)) {
            // Les minutes restantes n'apparaissent que si elles sont fiables (donnée récente, temps réel).
            if (departure.label !is TimeLabel.Clock) {
                if (formatter.isApproaching(departure)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(painter = painterResource(R.drawable.ic_approaching), contentDescription = null, modifier = Modifier.size(18.dp))
                        Text(formatter.short(departure), modifier = Modifier.padding(start = 4.dp), style = MaterialTheme.typography.bodyLarge)
                    }
                } else {
                    Text(formatter.short(departure), style = MaterialTheme.typography.bodyLarge)
                }
            }
            if (!departure.realTime) {
                Text(
                    stringResource(R.string.detail_row_theoretical),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            departure.deviationMinutes?.let { deviation ->
                Text(
                    text = formatter.deviationLong(deviation),
                    style = MaterialTheme.typography.bodySmall,
                    color = if (deviation > 0) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.tertiary,
                )
            }
        }
    }
}
