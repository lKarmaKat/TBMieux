package dev.karmakat.tbmieux.ui.add

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.karmakat.tbmieux.domain.AddFavoriteResult
import dev.karmakat.tbmieux.domain.DirectionProposal
import dev.karmakat.tbmieux.domain.DirectionResolver
import dev.karmakat.tbmieux.domain.FavoriteRepository
import dev.karmakat.tbmieux.domain.LineSummary
import dev.karmakat.tbmieux.domain.NewFavorite
import dev.karmakat.tbmieux.domain.StopCatalog
import dev.karmakat.tbmieux.domain.StopGroup
import dev.karmakat.tbmieux.domain.StopPointChoice
import dev.karmakat.tbmieux.domain.normalizeForSearch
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
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

sealed interface SearchState {
    data object Idle : SearchState
    data object Loading : SearchState
    data object Error : SearchState
    data class NoResults(val query: String) : SearchState
    data class Results(val groups: List<StopGroup>) : SearchState
}

sealed interface DirectionsState {
    data object Loading : DirectionsState
    data class Loaded(val proposal: DirectionProposal) : DirectionsState
}

/** Étapes de E2 ; la pile de navigation interne est conservée dans [AddFavoriteUiState.stack]. */
sealed interface AddStep {
    data object Search : AddStep

    data class StopPoints(val name: String, val choices: List<StopPointChoice>) : AddStep

    data class Lines(val stopPoint: StopPointChoice) : AddStep

    data class Directions(
        val stopPoint: StopPointChoice,
        val line: LineSummary,
        val directions: DirectionsState = DirectionsState.Loading,
        val selectedDirectionRef: String? = null,
        val submitting: Boolean = false,
    ) : AddStep
}

data class AddFavoriteUiState(
    val query: String = "",
    val search: SearchState = SearchState.Idle,
    /** `null` tant que l'état des référentiels n'est pas connu. */
    val referentielEmpty: Boolean? = null,
    val stack: List<AddStep> = listOf(AddStep.Search),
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
    private val searchDebounceMillis: Long = SEARCH_DEBOUNCE_MILLIS,
) : ViewModel() {

    private val _state = MutableStateFlow(AddFavoriteUiState())
    val uiState: StateFlow<AddFavoriteUiState> = _state

    private val query = MutableStateFlow("")
    private var directionsJob: Job? = null

    private val _events = Channel<AddFavoriteEvent>(Channel.BUFFERED)
    val events: Flow<AddFavoriteEvent> = _events.receiveAsFlow()

    init {
        viewModelScope.launch {
            catalog.isEmpty.collect { empty -> _state.update { it.copy(referentielEmpty = empty) } }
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
            val groups = catalog.searchStops(text)
            if (groups.isEmpty()) SearchState.NoResults(text.trim()) else SearchState.Results(groups)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            SearchState.Error
        }
        _state.update { it.copy(search = result) }
    }

    // --- Étapes -----------------------------------------------------------------------------

    fun selectGroup(group: StopGroup) {
        viewModelScope.launch {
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
                else -> push(AddStep.StopPoints(group.name, choices))
            }
        }
    }

    fun selectStopPoint(choice: StopPointChoice) = push(AddStep.Lines(choice))

    fun selectLine(line: LineSummary) {
        val stopPoint = when (val step = _state.value.step) {
            is AddStep.Lines -> step.stopPoint
            else -> return
        }
        push(AddStep.Directions(stopPoint, line))
        directionsJob?.cancel()
        directionsJob = viewModelScope.launch {
            val proposal = directionResolver.propose(stopPoint.stopPointRef, line.lineRef)
            updateDirections { it.copy(directions = DirectionsState.Loaded(proposal)) }
        }
    }

    fun selectDirection(directionRef: String) {
        updateDirections { if (it.directions is DirectionsState.Loaded) it.copy(selectedDirectionRef = directionRef) else it }
    }

    fun confirm() {
        val step = _state.value.step as? AddStep.Directions ?: return
        val loaded = step.directions as? DirectionsState.Loaded ?: return
        val option = loaded.proposal.options.firstOrNull { it.directionRef == step.selectedDirectionRef } ?: return
        if (step.submitting) return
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
        _state.update { it.copy(stack = it.stack.dropLast(1)) }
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
    }
}
