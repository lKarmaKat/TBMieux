package dev.karmakat.tbmieux.app

import org.junit.Assert.assertTrue
import dev.karmakat.tbmieux.ui.map.FULL_DIRECTION_TAG
import org.robolectric.Shadows.shadowOf
import android.os.Looper
import android.content.Context
import android.content.Intent
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsMatcher
import dev.karmakat.tbmieux.domain.NewFavorite
import dev.karmakat.tbmieux.ui.map.MAP_ADD_TRIP_TAG
import dev.karmakat.tbmieux.ui.map.MAP_CHOOSE_TAG
import dev.karmakat.tbmieux.ui.map.MAP_CONFIRM_REMOVE_TAG
import dev.karmakat.tbmieux.widget.WidgetIntents
import java.time.Duration
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performSemanticsAction
import androidx.test.core.app.ApplicationProvider
import androidx.work.testing.WorkManagerTestInitHelper
import dev.karmakat.tbmieux.MainActivity
import dev.karmakat.tbmieux.TbmieuxApplication
import dev.karmakat.tbmieux.TestResources
import dev.karmakat.tbmieux.data.api.TbmJson
import dev.karmakat.tbmieux.data.api.dto.StopMonitoringResponse
import dev.karmakat.tbmieux.data.db.LineEntity
import dev.karmakat.tbmieux.data.db.StopAreaEntity
import dev.karmakat.tbmieux.data.db.StopPointEntity
import dev.karmakat.tbmieux.data.db.StopPointLineEntity
import dev.karmakat.tbmieux.data.mapper.toDomain
import dev.karmakat.tbmieux.domain.CoupleKey
import dev.karmakat.tbmieux.domain.DepartureSource
import dev.karmakat.tbmieux.domain.SwitchableClock
import dev.karmakat.tbmieux.domain.normalizeForSearch
import dev.karmakat.tbmieux.testutil.FakeMapSurface
import dev.karmakat.tbmieux.testutil.FakeSchedule
import dev.karmakat.tbmieux.testutil.MapScenario.passage
import dev.karmakat.tbmieux.testutil.TestClock
import dev.karmakat.tbmieux.testutil.awaitUntil
import dev.karmakat.tbmieux.ui.map.coupleTag
import dev.karmakat.tbmieux.ui.map.starTag
import dev.karmakat.tbmieux.ui.map.timetableHourTag
import dev.karmakat.tbmieux.ui.map.timetableRowTag
import java.time.Instant
import java.time.LocalDate
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.android.controller.ActivityController
import org.robolectric.shadows.ShadowLooper

/**
 * C9, avec la vraie `MainActivity`, le vrai `TbmNavHost` et la vraie base : Musée d'Aquitaine, tram B, deux quais de la même zone
 * (3755 sens 0, 3756 sens 1). Les passages sont des extraits de réponses réelles de stop-monitoring (22/12/2026, 19:08 à Paris),
 * passés par le vrai DTO et le vrai mapper ; seuls la carte, le réseau et les horaires du GTFS sont remplacés.
 */
@RunWith(RobolectricTestRunner::class)
class MapZoneQuayWiringTest {
    @get:Rule
    val compose = createEmptyComposeRule()

    private val context: Context get() = ApplicationProvider.getApplicationContext()
    private val container get() = (context as TbmieuxApplication).container
    private val controllers = mutableListOf<ActivityController<MainActivity>>()
    private val clock = TestClock(Instant.parse("2026-12-22T18:08:05Z"))

    private val line = "bordeaux:Line:60:LOC"
    private val quay0 = "bordeaux:StopPoint:BP:3755:LOC"
    private val quay1 = "bordeaux:StopPoint:BP:3756:LOC"
    private val area = "bordeaux:StopPoint:BP:TMUSEE:LOC"
    private val sens0 = CoupleKey(line, "0")
    private val sens1 = CoupleKey(line, "1")
    private val day = LocalDate.of(2026, 12, 22)

    /** Une course par heure de 5 h à 23 h au sens 1 : la rangée d'heures déborde. */
    private val schedule = FakeSchedule(
        sequences = mapOf((line to "0") to listOf(listOf("a", quay0, "b")), (line to "1") to listOf(listOf("b", quay1, "a"))),
        passages = mapOf(
            Triple(line, "1", day) to (5..23).map { passage(100L + it, it, 30, "France Alouette") },
            Triple(line, "0", day) to listOf(passage(1, 19, 20, "Claveau")),
        ).mapKeys { it.key },
    )

    /** Quais demandés à stop-monitoring, avec le quai auquel les horaires sont lus dans [FakeSchedule.requests]. */
    private val fetched = java.util.Collections.synchronizedList(mutableListOf<String>())

    @Volatile
    private var failingQuay: String? = null

    private fun response(quay: String) = TestResources.example("stop-monitoring-musee-${quay.split(":")[3]}.json")

