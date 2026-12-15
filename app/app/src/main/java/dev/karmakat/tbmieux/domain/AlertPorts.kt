package dev.karmakat.tbmieux.domain

import java.time.Instant
import kotlinx.coroutines.flow.Flow

/** Source des messages du réseau (general-message) ; peut lever une exception en cas d'erreur réseau. */
fun interface AlertSource {
    suspend fun fetch(): AlertBatch
}

/** Erreur de récupération déjà classée ; la source la lève à la place de l'erreur brute. */
class AlertFetchException(val failure: RefreshFailure, message: String, cause: Throwable? = null) : Exception(message, cause)

/** Contenu du cache des messages : tous les messages du réseau (actifs ou non, l'horloge décide à l'affichage). */
data class AlertCacheState(
    val alerts: List<Alert>,
    /** Instant (horloge de l'appareil) de la dernière récupération réussie ; `null` : aucune à ce jour. */
    val fetchedAt: Instant?,
    /** `ResponseTimestamp` de cette récupération. */
    val responseAt: Instant?,
)

/** Cache des messages : l'application lit ici, seul [RefreshAlerts] écrit. */
interface AlertCache {
    /** Réémis à chaque écriture, toujours en instantané cohérent (messages et date de la même récupération). */
    fun observe(): Flow<AlertCacheState>

    /** Remplace atomiquement **tout** le jeu de messages et la date de récupération. */
    suspend fun replaceAll(fetchedAt: Instant, responseAt: Instant?, alerts: List<Alert>)

    /** Supprime les messages dont la fin de validité est atteinte (`validUntil <= now`) ; renvoie le nombre supprimé. */
    suspend fun purgeExpired(now: Instant): Int

    /** Dernière récupération réussie, `null` si aucune. */
    suspend fun lastFetchedAt(): Instant?
}
