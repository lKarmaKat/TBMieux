package dev.karmakat.tbmieux.app

import android.content.Context
import android.content.Intent
import android.os.Looper
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.performSemanticsAction
import androidx.test.core.app.ApplicationProvider
import androidx.work.testing.WorkManagerTestInitHelper
import dev.karmakat.tbmieux.MainActivity
import dev.karmakat.tbmieux.TbmieuxApplication
import dev.karmakat.tbmieux.data.db.StopPointEntity
import dev.karmakat.tbmieux.data.db.StopPointLineEntity
import dev.karmakat.tbmieux.data.db.LineEntity
import dev.karmakat.tbmieux.data.db.StopAreaEntity
import dev.karmakat.tbmieux.domain.ActivationRange
import dev.karmakat.tbmieux.domain.DepartureSource
import dev.karmakat.tbmieux.domain.SwitchableClock
import dev.karmakat.tbmieux.domain.VehicleFeed
import dev.karmakat.tbmieux.domain.normalizeForSearch
import dev.karmakat.tbmieux.testutil.FakeMapSurface
import dev.karmakat.tbmieux.testutil.FakeVehiclePositions
import dev.karmakat.tbmieux.testutil.MapScenario
import dev.karmakat.tbmieux.testutil.TestClock
import dev.karmakat.tbmieux.testutil.TripMapScenario
import dev.karmakat.tbmieux.testutil.TripScenario
import dev.karmakat.tbmieux.testutil.awaitUntil
import dev.karmakat.tbmieux.testutil.vehicle
import dev.karmakat.tbmieux.ui.map.BUS_STATUS_TAG
import dev.karmakat.tbmieux.ui.map.MAP_SCREEN_TAG
import dev.karmakat.tbmieux.ui.map.coupleTag
import dev.karmakat.tbmieux.ui.trips.TRIP_MAP_SCREEN_TAG
import dev.karmakat.tbmieux.ui.trips.TRIP_VIEW_MAP_TAG
import dev.karmakat.tbmieux.ui.trips.tripCardTag
import dev.karmakat.tbmieux.ui.trips.tripDetailButtonTag
import java.time.Duration
import java.time.Instant
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import org.robolectric.shadows.ShadowLooper

/**
 * Câblage des bus (C5, specs/12) avec la vraie `MainActivity` et le vrai `TbmNavHost` : la source et l'intervalle arrivent aux deux
 * ViewModels, marqueurs, bulle et texte s'affichent, l'écran en arrière-plan n'appelle plus. Seules la vue de carte et les sources
 * réseau sont remplacées.
 */
@RunWith(RobolectricTestRunner::class)
class BusMapWiringTest {
    @get:Rule
    val compose = createEmptyComposeRule()

    private val context: Context get() = ApplicationProvider.getApplicationContext()
    private val container get() = (context as TbmieuxApplication).container
    private val controllers = mutableListOf<ActivityController<MainActivity>>()
    private val buses = FakeVehiclePositions()

    @Before
    fun setUp() {
        WorkManagerTestInitHelper.initializeTestWorkManager(context)
        container.mapSurfaceOverride = FakeMapSurface()
        container.vehiclePositionSourceOverride = buses
        container.nearbyRadiusOverride = Int.MAX_VALUE
    }

    @After
    fun tearDown() {
        controllers.forEach { runCatching { it.pause().stop().destroy() } }
        controllers.clear()
        ShadowLooper.idleMainLooper()
        (container.clock as SwitchableClock).reset()
        container.mapSurfaceOverride = null
        container.vehiclePositionSourceOverride = null
        container.nearbyRadiusOverride = null
        container.mapDepartureSourceOverride = null
        container.mapScheduleOverride = null
        container.tripDepartureSourceOverride = null
        container.tripTimetableSourceOverride = null
    }

    private fun feed(now: Instant, vararg ids: Pair<String, String>) =
        VehicleFeed(ids.map { (id, line) -> vehicle(id, line, "0", now.minusSeconds(25)) }, fetchedAt = now)

    private fun launch(): ActivityController<MainActivity> =
        Robolectric.buildActivity(MainActivity::class.java, Intent(context, MainActivity::class.java)).setup().also { controllers += it }

    private fun waitFor(what: String, check: () -> Unit) = awaitUntil(what) {
        compose.waitForIdle()
        ShadowLooper.idleMainLooper()
        runCatching(check).isSuccess
    }

    private fun waitForTag(tag: String) = waitFor("$tag affiché") { compose.onNode(hasTestTag(tag)).assertExists() }

    private fun click(tag: String) {
        waitForTag(tag)
        compose.onNode(hasTestTag(tag)).performSemanticsAction(SemanticsActions.OnClick)
        compose.waitForIdle()
    }

    private fun textOf(tag: String): String =
        compose.onNode(hasTestTag(tag)).fetchSemanticsNode().config.getOrNull(SemanticsProperties.Text)?.joinToString("") { it.text }.orEmpty()

    private fun waitForTextOf(tag: String, text: String) = waitFor("$tag = $text") { assertEquals(text, textOf(tag)) }

