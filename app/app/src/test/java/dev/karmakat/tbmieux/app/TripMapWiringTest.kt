package dev.karmakat.tbmieux.app

import android.content.Context
import android.content.Intent
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performSemanticsAction
import androidx.test.core.app.ApplicationProvider
import androidx.work.testing.WorkManagerTestInitHelper
import dev.karmakat.tbmieux.MainActivity
import dev.karmakat.tbmieux.TbmieuxApplication
import dev.karmakat.tbmieux.domain.ActivationRange
import dev.karmakat.tbmieux.domain.Departure
import dev.karmakat.tbmieux.domain.DepartureBatch
import dev.karmakat.tbmieux.domain.DepartureSource
import dev.karmakat.tbmieux.domain.SwitchableClock
import dev.karmakat.tbmieux.testutil.FakeMapSurface
import dev.karmakat.tbmieux.testutil.TestClock
import dev.karmakat.tbmieux.testutil.TripMapScenario
import dev.karmakat.tbmieux.testutil.TripScenario
import dev.karmakat.tbmieux.testutil.at
import dev.karmakat.tbmieux.testutil.awaitUntil
import dev.karmakat.tbmieux.ui.trips.TRIP_FOOTER_TAG
import dev.karmakat.tbmieux.ui.trips.TRIP_MAP_BACK_TAG
import dev.karmakat.tbmieux.ui.trips.TRIP_MAP_MESSAGE_TAG
import dev.karmakat.tbmieux.ui.trips.TRIP_MAP_NEXT_TAG
import dev.karmakat.tbmieux.ui.trips.TRIP_MAP_SCREEN_TAG
import dev.karmakat.tbmieux.ui.trips.TRIP_NEXT_TAG
import dev.karmakat.tbmieux.ui.trips.TRIP_PREVIOUS_TAG
import dev.karmakat.tbmieux.ui.trips.TRIP_VIEW_MAP_TAG
import dev.karmakat.tbmieux.ui.trips.tripCardTag
import dev.karmakat.tbmieux.ui.trips.tripDetailButtonTag
import dev.karmakat.tbmieux.ui.trips.tripMapStepTag
import dev.karmakat.tbmieux.ui.trips.tripMapTabTag
import dev.karmakat.tbmieux.ui.trips.tripTabTag
import dev.karmakat.tbmieux.widget.WidgetIntents
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.android.controller.ActivityController
import org.robolectric.shadows.ShadowLooper

/**
 * Câblage de la carte d'un trajet (C4, specs/09 §3.5) avec la vraie `MainActivity` et le vrai `TbmNavHost` : « Voir sur la carte »
 * -> carte de l'itinéraire choisi ; onglet -> autre itinéraire ; étape (liste ou pastille de la carte) -> mise en avant et prochains
 * départs ; ‹ › -> heures ; retour -> détail avec le même onglet. Seules la vue de carte et les sources de passages sont remplacées.
 */
@RunWith(RobolectricTestRunner::class)
class TripMapWiringTest {
    @get:Rule
    val compose = createEmptyComposeRule()

    private val context: Context get() = ApplicationProvider.getApplicationContext()
    private val container get() = (context as TbmieuxApplication).container
    private val controllers = mutableListOf<ActivityController<MainActivity>>()
    private val sources = TripScenario.sources()
    private val surface = FakeMapSurface()
    private var tripId = 0L
    private val stepFetches = java.util.concurrent.CopyOnWriteArrayList<String>()

