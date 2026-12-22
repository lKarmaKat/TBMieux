package dev.karmakat.tbmieux.ui.map

import dev.karmakat.tbmieux.domain.CoupleKey
import dev.karmakat.tbmieux.domain.DepartureBatch
import dev.karmakat.tbmieux.domain.DepartureSource
import dev.karmakat.tbmieux.domain.DirectionResolver
import dev.karmakat.tbmieux.domain.LineSummary
import dev.karmakat.tbmieux.domain.MapFocus
import dev.karmakat.tbmieux.domain.MapStop
import dev.karmakat.tbmieux.domain.NewFavorite
import dev.karmakat.tbmieux.domain.SheetPassages
import dev.karmakat.tbmieux.testutil.FakeFavoriteRepository
import dev.karmakat.tbmieux.testutil.FakeGtfs
import dev.karmakat.tbmieux.testutil.FakeLastStopStore
import dev.karmakat.tbmieux.testutil.FakeSchedule
import dev.karmakat.tbmieux.testutil.FakeStopCatalog
import dev.karmakat.tbmieux.testutil.MainDispatcherRule
import dev.karmakat.tbmieux.testutil.MapScenario
import dev.karmakat.tbmieux.testutil.TestClock
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/** C9 : lectures des quais d'une zone (cinq quais, un par ligne) et « Voir sur la carte » d'un favori mal placé. */
@OptIn(ExperimentalCoroutinesApi::class)
class MapZoneFetchViewModelTest {
    @get:Rule
    val main = MainDispatcherRule()

    private val lines = (1..5).map { LineSummary("L$it", "$it") }

    /** Le quai touché porte toutes les lignes ; la ligne n ne passe (sens 0 et 1) qu'au quai qn. */
    private val stops = (1..5).map { MapStop("q$it", "zone", "Zone", 44.84 + it / 10_000.0, -0.57, if (it == 1) lines else listOf(lines[it - 1])) }
    private val catalog = FakeStopCatalog().also { it.mapStopList = stops }
    private val schedule = FakeSchedule(sequences = (1..5).flatMap { n -> listOf("0", "1").map { ("L$n" to it) to listOf(listOf("q$n", "fin")) } }.toMap())
    private val favorites = FakeFavoriteRepository()
    private val clock = TestClock(MapScenario.now)
    private val calls = mutableListOf<String>()
    private var running = 0
    private var maxRunning = 0

    private fun viewModel(focus: MapFocus? = null) = MapViewModel(
        pickMode = false,
        nearbyRadiusMeters = Int.MAX_VALUE,
        catalog = catalog,
        directions = DirectionResolver(
            departureSource = DepartureSource { _, _ -> error("inutile") },
            catalog = catalog,
            genericLabel = { "Sens $it" },
        ),
        gtfs = FakeGtfs(),
        departures = DepartureSource { stop, _ ->
            calls += stop
            running++
            maxRunning = maxOf(maxRunning, running)
            try {
                // Le dernier quai est lent.
                delay(if (stop == "q5") 5_000 else 100)
            } finally {
                running--
            }
            DepartureBatch(stop, MapScenario.now, emptyList())
        },
        favorites = favorites,
        lastStop = FakeLastStopStore(),
        clock = clock,
        tickMillis = 0,
        schedule = schedule,
        focus = focus,
    )

    @Test
    fun `trois appels au plus a la fois, un seul par quai, chaque quai publie des son arrivee`() = runTest(main.dispatcher) {
        val vm = viewModel()
        runCurrent()
        vm.selectStop("q1")
        runCurrent()
        // Arrêt retouché pendant la lecture : aucune requête en double.
        vm.selectStop("q1")
        advanceTimeBy(1_000)
        val sheet = vm.uiState.value.sheet!!
        assertTrue(sheet.passagesFor(CoupleKey("L2", "0")) is SheetPassages.Loaded)
        assertEquals(SheetPassages.Loading, sheet.passagesFor(CoupleKey("L5", "0")))
        advanceTimeBy(5_000)
        vm.selectStop("q1")
        runCurrent()
        assertEquals(3, maxRunning)
        assertEquals(stops.associate { it.stopPointRef to 1 }, calls.groupingBy { it }.eachCount())
    }

    @Test
    fun `voir sur la carte d un favori mal place - fiche sur le quai qui dessert, favori reconnu et inchange`() = runTest(main.dispatcher) {
        favorites.add(NewFavorite("q1", "L2", "0", "Zone", "2", "Sens 0"))
        val vm = viewModel(MapFocus("q1", "L2", "0"))
        advanceTimeBy(6_000)
        val state = vm.uiState.value
        assertEquals("q2", state.sheet!!.stop.stopPointRef)
        assertEquals("q1", state.favoriteOf(CoupleKey("L2", "0"))?.stopPointRef)
        assertEquals(listOf("q1"), favorites.current.map { it.stopPointRef })
        vm.closeSheet()
    }
}
