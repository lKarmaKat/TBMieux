package dev.karmakat.tbmieux.ui.map

import dev.karmakat.tbmieux.domain.DepartureSource
import dev.karmakat.tbmieux.domain.DirectionResolver
import dev.karmakat.tbmieux.domain.GeoBounds
import dev.karmakat.tbmieux.domain.MapDefaults
import dev.karmakat.tbmieux.domain.MapStop
import dev.karmakat.tbmieux.domain.NearbyTab
import dev.karmakat.tbmieux.domain.RefreshDepartures
import dev.karmakat.tbmieux.domain.SheetDetent
import dev.karmakat.tbmieux.testutil.FakeDepartureCache
import dev.karmakat.tbmieux.testutil.FakeDepartureSource
import dev.karmakat.tbmieux.testutil.FakeFavoriteRepository
import dev.karmakat.tbmieux.testutil.FakeLastStopStore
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
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/** Onglet « Dans la zone » dans le modèle de vue (C8 U1 à U4). */
@OptIn(ExperimentalCoroutinesApi::class)
class MapZoneViewModelTest {
    @get:Rule
    val main = MainDispatcherRule()

    private val catalog = MapScenario.catalog()
    private val clock = TestClock(MapScenario.now)
    private val cache = FakeDepartureCache()
    private val source = FakeDepartureSource()
    private val around = GeoBoundsAround()

    private fun GeoBoundsAround() = GeoBounds(south = 44.80, west = -0.70, north = 44.88, east = -0.60) // englobe le Manège, pas Quinconces (-0.574)

    private fun viewModel() = MapViewModel(
        pickMode = false,
        catalog = catalog,
        directions = DirectionResolver(DepartureSource { _, _ -> error("non") }, catalog, genericLabel = { "x" }),
        gtfs = MapScenario.gtfs(),
        departures = DepartureSource { _, _ -> error("non") },
        favorites = FakeFavoriteRepository(),
        lastStop = FakeLastStopStore(),
        clock = clock,
        tickMillis = 0,
        departureCache = cache,
        refreshDepartures = RefreshDepartures(source, cache, FakeFavoriteRepository(), clock),
    )

    private fun TestScope.started(extra: List<MapStop> = emptyList()): MapViewModel {
        catalog.mapStopList = MapScenario.stops + extra
        MapScenario.stops.forEach { source.batches[it.stopPointRef] = MapScenario.batch(it.stopPointRef) }
        return viewModel().also { runCurrent() }
    }

    @Test
    fun `limites recues - la zone liste les arrets visibles, tries par distance au centre`() = runTest(main.dispatcher) {
        val vm = started()
        vm.onCameraIdle(manege.latitude, manege.longitude, 15.0)
        vm.onVisibleBounds(around)
        assertEquals(listOf("Manège"), vm.uiState.value.zone.map { it.name })
        assertEquals(around, vm.uiState.value.visibleBounds)
        // Zone plus large : Quinconces aussi, plus loin du centre donc apres.
        vm.onVisibleBounds(GeoBounds(44.80, -0.70, 44.88, -0.50))
        assertEquals(listOf("Manège", "Quinconces"), vm.uiState.value.zone.map { it.name })
    }

    @Test
    fun `sous le zoom 14 - aucune liste de zone`() = runTest(main.dispatcher) {
        val vm = started()
        vm.onVisibleBounds(around)
        vm.onCameraIdle(manege.latitude, manege.longitude, 15.0)
        assertTrue(vm.uiState.value.zone.isNotEmpty())
        vm.onCameraIdle(manege.latitude, manege.longitude, MapDefaults.MIN_STOP_ZOOM - 0.1)
        assertTrue(vm.uiState.value.zone.isEmpty())
        assertFalse(vm.uiState.value.zoneTruncated)
        assertTrue(vm.uiState.value.zoom < MapDefaults.MIN_STOP_ZOOM)
    }

    @Test
    fun `plafond de 30 groupes et mention de troncature`() = runTest(main.dispatcher) {
        val many = (1..40).map { MapStop("bordeaux:StopPoint:BP:9$it:LOC", null, "Arret $it", manege.latitude + it * 0.0001, manege.longitude, listOf(l1)) }
        val vm = started(many)
        vm.onCameraIdle(manege.latitude, manege.longitude, 15.0)
        vm.onVisibleBounds(around)
        assertEquals(30, vm.uiState.value.zone.size)
        assertTrue(vm.uiState.value.zoneTruncated)
    }

