package dev.karmakat.tbmieux.app

import android.content.Context
import androidx.navigation.NavDestinationBuilder
import androidx.navigation.NavHostController
import androidx.navigation.NoOpNavigator
import androidx.navigation.createGraph
import androidx.test.core.app.ApplicationProvider
import dev.karmakat.tbmieux.ui.navigation.PICKED_STOP_KEY
import dev.karmakat.tbmieux.ui.navigation.Routes
import dev.karmakat.tbmieux.ui.navigation.finishPick
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** Retour de la carte en mode choix : un seul dépilement, même si l'événement arrive deux fois. */
@RunWith(RobolectricTestRunner::class)
class PickNavigationTest {

    private fun controller(): NavHostController {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val nav = NavHostController(context)
        nav.setViewModelStore(androidx.lifecycle.ViewModelStore())
        nav.navigatorProvider.addNavigator(NoOpNavigator())
        nav.graph = nav.createGraph(startDestination = Routes.FAVORITES) {
            listOf(Routes.FAVORITES, Routes.ADD_FAVORITE, Routes.MAP_PICK).forEach { route ->
                destination(NavDestinationBuilder(provider.getNavigator(NoOpNavigator::class.java), route))
            }
        }
        nav.navigate(Routes.ADD_FAVORITE)
        nav.navigate(Routes.MAP_PICK)
        return nav
    }

    @Test
    fun `deux evenements de choix - un seul depilement, l'ecran d'ajout reste affiche`() {
        val nav = controller()
        assertEquals(Routes.MAP_PICK, nav.currentBackStackEntry?.destination?.route)
        assertTrue(finishPick(nav, "bordeaux:StopPoint:BP:100:LOC"))
        assertEquals(Routes.ADD_FAVORITE, nav.currentBackStackEntry?.destination?.route)
        assertEquals("bordeaux:StopPoint:BP:100:LOC", nav.currentBackStackEntry?.savedStateHandle?.get<String>(PICKED_STOP_KEY))
        // Second événement : sans effet (ne dépile pas l'écran d'ajout, n'écrase pas le résultat).
        assertFalse(finishPick(nav, "bordeaux:StopPoint:BP:200:LOC"))
        assertEquals(Routes.ADD_FAVORITE, nav.currentBackStackEntry?.destination?.route)
        assertEquals("bordeaux:StopPoint:BP:100:LOC", nav.currentBackStackEntry?.savedStateHandle?.get<String>(PICKED_STOP_KEY))
        assertEquals(Routes.FAVORITES, nav.previousBackStackEntry?.destination?.route)
    }

    @Test
    fun `hors de la carte en mode choix - aucun effet`() {
        val nav = controller()
        nav.popBackStack()
        assertFalse(finishPick(nav, "x"))
        assertEquals(Routes.ADD_FAVORITE, nav.currentBackStackEntry?.destination?.route)
    }
}
