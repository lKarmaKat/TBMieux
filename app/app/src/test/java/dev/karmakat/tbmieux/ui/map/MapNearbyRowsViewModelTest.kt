package dev.karmakat.tbmieux.ui.map

import dev.karmakat.tbmieux.domain.CoupleKey
import dev.karmakat.tbmieux.domain.DepartureFetchException
import dev.karmakat.tbmieux.domain.DepartureSource
import dev.karmakat.tbmieux.domain.DirectionResolver
import dev.karmakat.tbmieux.domain.EmptyReason
import dev.karmakat.tbmieux.domain.GeoPoint
import dev.karmakat.tbmieux.domain.MapStop
import dev.karmakat.tbmieux.domain.RefreshDepartures
import dev.karmakat.tbmieux.domain.RefreshFailure
import dev.karmakat.tbmieux.domain.StopDepartures
import dev.karmakat.tbmieux.testutil.FakeDepartureCache
import dev.karmakat.tbmieux.testutil.FakeDepartureSource
import dev.karmakat.tbmieux.testutil.FakeFavoriteRepository
import dev.karmakat.tbmieux.testutil.FakeLastStopStore
import dev.karmakat.tbmieux.testutil.MainDispatcherRule
import dev.karmakat.tbmieux.testutil.MapScenario
import dev.karmakat.tbmieux.testutil.MapScenario.l1
import dev.karmakat.tbmieux.testutil.MapScenario.l34
import dev.karmakat.tbmieux.testutil.MapScenario.manege
import dev.karmakat.tbmieux.testutil.MapScenario.manege2
import dev.karmakat.tbmieux.testutil.MapScenario.quinconces
import dev.karmakat.tbmieux.testutil.TestClock
import dev.karmakat.tbmieux.testutil.showWholeZone
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/** Passages des groupes du volet « Proches » (C7 T4) : lus dans le cache, écrits par RefreshDepartures seulement. */
@OptIn(ExperimentalCoroutinesApi::class)
class MapNearbyRowsViewModelTest {
    @get:Rule
    val main = MainDispatcherRule()

    private val catalog = MapScenario.catalog()
    private val clock = TestClock(MapScenario.now)
    private val cache = FakeDepartureCache()
    private val source = FakeDepartureSource()
    private val refresh = RefreshDepartures(source, cache, FakeFavoriteRepository(), clock)

    private fun viewModel(readCache: dev.karmakat.tbmieux.domain.DepartureCache = cache) = MapViewModel(
        pickMode = false,
        nearbyRadiusMeters = Int.MAX_VALUE, // scénario étalé sur des kilomètres (rayon réel : NearbyDefaults)
        catalog = catalog,
        directions = DirectionResolver(
            departureSource = DepartureSource { _, _ -> error("pas de résolveur ici") },
            catalog = catalog,
            genericLabel = { ref -> if (ref == "0") "Aller" else "Retour" },
        ),
        gtfs = MapScenario.gtfs(),
        departures = DepartureSource { _, _ -> error("la liste ne passe pas par la source de la fiche") },
        favorites = FakeFavoriteRepository(),
        lastStop = FakeLastStopStore(),
        clock = clock,
        tickMillis = 0,
        departureCache = readCache,
        refreshDepartures = refresh,
    )

    /** Volet ouvert à mi-hauteur (D8 : rien n'est chargé au cran réduit). */
    private fun TestScope.started(readCache: dev.karmakat.tbmieux.domain.DepartureCache = cache): MapViewModel = viewModel(readCache).also { runCurrent(); it.toggleNearby(); it.showWholeZone(); runCurrent() }

    private fun stocked() {
        for (ref in listOf(manege.stopPointRef, manege2.stopPointRef, quinconces.stopPointRef, MapScenario.lointain.stopPointRef)) {
            source.batches[ref] = MapScenario.batch(ref)
        }
    }

