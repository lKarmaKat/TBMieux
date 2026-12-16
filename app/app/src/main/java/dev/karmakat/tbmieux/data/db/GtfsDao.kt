package dev.karmakat.tbmieux.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

/** Terminus d'un couple ligne + sens (sans le blob du tracé). */
data class GtfsHeadsignRow(val lineRef: String, val directionRef: String, val headsign: String)

@Dao
abstract class GtfsDao {

    @Insert
    protected abstract suspend fun insertRoutes(routes: List<GtfsRouteEntity>)

    @Insert
    protected abstract suspend fun insertStops(stops: List<GtfsStopEntity>)

    @Insert
    protected abstract suspend fun insertShapes(shapes: List<GtfsLineShapeEntity>)

    @Query("DELETE FROM gtfs_route")
    protected abstract suspend fun deleteRoutes()

    @Query("DELETE FROM gtfs_stop")
    protected abstract suspend fun deleteStops()

    @Query("DELETE FROM gtfs_line_shape")
    protected abstract suspend fun deleteShapes()

    /**
     * Remplace les trois tables dans UNE transaction : en cas d'erreur l'ancien contenu reste intact, et les lecteurs ne voient
     * jamais un état intermédiaire.
     */
    @Transaction
    open suspend fun replaceAll(routes: List<GtfsRouteEntity>, stops: List<GtfsStopEntity>, shapes: List<GtfsLineShapeEntity>) {
        deleteShapes()
        deleteStops()
        deleteRoutes()
        insertRoutes(routes)
        // SQLite limite le nombre de variables par requête : l'insertion groupée de Room les découpe déjà, on garde des lots raisonnables.
        stops.chunked(1_000).forEach { insertStops(it) }
        shapes.chunked(200).forEach { insertShapes(it) }
    }

    @Query("SELECT COUNT(*) FROM gtfs_route")
    abstract suspend fun countRoutes(): Int

    @Query("SELECT COUNT(*) FROM gtfs_stop WHERE locationType = 0")
    abstract suspend fun countQuays(): Int

    @Query("SELECT COUNT(*) FROM gtfs_line_shape WHERE pointCount >= 2")
    abstract suspend fun countTracedShapes(): Int

    @Query("SELECT * FROM gtfs_route")
    abstract suspend fun allRoutes(): List<GtfsRouteEntity>

    /** Réémis à chaque remplacement : les écrans qui affichent des couleurs suivent le GTFS. */
    @Query("SELECT * FROM gtfs_route")
    abstract fun observeRoutes(): Flow<List<GtfsRouteEntity>>

    @Query("SELECT * FROM gtfs_line_shape WHERE lineRef = :lineRef AND directionRef = :directionRef")
    abstract suspend fun shape(lineRef: String, directionRef: String): GtfsLineShapeEntity?

    @Query("SELECT lineRef, directionRef, headsign FROM gtfs_line_shape WHERE headsign IS NOT NULL")
    abstract suspend fun headsigns(): List<GtfsHeadsignRow>

    @Query("SELECT * FROM gtfs_stop WHERE stopRef IN (:refs)")
    abstract suspend fun stops(refs: List<String>): List<GtfsStopEntity>
}
