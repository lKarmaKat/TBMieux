package dev.karmakat.tbmieux.widget

import dev.karmakat.tbmieux.domain.WidgetState
import dev.karmakat.tbmieux.testutil.TestWidgetDependencies
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Un widget dessiné avec des données périmées demande une actualisation (rattrape HyperOS qui diffère les tâches). */
class StaleRefreshTest {
    private val deps = TestWidgetDependencies()
    private val fav = WidgetTestData.favorite()

    @Test
    fun `donnee fraiche - aucune demande`() = runTest {
        TbmieuxWidget.requestRefreshIfStale(deps, listOf(WidgetTestData.data(ageSeconds = 30)))
        assertEquals(0, deps.scheduler.count("refreshSoon"))
    }

    @Test
    fun `donnee de plus de 5 min - actualisation non forcee`() = runTest {
        TbmieuxWidget.requestRefreshIfStale(deps, listOf(WidgetTestData.data(ageSeconds = 600)))
        assertEquals(1, deps.scheduler.count("refreshSoon"))
        assertEquals(0, deps.scheduler.count("refreshNow"))
    }

    @Test
    fun `perimee ou non chargee ou indisponible - actualisation`() = runTest {
        TbmieuxWidget.requestRefreshIfStale(deps, listOf(WidgetState.NotLoaded(fav)))
        TbmieuxWidget.requestRefreshIfStale(deps, listOf(WidgetState.Unavailable(fav)))
        TbmieuxWidget.requestRefreshIfStale(deps, listOf(WidgetState.OutOfDate(fav, java.time.LocalTime.of(12, 0))))
        assertEquals(3, deps.scheduler.count("refreshSoon"))
    }

    @Test
    fun `vide ou supprime - aucune demande`() = runTest {
        TbmieuxWidget.requestRefreshIfStale(deps, listOf(WidgetState.Empty, WidgetState.Obsolete(fav)))
        assertEquals(0, deps.scheduler.count("refreshSoon"))
    }

    @Test
    fun `l'actualisation enregistre son diagnostic`() = runTest {
        deps.widgetRefresher.refresh(force = true)
        val run = deps.widgetRefreshState.run
        assertNotNull(run)
        assertEquals(deps.clock.instant(), run!!.at)
        assertTrue(run.forced)
    }

    @Test
    fun `sans widget - aucun diagnostic`() = runTest {
        deps.live = emptySet()
        deps.widgetRefresher.refresh(force = false)
        assertEquals(null, deps.widgetRefreshState.run)
    }
}
