package dev.karmakat.tbmieux.widget

import android.app.Activity
import android.os.Bundle
import android.util.Log
import android.widget.Toast
import dev.karmakat.tbmieux.R
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * Relais transparent du bouton « Actualiser » des widgets : lancé par le toucher, il exécute [WidgetActions.onRefreshTapped]
 * puis se ferme. Une activité plutôt qu'un callback Glance (broadcast) : un toucher de widget qui lance une activité n'est
 * jamais bloqué par le démarrage automatique de HyperOS, et le processus reste au premier plan le temps du travail.
 * Non exportée : seul le widget (PendingIntent de l'application) peut la lancer.
 */
class WidgetRefreshActivity : Activity() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    /** Travail en cours (les tests l'attendent). */
    @Volatile
    internal var job: Job? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val deps = applicationContext.widgetDependencies()
        job = scope.launch {
            try {
                if (!WidgetActions.onRefreshTapped(deps)) {
                    Toast.makeText(this@WidgetRefreshActivity, R.string.widget_refresh_already_running, Toast.LENGTH_SHORT).show()
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Actualisation par le bouton impossible", e)
            } finally {
                finish()
                overridePendingTransition(0, 0)
            }
        }
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    private companion object {
        const val TAG = "WidgetRefreshActivity"
    }
}
