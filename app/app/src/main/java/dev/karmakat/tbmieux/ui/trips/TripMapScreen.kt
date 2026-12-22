package dev.karmakat.tbmieux.ui.trips

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.karmakat.tbmieux.ui.theme.TbmMapTheme
import dev.karmakat.tbmieux.R
import dev.karmakat.tbmieux.domain.BusLine
import dev.karmakat.tbmieux.domain.lineBadgeColors
import dev.karmakat.tbmieux.domain.LineMode
import dev.karmakat.tbmieux.domain.lineModeOf
import dev.karmakat.tbmieux.domain.markers
import dev.karmakat.tbmieux.ui.map.BusStatus
import dev.karmakat.tbmieux.ui.map.busBubbleOf
import dev.karmakat.tbmieux.domain.CoupleKey
import dev.karmakat.tbmieux.domain.DeparturePresenter
import dev.karmakat.tbmieux.domain.SheetPassages
import dev.karmakat.tbmieux.domain.passagesOf
import dev.karmakat.tbmieux.ui.common.DepartureTimeView
import dev.karmakat.tbmieux.ui.common.LineBadge
import dev.karmakat.tbmieux.ui.common.rememberDepartureTextFormatter
import dev.karmakat.tbmieux.ui.map.Attribution
import dev.karmakat.tbmieux.ui.map.MapSurface
import dev.karmakat.tbmieux.ui.map.MapSurfaceCallbacks
import dev.karmakat.tbmieux.ui.map.MapSurfaceModel

const val TRIP_MAP_SCREEN_TAG = "trip_map_screen"
const val TRIP_MAP_BACK_TAG = "trip_map_back"
const val TRIP_MAP_SHEET_TAG = "trip_map_sheet"
const val TRIP_MAP_NEXT_TAG = "trip_map_next_departures"
const val TRIP_MAP_RETRY_TAG = "trip_map_retry"
const val TRIP_MAP_MESSAGE_TAG = "trip_map_message"

fun tripMapTabTag(number: Int) = "trip_map_tab_$number"
fun tripMapStepTag(index: Int) = "trip_map_step_$index"

private const val SHEET_MAX_HEIGHT_FRACTION = 0.55f
private const val NEXT_DEPARTURES = 4

/** Branche le modèle de vue : actualisation à l'ouverture (mêmes plafonds que le détail) et retour. */
@Composable
fun TripMapRoute(viewModel: TripMapViewModel, surface: MapSurface, onBack: () -> Unit) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    LifecycleStartEffect(viewModel) {
        viewModel.onScreenStarted()
        onStopOrDispose { viewModel.onScreenStopped() }
    }
    TripMapScreen(
        state = state,
        surface = surface,
        onBack = onBack,
        onSelectItinerary = viewModel::selectItinerary,
        onSelectStep = viewModel::selectStep,
        onPrevious = viewModel::showPrevious,
        onNext = viewModel::showNext,
        onRefresh = viewModel::refresh,
        onRetryMap = viewModel::retryMap,
        onCameraIdle = viewModel::onCameraIdle,
        onBusTapped = viewModel::onBusTapped,
    )
}

@Composable
fun TripMapScreen(
    state: TripMapUiState,
    surface: MapSurface,
    onBack: () -> Unit,
    onSelectItinerary: (Int) -> Unit,
    onSelectStep: (Int) -> Unit,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    onRefresh: () -> Unit,
    onRetryMap: () -> Unit,
    onCameraIdle: (Double, Double, Double) -> Unit,
    onBusTapped: (String?) -> Unit = {},
) {
    TbmMapTheme {
        TripMapContent(
            state = state,
            surface = surface,
            onBack = onBack,
            onSelectItinerary = onSelectItinerary,
            onSelectStep = onSelectStep,
            onPrevious = onPrevious,
            onNext = onNext,
            onRefresh = onRefresh,
            onRetryMap = onRetryMap,
            onCameraIdle = onCameraIdle,
            onBusTapped = onBusTapped,
        )
    }
}

