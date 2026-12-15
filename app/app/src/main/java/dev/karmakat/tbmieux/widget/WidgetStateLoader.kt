package dev.karmakat.tbmieux.widget

import dev.karmakat.tbmieux.domain.Favorite
import dev.karmakat.tbmieux.domain.StopDepartures
import dev.karmakat.tbmieux.domain.WidgetState
import dev.karmakat.tbmieux.domain.WidgetStateBuilder
import dev.karmakat.tbmieux.domain.nextTimeTransition
import java.time.Duration
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first

/** Lit le cache (favoris, passages, messages) et construit l'état des widgets : aucun réseau, aucune écriture. */
class WidgetStateLoader(
    private val deps: WidgetDependencies,
    private val builder: WidgetStateBuilder = WidgetStateBuilder(deps.clock),
) {
    /** État du format compact d'un widget (un favori). */
    suspend fun loadCompact(appWidgetId: Int): WidgetState = loadList(appWidgetId).first()

    /** États de tous les favoris d'un widget, dans l'ordre configuré (`[Empty]` si aucun) : formats moyen et grand. */
    suspend fun loadList(appWidgetId: Int): List<WidgetState> = loadAll(listOf(appWidgetId)).getValue(appWidgetId)

    /** États de chaque widget demandé, un par favori configuré et existant (`[Empty]` si aucun). */
    suspend fun loadAll(appWidgetIds: Collection<Int>): Map<Int, List<WidgetState>> {
        val configs = appWidgetIds.associateWith { deps.widgetConfig.favoriteIds(it) }
        val favorites = deps.favoriteRepository.favorites.first()
        val stops = stopsOf(favorites.filter { f -> configs.values.any { f.id in it } })
        val alerts = deps.alertCache.observe().first()
        val coverage = deps.refreshDepartures.coverage.value
        val refreshFailed = try {
            deps.widgetRefreshState.lastRefreshFailed()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            false
        }
        return configs.mapValues { (_, ids) -> builder.buildAll(ids, favorites, stops, alerts, coverage, refreshFailed) }
    }

    private suspend fun stopsOf(favorites: List<Favorite>): List<StopDepartures> =
        if (favorites.isEmpty()) emptyList() else deps.departureCache.observe(favorites.map { it.stopPointRef }.distinct()).first()

    /** Délai avant le prochain changement d'affichage dû au temps seul, sur l'ensemble des widgets configurés ; `null` si aucun. */
    suspend fun nextRedrawDelay(): Duration? {
        val ids = deps.widgetConfig.configuredWidgetIds()
        if (ids.isEmpty()) return null
        return nextTimeTransition(loadAll(ids).values.flatten(), deps.clock.instant())
    }
}
