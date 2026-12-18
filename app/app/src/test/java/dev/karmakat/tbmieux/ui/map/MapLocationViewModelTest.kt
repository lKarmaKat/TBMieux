package dev.karmakat.tbmieux.ui.map

import dev.karmakat.tbmieux.domain.DepartureSource
import dev.karmakat.tbmieux.domain.DirectionResolver
import dev.karmakat.tbmieux.domain.GeoPoint
import dev.karmakat.tbmieux.domain.LocateFailure
import dev.karmakat.tbmieux.domain.LocateStatus
import dev.karmakat.tbmieux.domain.LocationResult
import dev.karmakat.tbmieux.domain.TripPrefill
import dev.karmakat.tbmieux.domain.UserFix
import dev.karmakat.tbmieux.testutil.FakeFavoriteRepository
import dev.karmakat.tbmieux.testutil.FakeGtfs
import dev.karmakat.tbmieux.testutil.FakeLastStopStore
import dev.karmakat.tbmieux.testutil.FakeLocationProvider
import dev.karmakat.tbmieux.testutil.FakeStopCatalog
import dev.karmakat.tbmieux.testutil.MainDispatcherRule
import dev.karmakat.tbmieux.testutil.MapScenario
import dev.karmakat.tbmieux.testutil.MapScenario.manege
import dev.karmakat.tbmieux.testutil.MapScenario.manege2
import dev.karmakat.tbmieux.testutil.TestClock
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.cancel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/** « Ma position » côté modèle de vue : jamais de demande avant le toucher, une seule recherche à la fois, échecs non bloquants. */
@OptIn(ExperimentalCoroutinesApi::class)
class MapLocationViewModelTest {
    @get:Rule
    val main = MainDispatcherRule()

    private val catalog: FakeStopCatalog = MapScenario.catalog()
    private val provider = FakeLocationProvider()
    private val here = UserFix(GeoPoint(44.8402, -0.6401), 25f)

    private fun viewModel(withProvider: Boolean = true, timeout: Long = MapViewModel.LOCATE_TIMEOUT_MILLIS, lastStop: FakeLastStopStore = FakeLastStopStore()) = MapViewModel(
        pickMode = false,
        catalog = catalog,
        directions = DirectionResolver(
            departureSource = DepartureSource { _, _ -> error("pas de résolveur ici") },
            catalog = catalog,
            genericLabel = { ref -> if (ref == "0") "Aller" else "Retour" },
        ),
        gtfs = MapScenario.gtfs(),
        departures = DepartureSource { stop, _ -> MapScenario.batch(stop) },
        favorites = FakeFavoriteRepository(),
        lastStop = lastStop,
        clock = TestClock(MapScenario.now),
        tickMillis = 0,
        locationProvider = provider.takeIf { withProvider },
        locateTimeoutMillis = timeout,
    )

    private fun TestScope.started(vm: MapViewModel = viewModel()): MapViewModel {
        runCurrent()
        return vm
    }

    @Test
    fun `aucune position n'est demandee a la creation, a l'ouverture d'une fiche ni a la recherche`() = runTest(main.dispatcher) {
        val vm = started()
        vm.selectStop(manege.stopPointRef)
        runCurrent()
        vm.onQueryChange("man")
        advanceTimeBy(1_000)
        assertEquals(0, provider.calls)
        assertNull(vm.uiState.value.userFix)
        assertEquals(LocateStatus.Idle, vm.uiState.value.locate)
    }

    @Test
    fun `position trouvee - point bleu, arrets proches regroupes, camera recentree, rien d'autre`() = runTest(main.dispatcher) {
        provider.result = LocationResult.Found(here)
        val vm = started()
        val cameraBefore = vm.uiState.value.camera.id
        vm.locate()
        runCurrent()
        val state = vm.uiState.value
        assertEquals(1, provider.calls)
        assertEquals(here, state.userFix)
        assertEquals(LocateStatus.Idle, state.locate)
        assertTrue(state.camera.id > cameraBefore)
        assertEquals(here.point, state.camera.target)
        assertEquals(MapViewModel.USER_ZOOM, state.camera.zoom, 0.0)
        // Les deux quais du Manège forment un seul groupe (le quai 101 est le plus proche) ; Quinconces et Arcachon sont trop loin.
        assertEquals(listOf("Manège"), state.userNearby.map { it.name })
        assertEquals(manege2.stopPointRef, state.userNearby.single().stopPointRef)
        assertEquals(listOf("1", "34"), state.userNearby.single().lines.map { it.code })
    }