    @Test
    fun `un appel par quai des groupes proches, jamais la source de la fiche`() = runTest(main.dispatcher) {
        stocked()
        val vm = started()
        assertEquals(
            setOf(manege.stopPointRef, manege2.stopPointRef, quinconces.stopPointRef, MapScenario.lointain.stopPointRef),
            source.calls.map { it.stopPointRef }.toSet(),
        )
        assertEquals(4, source.calls.size)
        assertEquals(3, vm.uiState.value.zone.size)
    }

    @Test
    fun `un groupe de deux quais reunit les couples de ses quais sans doublon`() = runTest(main.dispatcher) {
        stocked()
        source.batches[manege2.stopPointRef] = dev.karmakat.tbmieux.domain.DepartureBatch(manege2.stopPointRef, MapScenario.now, emptyList())
        val vm = started()
        val group = vm.uiState.value.zone.first { it.name == "Manège" }
        assertEquals(listOf(manege.stopPointRef, manege2.stopPointRef), group.quayRefs)
        val rows = vm.uiState.value.nearbyRows.getValue(group.stopPointRef)
        assertEquals(
            listOf(CoupleKey(l1.lineRef, "0"), CoupleKey(l1.lineRef, "1"), CoupleKey(l34.lineRef, "0"), CoupleKey(l34.lineRef, "1")),
            rows.map { it.couple.key },
        )
        assertEquals(2, rows[0].departures.size)
        // Ligne 34 sens 0 : donnée lue et fraîche, rien d'annoncé : « Aucun passage prévu ».
        assertEquals(EmptyReason.NoDeparture, rows[2].emptyReason)
        assertFalse(rows.any { it.unavailable || it.missingQuays })
    }

    @Test
    fun `plus de huit groupes - seuls les huit premiers sont charges`() = runTest(main.dispatcher) {
        val many = (1..12).map { i -> MapStop("Q$i", null, "Arret $i", 44.84 + i * 0.0005, -0.64, listOf(l1)) }
        catalog.mapStopList = many
        val vm = started()
        assertEquals(12, vm.uiState.value.zone.size)
        assertEquals(vm.uiState.value.zone.take(8).map { it.stopPointRef }.toSet(), source.calls.map { it.stopPointRef }.toSet())
        assertEquals(8, source.calls.size)
        assertEquals(8, vm.uiState.value.nearbyRows.size)
    }

    @Test
    fun `un echec garde le cache, un groupe jamais lu reste non charge et distinct de aucun passage`() = runTest(main.dispatcher) {
        cache.put(StopDepartures(quinconces.stopPointRef, MapScenario.now, MapScenario.now, listOf(MapScenario.departure(MapScenario.l59, "0", null, 5))))
        source.errors[quinconces.stopPointRef] = DepartureFetchException(RefreshFailure.Network, "hors ligne")
        source.errors[MapScenario.lointain.stopPointRef] = DepartureFetchException(RefreshFailure.Network, "hors ligne")
        source.batches[manege.stopPointRef] = MapScenario.batch(manege.stopPointRef)
        source.batches[manege2.stopPointRef] = DepartureBatchEmpty(manege2.stopPointRef)
        val vm = started()
        val byName = vm.uiState.value.zone.associate { it.name to vm.uiState.value.nearbyRows.getValue(it.stopPointRef) }
        // Échec avec cache : les passages précédents restent.
        assertTrue(byName.getValue("Quinconces").any { it.departures.isNotEmpty() })
        assertFalse(byName.getValue("Quinconces").any { it.unavailable })
        // Échec sans cache : jamais lu, pas « Aucun passage prévu ».
        assertTrue(byName.getValue("Arcachon").all { it.unavailable && it.emptyReason == null })
        // Lu mais vide : « Aucun passage prévu ».
        assertTrue(byName.getValue("Manège").any { it.emptyReason == EmptyReason.NoDeparture })
    }

