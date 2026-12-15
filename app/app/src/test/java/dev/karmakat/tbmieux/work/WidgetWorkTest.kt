package dev.karmakat.tbmieux.work

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.work.Data
import androidx.work.ListenableWorker
import androidx.work.NetworkType
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.testing.TestListenableWorkerBuilder
import androidx.work.testing.WorkManagerTestInitHelper
import dev.karmakat.tbmieux.domain.Departure
import dev.karmakat.tbmieux.domain.DepartureBatch
import dev.karmakat.tbmieux.domain.NewFavorite
import dev.karmakat.tbmieux.testutil.RecordingWidgetScheduler
import dev.karmakat.tbmieux.testutil.TestClock
import dev.karmakat.tbmieux.testutil.TestWidgetDependencies
import dev.karmakat.tbmieux.testutil.WidgetTestApplication
import dev.karmakat.tbmieux.testutil.awaitUntil
import java.io.IOException
import java.time.Duration
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Planification (WorkManager de test) et workers des widgets. */
@RunWith(RobolectricTestRunner::class)
@Config(application = WidgetTestApplication::class)
class WidgetWorkTest {

    private val context: Context get() = ApplicationProvider.getApplicationContext()
    private val app get() = context as WidgetTestApplication
    private val clock = TestClock()
    private lateinit var workManager: WorkManager
    private lateinit var scheduler: WidgetScheduler

    @Before
    fun setUp() {
        WorkManagerTestInitHelper.initializeTestWorkManager(context)
        workManager = WorkManager.getInstance(context)
        scheduler = WidgetScheduler(workManager)
    }

    private fun infos(name: String): List<WorkInfo> = workManager.getWorkInfosForUniqueWork(name).get()

    private fun active(name: String) = infos(name).filter { !it.state.isFinished }

    // --- Planification -------------------------------------------------------------------------------------------

    @Test
    fun `la periodique est creee au premier widget avec reseau, 15 min et delai initial`() {
        scheduler.ensurePeriodic()
        val info = infos(WidgetScheduler.PERIODIC_NAME).single()
        assertEquals(WorkInfo.State.ENQUEUED, info.state)
        assertEquals(NetworkType.CONNECTED, info.constraints.requiredNetworkType)
        assertEquals(TimeUnit.MINUTES.toMillis(15), info.periodicityInfo!!.repeatIntervalMillis)
        // Pas d'exécution immédiate qui doublerait l'actualisation de la pose.
        assertTrue(info.nextScheduleTimeMillis - System.currentTimeMillis() > TimeUnit.MINUTES.toMillis(14))
    }

    @Test
    fun `la periodique n'est jamais en double`() {
        repeat(3) { scheduler.ensurePeriodic() }
        assertEquals(1, infos(WidgetScheduler.PERIODIC_NAME).size)
        assertEquals(1, active(WidgetScheduler.PERIODIC_NAME).size)
    }

    @Test
    fun `cancelAll au dernier widget annule la periodique, l'automatique et le redessin`() {
        scheduler.ensurePeriodic()
        scheduler.refreshSoon()
        scheduler.scheduleRedraw(Duration.ofMinutes(5))
        scheduler.cancelAll()
        for (name in listOf(WidgetScheduler.PERIODIC_NAME, WidgetScheduler.AUTO_NAME, WidgetScheduler.REDRAW_NAME)) {
            assertTrue("$name encore actif", active(name).isEmpty())
        }
        // Et on peut la recréer ensuite (premier widget suivant).
        scheduler.ensurePeriodic()
        assertEquals(1, active(WidgetScheduler.PERIODIC_NAME).size)
    }

    @Test
    fun `l'actualisation automatique attend le reseau et n'est pas doublee`() {
        scheduler.refreshSoon()
        val first = active(WidgetScheduler.AUTO_NAME).single()
        scheduler.refreshSoon()
        assertEquals(first.id, active(WidgetScheduler.AUTO_NAME).single().id)
        assertEquals(NetworkType.CONNECTED, first.constraints.requiredNetworkType)
    }

    @Test
    fun `un nouveau redessin est ajoute apres le precedent, qui n'est jamais annule en cours d'execution`() {
        scheduler.scheduleRedraw(Duration.ofMinutes(5))
        val first = active(WidgetScheduler.REDRAW_NAME).single().id
        scheduler.scheduleRedraw(Duration.ofMinutes(3))
        val all = infos(WidgetScheduler.REDRAW_NAME)
        assertEquals(2, all.size)
        assertTrue("le premier n'est pas annulé (APPEND_OR_REPLACE)", all.none { it.state == WorkInfo.State.CANCELLED })
        assertTrue(all.any { it.id == first })
        assertNotEquals(first, all.first { it.id != first }.id)
    }