    @Test
    fun `une demande en cours - le bouton est occupe, un second toucher est ignore`() = runTest(main.dispatcher) {
        provider.gate = CompletableDeferred()
        provider.result = LocationResult.Found(here)
        val vm = started()
        vm.locate()
        runCurrent()
        assertEquals(LocateStatus.Locating, vm.uiState.value.locate)
        vm.locate()
        runCurrent()
        assertEquals(1, provider.calls)
        provider.gate!!.complete(Unit)
        runCurrent()
        assertEquals(here, vm.uiState.value.userFix)
    }

    @Test
    fun `localisation desactivee, position indisponible, permission retiree - message, carte utilisable, reessai possible`() = runTest(main.dispatcher) {
        val vm = started()
        provider.result = LocationResult.Disabled
        vm.locate(); runCurrent()
        assertEquals(LocateStatus.Failed(LocateFailure.Disabled), vm.uiState.value.locate)
        provider.result = LocationResult.Unavailable
        vm.locate(); runCurrent()
        assertEquals(LocateStatus.Failed(LocateFailure.Unavailable), vm.uiState.value.locate)
        provider.result = LocationResult.PermissionDenied
        vm.locate(); runCurrent()
        assertEquals(LocateStatus.Failed(LocateFailure.Denied), vm.uiState.value.locate)
        assertNull(vm.uiState.value.userFix)
        // La carte reste utilisable : arrêts chargés, fiche ouvrable.
        assertEquals(4, vm.uiState.value.stops.size)
        vm.selectStop(manege.stopPointRef)
        runCurrent()
        assertEquals(manege.stopPointRef, vm.uiState.value.selectedStopRef)
        // Réessai réussi : le message disparaît.
        provider.result = LocationResult.Found(here)
        vm.locate(); runCurrent()
        assertEquals(LocateStatus.Idle, vm.uiState.value.locate)
        assertEquals(here, vm.uiState.value.userFix)
    }

    @Test
    fun `une panne du fournisseur n'est jamais fatale (exception autre que l'annulation)`() = runTest(main.dispatcher) {
        provider.error = IllegalStateException("boum")
        val vm = started()
        vm.locate(); runCurrent()
        assertEquals(LocateStatus.Failed(LocateFailure.Unavailable), vm.uiState.value.locate)
    }

    @Test
    fun `refus de permission - simple ou definitif, jamais de position`() = runTest(main.dispatcher) {
        val vm = started()
        vm.onPermissionDenied(permanent = false)
        assertEquals(LocateStatus.Failed(LocateFailure.Denied), vm.uiState.value.locate)
        vm.onPermissionDenied(permanent = true)
        assertEquals(LocateStatus.Failed(LocateFailure.DeniedPermanently), vm.uiState.value.locate)
        assertEquals(0, provider.calls)
        vm.dismissLocateMessage()
        assertEquals(LocateStatus.Idle, vm.uiState.value.locate)
    }

    @Test
    fun `delai depasse - la recherche s'arrete, message, nouvel essai possible`() = runTest(main.dispatcher) {
        provider.gate = CompletableDeferred() // ne répond jamais
        val vm = started(viewModel(timeout = 5_000))
        vm.locate()
        runCurrent()
        assertEquals(LocateStatus.Locating, vm.uiState.value.locate)
        advanceTimeBy(5_001)
        runCurrent()
        assertEquals(LocateStatus.Failed(LocateFailure.Unavailable), vm.uiState.value.locate)
        assertTrue("la demande en cours est annulée", provider.cancelled)
        provider.gate = null
        provider.result = LocationResult.Found(here)
        vm.locate(); runCurrent()
        assertEquals(here, vm.uiState.value.userFix)
    }

    @Test
    fun `sans fournisseur de position - message, pas de plantage`() = runTest(main.dispatcher) {
        val vm = started(viewModel(withProvider = false))
        vm.locate()
        assertEquals(LocateStatus.Failed(LocateFailure.Unavailable), vm.uiState.value.locate)
    }

