package dev.karmakat.tbmieux.work

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import dev.karmakat.tbmieux.widget.widgetDependencies

/**
 * Actualise les passages et les messages des widgets posés puis les redessine (voir [WidgetRefresher]).
 * Périodique (15 min, réseau requis) ou ponctuel : `force` pour le bouton du widget.
 * Échec total des passages : nouvel essai avec backoff exponentiel (3 essais) ; jamais pour une demande `force`
 * (l'utilisateur peut réappuyer), ni pour les seuls messages.
 */
class WidgetRefreshWorker(
    context: Context,
    params: WorkerParameters,
) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val force = inputData.getBoolean(KEY_FORCE, false)
        val outcome = applicationContext.widgetDependencies().widgetRefresher.refresh(force)
        return when {
            !outcome.shouldRetry -> Result.success()
            force -> Result.failure()
            runAttemptCount + 1 < MAX_ATTEMPTS -> Result.retry()
            else -> Result.failure()
        }
    }

    companion object {
        const val KEY_FORCE = "force"
        const val MAX_ATTEMPTS = 3
    }
}

/** Redessine les widgets depuis le cache à l'heure d'une bascule minutes vers heures ; aucun réseau. */
class WidgetRedrawWorker(
    context: Context,
    params: WorkerParameters,
) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        applicationContext.widgetDependencies().widgetRefresher.redraw()
        return Result.success()
    }
}
