package dev.karmakat.tbmieux

import android.app.Application
import android.util.Log
import dev.karmakat.tbmieux.work.ReferentielScheduler
import dev.karmakat.tbmieux.work.ReferentielWorkerDependencies
import dev.karmakat.tbmieux.work.ReferentielWorkerDependenciesProvider
import dev.karmakat.tbmieux.widget.WidgetDependencies
import dev.karmakat.tbmieux.widget.WidgetDependenciesProvider
import dev.karmakat.tbmieux.widget.WidgetRedrawObserver
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

open class TbmieuxApplication : Application(), ReferentielWorkerDependenciesProvider, WidgetDependenciesProvider {

    lateinit var container: AppContainer
        private set

    override val referentielWorkerDependencies: ReferentielWorkerDependencies get() = container

    override val widgetDependencies: WidgetDependencies get() = container

    private val applicationScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    /** Point d'extension des tests : un conteneur dont le client HTTP n'atteint jamais le réseau. */
    protected open fun createContainer(): AppContainer = AppContainer(this)

    override fun onCreate() {
        super.onCreate()
        container = createContainer()
        // Le widget suit le cache : favori supprimé / ajouté / réordonné, passages actualisés par l'application.
        WidgetRedrawObserver(container).start(applicationScope)
        // Accès base et WorkManager hors du thread principal ; une erreur de planification ne doit pas faire planter l'application.
        applicationScope.launch(Dispatchers.IO) {
            try {
                ReferentielScheduler(this@TbmieuxApplication).schedule(container.referentielRepository.needsRefresh())
            } catch (e: Exception) {
                Log.e(TAG, "Planification de la mise à jour des référentiels impossible", e)
            }
            try {
                // Favoris dont l'arrêt ou la ligne n'existe plus dans le référentiel déjà en place (jamais supprimés, seulement marqués).
                container.referentielRepository.reconcileFavorites()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Recoupement des favoris obsolètes impossible", e)
            }
            try {
                // Après une mise à jour de l'application ou une restauration : la périodique doit exister tant qu'un widget est posé.
                if (container.liveWidgetIds.get().isNotEmpty()) container.widgetScheduler.ensurePeriodic()
            } catch (e: Exception) {
                Log.e(TAG, "Planification de l'actualisation des widgets impossible", e)
            }
        }
    }

    private companion object {
        const val TAG = "TbmieuxApplication"
    }
}
