package dev.karmakat.tbmieux.ui.trips

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.karmakat.tbmieux.R
import dev.karmakat.tbmieux.domain.allUnavailable
import dev.karmakat.tbmieux.ui.common.LineBadge
import dev.karmakat.tbmieux.ui.common.UnavailableNotice

fun tripTabTag(number: Int) = "trip_tab_$number"
const val TRIP_PREVIOUS_TAG = "trip_previous"
const val TRIP_NEXT_TAG = "trip_next"
const val TRIP_FOOTER_TAG = "trip_footer"
const val TRIP_VIEW_MAP_TAG = "trip_view_map"

@Composable
fun TripDetailRoute(viewModel: TripDetailViewModel, onBack: () -> Unit, onOpenMap: () -> Unit = {}) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val presenter = remember(context) { TripDetailPresenter(context.resources) }
    LifecycleEventEffect(Lifecycle.Event.ON_START) { viewModel.onScreenStarted() }
    val model = remember(state) {
        state.trip?.let { presenter.present(it, state.result, state.selectedItinerary, state.selectedDepartures, state.now) }
    }
    TripDetailScreen(
        state = state,
        model = model,
        onBack = onBack,
        onRefresh = viewModel::refresh,
        onSelectItinerary = viewModel::selectItinerary,
        onPrevious = viewModel::showPrevious,
        onNext = viewModel::showNext,
        onOpenMap = onOpenMap,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TripDetailScreen(
    state: TripDetailUiState,
    model: TripDetailModel?,
    onBack: () -> Unit,
    onRefresh: () -> Unit,
    onSelectItinerary: (Int) -> Unit,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    onOpenMap: () -> Unit = {},
) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(state.trip?.name ?: stringResource(R.string.trip_detail_title), modifier = Modifier.semantics { heading() }) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.action_back))
                    }
                },
            )
        },
    ) { innerPadding ->
        val modifier = Modifier.fillMaxSize().padding(innerPadding)
        when {
            state.loading -> Box(modifier, contentAlignment = Alignment.Center) {
                val loading = stringResource(R.string.trip_form_loading)
                CircularProgressIndicator(modifier = Modifier.semantics { contentDescription = loading })
            }
            state.loadFailed -> CenteredMessage(modifier, stringResource(R.string.trip_detail_load_failed))
            state.missing || model == null -> CenteredMessage(modifier, stringResource(R.string.trip_detail_missing))
            else -> PullToRefreshBox(isRefreshing = state.refreshing, onRefresh = onRefresh, modifier = modifier) {
                Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    val mapDescription = stringResource(R.string.trip_view_on_map_description)
                    OutlinedButton(
                        onClick = onOpenMap,
                        modifier = Modifier.fillMaxWidth().defaultMinSize(minHeight = 48.dp).testTag(TRIP_VIEW_MAP_TAG).clearAndSetSemantics {
                            contentDescription = mapDescription
                            role = Role.Button
                            onClick { onOpenMap(); true }
                        },
                    ) { Text(stringResource(R.string.trip_view_on_map)) }
                    val result = state.result
                    val failure = state.failure
                    if (failure != null && (result == null || result.allUnavailable)) {
                        UnavailableNotice(failure, onRetry = onRefresh, retryEnabled = !state.refreshing)
                    } else if (result == null) {
                        Box(Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) {
                            val loading = stringResource(R.string.trip_detail_loading)
                            CircularProgressIndicator(modifier = Modifier.semantics { contentDescription = loading })
                        }
                    } else {
                        if (failure != null) {
                            Text(
                                stringResource(R.string.trip_detail_stale),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                            )
                        }
                        DetailBody(model, onSelectItinerary, onPrevious, onNext)
                    }
                }
            }
        }
    }
}

@Composable
private fun CenteredMessage(modifier: Modifier, text: String) {
    Box(modifier.padding(32.dp), contentAlignment = Alignment.Center) { Text(text, textAlign = TextAlign.Center) }
}

@Composable
private fun DetailBody(model: TripDetailModel, onSelectItinerary: (Int) -> Unit, onPrevious: () -> Unit, onNext: () -> Unit) {
    val tabsLabel = stringResource(R.string.trip_detail_tabs_label)
    Row(Modifier.fillMaxWidth().selectableGroup().semantics { contentDescription = tabsLabel }, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        model.tabs.forEachIndexed { index, tab -> TabItem(tab, Modifier.weight(1f)) { onSelectItinerary(index) } }
    }
    when (val content = model.content) {
        is DetailContent.Steps -> Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                content.rows.forEach { row ->
                    when (row) {
                        is DetailRow.Step -> StepItem(row.row)
                        is DetailRow.Transfer -> Text(
                            row.text,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.fillMaxWidth().clearAndSetSemantics { contentDescription = row.description },
                        )
                    }
                }
            }
        }
        is DetailContent.NoDeparture -> MutedCard(content.text, content.hint)
        is DetailContent.StopNotServed -> MutedCard(content.text, content.hint)
        is DetailContent.IncompleteTimetable -> MutedCard(content.text, content.hint)
        is DetailContent.Invalid -> MutedCard(content.text, null)
        is DetailContent.Unavailable -> MutedCard(content.text, null)
    }
    // Pied : toujours réservé (même sans départ) pour que la mise en page ne saute pas.
    val footer = model.footer
    if (footer != null) FooterItem(footer) else Box(Modifier.fillMaxWidth().defaultMinSize(minHeight = 8.dp))
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        NavButton(model.previous, TRIP_PREVIOUS_TAG, Modifier.weight(1f), onPrevious)
        NavButton(model.next, TRIP_NEXT_TAG, Modifier.weight(1f), onNext)
    }
}