@Composable
private fun TripMapContent(
    state: TripMapUiState,
    surface: MapSurface,
    onBack: () -> Unit,
    onSelectItinerary: (Int) -> Unit,
    onSelectStep: (Int) -> Unit,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    onRefresh: () -> Unit,
    onRetryMap: () -> Unit,
    onCameraIdle: (Double, Double, Double) -> Unit,
    onBusTapped: (String?) -> Unit = {},
) {
    val context = LocalContext.current
    val presenter = remember(context) { TripMapPresenter(context.resources) }
    val detail = state.detail
    val trip = detail.trip
    val sheetModel = remember(detail, state.selectedStep) {
        trip?.let { presenter.present(it, detail.result, detail.selectedItinerary, detail.selectedDepartures, state.selectedStep, detail.now) }
    }
    val dark = isSystemInDarkTheme()
    val mapDescription = stringResource(R.string.trip_map_description)
    val bubbleText = state.overlay?.bubbleMarker?.let { stringResource(R.string.trip_map_board_here, it.lineCode) }
    // Bus des étapes de l'itinéraire affiché : ligne et libellé du sens de l'étape.
    val busLines = trip?.itineraries?.getOrNull(detail.selectedItinerary)?.steps.orEmpty().associate { step ->
        val colors = lineBadgeColors(state.lineColors[step.lineRef], step.lineCode)
        CoupleKey(step.lineRef, step.directionRef) to BusLine(step.lineCode, step.directionLabel, colors.light.background, colors.dark.background, lineModeOf(state.lineColors[step.lineRef]?.routeType, step.lineCode) == LineMode.Tram)
    }
    val busMarkers = state.buses?.markers(busLines).orEmpty()
    val busBubble = busBubbleOf(state.buses, busLines)
    val callbacks = remember(onSelectStep, onCameraIdle, onBusTapped) {
        MapSurfaceCallbacks(onStopTapped = {}, onCameraIdle = onCameraIdle, onBaseMapAvailable = {}, onTripStepTapped = onSelectStep, onBusTapped = onBusTapped)
    }
    Box(Modifier.fillMaxSize().testTag(TRIP_MAP_SCREEN_TAG).background(MaterialTheme.colorScheme.surfaceVariant)) {
        // Une carte est peu utilisable avec TalkBack : la liste des étapes (feuille du bas) en est l'alternative complète.
        Box(Modifier.fillMaxSize().semantics { contentDescription = mapDescription }) {
            surface.Content(
                model = MapSurfaceModel(
                    stops = emptyList(),
                    selectedStopRef = null,
                    route = null,
                    camera = state.camera,
                    center = state.center,
                    zoom = state.zoom,
                    dark = dark,
                    trip = state.overlay,
                    tripBubbleText = bubbleText,
                    buses = busMarkers,
                    busBubble = busBubble,
                ),
                callbacks = callbacks,
                modifier = Modifier.fillMaxSize(),
            )
        }
        TitleBar(trip?.name, onBack, Modifier.align(Alignment.TopCenter))
        BoxWithConstraints(Modifier.align(Alignment.BottomCenter).fillMaxWidth()) {
            val maxSheet = maxHeight * SHEET_MAX_HEIGHT_FRACTION
            Column(Modifier.fillMaxWidth().navigationBarsPadding()) {
                Attribution(Modifier.align(Alignment.End))
                Surface(
                    modifier = Modifier.fillMaxWidth().heightIn(max = maxSheet).testTag(TRIP_MAP_SHEET_TAG),
                    shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp),
                    tonalElevation = 6.dp,
                    shadowElevation = 8.dp,
                ) {
                    Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        SheetBody(state, sheetModel, onSelectItinerary, onSelectStep, onPrevious, onNext, onRefresh, onRetryMap)
                    }
                }
            }
        }
    }
}

