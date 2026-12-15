package dev.karmakat.tbmieux.domain

import java.io.IOException
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.util.concurrent.CancellationException
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

sealed interface AlertRefreshResult {
    /** Récupération réussie ; [count] : nombre de lignes (message, ligne) écrites. */
    data class Refreshed(val count: Int) : AlertRefreshResult

    /** Pas de requête : plafond de fréquence ([RefreshAlerts.MIN_INTERVAL]) ou jeu déjà rafraîchi par un appel concurrent. */
    data object Skipped : AlertRefreshResult

    /** Échec : le dernier cache est conservé tel quel. */
    data class Failed(val failure: RefreshFailure) : AlertRefreshResult
}

/**
 * Actualise les messages du réseau :
 * - **une** requête general-message pour tout le réseau, remplacement atomique du cache ; le filtrage par lignes de
 *   favoris se fait à l'affichage ;
 * - plafond de fréquence : pas plus d'une récupération toutes les [MIN_INTERVAL] (5 min), mesurée sur la dernière
 *   récupération **réussie enregistrée en base** (valable aussi après un redémarrage de l'application) sauf `force`
 *   (geste explicite). Une récupération datée du futur (horloge reculée) ne bloque pas. Après un échec, pas de nouvelle
 *   tentative automatique avant [RETRY_AFTER_FAILURE] (sauf `force`), délai compté depuis la FIN de la requête ;
 *   même `force` respecte un plancher de [FORCE_FLOOR] entre deux requêtes ;
 * - échec (réseau, serveur ou stockage) : cache inchangé, résultat structuré, jamais d'exception (sauf annulation) ;
 * - deux appels simultanés s'exécutent l'un après l'autre ; un appel qui a attendu pendant qu'un autre réussissait ne
 *   redemande rien.
 * Indépendant de [RefreshDepartures] : son échec n'affecte pas l'actualisation ni l'affichage des passages.
 */
class RefreshAlerts(
    private val source: AlertSource,
    private val cache: AlertCache,
    private val clock: Clock,
) {
    private val lock = Mutex()
    private val generation = AtomicLong()

    @Volatile
    private var lastSuccessGeneration = 0L

    /** Fin de la dernière requête (réussie ou non) : base du plancher de 5 s et du délai après échec. */
    @Volatile
    private var lastRequestEndedAt: Instant? = null

    @Volatile
    private var lastFailureAt: Instant? = null

    suspend operator fun invoke(force: Boolean = false): AlertRefreshResult {
        val generationAtCall = generation.get()
        return lock.withLock {
            val now = clock.instant()
            if (lastSuccessGeneration > generationAtCall) return@withLock AlertRefreshResult.Skipped
            val last = try {
                cache.lastFetchedAt()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                null // lecture impossible : on tente la récupération, l'écriture dira si le stockage est en panne
            }
            // Même un geste explicite ne martèle pas l'API : plancher de 5 s entre deux requêtes.
            lastRequestEndedAt?.let { ended -> if (ended <= now && Duration.between(ended, now) < FORCE_FLOOR) return@withLock AlertRefreshResult.Skipped }
            if (!force) {
                if (last != null && last <= now && Duration.between(last, now) < MIN_INTERVAL) return@withLock purgeAndSkip(now)
                val failedAt = lastFailureAt
                if (failedAt != null && failedAt <= now && Duration.between(failedAt, now) < RETRY_AFTER_FAILURE) return@withLock AlertRefreshResult.Skipped
            }
            val batch = try {
                source.fetch()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // Le délai après échec part de la FIN de la requête (une requête de 40 s ne consomme pas le délai).
                lastRequestEndedAt = clock.instant()
                lastFailureAt = lastRequestEndedAt
                return@withLock AlertRefreshResult.Failed(classify(e))
            }
            try {
                val fetchedAt = clock.instant()
                lastRequestEndedAt = fetchedAt
                cache.replaceAll(fetchedAt, batch.responseAt, batch.alerts)
                lastSuccessGeneration = generation.incrementAndGet()
                lastFailureAt = null
                purgeQuietly(fetchedAt)
                AlertRefreshResult.Refreshed(batch.alerts.size)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                lastFailureAt = clock.instant()
                AlertRefreshResult.Failed(RefreshFailure.Storage)
            }
        }
    }

    private suspend fun purgeAndSkip(now: Instant): AlertRefreshResult {
        purgeQuietly(now)
        return AlertRefreshResult.Skipped
    }

    /** Purge des messages échus : un échec n'est pas une erreur (l'affichage filtre de toute façon sur l'horloge). */
    private suspend fun purgeQuietly(now: Instant) {
        try {
            cache.purgeExpired(now)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // Sans conséquence : les messages échus ne sont jamais affichés.
        }
    }

    private fun classify(e: Exception): RefreshFailure = when (e) {
        is AlertFetchException -> e.failure
        is IOException -> RefreshFailure.Network
        else -> RefreshFailure.Server
    }

    companion object {
        /** Plafond de fréquence : pas deux récupérations à moins de 5 min d'intervalle (hors `force`). */
        val MIN_INTERVAL: Duration = Duration.ofMinutes(5)

        /** Plancher entre deux requêtes, `force` compris. */
        val FORCE_FLOOR: Duration = Duration.ofSeconds(5)

        /** Après un échec, pas de nouvelle tentative automatique avant 30 s (hors `force`). */
        val RETRY_AFTER_FAILURE: Duration = Duration.ofSeconds(30)
    }
}
