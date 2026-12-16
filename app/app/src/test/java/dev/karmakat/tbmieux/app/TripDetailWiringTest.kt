package dev.karmakat.tbmieux.app

import android.content.Context
import android.content.Intent
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.performSemanticsAction
import androidx.test.core.app.ApplicationProvider
import androidx.work.testing.WorkManagerTestInitHelper
import dev.karmakat.tbmieux.MainActivity
import dev.karmakat.tbmieux.TbmieuxApplication
import dev.karmakat.tbmieux.domain.ActivationRange
import dev.karmakat.tbmieux.domain.ConvertFavoritesToTrips
import dev.karmakat.tbmieux.domain.FavoriteConversionState
import dev.karmakat.tbmieux.domain.NewFavorite
import dev.karmakat.tbmieux.domain.SwitchableClock
import dev.karmakat.tbmieux.testutil.TestClock
import dev.karmakat.tbmieux.testutil.TripScenario
import dev.karmakat.tbmieux.testutil.at
import dev.karmakat.tbmieux.testutil.awaitUntil
import dev.karmakat.tbmieux.testutil.boarding
import dev.karmakat.tbmieux.ui.trips.TRIP_FOOTER_TAG
import dev.karmakat.tbmieux.ui.trips.TRIP_NEXT_TAG
import dev.karmakat.tbmieux.ui.trips.TRIP_PREVIOUS_TAG
import dev.karmakat.tbmieux.ui.trips.tripCardTag
import dev.karmakat.tbmieux.ui.trips.tripDetailButtonTag
import dev.karmakat.tbmieux.ui.trips.tripTabTag
import dev.karmakat.tbmieux.widget.WidgetIntents
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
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
 * Câblage du détail d'un trajet avec la vraie `MainActivity` et le vrai `TbmNavHost` (S9b) : liste -> détail, onglets 1/2,
 * ‹ › entre départs, ouverture depuis le widget (intent), enregistrement -> liste mise à jour, favori converti.
 * L'horloge et les sources de passages / horaires sont substituées dans le vrai conteneur ; aucune requête réelle.
 */
@RunWith(RobolectricTestRunner::class)
class TripDetailWiringTest {
    @get:Rule
    val compose = createEmptyComposeRule()

    private val context: Context get() = ApplicationProvider.getApplicationContext()
    private val container get() = (context as TbmieuxApplication).container
    private val controllers = mutableListOf<ActivityController<MainActivity>>()
    private val sources = TripScenario.sources()
    private var tripId = 0L

    @Before
    fun setUp() {
        WorkManagerTestInitHelper.initializeTestWorkManager(context)
        (container.clock as SwitchableClock).use(TestClock(TripScenario.now))
        container.tripDepartureSourceOverride = sources
        container.tripTimetableSourceOverride = sources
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
    }

    private fun launch(intent: Intent = Intent(context, MainActivity::class.java)) {
        controllers += Robolectric.buildActivity(MainActivity::class.java, intent).setup()
    }

    private fun waitFor(what: String, check: () -> Unit) = awaitUntil(what) {
        compose.waitForIdle()
        ShadowLooper.idleMainLooper()
        runCatching(check).isSuccess
    }

    private fun waitForText(text: String) = waitFor("« $text » affiché") { compose.onNodeWithText(text).assertExists() }

    private fun waitForTag(tag: String) = waitFor("« $tag » affiché") { compose.onNode(hasTestTag(tag)).assertExists() }

    private fun click(tag: String) {
        compose.onNode(hasTestTag(tag)).performSemanticsAction(SemanticsActions.OnClick)
        compose.waitForIdle()
    }

    private fun description(node: androidx.compose.ui.semantics.SemanticsNode): String =
        node.config.getOrNull(androidx.compose.ui.semantics.SemanticsProperties.ContentDescription)?.joinToString(" ").orEmpty()

    private fun footerHas(vararg parts: String) = waitFor("pied contenant ${parts.toList()}") {
        compose.onNode(hasTestTag(TRIP_FOOTER_TAG)).assert(
            SemanticsMatcher("description contient ${parts.toList()}") { node -> description(node).let { d -> parts.all { it in d } } },
        )
    }

    private fun openDetailFromList(id: Long = tripId) {
        launch()
        waitForText("Mes favoris")
        click("trips_entry")
        waitForTag(tripCardTag(id))
        click(tripDetailButtonTag(id))
        waitForTag(TRIP_FOOTER_TAG)
    }

    @Test
    fun `liste des trajets - le bouton de detail ouvre le detail et calcule les departs`() {
        openDetailFromList()
        footerHas("Aller travail, itinéraire 1", "départ à 9 h 10 dans 10 minutes", "arrivée à 9 h 45")
        compose.onNode(hasTestTag(tripTabTag(1))).assertIsSelected()
    }

