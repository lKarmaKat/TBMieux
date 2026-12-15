package dev.karmakat.tbmieux

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.preferencesDataStoreFile
import dev.karmakat.tbmieux.data.api.TbmApi
import dev.karmakat.tbmieux.data.api.TbmApiFactory
import dev.karmakat.tbmieux.data.db.TbmDatabase
import dev.karmakat.tbmieux.data.repository.AlertRepository
import dev.karmakat.tbmieux.data.repository.DepartureRepository
import dev.karmakat.tbmieux.data.repository.ReferentielRepository
import dev.karmakat.tbmieux.data.repository.RoomAlertCache
import dev.karmakat.tbmieux.data.repository.RoomDepartureCache
import dev.karmakat.tbmieux.data.repository.RoomLineDirectory
import dev.karmakat.tbmieux.data.repository.RoomFavoriteRepository
import dev.karmakat.tbmieux.data.repository.StopCatalogRepository
import dev.karmakat.tbmieux.domain.AlertCache
import dev.karmakat.tbmieux.domain.DepartureCache
import dev.karmakat.tbmieux.domain.DepartureSource
import dev.karmakat.tbmieux.domain.DirectionResolver
import dev.karmakat.tbmieux.domain.FavoriteRepository
import dev.karmakat.tbmieux.domain.LineDirectory
import dev.karmakat.tbmieux.domain.RefreshAlerts
import dev.karmakat.tbmieux.domain.RefreshDepartures
import dev.karmakat.tbmieux.domain.ReferentielDownloadState
import dev.karmakat.tbmieux.domain.SuspectDirectionTracker
import dev.karmakat.tbmieux.domain.StopCatalog
import dev.karmakat.tbmieux.work.ReferentielScheduler
import dev.karmakat.tbmieux.work.ReferentielRefresher
import dev.karmakat.tbmieux.work.ReferentielWorkerDependencies
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import java.time.Clock
import kotlinx.coroutines.flow.Flow
import okhttp3.OkHttpClient

/** Conteneur d'injection manuel (un seul module : pas de Hilt/Koin). Tout est créé à la demande. */
class AppContainer(context: Context) : ReferentielWorkerDependencies {
    private val appContext = context.applicationContext

    val okHttpClient: OkHttpClient by lazy {
        TbmApiFactory.createOkHttpClient(userAgent = "TBMieux/${BuildConfig.VERSION_NAME}")
    }

    val tbmApi: TbmApi by lazy { TbmApiFactory.createApi(okHttpClient) }

    val database: TbmDatabase by lazy { TbmDatabase.create(appContext) }

    val dataStore: DataStore<Preferences> by lazy {
        PreferenceDataStoreFactory.create(
            scope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
            produceFile = { appContext.preferencesDataStoreFile("settings") },
        )
    }

    val referentielRepository: ReferentielRepository by lazy {
        ReferentielRepository(tbmApi, database.referentielDao(), dataStore)
    }

    override val referentielRefresher: ReferentielRefresher = ReferentielRefresher { referentielRepository.refresh() }

    val departureRepository: DepartureRepository by lazy { DepartureRepository(tbmApi) }

    /** Horloge unique de l'application (tous les calculs de temps passent par elle ; remplaçable en test). */
    val clock: Clock = Clock.systemUTC()

    val departureCache: DepartureCache by lazy { RoomDepartureCache(database.departureCacheDao()) }

    /** Une seule instance : deux actualisations simultanées (écrans, plus tard widgets) s'exécutent l'une après l'autre. */
    val refreshDepartures: RefreshDepartures by lazy {
        RefreshDepartures(departureRepository.asRefreshSource(), departureCache, favoriteRepository, clock)
    }

    /** Compteur en mémoire du « sens à vérifier », partagé par la liste (E1) et le détail (E3). */
    val suspectDirectionTracker = SuspectDirectionTracker()

    val alertRepository: AlertRepository by lazy { AlertRepository(tbmApi) }

    val alertCache: AlertCache by lazy { RoomAlertCache(database) }

    /** Une seule instance : le plafond de 5 min et la sérialisation des appels valent pour tous les écrans (et plus tard les widgets). */
    val refreshAlerts: RefreshAlerts by lazy { RefreshAlerts(alertRepository.asRefreshSource(), alertCache, clock) }

    val lineDirectory: LineDirectory by lazy { RoomLineDirectory(database.referentielDao()) }

    val favoriteRepository: FavoriteRepository by lazy { RoomFavoriteRepository(database.favoriteDao()) }

    val stopCatalog: StopCatalog by lazy { StopCatalogRepository(database.referentielDao()) }

    val directionResolver: DirectionResolver by lazy {
        DirectionResolver(
            departureSource = DepartureSource { stopPointRef, lineRef ->
                departureRepository.fetchDepartures(stopPointRef, lineRef)
            },
            catalog = stopCatalog,
            genericLabel = { directionRef -> appContext.getString(R.string.direction_generic, directionRef) },
        )
    }

    /** Relance le téléchargement des référentiels (sans doubler une exécution déjà en cours). */
    fun requestReferentielDownload() = ReferentielScheduler(appContext).schedule(refreshNow = true, replaceRunning = true)

    val referentielDownloadState: Flow<ReferentielDownloadState> by lazy {
        ReferentielScheduler(appContext).observeDownloadState()
    }
}
