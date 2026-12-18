package dev.karmakat.tbmieux.ui.map

import dev.karmakat.tbmieux.domain.Alert
import dev.karmakat.tbmieux.domain.AlertChannel
import dev.karmakat.tbmieux.domain.CoupleKey
import dev.karmakat.tbmieux.domain.DepartureBatch
import dev.karmakat.tbmieux.domain.DepartureSource
import dev.karmakat.tbmieux.domain.DeparturePresenter
import dev.karmakat.tbmieux.domain.DirectionResolver
import dev.karmakat.tbmieux.domain.MapStop
import dev.karmakat.tbmieux.domain.SheetDetent
import dev.karmakat.tbmieux.domain.TimetableDates
import dev.karmakat.tbmieux.domain.hourRealtime
import dev.karmakat.tbmieux.testutil.FakeAlertCache
import dev.karmakat.tbmieux.testutil.FakeFavoriteRepository
import dev.karmakat.tbmieux.testutil.FakeGtfs
import dev.karmakat.tbmieux.testutil.FakeLastStopStore
import dev.karmakat.tbmieux.testutil.FakeSchedule
import dev.karmakat.tbmieux.testutil.FakeStopCatalog
import dev.karmakat.tbmieux.testutil.MainDispatcherRule
import dev.karmakat.tbmieux.testutil.MapScenario
import dev.karmakat.tbmieux.testutil.MapScenario.day
import dev.karmakat.tbmieux.testutil.MapScenario.l1
import dev.karmakat.tbmieux.testutil.MapScenario.l34
import dev.karmakat.tbmieux.testutil.MapScenario.manege
import dev.karmakat.tbmieux.testutil.TestClock
import java.io.IOException
import java.time.Duration
import java.time.LocalDate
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

/** Crans, « Tous les horaires », détail d'une course et info trafic de la fiche (C2), sans Compose. */
@OptIn(ExperimentalCoroutinesApi::class)
class MapSheetC2ViewModelTest {
    @get:Rule
    val main = MainDispatcherRule()

    private val catalog: FakeStopCatalog = MapScenario.catalog()
    private val gtfs: FakeGtfs = MapScenario.gtfs()
    private val schedule = MapScenario.schedule()
    private val alerts = FakeAlertCache()
    private val clock = TestClock(MapScenario.now)
    private var batch: (String) -> DepartureBatch = { MapScenario.batch(it) }

    private var retryImport: (suspend () -> Boolean)? = null

    private fun viewModel(tickMillis: Long = 0) = MapViewModel(
        pickMode = false,
        nearbyRadiusMeters = Int.MAX_VALUE, // scénario étalé sur des kilomètres (rayon réel : NearbyDefaults)
        catalog = catalog,
        directions = DirectionResolver(
            departureSource = DepartureSource { _, _ -> error("pas de résolveur") },
            catalog = catalog,
            genericLabel = { ref -> if (ref == "0") "Aller" else if (ref == "1") "Retour" else "Sens $ref" },
        ),
        gtfs = gtfs,
        departures = DepartureSource { stop, _ -> batch(stop) },
        favorites = FakeFavoriteRepository(),
        lastStop = FakeLastStopStore(),
        clock = clock,
        tickMillis = tickMillis,
        schedule = schedule,
        alertCache = alerts,
        retryImport = retryImport,
    )

    private fun TestScope.open(vm: MapViewModel): MapViewModel {
        runCurrent()
        vm.selectStop(manege.stopPointRef)
        runCurrent()
        return vm
    }

    private fun MapViewModel.sheet() = checkNotNull(uiState.value.sheet)

    private val key1 = CoupleKey(l1.lineRef, "0")

    // --- Crans ----------------------------------------------------------------------------------------------------

    @Test
    fun `la fiche s'ouvre a mi-hauteur et les crans montent et descendent sans depasser`() = runTest(main.dispatcher) {
        val vm = open(viewModel())
        assertEquals(SheetDetent.Half, vm.sheet().detent)
        vm.detentDown()
        assertEquals(SheetDetent.Collapsed, vm.sheet().detent)
        vm.detentDown()
        assertEquals(SheetDetent.Collapsed, vm.sheet().detent)
        vm.detentUp()
        assertEquals(SheetDetent.Half, vm.sheet().detent)
        vm.detentUp()
        assertEquals(SheetDetent.Full, vm.sheet().detent)
        vm.detentUp()
        assertEquals(SheetDetent.Full, vm.sheet().detent)
        vm.detentDown()
        assertEquals(SheetDetent.Half, vm.sheet().detent)
    }