@Composable
private fun TitleBar(name: String?, onBack: () -> Unit, modifier: Modifier) {
    val title = stringResource(R.string.trip_map_title, name ?: stringResource(R.string.trip_detail_title))
    Surface(
        modifier.statusBarsPadding().padding(horizontal = 12.dp, vertical = 8.dp),
        shape = RoundedCornerShape(28.dp),
        tonalElevation = 6.dp,
        shadowElevation = 4.dp,
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack, Modifier.defaultMinSize(minWidth = 48.dp, minHeight = 48.dp).testTag(TRIP_MAP_BACK_TAG)) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.action_back))
            }
            Text(title, Modifier.padding(end = 16.dp).semantics { heading() }, style = MaterialTheme.typography.titleMedium, maxLines = 1)
        }
    }
}

@Composable
private fun SheetBody(
    state: TripMapUiState,
    model: TripMapSheetModel?,
    onSelectItinerary: (Int) -> Unit,
    onSelectStep: (Int) -> Unit,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    onRefresh: () -> Unit,
    onRetryMap: () -> Unit,
) {
    val detail = state.detail
    when {
        detail.loading -> {
            val loading = stringResource(R.string.trip_form_loading)
            CircularProgressIndicator(Modifier.semantics { contentDescription = loading })
            return
        }
        detail.loadFailed -> {
            Text(stringResource(R.string.trip_detail_load_failed), Modifier.testTag(TRIP_MAP_MESSAGE_TAG))
            return
        }
        detail.missing || model == null -> {
            Text(stringResource(R.string.trip_detail_missing), Modifier.testTag(TRIP_MAP_MESSAGE_TAG))
            return
        }
    }
    val tabsLabel = stringResource(R.string.trip_detail_tabs_label)
    Row(Modifier.fillMaxWidth().selectableGroup().semantics { contentDescription = tabsLabel }, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        model.base.tabs.forEachIndexed { index, tab -> TabItem(tab, Modifier.weight(1f), tag = tripMapTabTag(tab.number)) { onSelectItinerary(index) } }
    }
    // Messages de la carte : tracé impossible, ou rien à dessiner.
    when {
        state.mapFailed -> MapNotice(stringResource(R.string.trip_map_failed), onRetryMap)
        state.overlayLoading -> Text(stringResource(R.string.trip_map_loading), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        state.overlay == null -> Text(
            stringResource(R.string.trip_map_no_overlay),
            Modifier.testTag(TRIP_MAP_MESSAGE_TAG),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
    BusStatus(state.buses)
    val failure = detail.failure
    if (failure != null) {
        Text(
            stringResource(R.string.trip_detail_stale),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
        )
        if (detail.result == null) TextButton(onClick = onRefresh, Modifier.defaultMinSize(minHeight = 48.dp)) { Text(stringResource(R.string.trip_map_retry)) }
    }
    when (val content = model.base.content) {
        is DetailContent.NoDeparture -> MutedCard(content.text, content.hint)
        is DetailContent.StopNotServed -> MutedCard(content.text, content.hint)
        is DetailContent.IncompleteTimetable -> MutedCard(content.text, content.hint)
        is DetailContent.Invalid -> MutedCard(content.text, null)
        is DetailContent.Unavailable -> MutedCard(content.text, null)
        is DetailContent.Steps -> Unit
    }
    model.rows.forEach { row ->
        when (row) {
            is MapRow.Transfer -> Text(
                row.text,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.fillMaxWidth().clearAndSetSemantics { contentDescription = row.description },
            )
            is MapRow.Step -> {
                StepCard(row.row, onClick = { onSelectStep(row.row.index) })
                if (row.row.selected) NextDepartures(state, row.row)
            }
        }
    }
    model.base.footer?.let { FooterItem(it) }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        NavButton(model.base.previous, TRIP_PREVIOUS_TAG, Modifier.weight(1f), onPrevious)
        NavButton(model.base.next, TRIP_NEXT_TAG, Modifier.weight(1f), onNext)
    }
}

@Composable
private fun MapNotice(text: String, onRetry: () -> Unit) {
    Row(Modifier.fillMaxWidth().testTag(TRIP_MAP_MESSAGE_TAG), verticalAlignment = Alignment.CenterVertically) {
        Text(text, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
        TextButton(onClick = onRetry, Modifier.defaultMinSize(minHeight = 48.dp).testTag(TRIP_MAP_RETRY_TAG)) { Text(stringResource(R.string.trip_map_retry)) }
    }
}

/** Étape : pastille, arrêts, heures du départ choisi et prochains bus (le bus de l'itinéraire est repéré). Toucher la met en avant. */
@Composable
private fun StepCard(step: MapStepRow, onClick: () -> Unit) {
    val background = if (step.selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant
    Row(
        Modifier
            .fillMaxWidth()
            .testTag(tripMapStepTag(step.index))
            .background(background, RoundedCornerShape(12.dp))
            .clickable(role = Role.Button, onClick = onClick)
            .clearAndSetSemantics {
                contentDescription = step.description
                role = Role.Button
                selected = step.selected
                onClick { onClick(); true }
            }
            .padding(10.dp)
            .defaultMinSize(minHeight = 48.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.Top,
    ) {
        LineBadge(step.lineCode)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(step.boardStop, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                step.detail?.let { TimeText(it.boardTime, it.boardTheoretical, bold = true) }
            }
            step.alightStop?.let { alight ->
                val detail = step.detail
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(R.string.trip_map_step_alight, alight), color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
                    detail?.alightTime?.let { TimeText(it, detail.alightTheoretical, bold = false) }
                }
            }
            if (step.buses.isNotEmpty()) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    step.buses.forEach { bus -> BusChipView(bus) }
                }
            }
        }
    }
}

@Composable
private fun BusChipView(bus: BusChip) {
    val (fastestText, fastestBackground) = fastestColors()
    val shape = RoundedCornerShape(8.dp)
    val chip = if (bus.used) Modifier.background(fastestBackground, shape) else Modifier.background(MaterialTheme.colorScheme.surface, shape)
    Text(
        text = if (bus.used) stringResource(R.string.trip_map_bus_used_marker) + " " + bus.text else bus.text,
        modifier = chip.padding(horizontal = 6.dp, vertical = 2.dp),
        style = MaterialTheme.typography.labelMedium,
        fontWeight = if (bus.used) FontWeight.Bold else FontWeight.Normal,
        color = if (bus.used) fastestText else if (bus.theoretical) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
    )
}

/** Prochains passages de la ligne de l'étape choisie à son arrêt de montée (règles de S3 : minutes, temps réel ou théorique). */
@Composable
private fun NextDepartures(state: TripMapUiState, step: MapStepRow) {
    val trip = state.detail.trip ?: return
    val chosen = trip.itineraries.getOrNull(state.detail.selectedItinerary)?.steps?.getOrNull(step.index) ?: return
    val presenter = remember { DeparturePresenter() }
    val formatter = rememberDepartureTextFormatter()
    val passages = state.stepPassages
    Column(
        Modifier.fillMaxWidth().testTag(TRIP_MAP_NEXT_TAG).padding(start = 8.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(
            stringResource(R.string.trip_map_next_departures, chosen.lineCode, chosen.boardStopName),
            style = MaterialTheme.typography.labelLarge,
            modifier = Modifier.semantics { heading() },
        )
        when (passages) {
            null, SheetPassages.Loading -> Text(stringResource(R.string.trip_map_next_departures_loading), style = MaterialTheme.typography.bodySmall)
            SheetPassages.Failed -> Text(stringResource(R.string.trip_map_next_departures_failed), style = MaterialTheme.typography.bodySmall)
            is SheetPassages.Loaded -> {
                val shown = passages.passagesOf(CoupleKey(chosen.lineRef, chosen.directionRef), state.detail.now, presenter, NEXT_DEPARTURES)
                if (shown.isEmpty()) {
                    Text(stringResource(R.string.trip_map_next_departures_none), style = MaterialTheme.typography.bodySmall)
                } else {
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        shown.forEach { DepartureTimeView(it, formatter, MaterialTheme.typography.bodyMedium) }
                    }
                }
            }
        }
    }
}
