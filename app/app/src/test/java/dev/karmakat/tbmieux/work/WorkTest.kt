package dev.karmakat.tbmieux.work

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.ListenableWorker
import androidx.work.testing.TestListenableWorkerBuilder
import androidx.work.testing.WorkManagerTestInitHelper
import dev.karmakat.tbmieux.data.api.TbmApiException
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Application de test : fournit un faux rafraîchissement au worker (aucun réseau, aucune planification au démarrage). */
class TestApplication : Application(), ReferentielWorkerDependenciesProvider {
    var behaviour: suspend () -> Unit = {}
    var calls = 0

    override val referentielWorkerDependencies = object : ReferentielWorkerDependencies {
        override val referentielRefresher = ReferentielRefresher {
            calls++
            behaviour()
        }
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(application = TestApplication::class)
class WorkTest {

    private val context: Context get() = ApplicationProvider.getApplicationContext()
    private val app get() = context as TestApplication

    @Before
    fun setUp() {
        WorkManagerTestInitHelper.initializeTestWorkManager(context)
    }

    private fun infos(name: String): List<WorkInfo> =
        WorkManager.getInstance(context).getWorkInfosForUniqueWork(name).get()

    @Test
    fun `deux planifications donnent une seule tache unique et une seule periodique`() {
        val scheduler = ReferentielScheduler(WorkManager.getInstance(context))
        scheduler.schedule(refreshNow = true)
        scheduler.schedule(refreshNow = true)
        assertEquals(1, infos(ReferentielScheduler.INITIAL_NAME).size)
        assertEquals(1, infos(ReferentielScheduler.PERIODIC_NAME).size)
    }

    @Test
    fun `relance manuelle remplace la tache en attente alors qu'une planification normale la conserve`() {
        val scheduler = ReferentielScheduler(WorkManager.getInstance(context))
        scheduler.schedule(refreshNow = true)
        val first = infos(ReferentielScheduler.INITIAL_NAME).single().id
        scheduler.schedule(refreshNow = true)
        assertEquals(first, infos(ReferentielScheduler.INITIAL_NAME).single { !it.state.isFinished }.id)
        scheduler.schedule(refreshNow = true, replaceRunning = true)
        val active = infos(ReferentielScheduler.INITIAL_NAME).single { !it.state.isFinished }
        assertTrue(active.id != first)
    }

    @Test
    fun `sans mise a jour immediate seule la periodique est planifiee`() {
        ReferentielScheduler(WorkManager.getInstance(context)).schedule(refreshNow = false)
        assertEquals(0, infos(ReferentielScheduler.INITIAL_NAME).size)
        val periodic = infos(ReferentielScheduler.PERIODIC_NAME).single()
        assertEquals(WorkInfo.State.ENQUEUED, periodic.state)
        // Délai initial de 7 jours : pas d'exécution immédiate qui doublerait le téléchargement initial.
        val delay = periodic.nextScheduleTimeMillis - System.currentTimeMillis()
        assertTrue(delay > TimeUnit.DAYS.toMillis(6))
    }

    private fun worker(attempt: Int) = TestListenableWorkerBuilder<ReferentielWorker>(context)
        .setRunAttemptCount(attempt)
        .build()

    @Test
    fun `worker - succes`() = runBlocking {
        assertEquals(ListenableWorker.Result.success(), worker(0).doWork())
        assertEquals(1, app.calls)
    }

    @Test
    fun `worker - retry sur erreur reseau avant la 5e tentative`() = runBlocking {
        app.behaviour = { throw TbmApiException("réseau") }
        for (attempt in 0..3) {
            assertEquals("tentative ${attempt + 1}", ListenableWorker.Result.retry(), worker(attempt).doWork())
        }
    }

    @Test
    fun `worker - echec definitif a la 5e tentative`() = runBlocking {
        app.behaviour = { throw TbmApiException("réseau") }
        assertEquals(ListenableWorker.Result.failure(), worker(4).doWork())
    }
}
