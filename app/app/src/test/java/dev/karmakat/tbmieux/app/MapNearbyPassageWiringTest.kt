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
import dev.karmakat.tbmieux.data.db.LineEntity
import dev.karmakat.tbmieux.data.db.StopAreaEntity
import dev.karmakat.tbmieux.data.db.StopPointEntity
import dev.karmakat.tbmieux.data.db.StopPointLineEntity
import dev.karmakat.tbmieux.domain.CoupleKey
import dev.karmakat.tbmieux.domain.DepartureSource
import dev.karmakat.tbmieux.domain.SwitchableClock
import dev.karmakat.tbmieux.domain.normalizeForSearch
import dev.karmakat.tbmieux.testutil.FakeMapSurface
import dev.karmakat.tbmieux.testutil.FakeSchedule
import dev.karmakat.tbmieux.testutil.MapScenario
import dev.karmakat.tbmieux.testutil.MapScenario.l1
import dev.karmakat.tbmieux.testutil.MapScenario.l34
import dev.karmakat.tbmieux.testutil.MapScenario.manege
import dev.karmakat.tbmieux.testutil.MapScenario.manege2
import dev.karmakat.tbmieux.testutil.TestClock
import dev.karmakat.tbmieux.testutil.awaitUntil
import dev.karmakat.tbmieux.ui.map.COURSE_BACK_TAG
import dev.karmakat.tbmieux.ui.map.COURSE_PANEL_TAG
import dev.karmakat.tbmieux.ui.map.MAP_PANEL_TOGGLE_TAG
import dev.karmakat.tbmieux.ui.map.MAP_SCREEN_TAG
import dev.karmakat.tbmieux.ui.map.coupleTag
import dev.karmakat.tbmieux.ui.map.mapNearbyPassageTag
import dev.karmakat.tbmieux.ui.map.mapNearbyTag
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.runBlocking
import org.junit.After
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
 * Câblage C7 T6 avec la vraie `MainActivity` : passage touché dans une carte de l'onglet « Proches » -> détail de la course (D9) ou,
 * sans appariement, fiche du couple ; retour du détail -> fiche ; toucher de la carte -> fiche (D10). Les passages sont écrits
 * dans le cache (la source réseau réelle n'est jamais appelée avec succès : `NoRealNetworkGuardTest`).
 */
@RunWith(RobolectricTestRunner::class)
class MapNearbyPassageWiringTest {
    @get:Rule(order = 0)
    val leak = dev.karmakat.tbmieux.testutil.UncaughtLeakRule()

    @get:Rule(order = 1)
    val compose = createEmptyComposeRule()

    private val context: Context get() = ApplicationProvider.getApplicationContext()
    private val container get() = (context as TbmieuxApplication).container
    private val controllers = mutableListOf<ActivityController<MainActivity>>()
    private val surface = FakeMapSurface()
    private val schedule: FakeSchedule = MapScenario.schedule()
    private val key = CoupleKey(l1.lineRef, "0")

    @Before
    fun setUp() {
        WorkManagerTestInitHelper.initializeTestWorkManager(context)
        (container.clock as SwitchableClock).use(TestClock(MapScenario.now))
        container.mapSurfaceOverride = surface
        container.nearbyRadiusOverride = Int.MAX_VALUE // scénario étalé sur des kilomètres
        container.mapScheduleOverride = schedule
        container.mapDepartureSourceOverride = DepartureSource { stop, _ -> MapScenario.batch(stop) }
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

    private fun seed() = runBlocking {
        container.database.referentielDao().replaceAll(
            lines = listOf(l1, l34, MapScenario.l59).map { LineEntity(it.lineRef, it.code, "Ligne ${it.code}") },
            directions = emptyList(),
            areas = listOf("bordeaux:StopPoint:BP:BMANEGE:LOC" to "Manège", "bordeaux:StopPoint:BP:TQUINC:LOC" to "Quinconces")
                .map { (ref, name) -> StopAreaEntity(ref, name, normalizeForSearch(name)) },
            stopPoints = MapScenario.stops.map { StopPointEntity(it.stopPointRef, it.areaRef, it.name, it.latitude, it.longitude) },
            stopPointLines = MapScenario.stops.flatMap { s -> s.lines.map { StopPointLineEntity(s.stopPointRef, it.lineRef) } },
        )
    }

    private fun waitFor(what: String, check: () -> Unit) = awaitUntil(what) {
        compose.waitForIdle()
        ShadowLooper.idleMainLooper(60, TimeUnit.MILLISECONDS)
        runCatching(check).isSuccess
    }

    private fun waitForTag(tag: String) = waitFor("« $tag » affiché") { compose.onNode(hasTestTag(tag)).assertExists() }

    /** Onglet « Dans la zone » (C8) : la liste d'arrêts avec passages vit là ; la carte factice rapporte le centre et la zone visible. */
    private fun showZone() {
        waitFor("carte affichée") { assertTrue(surface.callbacks != null) }
        click(dev.karmakat.tbmieux.ui.map.MAP_TAB_ZONE_TAG)
        surface.callbacks!!.onVisibleBounds(dev.karmakat.tbmieux.domain.GeoBounds(south = -80.0, west = -179.0, north = 80.0, east = 179.0))
        compose.waitForIdle()
    }

    private fun click(tag: String) {
        compose.onNode(hasTestTag(tag)).performSemanticsAction(SemanticsActions.OnClick)
        compose.waitForIdle()
    }

    private fun openList(): String {
        seed()
        controllers += Robolectric.buildActivity(MainActivity::class.java, Intent(context, MainActivity::class.java)).setup()
        waitFor("accueil") { compose.onNodeWithText("Mes favoris").assertExists() }
        click("map_entry")
        waitForTag(MAP_SCREEN_TAG)
        click(MAP_PANEL_TOGGLE_TAG)
        showZone()
        waitForTag(mapNearbyTag(manege2.stopPointRef))
        // Passages du Manège lus dans le cache (le volet ne lit que le cache) ; écrits une fois le volet ouvert : le démarrage de
        // l'appli purge le cache des quais non favoris.
        runBlocking {
            for (quay in listOf(manege, manege2)) {
                val batch = MapScenario.batch(quay.stopPointRef)
                container.departureCache.replaceStop(quay.stopPointRef, batch.responseAt, MapScenario.now, batch.departures)
            }
        }
        return manege2.stopPointRef
    }

    private fun passage(group: String) = compose.onNode(hasTestTag(mapNearbyPassageTag(group, key, 0)), useUnmergedTree = true)

    private fun waitForPassage(group: String) = waitFor("passage de la ligne 1") { passage(group).assertExists() }

    @Test
    fun `passage touche - le detail de la course s'ouvre, le retour ramene a la fiche du couple`() {
        val group = openList()
        waitForPassage(group)
        passage(group).performSemanticsAction(SemanticsActions.OnClick)
        compose.waitForIdle()
        waitForTag(COURSE_PANEL_TAG)
        compose.onNodeWithText("Course de 13:04").assertExists()
        click(COURSE_BACK_TAG)
        waitForTag(coupleTag(key))
        compose.onNode(hasTestTag(COURSE_PANEL_TAG)).assertDoesNotExist()
    }

    @Test
    fun `passage sans appariement - la fiche s'ouvre sur le couple, sans detail`() {
        schedule.passages = emptyMap()
        val group = openList()
        waitForPassage(group)
        passage(group).performSemanticsAction(SemanticsActions.OnClick)
        compose.waitForIdle()
        waitForTag(coupleTag(key))
        compose.onNode(hasTestTag(COURSE_PANEL_TAG)).assertDoesNotExist()
    }

    @Test
    fun `toucher la carte hors passage - la fiche du quai le plus proche s'ouvre`() {
        val group = openList()
        click(mapNearbyTag(group))
        waitForTag(coupleTag(key))
        assertTrue(compose.onAllNodes(hasTestTag(COURSE_PANEL_TAG)).fetchSemanticsNodes().isEmpty())
    }
}