    @Test
    fun `meme liste de groupes - pas de nouvel appel, plafond de quinze secondes sinon`() = runTest(main.dispatcher) {
        stocked()
        val vm = started()
        val first = source.calls.size
        val order1 = vm.uiState.value.zone.map { it.quayRefs }
        vm.onCameraIdle(manege.latitude, manege.longitude, 15.0)
        runCurrent()
        assertEquals(order1, vm.uiState.value.zone.map { it.quayRefs })
        assertEquals(first, source.calls.size)
        // Autre centre, autre ordre de groupes : le chargement repart mais les quais lus il y a moins de 15 s sont ignorés.
        vm.onCameraIdle(quinconces.latitude, quinconces.longitude, 15.0)
        runCurrent()
        assertTrue("l'ordre des groupes a bien change", order1 != vm.uiState.value.zone.map { it.quayRefs })
        assertEquals(first, source.calls.size)
        clock.advance(java.time.Duration.ofSeconds(16))
        vm.onCameraIdle(MapScenario.lointain.latitude, MapScenario.lointain.longitude, 15.0)
        runCurrent()
        assertEquals(first * 2, source.calls.size)
    }

    @Test
    fun `volet reduit - rien n'est charge, l'ouverture lance le chargement`() = runTest(main.dispatcher) {
        stocked()
        val vm = viewModel().also { runCurrent() }
        assertTrue(source.calls.isEmpty())
        assertTrue(vm.uiState.value.nearbyRows.isEmpty())
        vm.onCameraIdle(quinconces.latitude, quinconces.longitude, 15.0)
        runCurrent()
        assertTrue(source.calls.isEmpty())
        vm.toggleNearby()
        vm.showWholeZone()
        runCurrent()
        assertEquals(4, source.calls.size)
        assertEquals(3, vm.uiState.value.nearbyRows.size)
        // Refermer puis rouvrir sous 15 s : relu, aucun nouvel appel.
        vm.toggleNearby(); vm.toggleNearby(); vm.toggleNearby()
        runCurrent()
        assertEquals(4, source.calls.size)
    }

    @Test
    fun `quai purge du cache pendant que le volet est ouvert - il est redemande`() = runTest(main.dispatcher) {
        stocked()
        started()
        assertEquals(4, source.calls.size)
        cache.retainStops(setOf(manege.stopPointRef, manege2.stopPointRef, MapScenario.lointain.stopPointRef)) // Quinconces purge
        runCurrent()
        assertEquals(5, source.calls.size)
        assertEquals(quinconces.stopPointRef, source.calls.last().stopPointRef)
    }

    @Test
    fun `les messages arrives apres les passages allument le point rouge`() = runTest(main.dispatcher) {
        stocked()
        val alerts = dev.karmakat.tbmieux.testutil.FakeAlertCache()
        val vm = MapViewModel(
            pickMode = false, catalog = catalog,
            nearbyRadiusMeters = Int.MAX_VALUE, // scénario étalé sur des kilomètres (rayon réel : NearbyDefaults)
            directions = DirectionResolver(DepartureSource { _, _ -> error("x") }, catalog, genericLabel = { if (it == "0") "Aller" else "Retour" }),
            gtfs = MapScenario.gtfs(), departures = DepartureSource { _, _ -> error("x") },
            favorites = FakeFavoriteRepository(), lastStop = FakeLastStopStore(), clock = clock, tickMillis = 0,
            alertCache = alerts, departureCache = cache, refreshDepartures = refresh,
        )
        runCurrent(); vm.toggleNearby(); vm.showWholeZone(); runCurrent()
        val group = vm.uiState.value.zone.first { it.name == "Manège" }
        assertFalse(vm.uiState.value.nearbyRows.getValue(group.stopPointRef).any { it.perturbation })
        alerts.replaceAll(MapScenario.now, MapScenario.now, listOf(dev.karmakat.tbmieux.domain.Alert("a1", 1, dev.karmakat.tbmieux.domain.AlertChannel.Perturbation, l1.lineRef, "t", null, null)))
        runCurrent()
        val rows = vm.uiState.value.nearbyRows.getValue(group.stopPointRef)
        assertTrue(rows.filter { it.couple.line.lineRef == l1.lineRef }.all { it.perturbation })
        assertFalse(rows.filter { it.couple.line.lineRef == l34.lineRef }.any { it.perturbation })
    }

