package dev.karmakat.tbmieux.data.repository

import dev.karmakat.tbmieux.data.db.WidgetConfigDao
import dev.karmakat.tbmieux.domain.WidgetConfigRepository
import kotlinx.coroutines.flow.Flow

class RoomWidgetConfigRepository(private val dao: WidgetConfigDao) : WidgetConfigRepository {
    override suspend fun favoriteIds(appWidgetId: Int): List<Long> = dao.getFavoriteIds(appWidgetId)

    override fun observe(appWidgetId: Int): Flow<List<Long>> = dao.observeFavoriteIds(appWidgetId)

    override suspend fun setFavorites(appWidgetId: Int, favoriteIds: List<Long>): List<Long> = dao.setFavorites(appWidgetId, favoriteIds)

    override suspend fun delete(appWidgetId: Int) = dao.deleteWidget(appWidgetId)

    override suspend fun configuredWidgetIds(): List<Int> = dao.configuredWidgetIds()

    override fun observeConfiguredWidgetIds(): Flow<List<Int>> = dao.observeConfiguredWidgetIds()

    override suspend fun all(): Map<Int, List<Long>> =
        dao.getAll().groupBy({ it.appWidgetId }, { it.favoriteId })

    override suspend fun purgeOrphans(liveWidgetIds: Collection<Int>): Int = dao.purgeOrphans(liveWidgetIds.toList())
}
