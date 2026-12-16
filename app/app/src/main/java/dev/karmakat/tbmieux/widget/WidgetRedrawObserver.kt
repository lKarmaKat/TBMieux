package dev.karmakat.tbmieux.widget

import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach

/**
 * Redessine les widgets quand le cache change dans l'application : favori ajouté, supprimé ou réordonné, passages actualisés
 * (ouverture de l'appli, tirer pour rafraîchir). Sans cela un widget montrerait un favori supprimé jusqu'à la prochaine bascule
 * ou actualisation périodique. Un court [debounceMillis] regroupe les écritures en rafale (une actualisation écrit un arrêt
 * après l'autre). Aucun redessin si aucun widget n'est posé. Une panne ne tue jamais l'observation ; l'annulation se propage.
 */
@OptIn(FlowPreview::class, ExperimentalCoroutinesApi::class)
class WidgetRedrawObserver(
    private val deps: WidgetDependencies,
    private val debounceMillis: Long = DEBOUNCE_MILLIS,
    /** Journal (message, exception) ; production : `Log.e`. */
    private val log: (String, Throwable) -> Unit = { message, error -> Log.e(TAG, message, error) },
) {
    fun start(scope: CoroutineScope): Job =
        deps.favoriteRepository.favorites
            .flatMapLatest { favorites ->
                // Le contenu change si un favori change, ou si les passages de ses arrêts changent.
                val stops = favorites.map { it.stopPointRef }.distinct()
                if (stops.isEmpty()) flowOf(favorites) else deps.departureCache.observe(stops).map { favorites }
            }
            .debounce(debounceMillis)
            .onEach { redrawIfAny() }
            .catch { e ->
                if (e is CancellationException) throw e
                log("Observation du cache pour le redessin des widgets interrompue (${e.javaClass.simpleName})", e)
            }
            .launchIn(scope)

    /**
     * Widget des trajets : un trajet créé, modifié, supprimé ou réordonné redessine le widget et demande une actualisation (sans
     * `force`, plafonds habituels) pour que ses résultats existent ; la première émission (démarrage) ne fait que redessiner.
     * `null` si le widget des trajets n'est pas fourni.
     */
    fun startTrips(scope: CoroutineScope): Job? {
        val tripWidget = deps.tripWidget ?: return null
        var first = true
        return tripWidget.tripRepository.trips
            .distinctUntilChanged()
            .debounce(debounceMillis)
            .onEach {
                val initial = first
                first = false
                try {
                    if (!initial && tripWidget.liveTripWidgetIds.get().isNotEmpty()) deps.widgetScheduler.refreshSoon()
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    log("Actualisation des trajets impossible (${e.javaClass.simpleName})", e)
                }
                redrawIfAny()
            }
            .catch { e ->
                if (e is CancellationException) throw e
                log("Observation des trajets pour le redessin des widgets interrompue (${e.javaClass.simpleName})", e)
            }
            .launchIn(scope)
    }

    private suspend fun redrawIfAny() {
        try {
            if (!deps.anyWidgetLive()) return
            deps.widgetRefresher.redraw()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            log("Redessin des widgets impossible (${e.javaClass.simpleName})", e)
        }
    }

    companion object {
        const val DEBOUNCE_MILLIS = 400L
        private const val TAG = "WidgetRedrawObserver"
    }
}
