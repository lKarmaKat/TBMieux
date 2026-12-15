package dev.karmakat.tbmieux.work

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import dev.karmakat.tbmieux.data.api.TbmApiException

/** Met à jour les référentiels lignes/arrêts. Erreur réseau : nouvel essai avec backoff, puis abandon à la 5e tentative. */
class ReferentielWorker(
    context: Context,
    params: WorkerParameters,
) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val provider = applicationContext as? ReferentielWorkerDependenciesProvider
            ?: error("L'Application doit implémenter ReferentielWorkerDependenciesProvider")
        return try {
            provider.referentielWorkerDependencies.referentielRefresher.refresh()
            Result.success()
        } catch (_: TbmApiException) {
            // runAttemptCount compte depuis 0 : la 5e tentative est celle de valeur 4.
            if (runAttemptCount + 1 < MAX_ATTEMPTS) Result.retry() else Result.failure()
        }
    }

    internal companion object {
        const val MAX_ATTEMPTS = 5
    }
}
