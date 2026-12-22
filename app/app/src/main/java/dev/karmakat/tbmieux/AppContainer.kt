package dev.karmakat.tbmieux

import android.content.Context
import android.util.Log
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.preferencesDataStoreFile
import dev.karmakat.tbmieux.data.api.TbmApi
import dev.karmakat.tbmieux.data.api.DemoApiInterceptor
import dev.karmakat.tbmieux.data.api.DemoMode
import dev.karmakat.tbmieux.data.api.TbmApiFactory
import dev.karmakat.tbmieux.data.db.TbmDatabase
import dev.karmakat.tbmieux.data.repository.AlertRepository
import dev.karmakat.tbmieux.data.repository.DepartureRepository
import dev.karmakat.tbmieux.data.repository.EstimatedTimetableRepository
import dev.karmakat.tbmieux.data.repository.VehiclePositionRepository
import dev.karmakat.tbmieux.domain.VehiclePositionSource
import dev.karmakat.tbmieux.domain.ComputeTripResults
import dev.karmakat.tbmieux.domain.TimetableSource
import dev.karmakat.tbmieux.domain.SwitchableClock
import dev.karmakat.tbmieux.ui.trips.TripResultsProvider
import dev.karmakat.tbmieux.domain.ConvertFavoritesToTrips
import dev.karmakat.tbmieux.data.repository.DataStoreFavoriteConversionState
import dev.karmakat.tbmieux.data.repository.ReferentielRepository
import dev.karmakat.tbmieux.data.repository.GtfsRefreshOutcome
import dev.karmakat.tbmieux.data.repository.GtfsRepository
import dev.karmakat.tbmieux.data.repository.GtfsTimetableRepository
import dev.karmakat.tbmieux.domain.ScheduleSource
import dev.karmakat.tbmieux.data.repository.DataStoreLastStopStore
import dev.karmakat.tbmieux.domain.LastStopStore
import dev.karmakat.tbmieux.domain.LocationProvider
import dev.karmakat.tbmieux.data.location.AndroidLocationProvider
import dev.karmakat.tbmieux.ui.map.MapSurface
import dev.karmakat.tbmieux.data.gtfs.GtfsFiles
import dev.karmakat.tbmieux.work.GtfsRefresher
import dev.karmakat.tbmieux.work.GtfsWorkerDependencies
import java.io.IOException
import kotlinx.coroutines.CancellationException
import dev.karmakat.tbmieux.data.repository.RoomAlertCache
import dev.karmakat.tbmieux.data.repository.RoomDepartureCache
import dev.karmakat.tbmieux.data.repository.RoomLineDirectory
import dev.karmakat.tbmieux.data.repository.RoomFavoriteRepository
import dev.karmakat.tbmieux.data.repository.RoomTripRepository
import dev.karmakat.tbmieux.domain.Trip
import dev.karmakat.tbmieux.domain.TripRepository
import dev.karmakat.tbmieux.domain.TripResult
import dev.karmakat.tbmieux.domain.TripResultsStore
import dev.karmakat.tbmieux.widget.TripWidgetDependencies
import dev.karmakat.tbmieux.widget.TripsWidget
import dev.karmakat.tbmieux.widget.systemLiveTripWidgetIds
import dev.karmakat.tbmieux.data.repository.StopCatalogRepository
import dev.karmakat.tbmieux.domain.AlertCache
import dev.karmakat.tbmieux.domain.DepartureCache
import dev.karmakat.tbmieux.domain.DelayedDepartureSource
import dev.karmakat.tbmieux.domain.DelayScopedDepartureSource
import dev.karmakat.tbmieux.domain.DepartureSource
import dev.karmakat.tbmieux.domain.DirectionResolver
import dev.karmakat.tbmieux.domain.FavoriteRepository
import dev.karmakat.tbmieux.domain.LineDirectory
import dev.karmakat.tbmieux.domain.RefreshAlerts
import dev.karmakat.tbmieux.domain.RefreshDepartures
import dev.karmakat.tbmieux.domain.ReferentielDownloadState
import dev.karmakat.tbmieux.domain.SuspectDirectionTracker
import dev.karmakat.tbmieux.domain.StopCatalog
import dev.karmakat.tbmieux.data.repository.RoomWidgetConfigRepository
import dev.karmakat.tbmieux.domain.WidgetConfigRepository
import dev.karmakat.tbmieux.widget.BatteryBannerPreferences
import dev.karmakat.tbmieux.widget.BatteryOptimizationHelper
import dev.karmakat.tbmieux.widget.DataStoreBatteryBannerPreferences
import dev.karmakat.tbmieux.widget.DataStoreWidgetRefreshState
import dev.karmakat.tbmieux.widget.InMemoryPendingWidgetPin
import dev.karmakat.tbmieux.widget.LiveWidgetIds
import dev.karmakat.tbmieux.widget.PendingWidgetPin
import dev.karmakat.tbmieux.widget.SystemWidgetPinner
import dev.karmakat.tbmieux.widget.WidgetPinner
import dev.karmakat.tbmieux.widget.TbmieuxWidget
import dev.karmakat.tbmieux.widget.WidgetDependencies
import dev.karmakat.tbmieux.widget.WidgetRefreshState
import dev.karmakat.tbmieux.widget.WidgetUpdater
import dev.karmakat.tbmieux.widget.systemLiveWidgetIds
import dev.karmakat.tbmieux.work.WidgetRefresher
import dev.karmakat.tbmieux.work.WidgetScheduler
import dev.karmakat.tbmieux.work.WidgetWorkScheduler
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
class AppContainer(
    context: Context,
    /** Fabrique du client HTTP ; les tests y injectent un client qui échoue localement (aucun appel à l'API TBM). */
    okHttpClientFactory: () -> OkHttpClient = {
        TbmApiFactory.createOkHttpClient(userAgent = "TBMieux/${BuildConfig.VERSION_NAME}").withDemoMode(context)
    },
    /** Client du GTFS statique (téléchargement de ~23 Mo) ; les tests y injectent lui aussi un client hors ligne. */
    gtfsHttpClientFactory: () -> OkHttpClient = {
        TbmApiFactory.createGtfsOkHttpClient(userAgent = "TBMieux/${BuildConfig.VERSION_NAME}").withDemoMode(context)
    },
) : ReferentielWorkerDependencies, GtfsWorkerDependencies, WidgetDependencies {
    private val appContext = context.applicationContext

    val okHttpClient: OkHttpClient by lazy(okHttpClientFactory)

    val gtfsHttpClient: OkHttpClient by lazy(gtfsHttpClientFactory)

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

    // --- GTFS statique et carte (C1) --------------------------------------------------------------------------

    /** Extrait de GTFS embarqué (assets `gtfs/`) : repli si le téléchargement est impossible. */
    private fun embeddedGtfs(): GtfsFiles = GtfsFiles { name ->
        try {
            appContext.assets.open("gtfs/$name")
        } catch (e: IOException) {
            null
        }
    }

    val gtfsRepository: GtfsRepository by lazy {
        GtfsRepository(
            client = gtfsHttpClient,
            dao = database.gtfsDao(),
            dataStore = dataStore,
            clock = clock,
            cacheDir = appContext.cacheDir,
            embedded = ::embeddedGtfs,
        )
    }

    /** Mise à jour du GTFS ; en cas d'échec avec une base vide, l'extrait embarqué prend le relais (l'erreur est quand même levée : nouvel essai). */
    override val gtfsRefresher: GtfsRefresher = GtfsRefresher {
        try {
            gtfsRepository.refresh()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            try {
                gtfsRepository.loadEmbeddedIfEmpty()
            } catch (inner: CancellationException) {
                throw inner
            } catch (inner: Exception) {
                e.addSuppressed(inner)
            }
            throw e
        }
    }

    /**
     * Démarrage : si la base GTFS est vide, importe l'extrait embarqué tout de suite (sans réseau), puis dit si un téléchargement est dû.
     * À appeler hors du thread principal. Une erreur d'import n'empêche pas la planification.
     */
    suspend fun prepareGtfs(): Boolean {
        try {
            if (gtfsRepository.isEmpty()) gtfsRepository.loadEmbeddedIfEmpty()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e("AppContainer", "Import de l'extrait GTFS embarqué impossible", e)
        }
        return gtfsRepository.needsRefresh()
    }

    /**
     * « Réessayer » de l'écran des horaires : télécharge et importe le GTFS maintenant (action explicite, hors plafond quotidien).
     * Remplaçable en test ; l'échec est levé (le cache est intact) et traité par l'appelant.
     */
    @Volatile
    var retryGtfsImportOverride: (suspend () -> Boolean)? = null

    val retryGtfsImport: suspend () -> Boolean = {
        retryGtfsImportOverride?.invoke() ?: (gtfsRepository.refresh(force = true) == GtfsRefreshOutcome.Updated)
    }

    /** Dernier arrêt dont la fiche a été ouverte : centre de la carte tant que « Ma position » n'a pas été touchée (C3). */
    val lastStopStore: LastStopStore by lazy { DataStoreLastStopStore(dataStore) }

    /**
     * Vue de carte remplaçable (tests de câblage seulement) : `null` en production, qui affiche MapLibre. MapLibre natif ne tourne
     * pas sous Robolectric.
     */
    @Volatile
    var mapSurfaceOverride: MapSurface? = null

    /** Position ponctuelle remplaçable (tests seulement) ; `null` en production : `LocationManager`, sans Google Play Services. */
    @Volatile
    var locationProviderOverride: LocationProvider? = null

    /**
     * Position de l'utilisateur (C3) : demandée seulement quand il touche « Ma position », une seule fois à chaque toucher.
     * Jamais appelée au lancement ni à l'ouverture de la carte.
     */
    val locationProvider: LocationProvider by lazy {
        val real = AndroidLocationProvider(appContext)
        LocationProvider { (locationProviderOverride ?: real).currentLocation() }
    }

    /** Passages de la fiche d'arrêt remplaçables (tests seulement) ; `null` en production : `stop-monitoring`. */
    @Volatile
    var mapDepartureSourceOverride: DepartureSource? = null

    /** Rayon des arrêts proches de la carte (tests de câblage au scénario étalé sur des kilomètres) ; `null` : [dev.karmakat.tbmieux.domain.NearbyDefaults.RADIUS_METERS]. */
    @Volatile
    var nearbyRadiusOverride: Int? = null

    /** Source des passages de la fiche d'arrêt : une requête `stop-monitoring` par arrêt ouvert, sans cache (règles de S3 à l'affichage). */
    val mapDepartureSource: DepartureSource by lazy {
        val real = delayedAwareDepartureSource
        DepartureSource { stop, line -> (mapDepartureSourceOverride ?: real).fetch(stop, line) }
    }

    val departureRepository: DepartureRepository by lazy { DepartureRepository(tbmApi) }

    /** stop-monitoring complété par les bus en retard (théorique échue, prévue à venir) lus dans estimated-timetable. */
    val delayedAwareDepartureSource: DelayedDepartureSource by lazy {
        DelayedDepartureSource(departureRepository.asRefreshSource(), estimatedTimetableRepository, clock)
    }

    /** Horaires théoriques du GTFS (cran plein écran de la fiche, détail d'une course : C2). */
    val gtfsTimetable: GtfsTimetableRepository by lazy { GtfsTimetableRepository(database.gtfsDao(), isEmbedded = { gtfsRepository.source() == GtfsRepository.SOURCE_EMBEDDED }) }

    /** Horaires de la fiche d'arrêt remplaçables (tests seulement) ; `null` en production : le GTFS stocké. */
    @Volatile
    var mapScheduleOverride: ScheduleSource? = null

    val mapSchedule: ScheduleSource by lazy {
        object : ScheduleSource {
            private val current: ScheduleSource get() = mapScheduleOverride ?: gtfsTimetable
            override suspend fun isAvailable() = current.isAvailable()
            override suspend fun isPartial() = current.isPartial()
            override suspend fun passagesOn(stopRef: String, lineRef: String, directionRef: String, date: java.time.LocalDate) =
                current.passagesOn(stopRef, lineRef, directionRef, date)
            override suspend fun course(tripId: Long, boardingStopIndex: Int?) = current.course(tripId, boardingStopIndex)
            override suspend fun stopSequences(lineRef: String, directionRef: String) = current.stopSequences(lineRef, directionRef)
        }
    }

    /** Horloge unique de l'application (tous les calculs de temps passent par elle ; remplaçable en test). */
    override val clock: Clock = SwitchableClock()

    override val departureCache: DepartureCache by lazy { RoomDepartureCache(database.departureCacheDao()) }

    /** Une seule instance : deux actualisations simultanées (écrans, plus tard widgets) s'exécutent l'une après l'autre. */
    override val refreshDepartures: RefreshDepartures by lazy {
        val real = delayedAwareDepartureSource
        // Même remplacement que la fiche (tests de câblage seulement) ; hors test, la source à retards de la fusion reste celle-ci.
        val source = object : DelayScopedDepartureSource {
            override suspend fun fetch(stopPointRef: String, lineRef: String?) = (mapDepartureSourceOverride ?: real).fetch(stopPointRef, lineRef)
            override suspend fun fetchDelayScoped(stopPointRef: String, delayLines: Set<String>) =
                mapDepartureSourceOverride?.fetch(stopPointRef, null) ?: real.fetchDelayScoped(stopPointRef, delayLines)
        }
        RefreshDepartures(source, departureCache, favoriteRepository, clock)
    }

    /** Horaires de course (S9b) : cache mémoire de 60 s, requête mutualisée, chargé à la demande seulement. */
    val estimatedTimetableRepository: EstimatedTimetableRepository by lazy { EstimatedTimetableRepository(tbmApi, clock) }

    /** Positions des bus remplaçables (tests seulement) ; `null` en production : le flux GTFS-Realtime. */
    @Volatile
    var vehiclePositionSourceOverride: VehiclePositionSource? = null

    /** Positions des bus (C5) : un seul dépôt, donc un seul téléchargement et un cache de 15 s pour tous les écrans. */
    val vehiclePositions: VehiclePositionSource by lazy {
        val real = VehiclePositionRepository(TbmApiFactory.createVehiclePositionsApi(okHttpClient), clock)
        VehiclePositionSource { (vehiclePositionSourceOverride ?: real).current() }
    }

    /**
     * Sources des trajets remplaçables (tests de câblage seulement) : `null` en production, qui passe alors par le réseau.
     * Lues à chaque appel, donc substituables après la construction du cas d'usage.
     */
    @Volatile
    var tripDepartureSourceOverride: DepartureSource? = null

    @Volatile
    var tripTimetableSourceOverride: TimetableSource? = null

    /** Calcul des résultats de trajets (S9b), à la demande ; une seule instance pour partager le plafond de 3 requêtes. */
    val computeTripResults: ComputeTripResults by lazy {
        val departures = departureRepository.asRefreshSource()
        ComputeTripResults(
            departures = DepartureSource { stop, line -> (tripDepartureSourceOverride ?: departures).fetch(stop, line) },
            timetables = TimetableSource { line, direction ->
                (tripTimetableSourceOverride ?: estimatedTimetableRepository).timetable(line, direction)
            },
            clock = clock,
        )
    }

    /** Résultats de trajets pour le détail (S9b). */
    val tripResultsProvider: TripResultsProvider by lazy { TripResultsProvider { computeTripResults(it) } }

    /** Compteur en mémoire du « sens à vérifier », partagé par la liste (E1) et le détail (E3). */
    val suspectDirectionTracker = SuspectDirectionTracker()

    val alertRepository: AlertRepository by lazy { AlertRepository(tbmApi) }

    override val alertCache: AlertCache by lazy { RoomAlertCache(database) }

    /** Une seule instance : le plafond de 5 min et la sérialisation des appels valent pour tous les écrans (et plus tard les widgets). */
    override val refreshAlerts: RefreshAlerts by lazy { RefreshAlerts(alertRepository.asRefreshSource(), alertCache, clock) }

    val lineDirectory: LineDirectory by lazy { RoomLineDirectory(database.referentielDao()) }

    override val favoriteRepository: FavoriteRepository by lazy { RoomFavoriteRepository(database.favoriteDao()) }

    /** Trajets (S9a) : table distincte des favoris, qui restent la source de E1 et des widgets. */
    val tripRepository: TripRepository by lazy { RoomTripRepository(database.tripDao()) }

    /**
     * Conversion des favoris en trajets (S9b, specs/08 §7) : une fois, au démarrage (voir `TbmieuxApplication`). Ne modifie jamais
     * les favoris.
     */
    val convertFavoritesToTrips: ConvertFavoritesToTrips by lazy {
        ConvertFavoritesToTrips(
            favorites = favoriteRepository,
            trips = tripRepository,
            state = DataStoreFavoriteConversionState(dataStore),
            nameOf = { appContext.getString(R.string.trip_converted_name, it.lineCode, it.stopName) },
        )
    }

    val stopCatalog: StopCatalog by lazy { StopCatalogRepository(database.referentielDao()) }

    val directionResolver: DirectionResolver by lazy {
        DirectionResolver(
            departureSource = DepartureSource { stopPointRef, lineRef ->
                departureRepository.fetchDepartures(stopPointRef, lineRef)
            },
            catalog = stopCatalog,
            genericLabel = { directionRef ->
                when (directionRef) {
                    "0" -> appContext.getString(R.string.direction_generic_0)
                    "1" -> appContext.getString(R.string.direction_generic_1)
                    else -> appContext.getString(R.string.direction_generic, directionRef)
                }
            },
            genericSpoken = { directionRef ->
                when (directionRef) {
                    "0" -> appContext.getString(R.string.direction_generic_spoken_0)
                    "1" -> appContext.getString(R.string.direction_generic_spoken_1)
                    else -> appContext.getString(R.string.direction_generic_spoken, directionRef)
                }
            },
        )
    }

    // --- Widgets (S5) -------------------------------------------------------------------------------------------

    override val widgetConfig: WidgetConfigRepository by lazy { RoomWidgetConfigRepository(database.widgetConfigDao()) }

    override val widgetRefreshState: WidgetRefreshState by lazy { DataStoreWidgetRefreshState(dataStore) }

    override val liveWidgetIds: LiveWidgetIds by lazy { systemLiveWidgetIds(appContext) }

    override val widgetUpdater: WidgetUpdater = WidgetUpdater {
        try {
            TbmieuxWidget.updateAllWidgets(appContext)
        } finally {
            // Le widget des trajets est redessiné même si celui des favoris a échoué.
            TripsWidget.updateAllWidgets(appContext)
        }
    }

    /** Résultats de trajets lus par le widget des trajets (mémoire, perdus avec le processus). */
    val tripResultsStore = TripResultsStore()

    /** Widget des trajets (S9b) : mêmes planification, redessin et actualisation que celui des favoris. */
    override val tripWidget: TripWidgetDependencies by lazy {
        object : TripWidgetDependencies {
            override val tripRepository: TripRepository get() = this@AppContainer.tripRepository
            override suspend fun compute(trips: List<Trip>): List<TripResult> = computeTripResults(trips)
            override val results: TripResultsStore get() = tripResultsStore
            override val liveTripWidgetIds: LiveWidgetIds by lazy { systemLiveTripWidgetIds(appContext) }
        }
    }

    override val widgetScheduler: WidgetWorkScheduler by lazy { WidgetScheduler(appContext) }

    /** Une seule instance : le plancher entre deux actualisations forcées vaut pour tous les widgets. */
    override val widgetRefresher: WidgetRefresher by lazy { WidgetRefresher(this) }

    override val pendingWidgetPin: PendingWidgetPin = InMemoryPendingWidgetPin()

    val widgetPinner: WidgetPinner by lazy { SystemWidgetPinner(appContext, pendingWidgetPin, clock) }

    val batteryOptimizationHelper: BatteryOptimizationHelper by lazy { BatteryOptimizationHelper(appContext) }

    val batteryBannerPreferences: BatteryBannerPreferences by lazy { DataStoreBatteryBannerPreferences(dataStore) }
    val liveRefreshPreferences: dev.karmakat.tbmieux.ui.settings.LiveRefreshPreferences by lazy { dev.karmakat.tbmieux.ui.settings.DataStoreLiveRefreshPreferences(dataStore) }

    /** Relance le téléchargement des référentiels (sans doubler une exécution déjà en cours). */
    fun requestReferentielDownload() = ReferentielScheduler(appContext).schedule(refreshNow = true, replaceRunning = true)

    val referentielDownloadState: Flow<ReferentielDownloadState> by lazy {
        ReferentielScheduler(appContext).observeDownloadState()
    }
}

/** Build debug seulement : branche le mode démo hors ligne (inactif tant que le réglage n'est pas activé). */
private fun OkHttpClient.withDemoMode(context: Context): OkHttpClient {
    if (!BuildConfig.DEBUG) return this
    val app = context.applicationContext
    val demo = DemoMode(app)
    return newBuilder().addInterceptor(
        DemoApiInterceptor(
            enabled = { demo.enabled },
            readAsset = { name -> runCatching { app.assets.open(name).use { it.readBytes() } }.getOrNull() },
        ),
    ).build()
}
