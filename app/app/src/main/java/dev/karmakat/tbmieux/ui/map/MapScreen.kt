package dev.karmakat.tbmieux.ui.map

import android.content.ActivityNotFoundException
import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.PackageManager
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.stateDescription
import dev.karmakat.tbmieux.domain.markers
import dev.karmakat.tbmieux.domain.lineBadgeColors
import dev.karmakat.tbmieux.domain.LineMode
import dev.karmakat.tbmieux.domain.lineModeOf
import dev.karmakat.tbmieux.domain.lineRingsOf
import dev.karmakat.tbmieux.domain.stopMarkers
import dev.karmakat.tbmieux.ui.theme.TbmMapTheme
import dev.karmakat.tbmieux.domain.BusLine
import dev.karmakat.tbmieux.domain.CameraPadding
import dev.karmakat.tbmieux.domain.LocateFailure
import dev.karmakat.tbmieux.domain.LocateStatus
import dev.karmakat.tbmieux.domain.NearbyDefaults
import dev.karmakat.tbmieux.domain.NearbyGroup
import dev.karmakat.tbmieux.domain.RouteColors
import dev.karmakat.tbmieux.domain.StopRow
import dev.karmakat.tbmieux.domain.TripPrefill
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
import androidx.compose.foundation.lazy.itemsIndexed
import dev.karmakat.tbmieux.domain.MapDefaults
import dev.karmakat.tbmieux.domain.NearbyTab
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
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
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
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
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.karmakat.tbmieux.R
import dev.karmakat.tbmieux.domain.Couple
import dev.karmakat.tbmieux.domain.CoupleKey
import dev.karmakat.tbmieux.domain.LineSummary
import dev.karmakat.tbmieux.domain.MapSearch
import dev.karmakat.tbmieux.domain.MapUiState
import dev.karmakat.tbmieux.domain.SheetDetent
import dev.karmakat.tbmieux.domain.StopGroup
import dev.karmakat.tbmieux.ui.common.LineBadge
import kotlinx.coroutines.launch

const val MAP_SCREEN_TAG = "map_screen"
const val MAP_SEARCH_TAG = "map_search_field"
const val MAP_ATTRIBUTION_TAG = "map_attribution"
const val MAP_BASE_UNAVAILABLE_TAG = "map_base_unavailable"
const val MAP_BASE_DETAIL_TAG = "map_base_detail"
const val MAP_SHEET_TAG = "map_sheet"
const val MAP_CHOOSE_TAG = "map_choose"
const val MAP_NEARBY_TAG = "map_nearby"
const val MAP_CONFIRM_REMOVE_TAG = "map_confirm_remove"
const val MAP_PICK_HINT_TAG = "map_pick_hint"

fun mapResultTag(index: Int) = "map_result_$index"
fun mapNearbyTag(stopPointRef: String) = "map_nearby_$stopPointRef"
fun coupleTag(key: CoupleKey) = "couple_${key.lineRef}_${key.directionRef}"
fun starTag(key: CoupleKey) = "star_${key.lineRef}_${key.directionRef}"

private const val COURSE_MAX_HEIGHT_FRACTION = 0.6f

