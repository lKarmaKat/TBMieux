package dev.karmakat.tbmieux.widget

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.karmakat.tbmieux.domain.Favorite
import dev.karmakat.tbmieux.domain.FavoriteRepository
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
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.launch

data class WidgetConfigUiState(
    /** Faux dès que la liste des favoris a été lue une première fois. */
    val loading: Boolean = true,
    val favorites: List<Favorite> = emptyList(),
    /** Favori choisi (S5 : un seul ; le modèle de données accepte déjà plusieurs favoris par widget, S6). */
    val selectedId: Long? = null,
    val saving: Boolean = false,
    /** L'enregistrement a échoué : le widget n'est pas modifié, l'utilisateur peut réessayer. */
    val error: Boolean = false,
) {
    val noFavorites: Boolean get() = !loading && favorites.isEmpty()
    val canConfirm: Boolean get() = selectedId != null && !saving && favorites.any { it.id == selectedId }
}

sealed interface WidgetConfigEvent {
    /** Configuration enregistrée et widget redessiné : l'activité peut répondre `RESULT_OK` et se fermer. */
    data object Saved : WidgetConfigEvent
}

/**
 * Configuration d'un widget (pose ou reconfiguration). Un seul favori en S5.
 * @param preselectedFavoriteId favori d'où vient l'action « Ajouter un widget » (S6), sinon `null`.
 * @param afterSave appelé après l'enregistrement (redessin du widget, planification) ; son échec n'annule pas la configuration.
 */
class WidgetConfigViewModel(
    private val appWidgetId: Int,
    private val favorites: FavoriteRepository,
    private val widgetConfig: WidgetConfigRepository,
    private val preselectedFavoriteId: Long? = null,
    private val afterSave: suspend () -> Unit = {},
) : ViewModel() {

    private data class Local(val selectedId: Long? = null, val saving: Boolean = false, val error: Boolean = false, val initialised: Boolean = false)

    private val local = MutableStateFlow(Local())
    private val _events = Channel<WidgetConfigEvent>(Channel.BUFFERED)
    val events: Flow<WidgetConfigEvent> = _events.receiveAsFlow()

    init {
        viewModelScope.launch {
            // Reconfiguration : le favori actuel du widget ; sinon la présélection éventuelle ; sinon aucun choix.
            val current = try {
                widgetConfig.favoriteIds(appWidgetId).firstOrNull()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            }
            local.value = local.value.copy(selectedId = local.value.selectedId ?: current ?: preselectedFavoriteId, initialised = true)
        }
    }

    val uiState: StateFlow<WidgetConfigUiState> = combine(favorites.favorites, local) { list, state ->
        WidgetConfigUiState(
            loading = !state.initialised,
            favorites = list,
            // Un favori supprimé pendant la configuration ne reste pas sélectionné.
            selectedId = state.selectedId?.takeIf { id -> list.any { it.id == id } },
            saving = state.saving,
            error = state.error,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), WidgetConfigUiState())

    fun select(favoriteId: Long) {
        local.value = local.value.copy(selectedId = favoriteId, error = false)
    }

    fun confirm() {
        val state = uiState.value
        val selected = state.selectedId ?: return
        if (state.saving) return
        local.value = local.value.copy(saving = true, error = false)
        viewModelScope.launch {
            try {
                val saved = widgetConfig.setFavorites(appWidgetId, listOf(selected))
                if (saved.isEmpty()) {
                    // Le favori a disparu entre le choix et l'enregistrement.
                    local.value = local.value.copy(saving = false, error = true)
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
                local.value = local.value.copy(saving = false)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                local.value = local.value.copy(saving = false, error = true)
            }
        }
    }
}
