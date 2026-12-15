package dev.karmakat.tbmieux.data.repository

import dev.karmakat.tbmieux.data.db.DepartureCacheDao
import dev.karmakat.tbmieux.data.mapper.toDomain
import dev.karmakat.tbmieux.data.mapper.toEntities
import dev.karmakat.tbmieux.data.db.StopFetchEntity
import dev.karmakat.tbmieux.domain.Departure
import dev.karmakat.tbmieux.domain.DepartureCache
import dev.karmakat.tbmieux.domain.StopDepartures
import java.time.Instant
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/** Cache des passages stocké dans Room. */
class RoomDepartureCache(private val dao: DepartureCacheDao) : DepartureCache {

    override fun observe(stopPointRefs: Collection<String>): Flow<List<StopDepartures>> =
        dao.observeStops(stopPointRefs.distinct()).map { rows -> rows.map { it.toDomain() } }

    override suspend fun replaceStop(stopPointRef: String, responseAt: Instant?, fetchedAt: Instant, departures: List<Departure>) {
        dao.replaceStop(
            StopFetchEntity(stopPointRef, responseAt?.toEpochMilli(), fetchedAt.toEpochMilli()),
            departures.toEntities(stopPointRef),
        )
    }

    override suspend fun purgeExpired(before: Instant) = dao.purgeExpired(before.toEpochMilli())

    override suspend fun retainStops(stopPointRefs: Collection<String>) = dao.retainStops(stopPointRefs.distinct())
}
