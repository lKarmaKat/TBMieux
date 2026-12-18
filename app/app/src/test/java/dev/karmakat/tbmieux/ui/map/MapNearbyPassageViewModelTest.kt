package dev.karmakat.tbmieux.ui.map

import dev.karmakat.tbmieux.domain.CoupleKey
import dev.karmakat.tbmieux.domain.DepartureSource
import dev.karmakat.tbmieux.domain.DirectionResolver
import dev.karmakat.tbmieux.domain.RefreshDepartures
import dev.karmakat.tbmieux.testutil.FakeDepartureCache
import dev.karmakat.tbmieux.testutil.FakeDepartureSource
import dev.karmakat.tbmieux.testutil.FakeFavoriteRepository
import dev.karmakat.tbmieux.testutil.FakeLastStopStore
import dev.karmakat.tbmieux.testutil.FakeSchedule
import dev.karmakat.tbmieux.testutil.MainDispatcherRule
import dev.karmakat.tbmieux.testutil.MapScenario
import dev.karmakat.tbmieux.testutil.MapScenario.l1
import dev.karmakat.tbmieux.testutil.MapScenario.manege
import dev.karmakat.tbmieux.testutil.TestClock
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test

/** Toucher un passage d'une carte de l'onglet « Proches » (C7 T6, D9) : détail de la course apparié, sinon fiche du couple. */
@OptIn(ExperimentalCoroutinesApi::class)
class MapNearbyPassageViewModelTest {
    @get:Rule
    val main = MainDispatcherRule()

    private val catalog = MapScenario.catalog()
    private val clock = TestClock(MapScenario.now)
    private val cache = FakeDepartureCache()
    private val source = FakeDepartureSource().also { s ->
        listOf(manege, MapScenario.manege2, MapScenario.quinconces, MapScenario.lointain).forEach { s.batches[it.stopPointRef] = MapScenario.batch(it.stopPointRef) }
    }
    private val schedule = MapScenario.schedule()
    private val key = CoupleKey(l1.lineRef, "0")

    private fun TestScope.started(): MapViewModel {
        val vm = MapViewModel(
            pickMode = false,
            catalog = catalog,
            directions = DirectionResolver(DepartureSource { _, _ -> error("pas de résolveur ici") }, catalog, genericLabel = { if (it == "0") "Aller" else "Retour" }),
            gtfs = MapScenario.gtfs(),
            departures = DepartureSource { stop, _ -> MapScenario.batch(stop) },
            favorites = FakeFavoriteRepository(),
            lastStop = FakeLastStopStore(),
            clock = clock,
            tickMillis = 0,
            schedule = schedule,
            departureCache = cache,
            refreshDepartures = RefreshDepartures(source, cache, FakeFavoriteRepository(), clock),
        )
        runCurrent(); vm.toggleNearby(); runCurrent()
        return vm
    }

    private fun MapViewModel.manegeGroup() = uiState.value.nearby.first { it.name == "Manège" }

    @Test
    fun `passage apparie - le detail de la course s'ouvre sur la fiche du quai`() = runTest(main.dispatcher) {
        val vm = started()
        vm.openNearbyPassage(vm.manegeGroup().stopPointRef, key, "j-1-0-4")
        runCurrent()
        val sheet = vm.uiState.value.sheet!!
        assertEquals(manege.stopPointRef, sheet.stop.stopPointRef)
        assertEquals(key, sheet.selected)
        assertEquals(3L, sheet.course?.passage?.tripId) // 13:04 : la course apparie au passage temps reel de +4 min
    }

    @Test
    fun `passage inconnu du cache - la fiche s'ouvre sur le couple, sans detail`() = runTest(main.dispatcher) {
        val vm = started()
        vm.openNearbyPassage(vm.manegeGroup().stopPointRef, key, "inconnu")
        runCurrent()
        val sheet = vm.uiState.value.sheet!!
        assertEquals(key, sheet.selected)
        assertNull(sheet.course)
    }

    @Test
    fun `horaires du jour indisponibles ou sans correspondance - fiche du couple, sans detail`() = runTest(main.dispatcher) {
        schedule.passages = emptyMap()
        val vm = started()
        vm.openNearbyPassage(vm.manegeGroup().stopPointRef, key, "j-1-0-4")
        runCurrent()
        val sheet = vm.uiState.value.sheet!!
        assertNotNull(sheet)
        assertEquals(key, sheet.selected)
        assertNull(sheet.course)
    }

    @Test
    fun `retour du detail - la fiche reste ouverte au meme couple`() = runTest(main.dispatcher) {
        val vm = started()
        vm.openNearbyPassage(vm.manegeGroup().stopPointRef, key, "j-1-0-4")
        runCurrent()
        vm.closeCourse()
        runCurrent()
        val sheet = vm.uiState.value.sheet!!
        assertNull(sheet.course)
        assertEquals(key, sheet.selected)
    }
}
