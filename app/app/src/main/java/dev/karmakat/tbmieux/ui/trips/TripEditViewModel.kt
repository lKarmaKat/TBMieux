package dev.karmakat.tbmieux.ui.trips

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.karmakat.tbmieux.domain.ActivationRange
import dev.karmakat.tbmieux.domain.DEFAULT_WALK_MARGIN_MINUTES
import dev.karmakat.tbmieux.domain.DirectionOption
import dev.karmakat.tbmieux.domain.DirectionResolver
import dev.karmakat.tbmieux.domain.Itinerary
import dev.karmakat.tbmieux.domain.LineStop
import dev.karmakat.tbmieux.domain.LineSummary
import dev.karmakat.tbmieux.domain.GtfsLookup
import dev.karmakat.tbmieux.domain.NoGtfs
import dev.karmakat.tbmieux.domain.RouteColors
import dev.karmakat.tbmieux.domain.ServedLines
import dev.karmakat.tbmieux.domain.MAX_ITINERARIES
import dev.karmakat.tbmieux.domain.StopCatalog
import dev.karmakat.tbmieux.domain.Step
import dev.karmakat.tbmieux.domain.Trip
import dev.karmakat.tbmieux.domain.TripPrefill
import dev.karmakat.tbmieux.domain.TripError
import dev.karmakat.tbmieux.domain.TripRepository
import dev.karmakat.tbmieux.domain.WALK_MARGIN_CHOICES
import dev.karmakat.tbmieux.domain.normalizeForSearch
import dev.karmakat.tbmieux.domain.orderedStopRefs
import dev.karmakat.tbmieux.domain.stopsAfter
import dev.karmakat.tbmieux.domain.stopsOfSequences
import dev.karmakat.tbmieux.domain.validateTrip
import java.time.DayOfWeek
import java.time.LocalTime
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class StepFormError { Incomplete, SameStop }

/** Champ du formulaire d'étape rempli depuis la carte (C4) : « Monter à » ou « Descendre à ». */
enum class StepStopRole { Board, Alight }

/**
 * Formulaire d'ajout d'une étape (ouvert en ligne sous l'itinéraire [itineraryIndex]). [lines], [directions] et [stops]
 * viennent du référentiel ; `null` = en cours de lecture.
 */
