package dev.karmakat.tbmieux.ui.trips

import android.content.Context
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextReplacement
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import dev.karmakat.tbmieux.data.db.TbmDatabase
import dev.karmakat.tbmieux.data.repository.RoomTripRepository
import dev.karmakat.tbmieux.domain.ActivationRange
import dev.karmakat.tbmieux.domain.DepartureBatch
import dev.karmakat.tbmieux.domain.DepartureSource
import dev.karmakat.tbmieux.domain.DirectionResolver
import dev.karmakat.tbmieux.domain.Itinerary
import dev.karmakat.tbmieux.domain.LineDirection
import dev.karmakat.tbmieux.domain.LineStop
import dev.karmakat.tbmieux.domain.LineSummary
import dev.karmakat.tbmieux.domain.Step
import dev.karmakat.tbmieux.domain.Trip
import dev.karmakat.tbmieux.testutil.FakeStopCatalog
import dev.karmakat.tbmieux.ui.navigation.Routes
import dev.karmakat.tbmieux.ui.theme.TBMieuxTheme
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.SQLiteMode

/**
 * Parcours complet liste -> édition -> liste avec les vrais écrans, les vrais modèles de vue et un vrai dépôt Room en mémoire
 * (mêmes routes que `TbmNavHost`, dont le graphe réel exige un `AppContainer`).
 */
@RunWith(RobolectricTestRunner::class)
@SQLiteMode(SQLiteMode.Mode.LEGACY)
class TripsFlowUiTest {
    @get:Rule
    val compose = createComposeRule()

    private lateinit var db: TbmDatabase
    private lateinit var repo: RoomTripRepository
    private lateinit var nav: NavHostController

    private val catalog = FakeStopCatalog(
        directions = mapOf("L1" to listOf(LineDirection("L1", "0", "MERIGNAC"), LineDirection("L1", "1", "ARTIGUES"))),
    ).apply {
        lineSummaries = listOf(LineSummary("L1", "1"))
        lineStops = mapOf("L1" to listOf(LineStop("S1", "Manège"), LineStop("S2", "Quinconces"), LineStop("S3", "Gambetta")))
    }
    private val resolver = DirectionResolver(
        departureSource = DepartureSource { stop, _ -> DepartureBatch(stop, null, emptyList()) },
        catalog = catalog,
        genericLabel = { ref -> if (ref == "0") "Aller" else "Retour" },
    )

