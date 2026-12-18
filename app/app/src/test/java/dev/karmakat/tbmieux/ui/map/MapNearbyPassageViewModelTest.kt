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
import dev.karmakat.tbmieux.testutil.showWholeZone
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
    // Passages différents par quai du Manège : le 13:04 est annoncé au quai 100, le 13:34 au quai 101 (`manege2`, source séparée ci-dessous, le plus proche du centre).
    private val source = FakeDepartureSource().also { s ->
        listOf(manege, MapScenario.quinconces, MapScenario.lointain).forEach { s.batches[it.stopPointRef] = MapScenario.batch(it.stopPointRef) }
        s.batches[MapScenario.manege2.stopPointRef] = dev.karmakat.tbmieux.domain.DepartureBatch(
            MapScenario.manege2.stopPointRef, MapScenario.now, listOf(MapScenario.departure(l1, "0", "MERIGNAC BEAUDESERT", 34)),
        )
    }
    private val schedule = MapScenario.schedule()
    private val key = CoupleKey(l1.lineRef, "0")

    private fun TestScope.started(withCache: Boolean = true): MapViewModel {
        val vm = MapViewModel(
            pickMode = false,
            nearbyRadiusMeters = Int.MAX_VALUE, // scénario étalé sur des kilomètres (rayon réel : NearbyDefaults)
            catalog = catalog,
            directions = DirectionResolver(DepartureSource { _, _ -> error("pas de résolveur ici") }, catalog, genericLabel = { if (it == "0") "Aller" else "Retour" }),
            gtfs = MapScenario.gtfs(),
            departures = DepartureSource { stop, _ -> MapScenario.batch(stop) },
            favorites = FakeFavoriteRepository(),
            lastStop = FakeLastStopStore(),
            clock = clock,
            tickMillis = 0,
            schedule = schedule,
            departureCache = cache.takeIf { withCache },
            refreshDepartures = RefreshDepartures(source, cache, FakeFavoriteRepository(), clock).takeIf { withCache },
        )
        runCurrent(); vm.toggleNearby(); vm.showWholeZone(); runCurrent()
        return vm
    }

    private fun MapViewModel.manegeGroup() = uiState.value.zone.first { it.name == "Manège" }

    @Test
    fun `passage apparie - le detail de la course s'ouvre sur la fiche du quai`() = runTest(main.dispatcher) {
        val vm = started()
        vm.openNearbyPassage(vm.manegeGroup().stopPointRef, key, "j-1-0-4")
        runCurrent()
        val sheet = vm.uiState.value.sheet!!
        // Le 13:04 est annoncé au quai 100, pas au quai 101 (le plus proche du centre, représentant du groupe).
        assertEquals(manege.stopPointRef, sheet.stop.stopPointRef)
        assertEquals(key, sheet.selected)
        assertEquals(3L, sheet.course?.passage?.tripId) // 13:04 : la course apparie au passage temps reel de +4 min
    }

    @Test
    fun `passage annonce au quai le plus proche - la fiche est celle de ce quai`() = runTest(main.dispatcher) {
        val vm = started()
        val group = vm.manegeGroup()
        assertEquals(MapScenario.manege2.stopPointRef, group.stopPointRef)
        vm.openNearbyPassage(group.stopPointRef, key, "j-1-0-34")
        runCurrent()
        val sheet = vm.uiState.value.sheet!!
        assertEquals(MapScenario.manege2.stopPointRef, sheet.stop.stopPointRef)
        assertEquals(4L, sheet.course?.passage?.tripId) // 13:34
    }

    @Test
    fun `journeyRef absent - fiche du quai le plus proche, sans detail`() = runTest(main.dispatcher) {
        val vm = started()
        vm.openNearbyPassage(vm.manegeGroup().stopPointRef, key, null)
        runCurrent()
        val sheet = vm.uiState.value.sheet!!
        assertEquals(MapScenario.manege2.stopPointRef, sheet.stop.stopPointRef)
        assertEquals(key, sheet.selected)
        assertNull(sheet.course)
    }

    @Test
    fun `groupe inconnu - rien ne s'ouvre`() = runTest(main.dispatcher) {
        val vm = started()
        vm.openNearbyPassage("inconnu", key, "j-1-0-4")
        runCurrent()
        assertNull(vm.uiState.value.sheet)
    }

    @Test
    fun `sans cache de passages - fiche du quai le plus proche, sans detail`() = runTest(main.dispatcher) {
        val vm = started(withCache = false)
        vm.openNearbyPassage(vm.manegeGroup().stopPointRef, key, "j-1-0-4")
        runCurrent()
        val sheet = vm.uiState.value.sheet!!
        assertEquals(key, sheet.selected)
        assertNull(sheet.course)
    }

    private fun blockedSchedule() = kotlinx.coroutines.CompletableDeferred<Unit>().also { schedule.gate = it }

    @Test
    fun `autre fiche ouverte pendant la lecture des horaires - le detail de l'ancien passage n'est pas ouvert`() = runTest(main.dispatcher) {
        val vm = started()
        val gate = blockedSchedule()
        vm.openNearbyPassage(vm.manegeGroup().stopPointRef, key, "j-1-0-4")
        runCurrent()
        vm.selectStop(MapScenario.quinconces.stopPointRef)
        runCurrent()
        gate.complete(Unit)
        runCurrent()
        val sheet = vm.uiState.value.sheet!!
        assertEquals(MapScenario.quinconces.stopPointRef, sheet.stop.stopPointRef)
        assertNull(sheet.course)
    }

    @Test
    fun `fiche fermee pendant la lecture des horaires - rien ne se rouvre`() = runTest(main.dispatcher) {
        val vm = started()
        val gate = blockedSchedule()
        vm.openNearbyPassage(vm.manegeGroup().stopPointRef, key, "j-1-0-4")
        runCurrent()
        vm.closeSheet()
        gate.complete(Unit)
        runCurrent()
        assertNull(vm.uiState.value.sheet)
    }

    @Test
    fun `changement de couple pendant la lecture des horaires - pas de detail sous le nouveau couple`() = runTest(main.dispatcher) {
        val vm = started()
        val gate = blockedSchedule()
        vm.openNearbyPassage(vm.manegeGroup().stopPointRef, key, "j-1-0-4")
        runCurrent()
        val other = CoupleKey(l1.lineRef, "1")
        vm.selectCouple(other)
        runCurrent()
        gate.complete(Unit)
        runCurrent()
        val sheet = vm.uiState.value.sheet!!
        assertEquals(other, sheet.selected)
        assertNull(sheet.course)
    }

    @Test
    fun `meme arret retouche pendant la lecture des horaires - fiche reinitialisee, pas de detail`() = runTest(main.dispatcher) {
        val vm = started()
        val gate = blockedSchedule()
        vm.openNearbyPassage(vm.manegeGroup().stopPointRef, key, "j-1-0-4")
        runCurrent()
        vm.selectStop(manege.stopPointRef)
        runCurrent()
        gate.complete(Unit)
        runCurrent()
        assertNull(vm.uiState.value.sheet!!.course)
    }

    @Test
    fun `detail ouvert pendant la lecture des horaires - le detail du passage touche ne l'ecrase pas`() = runTest(main.dispatcher) {
        val vm = started()
        val gate = blockedSchedule()
        vm.openNearbyPassage(vm.manegeGroup().stopPointRef, key, "j-1-0-4")
        runCurrent()
        val other = schedule.passages.values.flatten().first { it.tripId != 3L }
        vm.openCourse(other)
        runCurrent()
        gate.complete(Unit)
        runCurrent()
        assertEquals(other.tripId, vm.uiState.value.sheet!!.course?.passage?.tripId)
    }

    @Test
    fun `groupe dont le quai est inconnu - rien n'est pose, aucune fiche`() = runTest(main.dispatcher) {
        val vm = started()
        // Un groupe present dans Proches mais dont aucun quai n'est dans les arrets du modele : cas du groupe retire entre-temps.
        vm.openNearbyPassage("Q-INCONNU", key, "j-1-0-4")
        runCurrent()
        assertNull(vm.uiState.value.sheet)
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