    @Before
    fun setUp() {
        WorkManagerTestInitHelper.initializeTestWorkManager(context)
        (container.clock as SwitchableClock).use(TestClock(TripScenario.now))
        container.tripDepartureSourceOverride = sources
        container.tripTimetableSourceOverride = sources
        container.mapSurfaceOverride = surface
        container.nearbyRadiusOverride = Int.MAX_VALUE // scénario étalé sur des kilomètres
        // Passages de la ligne L2 à l'arrêt C (étape 2) : dans 6 et 14 minutes.
        container.mapDepartureSourceOverride = DepartureSource { stop, _ ->
            stepFetches += stop
            DepartureBatch(
                stop, TripScenario.now,
                listOf(
                    Departure("L2", "0", "Terminus 2", "k1", at("08:06"), at("08:06")),
                    Departure("L2", "0", "Terminus 2", "k2", at("08:14"), at("08:14")),
                    Departure("L1", "0", "Terminus 1", "j1", at("08:03"), at("08:03")),
                ),
            )
        }
        TripMapScenario.seed(container)
        runBlocking { tripId = container.tripRepository.save(TripScenario.trip(range = ActivationRange.morning()).copy(id = 0))!! }
    }

    @After
    fun tearDown() {
        controllers.forEach { runCatching { it.pause().stop().destroy() } }
        controllers.clear()
        ShadowLooper.idleMainLooper()
        (container.clock as SwitchableClock).reset()
        container.tripDepartureSourceOverride = null
        container.tripTimetableSourceOverride = null
        container.mapSurfaceOverride = null
        container.nearbyRadiusOverride = null
        container.mapDepartureSourceOverride = null
    }

    private fun launch(intent: Intent = Intent(context, MainActivity::class.java)) {
        controllers += Robolectric.buildActivity(MainActivity::class.java, intent).setup()
    }

    private fun waitFor(what: String, check: () -> Unit) = awaitUntil(what) {
        compose.waitForIdle()
        ShadowLooper.idleMainLooper()
        runCatching(check).isSuccess
    }

    private fun waitForTag(tag: String) = waitFor("« $tag » affiché") { compose.onNode(hasTestTag(tag)).assertExists() }

    private fun waitForText(text: String) = waitFor("« $text » affiché") { compose.onNodeWithText(text).assertExists() }

    private fun click(tag: String) {
        compose.onNode(hasTestTag(tag)).performSemanticsAction(SemanticsActions.OnClick)
        compose.waitForIdle()
    }

    private fun textOf(tag: String): String =
        compose.onNode(hasTestTag(tag)).fetchSemanticsNode().config.getOrNull(SemanticsProperties.Text)?.joinToString("") { it.text }.orEmpty()

    private fun description(node: androidx.compose.ui.semantics.SemanticsNode): String =
        node.config.getOrNull(SemanticsProperties.ContentDescription)?.joinToString(" ").orEmpty()

    private fun footerHas(vararg parts: String) = waitFor("pied contenant ${parts.toList()}") {
        compose.onNode(hasTestTag(TRIP_FOOTER_TAG)).assert(
            SemanticsMatcher("description contient ${parts.toList()}") { node -> description(node).let { d -> parts.all { it in d } } },
        )
    }

    private fun openDetail() {
        launch()
        waitForText("Mes favoris")
        click("trips_entry")
        waitForTag(tripCardTag(tripId))
        click(tripDetailButtonTag(tripId))
        waitForTag(TRIP_VIEW_MAP_TAG)
    }

    private fun openMap() {
        openDetail()
        click(TRIP_VIEW_MAP_TAG)
        waitForTag(TRIP_MAP_SCREEN_TAG)
        waitFor("itinéraire dessiné") { assertTrue(textOf("fake_map_trip").startsWith("trip=0:segments=")) }
    }

    @Test
    fun `Voir sur la carte - ouvre la carte de l'itineraire 1 avec traces, pastilles et bulle`() {
        openMap()
        // Étape 1 (L1) et étape 2 (L2) ; descente et montée en C : aucune marche ; 4 pastilles.
        assertEquals("trip=0:segments=2:markers=4:selected=null:dashed=0", textOf("fake_map_trip"))
        assertEquals("bubble=Monter ici · L1", textOf("fake_map_bubble"))
        compose.onNode(hasTestTag(tripMapTabTag(1))).assertIsSelected()
        footerHas("Aller travail, itinéraire 1", "arrivée à 9 h 45")
        compose.onNode(hasTestTag(tripMapStepTag(0))).assertExists()
        compose.onNode(hasTestTag(tripMapStepTag(1))).assertExists()
    }

