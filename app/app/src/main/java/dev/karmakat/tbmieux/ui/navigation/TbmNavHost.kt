package dev.karmakat.tbmieux.ui.navigation

import androidx.compose.runtime.CompositionLocalProvider
import androidx.navigation.compose.currentBackStackEntryAsState
import dev.karmakat.tbmieux.domain.LineMode
import dev.karmakat.tbmieux.ui.common.LocalLineModes
import kotlinx.coroutines.CancellationException
import android.content.Intent
import android.net.Uri
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.navigation.NavController
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.navArgument
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import dev.karmakat.tbmieux.AppContainer
import dev.karmakat.tbmieux.BuildConfig
import dev.karmakat.tbmieux.domain.MapFocus
import dev.karmakat.tbmieux.domain.NearbyDefaults
import dev.karmakat.tbmieux.domain.PickConstraint
import dev.karmakat.tbmieux.domain.TripPrefill
import dev.karmakat.tbmieux.ui.add.AddFavoriteRoute
import dev.karmakat.tbmieux.ui.add.AddFavoriteViewModel
import dev.karmakat.tbmieux.ui.alerts.AlertsRoute
import dev.karmakat.tbmieux.ui.alerts.AlertsViewModel
import dev.karmakat.tbmieux.ui.detail.FavoriteDetailRoute
import dev.karmakat.tbmieux.ui.detail.FavoriteDetailViewModel
import dev.karmakat.tbmieux.ui.favorites.FavoritesRoute
import dev.karmakat.tbmieux.ui.favorites.BatteryBannerViewModel
import dev.karmakat.tbmieux.ui.favorites.FavoritesViewModel
import dev.karmakat.tbmieux.ui.map.MapLibreSurface
import dev.karmakat.tbmieux.ui.map.MapRoute
import dev.karmakat.tbmieux.ui.map.BusLoop
import dev.karmakat.tbmieux.ui.map.MapViewModel
import dev.karmakat.tbmieux.ui.settings.DemoModeSection
import dev.karmakat.tbmieux.ui.settings.SettingsRoute
import dev.karmakat.tbmieux.ui.settings.SettingsViewModel
import dev.karmakat.tbmieux.ui.trips.TripDetailRoute
import dev.karmakat.tbmieux.ui.trips.TripDetailViewModel
import dev.karmakat.tbmieux.ui.trips.StepStopRole
import dev.karmakat.tbmieux.ui.trips.TripEditRoute
import dev.karmakat.tbmieux.ui.trips.TripMapRoute
import dev.karmakat.tbmieux.ui.trips.TripMapViewModel
import dev.karmakat.tbmieux.ui.trips.TripEditViewModel
import dev.karmakat.tbmieux.ui.trips.TripsRoute
import dev.karmakat.tbmieux.ui.trips.TripsResultsProvider
import dev.karmakat.tbmieux.ui.trips.TripsViewModel
import dev.karmakat.tbmieux.widget.WidgetIntents

/** Clé du résultat de la carte en mode choix : identifiant de l'arrêt physique renvoyé à l'écran d'ajout d'un favori. */
const val PICKED_STOP_KEY = "picked_stop_ref"

/**
 * L'arrêt choisi revient à l'écran d'ajout (même entrée de pile) puis la carte se ferme. **Idempotent** : seule l'entrée de la carte
 * en mode choix est dépilée, donc un second événement (double toucher, rejeu) ne dépile jamais l'écran d'ajout.
 * @return vrai si le choix a été transmis.
 */
internal fun finishPick(navController: NavController, stopPointRef: String): Boolean {
    if (navController.currentBackStackEntry?.destination?.route != Routes.MAP_PICK) return false
    navController.previousBackStackEntry?.savedStateHandle?.set(PICKED_STOP_KEY, stopPointRef)
    return navController.popBackStack()
}

/** Clés des arrêts renvoyés par la carte au formulaire d'étape (« Sur la carte », C4) : une par champ. */
const val PICKED_BOARD_KEY = "picked_board_stop_ref"
const val PICKED_ALIGHT_KEY = "picked_alight_stop_ref"

