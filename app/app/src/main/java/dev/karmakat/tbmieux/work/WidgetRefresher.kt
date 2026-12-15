package dev.karmakat.tbmieux.work

import android.util.Log
import dev.karmakat.tbmieux.domain.AlertRefreshResult
import dev.karmakat.tbmieux.domain.RefreshFailure
import dev.karmakat.tbmieux.domain.RefreshResult
import dev.karmakat.tbmieux.widget.WidgetDependencies
import dev.karmakat.tbmieux.widget.WidgetStateLoader
import java.time.Duration
import java.time.Instant
import java.util.concurrent.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext

/** Résultat d'une actualisation des widgets ; les deux sources sont indépendantes. */
data class WidgetRefreshOutcome(
    /** `null` : aucun arrêt à interroger. */
    val departures: RefreshResult?,
    /** `null` : non tentée (aucun widget). */
    val alerts: AlertRefreshResult?,
    /** Aucun widget n'est posé : rien n'a été fait et la tâche périodique est annulée. */
    val noWidgets: Boolean = false,
    /** Une exception inattendue (stockage) a empêché l'actualisation des passages. */
    val departuresCrashed: Boolean = false,
) {
    /** Tous les arrêts ont échoué : l'appelant peut réessayer plus tard (backoff). Les messages seuls ne justifient jamais un nouvel essai. */
    val shouldRetry: Boolean get() = departuresCrashed || departures?.allFailed == true
}

/**
 * Actualisation des passages et des messages pour les widgets posés (une instance partagée par l'application) :
 * 1. si aucun widget n'est posé : annule la planification (auto-guérison) et s'arrête ;
 * 2. nettoie paresseusement les configurations orphelines (favoris supprimés pour de bon, widgets retirés) ;
 * 3. appelle [dev.karmakat.tbmieux.domain.RefreshDepartures] pour les seuls arrêts des favoris des widgets et
 *    [dev.karmakat.tbmieux.domain.RefreshAlerts], indépendamment (l'échec de l'un n'affecte pas l'autre, le cache est conservé) ;
 * 4. quoi qu'il arrive (même annulé) : efface l'indicateur de chargement, redessine tous les widgets depuis le cache et
 *    programme le redessin de la prochaine bascule minutes vers heures.
 *
 * Plafond de fréquence : `force` (bouton) lève la limite de 15 s par arrêt, mais deux actualisations forcées sont
 * séparées d'au moins [FORCE_FLOOR] (au-delà, la demande retombe sur les plafonds habituels).
 */
class WidgetRefresher(
    private val deps: WidgetDependencies,
    /** Journal (message, exception) ; production : `Log.e`. Jamais de donnée de l'utilisateur dans le message. */
    private val log: (String, Throwable) -> Unit = { message, error -> Log.e(TAG, message, error) },
) {

    @Volatile
    private var lastForcedAt: Instant? = null

    suspend fun refresh(force: Boolean): WidgetRefreshOutcome {
        val effectiveForce = force && claimForce()
        try {
            val live = deps.liveWidgetIds.get()
            if (live.isEmpty()) {
                // Auto-guérison (onDisabled manqué). On ne purge PAS les configurations : une liste vide peut être transitoire
                // (restauration, démarrage) et les configurations de l'utilisateur ne doivent pas être perdues.
                deps.widgetScheduler.cancelAll()
                return WidgetRefreshOutcome(departures = null, alerts = null, noWidgets = true)
            }
            quietly { deps.widgetConfig.purgeOrphans(live) }

            var crashed = false
            // Lecture du stockage (configuration, favoris) : une panne est un échec des passages (nouvel essai), pas un plantage.
            val stops = try {
                val configured = deps.widgetConfig.all().filterKeys { it in live }.values.flatten().toSet()
                if (configured.isEmpty()) {
                    emptySet()
                } else {
                    deps.favoriteRepository.favorites.first().filter { it.id in configured && !it.obsolete }.map { it.stopPointRef }.toSet()
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                crashed = true
                log("Lecture de la configuration des widgets impossible (${e.javaClass.simpleName})", e)
                emptySet()
            }

            var departures: RefreshResult? = null
            if (stops.isNotEmpty()) {
                try {
                    departures = deps.refreshDepartures(only = stops, force = effectiveForce)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    crashed = true
                }
            }
            val alerts = try {
                deps.refreshAlerts(force = effectiveForce)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                AlertRefreshResult.Failed(RefreshFailure.Storage)
            }
            // Mémorise l'échec pour que les widgets sans cache affichent « Données indisponibles » ; un succès (même partiel) l'efface.
            if (crashed || departures?.allFailed == true) {
                quietly { deps.widgetRefreshState.markRefreshFailed(true) }
            } else if (departures != null) {
                quietly { deps.widgetRefreshState.markRefreshFailed(false) }
            }
            return WidgetRefreshOutcome(departures, alerts, departuresCrashed = crashed)
        } finally {
            withContext(NonCancellable) { finish() }
        }
    }

    /** Redessin depuis le cache sans réseau (travail de bascule) ; programme ensuite la bascule suivante. */
    suspend fun redraw() {
        withContext(NonCancellable) { finish(clearIndicator = false) }
    }

    private suspend fun finish(clearIndicator: Boolean = true) {
        if (clearIndicator) quietly { deps.widgetRefreshState.clear() }
        quietly { deps.widgetUpdater.updateAll() }
        quietly {
            val delay = WidgetStateLoader(deps).nextRedrawDelay()
            if (delay != null) deps.widgetScheduler.scheduleRedraw(delay) else deps.widgetScheduler.cancelRedraw()
        }
    }

    @Synchronized
    private fun claimForce(): Boolean {
        val now = deps.clock.instant()
        val last = lastForcedAt
        if (last != null && last <= now && Duration.between(last, now) < FORCE_FLOOR) return false
        lastForcedAt = now
        return true
    }

    /** Une panne annexe (stockage, planification) ne doit pas faire échouer l'actualisation ; l'annulation, elle, se propage. */
    private suspend fun quietly(block: suspend () -> Unit) {
        try {
            block()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
        }
    }

    companion object {
        private const val TAG = "WidgetRefresher"

        /** Deux actualisations forcées (bouton) sont séparées d'au moins 10 s. */
        val FORCE_FLOOR: Duration = Duration.ofSeconds(10)
    }
}
