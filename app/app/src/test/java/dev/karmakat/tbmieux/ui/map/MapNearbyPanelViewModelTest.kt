package dev.karmakat.tbmieux.ui.map

import dev.karmakat.tbmieux.domain.CameraPadding
import dev.karmakat.tbmieux.domain.DepartureSource
import dev.karmakat.tbmieux.domain.DirectionResolver
import dev.karmakat.tbmieux.domain.GeoPoint
import dev.karmakat.tbmieux.domain.LocationResult
import dev.karmakat.tbmieux.domain.MapSearch
import dev.karmakat.tbmieux.domain.SheetDetent
import dev.karmakat.tbmieux.domain.UserFix
import dev.karmakat.tbmieux.testutil.FakeFavoriteRepository
import dev.karmakat.tbmieux.testutil.FakeLastStopStore
import dev.karmakat.tbmieux.testutil.FakeLocationProvider
import dev.karmakat.tbmieux.testutil.FakeStopCatalog
import dev.karmakat.tbmieux.testutil.MainDispatcherRule
import dev.karmakat.tbmieux.testutil.MapScenario
import dev.karmakat.tbmieux.testutil.MapScenario.manege
import dev.karmakat.tbmieux.testutil.TestClock
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/** Volet des arrêts proches (C6) côté modèle de vue : crans, « Ma position » avec marge de caméra, suivi. Aucune source bloquante. */
@OptIn(ExperimentalCoroutinesApi::class)
class MapNearbyPanelViewModelTest {
    @get:Rule
    val main = MainDispatcherRule()

    private val catalog: FakeStopCatalog = MapScenario.catalog()
    private val provider = FakeLocationProvider()
    private val here = UserFix(GeoPoint(44.8402, -0.6401), 25f)
    private val cover88 = CameraPadding(topDp = 72f, bottomDp = 88f)
    private val coverHalf = CameraPadding(topDp = 72f, bottomDp = 211f)

    private fun viewModel() = MapViewModel(
        pickMode = false,
        nearbyRadiusMeters = Int.MAX_VALUE, // scénario étalé sur des kilomètres (rayon réel : NearbyDefaults)
        catalog = catalog,
        directions = DirectionResolver(
            departureSource = DepartureSource { _, _ -> error("pas de résolveur ici") },
            catalog = catalog,
            genericLabel = { ref -> if (ref == "0") "Aller" else "Retour" },
        ),
        gtfs = MapScenario.gtfs(),
        departures = DepartureSource { stop, _ -> MapScenario.batch(stop) },
        favorites = FakeFavoriteRepository(),
        lastStop = FakeLastStopStore(),
        clock = TestClock(MapScenario.now),
        tickMillis = 0,
        locationProvider = provider,
    )

    private fun TestScope.started(): MapViewModel {
        val vm = viewModel()
        runCurrent()
        return vm
    }

    @Test
    fun `le volet s'ouvre au cran reduit`() = runTest(main.dispatcher) {
        assertEquals(SheetDetent.Collapsed, started().uiState.value.nearbyDetent)
    }

    @Test
    fun `haut bas et bouton - les crans s'enchainent, jamais de fermeture`() = runTest(main.dispatcher) {
        val vm = started()
        vm.nearbyDown()
        assertEquals(SheetDetent.Collapsed, vm.uiState.value.nearbyDetent)
        vm.toggleNearby()
        assertEquals(SheetDetent.Half, vm.uiState.value.nearbyDetent)
        vm.toggleNearby()
        assertEquals(SheetDetent.Full, vm.uiState.value.nearbyDetent)
        vm.nearbyUp()
        assertEquals(SheetDetent.Full, vm.uiState.value.nearbyDetent)
        vm.toggleNearby()
        assertEquals(SheetDetent.Collapsed, vm.uiState.value.nearbyDetent)
        vm.setNearbyDetent(SheetDetent.Full)
        vm.nearbyDown()
        vm.nearbyDown()
        vm.nearbyDown()
        assertEquals(SheetDetent.Collapsed, vm.uiState.value.nearbyDetent)
    }

