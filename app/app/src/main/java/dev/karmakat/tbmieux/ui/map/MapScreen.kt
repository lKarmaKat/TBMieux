package dev.karmakat.tbmieux.ui.map

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.BackHandler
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.Star
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.karmakat.tbmieux.R
import dev.karmakat.tbmieux.domain.Couple
import dev.karmakat.tbmieux.domain.CoupleKey
import dev.karmakat.tbmieux.domain.DeparturePresenter
import dev.karmakat.tbmieux.domain.DepartureDisplay
import dev.karmakat.tbmieux.domain.LineSummary
import dev.karmakat.tbmieux.domain.MapSearch
import dev.karmakat.tbmieux.domain.MapUiState
import dev.karmakat.tbmieux.domain.NearbyStop
import dev.karmakat.tbmieux.domain.SheetDetent
import dev.karmakat.tbmieux.domain.SheetPassages
import dev.karmakat.tbmieux.domain.StopGroup
import dev.karmakat.tbmieux.domain.StopSheet
import dev.karmakat.tbmieux.domain.Wheelchair
import dev.karmakat.tbmieux.ui.common.DepartureTextFormatter
import dev.karmakat.tbmieux.ui.common.DepartureTimeView
import dev.karmakat.tbmieux.ui.common.LineBadge
import dev.karmakat.tbmieux.ui.common.rememberDepartureTextFormatter
import kotlinx.coroutines.launch

const val MAP_SCREEN_TAG = "map_screen"
const val MAP_SEARCH_TAG = "map_search_field"
const val MAP_ZOOM_HINT_TAG = "map_zoom_hint"
const val MAP_ATTRIBUTION_TAG = "map_attribution"
const val MAP_BASE_UNAVAILABLE_TAG = "map_base_unavailable"
const val MAP_SHEET_TAG = "map_sheet"
const val MAP_SHEET_CLOSE_TAG = "map_sheet_close"
const val MAP_CHOOSE_TAG = "map_choose"
const val MAP_EXPAND_TAG = "map_expand_toggle"
const val MAP_REFRESH_TAG = "map_refresh"
const val MAP_NEARBY_TAG = "map_nearby"
const val MAP_CONFIRM_REMOVE_TAG = "map_confirm_remove"

fun mapResultTag(index: Int) = "map_result_$index"
fun mapNearbyTag(stopPointRef: String) = "map_nearby_$stopPointRef"
fun coupleTag(key: CoupleKey) = "couple_${key.lineRef}_${key.directionRef}"
fun starTag(key: CoupleKey) = "star_${key.lineRef}_${key.directionRef}"

private const val SHEET_MAX_HEIGHT_FRACTION = 0.5f
private const val COURSE_MAX_HEIGHT_FRACTION = 0.6f
private const val SHEET_PASSAGES = 3
private const val SELECTED_PASSAGES = 4