data class StepForm(
    val itineraryIndex: Int,
    val lines: List<LineSummary>? = null,
    val linesFailed: Boolean = false,
    /** Couleurs officielles des lignes (`routes.txt`) par `lineRef` ; vide sans GTFS (repli : table de [dev.karmakat.tbmieux.domain.lineBadgeColors]). */
    val routeColors: Map<String, RouteColors> = emptyMap(),
    /** Lignes de l'arrêt de montée déjà choisi (filtre « Lignes de l'arrêt » de la grille) ; `null` = pas d'arrêt ou lecture en cours. */
    val served: ServedLines? = null,
    /** Lecture des lignes de l'arrêt en cours : la grille attend (état de chargement) au lieu d'afficher « toutes » puis de sauter. */
    val servedLoading: Boolean = false,
    val line: LineSummary? = null,
    val directions: List<DirectionOption> = emptyList(),
    val direction: DirectionOption? = null,
    val stops: List<LineStop>? = null,
    val stopsFailed: Boolean = false,
    val board: LineStop? = null,
    val alight: LineStop? = null,
    val margin: Int = DEFAULT_WALK_MARGIN_MINUTES,
    val error: StepFormError? = null,
    /** Séquences d'arrêts du couple ligne + sens (GTFS) ; `null` = pas lues ou indisponibles (repli : tous les arrêts de la ligne). */
    val sequences: List<List<String>>? = null,
) {
    /** Arrêts desservis dans le sens choisi ; `null` si inconnus. */
    private val directionStops: Set<String>? get() = sequences?.takeIf { it.isNotEmpty() }?.let(::stopsOfSequences)

    /** Arrêts proposés pour la montée : ceux du sens choisi, un seul par nom tant que le sens n'est pas connu. */
    val boardChoices: List<LineStop>
        get() {
            val all = stops.orEmpty()
            directionStops?.let { allowed -> return inJourneyOrder(all.filter { it.stopPointRef in allowed }, orderedStopRefs(sequences.orEmpty())) }
            return if (direction == null) all.distinctBy { normalizeForSearch(it.name) } else all
        }

    /** Arrêts proposés pour la descente : ceux qui suivent la montée dans le sens ; sinon comme la montée. */
    val alightChoices: List<LineStop>
        get() {
            val after = board?.let { b -> sequences?.takeIf { it.isNotEmpty() }?.let { stopsAfter(it, b.stopPointRef) } }
            if (after.isNullOrEmpty()) return boardChoices.filter { it.stopPointRef != board?.stopPointRef }
            // Dans l'ordre du parcours : le premier arrêt après la montée en haut (`after` garde l'ordre des séquences).
            return inJourneyOrder(boardChoices.filter { it.stopPointRef in after }, after.toList())
        }

    /** Trie [choices] selon la position dans [order] ; les arrêts hors de [order] restent en fin, dans leur ordre d'origine. */
    private fun inJourneyOrder(choices: List<LineStop>, order: List<String>): List<LineStop> {
        val rank = order.withIndex().associate { it.value to it.index }
        return choices.sortedBy { rank[it.stopPointRef] ?: Int.MAX_VALUE }
    }

    /**
     * Rapproche montée et descente des arrêts du sens choisi : même quai si desservi, sinon l'unique arrêt de même nom desservi,
     * sinon vidé. Une descente qui ne suit pas la montée est vidée.
     */
    fun reconciled(): StepForm = reconcileStops().withoutStaleServed()

    private fun reconcileStops(): StepForm {
        val allowed = directionStops ?: return this
        val all = stops ?: return this
        fun fix(stop: LineStop?): LineStop? {
            if (stop == null) return null
            if (stop.stopPointRef in allowed) return all.firstOrNull { it.stopPointRef == stop.stopPointRef } ?: stop
            val name = normalizeForSearch(stop.name)
            return all.filter { it.stopPointRef in allowed && normalizeForSearch(it.name) == name }.singleOrNull()
        }
        val newBoard = fix(board)
        var newAlight = fix(alight)
        if (newAlight != null && newBoard != null && newAlight.stopPointRef !in stopsAfter(sequences.orEmpty(), newBoard.stopPointRef)) newAlight = null
        return copy(board = newBoard, alight = newAlight)
    }

    /** Les lignes de l'arrêt ne valent que pour la montée pour laquelle elles ont été lues : montée changée, lignes effacées. */
    fun withoutStaleServed(): StepForm =
        if (served != null && served.stop.stopPointRef != board?.stopPointRef) copy(served = null) else this
}

data class TripEditUiState(
    val loading: Boolean = false,
    /** Le trajet à modifier n'existe plus. */
    val missing: Boolean = false,
    /** La lecture du trajet a échoué (base illisible) : distinct de « n'existe plus », avec « Réessayer ». */
    val loadFailed: Boolean = false,
    val isNew: Boolean = true,
    val name: String = "",
    val itineraries: List<List<Step>> = listOf(emptyList()),
    val days: Set<DayOfWeek> = emptySet(),
    val start: LocalTime = LocalTime.of(6, 30),
    val end: LocalTime = LocalTime.of(12, 0),
    val form: StepForm? = null,
    /** Les erreurs de validation ne s'affichent qu'après un premier essai d'enregistrement. */
    val showErrors: Boolean = false,
    /** Enregistrement ou suppression en cours : un seul à la fois. */
    val saving: Boolean = false,
    val saveFailed: Boolean = false,
) {
    val range: ActivationRange get() = ActivationRange(days, start, end)

    fun toTrip(id: Long = 0, position: Int = 0) = Trip(id, name, position, itineraries.map(::Itinerary), range)

    val errors: List<TripError> get() = validateTrip(toTrip())
}

sealed interface TripEditEvent {
    data object Saved : TripEditEvent
    data object Deleted : TripEditEvent
}