    @Test
    fun `le cran du volet survit a l'ouverture et a la fermeture d'une fiche`() = runTest(main.dispatcher) {
        val vm = started()
        vm.setNearbyDetent(SheetDetent.Half)
        vm.selectStop(manege.stopPointRef)
        runCurrent()
        vm.closeSheet()
        assertEquals(SheetDetent.Half, vm.uiState.value.nearbyDetent)
    }

    @Test
    fun `Ma position - la camera est centree avec la marge de la zone masquee`() = runTest(main.dispatcher) {
        provider.result = LocationResult.Found(here)
        val vm = started()
        vm.onCoverChanged(cover88)
        vm.locate()
        runCurrent()
        val state = vm.uiState.value
        assertEquals(here.point, state.camera.target)
        assertEquals(cover88, state.camera.padding)
        assertTrue(state.following)
    }

    @Test
    fun `suivi - un changement de cran recentre la position avec la nouvelle marge et le zoom de la camera demandee`() = runTest(main.dispatcher) {
        provider.result = LocationResult.Found(here)
        val vm = started()
        vm.onCoverChanged(cover88)
        vm.locate()
        runCurrent()
        // Zoom rapporté par la carte périmé (animation pas finie) : le recentrage garde celui de la caméra demandée.
        vm.onCameraIdle(here.point.latitude, here.point.longitude, 12.0)
        val before = vm.uiState.value.camera.id
        vm.onCoverChanged(coverHalf)
        val camera = vm.uiState.value.camera
        assertTrue(camera.id > before)
        assertEquals(here.point, camera.target)
        assertEquals(coverHalf, camera.padding)
        assertEquals(MapViewModel.USER_ZOOM, camera.zoom, 0.0)
        // Même marge : rien à refaire.
        vm.onCoverChanged(coverHalf)
        assertEquals(camera.id, vm.uiState.value.camera.id)
    }

    @Test
    fun `sans Ma position active, un changement de cran ne bouge pas la camera`() = runTest(main.dispatcher) {
        val vm = started()
        val before = vm.uiState.value.camera.id
        vm.onCoverChanged(cover88)
        vm.onCoverChanged(coverHalf)
        assertEquals(before, vm.uiState.value.camera.id)
        assertEquals(coverHalf, vm.uiState.value.cover)
    }

    @Test
    fun `un geste sur la carte, l'ouverture d'une fiche ou l'effacement arretent le suivi`() = runTest(main.dispatcher) {
        provider.result = LocationResult.Found(here)
        val vm = started()
        vm.onCoverChanged(cover88)
        vm.locate()
        runCurrent()
        vm.onUserMovedMap()
        assertFalse(vm.uiState.value.following)
        val before = vm.uiState.value.camera.id
        vm.onCoverChanged(coverHalf)
        assertEquals(before, vm.uiState.value.camera.id)

        vm.locate()
        runCurrent()
        assertTrue(vm.uiState.value.following)
        vm.selectStop(manege.stopPointRef)
        assertFalse(vm.uiState.value.following)

        vm.closeSheet()
        vm.locate()
        runCurrent()
        assertTrue(vm.uiState.value.following)
        vm.clearLocation()
        assertFalse(vm.uiState.value.following)
    }

    @Test
    fun `une camera demandee ailleurs (recherche, arret choisi) est centree dans la zone visible`() = runTest(main.dispatcher) {
        val vm = started()
        vm.onCoverChanged(coverHalf)
        vm.onQueryChange("quin")
        advanceTimeBy(MapViewModel.SEARCH_DEBOUNCE_MILLIS + 1)
        runCurrent()
        vm.selectGroup((vm.uiState.value.search as MapSearch.Results).groups.single())
        runCurrent()
        assertEquals(coverHalf, vm.uiState.value.camera.padding)
    }
}
