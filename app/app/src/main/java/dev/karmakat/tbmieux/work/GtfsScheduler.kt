package dev.karmakat.tbmieux.work

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import java.util.concurrent.TimeUnit

/** Planifie le GTFS statique : une vérification par jour (périodique) + une immédiate si rien n'est stocké. */
class GtfsScheduler(private val workManager: WorkManager) {

    constructor(context: Context) : this(WorkManager.getInstance(context.applicationContext))

    fun schedule(refreshNow: Boolean) {
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .setRequiresBatteryNotLow(true)
            .build()
        val periodic = PeriodicWorkRequestBuilder<GtfsWorker>(PERIOD_DAYS, TimeUnit.DAYS)
            .setConstraints(constraints)
            .setInitialDelay(PERIOD_DAYS, TimeUnit.DAYS)
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, BACKOFF_SECONDS, TimeUnit.SECONDS)
            .build()
        workManager.enqueueUniquePeriodicWork(PERIODIC_NAME, ExistingPeriodicWorkPolicy.UPDATE, periodic)
        if (refreshNow) {
            val once = OneTimeWorkRequestBuilder<GtfsWorker>()
                .setConstraints(constraints)
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, BACKOFF_SECONDS, TimeUnit.SECONDS)
                .build()
            // KEEP : une exécution déjà en cours ou en attente n'est pas doublée.
            workManager.enqueueUniqueWork(INITIAL_NAME, ExistingWorkPolicy.KEEP, once)
        }
    }

    companion object {
        const val PERIODIC_NAME = "gtfs-periodic"
        const val INITIAL_NAME = "gtfs-initial"
        const val PERIOD_DAYS = 1L
        const val BACKOFF_SECONDS = 60L
    }
}
