package dev.karmakat.tbmieux

import android.app.Application
import android.util.Log
import dev.karmakat.tbmieux.work.GtfsScheduler
import dev.karmakat.tbmieux.work.GtfsWorkerDependencies
import dev.karmakat.tbmieux.work.GtfsWorkerDependenciesProvider
import dev.karmakat.tbmieux.work.ReferentielScheduler
import dev.karmakat.tbmieux.work.ReferentielWorkerDependencies
import dev.karmakat.tbmieux.work.ReferentielWorkerDependenciesProvider
import dev.karmakat.tbmieux.widget.WidgetDependencies
import dev.karmakat.tbmieux.widget.anyWidgetLive
import dev.karmakat.tbmieux.widget.WidgetDependenciesProvider
import dev.karmakat.tbmieux.widget.UnlockReceiver
import dev.karmakat.tbmieux.widget.WidgetRedrawObserver
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

open class TbmieuxApplication : Application(), ReferentielWorkerDependenciesProvider, GtfsWorkerDependenciesProvider, WidgetDependenciesProvider {

    lateinit var container: AppContainer
        private set

    override val referentielWorkerDependencies: ReferentielWorkerDependencies get() = container

    override val gtfsWorkerDependencies: GtfsWorkerDependencies get() = container

    override val widgetDependencies: WidgetDependencies get() = container

    /** Récepteur de déverrouillage (conservé pour les tests). */
    var unlockReceiver: UnlockReceiver? = null
        private set

    /** Tâches de démarrage en arrière-plan (les tests attendent leur fin : le recoupement des favoris y est). */
    var startupJob: Job? = null
        private set

    private val applicationScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    /** Point d'extension des tests : un conteneur dont le client HTTP n'atteint jamais le réseau. */
    protected open fun createContainer(): AppContainer = AppContainer(this)

    override fun onCreate() {
        super.onCreate()
        container = createContainer()
        // Le widget suit le cache : favori supprimé / ajouté / réordonné, passages actualisés par l'application.
        WidgetRedrawObserver(container).start(applicationScope)
        WidgetRedrawObserver(container).startTrips(applicationScope)
        // Déverrouillage du téléphone : actualise les widgets (rien s'il n'y en a pas). Enregistrement dynamique, sans permission.
        try {
            unlockReceiver = UnlockReceiver.register(this, container)
        } catch (e: RuntimeException) {
            Log.e(TAG, "Enregistrement du récepteur de déverrouillage impossible", e)
        }
        // Accès base et WorkManager hors du thread principal ; une erreur de planification ne doit pas faire planter l'application.
        startupJob = applicationScope.launch(Dispatchers.IO) {
            try {
                ReferentielScheduler(this@TbmieuxApplication).schedule(container.referentielRepository.needsRefresh())
            } catch (e: Exception) {
                Log.e(TAG, "Planification de la mise à jour des référentiels impossible", e)
            }
            try {
                // GTFS statique (carte) : extrait embarqué importé d'abord si la base est vide (même sans réseau), puis une vérification par jour.
                // L'import d'abord : il ne doit pas dépendre de la disponibilité de WorkManager.
                val downloadDue = container.prepareGtfs()
                GtfsScheduler(this@TbmieuxApplication).schedule(downloadDue)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Planification de la mise à jour du GTFS impossible", e)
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
                // Favoris existants -> trajets (une seule fois, idempotent, sans toucher aux favoris).
                container.convertFavoritesToTrips()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Conversion des favoris en trajets impossible", e)
            }
            try {
                // Après une mise à jour de l'application ou une restauration : la périodique doit exister tant qu'un widget est posé.
                if (container.anyWidgetLive()) container.widgetScheduler.ensurePeriodic()
            } catch (e: Exception) {
                Log.e(TAG, "Planification de l'actualisation des widgets impossible", e)
            }
        }
    }

    private companion object {
        const val TAG = "TbmieuxApplication"
    }
}
