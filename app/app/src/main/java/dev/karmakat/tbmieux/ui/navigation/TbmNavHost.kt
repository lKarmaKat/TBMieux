package dev.karmakat.tbmieux.ui.navigation

import androidx.compose.runtime.Composable
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import dev.karmakat.tbmieux.AppContainer
import dev.karmakat.tbmieux.ui.add.AddFavoriteRoute
import dev.karmakat.tbmieux.ui.add.AddFavoriteViewModel
import dev.karmakat.tbmieux.ui.favorites.FavoritesRoute
import dev.karmakat.tbmieux.ui.favorites.FavoritesViewModel

object Routes {
    const val FAVORITES = "favorites"
    const val ADD_FAVORITE = "add-favorite"
}

/** Graphe de navigation de l'application : E1 (favoris, écran d'accueil) et E2 (ajout). */
@Composable
fun TbmNavHost(container: AppContainer) {
    val navController = rememberNavController()
    NavHost(navController = navController, startDestination = Routes.FAVORITES) {
        composable(Routes.FAVORITES) {
            val viewModel: FavoritesViewModel = viewModel(
                factory = viewModelFactory {
                    initializer { FavoritesViewModel(container.favoriteRepository, container.referentielRepository) }
                },
            )
            FavoritesRoute(viewModel = viewModel, onAddFavorite = { navController.navigate(Routes.ADD_FAVORITE) })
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