    @Test
    fun `toucher la poignee alterne mi-hauteur et plein ecran, le bandeau rouvre a mi-hauteur`() = runTest(main.dispatcher) {
        val vm = open(viewModel())
        vm.toggleDetent()
        assertEquals(SheetDetent.Full, vm.sheet().detent)
        vm.toggleDetent()
        assertEquals(SheetDetent.Half, vm.sheet().detent)
        vm.setDetent(SheetDetent.Collapsed)
        vm.toggleDetent()
        assertEquals(SheetDetent.Half, vm.sheet().detent)
    }

    @Test
    fun `une nouvelle fiche repart a mi-hauteur sans horaires charges`() = runTest(main.dispatcher) {
        val vm = open(viewModel())
        vm.setDetent(SheetDetent.Full)
        runCurrent()
        assertNotNull(vm.sheet().timetable)
        vm.selectStop(MapScenario.quinconces.stopPointRef)
        runCurrent()
        assertEquals(SheetDetent.Half, vm.sheet().detent)
        assertNull(vm.sheet().timetable)
    }

    // --- Tous les horaires ----------------------------------------------------------------------------------------

    @Test
    fun `le plein ecran charge les horaires du couple selectionne pour aujourd'hui, heure courante presselectionnee`() = runTest(main.dispatcher) {
        val vm = open(viewModel())
        assertNull("rien n'est lu avant le plein écran", vm.sheet().timetable)
        assertEquals(emptyList<Any>(), schedule.requests)
        vm.setDetent(SheetDetent.Full)
        assertTrue(vm.sheet().timetable!!.loading)
        runCurrent()
        val table = vm.sheet().timetable!!
        assertFalse(table.loading)
        assertEquals(day, table.date)
        assertEquals(listOf(12, 13, 14), table.hours)
        // 13:00 à Paris : l'heure présélectionnée est 13.
        assertEquals(13, table.hour)
        assertEquals(listOf(3L, 4L), table.hourPassages.map { it.tripId })
        assertEquals(listOf<Any>(manege.stopPointRef, l1.lineRef, "0", day), schedule.requests.single())
    }

    @Test
    fun `pastille d'heure - la liste devient celle de l'heure, une heure sans passage est ignoree`() = runTest(main.dispatcher) {
        val vm = open(viewModel())
        vm.setDetent(SheetDetent.Full)
        runCurrent()
        vm.pickHour(12)
        assertEquals(listOf(1L, 2L), vm.sheet().timetable!!.hourPassages.map { it.tripId })
        vm.pickHour(3)
        assertEquals(12, vm.sheet().timetable!!.hour)
        vm.pickHour(14)
        assertEquals(listOf(5L), vm.sheet().timetable!!.hourPassages.map { it.tripId })
    }

    @Test
    fun `jour suivant puis precedent - le jour change, jamais avant aujourd'hui, l'heure par defaut est la premiere`() = runTest(main.dispatcher) {
        val vm = open(viewModel())
        vm.setDetent(SheetDetent.Full)
        runCurrent()
        vm.previousDay()
        runCurrent()
        assertEquals("pas de passé", day, vm.sheet().timetable!!.date)
        vm.nextDay()
        runCurrent()
        val tomorrow = vm.sheet().timetable!!
        assertEquals(day.plusDays(1), tomorrow.date)
        assertEquals(listOf(5, 6), tomorrow.hours)
        assertEquals(5, tomorrow.hour)
        vm.previousDay()
        runCurrent()
        assertEquals(day, vm.sheet().timetable!!.date)
        assertEquals(13, vm.sheet().timetable!!.hour)
    }

    @Test
    fun `selecteur de date - une date choisie est lue, hors bornes ou identique ignoree`() = runTest(main.dispatcher) {
        val vm = open(viewModel())
        vm.setDetent(SheetDetent.Full)
        runCurrent()
        val before = schedule.requests.size
        vm.selectDate(day)
        vm.selectDate(day.minusDays(1))
        vm.selectDate(day.plusDays(TimetableDates.MAX_DAYS_AHEAD + 1))
        runCurrent()
        assertEquals(before, schedule.requests.size)
        vm.selectDate(day.plusDays(TimetableDates.MAX_DAYS_AHEAD))
        runCurrent()
        assertEquals(day.plusDays(30), vm.sheet().timetable!!.date)
        // Jour sans passage : état vide, pas une erreur.
        assertTrue(vm.sheet().timetable!!.empty)
        assertTrue(vm.sheet().timetable!!.hours.isEmpty())
        assertNull(vm.sheet().timetable!!.hour)
    }

