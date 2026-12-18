package dev.karmakat.tbmieux.ui.detail

import dev.karmakat.tbmieux.domain.DepartureBatch
import dev.karmakat.tbmieux.domain.NewFavorite
import dev.karmakat.tbmieux.domain.RefreshAlerts
import dev.karmakat.tbmieux.domain.RefreshDepartures
import dev.karmakat.tbmieux.testutil.FakeAlertCache
import dev.karmakat.tbmieux.testutil.FakeAlertSource
import dev.karmakat.tbmieux.testutil.FakeDepartureCache
import dev.karmakat.tbmieux.testutil.FakeDepartureSource
import dev.karmakat.tbmieux.testutil.FakeFavoriteRepository
import dev.karmakat.tbmieux.testutil.FakeLiveRefreshPreferences
import dev.karmakat.tbmieux.testutil.MainDispatcherRule
import dev.karmakat.tbmieux.testutil.TestClock
import java.time.Duration
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test

/** Actualisation automatique du détail d'un favori pendant que l'écran est visible (specs/02, v0.20). */
@OptIn(ExperimentalCoroutinesApi::class)
class FavoriteDetailLiveRefreshTest {
    @get:Rule
    val main = MainDispatcherRule()

    private val clock = TestClock()
    private val repo = FakeFavoriteRepository()
    private val cache = FakeDepartureCache()
    private val source = FakeDepartureSource()
    private val alertCache = FakeAlertCache()
    private val prefs = FakeLiveRefreshPreferences(30)

    private suspend fun viewModel(): FavoriteDetailViewModel {
        repo.add(NewFavorite("S1", "L1", "0", "Arrêt S1", "1", "Direction"))
        source.batches["S1"] = DepartureBatch("S1", responseAt = clock.now, departures = emptyList())
        return FavoriteDetailViewModel(
            repo.current[0].id, repo, cache, RefreshDepartures(source, cache, repo, clock), alertCache,
            RefreshAlerts(FakeAlertSource(), alertCache, clock), clock, liveRefresh = prefs,
        )
    }

    private fun TestScope.advance(duration: Duration) {
        // Pas d'une seconde : l'horloge de test et le temps virtuel avancent ensemble (le plafond de 15 s lit l'horloge).
        repeat(duration.seconds.toInt()) {
            clock.advance(Duration.ofSeconds(1))
            advanceTimeBy(1_000)
            runCurrent()
        }
    }

    @Test
    fun `reglage 30 s - l'arret du favori est actualise a chaque delai, puis plus rien apres la sortie de l'ecran`() = runTest(main.dispatcher) {
        val vm = viewModel()
        try {
            vm.onScreenStarted()
            runCurrent()
            assertEquals(1, source.calls.size) // ouverture (aucune donnée en cache)
            advance(Duration.ofSeconds(30))
            assertEquals(2, source.calls.size)
            advance(Duration.ofSeconds(30))
            assertEquals(3, source.calls.size)
            assertEquals(setOf("S1"), source.calls.map { it.stopPointRef }.toSet())
            vm.onScreenStopped()
            advance(Duration.ofMinutes(5))
            assertEquals(3, source.calls.size)
        } finally {
            vm.onScreenStopped()
        }
    }

    @Test
    fun `reglage 0 - aucune actualisation periodique`() = runTest(main.dispatcher) {
        prefs.setSeconds(0)
        val vm = viewModel()
        try {
            vm.onScreenStarted()
            advance(Duration.ofMinutes(10))
            assertEquals(1, source.calls.size)
        } finally {
            vm.onScreenStopped()
        }
    }

    @Test
    fun `l'actualisation periodique est silencieuse`() = runTest(main.dispatcher) {
        val vm = viewModel()
        try {
            backgroundScope.launch { vm.uiState.collect { } }
            vm.onScreenStarted()
            runCurrent()
            advance(Duration.ofSeconds(1))
            val states = mutableListOf<Boolean>()
            source.beforeAnswer = { states += (vm.uiState.value as FavoriteDetailUiState.Content).refreshing }
            advance(Duration.ofSeconds(30))
            assertEquals(1, states.size)
            assertFalse(states.single())
            vm.onScreenStopped()
        } finally {
            vm.onScreenStopped()
        }
    }

    @Test
    fun `une actualisation deja en cours - le tour est saute`() = runTest(main.dispatcher) {
        source.beforeAnswer = { delay(100_000) }
        val vm = viewModel()
        try {
            vm.onScreenStarted()
            runCurrent()
            assertEquals(1, source.calls.size)
            advance(Duration.ofSeconds(60))
            assertEquals(1, source.calls.size)
            advance(Duration.ofSeconds(60)) // fin de l'appel d'ouverture (100 s) puis tour de 120 s
            assertEquals(2, source.calls.size)
            vm.onScreenStopped()
        } finally {
            vm.onScreenStopped()
        }
    }
}
