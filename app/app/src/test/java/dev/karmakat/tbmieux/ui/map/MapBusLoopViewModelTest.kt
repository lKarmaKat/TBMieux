package dev.karmakat.tbmieux.ui.map

import dev.karmakat.tbmieux.domain.CoupleKey
import dev.karmakat.tbmieux.domain.DepartureSource
import dev.karmakat.tbmieux.domain.DirectionResolver
import dev.karmakat.tbmieux.domain.SheetDetent
import dev.karmakat.tbmieux.domain.VehicleFeed
import dev.karmakat.tbmieux.testutil.FakeFavoriteRepository
import dev.karmakat.tbmieux.testutil.FakeLastStopStore
import dev.karmakat.tbmieux.testutil.FakeVehiclePositions
import dev.karmakat.tbmieux.testutil.MainDispatcherRule
import dev.karmakat.tbmieux.testutil.MapScenario
import dev.karmakat.tbmieux.testutil.MapScenario.l1
import dev.karmakat.tbmieux.testutil.MapScenario.manege
import dev.karmakat.tbmieux.testutil.TestClock
import dev.karmakat.tbmieux.testutil.vehicle
import java.time.Duration
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/** Boucle des bus de la fiche (C5, specs/12 §3). La boucle est infinie : la fiche est toujours refermée, sans `advanceUntilIdle()`. */
@OptIn(ExperimentalCoroutinesApi::class)
class MapBusLoopViewModelTest {
    @get:Rule
    val main = MainDispatcherRule()

    private val catalog = MapScenario.catalog()
    private val clock = TestClock(MapScenario.now)
    private val buses = FakeVehiclePositions(
        VehicleFeed(
            positions = listOf(
                vehicle("aller", l1.lineRef, "0", MapScenario.now),
                vehicle("retour", l1.lineRef, "1", MapScenario.now),
            ),
            fetchedAt = MapScenario.now,
        ),
    )
    private var opened: MapViewModel? = null

    private fun viewModel(pickMode: Boolean = false) = MapViewModel(
        pickMode = pickMode,
        catalog = catalog,
        directions = DirectionResolver(DepartureSource { _, _ -> error("non") }, catalog, genericLabel = { "Sens $it" }),
        gtfs = MapScenario.gtfs(),
        departures = DepartureSource { stop, _ -> MapScenario.batch(stop) },
        favorites = FakeFavoriteRepository(),
        lastStop = FakeLastStopStore(),
        clock = clock,
        tickMillis = 0,
        schedule = MapScenario.schedule(),
        vehiclePositions = buses,
        busRefreshInterval = BusLoop.REFRESH_INTERVAL,
    )

    private fun loopTest(body: suspend TestScope.() -> Unit) = runTest(main.dispatcher) {
        try {
            body()
        } finally {
            opened?.closeSheet()
            runCurrent()
        }
    }

    private fun TestScope.started(pickMode: Boolean = false): MapViewModel = viewModel(pickMode).also {
        opened = it
        runCurrent()
        it.selectStop(manege.stopPointRef)
        runCurrent()
        it.selectCouple(CoupleKey(l1.lineRef, "0"))
        runCurrent()
    }

    private fun TestScope.cycle(by: Duration = BusLoop.REFRESH_INTERVAL) {
        clock.advance(by)
        advanceTimeBy(by.toMillis())
        runCurrent()
    }

    private fun MapViewModel.ids() = uiState.value.buses?.vehicles?.map { it.id }

    /** Plus aucun appel pendant deux minutes, et plus de bus dans l'etat. */
    private fun TestScope.assertStopped(vm: MapViewModel) {
        runCurrent()
        val calls = buses.calls
        cycle(Duration.ofSeconds(120))
        assertEquals(calls, buses.calls)
        assertNull(vm.uiState.value.buses)
    }

    @Test
    fun `sans fiche - aucun appel`() = loopTest {
        val vm = viewModel().also { opened = it }
        runCurrent()
        assertStopped(vm)
        assertEquals(0, buses.calls)
    }

    @Test
    fun `fiche ouverte - les bus du couple selectionne, relus toutes les 20 secondes`() = loopTest {
        val vm = started()
        assertEquals(listOf("aller"), vm.ids())
        val calls = buses.calls
        cycle()
        assertEquals(calls + 1, buses.calls)
        cycle()
        assertEquals(calls + 2, buses.calls)
    }

    @Test
    fun `changement de sens - les bus du nouveau sens sans attendre le cycle`() = loopTest {
        val vm = started()
        vm.selectCouple(CoupleKey(l1.lineRef, "1"))
        runCurrent()
        assertEquals(listOf("retour"), vm.ids())
    }

    @Test
    fun `plein ecran - arret, retour a mi-hauteur - reprise immediate`() = loopTest {
        val vm = started()
        vm.setDetent(SheetDetent.Full)
        assertStopped(vm)
        vm.setDetent(SheetDetent.Half)
        runCurrent()
        assertEquals(listOf("aller"), vm.ids())
    }

    @Test
    fun `bandeau reduit - la carte reste visible, la boucle continue`() = loopTest {
        val vm = started()
        vm.setDetent(SheetDetent.Collapsed)
        runCurrent()
        val calls = buses.calls
        cycle()
        assertEquals(calls + 1, buses.calls)
    }

    @Test
    fun `detail d'une course - arret, reprise au retour`() = loopTest {
        val vm = started()
        vm.openCourse(MapScenario.dayPassages[2])
        assertStopped(vm)
        vm.closeCourse()
        runCurrent()
        assertEquals(listOf("aller"), vm.ids())
    }

    @Test
    fun `arriere-plan - arret, reprise au retour`() = loopTest {
        val vm = started()
        vm.setNearbyForeground(false)
        assertStopped(vm)
        vm.setNearbyForeground(true)
        runCurrent()
        assertEquals(listOf("aller"), vm.ids())
    }

    @Test
    fun `fermeture de la fiche - arret`() = loopTest {
        val vm = started()
        vm.closeSheet()
        assertStopped(vm)
    }

    @Test
    fun `mode choisir - aucun bus`() = loopTest {
        val vm = started(pickMode = true)
        assertStopped(vm)
        assertEquals(0, buses.calls)
    }

    @Test
    fun `echec apres un succes - les positions restent puis expirent a 3 minutes`() = loopTest {
        val vm = started()
        buses.feed = buses.feed.copy(lastFailed = true)
        cycle(Duration.ofSeconds(180))
        assertEquals(listOf("aller"), vm.ids())
        assertEquals(false, vm.uiState.value.buses?.unavailable)
        cycle()
        assertEquals(emptyList<String>(), vm.ids())
    }

    @Test
    fun `echec sans aucune donnee - indisponible, puis le reseau revient`() = loopTest {
        val ok = buses.feed
        buses.feed = VehicleFeed(lastFailed = true)
        val vm = started()
        assertTrue(vm.uiState.value.buses!!.unavailable)
        buses.feed = ok
        cycle()
        assertEquals(false, vm.uiState.value.buses?.unavailable)
        assertEquals(listOf("aller"), vm.ids())
    }
}