/** Branche le modèle de vue : événements (arrêt choisi, favoris), retour (course, plein écran, puis fiche) et lien « Infos pratiques ». */
@Composable
fun MapRoute(
    viewModel: MapViewModel,
    surface: MapSurface,
    onBack: () -> Unit,
    onPicked: (String) -> Unit,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val added = stringResource(R.string.favorite_map_added)
    val removed = stringResource(R.string.favorite_map_removed)
    val failed = stringResource(R.string.favorite_map_failed)
    val practicalUrl = stringResource(R.string.practical_url)
    val practicalFailed = stringResource(R.string.practical_failed)
    LaunchedEffect(viewModel) {
        viewModel.events.collect { event ->
            when (event) {
                is MapEvent.Picked -> onPicked(event.stopPointRef)
                MapEvent.FavoriteAdded -> snackbar.showSnackbar(added)
                MapEvent.FavoriteRemoved -> snackbar.showSnackbar(removed)
                MapEvent.FavoriteFailed -> snackbar.showSnackbar(failed)
            }
        }
    }
    // Retour : d'abord le détail de la course, puis le plein écran (redescend au cran moyen), puis la fiche.
    BackHandler(enabled = state.sheet != null) {
        val sheet = state.sheet
        when {
            sheet?.course != null -> viewModel.closeCourse()
            sheet?.detent == SheetDetent.Full -> viewModel.setDetent(SheetDetent.Half)
            else -> viewModel.closeSheet()
        }
    }
    val fullActions = FullSheetActions(
        onSelectCouple = viewModel::selectCouple,
        onStar = viewModel::onStarTapped,
        onBackToMap = { viewModel.setDetent(SheetDetent.Half) },
        onPreviousDay = viewModel::previousDay,
        onNextDay = viewModel::nextDay,
        onSelectDate = viewModel::selectDate,
        onPickHour = viewModel::pickHour,
        onOpenCourse = viewModel::openCourse,
        onOpenPractical = {
            try {
                context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(practicalUrl)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            } catch (e: ActivityNotFoundException) {
                scope.launch { snackbar.showSnackbar(practicalFailed) }
            }
        },
    )
    MapScreen(
        state = state,
        surface = surface,
        snackbarHostState = snackbar,
        onBack = onBack,
        onQueryChange = viewModel::onQueryChange,
        onClearSearch = viewModel::clearSearch,
        onSelectGroup = viewModel::selectGroup,
        onStopTapped = viewModel::selectStop,
        onCameraIdle = viewModel::onCameraIdle,
        onCloseSheet = viewModel::closeSheet,
        onSelectCouple = viewModel::selectCouple,
        onToggleExpanded = viewModel::toggleExpanded,
        onStar = viewModel::onStarTapped,
        onConfirmRemove = viewModel::confirmRemoveFavorite,
        onDismissRemove = viewModel::dismissRemoveFavorite,
        onRefresh = viewModel::refresh,
        onChoose = viewModel::choose,
        onRetryLoad = viewModel::retryLoad,
        onSetDetent = viewModel::setDetent,
        onDetentUp = viewModel::detentUp,
        onDetentDown = viewModel::detentDown,
        onToggleDetent = viewModel::toggleDetent,
        onCloseCourse = viewModel::closeCourse,
        fullActions = fullActions,
    )
}

@Composable
fun MapScreen(
    state: MapUiState,
    surface: MapSurface,
    snackbarHostState: SnackbarHostState,
    onBack: () -> Unit,
    onQueryChange: (String) -> Unit,
    onClearSearch: () -> Unit,
    onSelectGroup: (StopGroup) -> Unit,
    onStopTapped: (String) -> Unit,
    onCameraIdle: (Double, Double, Double) -> Unit,
    onCloseSheet: () -> Unit,
    onSelectCouple: (CoupleKey) -> Unit,
    onToggleExpanded: () -> Unit,
    onStar: (CoupleKey) -> Unit,
    onConfirmRemove: () -> Unit,
    onDismissRemove: () -> Unit,
    onRefresh: () -> Unit,
    onChoose: () -> Unit,
    onRetryLoad: () -> Unit,
    onSetDetent: (SheetDetent) -> Unit,
    onDetentUp: () -> Unit,
    onDetentDown: () -> Unit,
    onToggleDetent: () -> Unit,
    onCloseCourse: () -> Unit,
    fullActions: FullSheetActions,
) {
    // Plein écran : la fiche recouvre la carte et ses commandes ; le détail d'une course redonne la carte (tracé) au-dessus d'un panneau.
    val fullOpen = state.sheet?.let { it.detent == SheetDetent.Full && it.course == null } == true
    var baseMapAvailable by remember { mutableStateOf(true) }
    val dark = isSystemInDarkTheme()
    val mapDescription = stringResource(R.string.map_description)
    val callbacks = remember(onStopTapped, onCameraIdle) {
        MapSurfaceCallbacks(onStopTapped = onStopTapped, onCameraIdle = onCameraIdle, onBaseMapAvailable = { baseMapAvailable = it })
    }
    Box(Modifier.fillMaxSize().testTag(MAP_SCREEN_TAG).background(MaterialTheme.colorScheme.surfaceVariant)) {
        if (state.ready) {
            // Une carte est peu utilisable avec TalkBack : sa description renvoie vers la recherche et la liste (alternative complète).
            Box(Modifier.fillMaxSize().semantics { contentDescription = mapDescription }) {
                surface.Content(
                    model = MapSurfaceModel(state.stops, state.selectedStopRef, state.route, state.camera, state.center, state.zoom, dark),
                    callbacks = callbacks,
                    modifier = Modifier.fillMaxSize(),
                )
            }
        } else {
            CircularProgressIndicator(Modifier.align(Alignment.Center))
        }

        if (!fullOpen) {
            Column(Modifier.align(Alignment.TopCenter).statusBarsPadding().padding(horizontal = 12.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                SearchBar(state, onBack, onQueryChange, onClearSearch)
                SearchResults(state.search, onSelectGroup)
                Pills(state, baseMapAvailable, onRetryLoad)
            }

            BoxWithConstraints(Modifier.align(Alignment.BottomCenter).fillMaxWidth()) {
                val boxHeight = maxHeight
                Column(Modifier.fillMaxWidth().navigationBarsPadding()) {
                    Attribution(Modifier.align(Alignment.End))
                    BottomPanel(
                        state = state,
                        maxHeight = boxHeight * (if (state.sheet?.course != null) COURSE_MAX_HEIGHT_FRACTION else SHEET_MAX_HEIGHT_FRACTION),
                        onStopTapped = onStopTapped,
                        onCloseSheet = onCloseSheet,
                        onSelectCouple = onSelectCouple,
                        onToggleExpanded = onToggleExpanded,
                        onStar = onStar,
                        onRefresh = onRefresh,
                        onChoose = onChoose,
                        onSetDetent = onSetDetent,
                        onDetentUp = onDetentUp,
                        onDetentDown = onDetentDown,
                        onToggleDetent = onToggleDetent,
                        onCloseCourse = onCloseCourse,
                    )
                }
            }
        }
        state.sheet?.takeIf { fullOpen }?.let { StopSheetFull(state, it, fullActions) }
        SnackbarHost(snackbarHostState, Modifier.align(Alignment.TopCenter).statusBarsPadding().padding(top = 72.dp))
    }
    state.sheet?.confirmRemove?.let { key ->
        val couple = state.sheet.couples.firstOrNull { it.key == key }
        if (couple != null) {
            RemoveDialog(state.sheet.stop.name, couple, onConfirmRemove, onDismissRemove)
        }
    }
}

// --- Haut : recherche, résultats, messages ---------------------------------------------------------------------------------

@Composable
private fun SearchBar(state: MapUiState, onBack: () -> Unit, onQueryChange: (String) -> Unit, onClear: () -> Unit) {
    Surface(shape = RoundedCornerShape(28.dp), tonalElevation = 6.dp, shadowElevation = 4.dp) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack, Modifier.size(48.dp)) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.action_back))
            }
            OutlinedTextField(
                value = state.query,
                onValueChange = onQueryChange,
                modifier = Modifier.weight(1f).testTag(MAP_SEARCH_TAG),
                singleLine = true,
                placeholder = { Text(stringResource(if (state.pickMode) R.string.map_pick_title else R.string.map_search_hint)) },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                colors = androidx.compose.material3.OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = Color.Transparent,
                    unfocusedBorderColor = Color.Transparent,
                ),
            )
            if (state.query.isNotEmpty()) {
                IconButton(onClick = onClear, Modifier.size(48.dp)) {
                    Icon(Icons.Default.Close, contentDescription = stringResource(R.string.map_search_clear))
                }
            }
        }
    }
}

