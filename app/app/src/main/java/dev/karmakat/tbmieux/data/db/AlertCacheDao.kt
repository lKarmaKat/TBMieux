package dev.karmakat.tbmieux.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

/** Cache des messages du réseau : source de vérité de l'affichage des perturbations (voir specs/05). */
@Dao
abstract class AlertCacheDao {

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    protected abstract suspend fun insertAlerts(alerts: List<AlertCacheEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    protected abstract suspend fun upsertFetch(fetch: AlertFetchEntity)

    @Query("DELETE FROM alert_cache")
    protected abstract suspend fun deleteAllAlerts()

    /**
     * Remplace en une transaction **l'ensemble** des messages et la date de récupération : les lecteurs voient
     * l'ancien jeu ou le nouveau, jamais un jeu vide ni mélangé ; en cas d'erreur, l'ancien jeu reste intact.
     */
    @Transaction
    open suspend fun replaceAll(fetch: AlertFetchEntity, alerts: List<AlertCacheEntity>) {
        deleteAllAlerts()
        insertAlerts(alerts)
        upsertFetch(fetch)
    }

    @Query("SELECT * FROM alert_cache ORDER BY messageId, lineRef")
    abstract suspend fun getAll(): List<AlertCacheEntity>

    @Query("SELECT * FROM alert_fetch WHERE id = 1")
    abstract suspend fun getFetch(): AlertFetchEntity?

    /**
     * Observation : une seule requête joint la date de récupération à chaque message (aucune ligne tant qu'aucune
     * récupération n'a réussi). Room la ré-exécute après chaque transaction qui modifie l'une des deux tables : un
     * observateur ne voit donc jamais un jeu vide ni un mélange de deux récupérations.
     */
    @Query(
        """
        SELECT f.id AS fetch_id, f.fetchedAt AS fetch_fetchedAt, f.responseAt AS fetch_responseAt, a.*
        FROM alert_fetch AS f LEFT JOIN alert_cache AS a ON 1
        ORDER BY a.messageId, a.lineRef
        """,
    )
    abstract fun observeSnapshot(): Flow<List<AlertSnapshotRow>>

    /**
     * Supprime les messages dont la fin de validité est connue et atteinte (`validUntil <= now`, cohérent avec la
     * règle « actif = `validUntil > now` »). Ceux sans fin de validité sont conservés. Renvoie le nombre de lignes supprimées.
     */
    @Query("DELETE FROM alert_cache WHERE validUntil IS NOT NULL AND validUntil <= :nowMillis")
    abstract suspend fun purgeExpired(nowMillis: Long): Int
}
