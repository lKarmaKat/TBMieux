package dev.karmakat.tbmieux.widget

import android.content.Context
import dev.karmakat.tbmieux.domain.AlertCache
import dev.karmakat.tbmieux.domain.DepartureCache
import dev.karmakat.tbmieux.domain.FavoriteRepository
import dev.karmakat.tbmieux.domain.RefreshAlerts
import dev.karmakat.tbmieux.domain.RefreshDepartures
import dev.karmakat.tbmieux.domain.WidgetConfigRepository
import dev.karmakat.tbmieux.work.WidgetRefresher
import dev.karmakat.tbmieux.work.WidgetWorkScheduler
import java.time.Clock
import java.time.Duration
import java.time.Instant
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Identifiants des widgets réellement posés (système), pour nettoyer les configurations orphelines. */
fun interface LiveWidgetIds {
    suspend fun get(): Set<Int>
}

/** Redessine tous les widgets depuis le cache (production : Glance `updateAll`). */
fun interface WidgetUpdater {
    suspend fun updateAll()
}

/**
 * Indicateur « actualisation en cours » du widget : instant de départ d'une actualisation manuelle. Il ne vaut que
 * [REFRESH_INDICATOR_TIMEOUT] (un travail tué par le système ne doit pas laisser tourner l'indicateur).
 */
interface WidgetRefreshState {
    suspend fun startedAt(): Instant?
    suspend fun markStarted(at: Instant)
    suspend fun clear()

    /**
     * La dernière actualisation des passages par les widgets a échoué pour tous les arrêts (réseau, serveur, stockage) :
     * un favori sans cache est alors « Données indisponibles » et non « Non chargé ». Remis à faux dès qu'une actualisation aboutit.
     */
    suspend fun lastRefreshFailed(): Boolean
    suspend fun markRefreshFailed(failed: Boolean)

    /** Diagnostic : dernière exécution de l'actualisation des widgets (début, origine, résultat) ; sans effet par défaut. */
    suspend fun recordRun(run: WidgetRunInfo) {}

    suspend fun lastRun(): WidgetRunInfo? = null

    /** Diagnostic : dernier appui sur le bouton « Actualiser » (arrivée du clic dans l'application, puis son sort). */
    suspend fun recordClick(click: WidgetClickInfo) {}

    suspend fun lastClick(): WidgetClickInfo? = null
}

/** Sort d'un appui sur le bouton « Actualiser » : [RECEIVED] dès que le clic arrive, puis l'un des deux autres. */
enum class WidgetClickOutcome { RECEIVED, STARTED, IGNORED_BUSY }

/** Dernier appui sur le bouton « Actualiser » : quand il est arrivé dans l'application et ce qu'il est devenu. */
data class WidgetClickInfo(val at: Instant, val outcome: WidgetClickOutcome)

/** Dernière actualisation des widgets, pour l'écran Réglages : quand, sur demande (bouton) ou automatique, et si elle a abouti. */
data class WidgetRunInfo(val at: Instant, val forced: Boolean, val succeeded: Boolean)

val REFRESH_INDICATOR_TIMEOUT: Duration = Duration.ofSeconds(20)

/** Durée pendant laquelle l'échec d'une actualisation demandée par le bouton reste signalé sur le widget. */
val REFRESH_FAILURE_DISPLAY: Duration = Duration.ofMinutes(2)

/** Vrai si la dernière exécution est une actualisation du bouton, échouée il y a moins de [REFRESH_FAILURE_DISPLAY]. */
suspend fun lastForcedRefreshFailed(deps: WidgetDependencies): Boolean {
    val run = try {
        deps.widgetRefreshState.lastRun()
    } catch (e: kotlinx.coroutines.CancellationException) {
        throw e
    } catch (_: Exception) {
        null
    } ?: return false
    val age = Duration.between(run.at, deps.clock.instant())
    return run.forced && !run.succeeded && !age.isNegative && age < REFRESH_FAILURE_DISPLAY
}

fun isRefreshIndicatorShown(startedAt: Instant?, now: Instant): Boolean {
    if (startedAt == null) return false
    val elapsed = Duration.between(startedAt, now)
    return !elapsed.isNegative && elapsed < REFRESH_INDICATOR_TIMEOUT
}

/** Tout ce dont les widgets, leurs actions et leurs workers ont besoin : fourni par l'`Application` (substituable en test). */
interface WidgetDependencies {
    val clock: Clock
    val favoriteRepository: FavoriteRepository
    val widgetConfig: WidgetConfigRepository
    val departureCache: DepartureCache
    val alertCache: AlertCache
    val refreshDepartures: RefreshDepartures
    val refreshAlerts: RefreshAlerts
    val widgetRefreshState: WidgetRefreshState
    val liveWidgetIds: LiveWidgetIds
    val widgetUpdater: WidgetUpdater
    val widgetScheduler: WidgetWorkScheduler
    val widgetRefresher: WidgetRefresher

    /** Widget des trajets (S9b) ; `null` quand il n'est pas fourni (tests des autres widgets). */
    val tripWidget: TripWidgetDependencies? get() = null

    /** Favori d'où vient une demande « Ajouter un widget », consommé par la configuration du nouveau widget. */
    val pendingWidgetPin: PendingWidgetPin

    /** Portée qui survit aux écrans (jamais `lifecycleScope`) : redessins différés après la pose d'un widget. */
    val backgroundScope: CoroutineScope get() = ProcessCoroutineScope

    /** Instants (depuis la validation de la configuration) des redessins supplémentaires : l'hôte n'a pas encore lié le widget. */
    val postConfigRedrawDelays: List<Duration> get() = POST_CONFIG_REDRAW_DELAYS
}

private val ProcessCoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

val POST_CONFIG_REDRAW_DELAYS: List<Duration> = listOf(Duration.ofMillis(500), Duration.ofSeconds(2))

/**
 * À la POSE, l'hôte (lanceur) ne lie le widget qu'une fois la configuration terminée (`RESULT_OK` + fermeture) : un redessin
 * fait avant peut être écrasé par l'état initial « vide ». On redessine donc encore, hors de l'activité, peu après.
 * Ne bloque personne ; l'annulation se propage.
 */
fun WidgetDependencies.redrawAfterConfiguration(): Job {
    val delays = postConfigRedrawDelays
    return backgroundScope.launch {
        var elapsed = Duration.ZERO
        for (target in delays) {
            delay((target - elapsed).toMillis().coerceAtLeast(0))
            elapsed = target
            try {
                widgetRefresher.redraw()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // Le redessin périodique rattrape un échec ponctuel.
            }
        }
    }
}

/** Au moins un widget (favoris ou trajets) est posé : sinon, plus rien à planifier. */
suspend fun WidgetDependencies.anyWidgetLive(): Boolean =
    liveWidgetIds.get().isNotEmpty() || tripWidget?.liveTripWidgetIds?.get()?.isNotEmpty() == true

/** À implémenter par la classe `Application`. */
interface WidgetDependenciesProvider {
    val widgetDependencies: WidgetDependencies
}

fun Context.widgetDependencies(): WidgetDependencies =
    (applicationContext as? WidgetDependenciesProvider)?.widgetDependencies
        ?: error("L'Application doit implémenter WidgetDependenciesProvider")
