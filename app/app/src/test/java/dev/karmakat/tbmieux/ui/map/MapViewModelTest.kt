package dev.karmakat.tbmieux.ui.map

import app.cash.turbine.test
import dev.karmakat.tbmieux.domain.CoupleKey
import dev.karmakat.tbmieux.domain.DepartureBatch
import dev.karmakat.tbmieux.domain.DepartureSource
import dev.karmakat.tbmieux.domain.DeparturePresenter
import dev.karmakat.tbmieux.domain.DirectionResolver
import dev.karmakat.tbmieux.domain.MapDefaults
import dev.karmakat.tbmieux.domain.MapSearch
import dev.karmakat.tbmieux.domain.SheetPassages
import dev.karmakat.tbmieux.domain.Wheelchair
import dev.karmakat.tbmieux.testutil.FakeFavoriteRepository
import dev.karmakat.tbmieux.testutil.FakeGtfs
import dev.karmakat.tbmieux.testutil.FakeLastStopStore
import dev.karmakat.tbmieux.testutil.FakeStopCatalog
import dev.karmakat.tbmieux.testutil.MainDispatcherRule
import dev.karmakat.tbmieux.testutil.MapScenario
import dev.karmakat.tbmieux.testutil.MapScenario.l1
import dev.karmakat.tbmieux.testutil.MapScenario.l34
import dev.karmakat.tbmieux.testutil.MapScenario.manege
import dev.karmakat.tbmieux.testutil.MapScenario.manege2
import dev.karmakat.tbmieux.testutil.MapScenario.quinconces
import dev.karmakat.tbmieux.testutil.TestClock
import java.io.IOException
import java.time.Duration
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/**
 * Carte d'exploration et fiche d'arrêt, sans MapLibre ni Compose. Le ticker de la fiche tourne tant qu'elle est ouverte : on
 * n'utilise jamais `advanceUntilIdle()` ici (boucle infinie), seulement `runCurrent()` et `advanceTimeBy`.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class MapViewModelTest {
    @get:Rule
    val main = MainDispatcherRule()

    private val catalog: FakeStopCatalog = MapScenario.catalog()
    private val gtfs: FakeGtfs = MapScenario.gtfs()
    private val favorites = FakeFavoriteRepository()
    private val lastStop = FakeLastStopStore()
    private val clock = TestClock(MapScenario.now)
    private var fetches = mutableListOf<String>()
    private var fetchBehaviour: suspend (String) -> DepartureBatch = { MapScenario.batch(it) }

    private fun viewModel(pickMode: Boolean = false, tickMillis: Long = 0) = MapViewModel(
        pickMode = pickMode,
        nearbyRadiusMeters = Int.MAX_VALUE, // scénario étalé sur des kilomètres (rayon réel : NearbyDefaults)
        catalog = catalog,
        directions = DirectionResolver(
            departureSource = DepartureSource { _, _ -> error("la fiche ne passe pas par le résolveur de sens") },
            catalog = catalog,
            genericLabel = { ref -> if (ref == "0") "Aller" else if (ref == "1") "Retour" else "Sens $ref" },
        ),
        gtfs = gtfs,
        departures = DepartureSource { stop, _ ->
            fetches += stop
            fetchBehaviour(stop)
        },
        favorites = favorites,
        lastStop = lastStop,
        clock = clock,
        tickMillis = tickMillis,
    )

    private fun TestScope.open(vm: MapViewModel, ref: String = manege.stopPointRef) {
        vm.selectStop(ref)
        runCurrent()
    }

    private fun MapViewModel.sheet() = checkNotNull(uiState.value.sheet) { "fiche non ouverte" }

    @Test
    fun `sans dernier arret - centree sur Merignac, les 8 arrets les plus proches du centre en liste`() = runTest(main.dispatcher) {
        val vm = viewModel()
        runCurrent()
        val state = vm.uiState.value
        assertTrue(state.ready)
        assertEquals(MapDefaults.MERIGNAC, state.camera.target)
        assertEquals(MapDefaults.DEFAULT_ZOOM, state.camera.zoom, 0.0)
        assertEquals(4, state.stops.size)
        // Plus proche d'abord : le Manège (un seul groupe pour ses deux quais, représenté par le plus proche, le second), puis Quinconces, puis Arcachon.
        assertEquals(listOf(manege2.stopPointRef, quinconces.stopPointRef, MapScenario.lointain.stopPointRef), state.nearby.map { it.stopPointRef })
        assertTrue(state.nearby.zipWithNext().all { (a, b) -> a.distanceMeters <= b.distanceMeters })
    }

    @Test
    fun `dernier arret vu - la carte s'y centre, un arret disparu retombe sur Merignac`() = runTest(main.dispatcher) {
        lastStop.value = quinconces.stopPointRef
        val vm = viewModel()
        runCurrent()
        assertEquals(quinconces.position, vm.uiState.value.camera.target)
        assertEquals(MapDefaults.STOP_ZOOM, vm.uiState.value.camera.zoom, 0.0)
        assertEquals(quinconces.stopPointRef, vm.uiState.value.nearby.first().stopPointRef)

        lastStop.value = "bordeaux:StopPoint:BP:9999:LOC"
        val other = viewModel()
        runCurrent()
        assertEquals(MapDefaults.MERIGNAC, other.uiState.value.camera.target)
    }

    @Test
    fun `la carte se deplace - arrets proches recalcules et message de zoom sous le seuil`() = runTest(main.dispatcher) {
        val vm = viewModel()
        runCurrent()
        assertFalse(vm.uiState.value.showZoomHint)
        vm.onCameraIdle(quinconces.latitude, quinconces.longitude, 12.0)
        assertTrue(vm.uiState.value.showZoomHint)
        assertEquals(quinconces.stopPointRef, vm.uiState.value.nearby.first().stopPointRef)
        vm.onCameraIdle(quinconces.latitude, quinconces.longitude, MapDefaults.MIN_STOP_ZOOM)
        assertFalse(vm.uiState.value.showZoomHint)
    }

    @Test
    fun `lecture des arrets en echec - message, aucun plantage, nouvelle tentative possible`() = runTest(main.dispatcher) {
        catalog.mapStopsError = IOException("base illisible")
        val vm = viewModel()
        runCurrent()
        assertTrue(vm.uiState.value.ready)
        assertTrue(vm.uiState.value.loadFailed)
        assertEquals(emptyList<Any>(), vm.uiState.value.stops)
        catalog.mapStopsError = null
        vm.retryLoad()
        runCurrent()
        assertFalse(vm.uiState.value.loadFailed)
        assertEquals(4, vm.uiState.value.stops.size)
    }

    @Test
    fun `referentiel vide puis charge - les arrets apparaissent sans relancer l'ecran`() = runTest(main.dispatcher) {
        catalog.mapStopList = emptyList()
        catalog.emptyFlow.value = true
        val vm = viewModel()
        runCurrent()
        assertTrue(vm.uiState.value.referentielEmpty)
        catalog.mapStopList = MapScenario.stops
        catalog.emptyFlow.value = false
        runCurrent()
        assertFalse(vm.uiState.value.referentielEmpty)
        assertEquals(4, vm.uiState.value.stops.size)
    }

    @Test
    fun `toucher un arret ouvre la fiche de CET arret avec tous ses couples ligne et sens`() = runTest(main.dispatcher) {
        val vm = viewModel()
        runCurrent()
        open(vm, manege.stopPointRef)
        val sheet = vm.sheet()
        assertEquals(manege.stopPointRef, sheet.stop.stopPointRef)
        assertEquals(manege.stopPointRef, vm.uiState.value.selectedStopRef)
        assertEquals(Wheelchair.Accessible, sheet.wheelchair)
        assertEquals(manege.stopPointRef, lastStop.value)
        assertEquals(listOf(manege.stopPointRef), fetches)
        // Ligne 1 : deux sens observés ; ligne 34 : seul le sens 1 est servi à cet arrêt (le sens 0 n'est pas proposé).
        assertEquals(
            listOf(CoupleKey(l1.lineRef, "0"), CoupleKey(l1.lineRef, "1"), CoupleKey(l34.lineRef, "1")),
            sheet.couples.map { it.key },
        )
        assertEquals(listOf("MERIGNAC BEAUDESERT", "ARTIGUES BLANCHERIE", "PESSAC FRANCE ALOUETTE"), sheet.couples.map { it.label })
        assertEquals(CoupleKey(l1.lineRef, "0"), sheet.selected)
        assertTrue(sheet.passages is SheetPassages.Loaded)
    }

    @Test
    fun `sans passage observe pour une ligne, ses deux sens restent proposes avec le terminus du GTFS`() = runTest(main.dispatcher) {
        fetchBehaviour = { DepartureBatch(it, MapScenario.now, emptyList()) }
        val vm = viewModel()
        runCurrent()
        open(vm)
        val couples = vm.sheet().couples
        assertEquals(4, couples.size)
        // Ligne 34 : terminus du GTFS à la place d'« Aller » / « Retour » ; ligne 1 : repli générique, lu « sens aller, destination inconnue ».
        assertEquals(listOf("TALENCE PEIXOTTO", "PESSAC FRANCE ALOUETTE"), couples.filter { it.line == l34 }.map { it.label })
        assertEquals(listOf("Aller", "Retour"), couples.filter { it.line == l1 }.map { it.label })
        assertTrue(couples.filter { it.line == l1 }.all { it.spokenLabel != null })
        assertTrue(couples.filter { it.line == l34 }.all { it.spokenLabel == null })
        assertEquals(emptyList<Any>(), vm.sheet().passagesOf(couples.first().key, MapScenario.now, DeparturePresenter(), 3))
    }

    @Test
    fun `passages du couple - minutes, regles de S3, limites et couple sans passage`() = runTest(main.dispatcher) {
        val vm = viewModel()
        runCurrent()
        open(vm)
        val sheet = vm.sheet()
        val presenter = DeparturePresenter()
        val sens0 = sheet.passagesOf(CoupleKey(l1.lineRef, "0"), MapScenario.now, presenter, 3)
        assertEquals(listOf(4, 12), sens0.map { it.minutesAway })
        assertEquals(1, sheet.passagesOf(CoupleKey(l1.lineRef, "1"), MapScenario.now, presenter, 3).size)
        assertEquals(1, sheet.passagesOf(CoupleKey(l1.lineRef, "0"), MapScenario.now, presenter, 1).size)
        // Plus tard : le premier passage est échu et disparaît (horloge injectable).
        val fiveMinutesLater = sheet.passagesOf(CoupleKey(l1.lineRef, "0"), MapScenario.now.plus(Duration.ofMinutes(5)), presenter, 3)
        assertEquals("seul reste le passage prévu dans 12 min, désormais à 7 min", listOf(7), fiveMinutesLater.map { it.minutesAway })
        // Donnée de plus de 5 min : heures de passage à la place des minutes.
        val stale = sheet.passagesOf(CoupleKey(l1.lineRef, "0"), MapScenario.now.plus(Duration.ofMinutes(6)), presenter, 3)
        assertTrue(stale.all { it.label is dev.karmakat.tbmieux.domain.TimeLabel.Clock })
    }

    @Test
    fun `couple selectionne - son trace est dessine, couleur officielle de la ligne dans les deux themes`() = runTest(main.dispatcher) {
        val vm = viewModel()
        runCurrent()
        open(vm)
        val route = checkNotNull(vm.uiState.value.route)
        assertEquals(CoupleKey(l1.lineRef, "0"), route.key)
        assertEquals(MapScenario.shapeL1Dir0, route.points)
        assertEquals("aucun éclaircissement en thème sombre", route.colorLight, route.colorDark)
        assertFalse(vm.sheet().routeUnavailable)

        vm.selectCouple(CoupleKey(l34.lineRef, "1"))
        runCurrent()
        assertEquals(CoupleKey(l34.lineRef, "1"), vm.sheet().selected)
        assertEquals(MapScenario.shapeL34Dir1, vm.uiState.value.route!!.points)

        // Couple sans tracé dans le GTFS : aucun tracé, l'indication est affichée, rien ne plante.
        vm.selectCouple(CoupleKey(l1.lineRef, "1"))
        runCurrent()
        assertNull(vm.uiState.value.route)
        assertTrue(vm.sheet().routeUnavailable)
    }

    @Test
    fun `selectionner un couple inconnu ou deja selectionne ne change rien`() = runTest(main.dispatcher) {
        val vm = viewModel()
        runCurrent()
        open(vm)
        vm.selectCouple(vm.sheet().selected!!)
        runCurrent()
        val before = vm.uiState.value
        vm.selectCouple(CoupleKey("bordeaux:Line:99:LOC", "0"))
        vm.selectCouple(before.sheet!!.selected!!)
        runCurrent()
        assertEquals(before.sheet, vm.uiState.value.sheet)
    }

    @Test
    fun `etoile - cree le favori du bon couple, une seconde touche demande confirmation avant retrait`() = runTest(main.dispatcher) {
        val vm = viewModel()
        runCurrent()
        open(vm)
        vm.events.test {
            val key = CoupleKey(l34.lineRef, "1")
            vm.onStarTapped(key)
            runCurrent()
            assertEquals(MapEvent.FavoriteAdded, awaitItem())
            val favorite = favorites.current.single()
            assertEquals(manege.stopPointRef, favorite.stopPointRef)
            assertEquals(l34.lineRef, favorite.lineRef)
            assertEquals("1", favorite.directionRef)
            assertEquals("Manège", favorite.stopName)
            assertEquals("34", favorite.lineCode)
            assertEquals("PESSAC FRANCE ALOUETTE", favorite.directionLabel)
            assertNotNull(vm.uiState.value.favoriteOf(key))
            assertNull("les autres couples ne sont pas favoris", vm.uiState.value.favoriteOf(CoupleKey(l1.lineRef, "0")))

            vm.onStarTapped(key)
            assertEquals(key, vm.sheet().confirmRemove)
            assertEquals("pas de retrait sans confirmation", 1, favorites.current.size)
            vm.dismissRemoveFavorite()
            assertNull(vm.sheet().confirmRemove)
            assertEquals(1, favorites.current.size)

            vm.onStarTapped(key)
            vm.confirmRemoveFavorite()
            runCurrent()
            assertEquals(MapEvent.FavoriteRemoved, awaitItem())
            assertEquals(0, favorites.current.size)
            assertNull(vm.uiState.value.favoriteOf(key))
        }
    }

    @Test
    fun `etoile - echec de stockage signale sans plantage`() = runTest(main.dispatcher) {
        val vm = viewModel()
        runCurrent()
        open(vm)
        favorites.addError = IOException("disque plein")
        vm.events.test {
            vm.onStarTapped(CoupleKey(l1.lineRef, "0"))
            runCurrent()
            assertEquals(MapEvent.FavoriteFailed, awaitItem())
        }
    }

    @Test
    fun `passages indisponibles - couples et trace restent utilisables, favoris aussi`() = runTest(main.dispatcher) {
        fetchBehaviour = { throw IOException("hors ligne") }
        val vm = viewModel()
        runCurrent()
        open(vm)
        val sheet = vm.sheet()
        assertEquals(SheetPassages.Failed, sheet.passages)
        assertEquals(4, sheet.couples.size)
        assertNotNull(vm.uiState.value.route)
    }

    @Test
    fun `actualiser - au plus une fois toutes les 15 secondes, un echec garde les passages affiches`() = runTest(main.dispatcher) {
        val vm = viewModel()
        runCurrent()
        open(vm)
        assertEquals(1, fetches.size)
        vm.refresh()
        runCurrent()
        assertEquals("trop tôt : aucune requête", 1, fetches.size)
        clock.advance(Duration.ofSeconds(20))
        fetchBehaviour = { throw IOException("hors ligne") }
        vm.refresh()
        runCurrent()
        assertEquals(2, fetches.size)
        assertTrue("les passages déjà affichés sont conservés", vm.sheet().passages is SheetPassages.Loaded)
        assertFalse(vm.sheet().refreshing)
    }

    @Test
    fun `une reponse tardive du premier arret n'ecrase pas la fiche du second`() = runTest(main.dispatcher) {
        val gate = CompletableDeferred<DepartureBatch>()
        fetchBehaviour = { stop -> if (stop == manege.stopPointRef) gate.await() else MapScenario.batch(stop) }
        val vm = viewModel()
        runCurrent()
        open(vm, manege.stopPointRef)
        open(vm, quinconces.stopPointRef)
        gate.complete(MapScenario.batch(manege.stopPointRef))
        runCurrent()
        assertEquals(quinconces.stopPointRef, vm.sheet().stop.stopPointRef)
        assertEquals(quinconces.stopPointRef, ((vm.sheet().passages) as SheetPassages.Loaded).batch.stopPointRef)
    }

    @Test
    fun `fermer la fiche annule la requete en cours sans erreur ni fiche fantome`() = runTest(main.dispatcher) {
        val gate = CompletableDeferred<DepartureBatch>()
        var cancelled = false
        fetchBehaviour = {
            try {
                gate.await()
            } catch (e: CancellationException) {
                cancelled = true
                throw e
            }
        }
        val vm = viewModel()
        runCurrent()
        open(vm)
        vm.closeSheet()
        runCurrent()
        assertTrue("l'annulation est propagée, jamais avalée", cancelled)
        assertNull(vm.uiState.value.sheet)
        assertNull(vm.uiState.value.route)
    }

    @Test
    fun `le ticker avance l'heure de la fiche sans requete`() = runTest(main.dispatcher) {
        val vm = viewModel(tickMillis = MapViewModel.TICK_MILLIS)
        runCurrent()
        open(vm)
        try {
            val before = vm.uiState.value.now
            clock.advance(Duration.ofSeconds(30))
            advanceTimeBy(MapViewModel.TICK_MILLIS + 1)
            runCurrent()
            assertTrue(vm.uiState.value.now > before)
            assertEquals(1, fetches.size)
        } finally {
            // Sans cela le ticker infini empêche runTest de se terminer.
            vm.closeSheet()
        }
    }

    @Test
    fun `plusieurs lignes - la liste d'abord, puis la page de ligne, retour a la liste puis fermeture`() = runTest(main.dispatcher) {
        val vm = viewModel()
        runCurrent()
        open(vm)
        assertFalse(vm.sheet().showsLine)
        vm.selectCouple(CoupleKey(l1.lineRef, "0"))
        assertTrue(vm.sheet().showsLine)
        vm.leavePage()
        assertFalse(vm.sheet().showsLine)
        vm.leavePage()
        assertNull(vm.uiState.value.sheet)
    }

    @Test
    fun `recherche - meme moteur que E2, debounce, resultat unique ouvre la fiche et centre la carte`() = runTest(main.dispatcher) {
        val vm = viewModel()
        runCurrent()
        vm.onQueryChange("quin")
        advanceTimeBy(MapViewModel.SEARCH_DEBOUNCE_MILLIS + 1)
        runCurrent()
        val results = vm.uiState.value.search as MapSearch.Results
        assertEquals(listOf("Quinconces"), results.groups.map { it.name })
        vm.selectGroup(results.groups.single())
        runCurrent()
        assertEquals(quinconces.stopPointRef, vm.sheet().stop.stopPointRef)
        assertEquals(quinconces.position, vm.uiState.value.camera.target)
        assertEquals(MapDefaults.STOP_ZOOM, vm.uiState.value.camera.zoom, 0.0)
        assertEquals(MapSearch.Idle, vm.uiState.value.search)
        assertEquals("", vm.uiState.value.query)
        vm.closeSheet()
    }

    @Test
    fun `recherche - plusieurs quais, la carte se centre sur eux sans choisir a la place de l'utilisateur`() = runTest(main.dispatcher) {
        val vm = viewModel()
        runCurrent()
        vm.onQueryChange("mane")
        advanceTimeBy(MapViewModel.SEARCH_DEBOUNCE_MILLIS + 1)
        runCurrent()
        vm.selectGroup((vm.uiState.value.search as MapSearch.Results).groups.single())
        runCurrent()
        val state = vm.uiState.value
        assertNull(state.sheet)
        assertTrue(state.severalQuays)
        assertEquals((manege.latitude + manege2.latitude) / 2, state.camera.target.latitude, 1e-9)
        assertEquals(MapDefaults.STOP_ZOOM, state.camera.zoom, 0.0)
    }

    @Test
    fun `recherche - aucun resultat, erreur et saisie vide`() = runTest(main.dispatcher) {
        val vm = viewModel()
        runCurrent()
        vm.onQueryChange("zzz")
        advanceTimeBy(MapViewModel.SEARCH_DEBOUNCE_MILLIS + 1)
        runCurrent()
        assertEquals(MapSearch.NoResults("zzz"), vm.uiState.value.search)
        catalog.searchError = IOException("base indisponible")
        vm.onQueryChange("manege")
        advanceTimeBy(MapViewModel.SEARCH_DEBOUNCE_MILLIS + 1)
        runCurrent()
        assertEquals(MapSearch.Error, vm.uiState.value.search)
        vm.clearSearch()
        assertEquals(MapSearch.Idle, vm.uiState.value.search)
    }

    @Test
    fun `mode choisir - choose renvoie l'arret de la fiche, hors de ce mode il ne fait rien`() = runTest(main.dispatcher) {
        val vm = viewModel(pickMode = true)
        runCurrent()
        assertTrue(vm.uiState.value.pickMode)
        open(vm, quinconces.stopPointRef)
        vm.events.test {
            vm.choose()
            runCurrent()
            assertEquals(MapEvent.Picked(quinconces.stopPointRef), awaitItem())
        }
        val explore = viewModel(pickMode = false)
        runCurrent()
        open(explore)
        explore.events.test {
            explore.choose()
            runCurrent()
            expectNoEvents()
        }
    }
}