/** Branche le modèle de vue : événements (arrêt choisi, favoris), retour (course, plein écran, puis fiche) et lien « Infos pratiques ». */
@Composable
fun MapRoute(
    viewModel: MapViewModel,
    surface: MapSurface,
    onBack: () -> Unit,
    onPicked: (String) -> Unit,
    /** « + Trajet » et « Ajouter à un trajet » : ouvre l'édition d'un nouveau trajet préremplie (montée, ligne, sens). */
    onAddToTrip: (TripPrefill) -> Unit = {},
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    // La boucle du volet « Proches » ne tourne que l'écran au premier plan (D8).
    val startContext = LocalContext.current
    androidx.lifecycle.compose.LifecycleStartEffect(viewModel) {
        viewModel.setNearbyForeground(true)
        // Retour des réglages de l'application : si la permission a été accordée là, le refus définitif n'est plus d'actualité.
        if (hasLocationPermission(startContext)) viewModel.onLocationPermissionAvailable()
        onStopOrDispose { viewModel.setNearbyForeground(false) }
    }
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val added = stringResource(R.string.favorite_map_added)
    val removed = stringResource(R.string.favorite_map_removed)
    val failed = stringResource(R.string.favorite_map_failed)
    val practicalUrl = stringResource(R.string.practical_url)
    val practicalFailed = stringResource(R.string.practical_failed)
    val settingsFailed = stringResource(R.string.map_locate_settings_failed)
    // Ma position : la permission n'est demandée qu'au toucher du bouton, jamais à l'ouverture de la carte.
    val activity = context.findActivity()
    // Demande de permission en cours : le bouton « Ma position » est désactivé (un second toucher relancerait la demande).
    var requestingPermission by remember { mutableStateOf(false) }
    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
        requestingPermission = false
        when (permissionOutcome(result)) {
            PermissionOutcome.Granted -> viewModel.locate()
            // Demande interrompue (résultat vide) : ce n'est pas un refus, aucun message.
            PermissionOutcome.Interrupted -> Unit
            PermissionOutcome.Denied -> {
                // Sans explication possible du système, le refus est définitif : seuls les réglages de l'application le lèvent.
                val canAskAgain = activity != null && LOCATION_PERMISSIONS.any { ActivityCompat.shouldShowRequestPermissionRationale(activity, it) }
                viewModel.onPermissionDenied(permanent = !canAskAgain)
            }
        }
    }
    val locateActions = LocateActions(
        onLocate = {
            if (hasLocationPermission(context)) {
                viewModel.locate()
            } else if (!requestingPermission) {
                requestingPermission = true
                permissionLauncher.launch(LOCATION_PERMISSIONS)
            }
        },
        busy = requestingPermission,
        onOpenAppSettings = {
            context.startActivitySafely(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null))) {
                scope.launch { snackbar.showSnackbar(settingsFailed) }
            }
        },
        onOpenLocationSettings = {
            context.startActivitySafely(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS)) { scope.launch { snackbar.showSnackbar(settingsFailed) } }
        },
        onDismiss = viewModel::dismissLocateMessage,
        onClear = viewModel::clearLocation,
    )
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
    // Retour : d'abord le détail de la course, puis la page de ligne (vers la liste de l'arrêt), puis la page.
    BackHandler(enabled = state.sheet != null) {
        if (state.sheet?.course != null) viewModel.closeCourse() else viewModel.leavePage()
    }
    // Volet des arrêts proches : Retour descend d'un cran (plein écran -> mi-hauteur -> réduit), puis quitte la carte.
    BackHandler(enabled = state.sheet == null && state.nearbyDetent != SheetDetent.Collapsed) { viewModel.nearbyDown() }
    val nearbyActions = NearbyActions(
        onSetDetent = viewModel::setNearbyDetent,
        onToggle = viewModel::toggleNearby,
        onCoverChanged = viewModel::onCoverChanged,
        onUserMovedMap = viewModel::onUserMovedMap,
        onClearLocation = viewModel::clearLocation,
        onOpenPassage = viewModel::openNearbyPassage,
        onSelectTab = viewModel::setNearbyTab,
    )
    val pageActions = StopPageActions(
        onSelectCouple = viewModel::selectCouple,
        onStar = viewModel::onStarTapped,
        onBack = viewModel::leavePage,
        onAddToTrip = { viewModel.tripPrefill()?.let(onAddToTrip) },
        onPreviousDay = viewModel::previousDay,
        onNextDay = viewModel::nextDay,
        onSelectDate = viewModel::selectDate,
        onPickHour = viewModel::pickHour,
        onOpenCourse = viewModel::openCourse,
        onRetryTimetables = viewModel::retryTimetables,
        onChoose = viewModel::choose,
        onRetryPassages = viewModel::refresh,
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
        onBusTapped = viewModel::onBusTapped,
        onCameraIdle = viewModel::onCameraIdle,
        onMapIdle = viewModel::onCameraIdle,
        onVisibleBounds = viewModel::onVisibleBounds,
        onConfirmRemove = viewModel::confirmRemoveFavorite,
        onDismissRemove = viewModel::dismissRemoveFavorite,
        onRetryLoad = viewModel::retryLoad,
        onCloseCourse = viewModel::closeCourse,
        pageActions = pageActions,
        onPageCover = viewModel::framePage,
        locateActions = locateActions,
        nearbyActions = nearbyActions,
        onAddToTrip = { viewModel.tripPrefill()?.let(onAddToTrip) },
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
    onMapIdle: ((Double, Double, Double, dev.karmakat.tbmieux.domain.GeoBounds?) -> Unit)? = null,
    onVisibleBounds: (dev.karmakat.tbmieux.domain.GeoBounds) -> Unit = {},
    onConfirmRemove: () -> Unit,
    onDismissRemove: () -> Unit,
    onRetryLoad: () -> Unit,
    onCloseCourse: () -> Unit,
    pageActions: StopPageActions,
    onPageCover: (CameraPadding) -> Unit = {},
    locateActions: LocateActions = LocateActions(),
    nearbyActions: NearbyActions = NearbyActions(),
    onAddToTrip: () -> Unit = {},
    onBusTapped: (String?) -> Unit = {},
) {
    TbmMapTheme {
        MapContent(
            state = state,
            surface = surface,
            snackbarHostState = snackbarHostState,
            onBack = onBack,
            onQueryChange = onQueryChange,
            onClearSearch = onClearSearch,
            onSelectGroup = onSelectGroup,
            onStopTapped = onStopTapped,
            onCameraIdle = onCameraIdle,
            onMapIdle = onMapIdle,
            onVisibleBounds = onVisibleBounds,
            onConfirmRemove = onConfirmRemove,
            onDismissRemove = onDismissRemove,
            onRetryLoad = onRetryLoad,
            onCloseCourse = onCloseCourse,
            pageActions = pageActions,
            onPageCover = onPageCover,
            locateActions = locateActions,
            nearbyActions = nearbyActions,
            onAddToTrip = onAddToTrip,
            onBusTapped = onBusTapped,
        )
    }
}

