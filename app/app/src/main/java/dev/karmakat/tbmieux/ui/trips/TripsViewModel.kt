package dev.karmakat.tbmieux.ui.trips

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.karmakat.tbmieux.domain.Trip
import dev.karmakat.tbmieux.domain.TripRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

data class TripsUiState(
    val loading: Boolean = true,
    val trips: List<Trip> = emptyList(),
    /** Lecture de la base en échec : message à la place de la liste. */
    val failed: Boolean = false,
    /** Le dernier déplacement n'a pas pu être enregistré (l'ordre affiché est resté celui de la base). */
    val moveFailed: Boolean = false,
)

/** Écran « Mes trajets » : liste dans l'ordre fixe, réordonnée par Monter / Descendre. */
class TripsViewModel(private val repository: TripRepository) : ViewModel() {

    private val moveFailed = MutableStateFlow(false)

    /** Un seul déplacement à la fois : chacun part de l'ordre à jour en base, jamais d'un état affiché périmé. */
    private val moveLock = Mutex()

    val uiState: StateFlow<TripsUiState> = combine(repository.trips, moveFailed) { trips, failed ->
        TripsUiState(loading = false, trips = trips, moveFailed = failed)
    }
        .catch { e ->
            if (e is CancellationException) throw e
            emit(TripsUiState(loading = false, failed = true))
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), TripsUiState())

    /** Déplace le trajet [id] de [delta] rang (-1 = monter, +1 = descendre) ; sans effet aux extrémités. Un échec est signalé par [TripsUiState.moveFailed]. */
    fun move(id: Long, delta: Int) {
        viewModelScope.launch {
            moveLock.withLock {
                try {
                    val ids = repository.trips.first().map { it.id }.toMutableList()
                    val from = ids.indexOf(id)
                    val to = from + delta
                    if (from < 0 || to !in ids.indices) return@withLock
                    ids.add(to, ids.removeAt(from))
                    repository.reorder(ids)
                    moveFailed.value = false
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    moveFailed.value = true
                }
            }
        }
    }
}
