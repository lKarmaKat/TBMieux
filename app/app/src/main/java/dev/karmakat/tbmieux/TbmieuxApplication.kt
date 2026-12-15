package dev.karmakat.tbmieux

import android.app.Application
import android.util.Log
import dev.karmakat.tbmieux.work.ReferentielScheduler
import dev.karmakat.tbmieux.work.ReferentielWorkerDependencies
import dev.karmakat.tbmieux.work.ReferentielWorkerDependenciesProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class TbmieuxApplication : Application(), ReferentielWorkerDependenciesProvider {

    lateinit var container: AppContainer
        private set

    override val referentielWorkerDependencies: ReferentielWorkerDependencies get() = container

    private val applicationScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        // Accès base et WorkManager hors du thread principal ; une erreur de planification ne doit pas faire planter l'application.
        applicationScope.launch(Dispatchers.IO) {
            try {
                ReferentielScheduler(this@TbmieuxApplication).schedule(container.referentielRepository.needsRefresh())
            } catch (e: Exception) {
                Log.e(TAG, "Planification de la mise à jour des référentiels impossible", e)
            }
        }
    }

    private companion object {
        const val TAG = "TbmieuxApplication"
    }
}
