package dev.karmakat.tbmieux.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction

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

    /** Messages et date de récupération lus dans la même transaction. */
    @Transaction
    open suspend fun readSnapshot(): AlertCacheSnapshot = AlertCacheSnapshot(getAll(), getFetch())

    /**
     * Supprime les messages dont la fin de validité est connue et atteinte (`validUntil <= now`, cohérent avec la
     * règle « actif = `validUntil > now` »). Ceux sans fin de validité sont conservés. Renvoie le nombre de lignes supprimées.
     */
    @Query("DELETE FROM alert_cache WHERE validUntil IS NOT NULL AND validUntil <= :nowMillis")
    abstract suspend fun purgeExpired(nowMillis: Long): Int
}
