package dev.karmakat.tbmieux.ui.map

import dev.karmakat.tbmieux.domain.CoupleKey
import dev.karmakat.tbmieux.domain.DepartureSource
import dev.karmakat.tbmieux.domain.DirectionResolver
import dev.karmakat.tbmieux.testutil.FakeFavoriteRepository
import dev.karmakat.tbmieux.testutil.FakeLastStopStore
import dev.karmakat.tbmieux.testutil.MainDispatcherRule
import dev.karmakat.tbmieux.testutil.MapScenario
import dev.karmakat.tbmieux.testutil.MapScenario.l1
import dev.karmakat.tbmieux.testutil.MapScenario.manege
import dev.karmakat.tbmieux.testutil.MapScenario.manege2
import dev.karmakat.tbmieux.testutil.TestClock
import dev.karmakat.tbmieux.ui.settings.LiveRefreshPreferences
import java.time.Duration
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/** Page d'arrêt (C11) : actualisation seule à l'écran et navigation entre liste et ligne. */
@OptIn(ExperimentalCoroutinesApi::class)
class MapPageViewModelTest {
    @get:Rule
    val main = MainDispatcherRule()

    private val catalog = MapScenario.catalog()
    private val clock = TestClock(MapScenario.now)
    private var calls = 0
    private var latencyMillis = 0L
    private var opened: MapViewModel? = null

    private fun viewModel(seconds: Int) = MapViewModel(
        pickMode = false,
        catalog = catalog,
        directions = DirectionResolver(DepartureSource { _, _ -> error("non") }, catalog, genericLabel = { "Sens $it" }),
        gtfs = MapScenario.gtfs(),
        departures = DepartureSource { stop, _ ->
            if (stop == manege.stopPointRef) calls++
            delay(latencyMillis)
            MapScenario.batch(stop)
        },
        favorites = FakeFavoriteRepository(),
        lastStop = FakeLastStopStore(),
        clock = clock,
        tickMillis = 0,
        schedule = MapScenario.schedule(),
        liveRefresh = object : LiveRefreshPreferences {
            override val seconds = flowOf(seconds)
            override suspend fun setSeconds(seconds: Int) = Unit
        },
    ).also { opened = it }

    /** Fiche fermée à la fin : sans cela la boucle empêche `runTest` de se terminer. */
    private fun pageTest(body: suspend TestScope.() -> Unit) = runTest(main.dispatcher) {
        try {
            body()
        } finally {
            opened?.closeSheet()
            runCurrent()
        }
    }

    private fun TestScope.open(seconds: Int): MapViewModel = viewModel(seconds).also {
        runCurrent()
        it.selectStop(manege.stopPointRef)
        runCurrent()
    }

    /** Horloge et temps virtuel avancent ensemble. */
    private fun TestScope.pass(seconds: Int) = repeat(seconds) {
        clock.advance(Duration.ofSeconds(1))
        advanceTimeBy(1_000)
        runCurrent()
    }

    @Test
    fun `le reglage 15 s relit bien toutes les 15 s apres la fin de la lecture`() = pageTest {
        latencyMillis = 2_000
        open(15)
        pass(50)
        // Lectures lancées à 0, 17 et 34 s.
        assertEquals(3, calls)
    }

    @Test
    fun `boucle arretee en arriere-plan, reprise au retour avec une lecture immediate`() = pageTest {
        val vm = open(15)
        vm.setNearbyForeground(false)
        pass(60)
        assertEquals(1, calls)
        vm.setNearbyForeground(true)
        runCurrent()
        assertEquals(2, calls)
    }

    @Test
    fun `boucle arretee a la fermeture de la page`() = pageTest {
        val vm = open(15)
        vm.closeSheet()
        pass(60)
        assertEquals(1, calls)
    }

    @Test
    fun `actualisation desactivee - aucune boucle, mais relecture au retour au premier plan`() = pageTest {
        val vm = open(0)
        pass(60)
        assertEquals(1, calls)
        vm.setNearbyForeground(false)
        runCurrent()
        vm.setNearbyForeground(true)
        runCurrent()
        assertEquals(2, calls)
    }

    @Test
    fun `liste a plusieurs lignes - toucher un autre quai de la ligne du couple ouvre sa liste, pas la page de ligne`() = pageTest {
        val vm = open(0)
        assertFalse(vm.uiState.value.sheet!!.showsLine)
        vm.selectStop(manege2.stopPointRef)
        runCurrent()
        assertFalse(vm.uiState.value.sheet!!.linePage)
    }

    @Test
    fun `toucher l'arret de la page ouverte ne la rouvre pas`() = pageTest {
        val vm = open(0)
        vm.selectCouple(CoupleKey(l1.lineRef, "0"))
        runCurrent()
        vm.selectStop(manege.stopPointRef)
        runCurrent()
        assertTrue(vm.uiState.value.sheet!!.linePage)
        assertEquals(1, calls)
    }
}
