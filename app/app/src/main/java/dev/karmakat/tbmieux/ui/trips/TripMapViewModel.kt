package dev.karmakat.tbmieux.ui.trips

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.karmakat.tbmieux.domain.BusLayer
import dev.karmakat.tbmieux.domain.CameraRequest
import dev.karmakat.tbmieux.domain.CoupleKey
import dev.karmakat.tbmieux.domain.VehiclePositionSource
import dev.karmakat.tbmieux.domain.DepartureSource
import dev.karmakat.tbmieux.domain.GeoPoint
import dev.karmakat.tbmieux.domain.GtfsLookup
import dev.karmakat.tbmieux.domain.MapDefaults
import dev.karmakat.tbmieux.domain.RouteColors
import dev.karmakat.tbmieux.domain.SheetPassages
import dev.karmakat.tbmieux.domain.StopCatalog
import dev.karmakat.tbmieux.domain.Trip
import dev.karmakat.tbmieux.domain.TripOverlay
import dev.karmakat.tbmieux.domain.buildTripOverlay
import dev.karmakat.tbmieux.domain.frameOf
import dev.karmakat.tbmieux.domain.lineBadgeColors
import dev.karmakat.tbmieux.ui.map.BusLoop
import java.time.Clock
import java.time.Duration
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout

data class TripMapUiState(
    /** État du détail (trajet, résultat, onglet et départ choisis, heure) : le même que l'écran de détail, partagé. */
    val detail: TripDetailUiState = TripDetailUiState(),
    /** Itinéraire dessiné (étape mise en avant comprise) ; `null` tant qu'il se charge ou si rien n'est dessinable. */
    val overlay: TripOverlay? = null,
    /** Tracés et positions en cours de lecture. */
    val overlayLoading: Boolean = true,
    /** Les positions des arrêts n'ont pas pu être lues : la carte est vide, la liste reste utilisable. */
    val mapFailed: Boolean = false,
    /** Étape mise en avant (carte ou liste) ; `null` = aucune. */
    val selectedStep: Int? = null,
    /** Prochains passages de la ligne de l'étape choisie à son arrêt de montée ; `null` sans étape choisie. */
    val stepPassages: SheetPassages? = null,
    val camera: CameraRequest = CameraRequest(0, MapDefaults.MERIGNAC, MapDefaults.DEFAULT_ZOOM),
    val center: GeoPoint = MapDefaults.MERIGNAC,
    val zoom: Double = MapDefaults.DEFAULT_ZOOM,
    /** Bus des étapes de l'itinéraire affiché (C5) ; `null` : rien à afficher (ou pas encore lu). */
    val buses: BusLayer? = null,
    /** Couleurs officielles des lignes (GTFS), pour les marqueurs de bus. */
    val lineColors: Map<String, RouteColors> = emptyMap(),
)

/**
 * Carte d'un trajet (C4, specs/09 §3.5). Partage l'état du détail ([detail] : onglet, départ choisi, résultats) : changer d'onglet ou
 * de départ ici le change aussi dans le détail, et rien n'est recalculé en double. Le tracé de chaque étape vient du GTFS
 * ([GtfsLookup]), les positions des arrêts du référentiel ([StopCatalog]) ; les bus de ses étapes sont suivis tant que l'écran est au
 * premier plan (specs/12). Toucher une
 * étape la met en avant et lit les prochains passages de sa ligne à l'arrêt de montée ([DepartureSource], règles de S3 à l'affichage).
 */
