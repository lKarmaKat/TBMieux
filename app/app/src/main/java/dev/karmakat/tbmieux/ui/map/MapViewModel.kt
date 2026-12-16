package dev.karmakat.tbmieux.ui.map

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.karmakat.tbmieux.domain.CameraRequest
import dev.karmakat.tbmieux.domain.Couple
import dev.karmakat.tbmieux.domain.CoupleKey
import dev.karmakat.tbmieux.domain.Departure
import dev.karmakat.tbmieux.domain.DepartureSource
import dev.karmakat.tbmieux.domain.DirectionResolver
import dev.karmakat.tbmieux.domain.FavoriteRepository
import dev.karmakat.tbmieux.domain.GeoPoint
import dev.karmakat.tbmieux.domain.GtfsLookup
import dev.karmakat.tbmieux.domain.LastStopStore
import dev.karmakat.tbmieux.domain.MapDefaults
import dev.karmakat.tbmieux.domain.MapSearch
import dev.karmakat.tbmieux.domain.MapStop
import dev.karmakat.tbmieux.domain.MapUiState
import dev.karmakat.tbmieux.domain.NewFavorite
import dev.karmakat.tbmieux.domain.RouteOverlay
import dev.karmakat.tbmieux.domain.SheetPassages
import dev.karmakat.tbmieux.domain.StopGroup
import dev.karmakat.tbmieux.domain.StopSheet
import dev.karmakat.tbmieux.domain.StopCatalog
import dev.karmakat.tbmieux.domain.distanceMeters
import dev.karmakat.tbmieux.domain.lineBadgeColors
import dev.karmakat.tbmieux.domain.nearestStops
import dev.karmakat.tbmieux.domain.normalizeForSearch
import java.time.Clock
import java.time.Duration
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout

sealed interface MapEvent {
    /** Mode « choisir sur la carte » : l'arrêt choisi est renvoyé à l'écran qui l'a demandé. */
    data class Picked(val stopPointRef: String) : MapEvent

    data object FavoriteAdded : MapEvent
    data object FavoriteRemoved : MapEvent
    data object FavoriteFailed : MapEvent
}

/**
 * Carte d'exploration et fiche d'arrêt (C1). Toute la logique est ici, sans MapLibre : la vue de carte est une simple surface qui
 * affiche l'état et rapporte les touchers (voir `MapSurface`).
 */