    @Before
    fun setUp() {
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext<Context>(), TbmDatabase::class.java)
            .allowMainThreadQueries().build()
        repo = RoomTripRepository(db.tripDao())
    }

    @After
    fun tearDown() = db.close()

    private fun step(board: String, alight: String, margin: Int = 2) =
        Step("L1", "1", "S$board", "Arrêt $board", "0", "MERIGNAC", "S$alight", "Arrêt $alight", margin)

    private fun seed(name: String) = runBlocking {
        repo.save(Trip(0, name, 0, listOf(Itinerary(listOf(step("1", "2")))), ActivationRange.morning()))
    }

    private fun launch() {
        compose.setContent {
            TBMieuxTheme {
                nav = rememberNavController()
                NavHost(nav, startDestination = Routes.TRIPS) {
                    composable(Routes.TRIPS) {
                        val vm: TripsViewModel = viewModel(factory = viewModelFactory { initializer { TripsViewModel(repo) } })
                        TripsRoute(
                            vm, onBack = {}, onCreate = { nav.navigate(Routes.TRIP_NEW) },
                            onOpenTrip = { nav.navigate(Routes.tripEdit(it)) },
                            onOpenDetail = { nav.navigate(Routes.tripDetail(it)) },
                        )
                    }
                    composable(Routes.TRIP_NEW) { Edit(null) }
                    composable(Routes.TRIP_EDIT, arguments = listOf(navArgument(Routes.TRIP_ID_ARG) { type = NavType.LongType })) {
                        Edit(it.arguments?.getLong(Routes.TRIP_ID_ARG))
                    }
                }
            }
        }
    }

    @androidx.compose.runtime.Composable
    private fun Edit(id: Long?) {
        val vm: TripEditViewModel = viewModel(
            factory = viewModelFactory { initializer { TripEditViewModel(id, repo, catalog, resolver) } },
        )
        TripEditRoute(vm, onClose = { nav.popBackStack() })
    }

    private fun click(text: String) = compose.onNodeWithText(text).performSemanticsAction(SemanticsActions.OnClick)

    private fun waitFor(text: String) = compose.waitUntil(20_000) {
        compose.waitForIdle()
        compose.onAllNodesWithTextCount(text) > 0
    }

    private fun androidx.compose.ui.test.junit4.ComposeContentTestRule.onAllNodesWithTextCount(text: String) =
        onAllNodes(
            androidx.compose.ui.test.hasText(text) or androidx.compose.ui.test.hasContentDescription(text, substring = true),
        ).fetchSemanticsNodes().size

    /** `waitForIdle` fait avancer la boucle principale : sans lui, la condition seule ne voit pas la fermeture de l'écran. */
    private fun waitForRoute(route: String) = compose.waitUntil(20_000) {
        compose.waitForIdle()
        route() == route
    }

    private fun route() = nav.currentBackStackEntry?.destination?.route

    @Test
    fun `liste vide puis Creer ouvre l'edition d'un nouveau trajet`() {
        launch()
        waitFor("Aucun trajet pour l'instant")
        click("+ Créer un trajet")
        compose.waitForIdle()
        assertEquals(Routes.TRIP_NEW, route())
        compose.onNodeWithText("Créer un trajet").assertExists()
    }

    @Test
    fun `toucher un trajet ouvre son edition, Enregistrer renvoie a la liste mise a jour`() {
        seed("Aller travail")
        launch()
        waitFor("Aller travail")
        compose.onNode(hasTestTag(tripCardTag(1))).performSemanticsAction(SemanticsActions.OnClick)
        compose.waitForIdle()
        assertEquals(Routes.TRIP_EDIT, route())
        waitFor("Modifier le trajet"); waitFor("Supprimer ce trajet")
        compose.onNode(hasTestTag("trip_name")).performTextReplacement("Retour maison")
        click("Enregistrer le trajet")
        waitForRoute(Routes.TRIPS)
        waitFor("Retour maison")
        compose.waitForIdle()
        assertEquals(Routes.TRIPS, route())
        assertEquals(listOf("Retour maison"), runBlocking { repo.trips.first().map { it.name } })
    }

    @Test
    fun `creation complete - nom, etape par formulaire, Enregistrer ajoute le trajet a la liste`() {
        launch()
        waitFor("Aucun trajet pour l'instant")
        click("+ Créer un trajet")
        waitFor("Nom du trajet")
        compose.onNode(hasTestTag("trip_name")).performTextReplacement("Aller travail")
        click("+ Ajouter une étape")
        waitFor("Nouvelle étape")
        click("Ligne"); waitFor("Choisir la ligne")
        compose.onNode(hasTestTag(lineGridCellTag("L1"))).performSemanticsAction(SemanticsActions.OnClick)
        waitFor("Choisir la ligne 1"); click("Choisir la ligne 1")
        compose.waitUntil(20_000) { compose.waitForIdle(); compose.onAllNodesWithTextCount("Chargement…") == 0 }
        click("Monter à"); waitFor("Choisir l'arrêt de montée"); click("Manège")
        click("Descendre à"); waitFor("Choisir l'arrêt de descente"); click("Quinconces")
        click("Sens"); waitFor("Choisir le sens"); click("MERIGNAC")
        click("Ajouter l'étape")
        waitFor("Manège")
        click("Matin")
        click("Enregistrer le trajet")
        waitForRoute(Routes.TRIPS)
        waitFor("Aller travail")
        val saved = runBlocking { repo.trips.first() }.single()
        assertEquals("Aller travail", saved.name)
        assertEquals("Manège", saved.itineraries.single().steps.single().boardStopName)
        assertEquals("Quinconces", saved.itineraries.single().steps.single().alightStopName)
    }

    @Test
    fun `ajout et suppression d'itineraire et d'etape depuis l'ecran`() {
        seed("Aller travail")
        launch()
        waitFor("Aller travail")
        compose.onNode(hasTestTag(tripCardTag(1))).performSemanticsAction(SemanticsActions.OnClick)
        waitFor("Modifier le trajet"); waitFor("Supprimer ce trajet")
        click("+ Ajouter un itinéraire")
        compose.onNode(hasTestTag("itinerary_1")).assertExists()
        compose.onNodeWithContentDescription("Supprimer l'itinéraire 2").performSemanticsAction(SemanticsActions.OnClick)
        compose.onNode(hasTestTag("itinerary_1")).assertDoesNotExist()
        compose.onNodeWithContentDescription("Supprimer l'étape 1 de l'itinéraire 1").performSemanticsAction(SemanticsActions.OnClick)
        click("Enregistrer le trajet")
        compose.onNode(hasTestTag("trip_errors")).assertExists()
        compose.onNodeWithText("L'itinéraire 1 n'a aucune étape.", substring = true).assertExists()
    }

    @Test
    fun `reordonner depuis la liste met a jour l'ordre en base`() {
        seed("Premier")
        seed("Second")
        launch()
        waitFor("Second")
        compose.onNodeWithContentDescription("Monter le trajet Second").performSemanticsAction(SemanticsActions.OnClick)
        compose.waitUntil(20_000) { compose.waitForIdle(); runBlocking { repo.trips.first().map { it.name } } == listOf("Second", "Premier") }
    }

    @Test
    fun `supprimer depuis l'edition retire le trajet et revient a la liste`() {
        seed("Aller travail")
        launch()
        waitFor("Aller travail")
        compose.onNode(hasTestTag(tripCardTag(1))).performSemanticsAction(SemanticsActions.OnClick)
        waitFor("Supprimer ce trajet")
        click("Supprimer ce trajet")
        waitFor("Supprimer ce trajet ?")
        click("Supprimer")
        waitFor("Aucun trajet pour l'instant")
        assertEquals(Routes.TRIPS, route())
    }
}