@Composable
internal fun MutedCard(text: String, hint: String?) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(text, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (hint != null) Text(hint, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
internal fun TabItem(tab: DetailTab, modifier: Modifier, tag: String = tripTabTag(tab.number), onClick: () -> Unit) {
    val (fastestText, fastestBackground) = fastestColors()
    val background = when {
        tab.selected -> MaterialTheme.colorScheme.primaryContainer
        else -> MaterialTheme.colorScheme.surfaceVariant
    }
    // L'état « sélectionné » n'est annoncé que par `selected` (TalkBack) : pas répété dans la description.
    val description = tab.description
    Column(
        modifier = modifier
            .testTag(tag)
            .defaultMinSize(minHeight = 56.dp)
            .background(background, RoundedCornerShape(12.dp))
            .clickable(role = Role.Tab, onClick = onClick)
            .clearAndSetSemantics {
                contentDescription = description
                role = Role.Tab
                selected = tab.selected
                onClick { onClick(); true }
            }
            .padding(vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.trip_tab_label, tab.number), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            if (tab.fastest) {
                Text(
                    stringResource(R.string.trip_tab_fastest),
                    color = fastestText,
                    modifier = Modifier.padding(start = 4.dp).background(fastestBackground, RoundedCornerShape(6.dp)).padding(horizontal = 4.dp),
                )
            }
        }
        val arrival = tab.arrivalText?.let { stringResource(R.string.trip_tab_arrival, it) } ?: stringResource(R.string.trip_tab_none)
        Text(
            arrival,
            style = MaterialTheme.typography.bodySmall,
            color = if (tab.dimmed) MaterialTheme.colorScheme.onSurfaceVariant else if (tab.fastest) fastestText else MaterialTheme.colorScheme.onSurface,
        )
    }
}

@Composable
private fun StepItem(step: DetailStepRow) {
    Row(
        Modifier.fillMaxWidth().clearAndSetSemantics { contentDescription = step.description },
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.Top,
    ) {
        LineBadge(step.lineCode)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(step.boardStop, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                TimeText(step.boardTime, step.boardTheoretical, bold = true)
            }
            if (step.alightStop != null && step.alightTime != null) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        stringResource(R.string.trip_step_alight_line, step.alightStop),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f),
                    )
                    TimeText(step.alightTime, step.alightTheoretical, bold = false)
                }
                step.rideText?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            }
        }
    }
}

/** Heure ; théorique (sans temps réel) : icône « pas de suivi » devant l'heure en petit, comme pour les passages (S8). */
@Composable
internal fun TimeText(text: String, theoretical: Boolean, bold: Boolean) {
    if (theoretical) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
            Icon(
                painter = painterResource(R.drawable.ic_no_tracking),
                contentDescription = null,
                modifier = Modifier.size(14.dp),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    } else {
        Text(text, fontWeight = if (bold) FontWeight.SemiBold else FontWeight.Normal)
    }
}

@Composable
internal fun FooterItem(footer: DetailFooter) {
    val (fastestText, _) = fastestColors()
    Card(Modifier.fillMaxWidth()) {
        Column(
            Modifier.fillMaxWidth().padding(12.dp).testTag(TRIP_FOOTER_TAG).clearAndSetSemantics { contentDescription = footer.description },
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(footer.departureText, style = MaterialTheme.typography.titleSmall)
            footer.arrivalText?.let { Text(it, color = fastestText, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium) }
            if (footer.theoretical) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    Icon(
                        painter = painterResource(R.drawable.ic_no_tracking),
                        contentDescription = null,
                        modifier = Modifier.size(14.dp),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(stringResource(R.string.trip_step_theoretical), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

@Composable
internal fun NavButton(button: DetailNavButton, tag: String, modifier: Modifier, onClick: () -> Unit) {
    OutlinedButton(
        onClick = onClick,
        enabled = button.enabled,
        modifier = modifier
            .testTag(tag)
            .defaultMinSize(minHeight = 48.dp)
            .clearAndSetSemantics {
                contentDescription = button.description
                role = Role.Button
                if (button.enabled) onClick { onClick(); true } else disabled()
            },
    ) {
        Text(button.label, maxLines = 1)
    }
}
