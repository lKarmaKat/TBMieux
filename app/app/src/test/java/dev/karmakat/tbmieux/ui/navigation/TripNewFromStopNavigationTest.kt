package dev.karmakat.tbmieux.ui.navigation

import androidx.compose.material3.Text
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import dev.karmakat.tbmieux.domain.TripPrefill
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * Arguments de la route « nouveau trajet depuis la carte » : la route réelle (`Routes.tripNewFromStop`) et ses arguments réels
 * (`TRIP_NEW_FROM_STOP_ARGUMENTS`) traversent le vrai `NavController` ; les références doivent ressortir à l'identique, même avec
 * les caractères qui cassent une chaîne de requête.
 */
@RunWith(RobolectricTestRunner::class)
class TripNewFromStopNavigationTest {
    @get:Rule
    val compose = createComposeRule()

    private lateinit var navController: NavHostController

    private fun setGraph() {
        compose.setContent {
            navController = rememberNavController()
            NavHost(navController, startDestination = Routes.MAP) {
                composable(Routes.MAP) { Text("carte") }
                composable(Routes.TRIP_NEW_FROM_STOP, arguments = TRIP_NEW_FROM_STOP_ARGUMENTS) { Text("édition") }
            }
        }
    }

    private fun roundTrip(prefill: TripPrefill): Triple<String?, String?, String?> {
        setGraph()
        compose.runOnUiThread { navController.navigate(Routes.tripNewFromStop(prefill)) }
        compose.waitForIdle()
        assertEquals(Routes.TRIP_NEW_FROM_STOP, navController.currentBackStackEntry?.destination?.route)
        val args = navController.currentBackStackEntry?.arguments
        return Triple(
            args?.getString(Routes.TRIP_NEW_FROM_STOP_BOARD_ARG),
            args?.getString(Routes.TRIP_NEW_FROM_STOP_LINE_ARG),
            args?.getString(Routes.TRIP_NEW_FROM_STOP_DIRECTION_ARG),
        )
    }

    @Test
    fun `references ordinaires - ressortent a l'identique`() {
        val prefill = TripPrefill("bordeaux:StopPoint:BP:1234:LOC", "bordeaux:Line:59", "1")
        assertEquals(Triple(prefill.boardStopRef, prefill.lineRef, prefill.directionRef), roundTrip(prefill))
    }

    @Test
    fun `references avec & = % + et barre oblique - ressortent a l'identique, sans fuite d'un argument dans l'autre`() {
        val prefill = TripPrefill("a&b=c%20d+e/f?g#h", "L&line=9/%2B+x", "dir=1&board=zz")
        assertEquals(Triple(prefill.boardStopRef, prefill.lineRef, prefill.directionRef), roundTrip(prefill))
    }

    @Test
    fun `references avec espace, accent et pourcentage deja encode - ressortent a l'identique`() {
        val prefill = TripPrefill("Manège 1%2F2", "Ligne é+ü", "%41")
        assertEquals(Triple(prefill.boardStopRef, prefill.lineRef, prefill.directionRef), roundTrip(prefill))
    }

    @Test
    fun `route sans arguments - destination atteinte avec des arguments nuls (nouveau trajet ordinaire)`() {
        setGraph()
        compose.runOnUiThread { navController.navigate("trip-new-from-stop") }
        compose.waitForIdle()
        assertNull(navController.currentBackStackEntry?.arguments?.getString(Routes.TRIP_NEW_FROM_STOP_BOARD_ARG))
    }
}
