package dev.karmakat.tbmieux.ui.map

import dev.karmakat.tbmieux.domain.CoupleKey
import dev.karmakat.tbmieux.domain.DepartureSource
import dev.karmakat.tbmieux.domain.DirectionResolver
import dev.karmakat.tbmieux.domain.MapDefaults
import dev.karmakat.tbmieux.domain.MapFocus
import dev.karmakat.tbmieux.testutil.FakeFavoriteRepository
import dev.karmakat.tbmieux.testutil.FakeLastStopStore
import dev.karmakat.tbmieux.testutil.MainDispatcherRule
import dev.karmakat.tbmieux.testutil.MapScenario
import dev.karmakat.tbmieux.testutil.MapScenario.l1
import dev.karmakat.tbmieux.testutil.MapScenario.l34
import dev.karmakat.tbmieux.testutil.MapScenario.manege
import dev.karmakat.tbmieux.testutil.TestClock
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test

/** « Voir sur la carte » depuis la fiche d'un favori (C4, specs/09 §3.7), sans MapLibre ni Compose. */
@OptIn(ExperimentalCoroutinesApi::class)
class MapFocusViewModelTest {
    @get:Rule
    val main = MainDispatcherRule()

    private val catalog = MapScenario.catalog()
    private val lastStop = FakeLastStopStore()

    private fun viewModel(focus: MapFocus?) = MapViewModel(
        pickMode = false,
        nearbyRadiusMeters = Int.MAX_VALUE, // scénario étalé sur des kilomètres (rayon réel : NearbyDefaults)
        catalog = catalog,
        directions = DirectionResolver(
            departureSource = DepartureSource { _, _ -> error("pas de réseau") },
            catalog = catalog,
            genericLabel = { ref -> if (ref == "0") "Aller" else if (ref == "1") "Retour" else "Sens $ref" },
        ),
        gtfs = MapScenario.gtfs(),
        departures = DepartureSource { stop, _ -> MapScenario.batch(stop) },
        favorites = FakeFavoriteRepository(),
        lastStop = lastStop,
        clock = TestClock(MapScenario.now),
        tickMillis = 0,
        focus = focus,
    )

    @Test
    fun `ouverture sur un favori - la fiche de son arret est ouverte avec son couple, la carte cadree sur l'arret`() = runTest(main.dispatcher) {
        val vm = viewModel(MapFocus(manege.stopPointRef, l34.lineRef, "1"))
        runCurrent()
        val state = vm.uiState.value
        assertEquals(manege.stopPointRef, state.sheet?.stop?.stopPointRef)
        assertEquals(CoupleKey(l34.lineRef, "1"), state.sheet?.selected)
        assertEquals(manege.position, state.camera.target)
        assertEquals(MapDefaults.STOP_ZOOM, state.camera.zoom, 0.0)
    }

    @Test
    fun `le couple du favori n'existe plus - la fiche s'ouvre avec le premier couple`() = runTest(main.dispatcher) {
        val vm = viewModel(MapFocus(manege.stopPointRef, "bordeaux:Line:99:LOC", "0"))
        runCurrent()
        assertNotNull(vm.uiState.value.sheet)
        assertEquals(l1.lineRef, vm.uiState.value.sheet?.selected?.lineRef)
    }

    @Test
    fun `arret disparu du referentiel - aucune fiche, la carte reste libre`() = runTest(main.dispatcher) {
        val vm = viewModel(MapFocus("bordeaux:StopPoint:BP:9999:LOC", l1.lineRef, "0"))
        runCurrent()
        assertNull(vm.uiState.value.sheet)
        assertEquals(true, vm.uiState.value.ready)
    }

    @Test
    fun `sans focus - comportement inchange, aucune fiche`() = runTest(main.dispatcher) {
        val vm = viewModel(null)
        runCurrent()
        assertNull(vm.uiState.value.sheet)
    }

    @Test
    fun `fermer la fiche puis retoucher un autre arret ne rejoue pas le focus`() = runTest(main.dispatcher) {
        val vm = viewModel(MapFocus(manege.stopPointRef, l34.lineRef, "1"))
        runCurrent()
        vm.closeSheet()
        runCurrent()
        assertNull(vm.uiState.value.sheet)
        vm.retryLoad()
        runCurrent()
        assertNull(vm.uiState.value.sheet)
    }
}