    @Test
    fun `changer de sens recharge les horaires du nouveau couple au meme jour, un resultat tardif de l'ancien est jete`() = runTest(main.dispatcher) {
        val vm = open(viewModel())
        vm.setDetent(SheetDetent.Full)
        runCurrent()
        vm.nextDay()
        runCurrent()
        assertEquals(day.plusDays(1), vm.sheet().timetable!!.date)
        // Lecture lente pour le sens 1 : on rechange de sens avant sa fin.
        schedule.gate = CompletableDeferred()
        vm.selectCouple(CoupleKey(l1.lineRef, "1"))
        runCurrent()
        assertTrue(vm.sheet().timetable!!.loading)
        schedule.gate = null
        vm.selectCouple(key1)
        runCurrent()
        val table = vm.sheet().timetable!!
        assertEquals(day.plusDays(1), table.date)
        assertEquals(listOf(11L, 12L, 13L), table.passages.map { it.tripId })
        assertEquals(key1, vm.sheet().selected)
    }

    @Test
    fun `horaires indisponibles ou en echec - etat distinct, aucun plantage, nouvelle lecture en changeant de jour`() = runTest(main.dispatcher) {
        schedule.available = false
        val vm = open(viewModel())
        vm.setDetent(SheetDetent.Full)
        runCurrent()
        assertFalse(vm.sheet().timetable!!.available)
        assertFalse(vm.sheet().timetable!!.failed)
        schedule.available = true
        schedule.passagesError = IOException("base illisible")
        vm.nextDay()
        runCurrent()
        assertTrue(vm.sheet().timetable!!.failed)
        schedule.passagesError = null
        vm.previousDay()
        runCurrent()
        assertTrue(vm.sheet().timetable!!.passages.isNotEmpty())
    }

    @Test
    fun `temps reel - un passage de stop-monitoring est rapproche du passage theorique de l'heure, gras avec minutes`() = runTest(main.dispatcher) {
        val vm = open(viewModel())
        vm.setDetent(SheetDetent.Full)
        runCurrent()
        // MapScenario : la 1 sens 0 passe dans 4 et 12 min (13:04 et 13:12). Le 13:04 correspond à la course 3 ; le 13:12 n'a pas d'horaire.
        val realtime = vm.sheet().hourRealtime(clock.instant(), DeparturePresenter())
        assertEquals(setOf(3L), realtime.byTrip.keys)
        assertTrue(realtime.byTrip.getValue(3).realTime)
        assertEquals(4, realtime.byTrip.getValue(3).minutesAway)
        assertEquals(0L, realtime.updatedSecondsAgo)
        clock.advance(Duration.ofSeconds(20))
        assertEquals(20L, vm.sheet().hourRealtime(clock.instant(), DeparturePresenter()).updatedSecondsAgo)
    }

    @Test
    fun `temps reel - sans passage rapproche dans l'heure ou un autre jour, la pastille de mise a jour est absente`() = runTest(main.dispatcher) {
        val vm = open(viewModel())
        vm.setDetent(SheetDetent.Full)
        runCurrent()
        vm.pickHour(12)
        assertNull(vm.sheet().hourRealtime(clock.instant(), DeparturePresenter()).updatedSecondsAgo)
        vm.nextDay()
        runCurrent()
        assertTrue(vm.sheet().hourRealtime(clock.instant(), DeparturePresenter()).byTrip.isEmpty())
    }

    @Test
    fun `temps reel indisponible - les horaires theoriques restent affichables`() = runTest(main.dispatcher) {
        batch = { throw IOException("hors ligne") }
        val vm = open(viewModel())
        vm.setDetent(SheetDetent.Full)
        runCurrent()
        assertTrue(vm.sheet().timetable!!.passages.isNotEmpty())
        assertTrue(vm.sheet().hourRealtime(clock.instant(), DeparturePresenter()).byTrip.isEmpty())
    }

    // --- Détail d'une course --------------------------------------------------------------------------------------

