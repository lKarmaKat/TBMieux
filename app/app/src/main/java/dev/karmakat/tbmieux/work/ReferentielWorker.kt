package dev.karmakat.tbmieux.work

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import dev.karmakat.tbmieux.TbmieuxApplication
import dev.karmakat.tbmieux.data.api.TbmApiException

/** Met à jour les référentiels lignes/arrêts. Erreur réseau : nouvel essai avec backoff, puis abandon. */
class ReferentielWorker(
    context: Context,
    params: WorkerParameters,
) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val repository = (applicationContext as TbmieuxApplication).container.referentielRepository
        return try {
            repository.refresh()
            Result.success()
        } catch (_: TbmApiException) {
            if (runAttemptCount < MAX_ATTEMPTS) Result.retry() else Result.failure()
        }
    }

    private companion object {
        const val MAX_ATTEMPTS = 5
    }
}
