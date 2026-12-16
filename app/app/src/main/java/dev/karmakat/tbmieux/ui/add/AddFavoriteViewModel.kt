package dev.karmakat.tbmieux.ui.add

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.karmakat.tbmieux.domain.AddFavoriteResult
import dev.karmakat.tbmieux.domain.DirectionProposal
import dev.karmakat.tbmieux.domain.DirectionResolver
import dev.karmakat.tbmieux.domain.DirectionOption
import dev.karmakat.tbmieux.domain.FavoriteRepository
import dev.karmakat.tbmieux.domain.LineStop
import dev.karmakat.tbmieux.domain.LineSummary
import dev.karmakat.tbmieux.domain.NewFavorite
import dev.karmakat.tbmieux.domain.ReferentielDownloadState
import dev.karmakat.tbmieux.domain.NoSchedule
import dev.karmakat.tbmieux.domain.ScheduleSource
import dev.karmakat.tbmieux.domain.StopCatalog
import dev.karmakat.tbmieux.domain.StopGroup
import dev.karmakat.tbmieux.domain.StopPointChoice
import dev.karmakat.tbmieux.domain.nextStopRefs
import dev.karmakat.tbmieux.domain.normalizeForSearch
import dev.karmakat.tbmieux.domain.orderedStopRefs
import dev.karmakat.tbmieux.domain.sortedNaturally
import dev.karmakat.tbmieux.domain.stopsOfSequences
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

sealed interface SearchState {
    data object Idle : SearchState
    data object Loading : SearchState
    data object Error : SearchState

    /** L'arrêt choisi sur la carte n'existe pas (ou plus) dans le référentiel : ce n'est pas une panne de recherche. */
    data object PickedStopUnknown : SearchState
    data class NoResults(val query: String) : SearchState

    /** @property truncated vrai si d'autres arrêts correspondent : l'utilisateur doit affiner sa recherche. */
    data class Results(val groups: List<StopGroup>, val truncated: Boolean = false) : SearchState
}

/** Les deux voies d'ajout de E2 (specs/02) : par recherche d'arrêt (défaut) ou par ligne. */
enum class AddMode { ByStop, ByLine }

/** Liste des lignes de la voie « par ligne ». */
sealed interface LinesListState {
    data object Idle : LinesListState
    data object Loading : LinesListState
    data object Error : LinesListState
    data class Loaded(val lines: List<LineSummary>) : LinesListState
}

sealed interface DirectionsState {
    data object Loading : DirectionsState
    data class Loaded(val proposal: DirectionProposal) : DirectionsState
}

/** Étapes de E2 ; la pile de navigation interne est conservée dans [AddFavoriteUiState.stack]. */
sealed interface AddStep {
    data object Search : AddStep

    /**
     * Plusieurs arrêts physiques restent possibles : seulement quand le sens ne départage pas les quais (GTFS indisponible, ou deux
     * quais desservis dans le même sens). [hints] : « vers <arrêt suivant> » par quai, quand les horaires le permettent.
     * [line] et [direction] renseignés : le choix mène directement à la validation.
     */
    data class StopPoints(
        val name: String,
        val choices: List<StopPointChoice>,
        val line: LineSummary? = null,
        val direction: DirectionOption? = null,
        val hints: Map<String, String> = emptyMap(),
    ) : AddStep

    data class Lines(val stopPoint: StopPointChoice) : AddStep

    /** Un nom d'arrêt, plusieurs quais : on choisit d'abord la ligne (union des lignes), le sens désigne ensuite le quai. */
    data class AreaLines(val name: String, val quays: List<StopPointChoice>, val lines: List<LineSummary>) : AddStep

    /** Voie « par ligne » : direction de la ligne choisie ([options] : destinations lisibles, jamais les codes 0/1 seuls). */
    data class LineDirections(
        val line: LineSummary,
        val options: List<DirectionOption>,
        /** Quais du même nom desservis par la ligne (parcours « par arrêt ») : le sens choisi désigne le bon quai. `null` : voie « par ligne ». */
        val quays: List<StopPointChoice>? = null,
    ) : AddStep

    /**
     * Voie « par ligne » : arrêts desservis par [line], triés par nom (le référentiel ne donne ni l'ordre des arrêts sur la
     * ligne ni leur sens : les deux sens sont mélangés, voir [LineStop]). [filter] : recherche dans la liste.
     */
    data class LineStops(
        val line: LineSummary,
        val direction: DirectionOption,
        val stops: List<LineStop>,
        val filter: String = "",
        /** Arrêts listés dans l'ordre du parcours et limités au sens choisi (GTFS) ; sinon tous les arrêts de la ligne, par nom. */
        val ordered: Boolean = false,
        /** « vers <arrêt suivant> » pour départager les arrêts de même nom restants. */
        val hints: Map<String, String> = emptyMap(),
    ) : AddStep {
        val visibleStops: List<LineStop>
            get() {
                val wanted = normalizeForSearch(filter)
                return if (wanted.isEmpty()) stops else stops.filter { normalizeForSearch(it.name).contains(wanted) }
            }
    }