    @Test
    fun `accessibilite - le bouton et les etapes ont un nom contenant leur libelle visible`() {
        openDetail()
        assertTrue(description(compose.onNode(hasTestTag(TRIP_VIEW_MAP_TAG)).fetchSemanticsNode()).startsWith("Voir sur la carte"))
        click(TRIP_VIEW_MAP_TAG)
        waitForTag(TRIP_MAP_SCREEN_TAG)
        waitForTag(tripMapStepTag(0))
        val step = description(compose.onNode(hasTestTag(tripMapStepTag(0))).fetchSemanticsNode())
        // Libellés visibles : ligne, arrêt de montée, arrêt de descente, heure.
        assertTrue(step, "L1" in step && "A" in step && "9 h 10" in step)
        assertTrue(description(compose.onNode(hasTestTag(tripMapTabTag(1))).fetchSemanticsNode()).startsWith("Itinéraire 1"))
    }

    @Test
    fun `la liste des etapes montre les prochains bus de chaque etape et repere celui de l'itineraire`() {
        openMap()
        compose.onNode(hasTestTag(tripMapStepTag(0))).assert(
            SemanticsMatcher("bus utilisé repéré") { node ->
                description(node).let { "départ à 9 h 10, bus de cet itinéraire" in it && "départ à 9 h 30" in it && "départ à 10 h 10" in it }
            },
        )
        compose.onNode(hasTestTag(tripMapStepTag(0)), useUnmergedTree = true).assertExists()
    }

    @Test
    fun `onglet 2 - la carte est redessinee sur l'itineraire 2 et les autres sont masques`() {
        openMap()
        click(tripMapTabTag(2))
        waitFor("itinéraire 2") { assertEquals("trip=1:segments=1:markers=2:selected=null:dashed=0", textOf("fake_map_trip")) }
        compose.onNode(hasTestTag(tripMapTabTag(2))).assertIsSelected()
        footerHas("itinéraire 2", "arrivée à 9 h 25", "le plus rapide")
        compose.onNode(hasTestTag(tripMapStepTag(1))).assertDoesNotExist()
        click(tripMapTabTag(1))
        waitFor("itinéraire 1") { assertEquals("trip=0:segments=2:markers=4:selected=null:dashed=0", textOf("fake_map_trip")) }
    }

    @Test
    fun `toucher une etape dans la liste la met en avant et montre les prochains departs de sa ligne a l'arret de montee`() {
        openMap()
        click(tripMapStepTag(1))
        waitFor("étape 2 mise en avant") { assertEquals("trip=0:segments=2:markers=4:selected=1:dashed=0", textOf("fake_map_trip")) }
        waitForTag(TRIP_MAP_NEXT_TAG)
        waitFor("passages de L2 à C") {
            compose.onNode(hasTestTag(TRIP_MAP_NEXT_TAG)).assert(
                SemanticsMatcher("6 min et 14 min, pas ceux de L1") { node ->
                    allText(node).let { "6 min" in it && "14 min" in it && "3 min" !in it }
                },
            )
        }
        assertEquals(listOf("C"), stepFetches.toList())
        assertEquals("bubble=Monter ici · L2", textOf("fake_map_bubble"))
        compose.onNode(hasTestTag(tripMapStepTag(1))).assertIsSelected()
    }

    private fun allText(node: androidx.compose.ui.semantics.SemanticsNode): String =
        (node.config.getOrNull(SemanticsProperties.Text)?.joinToString("") { it.text }.orEmpty()) + " " + node.children.joinToString(" ") { allText(it) }