/**
 * Arrêt d'étape choisi sur la carte : revient au formulaire d'étape (entrée précédente de la pile) puis la carte se ferme.
 * **Idempotent** comme [finishPick] : seule l'entrée de la carte « étape » est dépilée.
 */
internal fun finishPickStep(navController: NavController, role: StepStopRole, stopPointRef: String): Boolean {
    if (navController.currentBackStackEntry?.destination?.route != Routes.MAP_PICK_STEP) return false
    val key = if (role == StepStopRole.Board) PICKED_BOARD_KEY else PICKED_ALIGHT_KEY
    navController.previousBackStackEntry?.savedStateHandle?.set(key, stopPointRef)
    return navController.popBackStack()
}

/** Arguments de `Routes.MAP_STOP`. */
internal val MAP_STOP_ARGUMENTS = listOf(
    navArgument(Routes.FOCUS_STOP_ARG) { type = NavType.StringType; nullable = true; defaultValue = null },
    navArgument(Routes.FOCUS_LINE_ARG) { type = NavType.StringType; nullable = true; defaultValue = null },
    navArgument(Routes.FOCUS_DIRECTION_ARG) { type = NavType.StringType; nullable = true; defaultValue = null },
)

/** Arguments de `Routes.MAP_PICK_STEP` (partagés avec les tests de navigation). */
internal val MAP_PICK_STEP_ARGUMENTS = listOf(
    navArgument(Routes.PICK_LINE_ARG) { type = NavType.StringType; nullable = true; defaultValue = null },
    navArgument(Routes.PICK_DIRECTION_ARG) { type = NavType.StringType; nullable = true; defaultValue = null },
    navArgument(Routes.PICK_CODE_ARG) { type = NavType.StringType; nullable = true; defaultValue = null },
    navArgument(Routes.PICK_ROLE_ARG) { type = NavType.StringType; nullable = true; defaultValue = null },
    navArgument(Routes.PICK_AFTER_ARG) { type = NavType.StringType; nullable = true; defaultValue = null },
)

/** Arguments de `Routes.TRIP_NEW_FROM_STOP` (partagés avec les tests de navigation). */
internal val TRIP_NEW_FROM_STOP_ARGUMENTS = listOf(
    navArgument(Routes.TRIP_NEW_FROM_STOP_BOARD_ARG) { type = NavType.StringType; nullable = true; defaultValue = null },
    navArgument(Routes.TRIP_NEW_FROM_STOP_LINE_ARG) { type = NavType.StringType; nullable = true; defaultValue = null },
    navArgument(Routes.TRIP_NEW_FROM_STOP_DIRECTION_ARG) { type = NavType.StringType; nullable = true; defaultValue = null },
)

object Routes {
    const val FAVORITES = "favorites"
    const val ADD_FAVORITE = "add-favorite"
    const val ALERTS = "alerts"
    const val SETTINGS = "settings"
    const val TRIPS = "trips"
    const val MAP = "map"
    const val MAP_PICK = "map-pick"
    const val TRIP_NEW = "trip-new"

    /** Carte en mode choix d'un arrêt d'étape (C4) : couple, rôle (montée ou descente) et montée déjà choisie en arguments. */
    const val PICK_LINE_ARG = "line"
    const val PICK_DIRECTION_ARG = "dir"
    const val PICK_CODE_ARG = "code"
    const val PICK_ROLE_ARG = "role"
    const val PICK_AFTER_ARG = "after"
    const val MAP_PICK_STEP = "map-pick-step?$PICK_LINE_ARG={$PICK_LINE_ARG}&$PICK_DIRECTION_ARG={$PICK_DIRECTION_ARG}&$PICK_CODE_ARG={$PICK_CODE_ARG}&$PICK_ROLE_ARG={$PICK_ROLE_ARG}&$PICK_AFTER_ARG={$PICK_AFTER_ARG}"

