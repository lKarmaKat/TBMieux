package dev.karmakat.tbmieux

import android.app.Application
import dev.karmakat.tbmieux.work.ReferentielScheduler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class TbmieuxApplication : Application() {

    lateinit var container: AppContainer
        private set

    private val applicationScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        // Accès base et WorkManager hors du thread principal.
        applicationScope.launch(Dispatchers.IO) {
            ReferentielScheduler(this@TbmieuxApplication).schedule(container.referentielRepository.isEmpty())
        }
    }
}
