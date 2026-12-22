package dev.karmakat.tbmieux.ui.map

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.karmakat.tbmieux.domain.AlertCache
import dev.karmakat.tbmieux.domain.AlertRefreshLauncher
import dev.karmakat.tbmieux.domain.CameraPadding
import dev.karmakat.tbmieux.domain.CameraRequest
import dev.karmakat.tbmieux.domain.VehiclePositionSource
import dev.karmakat.tbmieux.domain.Couple
import dev.karmakat.tbmieux.domain.CoupleKey
import dev.karmakat.tbmieux.domain.CourseView
import dev.karmakat.tbmieux.domain.DayTimetable
import dev.karmakat.tbmieux.domain.Departure
import dev.karmakat.tbmieux.domain.DepartureCache
import dev.karmakat.tbmieux.domain.DepartureSource
import dev.karmakat.tbmieux.domain.DirectionResolver
import dev.karmakat.tbmieux.domain.FavoriteRepository
import dev.karmakat.tbmieux.domain.GeoBounds
import dev.karmakat.tbmieux.domain.GeoPoint
import dev.karmakat.tbmieux.domain.GtfsLookup
import dev.karmakat.tbmieux.domain.LastStopStore
import dev.karmakat.tbmieux.domain.LocateFailure
import dev.karmakat.tbmieux.domain.LocateStatus
import dev.karmakat.tbmieux.domain.LocationProvider
import dev.karmakat.tbmieux.domain.LocationResult
import dev.karmakat.tbmieux.domain.MapDefaults
import dev.karmakat.tbmieux.domain.MapFocus
import dev.karmakat.tbmieux.domain.MapSearch
import dev.karmakat.tbmieux.domain.MapStop
import dev.karmakat.tbmieux.domain.MapUiState
import dev.karmakat.tbmieux.domain.NearbyDefaults
import dev.karmakat.tbmieux.domain.NearbyGroup
import dev.karmakat.tbmieux.domain.NearbyTab
import dev.karmakat.tbmieux.domain.NewFavorite
import dev.karmakat.tbmieux.domain.NoSchedule
import dev.karmakat.tbmieux.domain.ParisZone
import dev.karmakat.tbmieux.domain.PickConstraint
import dev.karmakat.tbmieux.domain.RefreshAlerts
import dev.karmakat.tbmieux.domain.RefreshDepartures
import dev.karmakat.tbmieux.domain.RouteOverlay
import dev.karmakat.tbmieux.domain.ScheduleSource
import dev.karmakat.tbmieux.domain.ScheduledPassage
import dev.karmakat.tbmieux.domain.SheetDetent
import dev.karmakat.tbmieux.domain.SheetPassages
import dev.karmakat.tbmieux.domain.StopCatalog
import dev.karmakat.tbmieux.domain.StopDepartures
import dev.karmakat.tbmieux.domain.StopGroup
import dev.karmakat.tbmieux.domain.StopRow
import dev.karmakat.tbmieux.domain.StopSheet
import dev.karmakat.tbmieux.domain.TimetableDates
import dev.karmakat.tbmieux.domain.TripPrefill
import dev.karmakat.tbmieux.domain.ZoneCouples
import dev.karmakat.tbmieux.domain.ZoneGroups
import dev.karmakat.tbmieux.domain.assignQuays
import dev.karmakat.tbmieux.domain.buildStopCouples
import dev.karmakat.tbmieux.domain.buildStopRows
import dev.karmakat.tbmieux.domain.defaultHour
import dev.karmakat.tbmieux.domain.distanceMeters
import dev.karmakat.tbmieux.domain.frameOf
import dev.karmakat.tbmieux.domain.lineBadgeColors
import dev.karmakat.tbmieux.domain.lineStopsOf
import dev.karmakat.tbmieux.domain.tramLinesOf
import dev.karmakat.tbmieux.domain.matchRealtime
import dev.karmakat.tbmieux.domain.nearbyCenterGroups
import dev.karmakat.tbmieux.domain.nearbyGroups
import dev.karmakat.tbmieux.domain.normalizeForSearch
import dev.karmakat.tbmieux.domain.stopsAfter
import dev.karmakat.tbmieux.domain.stopsOfSequences
import dev.karmakat.tbmieux.domain.zoneGroups
import dev.karmakat.tbmieux.ui.settings.LiveRefreshPreferences
import dev.karmakat.tbmieux.ui.settings.NoLiveRefreshPreferences
import java.time.Clock
import java.time.Duration
import java.time.LocalDate
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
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
    /** Délai de la boucle du volet « Proches » (D8) ; jamais sous [MIN_REFRESH_GAP]. `null` (défaut) ou 0 : pas de boucle (une boucle infinie empêche `advanceUntilIdle()` de finir) ; l'application passe [NEARBY_REFRESH_INTERVAL]. */
    nearbyRefreshInterval: Duration? = null,
    /** Horaires théoriques du GTFS (cran plein écran, détail d'une course, C2). */
    private val schedule: ScheduleSource = NoSchedule,
    /** Messages du réseau (cache S4) pour l'info trafic de la ligne ; `null` : pas d'info trafic. */
    private val alertCache: AlertCache? = null,
    /** Relance l'import des horaires complets (action « Réessayer ») ; renvoie vrai si de nouvelles données ont été stockées. `null` : rien à relancer. */
    private val retryImport: (suspend () -> Boolean)? = null,
    /** Actualisation des messages à l'ouverture du plein écran (mêmes plafonds que les autres écrans) ; `null` : aucune. */
    refreshAlerts: RefreshAlerts? = null,
    /** Position ponctuelle (C3), demandée seulement par [locate] ; `null` : « Ma position » indisponible (Unavailable). */
    private val locationProvider: LocationProvider? = null,
    private val locateTimeoutMillis: Long = LOCATE_TIMEOUT_MILLIS,
    /** Rayon des arrêts proches (centre de la carte et « Ma position ») ; la valeur de l'application est [NearbyDefaults.RADIUS_METERS]. Les tests au scénario étalé sur des kilomètres le lèvent. */
    private val nearbyRadiusMeters: Int = NearbyDefaults.RADIUS_METERS,
    /** Choix d'un arrêt d'étape de trajet (C4) : tracé de la ligne et arrêts limités au couple (et après la montée pour la descente). */
    private val pickConstraint: PickConstraint? = null,
    /** Ouverture depuis la fiche d'un favori (C4) : la fiche de cet arrêt s'ouvre dès que les arrêts sont lus. */
    private val focus: MapFocus? = null,
    /** Cache des passages (lecture) et actualisation (seul écrivain) des cartes d'arrêt du volet (C7) ; `null` : pas de passages dans le volet. */
    private val departureCache: DepartureCache? = null,
    private val refreshDepartures: RefreshDepartures? = null,
    /** Positions des bus de la fiche (C5) ; `null` : aucune. */
    vehiclePositions: VehiclePositionSource? = null,
    /** Délai de la boucle des bus ; `null` (défaut) ou 0 : pas de boucle, l'application passe [BusLoop.REFRESH_INTERVAL]. */
    busRefreshInterval: Duration? = null,
    /** Délai « Actualisation automatique à l'écran » des Réglages (page d'arrêt) ; 0 : aucune boucle. */
    private val liveRefresh: LiveRefreshPreferences = NoLiveRefreshPreferences,
) : ViewModel() {

    private val _state = MutableStateFlow(MapUiState(pickMode = pickMode, now = clock.instant(), pickConstraint = pickConstraint))
    val uiState: StateFlow<MapUiState> = _state

    private val query = MutableStateFlow("")
    private var loadJob: Job? = null
    private var sheetJob: Job? = null
    private var fetchJob: Job? = null
    /** Dernière lecture réussie et lecture en cours de chaque quai (fiche) ; fil principal seulement. */
    private val quayReads = HashMap<String, SheetPassages.Loaded>()
    private val quayCalls = HashMap<String, Deferred<SheetPassages>>()
    private val fetchPermits = Semaphore(MAX_PARALLEL_FETCHES)
    private var tickJob: Job? = null
    private var searchGroupJob: Job? = null
    private var timetableJob: Job? = null
    private var courseJob: Job? = null
    private var importJob: Job? = null
    private var locateJob: Job? = null
    private val nearbyLoopInterval: Duration? = nearbyRefreshInterval?.takeIf { !it.isZero && !it.isNegative }?.let { maxOf(it, MIN_REFRESH_GAP) }
    private val foreground = MutableStateFlow(true)
    private val busLoop = BusLoop(viewModelScope, vehiclePositions, clock, busRefreshInterval) { layer -> _state.update { it.copy(buses = layer) } }
    private var nearbyRowsJob: Job? = null
    private var passageJob: Job? = null
    private var nearbyRowsKey: List<List<String>>? = null
    private var cameraId = 0L
    private var focusApplied = false
    /** Couple à sélectionner à l'ouverture de la prochaine fiche (celui du favori de [focus]). */
    private var preferredCouple: CoupleKey? = null
    /** Le couple préféré est attesté au quai ouvert (favori, passage observé) : il y reste s'il y est desservi. */
    private var preferredPinned = false
    private val alertRefresh = refreshAlerts?.let(::AlertRefreshLauncher)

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
        alertCache?.let { cache ->
            viewModelScope.launch {
                try {
                    cache.observe().collect { c -> _state.update { it.copy(alerts = c.alerts, alertsFetchedAt = c.fetchedAt) } }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    // Info trafic : confort, jamais bloquant.
                }
            }
        }
        viewModelScope.launch { query.debounce(searchDebounceMillis).distinctUntilChanged().collectLatest { runSearch(it) } }
        viewModelScope.launch {
            combine(_state, foreground) { state, visible -> if (visible) busTargets(state) else emptySet() }
                .distinctUntilChanged()
                .collect { busLoop.watch(it) }
        }
        viewModelScope.launch {
            var seen: String? = null
            combine(_state.map { it.sheet?.openedRef }.distinctUntilChanged(), foreground) { ref, visible -> ref to visible }
                .collectLatest { (ref, visible) ->
                    if (ref == null) {
                        seen = null
                    } else if (visible) {
                        val resumed = seen == ref
                        seen = ref
                        livePage(resumed)
                    }
                }
        }
        // Tracés permanents des trams (E5), à part du chargement des arrêts ; relus quand le GTFS change (premier import compris).
        if (!pickMode) {
            viewModelScope.launch {
                combine(_state.map { it.stops }.distinctUntilChanged(), gtfs.changes()) { stops, _ -> stops }.collectLatest { loadTraces(it) }
            }
        }
    }

    private suspend fun loadTraces(stops: List<MapStop>) {
        if (stops.isEmpty()) return
        val colors = try {
            gtfs.routeColors()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            emptyMap()
        }
        if (colors.isEmpty() && _state.value.colors.isNotEmpty()) return
        val traces = tramTraces(stops, colors)
        _state.update { it.copy(colors = colors, tramTraces = traces) }
    }

    /**
     * La page d'arrêt s'actualise seule tant qu'elle est visible et l'application au premier plan (plafond de 15 s par quai dans
     * [refresh]). Le premier chargement est fait par l'ouverture ; le délai court à partir de la FIN de chaque lecture. Au retour au
     * premier plan ([resumed]), une lecture part tout de suite, même actualisation « Désactivée ».
     */
    private suspend fun livePage(resumed: Boolean) {
        _state.first { it.sheet?.couplesReady == true }
        sheetJob?.join()
        if (resumed) reread()
        val seconds = try {
            liveRefresh.seconds.first()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            0
        }
        if (seconds <= 0) return
        while (true) {
            fetchJob?.join()
            delay(seconds * 1000L)
            reread()
        }
    }

    private fun reread() {
        refresh()
        alertRefresh?.launch(viewModelScope, force = false)
    }

    /** Couple dont les bus sont visibles : page d'une ligne ouverte (la carte y est visible), hors détail d'une course et mode choisir. */
    private fun busTargets(state: MapUiState): Set<CoupleKey> {
        val sheet = state.sheet ?: return emptySet()
        if (pickMode || !sheet.showsLine || sheet.course != null) return emptySet()
        return setOfNotNull(sheet.selected)
    }

    /** Marqueur de bus touché, ou toucher à côté (`null`). */
    fun onBusTapped(id: String?) = busLoop.tap(id)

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
            // Choix d'un arrêt d'étape : arrêts proposés et tracé du couple (le référentiel complet n'est plus montré).
            val pick = pickConstraint?.let { resolvePick(it, stops, colors) }
            // Centre : dernier arrêt vu (s'il existe encore), sinon Mérignac. Une seule fois : jamais après un geste de l'utilisateur.
            val last = if (pick != null) null else try {
                lastStop.get()?.let { ref -> stops.firstOrNull { it.stopPointRef == ref } }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                null
            }
            val shown = pick?.stops ?: stops
            _state.update { state ->
                // Jamais après une caméra déjà posée (« Ma position » trouvée avant la fin du chargement).
                val cameraFree = state.camera.id == 0L && state.userFix == null
                val camera = when {
                    state.ready || !cameraFree -> state.camera
                    pick?.frame != null -> CameraRequest(++cameraId, pick.frame.first, pick.frame.second)
                    last != null -> CameraRequest(++cameraId, last.position, MapDefaults.STOP_ZOOM)
                    else -> state.camera
                }
                val center = if (!state.ready) camera.target else state.center
                val zoom = if (!state.ready) camera.zoom else state.zoom
                val initialZone = zoneOf(shown, state.visibleBounds, center, zoom)
                state.copy(
                    ready = true,
                    loadFailed = failed,
                    stops = shown,
                    colors = colors,
                    camera = camera,
                    center = center,
                    zoom = zoom,
                    nearby = nearbyCenterGroups(shown, center, radiusMeters = nearbyRadiusMeters),
                    zone = initialZone.groups,
                    zoneTruncated = initialZone.truncated,
                    userNearby = state.userFix?.let { nearbyGroups(shown, it.point, radiusMeters = nearbyRadiusMeters) }.orEmpty(),
                    pickRoute = pick?.route,
                    pickOrderUnknown = pick?.orderUnknown ?: false,
                    pickNoStopAfter = pick?.noStopAfter ?: false,
                )
            }
            applyFocus()
            startNearbyRows()
        }
    }

    // --- Passages des groupes proches (C7 T4) ---------------------------------------------------------------

    /**
     * Charge les passages des groupes de l'onglet « Dans la zone » ([MapUiState.zone], 8 premiers au plus, D7) quand le volet est ouvert
     * (mi-hauteur ou plein écran, D8) : actualisation par quai via [RefreshDepartures.refreshQuays] (plafond de 15 s, 3 en parallèle)
     * puis lecture du cache (`observe`) combinée aux messages du réseau. Ne repart que si les groupes changent ou si le volet se rouvre.
     * Un échec garde le cache précédent ; un quai qui disparaît du cache pendant que le volet est ouvert est actualisé de nouveau (même
     * plafond). Jamais d'appel direct à l'API. L'onglet « Proches » ne charge aucun passage.
     *
     * Boucle (T7, D8) : tant que le volet est VISIBLE, un rafraîchissement par cycle de `nearbyRefreshInterval`. Visible = onglet de la
     * zone choisi, cran mi-hauteur ou plein, écran au premier plan et aucune fiche d'arrêt ouverte (elle recouvre le volet) ; la
     * position de l'utilisateur n'y change rien. Sinon le job, boucle comprise, est annulé ; chaque retour à la visibilité (onglet, cran,
     * premier plan, fermeture de la fiche) rappelle cette fonction et relance un chargement puis la boucle.
     */
    private fun nearbyVisible(): Boolean {
        val st = _state.value
        // Seul l'onglet de la zone porte des passages : « Proches » liste les arrêts autour de la position (sans passage) ou invite à l'activer.
        return st.nearbyDetent != SheetDetent.Collapsed && foreground.value && st.sheet == null && st.nearbyTab == NearbyTab.Zone
    }

    private fun startNearbyRows() {
        val cache = departureCache ?: return
        if (pickMode) return
        // Volet visible = cran mi-hauteur ou plein ET écran au premier plan (D8) ; sinon plus de chargement ni de boucle.
        if (!nearbyVisible()) {
            nearbyRowsJob?.cancel()
            nearbyRowsKey = null
            _state.update { it.copy(nearbyPending = emptySet()) }
            return
        }
        val groups = listedGroups(_state.value)
        val key = groups.map { it.quayRefs }
        if (key == nearbyRowsKey) return
        nearbyRowsKey = key
        nearbyRowsJob?.cancel()
        val current = groups.map { it.stopPointRef }.toSet()
        // Zone vide parce que la carte est sous le zoom minimal : on garde les lignes lues (pas de clignotement au dézoom puis recentrage).
        val keepRows = groups.isEmpty() && _state.value.nearbyTab == NearbyTab.Zone && _state.value.zoom < MapDefaults.MIN_STOP_ZOOM
        _state.update { s -> s.copy(nearbyRows = if (keepRows) s.nearbyRows else s.nearbyRows.filterKeys { it in current }, nearbyPending = current) }
        if (groups.isEmpty()) return
        val stops = _state.value.stops.associateBy { it.stopPointRef }
        val quayRefs = groups.flatMap { it.quayRefs }.distinct()
        nearbyRowsJob = viewModelScope.launch {
            // Boucle (D8) : un rafraîchissement par cycle tant que ce job vit. Un échec réseau garde le cache et n'est retenté qu'au cycle
            // suivant (pas de relance en rafale) ; le plafond de 15 s par quai de RefreshDepartures s'applique à chaque tour.
            nearbyLoopInterval?.let { interval ->
                launch {
                    while (true) {
                        delay(interval.toMillis())
                        refreshQuaysSafely(quayRefs.toSet())
                    }
                }
            }
            // Le réseau part d'abord ; les couples (affichage) sont calculés pendant ce temps.
            val couplesJob = async {
                groups.associate { group ->
                    group.stopPointRef to group.quayRefs.mapNotNull { stops[it] }
                        .flatMap { quay -> buildCouples(quay) }
                        .distinctBy { it.key }
                }
            }
            launch {
                refreshQuaysSafely(quayRefs.toSet())
                // L'attente ne tombe qu'après une lecture du cache POSTÉRIEURE à la fin du premier chargement : sinon les lignes
                // encore vides passeraient par « Données indisponibles » avant l'arrivée des vrais passages (clignotement).
                val couples = couplesJob.await()
                val read = try {
                    cache.observe(quayRefs).first()
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    null
                }
                _state.update { st ->
                    st.copy(
                        nearbyRows = if (read != null) nearbyRowsOf(groups, couples, read, st, clock.instant(), emptySet()) else st.nearbyRows,
                        nearbyPending = emptySet(),
                    )
                }
            }
            val couples = couplesJob.await()
            val seen = HashSet<String>()
            try {
                combine(cache.observe(quayRefs), _state.map { it.alerts to it.alertsFetchedAt }.distinctUntilChanged()) { read, alerts -> read to alerts }
                    .collect { (read, alertState) ->
                        val now = clock.instant()
                        val present = read.map { it.stopPointRef }.toSet()
                        val vanished = seen - present
                        val rows = nearbyRowsOf(groups, couples, read, _state.value.copy(alerts = alertState.first, alertsFetchedAt = alertState.second), now, vanished)
                        _state.update { it.copy(nearbyRows = rows) }
                        seen.retainAll(present)
                        seen += present
                        if (vanished.isNotEmpty()) launch { refreshQuaysSafely(vanished) }
                    }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // Lecture du cache impossible : les lignes restent « non chargées ».
            }
        }
    }

    /** Lignes de chaque groupe d'après le cache lu ; un groupe dont un quai vient de disparaître (purge, relance en cours) garde ses lignes précédentes. */
    private fun nearbyRowsOf(
        groups: List<NearbyGroup>,
        couples: Map<String, List<Couple>>,
        read: List<StopDepartures>,
        st: MapUiState,
        now: java.time.Instant,
        vanished: Set<String>,
    ): Map<String, List<StopRow>> = groups.associate { group ->
        val before = st.nearbyRows[group.stopPointRef]
        if (before != null && group.quayRefs.any { it in vanished }) return@associate group.stopPointRef to before
        group.stopPointRef to buildStopRows(
            couples = couples.getValue(group.stopPointRef),
            expectedQuays = group.quayRefs,
            stops = read.filter { it.stopPointRef in group.quayRefs },
            alerts = st.alerts,
            alertsFetchedAt = st.alertsFetchedAt,
            now = now,
        )
    }

    /** L'écran passe au premier plan ou en arrière-plan : les boucles du volet (D8) et des bus (C5) s'arrêtent et repartent avec lui. */
    fun setNearbyForeground(foreground: Boolean) {
        if (this.foreground.value == foreground) return
        this.foreground.value = foreground
        startNearbyRows()
    }

    private suspend fun refreshQuaysSafely(quays: Set<String>) {
        try {
            refreshDepartures?.refreshQuays(quays)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // Confort : le cache précédent reste lisible.
        }
    }

    /** Fiche du favori d'origine (C4) : une seule fois, après la lecture des arrêts ; un arrêt disparu laisse la carte libre. */
    private fun applyFocus() {
        val target = focus ?: return
        if (focusApplied || !_state.value.ready) return
        val stop = _state.value.stops.firstOrNull { it.stopPointRef == target.stopPointRef } ?: return
        focusApplied = true
        preferredCouple = CoupleKey(target.lineRef, target.directionRef)
        preferredPinned = true
        moveCamera(stop.position, MapDefaults.STOP_ZOOM)
        selectStop(stop.stopPointRef)
    }

    /** Ce que le choix d'un arrêt d'étape change sur la carte (voir [resolvePick]). */
    private class PickView(val stops: List<MapStop>, val route: RouteOverlay?, val orderUnknown: Boolean, val noStopAfter: Boolean, val frame: Pair<GeoPoint, Double>?)

    /**
     * Arrêts proposés pour la montée (tous ceux du couple) ou la descente (ceux qui suivent la montée dans le sens), d'après l'ordre des
     * arrêts des courses du GTFS. Sans horaires, ou si la montée n'est dans aucune course : tous les arrêts de la ligne, l'ordre est
     * déclaré inconnu (message). Montée au terminus : aucun arrêt, message dédié ; ensemble sans arrêt de la carte : aucun arrêt. Les lectures échouées se replient de même : la carte reste utilisable.
     */
    private suspend fun resolvePick(constraint: PickConstraint, all: List<MapStop>, colors: Map<String, dev.karmakat.tbmieux.domain.RouteColors>): PickView {
        val sequences = try {
            schedule.stopSequences(constraint.lineRef, constraint.directionRef)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            emptyList()
        }
        var orderUnknown = false
        var noStopAfter = false
        var allowed: Set<String>? = when {
            sequences.isEmpty() -> null
            !constraint.alight || constraint.afterStopRef == null -> stopsOfSequences(sequences)
            else -> stopsAfter(sequences, constraint.afterStopRef).takeIf { it.isNotEmpty() }
                // Montée terminus d'une course connue : l'ordre est connu, il n'y a simplement rien après.
                ?: if (sequences.any { constraint.afterStopRef in it }) emptySet<String>().also { noStopAfter = true }
                else stopsOfSequences(sequences).minus(constraint.afterStopRef).also { orderUnknown = true }
        }
        if (allowed == null) {
            orderUnknown = true
            allowed = try {
                catalog.stopsOfLine(constraint.lineRef).map { it.stopPointRef }.toSet().minus(constraint.afterStopRef.orEmpty())
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                null
            }
        }
        // Ensemble autorisé connu mais sans aucun arrêt de la carte : rien n'est proposé (jamais tout le réseau).
        val shown = allowed?.let { ok -> all.filter { it.stopPointRef in ok } } ?: all
        if (shown.isEmpty() && !noStopAfter) orderUnknown = true
        val points = try {
            gtfs.shape(constraint.lineRef, constraint.directionRef)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            emptyList()
        }
        val badge = lineBadgeColors(colors[constraint.lineRef], constraint.lineCode)
        val route = points.takeIf { it.size >= 2 }?.let {
            RouteOverlay(CoupleKey(constraint.lineRef, constraint.directionRef), it, badge.light.background, badge.dark.background)
        }
        // Cadrage : les arrêts proposés et, pour la descente, la montée.
        val framed = shown.map { it.position } + listOfNotNull(constraint.afterStopRef?.let { ref -> all.firstOrNull { it.stopPointRef == ref }?.position })
        return PickView(shown, route, orderUnknown, noStopAfter, frameOf(framed.ifEmpty { points })?.let { (center, zoom) -> center to maxOf(zoom, MapDefaults.MIN_STOP_ZOOM) })
    }

    /** Un tracé par ligne de tram et par sens ; un tracé illisible est simplement absent. */
    private suspend fun tramTraces(stops: List<MapStop>, colors: Map<String, dev.karmakat.tbmieux.domain.RouteColors>): List<RouteOverlay> =
        tramLinesOf(stops, colors).flatMap { line ->
            val badge = lineBadgeColors(colors[line.lineRef], line.code)
            listOf("0", "1").mapNotNull { direction ->
                val points = try {
                    gtfs.shape(line.lineRef, direction)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    emptyList()
                }
                points.takeIf { it.size >= 2 }?.let { RouteOverlay(CoupleKey(line.lineRef, direction), it, badge.light.background, badge.dark.background) }
            }
        }

    fun retryLoad() = loadStops()

    // --- Caméra ----------------------------------------------------------------------------------------------

    /** La carte a fini de bouger (geste ou déplacement demandé) : liste des arrêts proches recalculée autour du centre. */
    fun onCameraIdle(latitude: Double, longitude: Double, zoom: Double, bounds: GeoBounds? = null) {
        _state.update {
            val center = GeoPoint(latitude, longitude)
            val visible = bounds ?: it.visibleBounds
            val zone = zoneOf(it.stops, visible, center, zoom)
            it.copy(
                center = center,
                zoom = zoom,
                visibleBounds = visible,
                nearby = nearbyCenterGroups(it.stops, center, radiusMeters = nearbyRadiusMeters),
                zone = zone.groups,
                zoneTruncated = zone.truncated,
            )
        }
        startNearbyRows()
    }

    /** Limites visibles seules (tests) : voir [onCameraIdle], qui les reçoit avec le centre et le zoom en un seul passage. */
    fun onVisibleBounds(bounds: GeoBounds) = onCameraIdle(_state.value.center.latitude, _state.value.center.longitude, _state.value.zoom, bounds)

    /** Choix de l'onglet du volet (D11) : celui de la zone charge les passages de ses 8 premiers groupes (D7). */
    fun setNearbyTab(tab: NearbyTab) {
        if (_state.value.nearbyTab == tab) return
        _state.update { it.copy(nearbyTab = tab) }
        startNearbyRows()
    }

    /** Sous le zoom minimal ou sans limites connues : pas de liste de zone (D4). */
    private fun zoneOf(stops: List<MapStop>, bounds: GeoBounds?, center: GeoPoint, zoom: Double): ZoneGroups =
        if (bounds == null || zoom < MapDefaults.MIN_STOP_ZOOM) ZoneGroups(emptyList(), false) else zoneGroups(stops, bounds, center)

    /** Groupes dont les passages sont chargés : les 8 premiers de la zone (D7) ; « Proches » n'en charge aucun. */
    private fun listedGroups(s: MapUiState): List<NearbyGroup> =
        if (s.nearbyTab == NearbyTab.Zone) s.zone.take(MapDefaults.NEARBY_COUNT) else emptyList()

    /**
     * Déplace la caméra ; sauf [follow], tout déplacement voulu ailleurs met fin au suivi de « Ma position ». Par défaut, la cible est
     * centrée dans la zone visible (marge [MapUiState.cover] du volet et de la recherche).
     */
    private fun moveCamera(target: GeoPoint, zoom: Double, padding: CameraPadding = _state.value.cover, follow: Boolean = false) {
        _state.update { it.copy(camera = CameraRequest(++cameraId, target, zoom, padding), following = follow) }
    }

    // --- Volet des arrêts proches (C6) ---------------------------------------------------------------------------

    /** Passe le volet au cran voulu (il ne se ferme jamais : réduit, mi-hauteur ou plein écran). */
    fun setNearbyDetent(detent: SheetDetent) {
        if (_state.value.nearbyDetent == detent) return
        _state.update { it.copy(nearbyDetent = detent) }
        startNearbyRows()
    }

    fun nearbyUp() = setNearbyDetent(_state.value.nearbyDetent.up())

    fun nearbyDown() = setNearbyDetent(_state.value.nearbyDetent.down())

    /** Bouton ▲/▼ : réduit -> mi-hauteur -> plein écran, puis retour au cran réduit. */
    fun toggleNearby() = setNearbyDetent(_state.value.nearbyDetent.cycle())

    /**
     * L'écran rapporte la zone masquée de la carte (hauteur du volet en bas, recherche en haut). Si « Ma position » est actif, la
     * position est recentrée dans la zone visible avec la nouvelle marge, au zoom de la caméra demandée (celui de « Ma position » pendant le
     * suivi), et non le dernier zoom rapporté par la carte, qui peut être périmé si l'animation n'est pas finie.
     */
    fun onCoverChanged(cover: CameraPadding) {
        val before = _state.value
        if (before.cover == cover) return
        _state.update { it.copy(cover = cover) }
        val fix = before.userFix
        if (before.following && fix != null) moveCamera(fix.point, before.camera.zoom, cover, follow = true)
    }

    /** Geste de l'utilisateur sur la carte : le suivi de « Ma position » s'arrête. */
    fun onUserMovedMap() {
        if (_state.value.following) _state.update { it.copy(following = false) }
    }

    // --- Ma position (C3) ----------------------------------------------------------------------------------------

    /**
     * « Ma position » : une position ponctuelle (jamais de suivi, rien de stocké ni d'envoyé). À n'appeler que quand la permission est
     * accordée (même approximative) ; un second appel pendant la recherche est ignoré. Trouvée : point bleu, arrêts proches, caméra
     * recentrée. Sinon : message, la carte reste utilisable.
     */
    fun locate() {
        if (locateJob?.isActive == true) return
        val provider = locationProvider
        if (provider == null) {
            _state.update { it.copy(locate = LocateStatus.Failed(LocateFailure.Unavailable)) }
            return
        }
        _state.update { it.copy(locate = LocateStatus.Locating) }
        locateJob = viewModelScope.launch {
            val result = try {
                withTimeout(locateTimeoutMillis) { provider.currentLocation() }
            } catch (e: TimeoutCancellationException) {
                LocationResult.Unavailable
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                LocationResult.Unavailable
            }
            when (result) {
                is LocationResult.Found -> {
                    _state.update { it.copy(locate = LocateStatus.Idle, nearbyTab = NearbyTab.Nearby, userFix = result.fix, userNearby = nearbyGroups(it.stops, result.fix.point, radiusMeters = nearbyRadiusMeters)) }
                    moveCamera(result.fix.point, USER_ZOOM, _state.value.cover, follow = true)
                    startNearbyRows()
                }
                LocationResult.Disabled -> fail(LocateFailure.Disabled)
                LocationResult.Unavailable -> fail(LocateFailure.Unavailable)
                LocationResult.PermissionDenied -> fail(LocateFailure.Denied)
            }
        }
    }

    /** La permission a été refusée ([permanent] : on ne peut plus la redemander depuis l'application). La carte reste utilisable. */
    fun onPermissionDenied(permanent: Boolean) = fail(if (permanent) LocateFailure.DeniedPermanently else LocateFailure.Denied)

    /**
     * « Effacer ma position » : oublie la position (point bleu retiré, retour à la liste des arrêts proches du centre de la carte) ;
     * annule aussi une recherche en cours. La caméra ne bouge pas.
     */
    fun clearLocation() {
        locateJob?.cancel()
        _state.update { it.copy(userFix = null, userNearby = emptyList(), locate = LocateStatus.Idle, following = false) }
        startNearbyRows()
    }

    /** Message de position fermé. */
    /** La permission de position est accordée (retour des réglages) : un refus définitif retenu n'est plus vrai, le bouton redevient « Activer ». */
    fun onLocationPermissionAvailable() {
        if ((_state.value.locate as? LocateStatus.Failed)?.reason == LocateFailure.DeniedPermanently) dismissLocateMessage()
    }

    fun dismissLocateMessage() {
        if (_state.value.locate is LocateStatus.Failed) _state.update { it.copy(locate = LocateStatus.Idle) }
    }

    private fun fail(reason: LocateFailure) {
        _state.update { it.copy(locate = LocateStatus.Failed(reason)) }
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
        // Un autre arrêt touché pendant la lecture des horaires d'un passage : le détail de ce passage n'est plus d'actualité.
        passageJob?.cancel()
        // Anneau de la ligne sélectionnée touché : l'arrêt s'ouvre sur la même ligne (E3).
        val state = _state.value
        // Arrêt de la page déjà ouverte (son anneau) : rien à rouvrir.
        if (state.sheet?.stop?.stopPointRef == stopPointRef) return
        // Anneaux dessinés seulement sur la page d'une ligne : sur la liste, le marqueur touché ouvre sa propre liste.
        val line = state.lineStops?.takeIf { l ->
            !pickMode && state.sheet?.showsLine == true && l.key == state.sheet.selected && l.stops.any { it.stopPointRef == stopPointRef }
        }
        if (line != null) {
            preferredCouple = line.key
            preferredPinned = line.ordered
        }
        openStopSheet(stopPointRef)
    }

    private fun openStopSheet(stopPointRef: String) {
        val stop = _state.value.stops.firstOrNull { it.stopPointRef == stopPointRef } ?: return
        sheetJob?.cancel()
        fetchJob?.cancel()
        timetableJob?.cancel()
        courseJob?.cancel()
        _state.update { it.copy(sheet = StopSheet(stop), route = null, lineStops = null, severalQuays = false, now = clock.instant(), following = false) }
        startNearbyRows()
        startTicker()
        alertRefresh?.launch(viewModelScope, force = false)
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
            val preferred = preferredCouple
            val area = stop.areaRef
            val zoneRefs = if (area == null) emptySet() else _state.value.stops.filter { it.areaRef == area }.map { it.stopPointRef }.toSet()
            val zone = zoneCouples(stop, couples, preferred?.takeIf { preferredPinned })
            preferredCouple = null
            preferredPinned = false
            val wanted = preferred?.takeIf { key -> zone.couples.any { it.key == key } }
            // À l'ouverture : un couple qui part du quai touché, à défaut un couple de ce quai.
            val selected = wanted
                ?: zone.couples.firstOrNull { it.key in zone.departing }?.key
                ?: zone.couples.firstOrNull { zone.quays[it.key].let { q -> q == null || q == stopPointRef } }?.key
                ?: zone.couples.firstOrNull()?.key
            updateSheet(stopPointRef) { it.copy(couples = zone.couples, quays = zone.quays, confirmed = zone.confirmed, zoneRefs = zoneRefs, selected = selected, linePage = wanted != null, wheelchair = wheelchair, couplesReady = true) }
            // Le couple demandé est porté par un autre quai : la fiche y passe.
            selected?.let { key -> _state.value.sheet?.let { moveToQuay(it, key) } }
            // « Tous les horaires » est dans la page : chargés dès que le couple est connu.
            if (!pickMode) loadTimetable(_state.value.sheet?.timetable?.date ?: today())
            updateRoute()
            _state.value.sheet?.let(::fetchPassages)
        }
    }

    /**
     * Quai de chaque couple parmi les quais de la zone de [stop] (C9). Sans zone, sans horaires complets, en mode choisir une étape
     * (l'arrêt renvoyé doit rester celui touché) ou si la lecture échoue : rien n'est résolu.
     */
    private suspend fun zoneCouples(stop: MapStop, couples: List<Couple>, pinned: CoupleKey?): ZoneCouples {
        val unresolved = ZoneCouples(couples, emptyMap(), couples.map { it.key }.toSet())
        val area = stop.areaRef
        if (area == null || pickConstraint != null) return unresolved
        return try {
            if (!schedule.isAvailable() || schedule.isPartial()) return unresolved
            val others = _state.value.stops
                .filter { it.areaRef == area && it.stopPointRef != stop.stopPointRef }
                .sortedBy { distanceMeters(stop.position, it.position) }
                .map { it.stopPointRef }
            val sequences = couples.associate { it.key to schedule.stopSequences(it.key.lineRef, it.key.directionRef) }
            assignQuays(couples, stop.stopPointRef, others, sequences, pinned, favoriteQuays())
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            unresolved
        }
    }

    /** Quais des favoris de chaque couple ; une lecture en échec n'empêche pas de résoudre les quais. */
    private suspend fun favoriteQuays(): Map<CoupleKey, Set<String>> = try {
        favorites.favorites.first().groupBy({ CoupleKey(it.lineRef, it.directionRef) }, { it.stopPointRef }).mapValues { it.value.toSet() }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        emptyMap()
    }

    /** Si le couple [key] est d'un autre quai, la fiche passe sur ce quai (arrêt, passages, accessibilité). */
    private fun moveToQuay(sheet: StopSheet, key: CoupleKey) {
        val quayRef = sheet.quayOf(key)
        if (quayRef == sheet.stop.stopPointRef) return
        val quay = _state.value.stops.firstOrNull { it.stopPointRef == quayRef } ?: return
        updateSheet(sheet.stop.stopPointRef) {
            it.copy(
                stop = quay,
                wheelchair = dev.karmakat.tbmieux.domain.Wheelchair.Unknown,
                passages = it.otherPassages[quayRef] ?: SheetPassages.Loading,
                otherPassages = it.otherPassages - quayRef + (it.stop.stopPointRef to it.passages),
            )
        }
        viewModelScope.launch {
            val wheelchair = try {
                gtfs.wheelchair(quayRef)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                return@launch
            }
            updateSheet(quayRef) { it.copy(wheelchair = wheelchair) }
        }
    }

    fun closeSheet() {
        passageJob?.cancel()
        sheetJob?.cancel()
        fetchJob?.cancel()
        // Fiche fermée : les lectures en cours ne servent plus.
        quayCalls.values.forEach { it.cancel() }
        quayCalls.clear()
        timetableJob?.cancel()
        courseJob?.cancel()
        tickJob?.cancel()
        _state.update { it.copy(sheet = null, route = null, lineStops = null) }
        startNearbyRows()
    }

    private suspend fun buildCouples(stop: MapStop): List<Couple> =
        buildStopCouples(
            lines = stop.lines,
            constraint = pickConstraint,
            optionsForLine = { directions.optionsForLine(it) },
            headsign = { lineRef, directionRef ->
                try {
                    gtfs.headsign(lineRef, directionRef)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    null
                }
            },
        )

    /** Quais à lire pour la fiche : celui affiché et ceux qui portent un couple. */
    private fun quaysOf(sheet: StopSheet): List<String> = (listOf(sheet.stop.stopPointRef) + sheet.couples.map { sheet.quayOf(it.key) }).distinct()

    /** Une requête `stop-monitoring` par quai porteur d'un couple (le filtre par couple se fait à l'affichage). */
    private fun fetchPassages(sheet: StopSheet) {
        val opened = sheet.openedRef
        fetchJob?.cancel()
        fetchJob = viewModelScope.launch {
            updateSession(opened) { it.copy(refreshing = true) }
            // Chaque quai est publié dès son arrivée, sans attendre le plus lent.
            quaysOf(sheet).map { quay -> launch { publishQuay(opened, quay, quayRead(quay).await()) } }.joinAll()
            updateSession(opened) { it.copy(refreshing = false) }
            _state.update { it.copy(now = clock.instant()) }
        }
    }

    private suspend fun publishQuay(opened: String, quay: String, result: SheetPassages) {
        val selectedBefore = _state.value.sheet?.selected
        updateSession(opened) { current ->
            // Un échec d'actualisation garde les passages déjà affichés ; sans passages, il est signalé.
            fun merge(before: SheetPassages?) = if (result is SheetPassages.Failed && before is SheetPassages.Loaded) before else result
            val updated = if (quay == current.stop.stopPointRef) {
                current.copy(passages = merge(current.passages))
            } else {
                current.copy(otherPassages = current.otherPassages + (quay to merge(current.otherPassages[quay])))
            }
            refine(updated, mapOf(quay to result))
        }
        // Le couple sélectionné peut changer avec les passages observés : le quai et les horaires affichés suivent.
        val selectedAfter = _state.value.sheet?.selected
        if (selectedBefore != selectedAfter) {
            // Le couple a changé sous la fiche : le détail de course ouvert n'est plus celui du couple affiché.
            courseJob?.cancel()
            selectedAfter?.let { key -> _state.value.sheet?.let { moveToQuay(it, key) } }
            _state.value.sheet?.timetable?.let { loadTimetable(it.date) }
        }
        if (result is SheetPassages.Loaded) updateRoute()
        _state.update { it.copy(now = clock.instant()) }
    }

    /** Lecture réussie il y a moins de [minRefreshGap] : le quai n'est pas redemandé. */
    private fun freshRead(quay: String): SheetPassages.Loaded? =
        quayReads[quay]?.takeIf { Duration.between(it.fetchedAt, clock.instant()) < minRefreshGap }

    /**
     * Passages d'un quai : la lecture encore fraîche, sinon celle en cours, sinon une nouvelle (au plus
     * [MAX_PARALLEL_FETCHES] à la fois). La requête en cours est partagée tant que la fiche n'est pas fermée : retoucher un quai ne la double pas.
     */
    private fun quayRead(quay: String): Deferred<SheetPassages> {
        freshRead(quay)?.let { return CompletableDeferred(it) }
        quayCalls[quay]?.takeIf { it.isActive }?.let { return it }
        return viewModelScope.async {
            val result = fetchPermits.withPermit { fetchQuay(quay) }
            if (result is SheetPassages.Loaded) quayReads[quay] = result
            result
        }.also { quayCalls[quay] = it }
    }

    private suspend fun fetchQuay(quayRef: String): SheetPassages = try {
        val batch = withTimeout(FETCH_TIMEOUT_MILLIS) { departures.fetch(quayRef, null) }
        SheetPassages.Loaded(batch, clock.instant())
    } catch (e: TimeoutCancellationException) {
        SheetPassages.Failed
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        SheetPassages.Failed
    }

    /**
     * Précise les couples avec les passages observés : le terminus (`DirectionName`) prime sur le libellé connu, et un sens qu'aucun
     * passage n'a été observé pour une ligne qui en a dans l'autre sens n'est pas proposé (l'arrêt ne le dessert pas). Chaque couple
     * est jugé sur les passages de son quai ; un couple dont le GTFS confirme le quai n'est jamais retiré.
     */
    private fun refine(sheet: StopSheet, results: Map<String, SheetPassages>): StopSheet {
        fun observedAt(key: CoupleKey) = (results[sheet.quayOf(key)] as? SheetPassages.Loaded)?.batch?.departures.orEmpty()
        val couples = sheet.couples
            .filter { c ->
                if (c.key in sheet.confirmed) return@filter true
                val dirs = observedAt(c.key).filter { it.lineRef == c.key.lineRef }.map { it.directionRef }.toSet()
                dirs.isEmpty() || c.key.directionRef in dirs
            }
            .map { c ->
                val name = observedAt(c.key).firstNotNullOfOrNull {
                    if (it.lineRef == c.key.lineRef && it.directionRef == c.key.directionRef) it.directionName?.takeIf(String::isNotBlank) else null
                }
                if (name != null) c.copy(label = name, spokenLabel = null) else c
            }
        val selected = sheet.selected?.takeIf { key -> couples.any { it.key == key } }
            // Le premier couple qui a un passage, sinon le premier.
            ?: couples.firstOrNull { c -> observedAt(c.key).any { it.lineRef == c.key.lineRef && it.directionRef == c.key.directionRef } }?.key
            ?: couples.firstOrNull()?.key
        // Un autre couple sélectionné ferme le détail de course ouvert (même règle que `selectCouple`).
        return sheet.copy(couples = couples, selected = selected, course = if (selected == sheet.selected) sheet.course else null)
    }

    fun selectCouple(key: CoupleKey) {
        val sheet = _state.value.sheet ?: return
        if (sheet.couples.none { it.key == key }) return
        if (sheet.selected == key) {
            if (!sheet.linePage) updateSheet(sheet.stop.stopPointRef) { it.copy(linePage = true) }
            return
        }
        passageJob?.cancel()
        courseJob?.cancel()
        updateSheet(sheet.stop.stopPointRef) { it.copy(selected = key, linePage = true, course = null) }
        _state.value.sheet?.let { moveToQuay(it, key) }
        viewModelScope.launch { updateRoute() }
        // Les horaires affichés sont ceux du couple : on les recharge pour le nouveau sens, au même jour.
        sheet.timetable?.let { loadTimetable(it.date) }
    }

    /** Retour : de la page d'une ligne à la liste de l'arrêt s'il a plusieurs lignes, sinon la page se ferme. */
    fun leavePage() {
        val sheet = _state.value.sheet ?: return
        passageJob?.cancel()
        if (sheet.linePage && sheet.severalLines) updateSheet(sheet.stop.stopPointRef) { it.copy(linePage = false) } else closeSheet()
    }

    /** La page recouvre le bas de la carte : l'arrêt est recentré dans la partie visible. */
    fun framePage(cover: CameraPadding) {
        val state = _state.value
        val stop = state.sheet?.stop ?: return
        _state.update { it.copy(cover = cover) }
        val zoom = if (state.camera.target == stop.position) state.camera.zoom else maxOf(state.zoom, MapDefaults.MIN_STOP_ZOOM)
        moveCamera(stop.position, zoom, cover)
    }

    /** Actualise les passages (au plus une fois toutes les 15 s). */
    fun refresh() {
        val sheet = _state.value.sheet ?: return
        if (sheet.refreshing) return
        // Tous les quais lus à l'instant : rien à redemander (un quai en échec, lui, est relu).
        if (quaysOf(sheet).all { freshRead(it) != null }) return
        fetchPassages(sheet)
    }

    private fun updateSheet(stopPointRef: String, transform: (StopSheet) -> StopSheet) {
        _state.update { state ->
            val sheet = state.sheet ?: return@update state
            if (sheet.stop.stopPointRef != stopPointRef) state else state.copy(sheet = transform(sheet))
        }
    }

    /** Comme [updateSheet], pour la fiche ouverte sur [openedRef], quel que soit le quai affiché depuis. */
    private fun updateSession(openedRef: String, transform: (StopSheet) -> StopSheet) {
        _state.update { state ->
            val sheet = state.sheet ?: return@update state
            if (sheet.openedRef != openedRef) state else state.copy(sheet = transform(sheet))
        }
    }

    /** Tracé du couple sélectionné (GTFS), dans la couleur de la ligne ; aucun tracé connu = fiche inchangée sauf l'indication. */
    private suspend fun updateRoute() {
        val state = _state.value
        val sheet = state.sheet ?: return
        val couple = sheet.selectedCouple
        if (couple == null) {
            _state.update { it.copy(route = null, lineStops = null) }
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
        val sequences = try {
            schedule.stopSequences(couple.key.lineRef, couple.key.directionRef)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            emptyList()
        }
        val lineStops = lineStopsOf(couple.key, colors.light.background, state.stops, sequences)
        _state.update { s ->
            // Le couple a pu changer pendant la lecture : on ne pose que le tracé du couple encore sélectionné.
            if (s.sheet?.selected != couple.key) {
                s
            } else {
                val overlay = points.takeIf { it.size >= 2 }?.let { RouteOverlay(couple.key, it, colors.light.background, colors.dark.background) }
                s.copy(route = overlay, lineStops = lineStops, sheet = s.sheet.copy(routeUnavailable = overlay == null))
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
                followClock()
            }
        }
    }

    /**
     * La fiche reste ouverte après minuit : le jour affiché ne peut pas rester dans le passé (« aujourd'hui » suit l'horloge, donc
     * `canGoPrevious` aussi, voir `MapUiState.today`) ; les horaires passent à aujourd'hui.
     */
    private fun followClock() {
        val table = _state.value.sheet?.timetable ?: return
        val today = today()
        if (table.date < today) loadTimetable(today)
    }

    // --- Tous les horaires (C2) ------------------------------------------------------------------------------------

    /** Jour précédent (jamais avant aujourd'hui). */
    fun previousDay() = shiftDay(-1)

    /** Jour suivant (au plus [TimetableDates.MAX_DAYS_AHEAD] jours devant). */
    fun nextDay() = shiftDay(1)

    private fun shiftDay(delta: Long) {
        val table = _state.value.sheet?.timetable ?: return
        selectDate(table.date.plusDays(delta))
    }

    /** Date choisie dans le sélecteur ; hors bornes ou inchangée : ignorée. */
    fun selectDate(date: LocalDate) {
        val state = _state.value
        val table = state.sheet?.timetable ?: return
        val today = today()
        if (date == table.date || date < today || date > today.plusDays(TimetableDates.MAX_DAYS_AHEAD)) return
        loadTimetable(date)
    }

    /** Pastille d'heure touchée : liste des passages de cette heure. */
    fun pickHour(hour: Int) {
        val sheet = _state.value.sheet ?: return
        val table = sheet.timetable ?: return
        if (hour !in table.hours) return
        updateSheet(sheet.stop.stopPointRef) { it.copy(timetable = table.copy(hour = hour)) }
    }

    private fun today(): LocalDate = clock.instant().atZone(ParisZone).toLocalDate()

    private fun loadTimetable(date: LocalDate) {
        val sheet = _state.value.sheet ?: return
        val couple = sheet.selectedCouple
        timetableJob?.cancel()
        val stopRef = sheet.stop.stopPointRef
        if (couple == null) {
            // Couples pas encore connus : chargement, repris à leur arrivée (voir `selectStop`). Connus mais aucun : pas de chargement
            // infini, l'écran dit qu'il n'y a pas de sens à choisir.
            updateSheet(stopRef) { it.copy(timetable = DayTimetable(date, loading = !it.couplesReady)) }
            return
        }
        val keepImporting = sheet.timetable?.importing == true
        updateSheet(stopRef) { it.copy(timetable = DayTimetable(date, loading = true, importing = keepImporting)) }
        timetableJob = viewModelScope.launch {
            var available = true
            var failed = false
            var partial = false
            var passages = emptyList<ScheduledPassage>()
            try {
                available = schedule.isAvailable()
                if (available) {
                    partial = schedule.isPartial()
                    passages = schedule.passagesOn(stopRef, couple.key.lineRef, couple.key.directionRef, date)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                failed = true
            }
            val hour = defaultHour(passages, date, clock.instant())
            _state.update { state ->
                val current = state.sheet
                // Le couple, l'arrêt ou le jour ont pu changer pendant la lecture : on ne pose que le résultat encore attendu.
                if (current == null || current.stop.stopPointRef != stopRef || current.selected != couple.key || current.timetable?.date != date) {
                    state
                } else {
                    state.copy(sheet = current.copy(timetable = DayTimetable(date, loading = false, available = available, failed = failed, passages = passages, hour = hour, partial = partial, importing = current.timetable?.importing == true)))
                }
            }
        }
    }

    /**
     * « Réessayer » : relance l'import des horaires complets (hors plafonds, action explicite), puis relit les horaires du jour affiché.
     * Ignoré tant qu'un import lancé d'ici est en cours.
     */
    fun retryTimetables() {
        val sheet = _state.value.sheet ?: return
        val table = sheet.timetable ?: return
        if (importJob?.isActive == true || !table.canRetryImport) return
        val opened = sheet.openedRef
        updateSession(opened) { it.copy(timetable = table.copy(importing = true)) }
        importJob = viewModelScope.launch {
            try {
                retryImport?.invoke()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // Échec réseau ou archive invalide : le cache est intact, la relecture dit où l'on en est.
            }
            val date = _state.value.sheet?.timetable?.date
            updateSession(opened) { s -> s.copy(timetable = s.timetable?.copy(importing = false)) }
            if (date != null) loadTimetable(date)
        }
    }

    // --- Détail d'une course (C2) ----------------------------------------------------------------------------------

    /** Heure touchée dans la liste : arrêts et heures de la course. La page est conservée dessous. */
    fun openCourse(passage: ScheduledPassage) {
        val sheet = _state.value.sheet ?: return
        val stopRef = sheet.stop.stopPointRef
        courseJob?.cancel()
        updateSheet(stopRef) { it.copy(course = CourseView(passage)) }
        courseJob = viewModelScope.launch {
            val detail = try {
                schedule.course(passage.tripId, passage.stopIndex)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                null
            }
            val colors = _state.value.colors
            _state.update { state ->
                val current = state.sheet
                if (current == null || current.stop.stopPointRef != stopRef || current.course?.passage?.tripId != passage.tripId) return@update state
                // Tracé de la course : celui du couple (déjà dessiné) ; sans tracé GTFS, la ligne brisée de ses arrêts.
                val key = current.selected
                val couple = current.selectedCouple
                val fallback = if (state.route == null && detail != null && key != null && couple != null) {
                    val points = detail.stops.mapNotNull { s -> if (s.latitude != null && s.longitude != null) GeoPoint(s.latitude, s.longitude) else null }
                    val badge = lineBadgeColors(colors[key.lineRef], couple.line.code)
                    points.takeIf { it.size >= 2 }?.let { RouteOverlay(key, it, badge.light.background, badge.dark.background) }
                } else {
                    null
                }
                state.copy(
                    route = state.route ?: fallback,
                    sheet = current.copy(course = CourseView(passage, loading = false, detail = detail, unavailable = detail == null)),
                )
            }
        }
    }

    /**
     * Passage touché dans une carte de l'onglet « Proches » (D9) : la fiche du quai du passage s'ouvre sur son couple, puis le détail
     * de la course si le passage temps réel ([journeyRef], retrouvé dans le cache du groupe) est apparié (`matchRealtime`) à un horaire
     * du GTFS du jour. Sans appariement (course inconnue, horaires indisponibles), la fiche reste ouverte sur le couple, sans détail.
     * Le quai est celui du groupe où le passage est annoncé, à défaut le plus proche ([groupRef]).
     */
    fun openNearbyPassage(groupRef: String, key: CoupleKey, journeyRef: String?) {
        val state = _state.value
        val group = state.zone.firstOrNull { it.stopPointRef == groupRef } ?: return
        passageJob?.cancel()
        passageJob = viewModelScope.launch {
            val cached = try {
                departureCache?.observe(group.quayRefs)?.first().orEmpty()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                emptyList()
            }
            val found = journeyRef?.let { ref ->
                cached.firstNotNullOfOrNull { quay ->
                    quay.departures.firstOrNull { it.journeyRef == ref && it.lineRef == key.lineRef && it.directionRef == key.directionRef }?.let { quay.stopPointRef to it }
                }
            }
            val quayRef = found?.first ?: group.stopPointRef
            // Quai inconnu : rien n'est posé (un couple préféré resterait pour une ouverture ultérieure).
            if (_state.value.stops.none { it.stopPointRef == quayRef }) return@launch
            preferredCouple = key
            preferredPinned = found != null
            openStopSheet(quayRef)
            val departure = found?.second ?: return@launch
            sheetJob?.join()
            val at = (departure.aimedAt ?: departure.expectedAt)?.atZone(ParisZone)?.toLocalDate() ?: return@launch
            val passages = try {
                if (schedule.isAvailable()) schedule.passagesOn(quayRef, key.lineRef, key.directionRef, at) else emptyList()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                emptyList()
            }
            val match = matchRealtime(passages, listOf(departure), at).firstOrNull() ?: return@launch
            // La fiche a pu changer pendant la lecture des horaires (autre arrêt, autre couple, arrêt retouché, fermeture).
            val sheet = _state.value.sheet
            if (sheet == null || sheet.stop.stopPointRef != quayRef || sheet.selected != key || sheet.course != null) return@launch
            openCourse(match.passage)
        }
    }

    /** Retour du détail : la page revient telle qu'elle était (ligne, date, heure). */
    fun closeCourse() {
        val sheet = _state.value.sheet ?: return
        if (sheet.course == null) return
        courseJob?.cancel()
        updateSheet(sheet.stop.stopPointRef) { it.copy(course = null) }
        viewModelScope.launch { updateRoute() }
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
                        stopPointRef = sheet.quayOf(key),
                        lineRef = key.lineRef,
                        directionRef = key.directionRef,
                        stopName = state.stops.firstOrNull { it.stopPointRef == sheet.quayOf(key) }?.name ?: sheet.stop.name,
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
        // Tous les favoris du couple dans la zone : l'étoile se vide, aucun ne reste caché.
        val found = state.favoritesOf(key)
        if (found.isEmpty()) return
        viewModelScope.launch {
            try {
                found.forEach { favorites.remove(it.id) }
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

    // --- « + Trajet » et « Ajouter à un trajet » (C3) -----------------------------------------------------------------

    /** Montée (arrêt de la fiche), ligne et sens du couple affiché ; `null` sans fiche ouverte ou sans couple (bouton désactivé). */
    fun tripPrefill(): TripPrefill? {
        val sheet = _state.value.sheet ?: return null
        val couple = sheet.selectedCouple ?: return null
        return TripPrefill(sheet.stop.stopPointRef, couple.key.lineRef, couple.key.directionRef)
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
        /** Délai de la boucle du volet « Proches » : le réglage « Actualisation automatique à l'écran » n'existe pas encore, valeur des favoris. */
        val NEARBY_REFRESH_INTERVAL: Duration = Duration.ofSeconds(30)
        const val FETCH_TIMEOUT_MILLIS = 10_000L
        const val MAX_PARALLEL_FETCHES = RefreshDepartures.DEFAULT_PARALLELISM

        /** Garde-fou au-dessus du délai du fournisseur (qui a le sien) : la recherche de position ne reste jamais « en cours ». */
        const val LOCATE_TIMEOUT_MILLIS = 30_000L

        /** Zoom après « Ma position » : les arrêts des environs sont dessinés. */
        const val USER_ZOOM = 16.0
        val MIN_REFRESH_GAP: Duration = Duration.ofSeconds(15)
    }
}
