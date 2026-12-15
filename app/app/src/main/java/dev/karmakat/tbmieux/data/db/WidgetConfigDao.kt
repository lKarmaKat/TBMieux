package dev.karmakat.tbmieux.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

/** Configuration des widgets : liste ordonnée de favoris par `appWidgetId`. */
@Dao
abstract class WidgetConfigDao {

    @Query("SELECT favoriteId FROM widget_config WHERE appWidgetId = :appWidgetId ORDER BY position, favoriteId")
    abstract suspend fun getFavoriteIds(appWidgetId: Int): List<Long>

    @Query("SELECT favoriteId FROM widget_config WHERE appWidgetId = :appWidgetId ORDER BY position, favoriteId")
    abstract fun observeFavoriteIds(appWidgetId: Int): Flow<List<Long>>

    @Query("SELECT * FROM widget_config ORDER BY appWidgetId, position, favoriteId")
    abstract suspend fun getAll(): List<WidgetConfigEntity>

    @Query("SELECT DISTINCT appWidgetId FROM widget_config ORDER BY appWidgetId")
    abstract suspend fun configuredWidgetIds(): List<Int>

    @Query("SELECT DISTINCT appWidgetId FROM widget_config ORDER BY appWidgetId")
    abstract fun observeConfiguredWidgetIds(): Flow<List<Int>>

    @Query("DELETE FROM widget_config WHERE appWidgetId = :appWidgetId")
    abstract suspend fun deleteWidget(appWidgetId: Int)

    @Query("SELECT id FROM favorite WHERE id IN (:ids)")
    protected abstract suspend fun existingFavoriteIds(ids: List<Long>): List<Long>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    protected abstract suspend fun insertAll(rows: List<WidgetConfigEntity>)

    /**
     * Remplace **atomiquement** la liste du widget : doublons et favoris inexistants ignorés, l'ordre donné est conservé
     * (positions 0..n-1). Une liste vide efface la configuration. Renvoie les identifiants réellement enregistrés.
     */
    @Transaction
    open suspend fun setFavorites(appWidgetId: Int, favoriteIds: List<Long>): List<Long> {
        val distinct = favoriteIds.distinct()
        val existing = if (distinct.isEmpty()) emptySet() else existingFavoriteIds(distinct).toSet()
        val kept = distinct.filter { it in existing }
        deleteWidget(appWidgetId)
        insertAll(kept.mapIndexed { index, id -> WidgetConfigEntity(appWidgetId, id, index) })
        return kept
    }

    /** Supprime les lignes dont le favori n'existe plus ; renvoie leur nombre. */
    @Query("DELETE FROM widget_config WHERE favoriteId NOT IN (SELECT id FROM favorite)")
    abstract suspend fun purgeMissingFavorites(): Int

    /** Supprime la configuration des widgets qui ne figurent pas dans [liveWidgetIds] ; renvoie le nombre de lignes. */
    @Query("DELETE FROM widget_config WHERE appWidgetId NOT IN (:liveWidgetIds)")
    abstract suspend fun purgeUnknownWidgets(liveWidgetIds: List<Int>): Int

    /** Nettoyage paresseux des orphelins (favoris disparus, widgets retirés) : une seule transaction. */
    @Transaction
    open suspend fun purgeOrphans(liveWidgetIds: List<Int>): Int = purgeMissingFavorites() + purgeUnknownWidgets(liveWidgetIds)
}