/**
 * Création ou modification d'un trajet ([tripId] `null` = création). Les listes de lignes, de sens et d'arrêts sont celles du
 * référentiel (aucun appel réseau). Limite connue : le référentiel ne donne pas le rang des arrêts, la cohérence « descente après
 * montée dans le sens » n'est donc pas vérifiée (seulement descente ≠ montée).
 */
class TripEditViewModel(
    private val tripId: Long?,
    private val trips: TripRepository,
    private val catalog: StopCatalog,
    private val directions: DirectionResolver,
    /** GTFS stocké : couleurs officielles des pastilles de la grille de lignes (absent : couleurs de repli). */
    private val gtfs: GtfsLookup = NoGtfs,
    /** Horaires GTFS : donnent, pour la ligne et le sens choisis, les arrêts réellement desservis (sélection automatique du quai). */
    private val schedule: dev.karmakat.tbmieux.domain.ScheduleSource = dev.karmakat.tbmieux.domain.NoSchedule,
    /**
     * Création depuis la carte (« + Trajet », « Ajouter à un trajet ») : le formulaire d'étape du premier itinéraire s'ouvre avec la
     * ligne, le sens et l'arrêt de montée déjà remplis ; il ne reste qu'à choisir « Descendre à ». Ignoré pour une modification.
     */
    prefill: TripPrefill? = null,
) : ViewModel() {

    private val _state = MutableStateFlow(TripEditUiState(loading = tripId != null, isNew = tripId == null))
    val state: StateFlow<TripEditUiState> = _state

    private val _events = Channel<TripEditEvent>(Channel.BUFFERED)
    val events: Flow<TripEditEvent> = _events.receiveAsFlow()

    private var position = 0
    private var formJob: Job? = null
    private var boardNameJob: Job? = null
    /** Écriture en cours (enregistrement ou suppression) : garde de ré-entrée commune. */
    private var operationJob: Job? = null
    private var cachedLines: List<LineSummary>? = null
    /** `null` tant que la lecture n'a pas réussi : un échec n'est jamais mis en cache (nouvelle tentative à la prochaine ouverture). */
    private var cachedColors: Map<String, RouteColors>? = null
    private var colorsJob: Job? = null
    private var servedJob: Job? = null
    private var servedGeneration = 0

    /** Préremplissage encore à appliquer : retiré une fois la ligne choisie et ses arrêts lus, ou dès qu'une autre ligne est choisie. */
    private var pendingPrefill: TripPrefill? = prefill?.takeIf { tripId == null }

    init {
        load()
        pendingPrefill?.let { openStepForm(0) }
    }

    private fun load() {
        if (tripId == null) return
        _state.update { it.copy(loading = true, loadFailed = false) }
        viewModelScope.launch {
            val trip = try {
                trips.get(tripId)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // Lecture impossible : ce n'est pas « le trajet n'existe plus ».
                _state.update { it.copy(loading = false, loadFailed = true) }
                return@launch
            }
            if (trip == null) {
                _state.update { it.copy(loading = false, missing = true) }
            } else {
                position = trip.position
                val range = trip.range ?: ActivationRange.allDay()
                _state.update {
                    it.copy(
                        loading = false,
                        name = trip.name,
                        itineraries = trip.itineraries.map { itinerary -> itinerary.steps },
                        days = range.days,
                        start = range.start,
                        end = range.end,
                    )
                }
            }
        }
    }

    fun retryLoad() = load()

    fun onNameChange(name: String) = _state.update { it.copy(name = name, saveFailed = false) }

    // --- Itinéraires et étapes -----------------------------------------------------------------------------------

    fun addItinerary() = _state.update {
        if (it.itineraries.size >= MAX_ITINERARIES) it else it.copy(itineraries = it.itineraries + listOf(emptyList()))
    }

    fun removeItinerary(index: Int) = _state.update { state ->
        if (state.itineraries.size <= 1 || index !in state.itineraries.indices) return@update state
        val form = state.form?.let { form ->
            when {
                form.itineraryIndex == index -> null
                form.itineraryIndex > index -> form.copy(itineraryIndex = form.itineraryIndex - 1)
                else -> form
            }
        }
        if (form == null) formJob?.cancel()
        state.copy(itineraries = state.itineraries.filterIndexed { i, _ -> i != index }, form = form)
    }

    fun removeStep(itineraryIndex: Int, stepIndex: Int) = _state.update { state ->
        val steps = state.itineraries.getOrNull(itineraryIndex) ?: return@update state
        if (stepIndex !in steps.indices) return@update state
        state.copy(
            itineraries = state.itineraries.mapIndexed { i, s -> if (i == itineraryIndex) s.filterIndexed { j, _ -> j != stepIndex } else s },
        )
    }

    /** Ouvre le formulaire d'étape ; l'arrêt de montée est présélectionné : arrêt de descente de l'étape précédente. */
    fun openStepForm(itineraryIndex: Int) {
        val state = _state.value
        val steps = state.itineraries.getOrNull(itineraryIndex) ?: return
        formJob?.cancel()
        val previous = steps.lastOrNull()
        // Formulaire ouvert par la carte : montée = l'arrêt de la fiche. Jamais de montée sans nom : elle n'est posée qu'une fois son
        // nom connu (catalogue d'abord, puis arrêts de la ligne).
        val prefillBoard = pendingPrefill?.takeIf { steps.isEmpty() }?.boardStopRef
        val board = if (prefillBoard != null) null else previous?.let { LineStop(it.alightStopRef, it.alightStopName) }
        _state.update { it.copy(form = StepForm(itineraryIndex, lines = cachedLines, routeColors = cachedColors.orEmpty(), board = board)) }
        boardNameJob?.cancel()
        if (prefillBoard != null) resolveBoardName(prefillBoard)
        if (cachedLines == null) loadLines() else if (cachedColors == null) loadColors()
    }

    /** Nom de l'arrêt de montée du préremplissage, lu dans le catalogue (sans réseau) ; posé seulement s'il est cohérent avec la ligne. */
    private fun resolveBoardName(stopPointRef: String) {
        boardNameJob = viewModelScope.launch {
            val stop = try {
                catalog.stopPoint(stopPointRef)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                null
            } ?: return@launch
            if (stop.name.isBlank()) return@launch
            _state.update { state ->
                val form = state.form
                // Arrêts de la ligne déjà lus : l'arrêt doit en faire partie (sinon c'est `reconcileBoard` qui a tranché).
                val coherent = form != null && form.board == null && (form.stops == null || form.stops.any { it.stopPointRef == stopPointRef })
                if (coherent) state.copy(form = form?.copy(board = LineStop(stopPointRef, stop.name))) else state
            }
        }
    }

    /** Annuler abandonne aussi le préremplissage : rouvrir le formulaire donne un formulaire vide, jamais une montée à moitié remplie. */
    fun cancelStepForm() {
        formJob?.cancel()
        boardNameJob?.cancel()
        servedJob?.cancel()
        pendingPrefill = null
        _state.update { it.copy(form = null) }
    }

    fun retryLines() {
        _state.update { state -> state.copy(form = state.form?.copy(linesFailed = false, lines = null)) }
        loadLines()
    }

    private fun loadLines() {
        formJob?.cancel()
        formJob = viewModelScope.launch {
            val lines = try {
                catalog.linesWithStops()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { state -> state.copy(form = state.form?.copy(linesFailed = true)) }
                return@launch
            }
            // Couleurs indisponibles : la grille se rabat sur la table de couleurs de l'appli, sans mettre ce repli en cache.
            val colors = readRouteColors()
            cachedLines = lines
            cachedColors = colors
            _state.update { state -> state.copy(form = state.form?.copy(lines = lines, routeColors = colors.orEmpty(), linesFailed = false)) }
            applyPrefillLine(lines)
        }
    }

    /** Couleurs officielles, ou `null` si la lecture échoue (une annulation est relancée). */
    private suspend fun readRouteColors(): Map<String, RouteColors>? = try {
        gtfs.routeColors()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        null
    }

    /** Nouvelle tentative des couleurs seules (lignes déjà en cache, couleurs en échec à la lecture précédente). */
    private fun loadColors() {
        colorsJob?.cancel()
        colorsJob = viewModelScope.launch {
            val colors = readRouteColors() ?: return@launch
            cachedColors = colors
            _state.update { state -> state.copy(form = state.form?.copy(routeColors = colors)) }
        }
    }

    /**
     * À l'ouverture de la grille de lignes : lit les lignes qui desservent l'arrêt de montée déjà choisi (référentiel local, sans
     * réseau) pour le filtre « Lignes de l'arrêt ». Sans arrêt, ou si la lecture échoue, la grille montre toutes les lignes.
     */
    fun refreshServedLines() {
        val board = _state.value.form?.board
        servedJob?.cancel()
        val generation = ++servedGeneration
        if (board == null) {
            _state.update { state -> state.copy(form = state.form?.copy(served = null, servedLoading = false)) }
            return
        }
        // Lignes d'un autre arrêt (la montée a changé depuis la dernière lecture) : périmées, effacées tout de suite.
        _state.update { state ->
            val form = state.form
            val stale = form?.served?.stop?.stopPointRef != board.stopPointRef
            state.copy(form = form?.copy(served = if (stale) null else form.served, servedLoading = true))
        }
        servedJob = viewModelScope.launch {
            try {
                readServed(board)
            } finally {
                // Seule la lecture la plus récente arrête l'attente (une lecture annulée par une autre ne la coupe pas).
                if (generation == servedGeneration) _state.update { state -> state.copy(form = state.form?.copy(servedLoading = false)) }
            }
        }
    }

    private suspend fun readServed(board: LineStop) {
        val refs = try {
            catalog.linesServingStop(board.stopPointRef)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            emptySet()
        }
        _state.update { state ->
            val form = state.form
            if (form == null || form.board?.stopPointRef != board.stopPointRef) state
            else state.copy(form = form.copy(served = refs.takeIf { it.isNotEmpty() }?.let { ServedLines(board, it) }))
        }
    }

    /** Ligne du préremplissage : choisie d'office dès que la liste des lignes est connue (si elle n'existe plus, rien n'est choisi). */
    private fun applyPrefillLine(lines: List<LineSummary>) {
        val prefill = pendingPrefill ?: return
        val form = _state.value.form ?: return
        if (form.line != null) return
        val line = lines.firstOrNull { it.lineRef == prefill.lineRef }
        if (line == null) {
            // Ligne disparue du référentiel : le formulaire s'ouvre vide, sans montée à nom vide.
            pendingPrefill = null
            _state.update { it.copy(form = it.form?.copy(board = null)) }
        } else {
            selectLine(line)
        }
    }

    fun selectLine(line: LineSummary) {
        val form = _state.value.form ?: return
        if (form.lines?.none { it.lineRef == line.lineRef } != false) return
        if (pendingPrefill?.lineRef != line.lineRef) pendingPrefill = null
        val preferredDirection = pendingPrefill?.directionRef
        formJob?.cancel()
        _state.update {
            it.copy(
                form = form.copy(
                    line = line, directions = emptyList(), direction = null, stops = null, stopsFailed = false,
                    alight = null, error = null, sequences = null,
                ),
            )
        }
        formJob = viewModelScope.launch {
            val options = directions.optionsForLine(line.lineRef)
            _state.update { state ->
                val direction = options.firstOrNull { it.directionRef == preferredDirection } ?: options.singleOrNull()
                state.copy(form = state.form?.takeIf { it.line == line }?.copy(directions = options, direction = direction))
            }
            loadStopsOf(line)
            loadSequences(line.lineRef, _state.value.form?.takeIf { it.line == line }?.direction)
        }
    }

    /** Arrêts de [line] (référentiel local) ; ne touche ni au sens ni à la descente déjà choisis. */
    private suspend fun loadStopsOf(line: LineSummary) {
        val stops = try {
            catalog.stopsOfLine(line.lineRef)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            _state.update { state -> state.copy(form = state.form?.takeIf { it.line == line }?.copy(stopsFailed = true)) }
            return
        }
        _state.update { state ->
            state.copy(
                form = state.form?.takeIf { it.line == line }?.let { form ->
                    // Montée du préremplissage : l'arrêt de la fiche, retrouvé par référence parmi les arrêts de la ligne.
                    val prefillBoard = pendingPrefill?.takeIf { it.lineRef == line.lineRef }?.boardStopRef
                    val board = form.board?.let { reconcileBoard(it, stops) }
                        ?: prefillBoard?.let { ref -> stops.firstOrNull { it.stopPointRef == ref } }
                    form.copy(stops = stops, stopsFailed = false, board = board).reconciled()
                },
            )
        }
        pendingPrefill = null
    }

    /**
     * La montée présélectionnée (descente de l'étape précédente) vient peut-être d'une autre ligne : on la rapproche des arrêts de la
     * nouvelle ligne par référence, sinon par nom d'arrêt (s'il est unique sur la ligne), sinon on la vide.
     */
    private fun reconcileBoard(board: LineStop?, stops: List<LineStop>): LineStop? {
        if (board == null) return null
        stops.firstOrNull { it.stopPointRef == board.stopPointRef }?.let { return it }
        val name = normalizeForSearch(board.name)
        return stops.filter { normalizeForSearch(it.name) == name }.singleOrNull()
    }

    /** « Réessayer » les arrêts de la ligne : seuls les arrêts sont relus, le sens et la descente choisis entre-temps sont conservés. */
    fun retryStops() {
        val form = _state.value.form ?: return
        val line = form.line ?: return
        if (!form.stopsFailed) return
        formJob?.cancel()
        _state.update { state -> state.copy(form = state.form?.copy(stopsFailed = false, stops = null)) }
        formJob = viewModelScope.launch { loadStopsOf(line) }
    }

    fun selectDirection(option: DirectionOption) {
        val form = _state.value.form ?: return
        if (form.directions.none { it.directionRef == option.directionRef }) return
        _state.update { it.copy(form = it.form?.copy(direction = option, error = null, sequences = null)) }
        val line = form.line ?: return
        seqJob?.cancel()
        seqJob = viewModelScope.launch { loadSequences(line.lineRef, option) }
    }

    private var seqJob: Job? = null

    /** Arrêts desservis dans le sens ; si la lecture échoue ou est vide, on garde tous les arrêts de la ligne (repli). */
    private suspend fun loadSequences(lineRef: String, direction: DirectionOption?) {
        if (direction == null) return
        val sequences = try {
            schedule.stopSequences(lineRef, direction.directionRef)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            emptyList()
        }
        _state.update { state ->
            val form = state.form
            if (form == null || form.line?.lineRef != lineRef || form.direction?.directionRef != direction.directionRef) state
            else state.copy(form = form.copy(sequences = sequences.takeIf { it.isNotEmpty() }).reconciled())
        }
    }

    fun selectBoard(stop: LineStop) = updateForm { form ->
        if (form.stops?.none { it.stopPointRef == stop.stopPointRef } != false) form
        else form.copy(board = stop, error = null).reconciled()
    }

    fun selectAlight(stop: LineStop) = updateForm { form ->
        if (form.stops?.none { it.stopPointRef == stop.stopPointRef } != false) form else form.copy(alight = stop, error = null)
    }

    /**
     * Arrêt renvoyé par la carte (« Sur la carte », C4) : posé dans le champ [role] s'il fait partie des arrêts de la ligne du formulaire
     * encore ouvert ; sinon ignoré (formulaire fermé ou ligne changée entre-temps).
     */
    fun onStopPicked(role: StepStopRole, stopPointRef: String) {
        val stop = _state.value.form?.stops?.firstOrNull { it.stopPointRef == stopPointRef } ?: return
        when (role) {
            StepStopRole.Board -> selectBoard(stop)
            StepStopRole.Alight -> selectAlight(stop)
        }
    }

    fun selectMargin(minutes: Int) = updateForm { form ->
        if (minutes !in WALK_MARGIN_CHOICES) form else form.copy(margin = minutes)
    }

    private fun updateForm(transform: (StepForm) -> StepForm) = _state.update { state ->
        state.copy(form = state.form?.let(transform))
    }

    /** Ajoute l'étape à la fin de l'itinéraire si le formulaire est complet et si descente ≠ montée. */
    fun confirmStep() {
        val state = _state.value
        val form = state.form ?: return
        val line = form.line
        val direction = form.direction
        val board = form.board
        val alight = form.alight
        if (line == null || direction == null || board == null || alight == null) {
            _state.update { it.copy(form = form.copy(error = StepFormError.Incomplete)) }
            return
        }
        // Montée et descente doivent appartenir à la ligne choisie (arrêts chargés), sinon l'étape serait incohérente.
        val stops = form.stops
        if (stops == null || stops.none { it.stopPointRef == board.stopPointRef } || stops.none { it.stopPointRef == alight.stopPointRef } ||
            form.directions.none { it.directionRef == direction.directionRef }
        ) {
            _state.update { it.copy(form = form.copy(error = StepFormError.Incomplete)) }
            return
        }
        if (board.stopPointRef == alight.stopPointRef) {
            _state.update { it.copy(form = form.copy(error = StepFormError.SameStop)) }
            return
        }
        val step = Step(
            lineRef = line.lineRef,
            lineCode = line.code,
            boardStopRef = board.stopPointRef,
            boardStopName = board.name,
            directionRef = direction.directionRef,
            directionLabel = direction.label,
            alightStopRef = alight.stopPointRef,
            alightStopName = alight.name,
            walkMarginMinutes = form.margin,
        )
        _state.update {
            it.copy(
                itineraries = it.itineraries.mapIndexed { i, steps -> if (i == form.itineraryIndex) steps + step else steps },
                form = null,
            )
        }
    }

    // --- Plage d'activation --------------------------------------------------------------------------------------

    fun toggleDay(day: DayOfWeek) = _state.update { it.copy(days = if (day in it.days) it.days - day else it.days + day) }

    fun setStart(time: LocalTime) = _state.update { it.copy(start = time) }

    fun setEnd(time: LocalTime) = _state.update { it.copy(end = time) }

    fun applyShortcut(shortcut: RangeShortcut) = _state.update {
        val range = when (shortcut) {
            RangeShortcut.Morning -> ActivationRange.morning(it.days)
            RangeShortcut.Evening -> ActivationRange.evening(it.days)
            RangeShortcut.AllDay -> ActivationRange.allDay(it.days)
        }
        it.copy(days = range.days, start = range.start, end = range.end)
    }

    // --- Enregistrement ------------------------------------------------------------------------------------------

    fun save() {
        val state = _state.value
        if (isBusy() || state.loading || state.loadFailed || state.missing) return
        if (state.errors.isNotEmpty()) {
            _state.update { it.copy(showErrors = true) }
            return
        }
        _state.update { it.copy(saving = true, saveFailed = false, showErrors = false) }
        operationJob = viewModelScope.launch {
            val id = try {
                trips.save(state.toTrip(id = tripId ?: 0, position = position))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { it.copy(saving = false, saveFailed = true) }
                return@launch
            }
            if (id == null) {
                _state.update { it.copy(saving = false, missing = true) }
            } else {
                // `saving` reste vrai : l'écran se referme, un second appui ne doit pas écrire une deuxième fois.
                _events.send(TripEditEvent.Saved)
            }
        }
    }

    /** Supprime le trajet ; partage la garde de ré-entrée de [save] (un double appel n'émet qu'un seul [TripEditEvent.Deleted]). */
    fun delete() {
        val id = tripId ?: return
        val state = _state.value
        if (isBusy() || state.loading || state.loadFailed || state.missing) return
        _state.update { it.copy(saving = true, saveFailed = false) }
        operationJob = viewModelScope.launch {
            try {
                trips.delete(id)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { it.copy(saving = false, saveFailed = true) }
                return@launch
            }
            _events.send(TripEditEvent.Deleted)
        }
    }

    /** Une écriture (enregistrement ou suppression) est en cours. */
    private fun isBusy() = _state.value.saving || operationJob?.isActive == true
}

enum class RangeShortcut { Morning, Evening, AllDay }