    fun mapPickStep(role: StepStopRole, constraint: PickConstraint): String =
        "map-pick-step?$PICK_LINE_ARG=${Uri.encode(constraint.lineRef)}&$PICK_DIRECTION_ARG=${Uri.encode(constraint.directionRef)}" +
            "&$PICK_CODE_ARG=${Uri.encode(constraint.lineCode)}&$PICK_ROLE_ARG=${if (role == StepStopRole.Alight) "alight" else "board"}" +
            (constraint.afterStopRef?.let { "&$PICK_AFTER_ARG=${Uri.encode(it)}" } ?: "")

    /** Carte ouverte sur la fiche d'un favori (C4, « Voir sur la carte » de E3) : arrêt, ligne et sens en arguments. */
    const val FOCUS_STOP_ARG = "stop"
    const val FOCUS_LINE_ARG = "line"
    const val FOCUS_DIRECTION_ARG = "dir"
    const val MAP_STOP = "map-stop?$FOCUS_STOP_ARG={$FOCUS_STOP_ARG}&$FOCUS_LINE_ARG={$FOCUS_LINE_ARG}&$FOCUS_DIRECTION_ARG={$FOCUS_DIRECTION_ARG}"

    fun mapStop(focus: MapFocus) =
        "map-stop?$FOCUS_STOP_ARG=${Uri.encode(focus.stopPointRef)}&$FOCUS_LINE_ARG=${Uri.encode(focus.lineRef)}&$FOCUS_DIRECTION_ARG=${Uri.encode(focus.directionRef)}"

    const val TRIP_MAP = "trip-map/{tripId}"

    fun tripMap(id: Long) = "trip-map/$id"

    /** Nouveau trajet préremplie depuis la carte (« + Trajet », « Ajouter à un trajet ») : montée, ligne et sens en arguments. */
    const val TRIP_NEW_FROM_STOP_BOARD_ARG = "board"
    const val TRIP_NEW_FROM_STOP_LINE_ARG = "line"
    const val TRIP_NEW_FROM_STOP_DIRECTION_ARG = "dir"
    const val TRIP_NEW_FROM_STOP = "trip-new-from-stop?$TRIP_NEW_FROM_STOP_BOARD_ARG={$TRIP_NEW_FROM_STOP_BOARD_ARG}&$TRIP_NEW_FROM_STOP_LINE_ARG={$TRIP_NEW_FROM_STOP_LINE_ARG}&$TRIP_NEW_FROM_STOP_DIRECTION_ARG={$TRIP_NEW_FROM_STOP_DIRECTION_ARG}"

    fun tripNewFromStop(prefill: TripPrefill) =
        "trip-new-from-stop?$TRIP_NEW_FROM_STOP_BOARD_ARG=${Uri.encode(prefill.boardStopRef)}" +
            "&$TRIP_NEW_FROM_STOP_LINE_ARG=${Uri.encode(prefill.lineRef)}&$TRIP_NEW_FROM_STOP_DIRECTION_ARG=${Uri.encode(prefill.directionRef)}"
    const val TRIP_ID_ARG = "tripId"
    const val TRIP_EDIT = "trip/{$TRIP_ID_ARG}"

    fun tripEdit(id: Long) = "trip/$id"
    const val TRIP_DETAIL = "trip-detail/{$TRIP_ID_ARG}"

    fun tripDetail(id: Long) = "trip-detail/$id"
    const val FAVORITE_ID_ARG = "favoriteId"
    const val FAVORITE_DETAIL = "favorite/{$FAVORITE_ID_ARG}"

    fun favoriteDetail(id: Long) = "favorite/$id"
}

/** Ce qu'un lancement externe (clic sur un widget, écran de configuration) demande d'ouvrir. */
sealed interface AppTarget {
    /** Détail (E3) d'un favori. */
    data class OpenFavorite(val favoriteId: Long) : AppTarget

    /** Détail (S9b) d'un trajet, depuis le widget des trajets. */
    data class OpenTrip(val tripId: Long) : AppTarget

    /** Ajout d'un favori (E2). */
    data object AddFavorite : AppTarget

    /** Liste des favoris (E1) : zone « mise à jour » des widgets moyen et grand. */
    data object Home : AppTarget

