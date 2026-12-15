package dev.karmakat.tbmieux.widget

import android.appwidget.AppWidgetManager
import android.content.BroadcastReceiver
import android.content.Context
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Cycle de vie des widgets (specs/03 « Cycle de vie »), séparé du récepteur Android pour être testé :
 * - premier widget : planifie l'actualisation périodique ; dernier widget retiré : annule tout ;
 * - widget supprimé : supprime sa configuration ;
 * - onUpdate (pose, redémarrage du téléphone, mise à jour de l'application) : Glance redessine depuis le cache, puis on
 *   s'assure que la périodique existe et on déclenche une actualisation (plafonds habituels).
 */
class WidgetLifecycle(private val deps: WidgetDependencies) {
    fun onEnabled() = deps.widgetScheduler.ensurePeriodic()

    /** Redessin depuis le cache par [dev.karmakat.tbmieux.work.WidgetRefresher.redraw] (qui programme aussi la prochaine bascule). */
    suspend fun onUpdate() {
        deps.widgetScheduler.ensurePeriodic()
        deps.widgetScheduler.refreshSoon()
        deps.widgetRefresher.redraw()
    }

    suspend fun onDisabled() {
        // Un widget a pu être reposé entre l'événement et ce traitement asynchrone : on ne coupe rien alors.
        if (deps.liveWidgetIds.get().isNotEmpty()) return
        deps.widgetScheduler.cancelAll()
        deps.widgetRefreshState.clear()
    }

    suspend fun onDeleted(appWidgetIds: IntArray) {
        appWidgetIds.forEach { deps.widgetConfig.delete(it) }
    }
}

class TbmieuxWidgetReceiver : GlanceAppWidgetReceiver() {

    override val glanceAppWidget: GlanceAppWidget = TbmieuxWidget()

    override fun onEnabled(context: Context) {
        super.onEnabled(context)
        WidgetLifecycle(context.widgetDependencies()).onEnabled()
    }

    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        super.onUpdate(context, appWidgetManager, appWidgetIds)
        val lifecycle = WidgetLifecycle(context.widgetDependencies())
        runAsync { lifecycle.onUpdate() }
    }

    override fun onDisabled(context: Context) {
        super.onDisabled(context)
        val lifecycle = WidgetLifecycle(context.widgetDependencies())
        runAsync { lifecycle.onDisabled() }
    }

    override fun onDeleted(context: Context, appWidgetIds: IntArray) {
        super.onDeleted(context, appWidgetIds)
        val lifecycle = WidgetLifecycle(context.widgetDependencies())
        runAsync { lifecycle.onDeleted(appWidgetIds) }
    }

    /** Travail de base de données hors du thread principal ; `goAsync` garde le récepteur en vie jusqu'à la fin. */
    private fun runAsync(block: suspend () -> Unit) {
        val pending: BroadcastReceiver.PendingResult? = goAsync()
        lastJob = scope.launch {
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // Une panne de base ne doit jamais faire planter l'application depuis un récepteur de diffusion.
                Log.e(TAG, "Traitement du cycle de vie du widget impossible", e)
            } finally {
                pending?.finish()
            }
        }
    }

    companion object {
        private const val TAG = "TbmieuxWidgetReceiver"
        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

        /** Dernière tâche asynchrone lancée (les tests l'attendent). */
        @Volatile
        internal var lastJob: Job? = null
    }
}
