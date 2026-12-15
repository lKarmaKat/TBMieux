package dev.karmakat.tbmieux.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

/** Cache des passages : source de vérité unique de l'affichage (voir specs/05). */
@Dao
abstract class DepartureCacheDao {

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    protected abstract suspend fun insertDepartures(departures: List<DepartureCacheEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    protected abstract suspend fun upsertFetch(fetch: StopFetchEntity)

    @Query("DELETE FROM departure_cache WHERE stopPointRef = :stopPointRef")
    protected abstract suspend fun deleteDeparturesOfStop(stopPointRef: String)

    /**
     * Remplace en une transaction le jeu de passages d'un arrêt et sa date d'actualisation : les lecteurs
     * voient l'ancien jeu ou le nouveau, jamais un mélange ni un arrêt vide intermédiaire.
     */
    @Transaction
    open suspend fun replaceStop(fetch: StopFetchEntity, departures: List<DepartureCacheEntity>) {
        require(departures.all { it.stopPointRef == fetch.stopPointRef }) { "passages d'un autre arrêt" }
        deleteDeparturesOfStop(fetch.stopPointRef)
        insertDepartures(departures)
        upsertFetch(fetch)
    }

    /** Arrêts actualisés (avec leurs passages) parmi [stopPointRefs] ; réémis à chaque écriture du cache. */
    @Transaction
    @Query("SELECT * FROM stop_fetch WHERE stopPointRef IN (:stopPointRefs) ORDER BY stopPointRef")
    abstract fun observeStops(stopPointRefs: List<String>): Flow<List<StopFetchWithDepartures>>

    @Query("SELECT * FROM departure_cache ORDER BY stopPointRef, lineRef, directionRef, journeyRef")
    abstract suspend fun getAllDepartures(): List<DepartureCacheEntity>

    @Query("SELECT * FROM stop_fetch ORDER BY stopPointRef")
    abstract suspend fun getAllFetches(): List<StopFetchEntity>

    /** Supprime les passages dont l'heure (prévue, sinon théorique) est antérieure à [thresholdMillis]. */
    @Query("DELETE FROM departure_cache WHERE COALESCE(expectedAt, aimedAt) IS NULL OR COALESCE(expectedAt, aimedAt) < :thresholdMillis")
    abstract suspend fun purgeExpired(thresholdMillis: Long)

    @Query("DELETE FROM departure_cache WHERE stopPointRef NOT IN (:stopPointRefs)")
    protected abstract suspend fun deleteDeparturesNotIn(stopPointRefs: List<String>)

    @Query("DELETE FROM stop_fetch WHERE stopPointRef NOT IN (:stopPointRefs)")
    protected abstract suspend fun deleteFetchesNotIn(stopPointRefs: List<String>)

    /** Ne garde que les données des arrêts donnés (les arrêts qui ne sont plus favoris disparaissent). */
    @Transaction
    open suspend fun retainStops(stopPointRefs: List<String>) {
        deleteDeparturesNotIn(stopPointRefs)
        deleteFetchesNotIn(stopPointRefs)
    }
}