    @Test
    fun `une ecriture au cran reduit ne change pas les lignes`() = runTest(main.dispatcher) {
        stocked()
        val vm = started()
        val before = vm.uiState.value.nearbyRows
        vm.setNearbyDetent(dev.karmakat.tbmieux.domain.SheetDetent.Collapsed)
        runCurrent()
        cache.put(StopDepartures(quinconces.stopPointRef, MapScenario.now, MapScenario.now, listOf(MapScenario.departure(MapScenario.l59, "1", null, 3))))
        runCurrent()
        assertEquals(before, vm.uiState.value.nearbyRows)
    }

    @Test
    fun `les lignes sont elaguees aux groupes courants apres un changement de liste`() = runTest(main.dispatcher) {
        catalog.mapStopList = (1..12).map { i -> MapStop("Q$i", null, "Arret $i", 44.84 + i * 0.0005, -0.64, listOf(l1)) }
        val vm = started()
        val first = vm.uiState.value.zone.take(8).map { it.stopPointRef }.toSet()
        vm.onCameraIdle(44.8460, -0.64, 15.0)
        runCurrent()
        val second = vm.uiState.value.zone.take(8).map { it.stopPointRef }.toSet()
        assertTrue(first != second)
        assertEquals(second, vm.uiState.value.nearbyRows.keys)
    }

    @Test
    fun `quai purge qui echoue - une seule tentative, pas de rafale sur des deplacements de meme liste`() = runTest(main.dispatcher) {
        stocked()
        val vm = started()
        source.errors[quinconces.stopPointRef] = DepartureFetchException(RefreshFailure.Network, "hors ligne")
        cache.retainStops(setOf(manege.stopPointRef, manege2.stopPointRef, MapScenario.lointain.stopPointRef))
        runCurrent()
        assertEquals(1, source.calls.count { it.stopPointRef == quinconces.stopPointRef } - 1)
        val after = source.calls.size
        repeat(3) {
            vm.onCameraIdle(manege.latitude, manege.longitude, 15.0 + it)
            runCurrent()
        }
        assertEquals(after, source.calls.size)
    }

    @Test
    fun `quai purge en cours de relance - les lignes precedentes restent affichees`() = runTest(main.dispatcher) {
        stocked()
        val vm = started()
        val group = vm.uiState.value.zone.first { it.name == "Quinconces" }
        val gate = kotlinx.coroutines.CompletableDeferred<Unit>()
        source.beforeAnswer = { if (it == quinconces.stopPointRef) gate.await() }
        cache.put(StopDepartures(quinconces.stopPointRef, MapScenario.now, MapScenario.now, listOf(MapScenario.departure(MapScenario.l59, "0", null, 5))))
        runCurrent()
        val before = vm.uiState.value.nearbyRows.getValue(group.stopPointRef)
        assertTrue(before.any { it.departures.isNotEmpty() })
        cache.retainStops(setOf(manege.stopPointRef, manege2.stopPointRef, MapScenario.lointain.stopPointRef))
        runCurrent()
        assertEquals(before, vm.uiState.value.nearbyRows.getValue(group.stopPointRef))
        // Relance terminée avec des donnees fraiches : les lignes sont reconstruites.
        source.batches[quinconces.stopPointRef] = dev.karmakat.tbmieux.domain.DepartureBatch(
            quinconces.stopPointRef, MapScenario.now, listOf(MapScenario.departure(MapScenario.l59, "0", null, 9)),
        )
        gate.complete(Unit)
        runCurrent()
        val after = vm.uiState.value.nearbyRows.getValue(group.stopPointRef)
        assertEquals(listOf(9), after.first().departures.map { it.display.minutesAway })
        assertTrue(after != before)
    }