    @Test
    fun `heure touchee - le detail de la course s'ouvre avec ses arrets, le cran et la liste sont conserves au retour`() = runTest(main.dispatcher) {
        val vm = open(viewModel())
        vm.setDetent(SheetDetent.Full)
        runCurrent()
        vm.pickHour(14)
        vm.pickHour(13)
        val course3 = vm.sheet().timetable!!.hourPassages.first { it.tripId == 3L }
        vm.openCourse(course3)
        assertTrue(vm.sheet().course!!.loading)
        runCurrent()
        val course = vm.sheet().course!!
        assertFalse(course.loading)
        assertEquals(4, course.detail!!.stops.size)
        assertEquals(1, course.detail!!.boardingIndex)
        assertEquals("Manège", course.detail!!.boarding!!.name)
        // Retour : la fiche revient telle qu'elle était.
        vm.closeCourse()
        assertNull(vm.sheet().course)
        assertEquals(SheetDetent.Full, vm.sheet().detent)
        assertEquals(day, vm.sheet().timetable!!.date)
        assertEquals(13, vm.sheet().timetable!!.hour)
    }

    @Test
    fun `detail d'une course - le trace du couple reste celui de la carte, sans trace GTFS la ligne des arrets le remplace`() = runTest(main.dispatcher) {
        val vm = open(viewModel())
        vm.setDetent(SheetDetent.Full)
        runCurrent()
        val withShape = vm.uiState.value.route
        assertNotNull("trace du couple 1 sens 0", withShape)
        val passage = vm.sheet().timetable!!.passages.first { it.tripId == 3L }
        vm.openCourse(passage)
        runCurrent()
        assertEquals(withShape, vm.uiState.value.route)
        vm.closeCourse()
        runCurrent()
        assertEquals(withShape, vm.uiState.value.route)

        gtfs.shapes = emptyMap()
        val other = open(viewModel())
        other.setDetent(SheetDetent.Full)
        runCurrent()
        assertNull(other.uiState.value.route)
        other.openCourse(other.sheet().timetable!!.passages.first { it.tripId == 3L })
        runCurrent()
        // Quatre arrêts avec coordonnées : ligne brisée de la course.
        assertEquals(4, other.uiState.value.route!!.points.size)
        assertEquals(key1, other.uiState.value.route!!.key)
    }

    @Test
    fun `course disparue ou lecture en echec - message sans plantage, retour possible`() = runTest(main.dispatcher) {
        val vm = open(viewModel())
        vm.setDetent(SheetDetent.Full)
        runCurrent()
        vm.openCourse(MapScenario.passage(99, 13, 0))
        runCurrent()
        assertTrue(vm.sheet().course!!.unavailable)
        schedule.courseError = IOException("base")
        vm.openCourse(vm.sheet().timetable!!.passages.first { it.tripId == 3L })
        runCurrent()
        assertTrue(vm.sheet().course!!.unavailable)
        vm.closeCourse()
        assertNull(vm.sheet().course)
    }

    @Test
    fun `changer de sens ferme le detail de la course`() = runTest(main.dispatcher) {
        val vm = open(viewModel())
        vm.setDetent(SheetDetent.Full)
        runCurrent()
        vm.openCourse(vm.sheet().timetable!!.passages.first { it.tripId == 3L })
        runCurrent()
        vm.selectCouple(CoupleKey(l1.lineRef, "1"))
        runCurrent()
        assertNull(vm.sheet().course)
    }

    @Test
    fun `un arret sans aucun couple - les horaires ne chargent pas indefiniment, message sans sens`() = runTest(main.dispatcher) {
        val sansLigne = MapStop("bordeaux:StopPoint:BP:400:LOC", null, "Sans ligne", 44.8402, -0.6403, emptyList())
        catalog.mapStopList = MapScenario.stops + sansLigne
        val vm = viewModel()
        runCurrent()
        vm.selectStop(sansLigne.stopPointRef)
        runCurrent()
        vm.setDetent(SheetDetent.Full)
        runCurrent()
        val sheet = vm.sheet()
        assertTrue(sheet.couplesReady)
        assertNull(sheet.selectedCouple)
        val table = sheet.timetable!!
        assertFalse("pas de chargement infini", table.loading)
        assertTrue(table.available)
        assertFalse(table.failed)
        assertEquals(emptyList<Any>(), schedule.requests)
    }

