package dev.karmakat.tbmieux.ui.map

import dev.karmakat.tbmieux.domain.DepartureFetchException
import dev.karmakat.tbmieux.domain.DepartureSource
import dev.karmakat.tbmieux.domain.DirectionResolver
import dev.karmakat.tbmieux.domain.RefreshDepartures
import dev.karmakat.tbmieux.domain.RefreshFailure
import dev.karmakat.tbmieux.domain.SheetDetent
import dev.karmakat.tbmieux.testutil.FakeDepartureCache
import dev.karmakat.tbmieux.testutil.FakeDepartureSource
import dev.karmakat.tbmieux.testutil.FakeFavoriteRepository
import dev.karmakat.tbmieux.testutil.FakeLastStopStore
import dev.karmakat.tbmieux.testutil.MainDispatcherRule
import dev.karmakat.tbmieux.testutil.MapScenario
import dev.karmakat.tbmieux.testutil.MapScenario.manege
import dev.karmakat.tbmieux.testutil.MapScenario.manege2
import dev.karmakat.tbmieux.testutil.TestClock
import java.time.Duration
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/**
 * Boucle de rafraîchissement du volet « Proches » et ↻ d'un groupe (C7 T7, D8). Temps virtuel : on avance l'horloge injectée et celle
 * des coroutines du même pas ; chaque test referme le volet à la fin (la boucle est infinie, `advanceUntilIdle()` est interdit).
 */
@OptIn(ExperimentalCoroutinesApi::class)
class MapNearbyLoopViewModelTest {
    @get:Rule
    val main = MainDispatcherRule()

    private val catalog = MapScenario.catalog()
    private val clock = TestClock(MapScenario.now)
    private val cache = FakeDepartureCache()
    private val source = FakeDepartureSource().also { s ->
        for (ref in listOf(manege.stopPointRef, manege2.stopPointRef, MapScenario.quinconces.stopPointRef, MapScenario.lointain.stopPointRef)) {
            s.batches[ref] = MapScenario.batch(ref)
        }
    }
    private val interval = Duration.ofSeconds(30)
    private val location = dev.karmakat.tbmieux.testutil.FakeLocationProvider()

    private fun viewModel() = MapViewModel(
        pickMode = false,
        catalog = catalog,
        directions = DirectionResolver(DepartureSource { _, _ -> error("pas de résolveur ici") }, catalog, genericLabel = { if (it == "0") "Aller" else "Retour" }),
        gtfs = MapScenario.gtfs(),
        departures = DepartureSource { _, _ -> error("pas la source de la fiche") },
        favorites = FakeFavoriteRepository(),
        lastStop = FakeLastStopStore(),
        clock = clock,
        tickMillis = 0,
        departureCache = cache,
        refreshDepartures = RefreshDepartures(source, cache, FakeFavoriteRepository(), clock),
        nearbyRefreshInterval = interval,
        locationProvider = location,
    )

    private var opened: MapViewModel? = null

    /** Referme toujours le volet, meme si une assertion echoue : sinon la boucle infinie fait pendre `runTest`. */
    private fun loopTest(body: suspend TestScope.() -> Unit) = runTest(main.dispatcher) {
        try {
            body()
        } finally {
            opened?.setNearbyDetent(SheetDetent.Collapsed)
        }
    }

    private fun TestScope.started(): MapViewModel = viewModel().also { opened = it; runCurrent(); it.toggleNearby(); runCurrent() }

    /** Un cycle de la boucle : l'horloge injectée et le temps virtuel avancent ensemble. */
    private fun TestScope.cycle(by: Duration = interval) {
        clock.advance(by)
        advanceTimeBy(by.toMillis())
        runCurrent()
    }

    @Test
    fun `volet ouvert - un rafraichissement par cycle de la boucle`() = loopTest {
        val vm = started()
        assertEquals(4, source.calls.size)
        cycle()
        assertEquals(8, source.calls.size)
        cycle()
        assertEquals(12, source.calls.size)
        vm.setNearbyDetent(SheetDetent.Collapsed)
    }

