package dev.karmakat.tbmieux.ui.favorites

import dev.karmakat.tbmieux.domain.DepartureBatch
import dev.karmakat.tbmieux.domain.NewFavorite
import dev.karmakat.tbmieux.domain.RefreshAlerts
import dev.karmakat.tbmieux.domain.RefreshDepartures
import dev.karmakat.tbmieux.domain.ReferentielInfoSource
import dev.karmakat.tbmieux.testutil.FakeAlertCache
import dev.karmakat.tbmieux.testutil.FakeAlertSource
import dev.karmakat.tbmieux.testutil.FakeDepartureCache
import dev.karmakat.tbmieux.testutil.FakeDepartureSource
import dev.karmakat.tbmieux.testutil.FakeFavoriteRepository
import dev.karmakat.tbmieux.testutil.FakeLiveRefreshPreferences
import dev.karmakat.tbmieux.testutil.MainDispatcherRule
import dev.karmakat.tbmieux.testutil.TestClock
import java.time.Duration
import java.time.Instant
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test

/** Actualisation automatique de la liste des favoris pendant que l'écran est visible (specs/02, v0.20). */
@OptIn(ExperimentalCoroutinesApi::class)
class FavoritesLiveRefreshTest {
    @get:Rule
    val main = MainDispatcherRule()

    private class FakeReferentiel : ReferentielInfoSource {
        override val lineCount = MutableStateFlow(1)
        override val stopPointCount = MutableStateFlow(1)
        override val lastUpdated = MutableStateFlow<Instant?>(null)
    }

    private val clock = TestClock()
    private val repo = FakeFavoriteRepository()
    private val cache = FakeDepartureCache()
    private val source = FakeDepartureSource()
    private val alertCache = FakeAlertCache()
    private val prefs = FakeLiveRefreshPreferences(30)

    private fun viewModel() = FavoritesViewModel(
        repo, FakeReferentiel(), cache, RefreshDepartures(source, cache, repo, clock),
        alertCache, RefreshAlerts(FakeAlertSource(), alertCache, clock), clock, liveRefresh = prefs,
    )

    private suspend fun addFavorite() {
        repo.add(NewFavorite("S1", "L1", "0", "Arrêt S1", "1", "Direction"))
        source.batches["S1"] = DepartureBatch("S1", responseAt = clock.now, departures = emptyList())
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
    fun `reglage 30 s - une actualisation par delai, puis plus rien apres la sortie de l'ecran`() = runTest(main.dispatcher) {
        addFavorite()
        val vm = viewModel()
        try {
            vm.onScreenStarted()
            runCurrent()
            assertEquals(1, source.calls.size) // ouverture
            advance(Duration.ofSeconds(29))
            assertEquals(1, source.calls.size)
            advance(Duration.ofSeconds(1))
            assertEquals(2, source.calls.size)
            advance(Duration.ofSeconds(30))
            assertEquals(3, source.calls.size)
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
        addFavorite()
        val vm = viewModel()
        try {
            vm.onScreenStarted()
            advance(Duration.ofMinutes(10))
            assertEquals(1, source.calls.size) // seulement l'actualisation d'ouverture
        } finally {
            vm.onScreenStopped()
        }
    }

    @Test
    fun `l'actualisation periodique est silencieuse (pas d'indicateur de chargement)`() = runTest(main.dispatcher) {
        addFavorite()
        val vm = viewModel()
        try {
            backgroundScope.launch { vm.uiState.collect { } }
            vm.onScreenStarted()
            runCurrent()
            advance(Duration.ofSeconds(1)) // l'indicateur de l'ouverture est retombé
            val refreshingDuringCall = mutableListOf<Boolean>()
            source.beforeAnswer = { refreshingDuringCall += vm.uiState.value.refreshing }
            advance(Duration.ofSeconds(30))
            assertEquals(1, refreshingDuringCall.size)
            assertFalse(refreshingDuringCall.single())
            vm.onScreenStopped()
        } finally {
            vm.onScreenStopped()
        }
    }

    @Test
    fun `une actualisation deja en cours - le tour est saute`() = runTest(main.dispatcher) {
        addFavorite()
        source.beforeAnswer = { delay(100_000) }
        val vm = viewModel()
        try {
            vm.onScreenStarted()
            runCurrent()
            assertEquals(1, source.calls.size)
            advance(Duration.ofSeconds(60)) // deux tours tombent pendant l'appel d'ouverture
            assertEquals(1, source.calls.size)
            advance(Duration.ofSeconds(45)) // l'appel d'ouverture est fini (100 s) ; tour de 120 s pas encore
            advance(Duration.ofSeconds(15))
            assertEquals(2, source.calls.size)
            vm.onScreenStopped()
        } finally {
            vm.onScreenStopped()
        }
    }
}
