package dev.karmakat.tbmieux.ui.trips

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.karmakat.tbmieux.domain.Trip
import dev.karmakat.tbmieux.domain.TripRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class TripsUiState(
    val loading: Boolean = true,
    val trips: List<Trip> = emptyList(),
    /** Lecture de la base en échec : message à la place de la liste. */
    val failed: Boolean = false,
)

/** Écran « Mes trajets » : liste dans l'ordre fixe, réordonnée par Monter / Descendre. */
class TripsViewModel(private val repository: TripRepository) : ViewModel() {

    val uiState: StateFlow<TripsUiState> = repository.trips
        .map { TripsUiState(loading = false, trips = it) }
        .catch { e ->
            if (e is CancellationException) throw e
            emit(TripsUiState(loading = false, failed = true))
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), TripsUiState())

    /** Déplace le trajet [id] de [delta] rang (-1 = monter, +1 = descendre) ; sans effet aux extrémités. */
    fun move(id: Long, delta: Int) {
        viewModelScope.launch {
            val ids = uiState.value.trips.map { it.id }.toMutableList()
            val from = ids.indexOf(id)
            val to = from + delta
            if (from < 0 || to !in ids.indices) return@launch
            ids.add(to, ids.removeAt(from))
            try {
                repository.reorder(ids)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // L'ordre en base n'a pas changé : le flux de la liste reste juste, rien à défaire.
            }
        }
    }
}