    @Test
    fun `sans cache ni actualisation, la liste reste sans lignes`() = runTest(main.dispatcher) {
        val vm = MapViewModel(
            pickMode = false, catalog = catalog,
            nearbyRadiusMeters = Int.MAX_VALUE, // scénario étalé sur des kilomètres (rayon réel : NearbyDefaults)
            directions = DirectionResolver(DepartureSource { _, _ -> error("x") }, catalog, genericLabel = { "Aller" }),
            gtfs = MapScenario.gtfs(), departures = DepartureSource { _, _ -> error("x") },
            favorites = FakeFavoriteRepository(), lastStop = FakeLastStopStore(), clock = clock, tickMillis = 0,
        )
        runCurrent()
        assertTrue(vm.uiState.value.nearbyRows.isEmpty())
        assertNull(vm.uiState.value.nearbyRows["x"])
    }


    /** Cache dont la PREMIÈRE observation (celle du volet) n'émet qu'une fois [gate] levée : Room émet après l'écriture, parfois tard. */
    private class LateObserveCache(private val inner: FakeDepartureCache, val gate: kotlinx.coroutines.CompletableDeferred<Unit>) : dev.karmakat.tbmieux.domain.DepartureCache by inner {
        private var calls = 0
        override fun observe(stopPointRefs: Collection<String>) =
            if (calls++ == 0) inner.observe(stopPointRefs).onEach { gate.await() } else inner.observe(stopPointRefs)
    }

    @Test
    fun `refresh reussi puis observe tardif - la carte ne passe jamais par Passages indisponibles`() = runTest(main.dispatcher) {
        stocked()
        val late = LateObserveCache(cache, kotlinx.coroutines.CompletableDeferred())
        val vm = viewModel(late)
        val seen = mutableListOf<dev.karmakat.tbmieux.domain.MapUiState>()
        backgroundScope.launch(kotlinx.coroutines.test.UnconfinedTestDispatcher(testScheduler)) { vm.uiState.collect { seen += it } }
        runCurrent(); vm.toggleNearby(); vm.showWholeZone(); runCurrent()
        // Le refresh est fini, l'observation du volet n'a rien émis : la lecture postérieure au refresh a levé l'attente avec les vrais passages.
        assertTrue(vm.uiState.value.nearbyPending.isEmpty())
        assertTrue(vm.uiState.value.nearbyRows.values.flatten().any { it.departures.isNotEmpty() })
        assertTrue(vm.uiState.value.nearbyRows.values.flatten().none { it.unavailable })
        late.gate.complete(Unit)
        runCurrent()
        assertTrue(vm.uiState.value.nearbyRows.values.flatten().none { it.unavailable })
        // Jamais d'état « attente levée » avec une ligne indisponible.
        assertTrue(seen.none { it.nearbyRows.isNotEmpty() && it.nearbyPending.isEmpty() && it.nearbyRows.values.flatten().any { r -> r.unavailable } })
    }

    /** Toutes les lectures du cache restent suspendues tant que [gate] n'est pas levée (lecture post-refresh comprise). */
    private class BlockedObserveCache(private val inner: FakeDepartureCache, val gate: kotlinx.coroutines.CompletableDeferred<Unit>) : dev.karmakat.tbmieux.domain.DepartureCache by inner {
        override fun observe(stopPointRefs: Collection<String>) = inner.observe(stopPointRefs).onEach { gate.await() }
    }

