package dev.karmakat.tbmieux.widget

import android.appwidget.AppWidgetManager
import android.content.BroadcastReceiver
import android.content.Context
import android.util.Log
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Récepteur du widget des trajets (non exporté : `APPWIDGET_UPDATE` vient du système). Même cycle de vie que le widget des
 * favoris ([WidgetLifecycle]) : première pose = planification périodique ; pose / redémarrage / mise à jour = redessin depuis le
 * cache et actualisation ; dernier widget (de tout type) retiré = tout annuler. Aucune configuration : rien à supprimer.
 */
class TripsWidgetReceiver : GlanceAppWidgetReceiver() {

    override val glanceAppWidget: GlanceAppWidget = TripsWidget()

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

    /** Travail hors du thread principal ; `goAsync` garde le récepteur en vie jusqu'à la fin. */
    private fun runAsync(block: suspend () -> Unit) {
        val pending: BroadcastReceiver.PendingResult? = goAsync()
        lastJob = scope.launch {
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Traitement du cycle de vie du widget des trajets impossible", e)
            } finally {
                pending?.finish()
            }
        }
    }

    companion object {
        private const val TAG = "TripsWidgetReceiver"
        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

        @Volatile
        internal var lastJob: Job? = null
    }
}
