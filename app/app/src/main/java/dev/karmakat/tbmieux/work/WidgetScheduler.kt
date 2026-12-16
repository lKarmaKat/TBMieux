package dev.karmakat.tbmieux.work

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.Data
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import java.time.Duration
import java.util.concurrent.TimeUnit

/** Planification des travaux des widgets (substituable en test). */
interface WidgetWorkScheduler {
    /** Idempotent : plusieurs appels donnent une seule tâche périodique. */
    fun ensurePeriodic()

    /** Dernier widget retiré : annule la périodique et tous les travaux ponctuels. */
    fun cancelAll()

    /** Bouton du widget : actualisation immédiate et prioritaire, `force`. */
    fun refreshNow()

    /** Actualisation sans `force` (plafonds habituels) : onUpdate, validation de la configuration. */
    fun refreshSoon()

    /**
     * Redessine les widgets depuis le cache dans [delay] (remplace la demande précédente). Avec [refresh] (borne de plage d'un
     * trajet), le travail actualise aussi les données (sans `force`) avant de redessiner.
     */
    fun scheduleRedraw(delay: Duration, refresh: Boolean = false)

    fun cancelRedraw()
}

/**
 * Planification des travaux des widgets (specs/03 « Rafraîchissement ») :
 * - périodique de 15 min (minimum Android), avec contrainte réseau, **une seule** instance (nom unique) tant qu'au moins un widget existe ;
 * - actualisation manuelle (bouton) : travail unique prioritaire (expedited), `KEEP` : un appui pendant une actualisation en
 *   cours ne la double pas (plafond de fréquence), sans contrainte réseau pour échouer vite hors ligne ;
 * - actualisation automatique ponctuelle (pose, redémarrage, mise à jour) : unique, `KEEP`, attend le réseau ;
 * - redessin depuis le cache à l'heure de la prochaine bascule minutes vers heures (aucun réseau).
 */
class WidgetScheduler(private val workManager: WorkManager) : WidgetWorkScheduler {

    constructor(context: Context) : this(WorkManager.getInstance(context.applicationContext))

    private val networkConstraint = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()

    /** Idempotent : plusieurs appels donnent une seule tâche périodique. */
    override fun ensurePeriodic() {
        val periodic = PeriodicWorkRequestBuilder<WidgetRefreshWorker>(PERIOD_MINUTES, TimeUnit.MINUTES)
            .setConstraints(networkConstraint)
            // Le premier rafraîchissement est déclenché par la pose/onUpdate : sans délai, la périodique le doublerait.
            .setInitialDelay(PERIOD_MINUTES, TimeUnit.MINUTES)
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, BACKOFF_SECONDS, TimeUnit.SECONDS)
            .build()
        workManager.enqueueUniquePeriodicWork(PERIODIC_NAME, ExistingPeriodicWorkPolicy.UPDATE, periodic)
    }

    /** Dernier widget retiré : plus rien à actualiser. */
    override fun cancelAll() {
        workManager.cancelUniqueWork(PERIODIC_NAME)
        workManager.cancelUniqueWork(AUTO_NAME)
        workManager.cancelUniqueWork(MANUAL_NAME)
        workManager.cancelUniqueWork(REDRAW_NAME)
    }

    /** Bouton du widget : actualisation immédiate et prioritaire, `force` (la limite de 15 s par arrêt est levée). */
    override fun refreshNow() {
        val request = OneTimeWorkRequestBuilder<WidgetRefreshWorker>()
            .setInputData(Data.Builder().putBoolean(WidgetRefreshWorker.KEY_FORCE, true).build())
            .setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
            .build()
        workManager.enqueueUniqueWork(MANUAL_NAME, ExistingWorkPolicy.KEEP, request)
    }

    /** Actualisation sans `force` (plafonds habituels) : onUpdate, validation de la configuration. */
    override fun refreshSoon() {
        val request = OneTimeWorkRequestBuilder<WidgetRefreshWorker>()
            .setConstraints(networkConstraint)
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, BACKOFF_SECONDS, TimeUnit.SECONDS)
            .build()
        workManager.enqueueUniqueWork(AUTO_NAME, ExistingWorkPolicy.KEEP, request)
    }

    /** Redessine les widgets depuis le cache dans [delay] (remplace la demande précédente). */
    override fun scheduleRedraw(delay: Duration, refresh: Boolean) {
        val request = OneTimeWorkRequestBuilder<WidgetRedrawWorker>()
            .setInputData(Data.Builder().putBoolean(WidgetRedrawWorker.KEY_REFRESH, refresh).build())
            .setInitialDelay(delay.toMillis().coerceAtLeast(1_000), TimeUnit.MILLISECONDS)
            .build()
        workManager.enqueueUniqueWork(REDRAW_NAME, ExistingWorkPolicy.REPLACE, request)
    }

    override fun cancelRedraw() {
        workManager.cancelUniqueWork(REDRAW_NAME)
    }

    companion object {
        const val PERIODIC_NAME = "widget-refresh-periodic"
        const val AUTO_NAME = "widget-refresh-auto"
        const val MANUAL_NAME = "widget-refresh-manual"
        const val REDRAW_NAME = "widget-redraw"
        const val PERIOD_MINUTES = 15L
        const val BACKOFF_SECONDS = 30L
    }
}
