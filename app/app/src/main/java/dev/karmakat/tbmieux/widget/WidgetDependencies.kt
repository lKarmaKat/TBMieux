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
}

val REFRESH_INDICATOR_TIMEOUT: Duration = Duration.ofSeconds(60)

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

    /** Favori d'où vient une demande « Ajouter un widget », consommé par la configuration du nouveau widget. */
    val pendingWidgetPin: PendingWidgetPin
}

/** À implémenter par la classe `Application`. */
interface WidgetDependenciesProvider {
    val widgetDependencies: WidgetDependencies
}

fun Context.widgetDependencies(): WidgetDependencies =
    (applicationContext as? WidgetDependenciesProvider)?.widgetDependencies
        ?: error("L'Application doit implémenter WidgetDependenciesProvider")