@OptIn(FlowPreview::class)
class MapViewModel(
    private val pickMode: Boolean,
    private val catalog: StopCatalog,
    private val directions: DirectionResolver,
    private val gtfs: GtfsLookup,
    private val departures: DepartureSource,
    private val favorites: FavoriteRepository,
    private val lastStop: LastStopStore,
    private val clock: Clock,
    private val searchDebounceMillis: Long = SEARCH_DEBOUNCE_MILLIS,
    private val tickMillis: Long = TICK_MILLIS,
    private val minRefreshGap: Duration = MIN_REFRESH_GAP,
) : ViewModel() {

    private val _state = MutableStateFlow(MapUiState(pickMode = pickMode, now = clock.instant()))
    val uiState: StateFlow<MapUiState> = _state

    private val query = MutableStateFlow("")
    private var loadJob: Job? = null
    private var sheetJob: Job? = null
    private var fetchJob: Job? = null
    private var tickJob: Job? = null
    private var searchGroupJob: Job? = null
    private var cameraId = 0L

    private val _events = Channel<MapEvent>(Channel.BUFFERED)
    val events: Flow<MapEvent> = _events.receiveAsFlow()

    init {
        loadStops()
        viewModelScope.launch {
            catalog.isEmpty.distinctUntilChanged().collect { empty ->
                _state.update { it.copy(referentielEmpty = empty) }
                // Les référentiels arrivent après l'ouverture (premier lancement) : les arrêts se chargent alors.
                if (!empty && _state.value.stops.isEmpty()) loadStops()
            }
        }
        viewModelScope.launch { favorites.favorites.collect { list -> _state.update { it.copy(favorites = list) } } }
        viewModelScope.launch { query.debounce(searchDebounceMillis).distinctUntilChanged().collectLatest { runSearch(it) } }
    }

    // --- Chargement ------------------------------------------------------------------------------------------

    private fun loadStops() {
        if (loadJob?.isActive == true) return
        loadJob = viewModelScope.launch {
            var failed = false
            val stops = try {
                catalog.mapStops()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                failed = true
                emptyList()
            }
            val colors = try {
                gtfs.routeColors()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                emptyMap()
            }
            // Centre : dernier arrêt vu (s'il existe encore), sinon Mérignac. Une seule fois : jamais après un geste de l'utilisateur.
            val last = try {
                lastStop.get()?.let { ref -> stops.firstOrNull { it.stopPointRef == ref } }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                null
            }
            _state.update { state ->
                val camera = if (!state.ready && last != null) CameraRequest(++cameraId, last.position, MapDefaults.STOP_ZOOM) else state.camera
                val center = if (!state.ready) camera.target else state.center
                val zoom = if (!state.ready) camera.zoom else state.zoom
                state.copy(
                    ready = true,
                    loadFailed = failed,
                    stops = stops,
                    colors = colors,
                    camera = camera,
                    center = center,
                    zoom = zoom,
                    nearby = nearestStops(stops, center),
                )
            }
        }
    }

    fun retryLoad() = loadStops()

    // --- Caméra ----------------------------------------------------------------------------------------------

    /** La carte a fini de bouger (geste ou déplacement demandé) : liste des arrêts proches recalculée autour du centre. */
    fun onCameraIdle(latitude: Double, longitude: Double, zoom: Double) {
        _state.update {
            val center = GeoPoint(latitude, longitude)
            it.copy(center = center, zoom = zoom, nearby = nearestStops(it.stops, center))
        }
    }

    private fun moveCamera(target: GeoPoint, zoom: Double) {
        _state.update { it.copy(camera = CameraRequest(++cameraId, target, zoom)) }
    }

    // --- Recherche (même moteur que E2) ---------------------------------------------------------------------

    fun onQueryChange(text: String) {
        _state.update { it.copy(query = text, severalQuays = false) }
        query.value = text
    }

    private suspend fun runSearch(text: String) {
        if (normalizeForSearch(text).isEmpty()) {
            _state.update { it.copy(search = MapSearch.Idle) }
            return
        }
        _state.update { it.copy(search = MapSearch.Loading) }
        val result = try {
            val groups = catalog.searchStops(text, MAX_RESULTS)
            if (groups.isEmpty()) MapSearch.NoResults(text.trim()) else MapSearch.Results(groups)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            MapSearch.Error
        }
        _state.update { it.copy(search = result) }
    }

    fun clearSearch() {
        query.value = ""
        _state.update { it.copy(query = "", search = MapSearch.Idle) }
    }

    /** Résultat de recherche touché : la carte se centre sur ses quais ; un quai unique ouvre directement sa fiche. */
    fun selectGroup(group: StopGroup) {
        if (searchGroupJob?.isActive == true) return
        searchGroupJob = viewModelScope.launch {
            val refs = try {
                catalog.stopPointsOf(group.areaRefs).map { it.stopPointRef }.toSet()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { it.copy(search = MapSearch.Error) }
                return@launch
            }
            val quays = _state.value.stops.filter { it.stopPointRef in refs }
            if (quays.isEmpty()) {
                _state.update { it.copy(search = MapSearch.NoResults(group.name)) }
                return@launch
            }
            query.value = ""
            _state.update { it.copy(query = "", search = MapSearch.Idle) }
            if (quays.size == 1) {
                moveCamera(quays.single().position, MapDefaults.STOP_ZOOM)
                selectStop(quays.single().stopPointRef)
            } else {
                val center = GeoPoint(quays.map { it.latitude }.average(), quays.map { it.longitude }.average())
                val spread = quays.maxOf { distanceMeters(center, it.position) }
                val zoom = when {
                    spread < 150 -> MapDefaults.STOP_ZOOM
                    spread < 600 -> 16.0
                    else -> MapDefaults.DEFAULT_ZOOM
                }
                closeSheet()
                moveCamera(center, zoom)
                _state.update { it.copy(severalQuays = true) }
            }
        }
    }

    // --- Fiche d'arrêt -----------------------------------------------------------------------------------------

    /** Arrêt touché (carte ou liste) : ouvre sa fiche avec tous ses couples ligne + sens. */
    fun selectStop(stopPointRef: String) {
        val stop = _state.value.stops.firstOrNull { it.stopPointRef == stopPointRef } ?: return
        sheetJob?.cancel()
        fetchJob?.cancel()
        _state.update { it.copy(sheet = StopSheet(stop), route = null, severalQuays = false, now = clock.instant()) }
        startTicker()
        sheetJob = viewModelScope.launch {
            try {
                lastStop.set(stopPointRef)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // Mémoriser le dernier arrêt est un confort : jamais bloquant.
            }
            val couples = buildCouples(stop)
            val wheelchair = try {
                gtfs.wheelchair(stopPointRef)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                dev.karmakat.tbmieux.domain.Wheelchair.Unknown
            }
            updateSheet(stopPointRef) { it.copy(couples = couples, selected = couples.firstOrNull()?.key, wheelchair = wheelchair) }
            updateRoute()
            fetchPassages(stop)
        }
    }

    fun closeSheet() {
        sheetJob?.cancel()
        fetchJob?.cancel()
        tickJob?.cancel()
        _state.update { it.copy(sheet = null, route = null) }
    }

    private suspend fun buildCouples(stop: MapStop): List<Couple> {
        val result = ArrayList<Couple>()
        for (line in stop.lines) {
            for (option in directions.optionsForLine(line.lineRef)) {
                // Libellé générique (« Aller ») : le terminus du GTFS vaut mieux.
                val headsign = if (option.spokenLabel != null) {
                    try {
                        gtfs.headsign(line.lineRef, option.directionRef)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        null
                    }
                } else {
                    null
                }
                result += Couple(
                    key = CoupleKey(line.lineRef, option.directionRef),
                    line = line,
                    label = headsign ?: option.label,
                    spokenLabel = if (headsign == null) option.spokenLabel else null,
                )
            }
        }
        return result
    }

    private fun fetchPassages(stop: MapStop) {
        fetchJob?.cancel()
        fetchJob = viewModelScope.launch {
            _state.update { s -> s.copy(sheet = s.sheet?.takeIf { it.stop.stopPointRef == stop.stopPointRef }?.copy(refreshing = true) ?: s.sheet) }
            val result = try {
                // Une requête pour tout l'arrêt (toutes lignes) ; le filtre par couple se fait à l'affichage.
                val batch = withTimeout(FETCH_TIMEOUT_MILLIS) { departures.fetch(stop.stopPointRef, null) }
                SheetPassages.Loaded(batch, clock.instant())
            } catch (e: TimeoutCancellationException) {
                SheetPassages.Failed
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                SheetPassages.Failed
            }
            updateSheet(stop.stopPointRef) { sheet ->
                val refined = (result as? SheetPassages.Loaded)?.let { refine(sheet, it.batch.departures) } ?: sheet
                // Un échec d'actualisation garde les passages déjà affichés ; sans passages, il est signalé.
                val passages = if (result is SheetPassages.Failed && sheet.passages is SheetPassages.Loaded) sheet.passages else result
                refined.copy(passages = passages, refreshing = false)
            }
            if (result is SheetPassages.Loaded) updateRoute()
            _state.update { it.copy(now = clock.instant()) }
        }
    }

    /**
     * Précise les couples avec les passages observés : le terminus (`DirectionName`) prime sur le libellé connu, et un sens qu'aucun
     * passage n'a été observé pour une ligne qui en a dans l'autre sens n'est pas proposé (l'arrêt ne le dessert pas).
     */
    private fun refine(sheet: StopSheet, observed: List<Departure>): StopSheet {
        val dirsByLine = observed.groupBy({ it.lineRef }, { it.directionRef }).mapValues { it.value.toSet() }
        val couples = sheet.couples
            .filter { c -> dirsByLine[c.key.lineRef].let { dirs -> dirs == null || c.key.directionRef in dirs } }
            .map { c ->
                val name = observed.firstNotNullOfOrNull {
                    if (it.lineRef == c.key.lineRef && it.directionRef == c.key.directionRef) it.directionName?.takeIf(String::isNotBlank) else null
                }
                if (name != null) c.copy(label = name, spokenLabel = null) else c
            }
        val selected = sheet.selected?.takeIf { key -> couples.any { it.key == key } }
            // Le premier couple qui a un passage, sinon le premier.
            ?: couples.firstOrNull { c -> observed.any { it.lineRef == c.key.lineRef && it.directionRef == c.key.directionRef } }?.key
            ?: couples.firstOrNull()?.key
        return sheet.copy(couples = couples, selected = selected)
    }

    fun selectCouple(key: CoupleKey) {
        val sheet = _state.value.sheet ?: return
        if (sheet.couples.none { it.key == key } || sheet.selected == key) return
        updateSheet(sheet.stop.stopPointRef) { it.copy(selected = key) }
        viewModelScope.launch { updateRoute() }
    }

    fun toggleExpanded() {
        val sheet = _state.value.sheet ?: return
        updateSheet(sheet.stop.stopPointRef) { it.copy(expanded = !it.expanded) }
    }

    /** Actualise les passages (au plus une fois toutes les 15 s). */
    fun refresh() {
        val sheet = _state.value.sheet ?: return
        if (sheet.refreshing) return
        val loaded = sheet.passages as? SheetPassages.Loaded
        if (loaded != null && Duration.between(loaded.fetchedAt, clock.instant()) < minRefreshGap) return
        fetchPassages(sheet.stop)
    }

    private fun updateSheet(stopPointRef: String, transform: (StopSheet) -> StopSheet) {
        _state.update { state ->
            val sheet = state.sheet ?: return@update state
            if (sheet.stop.stopPointRef != stopPointRef) state else state.copy(sheet = transform(sheet))
        }
    }

    /** Tracé du couple sélectionné (GTFS), dans la couleur de la ligne ; aucun tracé connu = fiche inchangée sauf l'indication. */
    private suspend fun updateRoute() {
        val state = _state.value
        val sheet = state.sheet ?: return
        val couple = sheet.selectedCouple
        if (couple == null) {
            _state.update { it.copy(route = null) }
            return
        }
        val points = try {
            gtfs.shape(couple.key.lineRef, couple.key.directionRef)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            emptyList()
        }
        val colors = lineBadgeColors(state.colors[couple.key.lineRef], couple.line.code)
        _state.update { s ->
            // Le couple a pu changer pendant la lecture : on ne pose que le tracé du couple encore sélectionné.
            if (s.sheet?.selected != couple.key) {
                s
            } else {
                val overlay = points.takeIf { it.size >= 2 }?.let { RouteOverlay(couple.key, it, colors.light.background, colors.dark.background) }
                s.copy(route = overlay, sheet = s.sheet.copy(routeUnavailable = overlay == null))
            }
        }
    }

    private fun startTicker() {
        tickJob?.cancel()
        // 0 : pas de ticker (tests : une boucle infinie empêcherait `runTest` de se terminer).
        if (tickMillis <= 0) return
        tickJob = viewModelScope.launch {
            while (true) {
                delay(tickMillis)
                _state.update { it.copy(now = clock.instant()) }
            }
        }
    }

    // --- Favoris : une étoile = un favori ---------------------------------------------------------------------

    /** Étoile touchée : crée le favori du couple, ou demande confirmation pour le retirer. */
    fun onStarTapped(key: CoupleKey) {
        val state = _state.value
        val sheet = state.sheet ?: return
        val couple = sheet.couples.firstOrNull { it.key == key } ?: return
        if (state.favoriteOf(key) != null) {
            updateSheet(sheet.stop.stopPointRef) { it.copy(confirmRemove = key) }
            return
        }
        viewModelScope.launch {
            try {
                favorites.add(
                    NewFavorite(
                        stopPointRef = sheet.stop.stopPointRef,
                        lineRef = key.lineRef,
                        directionRef = key.directionRef,
                        stopName = sheet.stop.name,
                        lineCode = couple.line.code,
                        directionLabel = couple.label,
                    ),
                )
                _events.send(MapEvent.FavoriteAdded)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _events.send(MapEvent.FavoriteFailed)
            }
        }
    }

    fun confirmRemoveFavorite() {
        val state = _state.value
        val sheet = state.sheet ?: return
        val key = sheet.confirmRemove ?: return
        updateSheet(sheet.stop.stopPointRef) { it.copy(confirmRemove = null) }
        val favorite = state.favoriteOf(key) ?: return
        viewModelScope.launch {
            try {
                favorites.remove(favorite.id)
                _events.send(MapEvent.FavoriteRemoved)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _events.send(MapEvent.FavoriteFailed)
            }
        }
    }

    fun dismissRemoveFavorite() {
        val sheet = _state.value.sheet ?: return
        updateSheet(sheet.stop.stopPointRef) { it.copy(confirmRemove = null) }
    }

    // --- Mode « choisir sur la carte » ---------------------------------------------------------------------------

    /** Renvoie l'arrêt de la fiche à l'écran appelant (ajout d'un favori). */
    fun choose() {
        val sheet = _state.value.sheet ?: return
        if (!pickMode) return
        viewModelScope.launch { _events.send(MapEvent.Picked(sheet.stop.stopPointRef)) }
    }

    companion object {
        const val SEARCH_DEBOUNCE_MILLIS = 250L
        const val MAX_RESULTS = 8
        const val TICK_MILLIS = 15_000L
        const val FETCH_TIMEOUT_MILLIS = 10_000L
        val MIN_REFRESH_GAP: Duration = Duration.ofSeconds(15)
    }
}
