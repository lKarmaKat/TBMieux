package dev.karmakat.tbmieux.app

import android.content.Context
import android.content.Intent
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performSemanticsAction
import androidx.test.core.app.ApplicationProvider
import androidx.work.testing.WorkManagerTestInitHelper
import dev.karmakat.tbmieux.MainActivity
import dev.karmakat.tbmieux.TbmieuxApplication
import dev.karmakat.tbmieux.domain.ActivationRange
import dev.karmakat.tbmieux.domain.Itinerary
import dev.karmakat.tbmieux.domain.Step
import dev.karmakat.tbmieux.domain.Trip
import dev.karmakat.tbmieux.testutil.awaitUntil
import dev.karmakat.tbmieux.ui.trips.tripCardTag
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.android.controller.ActivityController
import org.robolectric.shadows.ShadowLooper

/**
 * Câblage de « Mes trajets » avec la vraie `MainActivity` et le vrai graphe : E1 -> liste (entrée `trips_entry`), liste -> création
 * (TRIP_NEW), liste -> modification (TRIP_EDIT). Un oubli de `onOpenTrips` dans `FavoritesRoute` rendrait l'entrée sans effet.
 */
@RunWith(RobolectricTestRunner::class)
class TripsNavigationWiringTest {
    @get:Rule
    val compose = createEmptyComposeRule()

    private val context: Context get() = ApplicationProvider.getApplicationContext()
    private val controllers = mutableListOf<ActivityController<MainActivity>>()
    private var tripId = 0L

    @Before
    fun setUp() {
        WorkManagerTestInitHelper.initializeTestWorkManager(context)
        val container = (context as TbmieuxApplication).container
        runBlocking {
            val step = Step("L1", "1", "S1", "Manège", "0", "Mérignac", "S2", "Quinconces", 0)
            tripId = container.tripRepository.save(Trip(0, "Aller travail", 0, listOf(Itinerary(listOf(step))), ActivationRange.morning()))!!
        }
        controllers += Robolectric.buildActivity(MainActivity::class.java, Intent(context, MainActivity::class.java)).setup()
        waitForText("Mes favoris")
    }

    @After
    fun tearDown() {
        controllers.forEach { runCatching { it.pause().stop().destroy() } }
        controllers.clear()
        ShadowLooper.idleMainLooper()
    }

    private fun waitForText(text: String) = awaitUntil("« $text » affiché") {
        compose.waitForIdle()
        ShadowLooper.idleMainLooper()
        runCatching { compose.onNodeWithText(text).assertExists() }.isSuccess
    }

    private fun clickTag(tag: String) {
        compose.onNode(hasTestTag(tag)).performSemanticsAction(SemanticsActions.OnClick)
        compose.waitForIdle()
    }

    private fun openTrips() {
        clickTag("trips_entry")
        waitForText("+ Créer un trajet")
        // La carte masque ses textes (description unique) : on attend sa présence par son tag.
        awaitUntil("carte du trajet affichée") {
            compose.waitForIdle()
            ShadowLooper.idleMainLooper()
            runCatching { compose.onNode(hasTestTag(tripCardTag(tripId))).assertExists() }.isSuccess
        }
    }

    @Test
    fun `E1 - l'entree Mes trajets ouvre la liste des trajets`() {
        openTrips()
        compose.onNodeWithText("+ Créer un trajet").assertExists()
    }

    @Test
    fun `liste des trajets - Creer ouvre l'edition d'un nouveau trajet`() {
        openTrips()
        compose.onNodeWithText("+ Créer un trajet").performSemanticsAction(SemanticsActions.OnClick)
        waitForText("Nom du trajet")
        compose.onNodeWithText("Créer un trajet").assertExists()
    }

    @Test
    fun `liste des trajets - une carte ouvre l'edition de ce trajet`() {
        openTrips()
        clickTag(tripCardTag(tripId))
        waitForText("Modifier le trajet")
        compose.onNodeWithText("Supprimer ce trajet").assertExists()
    }
}
