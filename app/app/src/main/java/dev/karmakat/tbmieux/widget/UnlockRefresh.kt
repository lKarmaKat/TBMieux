package dev.karmakat.tbmieux.widget

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.util.Log
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Actualisation des widgets au déverrouillage du téléphone (décision du 15/12/2026).
 *
 * - Aucun widget posé : ne fait rien (ni requête, ni planification).
 * - Sinon : redessin immédiat depuis le cache (les minutes affichées avant la mise en veille sont périmées) et actualisation
 *   non forcée via [WidgetDependencies.widgetScheduler] : les plafonds habituels s'appliquent (15 s par arrêt), un déverrouillage
 *   répété ne multiplie donc pas les requêtes.
 */
class UnlockRefresh(private val deps: WidgetDependencies) {
    /** @return vrai si une actualisation a été demandée, faux s'il n'y a aucun widget. */
    suspend fun onUnlock(): Boolean {
        if (deps.liveWidgetIds.get().isEmpty()) return false
        deps.widgetScheduler.refreshSoon()
        deps.widgetRefresher.redraw()
        return true
    }
}

/**
 * Récepteur de `ACTION_USER_PRESENT`, **enregistré dynamiquement** (le manifeste ne peut pas le recevoir : diffusion implicite)
 * par `Application.onCreate` : aucune permission. Limite : il n'existe que tant que le processus vit ; si HyperOS le tue,
 * l'actualisation périodique (15 min) et le prochain démarrage du processus reprennent la main.
 */
class UnlockReceiver(
    private val deps: WidgetDependencies,
    dispatcher: CoroutineDispatcher = Dispatchers.IO,
) : BroadcastReceiver() {
    private val scope = CoroutineScope(SupervisorJob() + dispatcher)

    /** Dernière tâche lancée (les tests l'attendent). */
    @Volatile
    internal var lastJob: Job? = null

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_USER_PRESENT) return
        // Travail hors du thread principal ; goAsync garde le récepteur en vie jusqu'à la fin.
        val pending = goAsync()
        lastJob = scope.launch {
            try {
                UnlockRefresh(deps).onUnlock()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Actualisation au déverrouillage impossible", e)
            } finally {
                pending?.finish()
            }
        }
    }

    companion object {
        private const val TAG = "UnlockReceiver"

        /** Enregistre le récepteur (non exporté : seule diffusion système) ; renvoie le récepteur pour pouvoir le désenregistrer. */
        fun register(context: Context, deps: WidgetDependencies): UnlockReceiver {
            val receiver = UnlockReceiver(deps)
            ContextCompat.registerReceiver(
                context.applicationContext,
                receiver,
                IntentFilter(Intent.ACTION_USER_PRESENT),
                ContextCompat.RECEIVER_NOT_EXPORTED,
            )
            return receiver
        }
    }
}
