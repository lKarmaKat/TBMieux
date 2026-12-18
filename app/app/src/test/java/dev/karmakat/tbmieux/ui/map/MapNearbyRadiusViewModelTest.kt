package dev.karmakat.tbmieux.ui.map

import dev.karmakat.tbmieux.domain.DepartureSource
import dev.karmakat.tbmieux.domain.DirectionResolver
import dev.karmakat.tbmieux.domain.GeoPoint
import dev.karmakat.tbmieux.domain.MapStop
import dev.karmakat.tbmieux.domain.RefreshDepartures
import dev.karmakat.tbmieux.testutil.FakeDepartureCache
import dev.karmakat.tbmieux.testutil.FakeDepartureSource
import dev.karmakat.tbmieux.testutil.MapScenario.l1
import dev.karmakat.tbmieux.domain.LocationResult
import dev.karmakat.tbmieux.domain.NearbyDefaults
import dev.karmakat.tbmieux.domain.UserFix
import dev.karmakat.tbmieux.testutil.FakeFavoriteRepository
import dev.karmakat.tbmieux.testutil.FakeLastStopStore
import dev.karmakat.tbmieux.testutil.FakeLocationProvider
import dev.karmakat.tbmieux.testutil.MainDispatcherRule
import dev.karmakat.tbmieux.testutil.MapScenario
import dev.karmakat.tbmieux.testutil.MapScenario.manege
import dev.karmakat.tbmieux.testutil.TestClock
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/** Rayon des arrêts proches (`NearbyDefaults.RADIUS_METERS`) dans le modèle de vue, avec le rayon réel de l'application. */
@OptIn(ExperimentalCoroutinesApi::class)
class MapNearbyRadiusViewModelTest {
    @get:Rule
    val main = MainDispatcherRule()

    private val catalog = MapScenario.catalog()
    private val location = FakeLocationProvider()

    private fun viewModel() = MapViewModel(
        pickMode = false,
        catalog = catalog,
        directions = DirectionResolver(DepartureSource { _, _ -> error("non") }, catalog, genericLabel = { "x" }),
        gtfs = MapScenario.gtfs(),
        departures = DepartureSource { _, _ -> error("non") },
        favorites = FakeFavoriteRepository(),
        lastStop = FakeLastStopStore(),
        clock = TestClock(MapScenario.now),
        tickMillis = 0,
        locationProvider = location,
    )

    /** Au sud du quai 100 : le quai 101 (Manège) est plus au nord, donc le quai 100 est bien le plus proche. */
    private fun southOf(point: GeoPoint, meters: Double) = GeoPoint(point.latitude - meters / 111_194.93, point.longitude)

    private fun TestScope.started() = viewModel().also { runCurrent() }

    @Test
    fun `le rayon par defaut est celui de la constante`() {
        assertEquals(300, NearbyDefaults.RADIUS_METERS)
    }

    @Test
    fun `centre de la carte - Manege a 299 m est liste, a 301 m non`() = runTest(main.dispatcher) {
        val vm = started()
        vm.onCameraIdle(southOf(manege.position, 299.0).latitude, manege.longitude, 15.0)
        assertTrue(vm.uiState.value.nearby.any { it.name == "Manège" })
        vm.onCameraIdle(southOf(manege.position, 301.0).latitude, manege.longitude, 15.0)
        assertTrue(vm.uiState.value.nearby.none { it.name == "Manège" })
    }

    @Test
    fun `centre de la carte - rien dans le rayon, liste vide (message vide existant)`() = runTest(main.dispatcher) {
        val vm = started()
        // Centre par defaut (Merignac) : le Manege est a plus de 300 m, les autres a des kilometres.
        assertTrue(vm.uiState.value.nearby.isEmpty())
        assertTrue(vm.uiState.value.ready)
    }

    @Test
    fun `Ma position - Manege a 299 m est liste, a 301 m non, et rien dans le rayon garde la liste vide`() = runTest(main.dispatcher) {
        val vm = started()
        location.result = LocationResult.Found(UserFix(southOf(manege.position, 299.0), 20f))
        vm.locate(); runCurrent()
        assertTrue(vm.uiState.value.userNearby.any { it.name == "Manège" })
        vm.clearLocation()
        location.result = LocationResult.Found(UserFix(southOf(manege.position, 301.0), 20f))
        vm.locate(); runCurrent()
        assertTrue(vm.uiState.value.userNearby.isEmpty())
        assertTrue(vm.uiState.value.userFix != null)
    }

    @Test
    fun `zone - homonyme a 3 km du Manege - groupe distinct, jamais fusionne avec les quais du Manege`() = runTest(main.dispatcher) {
        val far = MapStop("bordeaux:StopPoint:BP:900:LOC", null, "Manège", manege.latitude + 3000.0 / 111_194.93, manege.longitude, listOf(l1))
        catalog.mapStopList = MapScenario.stops + far
        val clock = TestClock(MapScenario.now)
        val cache = FakeDepartureCache()
        val source = FakeDepartureSource().also { s -> MapScenario.stops.forEach { s.batches[it.stopPointRef] = MapScenario.batch(it.stopPointRef) } }
        val vm = MapViewModel(
            pickMode = false, catalog = catalog,
            directions = DirectionResolver(DepartureSource { _, _ -> error("non") }, catalog, genericLabel = { "x" }),
            gtfs = MapScenario.gtfs(), departures = DepartureSource { _, _ -> error("non") },
            favorites = FakeFavoriteRepository(), lastStop = FakeLastStopStore(), clock = clock, tickMillis = 0,
            departureCache = cache, refreshDepartures = RefreshDepartures(source, cache, FakeFavoriteRepository(), clock),
        )
        runCurrent()
        vm.onCameraIdle(manege.latitude, manege.longitude, 15.0)
        vm.toggleNearby()
        // La zone n'a pas de rayon autour du centre : l'homonyme lointain y figure, mais dans son propre groupe (regroupement à 300 m au plus entre quais).
        vm.setNearbyTab(dev.karmakat.tbmieux.domain.NearbyTab.Zone)
        vm.onVisibleBounds(dev.karmakat.tbmieux.domain.GeoBounds(manege.latitude - 0.05, manege.longitude - 0.05, manege.latitude + 0.05, manege.longitude + 0.05))
        runCurrent()
        val groups = vm.uiState.value.zone.filter { it.name == "Manège" }
        assertEquals(2, groups.size)
        assertEquals(setOf(manege.stopPointRef, MapScenario.manege2.stopPointRef), groups.first { far.stopPointRef !in it.quayRefs }.quayRefs.toSet())
        assertEquals(listOf(far.stopPointRef), groups.first { far.stopPointRef in it.quayRefs }.quayRefs)
        assertTrue(source.calls.isNotEmpty())
        vm.setNearbyDetent(dev.karmakat.tbmieux.domain.SheetDetent.Collapsed)
    }
}
