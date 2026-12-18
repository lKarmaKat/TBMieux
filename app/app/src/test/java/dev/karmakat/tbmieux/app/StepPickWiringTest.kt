package dev.karmakat.tbmieux.app

import android.content.Context
import android.content.Intent
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextReplacement
import androidx.test.core.app.ApplicationProvider
import androidx.work.testing.WorkManagerTestInitHelper
import dev.karmakat.tbmieux.ui.trips.lineGridCellTag
import dev.karmakat.tbmieux.MainActivity
import dev.karmakat.tbmieux.TbmieuxApplication
import dev.karmakat.tbmieux.domain.DepartureBatch
import dev.karmakat.tbmieux.domain.DepartureSource
import dev.karmakat.tbmieux.domain.SwitchableClock
import dev.karmakat.tbmieux.testutil.FakeMapSurface
import dev.karmakat.tbmieux.testutil.FakeSchedule
import dev.karmakat.tbmieux.testutil.TestClock
import dev.karmakat.tbmieux.testutil.TripMapScenario
import dev.karmakat.tbmieux.testutil.TripScenario
import dev.karmakat.tbmieux.testutil.awaitUntil
import dev.karmakat.tbmieux.ui.map.MAP_CHOOSE_TAG
import dev.karmakat.tbmieux.ui.map.MAP_PICK_HINT_TAG
import dev.karmakat.tbmieux.ui.map.MAP_SCREEN_TAG
import dev.karmakat.tbmieux.ui.map.MAP_SHEET_TAG
import dev.karmakat.tbmieux.ui.trips.STEP_ALIGHT_ON_MAP_TAG
import dev.karmakat.tbmieux.ui.trips.STEP_ALIGHT_SEARCH_TAG
import dev.karmakat.tbmieux.ui.trips.STEP_BOARD_ON_MAP_TAG
import dev.karmakat.tbmieux.ui.trips.STEP_BOARD_SEARCH_TAG
import kotlinx.coroutines.flow.first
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
 * Câblage de « Sur la carte » dans le formulaire d'étape (C4, specs/09 §3.6), avec la vraie `MainActivity` et le vrai `TbmNavHost` :
 * « Monter à » -> carte du couple (tracé, arrêts de la ligne seulement) -> arrêt renvoyé au formulaire ; « Descendre à » -> seulement
 * les arrêts après la montée ; retour sans choix ; « Rechercher » inchangé.
 */
@RunWith(RobolectricTestRunner::class)
class StepPickWiringTest {
    @get:Rule
    val compose = createEmptyComposeRule()

    private val context: Context get() = ApplicationProvider.getApplicationContext()
    private val container get() = (context as TbmieuxApplication).container
    private val controllers = mutableListOf<ActivityController<MainActivity>>()
    private val surface = FakeMapSurface()

    @Before
    fun setUp() {
        WorkManagerTestInitHelper.initializeTestWorkManager(context)
        (container.clock as SwitchableClock).use(TestClock(TripScenario.now))
        container.mapSurfaceOverride = surface
        container.nearbyRadiusOverride = Int.MAX_VALUE // scénario étalé sur des kilomètres
        container.mapScheduleOverride = FakeSchedule(sequences = TripMapScenario.sequences())
        container.mapDepartureSourceOverride = DepartureSource { stop, _ -> DepartureBatch(stop, TripScenario.now, emptyList()) }
        TripMapScenario.seed(container)
    }

    @After
    fun tearDown() {
        controllers.forEach { runCatching { it.pause().stop().destroy() } }
        controllers.clear()
        ShadowLooper.idleMainLooper()
        (container.clock as SwitchableClock).reset()
        container.mapSurfaceOverride = null
        container.nearbyRadiusOverride = null
        container.mapScheduleOverride = null
        container.mapDepartureSourceOverride = null
    }

    private fun waitFor(what: String, check: () -> Unit) = awaitUntil(what) {
        compose.waitForIdle()
        ShadowLooper.idleMainLooper()
        runCatching(check).isSuccess
    }

    private fun waitForTag(tag: String) = waitFor("« $tag » affiché") { compose.onNode(hasTestTag(tag)).assertExists() }

    private fun waitForText(text: String) = waitFor("« $text » affiché") { compose.onNodeWithText(text).assertExists() }

    private fun clickTag(tag: String) {
        compose.onNode(hasTestTag(tag)).performSemanticsAction(SemanticsActions.OnClick)
        compose.waitForIdle()
    }

    private fun clickText(text: String) {
        compose.onNodeWithText(text).performSemanticsAction(SemanticsActions.OnClick)
        compose.waitForIdle()
    }

    private fun textOf(tag: String): String =
        compose.onNode(hasTestTag(tag)).fetchSemanticsNode().config.getOrNull(SemanticsProperties.Text)?.joinToString("") { it.text }.orEmpty()