    @Test
    fun `l'annulation de la coroutine (ecran quitte) annule la demande de position et n'est pas avalee`() = runTest(main.dispatcher) {
        provider.gate = CompletableDeferred()
        val vm = started()
        vm.locate()
        runCurrent()
        // `onCleared` annule viewModelScope : on le simule en annulant les travaux du modèle de vue.
        vm.viewModelScope.cancel()
        runCurrent()
        assertTrue("l'annulation atteint le fournisseur", provider.cancelled)
        assertFalse(vm.uiState.value.locate is LocateStatus.Failed)
    }

    @Test
    fun `chargement des arrets termine apres Ma position - la camera posee par la position n'est pas ecrasee`() = runTest(main.dispatcher) {
        catalog.mapStopsGate = CompletableDeferred()
        provider.result = LocationResult.Found(here)
        val lastStop = FakeLastStopStore(manege.stopPointRef)
        val vm = viewModel(lastStop = lastStop)
        runCurrent()
        vm.locate()
        runCurrent()
        val cameraAfterLocate = vm.uiState.value.camera
        assertEquals(here.point, cameraAfterLocate.target)
        assertTrue(vm.uiState.value.userNearby.isEmpty())
        catalog.mapStopsGate!!.complete(Unit)
        runCurrent()
        val state = vm.uiState.value
        assertTrue(state.ready)
        assertEquals("la caméra n'a pas bougé vers le dernier arrêt vu", cameraAfterLocate, state.camera)
        assertEquals(here.point, state.center)
        assertEquals("les arrêts proches sont calculés dès que les arrêts sont lus", listOf("Manège"), state.userNearby.map { it.name })
    }

    @Test
    fun `sans position, le dernier arret vu centre toujours la carte au premier chargement`() = runTest(main.dispatcher) {
        val vm = viewModel(lastStop = FakeLastStopStore(manege.stopPointRef))
        runCurrent()
        assertEquals(manege.position, vm.uiState.value.camera.target)
    }

    @Test
    fun `effacer ma position - point bleu et arrets proches de vous retires, liste du centre de la carte, camera inchangee`() = runTest(main.dispatcher) {
        provider.result = LocationResult.Found(here)
        val vm = started()
        vm.locate()
        runCurrent()
        assertEquals(here, vm.uiState.value.userFix)
        val camera = vm.uiState.value.camera
        // La carte rapporte son centre une fois la caméra posée sur la position (rayon réel de 300 m : le centre par défaut est trop loin).
        vm.onCameraIdle(camera.target.latitude, camera.target.longitude, camera.zoom)
        vm.clearLocation()
        val state = vm.uiState.value
        assertNull(state.userFix)
        assertTrue(state.userNearby.isEmpty())
        assertEquals(LocateStatus.Idle, state.locate)
        assertEquals(camera, state.camera)
        assertTrue("la liste du centre de la carte est de nouveau alimentée", state.nearby.isNotEmpty())
        // Une nouvelle position reste possible.
        vm.locate()
        runCurrent()
        assertEquals(here, vm.uiState.value.userFix)
    }

    @Test
    fun `effacer pendant la recherche - la demande en cours est annulee et aucune position n'apparait ensuite`() = runTest(main.dispatcher) {
        provider.gate = CompletableDeferred()
        provider.result = LocationResult.Found(here)
        val vm = started()
        vm.locate()
        runCurrent()
        vm.clearLocation()
        runCurrent()
        assertTrue(provider.cancelled)
        assertEquals(LocateStatus.Idle, vm.uiState.value.locate)
        assertNull(vm.uiState.value.userFix)
    }

    @Test
    fun `+ Trajet - montee, ligne et sens du couple affiche - rien sans fiche ni sans couple`() = runTest(main.dispatcher) {
        val vm = started()
        assertNull(vm.tripPrefill())
        vm.selectStop(manege.stopPointRef)
        runCurrent()
        val sheet = vm.uiState.value.sheet!!
        val key = sheet.selected!!
        assertEquals(TripPrefill(manege.stopPointRef, key.lineRef, key.directionRef), vm.tripPrefill())
        vm.selectCouple(sheet.couples.first { it.key != key }.key)
        runCurrent()
        val other = vm.uiState.value.sheet!!.selected!!
        assertEquals(TripPrefill(manege.stopPointRef, other.lineRef, other.directionRef), vm.tripPrefill())
    }
}