@Composable
private fun SearchResults(search: MapSearch, onSelect: (StopGroup) -> Unit) {
    when (search) {
        MapSearch.Idle -> Unit
        MapSearch.Loading -> Pill(stringResource(R.string.map_search_loading))
        MapSearch.Error -> Pill(stringResource(R.string.map_search_error))
        is MapSearch.NoResults -> Pill(stringResource(R.string.map_search_no_results, search.query))
        is MapSearch.Results -> Surface(shape = RoundedCornerShape(16.dp), tonalElevation = 6.dp, shadowElevation = 4.dp) {
            Column(Modifier.heightIn(max = 320.dp).verticalScroll(rememberScrollState())) {
                search.groups.forEachIndexed { index, group ->
                    val lines = group.lines.joinToString(", ") { it.code }
                    val description = stringResource(R.string.map_search_result_description, group.name, lines)
                    Row(
                        Modifier.fillMaxWidth().defaultMinSize(minHeight = 56.dp).testTag(mapResultTag(index))
                            .clickable(role = Role.Button) { onSelect(group) }
                            .clearAndSetSemantics {
                                contentDescription = description
                                role = Role.Button
                                onClick { onSelect(group); true }
                            }
                            .padding(horizontal = 16.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Text(group.name, Modifier.weight(1f), fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) { group.lines.take(4).forEach { LineBadge(it.code) } }
                    }
                }
            }
        }
    }
}

@Composable
private fun Pill(text: String, modifier: Modifier = Modifier) {
    Surface(modifier, shape = RoundedCornerShape(20.dp), tonalElevation = 6.dp, shadowElevation = 2.dp) {
        Text(
            text,
            Modifier.padding(horizontal = 14.dp, vertical = 8.dp).semantics { liveRegion = LiveRegionMode.Polite },
            style = MaterialTheme.typography.bodyMedium,
        )
    }
}

@Composable
private fun Pills(state: MapUiState, baseMapAvailable: Boolean, onRetryLoad: () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        when {
            state.referentielEmpty -> Pill(stringResource(R.string.map_referentiel_empty))
            state.loadFailed -> Surface(shape = RoundedCornerShape(20.dp), tonalElevation = 6.dp) {
                Row(Modifier.padding(start = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(R.string.map_load_failed), style = MaterialTheme.typography.bodyMedium)
                    TextButton(onClick = onRetryLoad, Modifier.defaultMinSize(minHeight = 48.dp)) { Text(stringResource(R.string.map_retry)) }
                }
            }
            state.ready && state.showZoomHint && state.stops.isNotEmpty() -> Pill(stringResource(R.string.map_zoom_hint), Modifier.testTag(MAP_ZOOM_HINT_TAG))
        }
        if (state.severalQuays) Pill(stringResource(R.string.map_search_several))
        if (!baseMapAvailable) Pill(stringResource(R.string.map_base_unavailable), Modifier.testTag(MAP_BASE_UNAVAILABLE_TAG))
    }
}