    companion object {
        /** Cible demandée par [intent], `null` pour un lancement normal. */
        fun from(intent: Intent?): AppTarget? =
            WidgetIntents.favoriteIdOf(intent)?.let(::OpenFavorite)
                ?: WidgetIntents.tripIdOf(intent)?.let(::OpenTrip)
                ?: AddFavorite.takeIf { intent?.action == WidgetIntents.ACTION_ADD_FAVORITE }
                ?: Home.takeIf { intent?.action == WidgetIntents.ACTION_OPEN_APP }
    }
}

/**
 * Ouvre E3 sur [favoriteId] au-dessus de E1 : la pile revient à E1 d'abord, de sorte que « Retour » ramène à la liste et
 * qu'ouvrir un autre favori ne superpose pas deux E3.
 */
fun NavController.openFavorite(favoriteId: Long) {
    navigate(Routes.favoriteDetail(favoriteId)) {
        popUpTo(Routes.FAVORITES)
        launchSingleTop = true
    }
}

/** Ouvre le détail d'un trajet au-dessus de E1 (le retour ramène à E1, jamais deux détails superposés). */
fun NavController.openTrip(tripId: Long) {
    navigate(Routes.tripDetail(tripId)) {
        popUpTo(Routes.FAVORITES)
        launchSingleTop = true
    }
}

fun NavController.openAddFavorite() {
    navigate(Routes.ADD_FAVORITE) {
        popUpTo(Routes.FAVORITES)
        launchSingleTop = true
    }
}