    @Test
    fun `changement d'onglet - conserve, les limites restent`() = runTest(main.dispatcher) {
        val vm = started()
        vm.onVisibleBounds(around)
        assertEquals(NearbyTab.Nearby, vm.uiState.value.nearbyTab)
        vm.setNearbyTab(NearbyTab.Zone)
        assertEquals(NearbyTab.Zone, vm.uiState.value.nearbyTab)
        assertEquals(around, vm.uiState.value.visibleBounds)
        vm.setNearbyTab(NearbyTab.Nearby)
        assertEquals(NearbyTab.Nearby, vm.uiState.value.nearbyTab)
    }

    @Test
    fun `passages - seuls les 8 premiers groupes de la zone sont charges`() = runTest(main.dispatcher) {
        val many = (1..12).map { MapStop("bordeaux:StopPoint:BP:8$it:LOC", null, "Zone $it", manege.latitude + it * 0.0002, manege.longitude, listOf(l1)) }
        many.forEach { source.batches[it.stopPointRef] = MapScenario.batch(it.stopPointRef) }
        val vm = started(many)
        vm.onCameraIdle(manege.latitude, manege.longitude, 15.0)
        vm.onVisibleBounds(around)
        vm.setNearbyTab(NearbyTab.Zone)
        vm.setNearbyDetent(SheetDetent.Half)
        runCurrent()
        val zone = vm.uiState.value.zone
        assertTrue(zone.size > MapDefaults.NEARBY_COUNT)
        val loaded = zone.take(MapDefaults.NEARBY_COUNT).flatMap { it.quayRefs }.toSet()
        val called = source.calls.map { it.stopPointRef }.toSet()
        assertEquals(loaded, called)
        assertTrue(vm.uiState.value.nearbyRows.keys.all { it in zone.take(MapDefaults.NEARBY_COUNT).map { g -> g.stopPointRef } })
    }

    @Test
    fun `onglet Proches - aucun passage charge, meme volet ouvert`() = runTest(main.dispatcher) {
        val vm = started()
        vm.onCameraIdle(manege.latitude, manege.longitude, 15.0)
        vm.onVisibleBounds(around)
        vm.setNearbyDetent(SheetDetent.Half)
        runCurrent()
        assertEquals(NearbyTab.Nearby, vm.uiState.value.nearbyTab)
        assertTrue(source.calls.isEmpty())
        assertTrue(vm.uiState.value.nearbyRows.isEmpty())
    }

    @Test
    fun `un seul passage - centre, zoom et limites rapportes ensemble`() = runTest(main.dispatcher) {
        val vm = started()
        vm.onCameraIdle(manege.latitude, manege.longitude, 15.0, around)
        assertEquals(around, vm.uiState.value.visibleBounds)
        assertEquals(15.0, vm.uiState.value.zoom, 0.0)
        assertEquals(listOf("Manège"), vm.uiState.value.zone.map { it.name })
    }

    @Test
    fun `permission accordee aux reglages - un refus definitif retenu est oublie, un autre echec reste`() = runTest(main.dispatcher) {
        val vm = started()
        vm.onPermissionDenied(permanent = true)
        assertTrue((vm.uiState.value.locate as dev.karmakat.tbmieux.domain.LocateStatus.Failed).reason == dev.karmakat.tbmieux.domain.LocateFailure.DeniedPermanently)
        vm.onLocationPermissionAvailable()
        assertEquals(dev.karmakat.tbmieux.domain.LocateStatus.Idle, vm.uiState.value.locate)
        vm.onPermissionDenied(permanent = false)
        vm.onLocationPermissionAvailable()
        assertTrue(vm.uiState.value.locate is dev.karmakat.tbmieux.domain.LocateStatus.Failed)
    }

    @Test
    fun `dezoom sous 14 - les lignes lues sont gardees, pas de clignotement au recentrage`() = runTest(main.dispatcher) {
        val vm = started()
        vm.onCameraIdle(manege.latitude, manege.longitude, 15.0, around)
        vm.setNearbyTab(NearbyTab.Zone)
        vm.setNearbyDetent(SheetDetent.Half)
        runCurrent()
        val before = vm.uiState.value.nearbyRows
        assertTrue(before.isNotEmpty())
        vm.onCameraIdle(manege.latitude, manege.longitude, 12.0)
        runCurrent()
        assertEquals(before, vm.uiState.value.nearbyRows)
        vm.onCameraIdle(manege.latitude, manege.longitude, 15.0)
        runCurrent()
        assertEquals(before.keys, vm.uiState.value.nearbyRows.keys)
    }

    @Test
    fun `zone vide - liste vide, pas de plantage`() = runTest(main.dispatcher) {
        val vm = started()
        vm.onCameraIdle(manege.latitude, manege.longitude, 15.0)
        vm.onVisibleBounds(GeoBounds(10.0, 10.0, 11.0, 11.0))
        assertTrue(vm.uiState.value.zone.isEmpty())
    }
}