class TripMapViewModel(
    private val detail: TripDetailViewModel,
    private val catalog: StopCatalog,
    private val gtfs: GtfsLookup,
    private val departures: DepartureSource,
    private val clock: Clock,
    private val fetchTimeoutMillis: Long = FETCH_TIMEOUT_MILLIS,
    private val minRefreshGap: Duration = MIN_REFRESH_GAP,
    vehiclePositions: VehiclePositionSource? = null,
    /** Délai de la boucle des bus ; `null` (défaut) ou 0 : pas de boucle, l'application passe [BusLoop.REFRESH_INTERVAL]. */
    busRefreshInterval: Duration? = null,
) : ViewModel() {

    private data class Local(
        val base: TripOverlay? = null,
        val loading: Boolean = true,
        val mapFailed: Boolean = false,
        val selectedStep: Int? = null,
        val passages: SheetPassages? = null,
        val camera: CameraRequest = CameraRequest(0, MapDefaults.MERIGNAC, MapDefaults.DEFAULT_ZOOM),
        val center: GeoPoint = MapDefaults.MERIGNAC,
        val zoom: Double = MapDefaults.DEFAULT_ZOOM,
        val buses: BusLayer? = null,
        val lineColors: Map<String, RouteColors> = emptyMap(),
    )

    private val local = MutableStateFlow(Local())
    private var positions: Map<String, GeoPoint>? = null
    private var colors: Map<String, RouteColors>? = null
    private val shapes = HashMap<Pair<String, String>, List<GeoPoint>>()
    /** Tracés dont la lecture a échoué (stockés vides) : relus par « Réessayer ». */
    private val failedShapes = HashSet<Pair<String, String>>()
    private var overlayJob: Job? = null
    private var fetchJob: Job? = null
    private var cameraId = 0L
    private var lastTrip: Pair<Trip?, Int>? = null
    private var foreground = false
    private var busTargets: Set<CoupleKey> = emptySet()
    private val busLoop = BusLoop(viewModelScope, vehiclePositions, clock, busRefreshInterval) { layer -> local.update { it.copy(buses = layer) } }

    /**
     * L'état se calcule seulement tant que l'écran l'observe (comme celui du détail : son ticker s'arrête avec le dernier abonné).
     * Le tracé suit le trajet affiché et l'onglet choisi, ici ou dans le détail : il est relu quand l'un des deux change.
     */
    val uiState: StateFlow<TripMapUiState> = combine(detail.uiState, local) { d, l ->
        TripMapUiState(
            detail = d,
            overlay = l.base?.withSelectedStep(l.selectedStep),
            overlayLoading = l.loading,
            mapFailed = l.mapFailed,
            selectedStep = l.selectedStep,
            stepPassages = l.passages,
            camera = l.camera,
            center = l.center,
            zoom = l.zoom,
            buses = l.buses,
            lineColors = l.lineColors,
        )
    }
        .onEach {
            requestOverlay(it.detail.trip, it.detail.selectedItinerary)
            followBuses(it.detail.trip, it.detail.selectedItinerary)
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), TripMapUiState())

    private fun requestOverlay(trip: Trip?, index: Int) {
        if (lastTrip == trip to index) return
        lastTrip = trip to index
        overlayJob?.cancel()
        overlayJob = viewModelScope.launch { rebuild(trip, index) }
    }

    private fun followBuses(trip: Trip?, index: Int) {
        busTargets = trip?.itineraries?.getOrNull(index)?.steps.orEmpty().map { CoupleKey(it.lineRef, it.directionRef) }.toSet()
        syncBuses()
    }

    private fun syncBuses() = busLoop.watch(if (foreground) busTargets else emptySet())

    /** Ouverture ou retour de l'écran (`ON_START`) : même actualisation que le détail (mêmes plafonds), et suivi des bus. */
    fun onScreenStarted() {
        foreground = true
        syncBuses()
        detail.onScreenStarted()
    }

    /** Écran en arrière-plan ou quitté : plus aucun appel pour les bus. */
    fun onScreenStopped() {
        foreground = false
        syncBuses()
    }

    fun refresh() = detail.refresh()

    /** Marqueur de bus touché, ou toucher à côté (`null`). */
    fun onBusTapped(id: String?) = busLoop.tap(id)

    fun selectItinerary(index: Int) = detail.selectItinerary(index)

    fun showPrevious() = detail.showPrevious()

    fun showNext() = detail.showNext()

    /** « Réessayer » la lecture des tracés et des positions. */
    fun retryMap() {
        positions = null
        failedShapes.forEach { shapes.remove(it) }
        failedShapes.clear()
        val (trip, index) = lastTrip ?: return
        overlayJob?.cancel()
        overlayJob = viewModelScope.launch { rebuild(trip, index) }
    }

    private suspend fun rebuild(trip: Trip?, index: Int) {
        fetchJob?.cancel()
        local.update { it.copy(base = null, loading = trip != null, mapFailed = false, selectedStep = null, passages = null) }
        val itinerary = trip?.itineraries?.getOrNull(index) ?: return
        val steps = itinerary.steps
        val known = positions ?: try {
            catalog.mapStops().associate { it.stopPointRef to it.position }.also { positions = it }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            local.update { it.copy(loading = false, mapFailed = true) }
            return
        }
        val palette = colors ?: try {
            gtfs.routeColors().also { colors = it }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            emptyMap()
        }
        local.update { it.copy(lineColors = palette) }
        for (key in steps.map { it.lineRef to it.directionRef }.distinct()) {
            if (key in shapes) continue
            shapes[key] = try {
                gtfs.shape(key.first, key.second)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                failedShapes += key
                emptyList()
            }
        }
        val overlay = buildTripOverlay(
            itineraryIndex = index,
            steps = steps,
            shapes = shapes,
            positions = known,
            colors = { step ->
                val badge = lineBadgeColors(palette[step.lineRef], step.lineCode)
                badge.light.background to badge.dark.background
            },
        )
        val frame = frameOf(overlay.allPoints())
        local.update { state ->
            val camera = frame?.let { CameraRequest(++cameraId, it.first, it.second) } ?: state.camera
            state.copy(
                base = overlay.takeUnless { it.isEmpty },
                loading = false,
                camera = camera,
                center = frame?.first ?: state.center,
                zoom = frame?.second ?: state.zoom,
            )
        }
    }

    /** La carte a fini de bouger : centre et zoom courants (caméra initiale si la vue native est recréée). */
    fun onCameraIdle(latitude: Double, longitude: Double, zoom: Double) {
        local.update { it.copy(center = GeoPoint(latitude, longitude), zoom = zoom) }
    }

    /**
     * Met l'étape [index] en avant (touchée sur la carte ou dans la liste), cadre la carte sur elle et lit les prochains passages de sa
     * ligne à l'arrêt de montée. Une étape déjà choisie n'est pas relue avant [minRefreshGap].
     */
    fun selectStep(index: Int) {
        val trip = detail.uiState.value.trip ?: return
        val step = trip.itineraries.getOrNull(detail.uiState.value.selectedItinerary)?.steps?.getOrNull(index) ?: return
        val previous = local.value
        val sameStep = previous.selectedStep == index
        val loaded = previous.passages as? SheetPassages.Loaded
        if (sameStep && (previous.passages is SheetPassages.Loading || (loaded != null && Duration.between(loaded.fetchedAt, clock.instant()) < minRefreshGap))) return
        val points = previous.base?.pointsOfStep(index).orEmpty()
        val frame = frameOf(points)
        local.update { state ->
            state.copy(
                selectedStep = index,
                // Les anciens passages de la même étape restent affichés pendant l'actualisation.
                passages = if (sameStep && state.passages is SheetPassages.Loaded) state.passages else SheetPassages.Loading,
                camera = if (!sameStep && frame != null) CameraRequest(++cameraId, frame.first, frame.second) else state.camera,
                center = if (!sameStep && frame != null) frame.first else state.center,
                zoom = if (!sameStep && frame != null) frame.second else state.zoom,
            )
        }
        fetchJob?.cancel()
        fetchJob = viewModelScope.launch {
            val result = try {
                SheetPassages.Loaded(withTimeout(fetchTimeoutMillis) { departures.fetch(step.boardStopRef, null) }, clock.instant())
            } catch (e: TimeoutCancellationException) {
                SheetPassages.Failed
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                SheetPassages.Failed
            }
            local.update { state ->
                if (state.selectedStep != index) {
                    state
                } else {
                    // Un échec d'actualisation garde les passages déjà affichés.
                    state.copy(passages = if (result is SheetPassages.Failed && state.passages is SheetPassages.Loaded) state.passages else result)
                }
            }
        }
    }

    companion object {
        const val FETCH_TIMEOUT_MILLIS = 10_000L
        val MIN_REFRESH_GAP: Duration = Duration.ofSeconds(15)
    }
}