/** Graphe de navigation de l'application : E1 (favoris, écran d'accueil), E2 (ajout), E3 (détail d'un favori), E4 (perturbations), E5 (réglages) et, depuis S9a, la liste des trajets et leur édition. */
@Composable
fun TbmNavHost(
    container: AppContainer,
    target: AppTarget? = null,
    onTargetHandled: () -> Unit = {},
    returnToCallerAfterAdd: Boolean = false,
    onReturnToCaller: () -> Unit = {},
) {
    val navController = rememberNavController()
    // E2 ouvert à la demande de l'écran de configuration d'un widget : sa fermeture rend la main à cet écran.
    var addOpenedByCaller by rememberSaveable { mutableStateOf(false) }
    // Lancement depuis un widget : on ouvre la destination demandée une seule fois, par-dessus E1.
    LaunchedEffect(target) {
        when (target) {
            is AppTarget.OpenFavorite -> navController.openFavorite(target.favoriteId)
            is AppTarget.OpenTrip -> navController.openTrip(target.tripId)
            AppTarget.AddFavorite -> {
                addOpenedByCaller = returnToCallerAfterAdd
                navController.openAddFavorite()
            }
            AppTarget.Home -> navController.popBackStack(Routes.FAVORITES, inclusive = false)
            null -> return@LaunchedEffect
        }
        onTargetHandled()
    }
    // Mode de chaque ligne (forme des pastilles), relu à chaque changement d'écran (le GTFS peut arriver après le lancement).
    val entry by navController.currentBackStackEntryAsState()
    var lineModes by remember { mutableStateOf(emptyMap<String, LineMode>()) }
    LaunchedEffect(entry?.destination?.route) {
        try {
            lineModes = container.gtfsRepository.lineModes()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // Formes de pastille : confort, la dernière lecture reste.
        }
    }
    CompositionLocalProvider(LocalLineModes provides lineModes) {
    NavHost(navController = navController, startDestination = Routes.FAVORITES) {
        composable(Routes.FAVORITES) {
            val viewModel: FavoritesViewModel = viewModel(
                factory = viewModelFactory {
                    initializer {
                        FavoritesViewModel(
                            favorites = container.favoriteRepository,
                            referentiel = container.referentielRepository,
                            departureCache = container.departureCache,
                            refreshDepartures = container.refreshDepartures,
                            alertCache = container.alertCache,
                            refreshAlerts = container.refreshAlerts,
                            clock = container.clock,
                            suspectTracker = container.suspectDirectionTracker,
                            liveRefresh = container.liveRefreshPreferences,
                        )
                    }
                },
            )
            val batteryBanner: BatteryBannerViewModel = viewModel(
                factory = viewModelFactory {
                    initializer {
                        BatteryBannerViewModel(
                            widgetConfig = container.widgetConfig,
                            status = container.batteryOptimizationHelper,
                            preferences = container.batteryBannerPreferences,
                        )
                    }
                },
            )
            FavoritesRoute(
                viewModel = viewModel,
                batteryBanner = batteryBanner,
                onAddFavorite = { navController.navigate(Routes.ADD_FAVORITE) },
                onOpenFavorite = { id -> navController.navigate(Routes.favoriteDetail(id)) },
                onOpenAlerts = { navController.navigate(Routes.ALERTS) { launchSingleTop = true } },
                onOpenSettings = { navController.navigate(Routes.SETTINGS) { launchSingleTop = true } },
                onOpenTrips = { navController.navigate(Routes.TRIPS) { launchSingleTop = true } },
                onOpenMap = { navController.navigate(Routes.MAP) { launchSingleTop = true } },
            )
        }
        composable(
            route = Routes.FAVORITE_DETAIL,
            arguments = listOf(navArgument(Routes.FAVORITE_ID_ARG) { type = NavType.LongType }),
        ) { entry ->
            val favoriteId = checkNotNull(entry.arguments?.getLong(Routes.FAVORITE_ID_ARG))
            val viewModel: FavoriteDetailViewModel = viewModel(
                factory = viewModelFactory {
                    initializer {
                        FavoriteDetailViewModel(
                            favoriteId = favoriteId,
                            favorites = container.favoriteRepository,
                            departureCache = container.departureCache,
                            refreshDepartures = container.refreshDepartures,
                            alertCache = container.alertCache,
                            refreshAlerts = container.refreshAlerts,
                            clock = container.clock,
                            widgetPinner = container.widgetPinner,
                            suspectTracker = container.suspectDirectionTracker,
                            liveRefresh = container.liveRefreshPreferences,
                        )
                    }
                },
            )
            FavoriteDetailRoute(
                viewModel = viewModel,
                onClose = { navController.popBackStack() },
                onShowOnMap = { favorite ->
                    navController.navigate(Routes.mapStop(MapFocus(favorite.stopPointRef, favorite.lineRef, favorite.directionRef))) { launchSingleTop = true }
                },
            )
        }
        composable(Routes.ALERTS) {
            val viewModel: AlertsViewModel = viewModel(
                factory = viewModelFactory {
                    initializer {
                        AlertsViewModel(
                            favorites = container.favoriteRepository,
                            alertCache = container.alertCache,
                            lineDirectory = container.lineDirectory,
                            refreshAlerts = container.refreshAlerts,
                            clock = container.clock,
                        )
                    }
                },
            )
            AlertsRoute(viewModel = viewModel, onBack = { navController.popBackStack() })
        }
        composable(Routes.SETTINGS) {
            val viewModel: SettingsViewModel = viewModel(
                factory = viewModelFactory {
                    initializer {
                        SettingsViewModel(
                            referentiel = container.referentielRepository,
                            batteryStatus = container.batteryOptimizationHelper,
                            bannerPreferences = container.batteryBannerPreferences,
                            liveRefreshPreferences = container.liveRefreshPreferences,
                            requestUpdate = container::requestReferentielDownload,
                            downloadState = container.referentielDownloadState,
                            lastWidgetRun = container.widgetRefreshState::lastRun,
                            lastWidgetClick = container.widgetRefreshState::lastClick,
                        )
                    }
                },
            )
            SettingsRoute(viewModel = viewModel, versionName = BuildConfig.VERSION_NAME, onBack = { navController.popBackStack() }, debugSection = if (BuildConfig.DEBUG) ({ DemoModeSection(onChanged = container::requestReferentielDownload) }) else null)
        }
        composable(Routes.TRIPS) {
            val viewModel: TripsViewModel = viewModel(
                factory = viewModelFactory { initializer {
                        TripsViewModel(
                            container.tripRepository,
                            provider = TripsResultsProvider { container.computeTripResults(it) },
                            clock = container.clock,
                        )
                    } },
            )
            TripsRoute(
                viewModel = viewModel,
                onBack = { navController.popBackStack() },
                onCreate = { navController.navigate(Routes.TRIP_NEW) { launchSingleTop = true } },
                onOpenTrip = { id -> navController.navigate(Routes.tripEdit(id)) { launchSingleTop = true } },
                onOpenDetail = { id -> navController.navigate(Routes.tripDetail(id)) { launchSingleTop = true } },
            )
        }
        composable(
            route = Routes.TRIP_DETAIL,
            arguments = listOf(navArgument(Routes.TRIP_ID_ARG) { type = NavType.LongType }),
        ) { entry ->
            val tripId = checkNotNull(entry.arguments?.getLong(Routes.TRIP_ID_ARG))
            val viewModel: TripDetailViewModel = viewModel(
                factory = viewModelFactory {
                    initializer {
                        TripDetailViewModel(
                            tripId = tripId,
                            trips = container.tripRepository,
                            provider = container.tripResultsProvider,
                            clock = container.clock,
                        )
                    }
                },
            )
            TripDetailRoute(
                viewModel = viewModel,
                onBack = { navController.popBackStack() },
                onOpenMap = { navController.navigate(Routes.tripMap(tripId)) { launchSingleTop = true } },
            )
        }
        composable(
            route = Routes.TRIP_MAP,
            arguments = listOf(navArgument(Routes.TRIP_ID_ARG) { type = NavType.LongType }),
        ) { entry ->
            val tripId = checkNotNull(entry.arguments?.getLong(Routes.TRIP_ID_ARG))
            // Même modèle de vue que le détail du trajet (onglet, départ choisi, résultats) : rien n'est recalculé en double.
            val detailOwner = remember(entry) { runCatching { navController.getBackStackEntry(Routes.tripDetail(tripId)) }.getOrNull() }
            val detailFactory = viewModelFactory {
                initializer {
                    TripDetailViewModel(tripId = tripId, trips = container.tripRepository, provider = container.tripResultsProvider, clock = container.clock)
                }
            }
            val detail: TripDetailViewModel = if (detailOwner != null) {
                viewModel(viewModelStoreOwner = detailOwner, factory = detailFactory)
            } else {
                viewModel(factory = detailFactory)
            }
            val viewModel: TripMapViewModel = viewModel(
                factory = viewModelFactory {
                    initializer {
                        TripMapViewModel(
                            detail = detail,
                            catalog = container.stopCatalog,
                            gtfs = container.gtfsRepository,
                            departures = container.mapDepartureSource,
                            clock = container.clock,
                            vehiclePositions = container.vehiclePositions,
                            busRefreshInterval = BusLoop.REFRESH_INTERVAL,
                        )
                    }
                },
            )
            val surface = container.mapSurfaceOverride ?: remember { MapLibreSurface() }
            TripMapRoute(viewModel = viewModel, surface = surface, onBack = { navController.popBackStack() })
        }
        composable(Routes.TRIP_NEW) { entry ->
            TripEditDestination(
                container, tripId = null, savedState = entry.savedStateHandle,
                onPickOnMap = { role, constraint -> navController.navigate(Routes.mapPickStep(role, constraint)) { launchSingleTop = true } },
                onClose = { navController.popBackStack() },
            )
        }
        composable(
            route = Routes.TRIP_EDIT,
            arguments = listOf(navArgument(Routes.TRIP_ID_ARG) { type = NavType.LongType }),
        ) { entry ->
            val tripId = checkNotNull(entry.arguments?.getLong(Routes.TRIP_ID_ARG))
            TripEditDestination(
                container, tripId = tripId, savedState = entry.savedStateHandle,
                onPickOnMap = { role, constraint -> navController.navigate(Routes.mapPickStep(role, constraint)) { launchSingleTop = true } },
                onClose = { navController.popBackStack() },
            )
        }
        composable(
            route = Routes.TRIP_NEW_FROM_STOP,
            arguments = TRIP_NEW_FROM_STOP_ARGUMENTS,
        ) { entry ->
            val board = entry.arguments?.getString(Routes.TRIP_NEW_FROM_STOP_BOARD_ARG)
            val line = entry.arguments?.getString(Routes.TRIP_NEW_FROM_STOP_LINE_ARG)
            val direction = entry.arguments?.getString(Routes.TRIP_NEW_FROM_STOP_DIRECTION_ARG)
            // Arguments incomplets : un nouveau trajet ordinaire, jamais un plantage.
            val prefill = if (board != null && line != null && direction != null) TripPrefill(board, line, direction) else null
            TripEditDestination(
                container, tripId = null, prefill = prefill, savedState = entry.savedStateHandle,
                onPickOnMap = { role, constraint -> navController.navigate(Routes.mapPickStep(role, constraint)) { launchSingleTop = true } },
                onClose = { navController.popBackStack() },
            )
        }
        composable(Routes.MAP) {
            MapDestination(
                container,
                pickMode = false,
                onBack = { navController.popBackStack() },
                onPicked = {},
                onAddToTrip = { navController.navigate(Routes.tripNewFromStop(it)) { launchSingleTop = true } },
            )
        }
        composable(Routes.MAP_STOP, arguments = MAP_STOP_ARGUMENTS) { entry ->
            val stop = entry.arguments?.getString(Routes.FOCUS_STOP_ARG)
            val line = entry.arguments?.getString(Routes.FOCUS_LINE_ARG)
            val direction = entry.arguments?.getString(Routes.FOCUS_DIRECTION_ARG)
            // Arguments incomplets : la carte libre (jamais de plantage).
            val focus = if (stop != null && line != null && direction != null) MapFocus(stop, line, direction) else null
            MapDestination(
                container,
                pickMode = false,
                focus = focus,
                onBack = { navController.popBackStack() },
                onPicked = {},
                onAddToTrip = { navController.navigate(Routes.tripNewFromStop(it)) { launchSingleTop = true } },
            )
        }
        composable(Routes.MAP_PICK_STEP, arguments = MAP_PICK_STEP_ARGUMENTS) { entry ->
            val line = entry.arguments?.getString(Routes.PICK_LINE_ARG)
            val direction = entry.arguments?.getString(Routes.PICK_DIRECTION_ARG)
            val code = entry.arguments?.getString(Routes.PICK_CODE_ARG)
            val role = if (entry.arguments?.getString(Routes.PICK_ROLE_ARG) == "alight") StepStopRole.Alight else StepStopRole.Board
            val after = entry.arguments?.getString(Routes.PICK_AFTER_ARG)
            // Arguments incomplets : la carte de choix ordinaire (jamais de plantage).
            val constraint = if (line != null && direction != null) {
                PickConstraint(line, direction, code ?: "", alight = role == StepStopRole.Alight, afterStopRef = after)
            } else {
                null
            }
            MapDestination(
                container,
                pickMode = true,
                pickConstraint = constraint,
                onBack = { navController.popBackStack() },
                onPicked = { ref -> finishPickStep(navController, role, ref) },
            )
        }
        composable(Routes.MAP_PICK) {
            MapDestination(
                container,
                pickMode = true,
                onBack = { navController.popBackStack() },
                onPicked = { ref -> finishPick(navController, ref) },
            )
        }
        composable(Routes.ADD_FAVORITE) { entry ->
            val viewModel: AddFavoriteViewModel = viewModel(
                factory = viewModelFactory {
                    initializer {
                        AddFavoriteViewModel(
                            catalog = container.stopCatalog,
                            directionResolver = container.directionResolver,
                            favorites = container.favoriteRepository,
                            requestReferentielDownload = container::requestReferentielDownload,
                            downloadState = container.referentielDownloadState,
                            schedule = container.mapSchedule,
                        )
                    }
                },
            )
            val picked by entry.savedStateHandle.getStateFlow<String?>(PICKED_STOP_KEY, null).collectAsStateWithLifecycle()
            LaunchedEffect(picked) {
                picked?.let {
                    viewModel.onStopPicked(it)
                    entry.savedStateHandle[PICKED_STOP_KEY] = null
                }
            }
            AddFavoriteRoute(
                viewModel = viewModel,
                onChooseOnMap = { navController.navigate(Routes.MAP_PICK) { launchSingleTop = true } },
                onClose = {
                    if (addOpenedByCaller) {
                        addOpenedByCaller = false
                        onReturnToCaller()
                    } else {
                        navController.popBackStack()
                    }
                },
            )
        }
    }
    }
}