    private fun advance(seconds: Long) {
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(seconds))
        compose.waitForIdle()
    }

    /** Rafraîchissement, arrière-plan et retour : commun aux deux écrans. */
    private fun checkLoop(activity: ActivityController<MainActivity>, now: Instant, line: String) {
        val camera = textOf("fake_map_camera")
        buses.feed = feed(now, "b1" to line, "b2" to line)
        advance(21)
        waitForTextOf("fake_map_buses", "buses=2")
        waitForTextOf(BUS_STATUS_TAG, "2 bus en circulation")
        assertEquals(camera, textOf("fake_map_camera"))
        click("fake_map_empty")
        waitForTextOf("fake_map_bus_bubble", "bus_bubble=null")
        click("fake_map_bus_b1")
        waitFor("bulle ouverte") { check(textOf("fake_map_bus_bubble") != "bus_bubble=null") }
        click("fake_map_empty")
        waitForTextOf("fake_map_bus_bubble", "bus_bubble=null")
        buses.feed = VehicleFeed(fetchedAt = now)
        advance(21)
        waitForTextOf(BUS_STATUS_TAG, "Aucun bus localisé")
        buses.feed = VehicleFeed(lastFailed = true)
        advance(21)
        waitForTextOf(BUS_STATUS_TAG, "Positions des bus indisponibles")
        assertEquals(camera, textOf("fake_map_camera"))
        activity.pause().stop()
        ShadowLooper.idleMainLooper()
        val calls = buses.calls
        advance(90)
        assertEquals(calls, buses.calls)
        activity.restart().start().resume()
        waitFor("reprise") { check(buses.calls > calls) }
    }

    @Test
    fun `fiche d arret - marqueurs, bulle, texte, actualisation et arret en arriere plan`() {
        val now = MapScenario.now
        val line = MapScenario.l1.lineRef
        (container.clock as SwitchableClock).use(TestClock(now))
        container.mapScheduleOverride = MapScenario.schedule()
        container.mapDepartureSourceOverride = DepartureSource { stop, _ -> MapScenario.batch(stop) }
        runBlocking {
            container.database.referentielDao().replaceAll(
                lines = listOf(MapScenario.l1, MapScenario.l34, MapScenario.l59).map { LineEntity(it.lineRef, it.code, "Ligne ${it.code}") },
                directions = emptyList(),
                areas = listOf(StopAreaEntity(MapScenario.manege.areaRef!!, "Manège", normalizeForSearch("Manège"))),
                stopPoints = MapScenario.stops.map { StopPointEntity(it.stopPointRef, it.areaRef, it.name, it.latitude, it.longitude) },
                stopPointLines = MapScenario.stops.flatMap { s -> s.lines.map { StopPointLineEntity(s.stopPointRef, it.lineRef) } },
            )
        }
        buses.feed = feed(now, "b1" to line)
        val activity = launch()
        waitFor("accueil") { compose.onNode(hasTestTag("map_entry")).assertExists() }
        click("map_entry")
        waitForTag(MAP_SCREEN_TAG)
        click("fake_map_stop_${MapScenario.manege.stopPointRef}")
        click(coupleTag(dev.karmakat.tbmieux.domain.CoupleKey(line, "0")))
        waitForTextOf("fake_map_buses", "buses=1")
        waitForTextOf(BUS_STATUS_TAG, "1 bus en circulation")
        click("fake_map_bus_b1")
        waitFor("bulle") {
            val bubble = textOf("fake_map_bus_bubble")
            check(bubble.startsWith("bus_bubble=1 → ") && bubble.endsWith(" · il y a 25 s")) { bubble }
        }
        click("fake_map_bus_b1")
        waitForTextOf("fake_map_bus_bubble", "bus_bubble=null")
        checkLoop(activity, now, line)
    }

    @Test
    fun `carte d un trajet - marqueurs, bulle, texte, actualisation et arret en arriere plan`() {
        val now = TripScenario.now
        (container.clock as SwitchableClock).use(TestClock(now))
        val sources = TripScenario.sources()
        container.tripDepartureSourceOverride = sources
        container.tripTimetableSourceOverride = sources
        TripMapScenario.seed(container)
        val tripId = runBlocking { container.tripRepository.save(TripScenario.trip(range = ActivationRange.morning()).copy(id = 0))!! }
        buses.feed = feed(now, "b1" to "L1")
        val activity = launch()
        click("trips_entry")
        waitForTag(tripCardTag(tripId))
        click(tripDetailButtonTag(tripId))
        click(TRIP_VIEW_MAP_TAG)
        waitForTag(TRIP_MAP_SCREEN_TAG)
        waitForTextOf("fake_map_buses", "buses=1")
        waitForTextOf(BUS_STATUS_TAG, "1 bus en circulation")
        click("fake_map_bus_b1")
        waitFor("bulle") {
            val bubble = textOf("fake_map_bus_bubble")
            check(bubble.startsWith("bus_bubble=L1 → ") && bubble.endsWith(" · il y a 25 s")) { bubble }
        }
        checkLoop(activity, now, "L1")
    }
}