    @Before
    fun setUp() {
        WorkManagerTestInitHelper.initializeTestWorkManager(context)
        (container.clock as SwitchableClock).use(clock)
        container.mapSurfaceOverride = FakeMapSurface()
        container.mapScheduleOverride = schedule
        container.nearbyRadiusOverride = Int.MAX_VALUE
        container.mapDepartureSourceOverride = DepartureSource { stop, _ ->
            fetched += stop
            if (stop == failingQuay) error("réseau coupé")
            TbmJson.decodeFromString<StopMonitoringResponse>(response(stop)).toDomain(stop)
        }
    }

    @After
    fun tearDown() {
        controllers.forEach { runCatching { it.pause().stop().destroy() } }
        controllers.clear()
        ShadowLooper.idleMainLooper()
        (container.clock as SwitchableClock).reset()
        container.mapSurfaceOverride = null
        container.mapScheduleOverride = null
        container.nearbyRadiusOverride = null
        container.mapDepartureSourceOverride = null
    }

    private fun waitFor(what: String, check: () -> Unit) = awaitUntil(what) {
        compose.waitForIdle()
        ShadowLooper.idleMainLooper(60, TimeUnit.MILLISECONDS)
        runCatching(check).isSuccess
    }

    private fun waitForTag(tag: String) = waitFor("« $tag » affiché") { compose.onNode(hasTestTag(tag)).assertExists() }

    private fun click(tag: String) {
        compose.onNode(hasTestTag(tag)).performSemanticsAction(SemanticsActions.OnClick)
        compose.waitForIdle()
    }

    /** Descriptions du nœud et de ses enfants (la carte des passages en porte une par passage). */
    private fun description(tag: String): String {
        fun collect(n: androidx.compose.ui.semantics.SemanticsNode): List<String> =
            n.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty() + n.children.flatMap(::collect)
        return collect(compose.onNode(hasTestTag(tag)).fetchSemanticsNode()).joinToString(" ")
    }

    private fun waitForStop(stop: String) = waitFor("arrêt $stop sélectionné") { compose.onNodeWithText("selected=$stop").assertExists() }

    private fun seed() {
        runBlocking {
            container.database.referentielDao().replaceAll(
                lines = listOf(LineEntity(line, "B", "Tram B")),
                directions = emptyList(),
                areas = listOf(StopAreaEntity(area, "Musée d'Aquitaine", normalizeForSearch("Musée d'Aquitaine"))),
                stopPoints = listOf(
                    StopPointEntity(quay0, area, "Quai Claveau", 44.8355, -0.5745),
                    StopPointEntity(quay1, area, "Quai Pessac", 44.8353, -0.5746),
                ),
                stopPointLines = listOf(StopPointLineEntity(quay0, line), StopPointLineEntity(quay1, line)),
            )
        }
    }

    private fun launch(intent: Intent = Intent(context, MainActivity::class.java)) {
        controllers += Robolectric.buildActivity(MainActivity::class.java, intent).setup()
    }

    private fun openSheet(touched: String) {
        seed()
        launch()
        waitFor("accueil") { compose.onNodeWithText("Mes favoris").assertExists() }
        click("map_entry")
        waitForTag("fake_map_stop_$touched")
        click("fake_map_stop_$touched")
        waitForTag(FULL_DIRECTION_TAG)
    }

    /** Change de sens par le menu « → terminus » de la page de ligne. */
    private fun choose(key: CoupleKey) {
        click(FULL_DIRECTION_TAG)
        val tag = "full_couple_${key.lineRef}_${key.directionRef}"
        waitForTag(tag)
        click(tag)
    }

    private fun waitForPassages(tag: String) = waitFor("passages de $tag") {
        check(description(tag).let { it.contains("min") || it.contains("proche", ignoreCase = true) }) { description(tag) }
    }

    @Test
    fun `quai du sens 1 - sens 1 selectionne, chaque sens a les passages de son quai`() {
        openSheet(quay1)
        waitForPassages(coupleTag(sens1))
        compose.onNode(hasTestTag(coupleTag(sens0))).assertDoesNotExist()
        choose(sens0)
        waitForStop(quay0)
        waitForPassages(coupleTag(sens0))
        assertEquals(setOf(quay0, quay1), fetched.toSet())
    }

    @Test
    fun `quai du sens 1 - les horaires sont lus a ce quai et la rangee montre l heure en cours`() {
        openSheet(quay1)
        waitForTag(timetableRowTag(119))
        assertEquals(listOf<Any>(quay1, line, "1", day), schedule.requests.last())
        waitFor("pastille 19 h visible") { // La rangée est sous la carte (hors écran en hauteur) : seul son défilement horizontal est vérifié.
            val bounds = compose.onNode(hasTestTag(timetableHourTag(19))).fetchSemanticsNode()
            val x = bounds.positionInRoot.x
            assertTrue("x=$x", x >= 0f && x + bounds.size.width <= context.resources.displayMetrics.widthPixels) }
    }