    @Test
    fun `toucher la pastille d'une etape sur la carte la met en avant comme dans la liste`() {
        openMap()
        click("fake_map_marker_1_Board")
        waitFor("étape 2 mise en avant") { assertEquals("trip=0:segments=2:markers=4:selected=1:dashed=0", textOf("fake_map_trip")) }
        compose.onNode(hasTestTag(tripMapStepTag(1))).assertIsSelected()
        waitForTag(TRIP_MAP_NEXT_TAG)
    }

    @Test
    fun `changer d'onglet retire l'etape mise en avant`() {
        openMap()
        click(tripMapStepTag(0))
        waitFor("étape 1 mise en avant") { assertTrue(textOf("fake_map_trip").contains("selected=0")) }
        click(tripMapTabTag(2))
        waitFor("aucune étape") { assertTrue(textOf("fake_map_trip").contains("selected=null")) }
        compose.onNode(hasTestTag(TRIP_MAP_NEXT_TAG)).assertDoesNotExist()
    }

    @Test
    fun `Precedent et Suivant sur la carte changent le depart affiche`() {
        openMap()
        compose.onNode(hasTestTag(TRIP_PREVIOUS_TAG)).assertIsNotEnabled()
        compose.onNode(hasTestTag(TRIP_NEXT_TAG)).assertIsEnabled()
        click(TRIP_NEXT_TAG)
        footerHas("départ à 9 h 30")
        click(TRIP_PREVIOUS_TAG)
        footerHas("départ à 9 h 10")
    }

    @Test
    fun `retour - le detail est reaffiche avec l'onglet choisi sur la carte`() {
        openMap()
        click(tripMapTabTag(2))
        waitFor("itinéraire 2") { assertTrue(textOf("fake_map_trip").startsWith("trip=1")) }
        click(TRIP_MAP_BACK_TAG)
        waitForTag(TRIP_VIEW_MAP_TAG)
        compose.onNode(hasTestTag(tripTabTag(2))).assertIsSelected()
        footerHas("itinéraire 2", "arrivée à 9 h 25")
    }

    @Test
    fun `fin de service - la carte reste, les etapes sont listees sans heure et le message l'explique`() {
        sources.byStop = emptyMap()
        openMap()
        waitForText("Aucun départ")
        assertEquals("trip=0:segments=2:markers=4:selected=null:dashed=0", textOf("fake_map_trip"))
        compose.onNode(hasTestTag(tripMapStepTag(0))).assertExists()
        click(tripMapStepTag(0))
        waitForTag(TRIP_MAP_NEXT_TAG)
    }

    @Test
    fun `arrets du trajet inconnus du referentiel - message sans trace, liste des etapes et detail intacts`() {
        runBlocking {
            container.database.referentielDao().replaceAll(emptyList(), emptyList(), emptyList(), emptyList(), emptyList())
        }
        openDetail()
        click(TRIP_VIEW_MAP_TAG)
        waitForTag(TRIP_MAP_SCREEN_TAG)
        waitForTag(TRIP_MAP_MESSAGE_TAG)
        assertEquals("trip=none", textOf("fake_map_trip"))
        compose.onNode(hasTestTag(tripMapStepTag(0))).assertExists()
    }

    @Test
    fun `reseau en echec sur les passages d'une etape - message, carte et liste conservees`() {
        container.mapDepartureSourceOverride = DepartureSource { _, _ -> throw java.io.IOException("hors ligne") }
        openMap()
        click(tripMapStepTag(0))
        waitForText("Prochains départs indisponibles pour le moment.")
        assertTrue(textOf("fake_map_trip").startsWith("trip=0"))
    }

    @Test
    fun `intent du widget - detail puis carte, retour au detail`() {
        launch(WidgetIntents.openTrip(context, tripId))
        waitForTag(TRIP_VIEW_MAP_TAG)
        click(TRIP_VIEW_MAP_TAG)
        waitForTag(TRIP_MAP_SCREEN_TAG)
        click(TRIP_MAP_BACK_TAG)
        waitForTag(TRIP_VIEW_MAP_TAG)
    }
}