    /** Tous les textes sous le nœud étiqueté (la pastille d'aide n'est pas fusionnée avec son texte). */
    private fun hintText(): String {
        fun collect(n: androidx.compose.ui.semantics.SemanticsNode): String =
            (n.config.getOrNull(SemanticsProperties.Text)?.joinToString("") { it.text }.orEmpty()) + " " + n.children.joinToString(" ") { collect(it) }
        return collect(compose.onNode(hasTestTag(MAP_PICK_HINT_TAG)).fetchSemanticsNode())
    }

    private fun formTexts(): List<String> {
        fun collect(n: androidx.compose.ui.semantics.SemanticsNode): List<String> =
            n.config.getOrNull(SemanticsProperties.Text)?.map { it.text }.orEmpty() + n.children.flatMap(::collect)
        return collect(compose.onNode(hasTestTag("step_form")).fetchSemanticsNode())
    }

    private fun assertFormValue(label: String, value: String) = waitFor("« $label » = « $value »") {
        val texts = formTexts()
        val index = texts.indexOf(label)
        assertTrue("champ $label absent : $texts", index >= 0)
        assertEquals(value, texts[index + 1])
    }

    private fun stopsOnMap(): Set<String> = TripMapScenario.positions.keys.filter { runCatching { compose.onNode(hasTestTag("fake_map_stop_$it")).assertExists() }.isSuccess }.toSet()

    /** Formulaire d'étape ouvert avec la ligne L1 et le sens « Aller » choisis. */
    private fun openFormWithLine() {
        controllers += Robolectric.buildActivity(MainActivity::class.java, Intent(context, MainActivity::class.java)).setup()
        waitForText("Mes favoris")
        clickTag("trips_entry")
        waitForText("+ Créer un trajet")
        clickText("+ Créer un trajet")
        waitForText("+ Ajouter une étape")
        clickText("+ Ajouter une étape")
        waitForText("Nouvelle étape")
        clickText("Ligne")
        waitForText("Choisir la ligne")
        // Grille de lignes : toucher la pastille, puis le bouton « Choisir la ligne L1 ».
        waitForTag(lineGridCellTag("L1"))
        clickTag(lineGridCellTag("L1"))
        waitForText("Choisir la ligne L1")
        clickText("Choisir la ligne L1")
        waitFor("sens proposé") { compose.onNodeWithText("Sens").assertExists() }
        clickText("Sens")
        waitForText("Choisir le sens")
        clickText("Aller")
        assertFormValue("Sens", "Aller")
        waitFor("arrêts de la ligne lus") { compose.onNode(hasTestTag(STEP_BOARD_ON_MAP_TAG)).assertIsEnabled() }
    }

    @Test
    fun `avant la ligne et le sens - Sur la carte est desactive, Rechercher aussi tant que les arrets ne sont pas lus`() {
        controllers += Robolectric.buildActivity(MainActivity::class.java, Intent(context, MainActivity::class.java)).setup()
        waitForText("Mes favoris")
        clickTag("trips_entry")
        waitForText("+ Créer un trajet")
        clickText("+ Créer un trajet")
        waitForText("+ Ajouter une étape")
        clickText("+ Ajouter une étape")
        waitForTag(STEP_BOARD_ON_MAP_TAG)
        compose.onNode(hasTestTag(STEP_BOARD_ON_MAP_TAG)).assertIsNotEnabled()
        compose.onNode(hasTestTag(STEP_ALIGHT_ON_MAP_TAG)).assertIsNotEnabled()
        compose.onNode(hasTestTag(STEP_BOARD_SEARCH_TAG)).assertIsNotEnabled()
        compose.onNode(hasTestTag(STEP_ALIGHT_SEARCH_TAG)).assertIsNotEnabled()
    }

    @Test
    fun `accessibilite - les boutons ont un nom qui contient leur libelle visible et dit le champ`() {
        openFormWithLine()
        fun name(tag: String) = compose.onNode(hasTestTag(tag)).fetchSemanticsNode().config.getOrNull(SemanticsProperties.ContentDescription)?.joinToString(" ").orEmpty()
        assertEquals("Sur la carte : choisir l'arrêt de montée", name(STEP_BOARD_ON_MAP_TAG))
        assertEquals("Sur la carte : choisir l'arrêt de descente", name(STEP_ALIGHT_ON_MAP_TAG))
        assertTrue(name(STEP_BOARD_SEARCH_TAG).startsWith("Rechercher"))
        assertTrue(name(STEP_ALIGHT_SEARCH_TAG).startsWith("Rechercher"))
    }

    @Test
    fun `Monter a Sur la carte - le trace de la ligne et ses seuls arrets, l'arret choisi revient au formulaire`() {
        openFormWithLine()
        clickTag(STEP_BOARD_ON_MAP_TAG)
        waitForTag(MAP_SCREEN_TAG)
        waitForTag("fake_map_stop_A")
        assertEquals(setOf("A", "B", "C"), stopsOnMap())
        assertEquals("route=L1/0/3", textOf("fake_map_route"))
        assertTrue(hintText().contains("Ligne L1"))
        clickTag("fake_map_stop_B")
        waitForTag(MAP_SHEET_TAG)
        clickTag(MAP_CHOOSE_TAG)
        waitForTag("step_form")
        assertFormValue("Monter à", "B")
        assertFormValue("Descendre à", "Choisir")
    }

