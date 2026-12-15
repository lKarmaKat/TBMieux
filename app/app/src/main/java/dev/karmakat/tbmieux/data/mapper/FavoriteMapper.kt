package dev.karmakat.tbmieux.data.mapper

import dev.karmakat.tbmieux.data.db.FavoriteEntity
import dev.karmakat.tbmieux.domain.Favorite
import dev.karmakat.tbmieux.domain.NewFavorite
import java.time.Instant

fun FavoriteEntity.toDomain() = Favorite(
    id = id,
    stopPointRef = stopPointRef,
    lineRef = lineRef,
    directionRef = directionRef,
    stopName = stopName,
    lineCode = lineCode,
    directionLabel = directionLabel,
    position = position,
    createdAt = Instant.ofEpochMilli(createdAt),
    obsolete = obsolete,
)

fun Favorite.toEntity() = FavoriteEntity(
    id = id,
    stopPointRef = stopPointRef,
    lineRef = lineRef,
    directionRef = directionRef,
    stopName = stopName,
    lineCode = lineCode,
    directionLabel = directionLabel,
    position = position,
    createdAt = createdAt.toEpochMilli(),
    obsolete = obsolete,
)

fun NewFavorite.toEntity(createdAt: Instant) = FavoriteEntity(
    stopPointRef = stopPointRef,
    lineRef = lineRef,
    directionRef = directionRef,
    stopName = stopName,
    lineCode = lineCode,
    directionLabel = directionLabel,
    position = 0, // recalculée par le DAO (fin de liste)
    createdAt = createdAt.toEpochMilli(),
)
