package dev.karmakat.tbmieux.data.repository

import dev.karmakat.tbmieux.data.db.TripDao
import dev.karmakat.tbmieux.data.mapper.toDomain
import dev.karmakat.tbmieux.data.mapper.toEntity
import dev.karmakat.tbmieux.domain.Trip
import dev.karmakat.tbmieux.domain.TripRepository
import dev.karmakat.tbmieux.domain.normalized
import dev.karmakat.tbmieux.domain.validateTrip
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/** Trajets stockés dans Room (les DAO suspendus sont sûrs hors du thread principal). */
class RoomTripRepository(private val dao: TripDao) : TripRepository {

    override val trips: Flow<List<Trip>> = dao.observeAll().map { list -> list.map { it.toDomain() } }

    override suspend fun get(id: Long): Trip? = dao.getById(id)?.toDomain()

    override suspend fun save(trip: Trip): Long? {
        val errors = validateTrip(trip)
        require(errors.isEmpty()) { "Trajet invalide : $errors" }
        val clean = trip.normalized()
        return dao.save(clean.toEntity(), clean.itineraries.map { itinerary -> itinerary.steps.map { it.toEntity() } })
    }

    override suspend fun delete(id: Long): Trip? = dao.delete(id)?.toDomain()

    override suspend fun reorder(orderedIds: List<Long>) = dao.reorder(orderedIds)
}
