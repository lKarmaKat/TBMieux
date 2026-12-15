package dev.karmakat.tbmieux.data.repository

import dev.karmakat.tbmieux.data.db.AlertFetchEntity
import dev.karmakat.tbmieux.data.db.TbmDatabase
import dev.karmakat.tbmieux.data.mapper.toDomain
import dev.karmakat.tbmieux.data.mapper.toEntities
import dev.karmakat.tbmieux.domain.Alert
import dev.karmakat.tbmieux.domain.AlertCache
import dev.karmakat.tbmieux.domain.AlertCacheState
import java.time.Instant
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

/**
 * Cache des perturbations stocké dans Room. L'observation est une requête unique
 * ([dev.karmakat.tbmieux.data.db.AlertCacheDao.observeSnapshot]) et l'écriture une transaction : un observateur ne voit
 * jamais un jeu vide ni mélangé entre deux récupérations.
 */
class RoomAlertCache(database: TbmDatabase) : AlertCache {
    private val dao = database.alertCacheDao()

    override fun observe(): Flow<AlertCacheState> = dao.observeSnapshot()
        .map { rows ->
            val fetch = rows.firstOrNull()?.fetch
            AlertCacheState(
                alerts = rows.mapNotNull { it.alert?.toDomain() },
                fetchedAt = fetch?.fetchedAt?.let(Instant::ofEpochMilli),
                responseAt = fetch?.responseAt?.let(Instant::ofEpochMilli),
            )
        }
        .distinctUntilChanged()

    override suspend fun replaceAll(fetchedAt: Instant, responseAt: Instant?, alerts: List<Alert>) {
        dao.replaceAll(
            AlertFetchEntity(fetchedAt = fetchedAt.toEpochMilli(), responseAt = responseAt?.toEpochMilli()),
            alerts.toEntities(fetchedAt),
        )
    }

    override suspend fun purgeExpired(now: Instant): Int = dao.purgeExpired(now.toEpochMilli())

    override suspend fun lastFetchedAt(): Instant? = dao.getFetch()?.fetchedAt?.let(Instant::ofEpochMilli)
}
