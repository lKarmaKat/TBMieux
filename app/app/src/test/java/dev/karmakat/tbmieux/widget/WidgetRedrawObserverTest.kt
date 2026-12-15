package dev.karmakat.tbmieux.widget

import dev.karmakat.tbmieux.domain.NewFavorite
import dev.karmakat.tbmieux.testutil.TestClock
import dev.karmakat.tbmieux.testutil.TestWidgetDependencies
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

/** Le widget suit le cache de l'application : favoris et passages (clic ou action utilisateur vers redessin). */
@OptIn(ExperimentalCoroutinesApi::class)
class WidgetRedrawObserverTest {

    private val clock = TestClock()
    private val deps = TestWidgetDependencies(clock = clock)

    private fun newFavorite(stop: String) = NewFavorite(stop, "L1", "0", "Arrêt $stop", "1", "Direction")

    @Test
    fun `suppression d'un favori - le widget est redessine`() = runTest {
        deps.favoriteRepository.add(newFavorite("S1"))
        deps.favoriteRepository.add(newFavorite("S2"))
        WidgetRedrawObserver(deps, debounceMillis = 400).start(backgroundScope)
        advanceTimeBy(1_000); runCurrent()
        val before = deps.widgetUpdater.count

        deps.favoriteRepository.remove(1)
        advanceTimeBy(1_000); runCurrent()
        assertEquals("un redessin après la suppression", before + 1, deps.widgetUpdater.count)
    }

    @Test
    fun `ajout et reordonnancement - redessin`() = runTest {
        deps.favoriteRepository.add(newFavorite("S1"))
        WidgetRedrawObserver(deps, debounceMillis = 400).start(backgroundScope)
        advanceTimeBy(1_000); runCurrent()
        var count = deps.widgetUpdater.count

        deps.favoriteRepository.add(newFavorite("S2"))
        advanceTimeBy(1_000); runCurrent()
        assertEquals(++count, deps.widgetUpdater.count)

        deps.favoriteRepository.reorder(listOf(2, 1))
        advanceTimeBy(1_000); runCurrent()
        assertEquals(++count, deps.widgetUpdater.count)
    }

    @Test
    fun `actualisation des passages par l'application - redessin`() = runTest {
        deps.favoriteRepository.add(newFavorite("S1"))
        WidgetRedrawObserver(deps, debounceMillis = 400).start(backgroundScope)
        advanceTimeBy(1_000); runCurrent()
        val before = deps.widgetUpdater.count

        deps.departureCache.replaceStop("S1", clock.instant(), clock.instant(), emptyList())
        advanceTimeBy(1_000); runCurrent()
        assertEquals(before + 1, deps.widgetUpdater.count)
    }

    @Test
    fun `une rafale d'ecritures donne un seul redessin`() = runTest {
        deps.favoriteRepository.add(newFavorite("S1"))
        WidgetRedrawObserver(deps, debounceMillis = 400).start(backgroundScope)
        advanceTimeBy(1_000); runCurrent()
        val before = deps.widgetUpdater.count

        repeat(5) { deps.departureCache.replaceStop("S1", clock.instant(), clock.instant(), emptyList()); advanceTimeBy(50) }
        advanceTimeBy(1_000); runCurrent()
        assertEquals(before + 1, deps.widgetUpdater.count)
    }

    @Test
    fun `aucun widget pose - aucun redessin`() = runTest {
        deps.live = emptySet()
        deps.favoriteRepository.add(newFavorite("S1"))
        WidgetRedrawObserver(deps, debounceMillis = 400).start(backgroundScope)
        advanceUntilIdle()
        deps.favoriteRepository.remove(1)
        advanceUntilIdle()
        assertEquals(0, deps.widgetUpdater.count)
    }

    @Test
    fun `une panne du redessin ne tue pas l'observation`() = runTest {
        deps.favoriteRepository.add(newFavorite("S1"))
        WidgetRedrawObserver(deps, debounceMillis = 400).start(backgroundScope)
        advanceTimeBy(1_000); runCurrent()
        deps.widgetUpdater.error = IllegalStateException("panne")
        deps.favoriteRepository.add(newFavorite("S2"))
        advanceTimeBy(1_000); runCurrent()
        deps.widgetUpdater.error = null
        val before = deps.widgetUpdater.count
        deps.favoriteRepository.add(newFavorite("S3"))
        advanceTimeBy(1_000); runCurrent()
        assertEquals(before + 1, deps.widgetUpdater.count)
    }
}