/** Mention OSM : toujours visible, quel que soit l'état de la carte et de la fiche. */
@Composable
private fun Attribution(modifier: Modifier) {
    Surface(modifier.padding(end = 8.dp, bottom = 4.dp).testTag(MAP_ATTRIBUTION_TAG), shape = RoundedCornerShape(8.dp), color = MaterialTheme.colorScheme.surface.copy(alpha = 0.85f)) {
        Text(
            stringResource(R.string.map_attribution),
            Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurface,
        )
    }
}

// --- Bas : arrêts proches ou fiche d'arrêt -------------------------------------------------------------------------------

@Composable
private fun BottomPanel(
    state: MapUiState,
    maxHeight: androidx.compose.ui.unit.Dp,
    onStopTapped: (String) -> Unit,
    onCloseSheet: () -> Unit,
    onSelectCouple: (CoupleKey) -> Unit,
    onToggleExpanded: () -> Unit,
    onStar: (CoupleKey) -> Unit,
    onRefresh: () -> Unit,
    onChoose: () -> Unit,
    onSetDetent: (SheetDetent) -> Unit,
    onDetentUp: () -> Unit,
    onDetentDown: () -> Unit,
    onToggleDetent: () -> Unit,
    onCloseCourse: () -> Unit,
) {
    val sheet = state.sheet
    val course = sheet?.course
    if (sheet != null && course != null) {
        CoursePanel(state, sheet, course, maxHeight, onCloseCourse)
        return
    }
    Surface(
        Modifier.fillMaxWidth().heightIn(max = maxHeight),
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
        tonalElevation = 8.dp,
        shadowElevation = 8.dp,
    ) {
        if (sheet == null) {
            NearbyContent(state.nearby, state.ready, onStopTapped)
        } else if (sheet.detent == SheetDetent.Collapsed) {
            CollapsedBanner(
                stopName = sheet.stop.name,
                couple = sheet.selectedCouple,
                official = sheet.selectedCouple?.let { state.colors[it.key.lineRef] },
                starred = sheet.selectedCouple?.let { state.favoriteOf(it.key) != null } == true,
                onUp = onDetentUp,
                onDown = onDetentDown,
                onStar = { sheet.selectedCouple?.let { onStar(it.key) } },
            )
        } else {
            StopSheetContent(state, sheet, onCloseSheet, onSelectCouple, onToggleExpanded, onStar, onRefresh, onChoose, onSetDetent, onDetentUp, onDetentDown, onToggleDetent)
        }
    }
}