    @Test
    fun `volet reduit - la boucle s'arrete, a la reouverture elle repart`() = loopTest {
        val vm = started()
        vm.setNearbyDetent(SheetDetent.Collapsed)
        runCurrent()
        val before = source.calls.size
        cycle(Duration.ofSeconds(120))
        assertEquals(before, source.calls.size)
        vm.setNearbyDetent(SheetDetent.Half)
        runCurrent()
        assertEquals("la reouverture rafraichit les 4 quais", before + 4, source.calls.size)
        cycle()
        assertEquals("la boucle est repartie : un cycle, 4 quais", before + 8, source.calls.size)
        vm.setNearbyDetent(SheetDetent.Collapsed)
    }

    @Test
    fun `ecran en arriere-plan - la boucle s'arrete, au retour elle repart`() = loopTest {
        val vm = started()
        vm.setNearbyForeground(false)
        runCurrent()
        val before = source.calls.size
        cycle(Duration.ofSeconds(120))
        assertEquals(before, source.calls.size)
        vm.setNearbyForeground(true)
        runCurrent()
        assertTrue(source.calls.size > before)
        vm.setNearbyDetent(SheetDetent.Collapsed)
    }

    @Test
    fun `un cycle plus court que 15 secondes n'interroge pas deux fois un quai`() = loopTest {
        // Intervalle demande a 5 s : releve au minimum de 15 s ; le plafond par quai de RefreshDepartures reste vrai.
        val vm = MapViewModel(
            pickMode = false, catalog = catalog,
            directions = DirectionResolver(DepartureSource { _, _ -> error("non") }, catalog, genericLabel = { "x" }),
            gtfs = MapScenario.gtfs(), departures = DepartureSource { _, _ -> error("non") },
            favorites = FakeFavoriteRepository(), lastStop = FakeLastStopStore(), clock = clock, tickMillis = 0,
            departureCache = cache, refreshDepartures = RefreshDepartures(source, cache, FakeFavoriteRepository(), clock),
            nearbyRefreshInterval = Duration.ofSeconds(5),
        )
        opened = vm
        runCurrent(); vm.toggleNearby(); runCurrent()
        assertEquals(4, source.calls.size)
        // Releve a 15 s : a 14 s l'horloge ne permet pas encore un second appel, a 16 s oui, un seul par quai.
        clock.advance(Duration.ofSeconds(14)); advanceTimeBy(14_000); runCurrent()
        assertEquals("pas avant 15 s", 4, source.calls.size)
        clock.advance(Duration.ofSeconds(2)); advanceTimeBy(2_000); runCurrent()
        assertEquals("un cycle a 15 s, un appel par quai", 8, source.calls.size)
        vm.setNearbyDetent(SheetDetent.Collapsed)
    }

    @Test
    fun `echec reseau - un seul essai par quai et par cycle, pas de rafale`() = loopTest {
        for (ref in source.batches.keys) source.errors[ref] = DepartureFetchException(RefreshFailure.Network, "hors ligne")
        val vm = started()
        assertEquals(4, source.calls.size)
        cycle()
        assertEquals(8, source.calls.size)
        cycle()
        assertEquals(12, source.calls.size)
        // Le reseau revient : le cycle suivant suffit, sans action de l'utilisateur.
        source.errors.clear()
        cycle()
        assertEquals(16, source.calls.size)
        assertTrue(vm.uiState.value.nearbyRows.isNotEmpty())
        vm.setNearbyDetent(SheetDetent.Collapsed)
    }

    @Test
    fun `cache deja rempli puis echec - le cache est garde, nouvel essai au cycle suivant seulement`() = loopTest {
        val vm = started()
        val rows = vm.uiState.value.nearbyRows
        assertTrue(rows.isNotEmpty())
        for (ref in source.batches.keys) source.errors[ref] = DepartureFetchException(RefreshFailure.Network, "hors ligne")
        cycle()
        assertEquals("un essai par quai", 8, source.calls.size)
        assertTrue("les lignes restent affichees", vm.uiState.value.nearbyRows.values.flatten().any { it.departures.isNotEmpty() })
        cycle()
        assertEquals("un seul essai de plus au cycle suivant", 12, source.calls.size)
        source.errors.clear()
        cycle()
        assertEquals(16, source.calls.size)
    }

