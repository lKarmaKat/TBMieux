package dev.karmakat.tbmieux.widget

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.karmakat.tbmieux.domain.Favorite
import dev.karmakat.tbmieux.domain.FavoriteRepository
import dev.karmakat.tbmieux.domain.MAX_WIDGET_FAVORITES
import dev.karmakat.tbmieux.domain.WidgetConfigRepository
import java.util.concurrent.CancellationException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.launch

data class WidgetConfigUiState(
    /** Faux dès que la liste des favoris a été lue une première fois. */
    val loading: Boolean = true,
    val favorites: List<Favorite> = emptyList(),
    /** Favoris choisis, dans l'ordre d'affichage du widget (ceux qui existent encore). */
    val selectedIds: List<Long> = emptyList(),
    val saving: Boolean = false,
    /** L'enregistrement a échoué : le widget n'est pas modifié, l'utilisateur peut réessayer. */
    val error: Boolean = false,
    /** Un choix au-delà de [MAX_WIDGET_FAVORITES] vient d'être refusé : message explicatif affiché. */
    val limitReached: Boolean = false,
) {
    val noFavorites: Boolean get() = !loading && favorites.isEmpty()

    /** Favoris cochés, dans l'ordre du widget. */
    val selected: List<Favorite> get() = selectedIds.mapNotNull { id -> favorites.firstOrNull { it.id == id } }

    /** Favoris non cochés, dans l'ordre de la liste des favoris. */
    val others: List<Favorite> get() = favorites.filter { it.id !in selectedIds }

    val canConfirm: Boolean get() = selectedIds.isNotEmpty() && !saving
}

sealed interface WidgetConfigEvent {
    /** Configuration enregistrée et widget redessiné : l'activité peut répondre `RESULT_OK` et se fermer. */
    data object Saved : WidgetConfigEvent
}

/**
 * Configuration d'un widget (pose ou reconfiguration) : plusieurs favoris (au plus [MAX_WIDGET_FAVORITES]), ordre modifiable.
 * @param preselection favori d'où vient l'action « Ajouter un widget » ; interrogé seulement pour un widget sans configuration
 *   (pose), jamais pour une reconfiguration (le choix actuel prime).
 * @param afterSave appelé après l'enregistrement (redessin du widget, planification) ; son échec n'annule pas la configuration.
 */
class WidgetConfigViewModel(
    private val appWidgetId: Int,
    private val favorites: FavoriteRepository,
    private val widgetConfig: WidgetConfigRepository,
    private val preselection: suspend () -> Long? = { null },
    private val afterSave: suspend () -> Unit = {},
) : ViewModel() {

    private data class Local(
        val selection: List<Long> = emptyList(),
        val saving: Boolean = false,
        val error: Boolean = false,
        val limitReached: Boolean = false,
        val initialised: Boolean = false,
    )

    private val local = MutableStateFlow(Local())
    private val _events = Channel<WidgetConfigEvent>(Channel.BUFFERED)
    val events: Flow<WidgetConfigEvent> = _events.receiveAsFlow()

    init {
        viewModelScope.launch {
            // Reconfiguration : les favoris actuels du widget ; sinon la présélection éventuelle ; sinon aucun choix.
            val current = try {
                widgetConfig.favoriteIds(appWidgetId).take(MAX_WIDGET_FAVORITES)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                emptyList()
            }
            val initial = current.ifEmpty {
                try {
                    listOfNotNull(preselection())
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    emptyList()
                }
            }
            local.update { it.copy(selection = it.selection.ifEmpty { initial }, initialised = true) }
        }
    }

    val uiState: StateFlow<WidgetConfigUiState> = combine(favorites.favorites, local) { list, state ->
        val existing = list.map { it.id }.toSet()
        WidgetConfigUiState(
            loading = !state.initialised,
            favorites = list,
            // Un favori supprimé pendant la configuration ne reste pas sélectionné.
            selectedIds = state.selection.filter { it in existing },
            saving = state.saving,
            error = state.error,
            limitReached = state.limitReached,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), WidgetConfigUiState())

    /** Coche ou décoche un favori : coché, il s'ajoute à la fin de l'ordre ; au-delà de la limite, refus avec message. */
    fun toggle(favoriteId: Long) {
        local.update { state ->
            when {
                favoriteId in state.selection ->
                    state.copy(selection = state.selection - favoriteId, error = false, limitReached = false)
                state.selection.size >= MAX_WIDGET_FAVORITES -> state.copy(limitReached = true)
                else -> state.copy(selection = state.selection + favoriteId, error = false, limitReached = false)
            }
        }
    }

    /** Monte (`delta` = -1) ou descend (+1) un favori coché dans l'ordre d'affichage ; sans effet aux extrémités. */
    fun move(favoriteId: Long, delta: Int) {
        local.update { state ->
            val from = state.selection.indexOf(favoriteId)
            val to = from + delta
            if (from < 0 || to !in state.selection.indices) {
                state
            } else {
                val moved = state.selection.toMutableList().apply { add(to, removeAt(from)) }
                state.copy(selection = moved, error = false)
            }
        }
    }

    fun confirm() {
        val state = uiState.value
        if (state.selectedIds.isEmpty() || state.saving) return
        local.update { it.copy(saving = true, error = false) }
        viewModelScope.launch {
            try {
                val saved = widgetConfig.setFavorites(appWidgetId, state.selectedIds)
                if (saved.isEmpty()) {
                    // Tous les favoris ont disparu entre le choix et l'enregistrement.
                    local.update { it.copy(saving = false, error = true) }
                    return@launch
                }
                try {
                    afterSave()
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    // Le redessin/la planification est rattrapé par onUpdate et la périodique : la configuration, elle, est enregistrée.
                }
                _events.send(WidgetConfigEvent.Saved)
                local.update { it.copy(saving = false) }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                local.update { it.copy(saving = false, error = true) }
            }
        }
    }
}