    @Test
    fun `plein ecran ouvert avant l'arrivee des couples - chargement puis horaires, sans rester bloque`() = runTest(main.dispatcher) {
        val vm = viewModel()
        runCurrent()
        vm.selectStop(manege.stopPointRef)
        vm.setDetent(SheetDetent.Full) // avant que `selectStop` ait construit les couples
        assertTrue(vm.sheet().timetable!!.loading)
        runCurrent()
        assertFalse(vm.sheet().timetable!!.loading)
        assertTrue(vm.sheet().timetable!!.passages.isNotEmpty())
    }

    @Test
    fun `extrait embarque - aucun passage n'est pas un vrai aucun passage, et une liste partielle est signalee`() = runTest(main.dispatcher) {
        schedule.partial = true
        val vm = open(viewModel())
        vm.setDetent(SheetDetent.Full)
        runCurrent()
        assertTrue(vm.sheet().timetable!!.partial)
        assertFalse(vm.sheet().timetable!!.empty)
        assertTrue(vm.sheet().timetable!!.canRetryImport)
        // Un jour sans passage (dimanche 20) : « extrait seulement », pas « aucun passage ».
        vm.selectDate(day.plusDays(5))
        runCurrent()
        val table = vm.sheet().timetable!!
        assertTrue(table.emptyPartial)
        assertFalse(table.empty)
        // Horaires complets : le même jour est un vrai « aucun passage ».
        schedule.partial = false
        vm.selectDate(day.plusDays(6))
        runCurrent()
        assertTrue(vm.sheet().timetable!!.empty)
        assertFalse(vm.sheet().timetable!!.canRetryImport)
    }

    @Test
    fun `Reessayer - relance l'import puis relit les horaires, un seul import a la fois, un echec ne plante pas`() = runTest(main.dispatcher) {
        schedule.available = false
        var calls = 0
        val gate = CompletableDeferred<Unit>()
        retryImport = {
            calls++
            gate.await()
            schedule.available = true
            true
        }
        val vm = open(viewModel())
        vm.setDetent(SheetDetent.Full)
        runCurrent()
        assertFalse(vm.sheet().timetable!!.available)
        assertTrue(vm.sheet().timetable!!.canRetryImport)
        vm.retryTimetables()
        runCurrent()
        assertTrue(vm.sheet().timetable!!.importing)
        vm.retryTimetables() // import en cours : ignoré
        runCurrent()
        assertEquals(1, calls)
        gate.complete(Unit)
        runCurrent()
        val table = vm.sheet().timetable!!
        assertFalse(table.importing)
        assertTrue(table.available)
        assertTrue(table.passages.isNotEmpty())
    }

    @Test
    fun `Reessayer - une exception de l'import est avalee proprement et l'etat est relu`() = runTest(main.dispatcher) {
        schedule.available = false
        retryImport = { throw IOException("hors ligne") }
        val vm = open(viewModel())
        vm.setDetent(SheetDetent.Full)
        runCurrent()
        vm.retryTimetables()
        runCurrent()
        val table = vm.sheet().timetable!!
        assertFalse(table.importing)
        assertFalse(table.available)
        assertTrue("on peut réessayer", table.canRetryImport)
    }

    @Test
    fun `fiche ouverte apres minuit - le jour affiche et aujourd'hui suivent l'horloge, precedent reste coherent`() = runTest(main.dispatcher) {
        val vm = viewModel(tickMillis = MapViewModel.TICK_MILLIS)
        try {
            open(vm)
            vm.setDetent(SheetDetent.Full)
            runCurrent()
            assertEquals(day, vm.sheet().timetable!!.date)
            // 23:59 le 15 à Paris, puis 00:01 le 16 : le ticker recalcule « aujourd'hui ».
            clock.now = java.time.Instant.parse("2026-12-15T22:59:00Z")
            advanceTimeBy(MapViewModel.TICK_MILLIS + 1)
            runCurrent()
            assertEquals(day, vm.uiState.value.today)
            assertEquals(day, vm.sheet().timetable!!.date)
            clock.now = java.time.Instant.parse("2026-12-15T23:01:00Z")
            advanceTimeBy(MapViewModel.TICK_MILLIS)
            runCurrent()
            val state = vm.uiState.value
            assertEquals(day.plusDays(1), state.today)
            assertEquals("le jour affiché n'est pas resté dans le passé", day.plusDays(1), state.sheet!!.timetable!!.date)
            assertFalse(TimetableDates.canGoPrevious(state.sheet!!.timetable!!.date, state.today))
            assertTrue(TimetableDates.canGoNext(state.sheet!!.timetable!!.date, state.today))
            // Les bornes suivent aussi : hier n'est plus choisissable, le 16 l'est.
            vm.selectDate(day)
            runCurrent()
            assertEquals(day.plusDays(1), vm.sheet().timetable!!.date)
        } finally {
            vm.closeSheet()
        }
    }