    data class Directions(
        val stopPoint: StopPointChoice,
        val line: LineSummary,
        val directions: DirectionsState = DirectionsState.Loading,
        val selectedDirectionRef: String? = null,
        /** Voie « par ligne » : direction choisie à l'étape précédente, présélectionnée si l'arrêt la dessert. */
        val intendedDirectionRef: String? = null,
        /** Libellé lisible du sens choisi (message « aucun passage dans ce sens »). */
        val intendedLabel: String = "",
        /** Case « j'ai compris » : exigée pour ajouter quand la direction n'a pas pu être confirmée. */
        val unconfirmedAcknowledged: Boolean = false,
        val submitting: Boolean = false,
    ) : AddStep {
        val needsAcknowledgement: Boolean
            get() = (directions as? DirectionsState.Loaded)?.proposal?.confirmed == false

        /** Voie « par ligne » : sens choisi, mais aucun passage observé à cet arrêt dans ce sens (l'arrêt dessert peut-être l'autre sens). */
        val intendedMissing: Boolean
            get() = intendedDirectionRef != null && directions is DirectionsState.Loaded &&
                directions.proposal.confirmed && directions.proposal.options.none { it.directionRef == intendedDirectionRef }

        val canConfirm: Boolean
            get() = directions is DirectionsState.Loaded && selectedDirectionRef != null && !submitting &&
                (!needsAcknowledgement || unconfirmedAcknowledged)
    }
}

data class AddFavoriteUiState(
    val query: String = "",
    val search: SearchState = SearchState.Idle,
    /** `null` tant que l'état des référentiels n'est pas connu. */
    val referentielEmpty: Boolean? = null,
    val download: ReferentielDownloadState = ReferentielDownloadState.Unknown,
    val stack: List<AddStep> = listOf(AddStep.Search),
    val mode: AddMode = AddMode.ByStop,
    val lines: LinesListState = LinesListState.Idle,
    /** Voie « par ligne » : la lecture des arrêts de la ligne a échoué (stockage) ; un nouvel appui sur la direction réessaie. */
    val lineStopsFailed: Boolean = false,
) {
    val step: AddStep get() = stack.last()
    val canGoBack: Boolean get() = stack.size > 1
}

sealed interface AddFavoriteEvent {
    data object Added : AddFavoriteEvent
    data object AlreadyPresent : AddFavoriteEvent
    data object Failed : AddFavoriteEvent
}