@Composable
private fun MapContent(
    state: MapUiState,
    surface: MapSurface,
    snackbarHostState: SnackbarHostState,
    onBack: () -> Unit,
    onQueryChange: (String) -> Unit,
    onClearSearch: () -> Unit,
    onSelectGroup: (StopGroup) -> Unit,
    onStopTapped: (String) -> Unit,
    onCameraIdle: (Double, Double, Double) -> Unit,
    onMapIdle: ((Double, Double, Double, dev.karmakat.tbmieux.domain.GeoBounds?) -> Unit)? = null,
    onVisibleBounds: (dev.karmakat.tbmieux.domain.GeoBounds) -> Unit = {},
    onConfirmRemove: () -> Unit,
    onDismissRemove: () -> Unit,
    onRetryLoad: () -> Unit,
    onCloseCourse: () -> Unit,
    pageActions: StopPageActions,
    onPageCover: (CameraPadding) -> Unit = {},
    locateActions: LocateActions = LocateActions(),
    nearbyActions: NearbyActions = NearbyActions(),
    onAddToTrip: () -> Unit = {},
    onBusTapped: (String?) -> Unit = {},
) {
    // Page d'arrêt : elle recouvre la carte et ses commandes ; le détail d'une course redonne la carte au-dessus d'un panneau.
    val pageOpen = state.sheet != null && state.sheet.course == null
    // Liste d'un arrêt à plusieurs lignes : aucune ligne n'est désignée sur la carte.
    val listOnly = state.sheet?.let { it.couplesReady && !it.showsLine && it.course == null } == true
    // Position de la page : gardée pendant le détail d'une course, neuve pour une autre page.
    val pagePosition = remember(state.sheet?.openedRef) { StopPagePosition() }
    var baseMapAvailable by remember { mutableStateOf(true) }
    val dark = isSystemInDarkTheme()
    val mapDescription = stringResource(R.string.map_description)
    val onUserMovedMap = nearbyActions.onUserMovedMap
    // Bus du couple sélectionné : pastille et libellé du sens déjà connus de la fiche.
    val busLines = state.sheet?.selectedCouple?.takeIf { !listOnly }?.let { couple ->
        val colors = lineBadgeColors(state.colors[couple.key.lineRef], couple.line.code)
        val tram = lineModeOf(state.colors[couple.key.lineRef]?.routeType, couple.line.code) == LineMode.Tram
        mapOf(couple.key to BusLine(couple.line.code, couple.label, colors.light.background, colors.dark.background, tram))
    }.orEmpty()
    // Ligne sélectionnée (E3) : seuls ses arrêts et son tracé. Les listes ne sont recalculées que si leurs entrées changent.
    val selectedLine = state.lineStops?.takeIf { !state.pickMode && !listOnly && it.key == state.sheet?.selected }
    val currentStop = state.sheet?.stop
    val rings = remember(selectedLine, currentStop) { if (selectedLine != null && currentStop != null) lineRingsOf(selectedLine, currentStop) else null }
    // Entre deux arrêts ou deux lignes, les anneaux précédents restent dessinés : les marqueurs de tout le réseau ne réapparaissent pas.
    val pending = state.sheet?.let { !listOnly && !state.pickMode && (!it.couplesReady || (it.selected != null && state.lineStops?.key != it.selected)) } == true
    val lastRings = remember { arrayOfNulls<dev.karmakat.tbmieux.domain.LineRings>(1) }
    val shownRings = rings ?: lastRings[0].takeIf { pending }
    if (!pending) lastRings[0] = rings
    val allMarkers = remember(state.stops, state.colors) { stopMarkers(state.stops, state.colors) }
    val busMarkers = state.buses?.markers(busLines).orEmpty()
    val busBubble = busBubbleOf(state.buses, busLines)
    val callbacks = remember(onStopTapped, onCameraIdle, onMapIdle, onVisibleBounds, onUserMovedMap, onBusTapped) {
        MapSurfaceCallbacks(onStopTapped = onStopTapped, onCameraIdle = onCameraIdle, onMapIdle = onMapIdle, onVisibleBounds = onVisibleBounds, onBaseMapAvailable = { baseMapAvailable = it }, onUserMovedMap = onUserMovedMap, onBusTapped = onBusTapped)
    }
    // Clavier fermé et champ sans focus dès qu'un arrêt s'ouvre (la recherche disparaît, le clavier resterait sur la page).
    val focus = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    val dismissSearch = {
        keyboard?.hide()
        focus.clearFocus(force = true)
    }
    LaunchedEffect(state.sheet?.openedRef) { if (state.sheet != null) dismissSearch() }
    Box(Modifier.fillMaxSize().testTag(MAP_SCREEN_TAG).background(MaterialTheme.colorScheme.surfaceVariant)) {
        if (state.ready) {
            // Une carte est peu utilisable avec TalkBack : sa description renvoie vers la recherche et la liste (alternative complète).
            Box(Modifier.fillMaxSize().semantics { contentDescription = mapDescription }) {
                surface.Content(
                    model = MapSurfaceModel(state.stops, state.selectedStopRef, state.route.takeIf { !listOnly } ?: state.pickRoute, state.camera, state.center, state.zoom, dark, state.userFix, initialPadding = if (state.following) state.cover else CameraPadding.None, buses = busMarkers, busBubble = busBubble, markers = if (shownRings == null) allMarkers else emptyList(), tramTraces = if (shownRings == null) state.tramTraces else emptyList(), line = shownRings),
                    callbacks = callbacks,
                    modifier = Modifier.fillMaxSize(),
                )
            }
        } else {
            CircularProgressIndicator(Modifier.align(Alignment.Center))
        }

        if (!pageOpen) {
            Column(Modifier.align(Alignment.TopCenter).statusBarsPadding().padding(horizontal = 12.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                SearchBar(state, onBack, onQueryChange, onClearSearch)
                SearchResults(state.search) { group ->
                    dismissSearch()
                    onSelectGroup(group)
                }
                Pills(state, baseMapAvailable, onRetryLoad)
            }

            BoxWithConstraints(Modifier.align(Alignment.BottomCenter).fillMaxWidth()) {
                val boxHeight = maxHeight
                val density = LocalDensity.current
                val topInsetDp = with(density) { WindowInsets.statusBars.getTop(density).toDp().value }
                val navBottom = with(density) { WindowInsets.navigationBars.getBottom(density).toDp() }
                // Hauteur mesurée de l'en-tête réduit : le cran réduit grandit avec la police (jamais tronqué à 150–200 %).
                var collapsedContentPx by rememberSaveable { mutableIntStateOf(0) }
                val collapsedContentDp = with(density) { collapsedContentPx.toDp().value }
                val heights = remember(boxHeight, topInsetDp, navBottom, collapsedContentDp) { PanelHeights.of(boxHeight.value, topInsetDp, navBottom.value, collapsedContentDp) }
                val detent = state.nearbyDetent
                val target = heights.of(detent)
                // Hauteur du volet : animée vers le cran voulu, ou celle du doigt pendant le glisser (accroche au cran le plus proche au lâcher).
                val panel = rememberPanelController(heights, detent, nearbyActions.onSetDetent)
                // Zone masquée par le volet : cran visé (pas la hauteur animée).
                if (state.sheet == null) {
                    val coverBottomDp = target + navBottom.value
                    LaunchedEffect(coverBottomDp, topInsetDp) {
                        nearbyActions.onCoverChanged(CameraPadding(topDp = topInsetDp + NEARBY_TOP_COVER.value, bottomDp = coverBottomDp))
                    }
                }
                Column(Modifier.fillMaxWidth().navigationBarsPadding()) {
                    // « Ma position » flotte au-dessus du volet et suit sa hauteur.
                    LocateControls(state, locateActions)
                    Attribution(Modifier.align(Alignment.End))
                    if (state.sheet == null) {
                        // Pastille : le nombre d'arrêts autour de la position ; sans position, « Proches » n'affiche rien (pas de nombre).
                        val count = if (state.stopsAvailable && state.userFix != null) state.userNearby.size else null
                        NearbyPanel(
                            detent = detent,
                            height = panel.state.height.dp,
                            nearbyCount = count,
                            located = state.userFix != null,
                            onCollapsedContentMeasured = { collapsedContentPx = it },
                            tab = state.nearbyTab,
                            actions = nearbyActions,
                            onDragDelta = panel.onDrag,
                            onDragEnd = panel.onEnd,
                            onDragCancel = panel.onCancel,
                        ) {
                            when {
                                state.nearbyTab == NearbyTab.Zone -> ZoneContent(state, onStopTapped, nearbyActions.onOpenPassage)
                                state.userFix != null -> UserNearbyContent(state.userNearby, state.stopsAvailable, state.ready, onStopTapped, locateActions.onClear)
                                else -> NearbyLocatePrompt(state.locate, locateActions)
                            }
                        }
                    } else {
                        state.sheet.course?.let { course ->
                            CoursePanel(state, state.sheet, course, boxHeight * COURSE_MAX_HEIGHT_FRACTION, onCloseCourse, onAddToTrip = onAddToTrip.takeIf { !state.pickMode })
                        }
                    }
                }
            }
        }
        state.sheet?.takeIf { pageOpen }?.let { StopPage(state, it, pageActions, onPageCover, pagePosition) }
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
        }
        // Choix d'un arrêt d'étape (C4) : ce que la carte propose.
        state.pickConstraint?.let { constraint ->
            val text = when {
                state.pickNoStopAfter -> stringResource(R.string.map_pick_no_stop_after)
                state.pickOrderUnknown -> stringResource(R.string.map_pick_order_unknown, constraint.lineCode)
                constraint.isAlight && constraint.afterStopRef != null -> stringResource(R.string.map_pick_alight_hint, constraint.lineCode)
                constraint.isAlight -> stringResource(R.string.map_pick_alight_any_hint, constraint.lineCode)
                else -> stringResource(R.string.map_pick_board_hint, constraint.lineCode)
            }
            Pill(text, Modifier.testTag(MAP_PICK_HINT_TAG))
        }
        if (state.severalQuays) Pill(stringResource(R.string.map_search_several))
        if (!baseMapAvailable) {
            Pill(stringResource(R.string.map_base_unavailable), Modifier.testTag(MAP_BASE_UNAVAILABLE_TAG))
            MapDiagnostics.lastIssue?.let { Pill(stringResource(R.string.map_base_unavailable_detail, it), Modifier.testTag(MAP_BASE_DETAIL_TAG)) }
        }
    }
}

