package dev.karmakat.tbmieux.work

import android.content.Context
import android.database.sqlite.SQLiteException
import android.util.Log
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import dev.karmakat.tbmieux.data.gtfs.GtfsFormatException
import java.io.IOException

/** Mise à jour du GTFS statique, vue minimale pour le worker (substituable en test). */
fun interface GtfsRefresher {
    suspend fun refresh()
}

interface GtfsWorkerDependencies {
    val gtfsRefresher: GtfsRefresher
}

/** À implémenter par la classe `Application` (comme `ReferentielWorkerDependenciesProvider`). */
interface GtfsWorkerDependenciesProvider {
    val gtfsWorkerDependencies: GtfsWorkerDependencies
}

/**
 * Télécharge et importe le GTFS statique, hors du thread principal. Erreur réseau : nouvel essai avec backoff
 * puis abandon à la 4e tentative ; archive invalide ([GtfsFormatException]) : échec immédiat sans nouvel essai ; **le cache existant n'est jamais modifié par un échec**. L'annulation n'est jamais avalée.
 */
class GtfsWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val provider = applicationContext as? GtfsWorkerDependenciesProvider
            ?: error("L'Application doit implémenter GtfsWorkerDependenciesProvider")
        return try {
            provider.gtfsWorkerDependencies.gtfsRefresher.refresh()
            Result.success()
        } catch (e: GtfsFormatException) {
            // Archive invalide : la reessayer donnerait la même réponse (le prochain essai est celui de la planification quotidienne).
            Log.w(TAG, "GTFS invalide, abandon sans nouvel essai : ${e.message}")
            Result.failure()
        } catch (e: IOException) {
            Log.w(TAG, "Mise à jour du GTFS impossible : ${e.message}")
            retryOrFail()
        } catch (e: SQLiteException) {
            // Base illisible ou pleine : le remplacement est une seule transaction, l'ancien contenu est intact.
            Log.e(TAG, "Mise à jour du GTFS : erreur de base de données", e)
            retryOrFail()
        }
    }

    private fun retryOrFail(): Result = if (runAttemptCount + 1 < MAX_ATTEMPTS) Result.retry() else Result.failure()

    internal companion object {
        const val MAX_ATTEMPTS = 4
        private const val TAG = "GtfsWorker"
    }
}
