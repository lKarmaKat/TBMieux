package dev.karmakat.tbmieux.work

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import dev.karmakat.tbmieux.domain.ReferentielDownloadState
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.util.concurrent.TimeUnit

/** Planifie la mise à jour des référentiels : périodique (7 jours) + immédiate si la base est vide. */
class ReferentielScheduler(private val workManager: WorkManager) {

    constructor(context: Context) : this(WorkManager.getInstance(context.applicationContext))

    /**
     * @param refreshNow vrai si une mise à jour immédiate est nécessaire (base vide, données trop vieilles...).
     * @param replaceRunning vrai pour une relance demandée par l'utilisateur : remplace l'exécution en attente
     * (ex. en backoff après un échec) au lieu de la conserver.
     */
    fun schedule(refreshNow: Boolean, replaceRunning: Boolean = false) {
        val constraints = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()

        val periodic = PeriodicWorkRequestBuilder<ReferentielWorker>(PERIOD_DAYS, TimeUnit.DAYS)
            .setConstraints(constraints)
            // Sans délai initial, la tâche périodique s'exécuterait aussitôt et doublerait le téléchargement initial.
            .setInitialDelay(PERIOD_DAYS, TimeUnit.DAYS)
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, BACKOFF_SECONDS, TimeUnit.SECONDS)
            .build()
        workManager.enqueueUniquePeriodicWork(PERIODIC_NAME, ExistingPeriodicWorkPolicy.UPDATE, periodic)

        if (refreshNow) {
            val once = OneTimeWorkRequestBuilder<ReferentielWorker>()
                .setConstraints(constraints)
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, BACKOFF_SECONDS, TimeUnit.SECONDS)
                .build()
            // KEEP : si une exécution est déjà en cours ou en attente (ex. relance de l'application), on ne la double pas.
            // REPLACE : demande explicite de l'utilisateur, on repart immédiatement sans attendre le backoff.
            val policy = if (replaceRunning) ExistingWorkPolicy.REPLACE else ExistingWorkPolicy.KEEP
            workManager.enqueueUniqueWork(INITIAL_NAME, policy, once)
        }
    }

    /** État du téléchargement initial, pour informer l'utilisateur au lieu d'un indicateur de chargement sans fin. */
    fun observeDownloadState(): Flow<ReferentielDownloadState> =
        workManager.getWorkInfosForUniqueWorkFlow(INITIAL_NAME).map { infos ->
            val info = infos.firstOrNull()
            when (info?.state) {
                WorkInfo.State.RUNNING -> ReferentielDownloadState.Downloading
                // Après une tentative échouée, le travail repasse en attente (backoff) : erreur réseau ou serveur.
                WorkInfo.State.ENQUEUED ->
                    if (info.runAttemptCount > 0) ReferentielDownloadState.Failed else ReferentielDownloadState.WaitingForNetwork
                WorkInfo.State.FAILED -> ReferentielDownloadState.Failed
                else -> ReferentielDownloadState.Unknown
            }
        }

    companion object {
        const val PERIODIC_NAME = "referentiel-periodic"
        const val INITIAL_NAME = "referentiel-initial"
        const val PERIOD_DAYS = 7L
        const val BACKOFF_SECONDS = 30L
    }
}
