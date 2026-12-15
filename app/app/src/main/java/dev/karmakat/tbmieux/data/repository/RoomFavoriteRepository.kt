package dev.karmakat.tbmieux.data.repository

import dev.karmakat.tbmieux.data.db.FavoriteDao
import dev.karmakat.tbmieux.data.mapper.toDomain
import dev.karmakat.tbmieux.data.mapper.toEntity
import dev.karmakat.tbmieux.domain.AddFavoriteResult
import dev.karmakat.tbmieux.domain.Favorite
import dev.karmakat.tbmieux.domain.FavoriteRepository
import dev.karmakat.tbmieux.domain.NewFavorite
import java.time.Clock
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/** Favoris stockés dans Room. */
class RoomFavoriteRepository(
    private val dao: FavoriteDao,
    private val clock: Clock = Clock.systemUTC(),
) : FavoriteRepository {

    override val favorites: Flow<List<Favorite>> = dao.observeAll().map { list -> list.map { it.toDomain() } }

    override suspend fun add(newFavorite: NewFavorite): AddFavoriteResult =
        dao.insertIfAbsent(newFavorite.toEntity(clock.instant()))

    override suspend fun remove(id: Long): Favorite? = dao.delete(id)?.toDomain()

    override suspend fun restore(favorite: Favorite): AddFavoriteResult = dao.restore(favorite.toEntity())

    override suspend fun reorder(orderedIds: List<Long>) = dao.reorder(orderedIds)
}