    @Test
    fun `fiche ouverte pendant la boucle - plus d'appel derriere la fiche, reprise a la fermeture`() = loopTest {
        val vm = started()
        assertEquals(4, source.calls.size)
        vm.selectStop(manege.stopPointRef)
        runCurrent()
        val withSheet = source.calls.size
        cycle(Duration.ofSeconds(120))
        assertEquals("aucun releve des groupes pendant que la fiche couvre le volet", withSheet, source.calls.size)
        vm.closeSheet()
        runCurrent()
        assertEquals("la fermeture relance un chargement des 4 quais", withSheet + 4, source.calls.size)
        cycle()
        assertEquals("puis la boucle", withSheet + 8, source.calls.size)
    }

    @Test
    fun `Ma position affichee - la boucle s'arrete, elle repart quand la position est effacee`() = loopTest {
        location.result = dev.karmakat.tbmieux.domain.LocationResult.Found(dev.karmakat.tbmieux.domain.UserFix(MapScenario.manege.position, 25f))
        val vm = started()
        vm.locate()
        runCurrent()
        assertTrue(vm.uiState.value.userFix != null)
        val before = source.calls.size
        cycle(Duration.ofSeconds(120))
        assertEquals(before, source.calls.size)
        vm.clearLocation()
        runCurrent()
        assertTrue("la liste du centre revient et se recharge", source.calls.size > before)
    }

    @Test
    fun `refresh d'un groupe - seuls ses quais sont interroges, meme dans les 15 secondes`() = loopTest {
        val vm = started()
        val group = vm.uiState.value.nearby.first { it.name == "Manège" }
        val before = source.calls.size
        vm.refreshNearbyGroup(group.stopPointRef)
        runCurrent()
        val added = source.calls.drop(before).map { it.stopPointRef }
        assertEquals(group.quayRefs.toSet(), added.toSet())
        assertEquals(group.quayRefs.size, added.size)
        assertTrue(vm.uiState.value.nearbyRefreshing.isEmpty())
        vm.setNearbyDetent(SheetDetent.Collapsed)
    }

    @Test
    fun `refresh d'un groupe - un second toucher pendant l'actualisation est ignore`() = loopTest {
        val vm = started()
        val group = vm.uiState.value.nearby.first { it.name == "Manège" }
        val gate = kotlinx.coroutines.CompletableDeferred<Unit>()
        source.beforeAnswer = { gate.await() }
        val before = source.calls.size
        vm.refreshNearbyGroup(group.stopPointRef)
        runCurrent()
        assertEquals(setOf(group.stopPointRef), vm.uiState.value.nearbyRefreshing)
        vm.refreshNearbyGroup(group.stopPointRef)
        runCurrent()
        gate.complete(Unit)
        runCurrent()
        assertEquals(group.quayRefs.size, source.calls.size - before)
        assertTrue(vm.uiState.value.nearbyRefreshing.isEmpty())
        vm.setNearbyDetent(SheetDetent.Collapsed)
    }

    @Test
    fun `donnees identiques - un nouveau releve ne change ni les lignes ni l'etat`() = loopTest {
        val vm = started()
        val before = vm.uiState.value
        val calls = source.calls.size
        val seen = mutableListOf<dev.karmakat.tbmieux.domain.MapUiState>()
        val watcher = backgroundScope.launch(kotlinx.coroutines.test.UnconfinedTestDispatcher(testScheduler)) { vm.uiState.collect { seen += it } }
        // Meme horloge, memes passages : le releve force reecrit le cache sans rien changer a l'affichage.
        vm.refreshNearbyGroup(vm.uiState.value.nearby.first().stopPointRef)
        runCurrent()
        watcher.cancel()
        assertTrue("le releve a bien interroge le reseau", source.calls.size > calls)
        assertEquals(before.nearbyRows, vm.uiState.value.nearbyRows)
        assertEquals("aucun changement visible : un seul etat observe", 1, seen.map { it.copy(nearbyRefreshing = emptySet()) }.distinct().size)
    }
}
