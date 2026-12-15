package dev.karmakat.tbmieux.ui.navigation

import androidx.compose.runtime.Composable
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.navArgument
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import dev.karmakat.tbmieux.AppContainer
import dev.karmakat.tbmieux.ui.add.AddFavoriteRoute
import dev.karmakat.tbmieux.ui.add.AddFavoriteViewModel
import dev.karmakat.tbmieux.ui.alerts.AlertsRoute
import dev.karmakat.tbmieux.ui.alerts.AlertsViewModel
import dev.karmakat.tbmieux.ui.detail.FavoriteDetailRoute
import dev.karmakat.tbmieux.ui.detail.FavoriteDetailViewModel
import dev.karmakat.tbmieux.ui.favorites.FavoritesRoute
import dev.karmakat.tbmieux.ui.favorites.FavoritesViewModel

object Routes {
    const val FAVORITES = "favorites"
    const val ADD_FAVORITE = "add-favorite"
    const val ALERTS = "alerts"
    const val FAVORITE_ID_ARG = "favoriteId"
    const val FAVORITE_DETAIL = "favorite/{$FAVORITE_ID_ARG}"

    fun favoriteDetail(id: Long) = "favorite/$id"
}

/** Graphe de navigation de l'application : E1 (favoris, écran d'accueil), E2 (ajout), E3 (détail d'un favori) et E4 (perturbations). */
@Composable
fun TbmNavHost(container: AppContainer) {
    val navController = rememberNavController()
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
                        )
                    }
                },
            )
            FavoritesRoute(
                viewModel = viewModel,
                onAddFavorite = { navController.navigate(Routes.ADD_FAVORITE) },
                onOpenFavorite = { id -> navController.navigate(Routes.favoriteDetail(id)) },
                onOpenAlerts = { navController.navigate(Routes.ALERTS) { launchSingleTop = true } },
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
                            suspectTracker = container.suspectDirectionTracker,
                        )
                    }
                },
            )
            FavoriteDetailRoute(viewModel = viewModel, onClose = { navController.popBackStack() })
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
        composable(Routes.ADD_FAVORITE) {
            val viewModel: AddFavoriteViewModel = viewModel(
                factory = viewModelFactory {
                    initializer {
                        AddFavoriteViewModel(
                            catalog = container.stopCatalog,
                            directionResolver = container.directionResolver,
                            favorites = container.favoriteRepository,
                            requestReferentielDownload = container::requestReferentielDownload,
                            downloadState = container.referentielDownloadState,
                        )
                    }
                },
            )
            AddFavoriteRoute(viewModel = viewModel, onClose = { navController.popBackStack() })
        }
    }
}