@Composable
private fun MapDestination(
    container: AppContainer,
    pickMode: Boolean,
    onBack: () -> Unit,
    onPicked: (String) -> Unit,
    onAddToTrip: (TripPrefill) -> Unit = {},
    pickConstraint: PickConstraint? = null,
    focus: MapFocus? = null,
) {
    val viewModel: MapViewModel = viewModel(
        key = if (pickMode) "map-pick" else if (focus != null) "map-stop" else "map",
        factory = viewModelFactory {
            initializer {
                MapViewModel(
                    pickMode = pickMode,
                    catalog = container.stopCatalog,
                    directions = container.directionResolver,
                    gtfs = container.gtfsRepository,
                    departures = container.mapDepartureSource,
                    favorites = container.favoriteRepository,
                    lastStop = container.lastStopStore,
                    clock = container.clock,
                    schedule = container.mapSchedule,
                    alertCache = container.alertCache,
                    refreshAlerts = container.refreshAlerts,
                    retryImport = container.retryGtfsImport,
                    locationProvider = container.locationProvider,
                    pickConstraint = pickConstraint,
                    focus = focus,
                    departureCache = container.departureCache,
                    refreshDepartures = container.refreshDepartures,
                    nearbyRefreshInterval = MapViewModel.NEARBY_REFRESH_INTERVAL,
                    vehiclePositions = container.vehiclePositions,
                    busRefreshInterval = BusLoop.REFRESH_INTERVAL,
                    liveRefresh = container.liveRefreshPreferences,
                    nearbyRadiusMeters = container.nearbyRadiusOverride ?: NearbyDefaults.RADIUS_METERS,
                )
            }
        },
    )
    val surface = container.mapSurfaceOverride ?: remember { MapLibreSurface() }
    MapRoute(viewModel = viewModel, surface = surface, onBack = onBack, onPicked = onPicked, onAddToTrip = onAddToTrip)
}

