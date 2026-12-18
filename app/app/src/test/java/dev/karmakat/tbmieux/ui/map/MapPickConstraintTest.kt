package dev.karmakat.tbmieux.ui.map

import app.cash.turbine.test
import dev.karmakat.tbmieux.domain.CoupleKey
import dev.karmakat.tbmieux.domain.DepartureSource
import dev.karmakat.tbmieux.domain.DirectionResolver
import dev.karmakat.tbmieux.domain.LineStop
import dev.karmakat.tbmieux.domain.MapDefaults
import dev.karmakat.tbmieux.domain.PickConstraint
import dev.karmakat.tbmieux.testutil.FakeFavoriteRepository
import dev.karmakat.tbmieux.testutil.FakeGtfs
import dev.karmakat.tbmieux.testutil.FakeLastStopStore
import dev.karmakat.tbmieux.testutil.FakeSchedule
import dev.karmakat.tbmieux.testutil.FakeStopCatalog
import dev.karmakat.tbmieux.testutil.MainDispatcherRule
import dev.karmakat.tbmieux.testutil.MapScenario
import dev.karmakat.tbmieux.testutil.MapScenario.l1
import dev.karmakat.tbmieux.testutil.MapScenario.manege
import dev.karmakat.tbmieux.testutil.MapScenario.manege2
import dev.karmakat.tbmieux.testutil.MapScenario.quinconces
import dev.karmakat.tbmieux.testutil.TestClock
import java.io.IOException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/** « Sur la carte » dans une étape (C4, specs/09 §3.6) : tracé de la ligne, arrêts du couple, descente après la montée. */
@OptIn(ExperimentalCoroutinesApi::class)
class MapPickConstraintTest {
    @get:Rule
    val main = MainDispatcherRule()

    private val catalog: FakeStopCatalog = MapScenario.catalog()
    private val gtfs: FakeGtfs = MapScenario.gtfs()
    private val clock = TestClock(MapScenario.now)

    /** Ligne 1, sens 0 : Manège (quai 100) puis Manège (quai 101) puis Quinconces ; le sens 1 est l'inverse. */
    private val order = listOf(manege.stopPointRef, manege2.stopPointRef, quinconces.stopPointRef)
    private val schedule = FakeSchedule(sequences = mapOf((l1.lineRef to "0") to listOf(order), (l1.lineRef to "1") to listOf(order.reversed())))

    private fun viewModel(constraint: PickConstraint?, schedule: FakeSchedule = this.schedule) = MapViewModel(
        pickMode = true,
        nearbyRadiusMeters = Int.MAX_VALUE, // scénario étalé sur des kilomètres (rayon réel : NearbyDefaults)
        catalog = catalog,
        directions = DirectionResolver(
            departureSource = DepartureSource { _, _ -> error("pas de réseau") },
            catalog = catalog,
            genericLabel = { ref -> if (ref == "0") "Aller" else if (ref == "1") "Retour" else "Sens $ref" },
        ),
        gtfs = gtfs,
        departures = DepartureSource { stop, _ -> MapScenario.batch(stop) },
        favorites = FakeFavoriteRepository(),
        lastStop = FakeLastStopStore(),
        clock = clock,
        tickMillis = 0,
        schedule = schedule,
        pickConstraint = constraint,
    )

    private val board = PickConstraint(l1.lineRef, "0", "1")
    private fun alightAfter(ref: String) = PickConstraint(l1.lineRef, "0", "1", alight = true, afterStopRef = ref)

    @Test
    fun `montee - seuls les arrets de la ligne dans ce sens sont proposes et le trace est affiche`() = runTest(main.dispatcher) {
        val vm = viewModel(board)
        runCurrent()
        val state = vm.uiState.value
        assertEquals(order.toSet(), state.stops.map { it.stopPointRef }.toSet())
        assertNotNull(state.pickRoute)
        assertEquals(MapScenario.shapeL1Dir0, state.pickRoute!!.points)
        assertEquals(CoupleKey(l1.lineRef, "0"), state.pickRoute!!.key)
        assertFalse(state.pickOrderUnknown)
        assertTrue(state.camera.id > 0)
    }

    @Test
    fun `descente - seuls les arrets situes apres la montee sont proposes`() = runTest(main.dispatcher) {
        val vm = viewModel(alightAfter(manege2.stopPointRef))
        runCurrent()
        assertEquals(listOf(quinconces.stopPointRef), vm.uiState.value.stops.map { it.stopPointRef })
        assertFalse(vm.uiState.value.pickOrderUnknown)
    }