    @Test
    fun `onglet 2 - affiche l'itineraire 2 qui est le plus rapide`() {
        openDetailFromList()
        click(tripTabTag(2))
        footerHas("itinéraire 2", "arrivée à 9 h 25", "le plus rapide")
        compose.onNode(hasTestTag(tripTabTag(2))).assertIsSelected()
        click(tripTabTag(1))
        footerHas("itinéraire 1", "arrivée à 9 h 45")
    }

    @Test
    fun `precedent et suivant - le depart affiche change et les boutons suivent les bornes`() {
        openDetailFromList()
        compose.onNode(hasTestTag(TRIP_PREVIOUS_TAG)).assertIsNotEnabled()
        compose.onNode(hasTestTag(TRIP_NEXT_TAG)).assertIsEnabled()
        click(TRIP_NEXT_TAG)
        footerHas("départ à 9 h 30")
        compose.onNode(hasTestTag(TRIP_PREVIOUS_TAG)).assertIsEnabled()
        click(TRIP_NEXT_TAG)
        footerHas("départ à 10 h 10")
        compose.onNode(hasTestTag(TRIP_NEXT_TAG)).assertIsNotEnabled()
        click(TRIP_PREVIOUS_TAG)
        footerHas("départ à 9 h 30")
    }

    @Test
    fun `fin de service - aucun depart, boutons desactives, la page reste affichee`() {
        sources.byStop = emptyMap()
        launch()
        waitForText("Mes favoris")
        click("trips_entry")
        waitForTag(tripCardTag(tripId))
        click(tripDetailButtonTag(tripId))
        waitForText("Aucun départ")
        compose.onNode(hasTestTag(TRIP_PREVIOUS_TAG)).assertIsNotEnabled()
        compose.onNode(hasTestTag(TRIP_NEXT_TAG)).assertIsNotEnabled()
        compose.onNode(hasText("Plus de départ"), useUnmergedTree = true).assertExists()
    }

    @Test
    fun `reseau en echec sans cache - Donnees indisponibles avec Reessayer`() {
        sources.failDepartures = true
        launch()
        waitForText("Mes favoris")
        click("trips_entry")
        waitForTag(tripCardTag(tripId))
        click(tripDetailButtonTag(tripId))
        waitForText("Données indisponibles")
        sources.failDepartures = false
        compose.onNodeWithText("Réessayer").performSemanticsAction(SemanticsActions.OnClick)
        waitForTag(TRIP_FOOTER_TAG)
    }

    @Test
    fun `intent du widget - ouvre directement le detail du trajet`() {
        launch(WidgetIntents.openTrip(context, tripId))
        waitForTag(TRIP_FOOTER_TAG)
        footerHas("Aller travail", "départ à 9 h 10")
    }

    @Test
    fun `intent du widget pour un trajet inconnu - message sans plantage`() {
        launch(WidgetIntents.openTrip(context, 4242))
        waitForText("Ce trajet n'existe plus.")
    }

    @Test
    fun `enregistrement d'un trajet - la liste ouverte se met a jour`() {
        launch()
        waitForText("Mes favoris")
        click("trips_entry")
        waitForTag(tripCardTag(tripId))
        val newId = runBlocking { container.tripRepository.save(TripScenario.trip(name = "Retour maison", range = null).copy(id = 0))!! }
        waitForTag(tripCardTag(newId))
    }

    @Test
    fun `favori converti - un trajet sans descente dont le detail n'affiche que le depart`() {
        val favoriteStop = "A"
        runBlocking {
            container.favoriteRepository.add(NewFavorite(favoriteStop, "L1", "0", "Manège", "1", "Mérignac"))
            val state = object : FavoriteConversionState {
                override suspend fun isDone() = false
                override suspend fun markDone() {}
            }
            // Le démarrage de l'application a déjà converti (sans favori) : on rejoue avec un drapeau neuf.
            ConvertFavoritesToTrips(container.favoriteRepository, container.tripRepository, state) { "Ligne ${it.lineCode} · ${it.stopName}" }()
        }
        sources.byStop = mapOf("A" to listOf(boarding("L1", "0", "j1", at("08:10"))))
        launch()
        waitForText("Mes favoris")
        click("trips_entry")
        val converted = runBlocking { container.tripRepository.trips.first() }.first { it.name == "Ligne 1 · Manège" }
        waitForTag(tripCardTag(converted.id))
        click(tripDetailButtonTag(converted.id))
        waitForTag(TRIP_FOOTER_TAG)
        footerHas("départ à 9 h 10")
        compose.onNode(hasTestTag(TRIP_FOOTER_TAG)).assert(SemanticsMatcher("sans arrivée") { node -> "arrivée" !in description(node) })
        // Les favoris restent intacts.
        assertEquals(1, runBlocking { container.favoriteRepository.favorites.first() }.size)
    }
}