/** Mention OSM : toujours visible, quel que soit l'état de la carte et de la fiche. */
@Composable
internal fun Attribution(modifier: Modifier) {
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

/**
 * Onglet « Dans la zone » (C8, D3 D4 D7) : une carte par groupe visible (30 au plus), les passages des huit premiers seulement ; sous le zoom
 * minimal, le message de zoom remplace la liste.
 */
@Composable
private fun ZoneContent(state: MapUiState, onStopTapped: (String) -> Unit, onOpenPassage: (String, dev.karmakat.tbmieux.domain.CoupleKey, String?) -> Unit) {
    val zone = state.zone
    Column(Modifier.testTag(MAP_NEARBY_TAG)) {
        if (state.showZoomHint) {
            Text(
                stringResource(R.string.map_zoom_hint),
                Modifier.padding(horizontal = 16.dp, vertical = 12.dp).testTag(MAP_ZONE_HINT_TAG).semantics { liveRegion = LiveRegionMode.Polite },
                style = MaterialTheme.typography.bodyMedium,
            )
        } else if (zone.isEmpty()) {
            Text(
                // Pas de message tant que la carte n'a pas rapporté ses limites visibles (la zone n'est pas encore connue).
                stringResource(R.string.map_zone_empty).takeIf { state.ready && state.visibleBounds != null } ?: "",
                Modifier.padding(horizontal = 16.dp, vertical = 12.dp).testTag(MAP_ZONE_EMPTY_TAG),
                style = MaterialTheme.typography.bodyMedium,
            )
        } else {
            if (state.zoneTruncated) {
                Text(
                    stringResource(R.string.map_zone_truncated, MapDefaults.ZONE_COUNT),
                    Modifier.padding(horizontal = 16.dp, vertical = 4.dp).testTag(MAP_ZONE_TRUNCATED_TAG),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            LazyColumn {
                itemsIndexed(zone, key = { _, group -> group.stopPointRef }) { index, group ->
                    NearbyStopCard(
                        group,
                        state.nearbyRows[group.stopPointRef].orEmpty(),
                        state.colors,
                        pending = group.stopPointRef in state.nearbyPending,
                        showPassagesHint = index >= MapDefaults.NEARBY_COUNT,
                        onOpen = { onStopTapped(group.stopPointRef) },
                        onOpenPassage = { row, d -> onOpenPassage(group.stopPointRef, row.couple.key, d.display.journeyRef) },
                    )
                }
            }
        }
    }
}

const val MAP_ZONE_HINT_TAG = "map_zone_hint"
const val MAP_ZONE_EMPTY_TAG = "map_zone_empty"
const val MAP_ZONE_TRUNCATED_TAG = "map_zone_truncated"
const val MAP_NEARBY_LOCATE_TAG = "map_nearby_locate"
const val MAP_NEARBY_LOCATE_BUTTON_TAG = "map_nearby_locate_button"

/**
 * « Proches » sans position : aucun arrêt, aucun passage ; un texte et le bouton qui lance le flux de « Ma position » (permission) ou, après
 * un refus définitif, ouvre les réglages de l'application (mêmes actions que le bouton de la carte).
 */
@Composable
private fun NearbyLocatePrompt(locate: LocateStatus, actions: LocateActions) {
    val permanent = (locate as? LocateStatus.Failed)?.reason == LocateFailure.DeniedPermanently
    val locating = locate is LocateStatus.Locating
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp).testTag(MAP_NEARBY_LOCATE_TAG), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(stringResource(R.string.map_nearby_locate_prompt), style = MaterialTheme.typography.bodyMedium)
        Button(
            onClick = if (permanent) actions.onOpenAppSettings else actions.onLocate,
            enabled = permanent || (!locating && !actions.busy),
            modifier = Modifier.defaultMinSize(minHeight = 48.dp).testTag(MAP_NEARBY_LOCATE_BUTTON_TAG),
        ) {
            Text(stringResource(if (permanent) R.string.map_locate_settings_app else R.string.map_nearby_locate_button))
        }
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


// --- Ma position (C3) --------------------------------------------------------------------------------------------------

/** Effets de « Ma position » (le modèle de vue, ou des faux dans les tests). */
class LocateActions(
    val onLocate: () -> Unit = {},
    val onOpenAppSettings: () -> Unit = {},
    val onOpenLocationSettings: () -> Unit = {},
    val onDismiss: () -> Unit = {},
    /** « Effacer ma position » : retour à la liste des arrêts proches du centre de la carte. */
    val onClear: () -> Unit = {},
    /** Demande de permission en cours : le bouton est désactivé. */
    val busy: Boolean = false,
)

/** Issue d'une demande de permission de position. */
internal enum class PermissionOutcome { Granted, Denied, Interrupted }

/**
 * Un résultat vide (demande interrompue : second toucher, activité recréée) n'est PAS un refus ; un refus est une réponse du
 * système où aucune permission n'est accordée.
 */
internal fun permissionOutcome(result: Map<String, Boolean>): PermissionOutcome = when {
    result.isEmpty() -> PermissionOutcome.Interrupted
    result.values.any { it } -> PermissionOutcome.Granted
    else -> PermissionOutcome.Denied
}

const val MAP_LOCATE_TAG = "map_locate"
const val MAP_LOCATE_MESSAGE_TAG = "map_locate_message"
const val MAP_LOCATE_RETRY_TAG = "map_locate_retry"
const val MAP_LOCATE_SETTINGS_TAG = "map_locate_settings"
const val MAP_USER_NEARBY_TAG = "map_user_nearby"
const val MAP_USER_FOUND_TAG = "map_user_found"
const val MAP_CLEAR_LOCATION_TAG = "map_clear_location"
const val MAP_USER_NEARBY_EMPTY_TAG = "map_user_nearby_empty"
const val MAP_USER_NEARBY_UNAVAILABLE_TAG = "map_user_nearby_unavailable"
const val MAP_ADD_TRIP_TAG = "map_add_trip"

fun mapUserNearbyTag(stopPointRef: String) = "map_user_nearby_$stopPointRef"

@Composable
private fun LocateControls(state: MapUiState, actions: LocateActions) {
    Column(Modifier.fillMaxWidth().padding(end = 12.dp, bottom = 6.dp), horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        val locating = state.locate is LocateStatus.Locating
        val following = state.following && state.userFix != null
        val description = stringResource(if (locating) R.string.map_locate_progress_description else R.string.map_locate_description)
        val followingState = stringResource(R.string.map_locate_following_state)
        // Plein quand actif (la position reste centrée dans la zone visible quand le volet change de cran), comme la maquette.
        Surface(
            shape = androidx.compose.foundation.shape.CircleShape,
            color = if (following) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surface,
            tonalElevation = 6.dp,
            shadowElevation = 4.dp,
        ) {
            IconButton(
                onClick = actions.onLocate,
                // Désactivé pendant la recherche ou la demande de permission (pas de seconde demande), mais toujours décrit.
                enabled = !locating && !actions.busy,
                modifier = Modifier.size(48.dp).testTag(MAP_LOCATE_TAG).semantics {
                    contentDescription = description
                    if (following) stateDescription = followingState
                },
            ) {
                if (locating) {
                    CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp)
                } else {
                    LocateIcon(if (following) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.primary)
                }
            }
        }
        val failed = state.locate as? LocateStatus.Failed
        if (failed != null) LocateMessage(failed.reason, actions)
    }
}

@Composable
private fun LocateMessage(reason: LocateFailure, actions: LocateActions) {
    val text = stringResource(
        when (reason) {
            LocateFailure.Denied -> R.string.map_locate_denied
            LocateFailure.DeniedPermanently -> R.string.map_locate_denied_permanently
            LocateFailure.Disabled -> R.string.map_locate_disabled
            LocateFailure.Unavailable -> R.string.map_locate_unavailable
        },
    )
    Surface(shape = RoundedCornerShape(16.dp), tonalElevation = 6.dp, shadowElevation = 2.dp, modifier = Modifier.testTag(MAP_LOCATE_MESSAGE_TAG)) {
        Column(Modifier.padding(start = 14.dp, top = 8.dp, end = 4.dp, bottom = 2.dp)) {
            Row(verticalAlignment = Alignment.Top) {
                Text(text, Modifier.weight(1f).padding(top = 6.dp).semantics { liveRegion = LiveRegionMode.Polite }, style = MaterialTheme.typography.bodyMedium)
                IconButton(onClick = actions.onDismiss, Modifier.size(48.dp)) {
                    Icon(Icons.Default.Close, contentDescription = stringResource(R.string.map_locate_dismiss))
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                when (reason) {
                    LocateFailure.DeniedPermanently -> TextButton(onClick = actions.onOpenAppSettings, Modifier.defaultMinSize(minHeight = 48.dp).testTag(MAP_LOCATE_SETTINGS_TAG)) {
                        Text(stringResource(R.string.map_locate_settings_app))
                    }
                    LocateFailure.Disabled -> TextButton(onClick = actions.onOpenLocationSettings, Modifier.defaultMinSize(minHeight = 48.dp).testTag(MAP_LOCATE_SETTINGS_TAG)) {
                        Text(stringResource(R.string.map_locate_settings_location))
                    }
                    else -> Unit
                }
                // Un refus définitif ne se rattrape qu'aux réglages ; tout le reste peut être réessayé.
                if (reason != LocateFailure.DeniedPermanently) {
                    TextButton(onClick = actions.onLocate, Modifier.defaultMinSize(minHeight = 48.dp).testTag(MAP_LOCATE_RETRY_TAG)) {
                        Text(stringResource(R.string.map_retry))
                    }
                }
            }
        }
    }
}

/** Icône « ma position » (cible), dessinée ici : l'ensemble d'icônes étendu n'est pas une dépendance du projet. */
@Composable
private fun LocateIcon(color: Color) {
    androidx.compose.foundation.Canvas(Modifier.size(24.dp)) {
        val c = center
        val r = size.minDimension * 0.28f
        val stroke = androidx.compose.ui.graphics.drawscope.Stroke(width = 2.dp.toPx())
        drawCircle(color, radius = r, center = c, style = stroke)
        drawCircle(color, radius = r * 0.45f, center = c)
        val tick = size.minDimension * 0.14f
        val edge = size.minDimension / 2f
        listOf(
            androidx.compose.ui.geometry.Offset(c.x, c.y - edge) to androidx.compose.ui.geometry.Offset(c.x, c.y - edge + tick),
            androidx.compose.ui.geometry.Offset(c.x, c.y + edge) to androidx.compose.ui.geometry.Offset(c.x, c.y + edge - tick),
            androidx.compose.ui.geometry.Offset(c.x - edge, c.y) to androidx.compose.ui.geometry.Offset(c.x - edge + tick, c.y),
            androidx.compose.ui.geometry.Offset(c.x + edge, c.y) to androidx.compose.ui.geometry.Offset(c.x + edge - tick, c.y),
        ).forEach { (a, b) -> drawLine(color, a, b, strokeWidth = 2.dp.toPx()) }
    }
}

/**
 * « Arrêts proches de vous » : alternative complète à la carte (TalkBack). Un élément = un nom d'arrêt (quais regroupés), sa
 * distance à vol d'oiseau et ses lignes ; le toucher ouvre la fiche du quai le plus proche.
 */
@Composable
private fun UserNearbyContent(nearby: List<NearbyGroup>, stopsAvailable: Boolean, ready: Boolean, onStopTapped: (String) -> Unit, onClearLocation: () -> Unit) {
    Column(Modifier.testTag(MAP_USER_NEARBY_TAG)) {
        Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = onClearLocation, Modifier.defaultMinSize(minHeight = 48.dp).testTag(MAP_CLEAR_LOCATION_TAG)) {
                Text(stringResource(R.string.map_user_clear))
            }
        }
        if (nearby.isEmpty() && !stopsAvailable) {
            // Arrêts pas (encore) lus : on ne dit pas qu'il n'y en a aucun à proximité.
            Text(
                stringResource(if (ready) R.string.map_user_nearby_unavailable else R.string.map_user_nearby_loading),
                Modifier.padding(horizontal = 16.dp, vertical = 12.dp).testTag(MAP_USER_NEARBY_UNAVAILABLE_TAG).semantics { liveRegion = LiveRegionMode.Polite },
                style = MaterialTheme.typography.bodyMedium,
            )
        } else if (nearby.isEmpty()) {
            Text(
                stringResource(R.string.map_user_nearby_empty, NearbyDefaults.RADIUS_METERS),
                Modifier.padding(horizontal = 16.dp, vertical = 12.dp).testTag(MAP_USER_NEARBY_EMPTY_TAG).semantics { liveRegion = LiveRegionMode.Polite },
                style = MaterialTheme.typography.bodyMedium,
            )
        } else {
            // Annonce TalkBack de la position trouvée (zone vive) : la carte ne dit rien à un lecteur d'écran.
            Text(
                pluralStringResource(R.plurals.map_user_found, nearby.size, nearby.size, NearbyDefaults.RADIUS_METERS),
                Modifier.padding(horizontal = 16.dp).testTag(MAP_USER_FOUND_TAG).semantics { liveRegion = LiveRegionMode.Polite },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            LazyColumn {
                items(nearby, key = { it.stopPointRef }) { item ->
                    val lines = item.lines.joinToString(", ") { it.code }
                    val description = stringResource(R.string.map_nearby_description, item.name, item.distanceMeters, lines)
                    Row(
                        Modifier.fillMaxWidth().defaultMinSize(minHeight = 56.dp).testTag(mapUserNearbyTag(item.stopPointRef))
                            .clickable(role = Role.Button) { onStopTapped(item.stopPointRef) }
                            .clearAndSetSemantics {
                                contentDescription = description
                                role = Role.Button
                                onClick { onStopTapped(item.stopPointRef); true }
                            }
                            .padding(horizontal = 16.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(item.name, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) { item.lines.take(5).forEach { LineBadge(it.code) } }
                        }
                        Text(stringResource(R.string.map_nearby_distance, item.distanceMeters), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
    }
}

private val LOCATION_PERMISSIONS = arrayOf(Manifest.permission.ACCESS_COARSE_LOCATION, Manifest.permission.ACCESS_FINE_LOCATION)

/** Vrai si au moins une des deux permissions de position est accordée (la position approximative suffit). */
internal fun hasLocationPermission(context: Context): Boolean =
    LOCATION_PERMISSIONS.any { ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED }

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

private fun Context.startActivitySafely(intent: Intent, onFailure: () -> Unit) {
    try {
        startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    } catch (e: ActivityNotFoundException) {
        onFailure()
    }
}