    @Test
    fun `descente dans l'autre sens - l'ordre s'inverse`() = runTest(main.dispatcher) {
        val vm = viewModel(PickConstraint(l1.lineRef, "1", "1", alight = true, afterStopRef = quinconces.stopPointRef))
        runCurrent()
        assertEquals(setOf(manege.stopPointRef, manege2.stopPointRef), vm.uiState.value.stops.map { it.stopPointRef }.toSet())
    }

    @Test
    fun `descente apres un terminus - ordre connu, aucun arret propose et message dedie`() = runTest(main.dispatcher) {
        val vm = viewModel(alightAfter(quinconces.stopPointRef))
        runCurrent()
        assertTrue(vm.uiState.value.stops.isEmpty())
        assertTrue(vm.uiState.value.pickNoStopAfter)
        assertFalse(vm.uiState.value.pickOrderUnknown)
        assertTrue(vm.uiState.value.ready)
    }

    @Test
    fun `ensemble autorise sans arret de la carte - aucun arret propose, ordre inconnu signale`() = runTest(main.dispatcher) {
        catalog.lineStops = mapOf(l1.lineRef to listOf(LineStop("inconnu", "Inconnu")))
        val vm = viewModel(alightAfter(manege.stopPointRef), FakeSchedule(available = false))
        runCurrent()
        assertTrue(vm.uiState.value.stops.isEmpty())
        assertTrue(vm.uiState.value.pickOrderUnknown)
        assertFalse(vm.uiState.value.pickNoStopAfter)
    }

    @Test
    fun `sans horaires GTFS - arrets de la ligne du referentiel, ordre inconnu signale`() = runTest(main.dispatcher) {
        catalog.lineStops = mapOf(l1.lineRef to listOf(LineStop(manege.stopPointRef, "Manège"), LineStop(quinconces.stopPointRef, "Quinconces")))
        val vm = viewModel(alightAfter(manege.stopPointRef), FakeSchedule(available = false))
        runCurrent()
        assertEquals(listOf(quinconces.stopPointRef), vm.uiState.value.stops.map { it.stopPointRef })
        assertTrue(vm.uiState.value.pickOrderUnknown)
        // Le trace reste affiche.
        assertNotNull(vm.uiState.value.pickRoute)
    }

    @Test
    fun `horaires illisibles et referentiel illisible - la carte reste utilisable avec tous les arrets`() = runTest(main.dispatcher) {
        catalog.lineStopsError = IOException("base illisible")
        val broken = FakeSchedule().also { it.sequencesError = IOException("base illisible") }
        val vm = viewModel(board, broken)
        runCurrent()
        assertEquals(4, vm.uiState.value.stops.size)
        assertTrue(vm.uiState.value.pickOrderUnknown)
        assertTrue(vm.uiState.value.ready)
    }

    @Test
    fun `sans trace GTFS - pas de trace, arrets toujours proposes`() = runTest(main.dispatcher) {
        gtfs.shapes = emptyMap()
        val vm = viewModel(board)
        runCurrent()
        assertNull(vm.uiState.value.pickRoute)
        assertEquals(3, vm.uiState.value.stops.size)
    }

    @Test
    fun `la fiche d'un arret ne parle que du couple choisi, meme si d'autres lignes y passent`() = runTest(main.dispatcher) {
        val vm = viewModel(board)
        runCurrent()
        vm.selectStop(manege.stopPointRef)
        runCurrent()
        val sheet = vm.uiState.value.sheet!!
        assertEquals(listOf(CoupleKey(l1.lineRef, "0")), sheet.couples.map { it.key })
    }

    @Test
    fun `choisir cet arret renvoie l'arret de la fiche`() = runTest(main.dispatcher) {
        val vm = viewModel(alightAfter(manege.stopPointRef))
        runCurrent()
        vm.selectStop(quinconces.stopPointRef)
        runCurrent()
        vm.events.test {
            vm.choose()
            assertEquals(MapEvent.Picked(quinconces.stopPointRef), awaitItem())
        }
    }

    @Test
    fun `la recherche ne peut pas ramener un arret hors de la ligne`() = runTest(main.dispatcher) {
        val vm = viewModel(board)
        runCurrent()
        // Arcachon n'est pas sur la ligne 1 : le groupe cherché ne donne aucun quai affichable.
        assertTrue(vm.uiState.value.stops.none { it.stopPointRef == MapScenario.lointain.stopPointRef })
    }

    @Test
    fun `sans contrainte - la carte de choix ordinaire est inchangee`() = runTest(main.dispatcher) {
        val vm = viewModel(null)
        runCurrent()
        assertEquals(4, vm.uiState.value.stops.size)
        assertNull(vm.uiState.value.pickRoute)
        assertNull(vm.uiState.value.pickConstraint)
        assertEquals(MapDefaults.MERIGNAC, vm.uiState.value.camera.target)
    }
}
