package dev.karmakat.tbmieux.ui.trips

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.karmakat.tbmieux.R
import dev.karmakat.tbmieux.domain.Trip
import dev.karmakat.tbmieux.ui.common.LineBadge

fun tripCardTag(id: Long) = "trip_card_$id"

fun tripDetailButtonTag(id: Long) = "trip_detail_$id"

@Composable
fun TripsRoute(
    viewModel: TripsViewModel,
    onBack: () -> Unit,
    onCreate: () -> Unit,
    onOpenTrip: (Long) -> Unit,
    onOpenDetail: (Long) -> Unit,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    TripsScreen(state, onBack, onCreate, onOpenTrip, onOpenDetail, onMove = viewModel::move)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TripsScreen(
    state: TripsUiState,
    onBack: () -> Unit,
    onCreate: () -> Unit,
    onOpenTrip: (Long) -> Unit,
    onOpenDetail: (Long) -> Unit,
    onMove: (Long, Int) -> Unit,
) {
    val texts = rememberTripTexts()
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.trips_title), modifier = Modifier.semantics { heading() }) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.action_back))
                    }
                },
            )
        },
    ) { innerPadding ->
        when {
            state.loading -> Box(Modifier.fillMaxSize().padding(innerPadding), contentAlignment = Alignment.Center) {
                val loading = stringResource(R.string.trip_form_loading)
                CircularProgressIndicator(modifier = Modifier.semantics { contentDescription = loading })
            }
            state.failed -> Box(Modifier.fillMaxSize().padding(innerPadding).padding(32.dp), contentAlignment = Alignment.Center) {
                Text(stringResource(R.string.trips_failed), textAlign = TextAlign.Center)
            }
            else -> LazyColumn(
                modifier = Modifier.fillMaxSize().padding(innerPadding),
                contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                item {
                    Text(
                        stringResource(R.string.trips_help),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (state.trips.isEmpty()) {
                    item {
                        Column(Modifier.fillMaxWidth().padding(vertical = 24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(stringResource(R.string.trips_empty_title), style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center)
                            Text(
                                stringResource(R.string.trips_empty_message),
                                modifier = Modifier.padding(top = 8.dp),
                                textAlign = TextAlign.Center,
                            )
                        }
                    }
                }
                if (state.moveFailed) {
                    item {
                        Text(
                            stringResource(R.string.trips_move_failed),
                            color = MaterialTheme.colorScheme.error,
                            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                        )
                    }
                }
                items(state.trips, key = { it.id }) { trip ->
                    TripCard(trip, texts, isFirst = trip.id == state.trips.first().id, isLast = trip.id == state.trips.last().id, onOpenTrip, onOpenDetail, onMove)
                }
                item {
                    Button(onClick = onCreate, modifier = Modifier.fillMaxWidth().padding(top = 4.dp).defaultMinSize(minHeight = 48.dp)) {
                        Text(stringResource(R.string.trips_create))
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TripCard(
    trip: Trip,
    texts: TripTexts,
    isFirst: Boolean,
    isLast: Boolean,
    onOpen: (Long) -> Unit,
    onOpenDetail: (Long) -> Unit,
    onMove: (Long, Int) -> Unit,
) {
    val itineraryCount = pluralStringResource(R.plurals.trips_itinerary_count, trip.itineraries.size, trip.itineraries.size)
    val range = texts.cardRange(trip)
    val codes = texts.lineCodes(trip)
    val itinerarySeparator = stringResource(R.string.trips_card_itinerary_separator)
    val codeSeparator = stringResource(R.string.trip_list_separator)
    val linesText = codes.filter { it.isNotEmpty() }.joinToString(itinerarySeparator) { it.joinToString(codeSeparator) }
    val description = if (linesText.isEmpty()) {
        stringResource(R.string.trips_card_description_no_step, trip.name, itineraryCount, range)
    } else {
        stringResource(R.string.trips_card_description, trip.name, itineraryCount, range, linesText)
    }
    Card(modifier = Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.Top) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .testTag(tripCardTag(trip.id))
                    .clickable(role = Role.Button) { onOpen(trip.id) }
                    .clearAndSetSemantics {
                        contentDescription = description
                        role = Role.Button
                        onClick { onOpen(trip.id); true }
                    }
                    .padding(start = 16.dp, top = 12.dp, bottom = 12.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(trip.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                Text(itineraryCount, style = MaterialTheme.typography.bodyMedium)
                Text(range, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                codes.forEach { itineraryCodes ->
                    if (itineraryCodes.isNotEmpty()) {
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            itineraryCodes.forEach { LineBadge(it) }
                        }
                    }
                }
            }
            Column {
                IconButton(
                    onClick = { onOpenDetail(trip.id) },
                    modifier = Modifier.size(48.dp).testTag(tripDetailButtonTag(trip.id)),
                ) {
                    Icon(Icons.AutoMirrored.Filled.ArrowForward, contentDescription = stringResource(R.string.trip_detail_open, trip.name))
                }
                MoveButton(isUp = true, enabled = !isFirst, tripName = trip.name) { onMove(trip.id, -1) }
                MoveButton(isUp = false, enabled = !isLast, tripName = trip.name) { onMove(trip.id, 1) }
            }
        }
    }
}

@Composable
private fun MoveButton(isUp: Boolean, enabled: Boolean, tripName: String, onClick: () -> Unit) {
    val label = if (isUp) stringResource(R.string.trips_move_up_description, tripName) else stringResource(R.string.trips_move_down_description, tripName)
    IconButton(onClick = onClick, enabled = enabled, modifier = Modifier.size(48.dp)) {
        Icon(
            imageVector = if (isUp) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown,
            contentDescription = label,
        )
    }
}
