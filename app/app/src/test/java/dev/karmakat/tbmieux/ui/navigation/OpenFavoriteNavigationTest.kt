package dev.karmakat.tbmieux.ui.navigation

import androidx.compose.material3.Text
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * Câblage « clic sur le widget → E3 du favori ciblé » côté navigation : mêmes routes et mêmes arguments que `TbmNavHost`
 * (le graphe réel exige un `AppContainer` et du réseau ; les extensions testées ici sont celles qu'il utilise).
 */
@RunWith(RobolectricTestRunner::class)
class OpenFavoriteNavigationTest {
    @get:Rule
    val compose = createComposeRule()

    private lateinit var navController: NavHostController

    private fun setGraph() {
        compose.setContent {
            navController = rememberNavController()
            NavHost(navController, startDestination = Routes.FAVORITES) {
                composable(Routes.FAVORITES) { Text("E1") }
                composable(
                    route = Routes.FAVORITE_DETAIL,
                    arguments = listOf(navArgument(Routes.FAVORITE_ID_ARG) { type = NavType.LongType }),
                ) { entry: NavBackStackEntry -> Text("E3 ${entry.arguments?.getLong(Routes.FAVORITE_ID_ARG)}") }
                composable(Routes.ADD_FAVORITE) { Text("E2") }
            }
        }
    }

    private fun currentRoute() = navController.currentBackStackEntry?.destination?.route
    private fun currentFavoriteId() = navController.currentBackStackEntry?.arguments?.getLong(Routes.FAVORITE_ID_ARG)

    @Test
    fun `ouvrir un favori affiche E3 de ce favori par-dessus E1`() {
        setGraph()
        compose.runOnUiThread { navController.openFavorite(42) }
        compose.waitForIdle()
        assertEquals(Routes.FAVORITE_DETAIL, currentRoute())
        assertEquals(42L, currentFavoriteId())
        compose.onNodeWithTextExists("E3 42")
        compose.runOnUiThread { navController.popBackStack() }
        compose.waitForIdle()
        assertEquals("Retour ramène à la liste", Routes.FAVORITES, currentRoute())
    }

    @Test
    fun `ouvrir un autre favori remplace E3 au lieu de l'empiler`() {
        setGraph()
        compose.runOnUiThread { navController.openFavorite(1) }
        compose.waitForIdle()
        compose.runOnUiThread { navController.openFavorite(2) }
        compose.waitForIdle()
        assertEquals(2L, currentFavoriteId())
        compose.runOnUiThread { navController.popBackStack() }
        compose.waitForIdle()
        assertEquals(Routes.FAVORITES, currentRoute())
    }

    @Test
    fun `le meme favori deux fois ne cree pas deux ecrans`() {
        setGraph()
        compose.runOnUiThread { navController.openFavorite(5) }
        compose.waitForIdle()
        compose.runOnUiThread { navController.openFavorite(5) }
        compose.waitForIdle()
        compose.runOnUiThread { navController.popBackStack() }
        compose.waitForIdle()
        assertEquals(Routes.FAVORITES, currentRoute())
    }

    @Test
    fun `l'ajout de favori demande par la configuration ouvre E2`() {
        setGraph()
        compose.runOnUiThread { navController.openAddFavorite() }
        compose.waitForIdle()
        assertEquals(Routes.ADD_FAVORITE, currentRoute())
    }

    private fun androidx.compose.ui.test.junit4.ComposeContentTestRule.onNodeWithTextExists(text: String) {
        onNode(androidx.compose.ui.test.hasText(text)).assertExists()
    }
}
