package dev.karmakat.tbmieux.ui.trips

import dev.karmakat.tbmieux.domain.Trip
import dev.karmakat.tbmieux.domain.TripRepository
import dev.karmakat.tbmieux.domain.validateTrip
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map

/** Dépôt de trajets en mémoire pour les tests des modèles de vue (la persistance réelle est testée avec Room). */
class FakeTripRepository(initial: List<Trip> = emptyList()) : TripRepository {
    private val state = MutableStateFlow(initial.mapIndexed { i, t -> t.copy(position = i) })
    var failSave = false
    var failReorder = false
    var failGet = false
    var failDelete = false
    var deleteCalls = 0
    val saved = mutableListOf<Trip>()
    override val trips: Flow<List<Trip>> = state.map { it }

    override suspend fun get(id: Long): Trip? {
        if (failGet) throw IllegalStateException("échec simulé")
        return state.value.firstOrNull { it.id == id }
    }

    override suspend fun save(trip: Trip): Long? {
        if (failSave) throw IllegalStateException("échec simulé")
        require(validateTrip(trip).isEmpty())
        saved += trip
        val current = state.value
        if (trip.id == 0L) {
            val id = (current.maxOfOrNull { it.id } ?: 0L) + 1
            state.value = current + trip.copy(id = id, position = current.size)
            return id
        }
        if (current.none { it.id == trip.id }) return null
        state.value = current.map { if (it.id == trip.id) trip.copy(position = it.position) else it }
        return trip.id
    }

    override suspend fun delete(id: Long): Trip? {
        if (failDelete) throw IllegalStateException("échec simulé")
        deleteCalls++
        val removed = state.value.firstOrNull { it.id == id } ?: return null
        state.value = state.value.filter { it.id != id }.mapIndexed { i, t -> t.copy(position = i) }
        return removed
    }

    override suspend fun reorder(orderedIds: List<Long>) {
        if (failReorder) throw IllegalStateException("échec simulé")
        val byId = state.value.associateBy { it.id }
        val ordered = orderedIds.mapNotNull { byId[it] } + state.value.filter { it.id !in orderedIds }
        state.value = ordered.mapIndexed { i, t -> t.copy(position = i) }
    }
}