    @Test
    fun `Descendre a Sur la carte - seuls les arrets apres la montee sont proposes, l'arret choisi revient au formulaire`() {
        openFormWithLine()
        clickTag(STEP_BOARD_ON_MAP_TAG)
        waitForTag("fake_map_stop_A")
        clickTag("fake_map_stop_B")
        waitForTag(MAP_SHEET_TAG)
        clickTag(MAP_CHOOSE_TAG)
        waitForTag("step_form")
        assertFormValue("Monter à", "B")
        clickTag(STEP_ALIGHT_ON_MAP_TAG)
        waitForTag(MAP_SCREEN_TAG)
        waitForTag("fake_map_stop_C")
        // Après B dans le sens : C seulement (ni A, avant, ni B, la montée, ni D et E, d'une autre ligne).
        assertEquals(setOf("C"), stopsOnMap())
        assertEquals("route=L1/0/3", textOf("fake_map_route"))
        assertTrue(hintText().contains("après la montée"))
        clickTag("fake_map_stop_C")
        waitForTag(MAP_SHEET_TAG)
        clickTag(MAP_CHOOSE_TAG)
        waitForTag("step_form")
        assertFormValue("Monter à", "B")
        assertFormValue("Descendre à", "C")
    }

    @Test
    fun `etape complete avec la carte - ajoutee puis le trajet est enregistre`() {
        openFormWithLine()
        clickTag(STEP_BOARD_ON_MAP_TAG)
        waitForTag("fake_map_stop_A")
        clickTag("fake_map_stop_A")
        waitForTag(MAP_SHEET_TAG)
        clickTag(MAP_CHOOSE_TAG)
        waitForTag("step_form")
        clickTag(STEP_ALIGHT_ON_MAP_TAG)
        waitForTag("fake_map_stop_B")
        assertEquals(setOf("B", "C"), stopsOnMap())
        clickTag("fake_map_stop_C")
        waitForTag(MAP_SHEET_TAG)
        clickTag(MAP_CHOOSE_TAG)
        waitForTag("step_form")
        clickText("Ajouter l'étape")
        compose.onNode(hasTestTag("trip_name")).performTextReplacement("Aller travail")
        clickText("Matin")
        clickText("Enregistrer le trajet")
        waitFor("trajet enregistré") { assertTrue(runBlocking { container.tripRepository.trips.first() }.isNotEmpty()) }
        val step = runBlocking { container.tripRepository.trips.first() }.single().itineraries.single().steps.single()
        assertEquals("A", step.boardStopRef)
        assertEquals("C", step.alightStopRef)
        assertEquals("L1", step.lineRef)
        assertEquals("0", step.directionRef)
    }

    @Test
    fun `Descendre a sans montee choisie - tous les arrets du couple, sans filtre`() {
        openFormWithLine()
        clickTag(STEP_ALIGHT_ON_MAP_TAG)
        waitForTag("fake_map_stop_A")
        assertEquals(setOf("A", "B", "C"), stopsOnMap())
        assertTrue(hintText().contains("où vous descendez"))
    }

    @Test
    fun `retour de la carte sans choisir - le formulaire est inchange`() {
        openFormWithLine()
        clickTag(STEP_BOARD_ON_MAP_TAG)
        waitForTag(MAP_SCREEN_TAG)
        waitForTag("fake_map_stop_A")
        // Retour : flèche de la barre de recherche de la carte.
        compose.onNode(androidx.compose.ui.test.hasContentDescription("Retour")).performSemanticsAction(SemanticsActions.OnClick)
        waitForTag("step_form")
        assertFormValue("Monter à", "Choisir")
        assertFormValue("Descendre à", "Choisir")
        assertFormValue("Ligne", "Ligne L1 · Autre service")
    }

    @Test
    fun `Rechercher ouvre toujours la liste des arrets et choisit l'arret`() {
        openFormWithLine()
        clickTag(STEP_BOARD_SEARCH_TAG)
        waitForText("Choisir l'arrêt de montée")
        clickText("B")
        assertFormValue("Monter à", "B")
        clickTag(STEP_ALIGHT_SEARCH_TAG)
        waitForText("Choisir l'arrêt de descente")
        clickText("C")
        assertFormValue("Descendre à", "C")
    }

    @Test
    fun `sans horaires GTFS - tous les arrets de la ligne et le message d'ordre inconnu`() {
        container.mapScheduleOverride = FakeSchedule(available = false)
        openFormWithLine()
        clickTag(STEP_BOARD_ON_MAP_TAG)
        waitForTag("fake_map_stop_A")
        assertEquals(setOf("A", "B", "C"), stopsOnMap())
        assertTrue(hintText().contains("ordre des arrêts inconnu"))
    }
}
