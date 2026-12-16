package dev.karmakat.tbmieux.work

import android.util.Log
import dev.karmakat.tbmieux.domain.AlertRefreshResult
import dev.karmakat.tbmieux.domain.RefreshFailure
import dev.karmakat.tbmieux.domain.RefreshResult
import dev.karmakat.tbmieux.domain.isActive
import dev.karmakat.tbmieux.domain.nextRangeBoundary
import dev.karmakat.tbmieux.widget.WidgetDependencies
import dev.karmakat.tbmieux.widget.WidgetRunInfo
import dev.karmakat.tbmieux.widget.WidgetStateLoader
import java.time.Duration
import java.time.Instant
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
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
    /** Tous les trajets actifs ont échoué (réseau, serveur) : nouvel essai possible, anciens résultats conservés. */
    val tripsFailed: Boolean = false,
) {
    /** Tous les arrêts ont échoué : l'appelant peut réessayer plus tard (backoff). Les messages seuls ne justifient jamais un nouvel essai. */
    val shouldRetry: Boolean get() = departuresCrashed || departures?.allFailed == true || tripsFailed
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
    private val forcedBudget: Duration = FORCED_BUDGET,
    private val backgroundBudget: Duration = BACKGROUND_BUDGET,
) {

    @Volatile
    private var lastForcedAt: Instant? = null

    suspend fun refresh(force: Boolean): WidgetRefreshOutcome {
        val effectiveForce = force && claimForce()
        try {
            val live = deps.liveWidgetIds.get()
            val tripLive = deps.tripWidget?.liveTripWidgetIds?.get().orEmpty()
            if (live.isEmpty() && tripLive.isEmpty()) {
                // Auto-guérison (onDisabled manqué). On ne purge PAS les configurations : une liste vide peut être transitoire
                // (restauration, démarrage) et les configurations de l'utilisateur ne doivent pas être perdues.
                deps.widgetScheduler.cancelAll()
                return WidgetRefreshOutcome(departures = null, alerts = null, noWidgets = true)
            }

            var crashed = false
            var stops: Set<String> = emptySet()
            if (live.isNotEmpty()) {
                quietly { deps.widgetConfig.purgeOrphans(live) }
                // Lecture du stockage (configuration, favoris) : une panne est un échec des passages (nouvel essai), pas un plantage.
                stops = try {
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
            }
            // Passages (arrêts des seuls widgets), messages et trajets sont indépendants : en parallèle, chacun borné par [budget]
            // (un serveur lent ou muet ne doit pas faire tourner l'indicateur ; le cache est conservé, chaque arrêt étant écrit
            // dans sa propre transaction). Un dépassement compte comme un échec réseau.
            val budget = (if (force) forcedBudget else backgroundBudget).toMillis()
            val (departures, alerts, tripsFailed) = coroutineScope {
                val dep = async {
                    if (stops.isEmpty()) null else try {
                        withTimeoutOrNull(budget) { deps.refreshDepartures(only = stops, force = effectiveForce) }
                            ?: RefreshResult(emptySet(), stops.associateWith { RefreshFailure.Network })
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        crashed = true
                        null
                    }
                }
                val alt = async {
                    if (live.isEmpty()) null else try {
                        withTimeoutOrNull(budget) { deps.refreshAlerts(force = effectiveForce) }
                            ?: AlertRefreshResult.Failed(RefreshFailure.Network)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        AlertRefreshResult.Failed(RefreshFailure.Storage)
                    }
                }
                // Widget des trajets (S9b) : seulement s'il existe un trajet actif ; une seule demande mutualisée, jamais en boucle.
                val trp = async {
                    if (tripLive.isEmpty()) false else withTimeoutOrNull(budget) { refreshTrips(effectiveForce) } ?: true
                }
                Triple(dep.await(), alt.await(), trp.await())
            }
            // Mémorise l'échec pour que les widgets sans cache affichent « Données indisponibles » ; un succès (même partiel) l'efface.
            if (live.isNotEmpty()) {
                if (crashed || departures?.allFailed == true) {
                    quietly { deps.widgetRefreshState.markRefreshFailed(true) }
                } else if (departures != null) {
                    quietly { deps.widgetRefreshState.markRefreshFailed(false) }
                }
            }
            val outcome = WidgetRefreshOutcome(departures, alerts, departuresCrashed = crashed, tripsFailed = tripsFailed)
            quietly { deps.widgetRefreshState.recordRun(WidgetRunInfo(deps.clock.instant(), force, !outcome.shouldRetry)) }
            return outcome
        } finally {
            withContext(NonCancellable) { finish() }
        }
    }

    /**
     * Actualise les trajets ACTIFS (aucune requête s'il n'y en a pas) avec le cas d'usage mutualisé. Hors `force`, pas de nouvelle
     * requête moins de [TRIPS_MIN_INTERVAL] après la précédente. Renvoie vrai si tous les trajets actifs ont échoué.
     */
    private suspend fun refreshTrips(force: Boolean): Boolean {
        val tw = deps.tripWidget ?: return false
        return try {
            val now = deps.clock.instant()
            val trips = tw.tripRepository.trips.first()
            val active = trips.filter { isActive(it, now) }
            tw.results.retainOnly(trips.map { it.id }.toSet())
            if (active.isEmpty()) return false
            val snapshot = tw.results.snapshot
            val last = snapshot.lastAttemptAt
            // Un trajet jamais calculé (« Non chargé », par ex. devenu actif à l'instant) n'attend pas le plancher.
            val neverComputed = active.any { it.id !in snapshot.results }
            if (!force && !neverComputed && last != null && last <= now && Duration.between(last, now) < TRIPS_MIN_INTERVAL) return false
            tw.results.markAttempt(now)
            tw.results.update(tw.compute(active))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            log("Actualisation des trajets impossible (${e.javaClass.simpleName})", e)
            true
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
            val favorites = WidgetStateLoader(deps).nextRedrawDelay()
            val trips = tripsRedraw()
            // L'actualisation n'est demandée que si la borne de plage est l'échéance la plus proche.
            when {
                trips != null && (favorites == null || trips.delay <= favorites) ->
                    deps.widgetScheduler.scheduleRedraw(trips.delay, refresh = trips.refresh)
                favorites != null -> deps.widgetScheduler.scheduleRedraw(favorites)
                else -> deps.widgetScheduler.cancelRedraw()
            }
        }
    }

    /** Prochain réveil du widget des trajets : [delay], avec [refresh] si c'est une borne de plage (redessin ET actualisation). */
    private data class TripsRedraw(val delay: Duration, val refresh: Boolean)

    /**
     * Widget des trajets posé : (1) tant qu'un trajet est actif, redessin local (sans réseau) toutes les [TRIPS_REDRAW_INTERVAL]
     * pour les « dans N min » ; (2) à la prochaine borne de plage (début ou fin d'un trajet, Europe/Paris), redessin ET
     * actualisation, pour que le trajet qui devient actif soit affiché (et calculé) à l'heure.
     */
    private suspend fun tripsRedraw(): TripsRedraw? {
        val tw = deps.tripWidget ?: return null
        if (tw.liveTripWidgetIds.get().isEmpty()) return null
        val now = deps.clock.instant()
        val trips = tw.tripRepository.trips.first()
        val interval = if (trips.any { isActive(it, now) }) TRIPS_REDRAW_INTERVAL else null
        val boundary = nextRangeBoundary(trips, now)?.let { Duration.between(now, it).plus(BOUNDARY_PAD) }
        return when {
            boundary != null && (interval == null || boundary <= interval) -> TripsRedraw(boundary, refresh = true)
            interval != null -> TripsRedraw(interval, refresh = false)
            else -> null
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

        /** Bouton : durée maximale par source (passages, messages, trajets) ; le récepteur du clic doit rendre la main en moins de 10 s. */
        val FORCED_BUDGET: Duration = Duration.ofSeconds(8)

        /** Actualisation automatique (travail de fond) : durée maximale par source. */
        val BACKGROUND_BUDGET: Duration = Duration.ofSeconds(30)

        /** Deux actualisations forcées (bouton) sont séparées d'au moins 10 s. */
        val FORCE_FLOOR: Duration = Duration.ofSeconds(10)

        /** Hors `force`, deux calculs de trajets sont séparés d'au moins 30 s (le dépôt d'horaires garde en plus son cache de 60 s). */
        val TRIPS_MIN_INTERVAL: Duration = Duration.ofSeconds(30)

        /** Redessin local des « dans N min » du widget des trajets. */
        val TRIPS_REDRAW_INTERVAL: Duration = Duration.ofMinutes(5)

        /** Marge après une borne de plage : le réveil tombe toujours juste après le changement d'état du trajet. */
        val BOUNDARY_PAD: Duration = Duration.ofSeconds(1)
    }
}