    @Test
    fun `un jour futur choisi n'est pas ramene a aujourd'hui par le ticker`() = runTest(main.dispatcher) {
        val vm = viewModel(tickMillis = MapViewModel.TICK_MILLIS)
        try {
            open(vm)
            vm.setDetent(SheetDetent.Full)
            runCurrent()
            vm.nextDay()
            runCurrent()
            advanceTimeBy(MapViewModel.TICK_MILLIS + 1)
            runCurrent()
            assertEquals(day.plusDays(1), vm.sheet().timetable!!.date)
        } finally {
            vm.closeSheet()
        }
    }

    @Test
    fun `l'actualisation des passages qui change le couple ferme le detail de la course`() = runTest(main.dispatcher) {
        val vm = open(viewModel())
        vm.setDetent(SheetDetent.Full)
        runCurrent()
        vm.openCourse(vm.sheet().timetable!!.passages.first { it.tripId == 3L })
        runCurrent()
        assertNotNull(vm.sheet().course)
        // Plus aucun passage observé dans le sens 0 de la ligne 1 : le couple sélectionné bascule sur le sens 1.
        batch = { stop -> MapScenario.batch(stop).let { b -> b.copy(departures = b.departures.filterNot { it.lineRef == l1.lineRef && it.directionRef == "0" }) } }
        clock.advance(Duration.ofSeconds(20))
        vm.refresh()
        runCurrent()
        assertEquals(CoupleKey(l1.lineRef, "1"), vm.sheet().selected)
        assertNull("le détail ne concerne plus le couple affiché", vm.sheet().course)
    }

    // --- Info trafic ---------------------------------------------------------------------------------------------

    private fun alert(id: String, line: String, channel: AlertChannel = AlertChannel.Perturbation, until: java.time.Instant? = null) =
        Alert(id, 1, channel, line, "Message $id", null, until)

    @Test
    fun `info trafic - seulement les messages actifs de la ligne du couple selectionne, perturbations d'abord`() = runTest(main.dispatcher) {
        val now = clock.instant()
        alerts.replaceAll(
            now, now,
            listOf(
                alert("info-1", l1.lineRef, AlertChannel.Information),
                alert("pert-1", l1.lineRef),
                alert("autre-ligne", l34.lineRef),
                alert("termine", l1.lineRef, until = now.minusSeconds(1)),
            ),
        )
        val vm = open(viewModel())
        runCurrent()
        val state = vm.uiState.value
        assertEquals(listOf("pert-1", "info-1"), state.trafficOf(l1.lineRef).map { it.id })
        assertEquals(listOf("autre-ligne"), state.trafficOf(l34.lineRef).map { it.id })
        assertEquals(emptyList<Any>(), state.trafficOf("bordeaux:Line:99:LOC"))
        assertEquals(now, state.alertsFetchedAt)
    }

    @Test
    fun `info trafic - un message sans fin de validite d'un cache de plus de 24 h est ecarte`() = runTest(main.dispatcher) {
        val now = clock.instant()
        alerts.replaceAll(now.minus(Duration.ofHours(30)), now.minus(Duration.ofHours(30)), listOf(alert("ancien", l1.lineRef)))
        val vm = open(viewModel())
        runCurrent()
        assertEquals(emptyList<Any>(), vm.uiState.value.trafficOf(l1.lineRef))
    }

    @Test
    fun `info trafic - le cache arrive apres l'ouverture, l'etat se met a jour`() = runTest(main.dispatcher) {
        val vm = open(viewModel())
        assertNull(vm.uiState.value.alertsFetchedAt)
        val now = clock.instant()
        alerts.replaceAll(now, now, listOf(alert("pert-1", l1.lineRef)))
        runCurrent()
        assertEquals(listOf("pert-1"), vm.uiState.value.trafficOf(l1.lineRef).map { it.id })
    }

    @Test
    fun `info trafic - la date du jour suit l'horloge de Paris`() = runTest(main.dispatcher) {
        clock.now = java.time.Instant.parse("2026-12-15T23:30:00Z") // 00:30 le 16 à Paris
        val vm = open(viewModel())
        assertEquals(LocalDate.of(2026, 12, 16), vm.uiState.value.today)
    }
}