    @Test
    fun `refreshNow lance le worker avec force (travail unique)`() = runBlocking {
        val deps = depsWithFavorite(widgetScheduler = scheduler)
        // Sans force, une 2e actualisation 5 s plus tard serait ignorée (limite de 15 s) ; avec force elle part.
        scheduler.refreshNow()
        awaitUntil("1er worker") { infos(WidgetScheduler.MANUAL_NAME).all { it.state.isFinished } && deps.departureSource.calls.size == 1 }
        clock.advance(Duration.ofSeconds(11))
        scheduler.refreshNow()
        awaitUntil("2e worker : la limite de 15 s est levée par force") { deps.departureSource.calls.size == 2 }
        assertEquals(2, deps.departureSource.calls.size)
        assertEquals(1, infos(WidgetScheduler.MANUAL_NAME).size) // un seul travail unique (le 2e remplace le 1er terminé)
    }

    // --- Worker ----------------------------------------------------------------------------------------------------------

    private fun depsWithFavorite(
        widgetScheduler: dev.karmakat.tbmieux.work.WidgetWorkScheduler = RecordingWidgetScheduler(),
    ): TestWidgetDependencies {
        val deps = TestWidgetDependencies(clock = clock, widgetScheduler = widgetScheduler)
        runBlocking { deps.favoriteRepository.add(NewFavorite("S1", "L1", "0", "Manège", "1", "Direction")) }
        deps.widgetConfig.put(1, listOf(1))
        deps.departureSource.batches["S1"] = DepartureBatch(
            "S1", clock.instant(),
            listOf(Departure("L1", "0", null, "J1", clock.instant().plusSeconds(600), clock.instant().plusSeconds(600))),
        )
        app.deps = deps
        return deps
    }

    private fun worker(force: Boolean = false, attempt: Int = 0) = TestListenableWorkerBuilder<WidgetRefreshWorker>(context)
        .setInputData(Data.Builder().putBoolean(WidgetRefreshWorker.KEY_FORCE, force).build())
        .setRunAttemptCount(attempt)
        .build()

    @Test
    fun `worker - succes, passages ecrits et widgets redessines`() = runBlocking {
        val deps = depsWithFavorite()
        assertEquals(ListenableWorker.Result.success(), worker().doWork())
        assertEquals(listOf("S1"), deps.departureCache.writes)
        assertEquals(1, deps.widgetUpdater.count)
    }

    @Test
    fun `worker - echec reseau - retry avec backoff, abandon a la 3e tentative, jamais de retry pour un force`() = runBlocking {
        val deps = depsWithFavorite()
        deps.departureSource.errors["S1"] = IOException("hors ligne")
        assertEquals(ListenableWorker.Result.retry(), worker(attempt = 0).doWork())
        assertEquals(ListenableWorker.Result.retry(), worker(attempt = 1).doWork())
        assertEquals(ListenableWorker.Result.failure(), worker(attempt = 2).doWork())
        assertEquals(ListenableWorker.Result.failure(), worker(force = true, attempt = 0).doWork())
        // Même en échec : les widgets sont redessinés depuis le cache.
        assertEquals(4, deps.widgetUpdater.count)
    }

    @Test
    fun `worker - les messages seuls en echec ne declenchent pas de nouvel essai`() = runBlocking {
        val deps = depsWithFavorite()
        deps.alertSource.error = IOException("hors ligne")
        assertEquals(ListenableWorker.Result.success(), worker().doWork())
        assertEquals(listOf("S1"), deps.departureCache.writes)
    }

    @Test
    fun `worker - sans widget pose, annule la planification et reussit`() = runBlocking {
        val deps = depsWithFavorite()
        deps.live = emptySet()
        assertEquals(ListenableWorker.Result.success(), worker().doWork())
        assertEquals(1, deps.scheduler.count("cancelAll"))
        assertTrue(deps.departureSource.calls.isEmpty())
    }

    @Test
    fun `worker de redessin - aucun reseau, widgets redessines`() = runBlocking {
        val deps = depsWithFavorite()
        val redraw = TestListenableWorkerBuilder<WidgetRedrawWorker>(context).build()
        assertEquals(ListenableWorker.Result.success(), redraw.doWork())
        assertEquals(1, deps.widgetUpdater.count)
        assertTrue(deps.departureSource.calls.isEmpty())
        assertEquals(0, deps.alertSource.calls)
    }
}