@Composable
private fun NearbyContent(nearby: List<NearbyStop>, ready: Boolean, onStopTapped: (String) -> Unit) {
    Column(Modifier.testTag(MAP_NEARBY_TAG)) {
        Text(
            stringResource(R.string.map_nearby_title),
            Modifier.padding(start = 16.dp, top = 14.dp, end = 16.dp, bottom = 6.dp).semantics { heading() },
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
        )
        if (nearby.isEmpty()) {
            Text(
                stringResource(R.string.map_nearby_empty).takeIf { ready } ?: "",
                Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                style = MaterialTheme.typography.bodyMedium,
            )
        } else {
            LazyColumn {
                items(nearby, key = { it.stop.stopPointRef }) { item ->
                    val lines = item.stop.lines.joinToString(", ") { it.code }
                    val description = stringResource(R.string.map_nearby_description, item.stop.name, item.distanceMeters, lines)
                    Row(
                        Modifier.fillMaxWidth().defaultMinSize(minHeight = 56.dp).testTag(mapNearbyTag(item.stop.stopPointRef))
                            .clickable(role = Role.Button) { onStopTapped(item.stop.stopPointRef) }
                            .clearAndSetSemantics {
                                contentDescription = description
                                role = Role.Button
                                onClick { onStopTapped(item.stop.stopPointRef); true }
                            }
                            .padding(horizontal = 16.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(item.stop.name, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) { item.stop.lines.take(5).forEach { LineBadge(it.code) } }
                        }
                        Text(stringResource(R.string.map_nearby_distance, item.distanceMeters), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
    }
}

@Composable
private fun StopSheetContent(
    state: MapUiState,
    sheet: StopSheet,
    onClose: () -> Unit,
    onSelectCouple: (CoupleKey) -> Unit,
    onToggleExpanded: () -> Unit,
    onStar: (CoupleKey) -> Unit,
    onRefresh: () -> Unit,
    onChoose: () -> Unit,
    onSetDetent: (SheetDetent) -> Unit,
    onDetentUp: () -> Unit,
    onDetentDown: () -> Unit,
    onToggleDetent: () -> Unit,
) {
    val presenter = remember { DeparturePresenter() }
    val formatter = rememberDepartureTextFormatter()
    val titleDescription = stringResource(
        if (sheet.wheelchair == Wheelchair.Accessible) R.string.sheet_title_accessible_description else R.string.sheet_title_description,
        sheet.stop.name,
    )
    Column(Modifier.fillMaxWidth().testTag(MAP_SHEET_TAG).verticalScroll(rememberScrollState()).padding(bottom = 12.dp)) {
        SheetHandle(sheet.detent, onDetentUp, onDetentDown, onToggleDetent)
        Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f).clearAndSetSemantics { contentDescription = titleDescription; heading() }) {
                Text(sheet.stop.name, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (sheet.wheelchair == Wheelchair.Accessible) {
                    Text(stringResource(R.string.sheet_accessible), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                }
            }
            // Désactivé pendant l'actualisation, mais toujours décrit (TalkBack : « Actualisation des passages en cours »).
            val refreshDescription = stringResource(if (sheet.refreshing) R.string.sheet_refreshing_description else R.string.sheet_refresh_description)
            IconButton(
                onClick = onRefresh,
                Modifier.size(48.dp).testTag(MAP_REFRESH_TAG).semantics { contentDescription = refreshDescription },
                enabled = !sheet.refreshing,
            ) {
                if (sheet.refreshing) {
                    CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                } else {
                    Icon(Icons.Default.Refresh, contentDescription = null)
                }
            }
            IconButton(onClick = onClose, Modifier.size(48.dp).testTag(MAP_SHEET_CLOSE_TAG)) {
                Icon(Icons.Default.Close, contentDescription = stringResource(R.string.sheet_close))
            }
        }
        if (state.pickMode) {
            // Le libellé accessible commence par le libellé visible (contrôle vocal : « Choisir cet arrêt »).
            val chooseDescription = stringResource(R.string.sheet_choose_description, sheet.stop.name)
            Button(
                onClick = onChoose,
                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp).defaultMinSize(minHeight = 48.dp).testTag(MAP_CHOOSE_TAG)
                    .semantics { contentDescription = chooseDescription },
            ) { Text(stringResource(R.string.sheet_choose)) }
        }
        PassagesStatus(sheet)
        if (sheet.couples.isEmpty()) {
            Text(stringResource(R.string.sheet_no_couples), Modifier.padding(16.dp), style = MaterialTheme.typography.bodyMedium)
        } else {
            val visible = if (sheet.expanded) sheet.couples else listOfNotNull(sheet.selectedCouple)
            visible.forEach { couple ->
                CoupleRow(
                    couple = couple,
                    stopName = sheet.stop.name,
                    selected = couple.key == sheet.selected,
                    passages = sheet.passagesOf(couple.key, state.now, presenter, if (couple.key == sheet.selected) SELECTED_PASSAGES else SHEET_PASSAGES),
                    status = sheet.passages,
                    starred = state.favoriteOf(couple.key) != null,
                    official = state.colors[couple.key.lineRef],
                    formatter = formatter,
                    onSelect = { onSelectCouple(couple.key) },
                    onStar = { onStar(couple.key) },
                )
            }
            if (sheet.couples.size > 1) {
                val label = stringResource(if (sheet.expanded) R.string.sheet_collapse else R.string.sheet_expand)
                TextButton(onClick = onToggleExpanded, Modifier.padding(horizontal = 8.dp).defaultMinSize(minHeight = 48.dp).testTag(MAP_EXPAND_TAG)) { Text(label) }
            }
            val allDescription = stringResource(R.string.sheet_all_timetables_description)
            TextButton(
                onClick = { onSetDetent(SheetDetent.Full) },
                Modifier.padding(horizontal = 8.dp).defaultMinSize(minHeight = 48.dp).testTag(SHEET_ALL_TIMETABLES_TAG)
                    .semantics { contentDescription = allDescription },
            ) { Text(stringResource(R.string.sheet_all_timetables)) }
            if (sheet.routeUnavailable) {
                Text(
                    stringResource(R.string.sheet_route_unavailable),
                    Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun PassagesStatus(sheet: StopSheet) {
    val text = when (sheet.passages) {
        SheetPassages.Loading -> R.string.sheet_passages_loading
        SheetPassages.Failed -> R.string.sheet_passages_failed
        is SheetPassages.Loaded -> return
    }
    Text(
        stringResource(text),
        Modifier.padding(horizontal = 16.dp, vertical = 4.dp).semantics { liveRegion = LiveRegionMode.Polite },
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

/** Un couple ligne + sens : zone de sélection (tracé) et étoile (favori), deux cibles distinctes de 48 dp au moins. */
@Composable
private fun CoupleRow(
    couple: Couple,
    stopName: String,
    selected: Boolean,
    passages: List<DepartureDisplay>,
    status: SheetPassages,
    starred: Boolean,
    official: dev.karmakat.tbmieux.domain.RouteColors?,
    formatter: DepartureTextFormatter,
    onSelect: () -> Unit,
    onStar: () -> Unit,
) {
    val direction = couple.label
    val spokenDirection = couple.spokenLabel ?: couple.label
    val passagesSpoken = when {
        // « dans 4 minutes, puis 12 minutes » (même tournure que les favoris).
        passages.isNotEmpty() -> passages.mapIndexed { i, p -> formatter.spoken(p, first = i == 0) }
            .let { spoken ->
                if (spoken.size == 1) spoken.single() else spoken.first() + ", " + stringResource(R.string.spoken_then, spoken.drop(1).joinToString(", "))
            }
        status is SheetPassages.Loaded -> stringResource(R.string.sheet_passages_none)
        status is SheetPassages.Failed -> stringResource(R.string.sheet_passages_failed)
        else -> stringResource(R.string.sheet_passages_loading)
    }
    val description = stringResource(R.string.couple_description, couple.line.code, spokenDirection, passagesSpoken)
    Row(
        Modifier.fillMaxWidth().background(if (selected) MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.5f) else Color.Transparent),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            Modifier.weight(1f).defaultMinSize(minHeight = 56.dp).testTag(coupleTag(couple.key))
                .clickable(role = Role.RadioButton) { onSelect() }
                .clearAndSetSemantics {
                    // « sélectionné » n'est annoncé que par la propriété `selected` (pas répété dans la description).
                    contentDescription = description
                    role = Role.RadioButton
                    this.selected = selected
                    onClick { onSelect(); true }
                }
                .padding(start = 16.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            LineBadge(couple.line.code, official = official)
            Column(Modifier.weight(1f)) {
                Text(direction, fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal, maxLines = 2, overflow = TextOverflow.Ellipsis)
                when {
                    passages.isNotEmpty() -> Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
                        passages.forEach { DepartureTimeView(it, formatter, MaterialTheme.typography.bodyMedium) }
                    }
                    status is SheetPassages.Loaded -> Text(stringResource(R.string.sheet_passages_none), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    else -> Unit
                }
            }
        }
        StarButton(couple, stopName, starred, onStar)
    }
}

@Composable
private fun RemoveDialog(stopName: String, couple: Couple, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.favorite_remove_title)) },
        text = { Text(stringResource(R.string.favorite_remove_body, couple.line.code, couple.spokenLabel ?: couple.label, stopName)) },
        confirmButton = { TextButton(onClick = onConfirm, Modifier.testTag(MAP_CONFIRM_REMOVE_TAG)) { Text(stringResource(R.string.favorite_remove_confirm)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } },
    )
}