@Composable
private fun TripEditDestination(
    container: AppContainer,
    tripId: Long?,
    onClose: () -> Unit,
    savedState: SavedStateHandle,
    onPickOnMap: (StepStopRole, PickConstraint) -> Unit,
    prefill: TripPrefill? = null,
) {
    val viewModel: TripEditViewModel = viewModel(
        factory = viewModelFactory {
            initializer {
                TripEditViewModel(
                    tripId = tripId,
                    trips = container.tripRepository,
                    catalog = container.stopCatalog,
                    directions = container.directionResolver,
                    gtfs = container.gtfsRepository,
                    schedule = container.mapSchedule,
                    prefill = prefill,
                )
            }
        },
    )
    // Arrêts renvoyés par la carte (« Sur la carte ») : posés dans le champ voulu du formulaire, une seule fois.
    val pickedBoard by savedState.getStateFlow<String?>(PICKED_BOARD_KEY, null).collectAsStateWithLifecycle()
    val pickedAlight by savedState.getStateFlow<String?>(PICKED_ALIGHT_KEY, null).collectAsStateWithLifecycle()
    LaunchedEffect(pickedBoard) {
        pickedBoard?.let {
            viewModel.onStopPicked(StepStopRole.Board, it)
            savedState[PICKED_BOARD_KEY] = null
        }
    }
    LaunchedEffect(pickedAlight) {
        pickedAlight?.let {
            viewModel.onStopPicked(StepStopRole.Alight, it)
            savedState[PICKED_ALIGHT_KEY] = null
        }
    }
    TripEditRoute(viewModel = viewModel, onClose = onClose, onPickOnMap = onPickOnMap)
}