@OptIn(FlowPreview::class)
class AddFavoriteViewModel(
    private val catalog: StopCatalog,
    private val directionResolver: DirectionResolver,
    private val favorites: FavoriteRepository,
    private val requestReferentielDownload: () -> Unit,
    private val downloadState: Flow<ReferentielDownloadState> = flowOf(ReferentielDownloadState.Unknown),
    private val searchDebounceMillis: Long = SEARCH_DEBOUNCE_MILLIS,
    /** Horaires GTFS : relient ligne + sens aux quais réellement desservis (le bon quai est choisi sans numérotation). */
    private val schedule: ScheduleSource = NoSchedule,
) : ViewModel() {

    private val _state = MutableStateFlow(AddFavoriteUiState())
    val uiState: StateFlow<AddFavoriteUiState> = _state

    private val query = MutableStateFlow("")
    private var directionsJob: Job? = null
    private var groupJob: Job? = null

    private var linesJob: Job? = null
    private var lineStepJob: Job? = null

    private val _events = Channel<AddFavoriteEvent>(Channel.BUFFERED)
    val events: Flow<AddFavoriteEvent> = _events.receiveAsFlow()

    init {
        viewModelScope.launch {
            catalog.isEmpty.collect { empty -> _state.update { it.copy(referentielEmpty = empty) } }
        }
        viewModelScope.launch {
            downloadState.collect { download -> _state.update { it.copy(download = download) } }
        }
        viewModelScope.launch {
            query.debounce(searchDebounceMillis).distinctUntilChanged().collectLatest { runSearch(it) }
        }
    }

    // --- Recherche --------------------------------------------------------------------------

    fun onQueryChange(text: String) {
        _state.update { it.copy(query = text) }
        query.value = text
    }

    private suspend fun runSearch(text: String) {
        if (normalizeForSearch(text).isEmpty()) {
            _state.update { it.copy(search = SearchState.Idle) }
            return
        }
        _state.update { it.copy(search = SearchState.Loading) }
        val result = try {
            // Un résultat de plus que le maximum affiché permet de détecter la troncature.
            val groups = catalog.searchStops(text, MAX_RESULTS + 1)
            if (groups.isEmpty()) {
                SearchState.NoResults(text.trim())
            } else {
                SearchState.Results(groups.take(MAX_RESULTS), truncated = groups.size > MAX_RESULTS)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            SearchState.Error
        }
        _state.update { it.copy(search = result) }
    }

    // --- Étapes -----------------------------------------------------------------------------

    fun selectGroup(group: StopGroup) {
        // Anti double appui : une seule sélection à la fois, et seulement depuis la recherche.
        if (_state.value.step !is AddStep.Search || groupJob?.isActive == true) return
        groupJob = viewModelScope.launch {
            val choices = try {
                catalog.stopPointsOf(group.areaRefs)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { it.copy(search = SearchState.Error) }
                return@launch
            }
            when (choices.size) {
                0 -> _state.update { it.copy(search = SearchState.NoResults(group.name)) }
                // Un seul arrêt physique : l'étape de choix est sautée.
                1 -> push(AddStep.Lines(choices.single()))
                else -> push(AddStep.AreaLines(group.name, choices, choices.flatMap { it.lines }.distinctBy { it.lineRef }.sortedNaturally()))
            }
        }
    }

    /**
     * Retour de « Choisir sur la carte » (C1) : l'arrêt physique choisi mène directement au choix de la ligne, comme après une
     * recherche. Un arrêt inconnu ou sans ligne n'est pas proposé : message adapté ([SearchState.PickedStopUnknown]), on repart de la
     * première étape (voie « par arrêt »). Une vraie panne de lecture garde le message d'erreur de recherche.
     */
    fun onStopPicked(stopPointRef: String) {
        viewModelScope.launch {
            var failed = false
            val choice = try {
                catalog.stopPoint(stopPointRef)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                failed = true
                null
            }
            directionsJob?.cancel()
            if (choice == null) {
                val search = if (failed) SearchState.Error else SearchState.PickedStopUnknown
                _state.update { it.copy(stack = listOf(AddStep.Search), mode = AddMode.ByStop, search = search) }
            } else {
                _state.update { it.copy(stack = listOf(AddStep.Search, AddStep.Lines(choice)), mode = AddMode.ByStop) }
            }
        }
    }

    fun selectStopPoint(choice: StopPointChoice) {
        val step = _state.value.step as? AddStep.StopPoints ?: return
        if (choice !in step.choices) return
        val line = step.line
        if (line == null) {
            push(AddStep.Lines(choice))
        } else {
            val direction = step.direction
            push(AddStep.Directions(choice, line, intendedDirectionRef = direction?.directionRef, intendedLabel = direction?.label.orEmpty()))
            loadDirections(choice, line)
        }
    }

    fun selectLine(line: LineSummary) {
        when (val step = _state.value.step) {
            is AddStep.Lines -> {
                push(AddStep.Directions(step.stopPoint, line))
                loadDirections(step.stopPoint, line)
            }
            is AddStep.AreaLines -> selectAreaLine(step, line)
            else -> return
        }
    }

    private fun selectAreaLine(step: AddStep.AreaLines, line: LineSummary) {
        if (step.lines.none { it.lineRef == line.lineRef } || lineStepJob?.isActive == true) return
        val quays = step.quays.filter { quay -> quay.lines.any { it.lineRef == line.lineRef } }
        // Un seul quai dessert la ligne : rien à choisir.
        quays.singleOrNull()?.let { quay ->
            push(AddStep.Directions(quay, line))
            loadDirections(quay, line)
            return
        }
        lineStepJob = viewModelScope.launch {
            val options = directionResolver.optionsForLine(line.lineRef)
            push(AddStep.LineDirections(line, options, quays))
        }
    }

    /** Relance la recherche des directions (ex. quand un bus est annoncé) ; annule l'appel précédent. */
    fun retryDirections() {
        val step = _state.value.step as? AddStep.Directions ?: return
        if (step.directions is DirectionsState.Loading) return
        updateDirections {
            it.copy(directions = DirectionsState.Loading, selectedDirectionRef = null, unconfirmedAcknowledged = false)
        }
        loadDirections(step.stopPoint, step.line)
    }

    private fun loadDirections(stopPoint: StopPointChoice, line: LineSummary) {
        directionsJob?.cancel()
        directionsJob = viewModelScope.launch {
            val proposal = directionResolver.propose(stopPoint.stopPointRef, line.lineRef)
            updateDirections { step ->
                // Voie « par ligne » : le sens choisi est présélectionné s'il fait partie des sens proposés pour cet arrêt.
                val preselected = step.intendedDirectionRef?.takeIf { ref -> proposal.options.any { it.directionRef == ref } }
                step.copy(directions = DirectionsState.Loaded(proposal), selectedDirectionRef = preselected)
            }
        }
    }

    // --- Voie « par ligne » ----------------------------------------------------------------------

    /** Bascule entre « Par arrêt » et « Par ligne » (seulement depuis la première étape) ; la liste des lignes se charge à la demande. */
    fun setMode(mode: AddMode) {
        val state = _state.value
        if (state.step !is AddStep.Search || state.mode == mode) return
        _state.update { it.copy(mode = mode) }
        if (mode == AddMode.ByLine && _state.value.lines !is LinesListState.Loaded) loadLines()
    }

    /** Charge (ou recharge, après une erreur) la liste des lignes qui desservent au moins un arrêt. */
    fun loadLines() {
        if (linesJob?.isActive == true) return
        _state.update { it.copy(lines = LinesListState.Loading) }
        linesJob = viewModelScope.launch {
            val result = try {
                LinesListState.Loaded(catalog.linesWithStops())
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                LinesListState.Error
            }
            _state.update { it.copy(lines = result) }
        }
    }

    /** Voie « par ligne » : ligne choisie dans la liste ; propose ses directions (libellés lisibles). */
    fun selectLineInList(line: LineSummary) {
        if (_state.value.step !is AddStep.Search || _state.value.mode != AddMode.ByLine || lineStepJob?.isActive == true) return
        lineStepJob = viewModelScope.launch {
            val options = directionResolver.optionsForLine(line.lineRef)
            push(AddStep.LineDirections(line, options))
        }
    }

    /** Voie « par ligne » : direction choisie ; charge les arrêts de la ligne. */
    fun selectLineDirection(option: DirectionOption) {
        val step = _state.value.step as? AddStep.LineDirections ?: return
        if (option !in step.options || lineStepJob?.isActive == true) return
        lineStepJob = viewModelScope.launch {
            val quays = step.quays
            if (quays != null) {
                resolveQuay(step.line, option, quays)
                return@launch
            }
            val stops = try {
                catalog.stopsOfLine(step.line.lineRef)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { it.copy(lineStopsFailed = true) }
                return@launch
            }
            _state.update { it.copy(lineStopsFailed = false) }
            val sequences = sequencesOf(step.line.lineRef, option)
            val allowed = stopsOfSequences(sequences)
            if (allowed.isEmpty()) {
                push(AddStep.LineStops(step.line, option, stops))
            } else {
                val byRef = stops.associateBy { it.stopPointRef }
                val inDirection = orderedStopRefs(sequences).mapNotNull(byRef::get)
                val hints = hintsFor(inDirection, sequences) { ref -> byRef[ref]?.name }
                push(AddStep.LineStops(step.line, option, inDirection.ifEmpty { stops }, ordered = inDirection.isNotEmpty(), hints = hints))
            }
        }
    }

    /** Lignes et sens du GTFS ; vide si les horaires manquent ou si la lecture échoue (repli sans filtre). */
    private suspend fun sequencesOf(lineRef: String, direction: DirectionOption): List<List<String>> = try {
        schedule.stopSequences(lineRef, direction.directionRef)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        emptyList()
    }

    /** « vers <arrêt suivant> » pour les arrêts de [stops] dont le nom est partagé par un autre arrêt de la liste. */
    private fun hintsFor(stops: List<LineStop>, sequences: List<List<String>>, nameOf: (String) -> String?): Map<String, String> {
        val duplicated = stops.groupBy { normalizeForSearch(it.name) }.values.filter { it.size > 1 }.flatten().map { it.stopPointRef }.toSet()
        if (duplicated.isEmpty()) return emptyMap()
        return nextStopRefs(sequences, duplicated).mapNotNull { (ref, next) -> nameOf(next)?.let { ref to it } }.toMap()
    }

    /**
     * Parcours « par arrêt » avec plusieurs quais du même nom : le sens choisi désigne le quai (GTFS). Si le sens ne départage pas
     * les quais, on les présente avec « vers <arrêt suivant> » plutôt qu'avec un numéro.
     */
    private suspend fun resolveQuay(line: LineSummary, option: DirectionOption, quays: List<StopPointChoice>) {
        val sequences = sequencesOf(line.lineRef, option)
        val allowed = stopsOfSequences(sequences)
        val matched = quays.filter { it.stopPointRef in allowed }
        val name = quays.first().name
        val single = matched.singleOrNull()
        if (single != null) {
            push(AddStep.Directions(single, line, intendedDirectionRef = option.directionRef, intendedLabel = option.label))
            loadDirections(single, line)
            return
        }
        val candidates = matched.ifEmpty { quays }
        val nextRefs = if (matched.isEmpty()) emptyMap() else nextStopRefs(sequences, candidates.map { it.stopPointRef }.toSet())
        val hints = nextRefs.mapNotNull { (ref, next) ->
            val nextName = try {
                catalog.stopPoint(next)?.name
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                null
            }
            nextName?.let { ref to it }
        }.toMap()
        // Sans horaires GTFS exploitables : on départage les quais par les sens réellement annoncés à chacun (temps réel).
        val shown = hints.toMutableMap()
        if (candidates.size > 1) {
            for (quay in candidates.filter { it.stopPointRef !in hints }) {
                val labels = directionResolver.propose(quay.stopPointRef, line.lineRef).options.joinToString(" / ") { it.label }
                if (labels.isNotEmpty()) shown[quay.stopPointRef] = labels
            }
        }
        push(AddStep.StopPoints(name, candidates, line, option, shown))
    }

    fun onLineStopFilterChange(text: String) {
        _state.update { state ->
            val top = state.step as? AddStep.LineStops ?: return@update state
            state.copy(stack = state.stack.dropLast(1) + top.copy(filter = text))
        }
    }

    /**
     * Voie « par ligne » : arrêt choisi. On passe par l'étape de validation habituelle (sens observés à cet arrêt, case
     * « j'ai compris » si non confirmés, même règle anti-doublon), avec le sens choisi présélectionné.
     */
    fun selectLineStop(stop: LineStop) {
        val step = _state.value.step as? AddStep.LineStops ?: return
        if (step.stops.none { it.stopPointRef == stop.stopPointRef }) return
        val choice = StopPointChoice(stop.stopPointRef, stop.name, listOf(step.line))
        push(AddStep.Directions(choice, step.line, intendedDirectionRef = step.direction.directionRef, intendedLabel = step.direction.label))
        loadDirections(choice, step.line)
    }

    fun setUnconfirmedAcknowledged(acknowledged: Boolean) {
        updateDirections { it.copy(unconfirmedAcknowledged = acknowledged) }
    }

    fun selectDirection(directionRef: String) {
        updateDirections { if (it.directions is DirectionsState.Loaded) it.copy(selectedDirectionRef = directionRef) else it }
    }

    fun confirm() {
        val step = _state.value.step as? AddStep.Directions ?: return
        val loaded = step.directions as? DirectionsState.Loaded ?: return
        val option = loaded.proposal.options.firstOrNull { it.directionRef == step.selectedDirectionRef } ?: return
        if (!step.canConfirm) return
        updateDirections { it.copy(submitting = true) }
        viewModelScope.launch {
            val event = try {
                val result = favorites.add(
                    NewFavorite(
                        stopPointRef = step.stopPoint.stopPointRef,
                        lineRef = step.line.lineRef,
                        directionRef = option.directionRef,
                        stopName = step.stopPoint.name,
                        lineCode = step.line.code,
                        directionLabel = option.label,
                    ),
                )
                when (result) {
                    is AddFavoriteResult.Added -> AddFavoriteEvent.Added
                    AddFavoriteResult.AlreadyPresent -> AddFavoriteEvent.AlreadyPresent
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                AddFavoriteEvent.Failed
            }
            updateDirections { it.copy(submitting = false) }
            _events.send(event)
        }
    }

    /** Revient à l'étape précédente ; renvoie `false` si on est déjà à la première (l'écran se ferme alors). */
    fun back(): Boolean {
        if (!_state.value.canGoBack) return false
        directionsJob?.cancel()
        lineStepJob?.cancel()
        _state.update { it.copy(stack = it.stack.dropLast(1), lineStopsFailed = false) }
        return true
    }

    fun retryReferentielDownload() = requestReferentielDownload()

    private fun push(step: AddStep) = _state.update { it.copy(stack = it.stack + step) }

    private fun updateDirections(transform: (AddStep.Directions) -> AddStep.Directions) {
        _state.update { state ->
            val top = state.step as? AddStep.Directions ?: return@update state
            state.copy(stack = state.stack.dropLast(1) + transform(top))
        }
    }

    companion object {
        const val SEARCH_DEBOUNCE_MILLIS = 250L
        const val MAX_RESULTS = 50
    }
}