    @Test
    fun `annulation pendant la lecture post-refresh - le nouveau centre garde son attente, rien de l'ancien centre n'apparait`() = runTest(main.dispatcher) {
        catalog.mapStopList = (1..12).map { i -> MapStop("Q$i", null, "Arret $i", 44.84 + i * 0.0005, -0.64, listOf(l1)) }
        val blocked = BlockedObserveCache(cache, kotlinx.coroutines.CompletableDeferred())
        val vm = started(blocked)
        val first = vm.uiState.value.zone.take(8).map { it.stopPointRef }.toSet()
        assertEquals(first, vm.uiState.value.nearbyPending)
        vm.onCameraIdle(44.8460, -0.64, 15.0) // annule la tâche dont la lecture post-refresh attend
        runCurrent()
        val second = vm.uiState.value.zone.take(8).map { it.stopPointRef }.toSet()
        assertTrue(first != second)
        assertEquals(second, vm.uiState.value.nearbyPending)
        assertTrue(vm.uiState.value.nearbyRows.keys.none { it in first - second })
        // Cran réduit pendant la même attente : l'attente est vidée, aucune ligne n'est écrite.
        vm.setNearbyDetent(dev.karmakat.tbmieux.domain.SheetDetent.Collapsed)
        runCurrent()
        assertTrue(vm.uiState.value.nearbyPending.isEmpty())
        assertTrue(vm.uiState.value.nearbyRows.isEmpty())
        blocked.gate.complete(Unit)
        runCurrent()
        assertTrue(vm.uiState.value.nearbyRows.isEmpty())
    }

    @Test
    fun `cran reduit pendant un chargement bloque - l'attente est videe, la reouverture relance`() = runTest(main.dispatcher) {
        stocked()
        val gate = kotlinx.coroutines.CompletableDeferred<Unit>()
        source.beforeAnswer = { gate.await() }
        val vm = started()
        assertTrue(vm.uiState.value.nearbyPending.isNotEmpty())
        vm.setNearbyDetent(dev.karmakat.tbmieux.domain.SheetDetent.Collapsed)
        runCurrent()
        assertTrue(vm.uiState.value.nearbyPending.isEmpty())
        vm.toggleNearby()
        runCurrent()
        assertEquals(vm.uiState.value.zone.take(8).map { it.stopPointRef }.toSet(), vm.uiState.value.nearbyPending)
        gate.complete(Unit)
        runCurrent()
        assertTrue(vm.uiState.value.nearbyPending.isEmpty())
    }

    @Test
    fun `changement de centre pendant le chargement - l'ancien groupe ne garde pas l'attente`() = runTest(main.dispatcher) {
        catalog.mapStopList = (1..12).map { i -> MapStop("Q$i", null, "Arret $i", 44.84 + i * 0.0005, -0.64, listOf(l1)) }
        val gate = kotlinx.coroutines.CompletableDeferred<Unit>()
        source.beforeAnswer = { gate.await() }
        val vm = started()
        val first = vm.uiState.value.zone.take(8).map { it.stopPointRef }.toSet()
        vm.onCameraIdle(44.8460, -0.64, 15.0)
        runCurrent()
        val second = vm.uiState.value.zone.take(8).map { it.stopPointRef }.toSet()
        assertTrue(first != second)
        assertEquals(second, vm.uiState.value.nearbyPending)
        gate.complete(Unit)
        runCurrent()
        assertTrue(vm.uiState.value.nearbyPending.isEmpty())
    }

    @Test
    fun `premier chargement - groupes en attente jusqu'a la fin du premier refresh, puis vrai etat`() = runTest(main.dispatcher) {
        val gate = kotlinx.coroutines.CompletableDeferred<Unit>()
        source.beforeAnswer = { gate.await() }
        source.errors[quinconces.stopPointRef] = DepartureFetchException(RefreshFailure.Network, "hors ligne")
        val vm = started()
        val group = vm.uiState.value.zone.first { it.name == "Quinconces" }
        assertEquals(vm.uiState.value.zone.take(8).map { it.stopPointRef }.toSet(), vm.uiState.value.nearbyPending)
        assertTrue(vm.uiState.value.nearbyRows.getValue(group.stopPointRef).all { it.unavailable })
        gate.complete(Unit)
        runCurrent()
        assertTrue(vm.uiState.value.nearbyPending.isEmpty())
        assertTrue(vm.uiState.value.nearbyRows.getValue(group.stopPointRef).all { it.unavailable })
    }

    @Suppress("FunctionName")
    private fun DepartureBatchEmpty(ref: String) = dev.karmakat.tbmieux.domain.DepartureBatch(ref, MapScenario.now, emptyList())
}
