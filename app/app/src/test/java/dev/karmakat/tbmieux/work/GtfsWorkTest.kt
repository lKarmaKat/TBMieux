package dev.karmakat.tbmieux.work

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.work.ListenableWorker
import androidx.work.NetworkType
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.testing.TestListenableWorkerBuilder
import androidx.work.testing.WorkManagerTestInitHelper
import dev.karmakat.tbmieux.data.gtfs.GtfsFormatException
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

class GtfsTestApplication : Application(), GtfsWorkerDependenciesProvider {
    var behaviour: suspend () -> Unit = {}
    var calls = 0

    override val gtfsWorkerDependencies = object : GtfsWorkerDependencies {
        override val gtfsRefresher = GtfsRefresher {
            calls++
            behaviour()
        }
    }
}

/** Planification et worker du GTFS (faux rafraîchissement : aucun réseau). */
@RunWith(RobolectricTestRunner::class)
@Config(application = GtfsTestApplication::class)
class GtfsWorkTest {

    private val context: Context get() = ApplicationProvider.getApplicationContext()
    private val app get() = context as GtfsTestApplication

    @Before
    fun setUp() {
        WorkManagerTestInitHelper.initializeTestWorkManager(context)
    }

    private fun infos(name: String): List<WorkInfo> = WorkManager.getInstance(context).getWorkInfosForUniqueWork(name).get()

    private fun worker(attempt: Int) = TestListenableWorkerBuilder<GtfsWorker>(context).setRunAttemptCount(attempt).build()

    @Test
    fun `deux planifications donnent une seule tache unique et une seule periodique d'un jour`() {
        val scheduler = GtfsScheduler(WorkManager.getInstance(context))
        scheduler.schedule(refreshNow = true)
        scheduler.schedule(refreshNow = true)
        assertEquals(1, infos(GtfsScheduler.INITIAL_NAME).size)
        val periodic = infos(GtfsScheduler.PERIODIC_NAME).single()
        assertEquals(WorkInfo.State.ENQUEUED, periodic.state)
        val delay = periodic.nextScheduleTimeMillis - System.currentTimeMillis()
        assertTrue("première exécution périodique dans environ un jour", delay in TimeUnit.HOURS.toMillis(23)..TimeUnit.HOURS.toMillis(25))
    }

    @Test
    fun `sans besoin immediat seule la periodique est planifiee, avec reseau et batterie non faible`() {
        GtfsScheduler(WorkManager.getInstance(context)).schedule(refreshNow = false)
        assertEquals(0, infos(GtfsScheduler.INITIAL_NAME).size)
        val info = infos(GtfsScheduler.PERIODIC_NAME).single()
        assertEquals(NetworkType.CONNECTED, info.constraints.requiredNetworkType)
        assertTrue(info.constraints.requiresBatteryNotLow())
    }

    @Test
    fun `worker - succes`() = runBlocking {
        assertEquals(ListenableWorker.Result.success(), worker(0).doWork())
        assertEquals(1, app.calls)
    }

    @Test
    fun `worker - erreur reseau - nouvel essai puis abandon a la 4e tentative`() = runBlocking {
        app.behaviour = { throw IOException("réseau") }
        for (attempt in 0..2) assertEquals(ListenableWorker.Result.retry(), worker(attempt).doWork())
        assertEquals(ListenableWorker.Result.failure(), worker(3).doWork())
    }

    @Test
    fun `worker - archive invalide - echec immediat sans nouvel essai`() = runBlocking {
        app.behaviour = { throw GtfsFormatException("invalide") }
        assertEquals(ListenableWorker.Result.failure(), worker(0).doWork())
        assertEquals(1, app.calls)
    }

    @Test
    fun `worker - erreur SQLite - journal, nouvel essai puis echec propre sans exception`() = runBlocking {
        app.behaviour = { throw android.database.sqlite.SQLiteFullException("disque plein") }
        for (attempt in 0..2) assertEquals(ListenableWorker.Result.retry(), worker(attempt).doWork())
        assertEquals(ListenableWorker.Result.failure(), worker(3).doWork())
    }
}