    @Test
    fun `choisir l autre sens - la fiche passe sur son quai, horaires et favori suivent`() {
        openSheet(quay1)
        waitForPassages(coupleTag(sens1))
        choose(sens0)
        waitForStop(quay0)
        click(starTag(sens0))
        waitFor("favori au quai 3755") {
            assertEquals(listOf(quay0), runBlocking { container.favoriteRepository.favorites.first() }.map { it.stopPointRef })
        }
        waitForTag(timetableRowTag(1))
        assertEquals(listOf<Any>(quay0, line, "0", day), schedule.requests.last())
    }

    @Test
    fun `echec de lecture d un autre quai - jamais affiche comme aucun passage`() {
        failingQuay = quay0
        openSheet(quay1)
        waitForPassages(coupleTag(sens1))
        choose(sens0)
        waitForStop(quay0)
        waitFor("échec dit") { compose.onNodeWithText("Passages indisponibles pour le moment.").assertExists() }
        compose.onNodeWithText("Pas de passage prochainement").assertDoesNotExist()
    }

    private fun formValue(label: String, value: String) = waitFor("« $label » = « $value »") {
        val texts = compose.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.Text), useUnmergedTree = true).fetchSemanticsNodes()
            .flatMap { node -> node.config[SemanticsProperties.Text].map { it.text } }
        check(texts.getOrNull(texts.indexOf(label) + 1) == value) { texts.toString() }
    }

    @Test
    fun `apres changement de quai - + Trajet part du quai affiche`() {
        openSheet(quay1)
        choose(sens0)
        waitForStop(quay0)
        click(MAP_ADD_TRIP_TAG)
        waitForTag("step_form")
        formValue("Monter à", "Quai Claveau")
    }

    @Test
    fun `mode favori, apres changement de quai - Choisir cet arret renvoie le quai affiche`() {
        seed()
        launch(WidgetIntents.addFavorite(context))
        waitFor("ajout") { compose.onNodeWithText("Par ligne").assertExists() }
        click("add_choose_on_map")
        waitForTag("fake_map_stop_$quay1")
        click("fake_map_stop_$quay1")
        waitForTag(FULL_DIRECTION_TAG)
        choose(sens0)
        waitForStop(quay0)
        click(MAP_CHOOSE_TAG)
        waitFor("lignes du quai choisi") {
            compose.onNodeWithText("Choisissez la ligne").assertExists()
            compose.onNodeWithText("Quai Claveau", substring = true).assertExists()
        }
    }

    @Test
    fun `deux quais - un appel par quai, la page s'actualise seule au delai des reglages sans depasser 15 s par quai`() {
        runBlocking { container.liveRefreshPreferences.setSeconds(15) }
        try {
            openSheet(quay1)
            waitForPassages(coupleTag(sens1))
                        assertEquals(mapOf(quay0 to 1, quay1 to 1), fetched.toList().groupingBy { it }.eachCount())
            clock.advance(Duration.ofSeconds(20))
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(16))
            waitFor("deux quais relus") { assertEquals(mapOf(quay0 to 2, quay1 to 2), fetched.toList().groupingBy { it }.eachCount()) }
        } finally {
            runBlocking { container.liveRefreshPreferences.setSeconds(30) }
        }
    }

    private fun addFavoriteAt(quay: String, key: CoupleKey) = runBlocking {
        container.favoriteRepository.add(NewFavorite(quay, key.lineRef, key.directionRef, "Musée", "B", "Claveau"))
    }

    private fun favoriteStops() = runBlocking { container.favoriteRepository.favorites.first() }.map { it.stopPointRef }

    @Test
    fun `favori sur un quai qui ne dessert pas le sens - etoile pleine, sans doublon ni migration, et retirable`() {
        seed()
        launch()
        waitFor("accueil") { compose.onNodeWithText("Mes favoris").assertExists() }
        addFavoriteAt(quay1, sens0)
        click("map_entry")
        waitForTag("fake_map_stop_$quay1")
        click("fake_map_stop_$quay1")
        waitForTag(FULL_DIRECTION_TAG)
        choose(sens0)
        waitForTag(starTag(sens0))
        waitFor("étoile pleine") {
            assertEquals(ToggleableState.On, compose.onNode(hasTestTag(starTag(sens0))).fetchSemanticsNode().config.getOrNull(SemanticsProperties.ToggleableState))
        }
        assertEquals(listOf(quay1), favoriteStops())
        click(starTag(sens0))
        waitForTag(MAP_CONFIRM_REMOVE_TAG)
        click(MAP_CONFIRM_REMOVE_TAG)
        waitFor("favori retiré") { assertEquals(emptyList<String>(), favoriteStops()) }
    }
}
