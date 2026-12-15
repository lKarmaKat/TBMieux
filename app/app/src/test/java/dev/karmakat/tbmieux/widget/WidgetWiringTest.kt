package dev.karmakat.tbmieux.widget

import android.appwidget.AppWidgetManager
import android.content.Context
import android.content.Intent
import androidx.glance.action.actionParametersOf
import androidx.glance.appwidget.AppWidgetId
import androidx.test.core.app.ApplicationProvider
import androidx.work.WorkManager
import androidx.work.testing.WorkManagerTestInitHelper
import dev.karmakat.tbmieux.MainActivity
import dev.karmakat.tbmieux.domain.Departure
import dev.karmakat.tbmieux.domain.DepartureBatch
import dev.karmakat.tbmieux.domain.NewFavorite
import dev.karmakat.tbmieux.testutil.TestClock
import dev.karmakat.tbmieux.testutil.TestWidgetDependencies
import dev.karmakat.tbmieux.testutil.WidgetTestApplication
import dev.karmakat.tbmieux.testutil.awaitUntil
import dev.karmakat.tbmieux.ui.navigation.AppTarget
import dev.karmakat.tbmieux.work.WidgetScheduler
import java.time.Duration
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * TESTS DE CÂBLAGE : ce qui relie un clic ou un événement système à son effet. Le bouton du widget passe par le vrai callback
 * Glance, le vrai planificateur, le vrai worker (WorkManager de test synchrone) et le faux réseau.
 */
@RunWith(RobolectricTestRunner::class)
@Config(application = WidgetTestApplication::class)
class WidgetWiringTest {

    private val context: Context get() = ApplicationProvider.getApplicationContext()
    private val app get() = context as WidgetTestApplication
    private val clock = TestClock()
    private lateinit var deps: TestWidgetDependencies
    private lateinit var scheduler: WidgetScheduler

    @Before
    fun setUp() {
        WorkManagerTestInitHelper.initializeTestWorkManager(context)
        scheduler = WidgetScheduler(WorkManager.getInstance(context))
        deps = TestWidgetDependencies(clock = clock, widgetScheduler = scheduler)
        runBlocking { deps.favoriteRepository.add(NewFavorite("S1", "L1", "0", "Manège", "1", "Direction")) }
        deps.widgetConfig.put(1, listOf(1))
        deps.departureSource.batches["S1"] = DepartureBatch(
            "S1", clock.instant(),
            listOf(Departure("L1", "0", null, "J1", clock.instant().plusSeconds(600), clock.instant().plusSeconds(600))),
        )
        app.deps = deps
    }

    // --- Bouton d'actualisation ------------------------------------------------------------------------------------

    @Test
    fun `le callback du bouton lance le travail force, redessine et efface l'indicateur a la fin`() = runBlocking {
        RefreshWidgetCallback().onAction(context, AppWidgetId(1), actionParametersOf())
        // Le worker (CoroutineWorker) s'exécute hors du thread de test : on attend sa fin (redessin final + indicateur effacé).
        awaitUntil("worker terminé") { deps.widgetUpdater.count >= 2 && deps.widgetRefreshState.started == null }

        assertEquals("le worker a interrogé l'arrêt du favori", listOf("S1"), deps.departureSource.calls.map { it.stopPointRef })
        assertEquals("une fois pour le chargement, une fois à la fin du travail", 2, deps.widgetUpdater.count)
        assertNull("indicateur effacé par le worker", deps.widgetRefreshState.started)
        assertEquals(1, WorkManager.getInstance(context).getWorkInfosForUniqueWork(WidgetScheduler.MANUAL_NAME).get().size)
    }

    @Test
    fun `l'indicateur est pose avant le travail (un travail rapide ne le laisse pas bloque)`() = runBlocking {
        var startedWhenFetching: java.time.Instant? = null
        deps.departureSource.beforeAnswer = { startedWhenFetching = deps.widgetRefreshState.started }
        WidgetActions.requestRefresh(deps)
        awaitUntil("worker terminé") { deps.widgetUpdater.count >= 2 && deps.widgetRefreshState.started == null }
        assertEquals(clock.instant(), startedWhenFetching)
    }

    @Test
    fun `un appui pendant une actualisation deja signalee est ignore`() = runBlocking {
        deps.widgetRefreshState.started = clock.instant().minusSeconds(10)
        WidgetActions.requestRefresh(deps)
        assertTrue(deps.departureSource.calls.isEmpty())
        assertEquals(0, deps.widgetUpdater.count)
    }

    @Test
    fun `un indicateur perime n'empeche pas une nouvelle actualisation`() = runBlocking {
        deps.widgetRefreshState.started = clock.instant().minus(Duration.ofSeconds(61))
        WidgetActions.requestRefresh(deps)
        awaitUntil("worker terminé") { deps.departureSource.calls.size == 1 && deps.widgetRefreshState.started == null }
        assertEquals(1, deps.departureSource.calls.size)
    }

    @Test
    fun `l'indicateur n'est affiche que 60 s au plus`() {
        val now = clock.instant()
        assertFalse(isRefreshIndicatorShown(null, now))
        assertTrue(isRefreshIndicatorShown(now, now))
        assertTrue(isRefreshIndicatorShown(now.minusSeconds(59), now))
        assertFalse(isRefreshIndicatorShown(now.minusSeconds(60), now))
        assertFalse("horloge reculée", isRefreshIndicatorShown(now.plusSeconds(5), now))
    }

    // --- Intents du clic -----------------------------------------------------------------------------------------------

    @Test
    fun `le clic ouvre MainActivity sur le favori demande`() {
        val intent = WidgetIntents.openFavorite(context, 42)
        assertEquals(MainActivity::class.java.name, intent.component!!.className)
        assertEquals(WidgetIntents.ACTION_OPEN_FAVORITE, intent.action)
        assertEquals(42L, intent.getLongExtra(WidgetIntents.EXTRA_FAVORITE_ID, -1))
        assertEquals(42L, WidgetIntents.favoriteIdOf(intent))
        assertEquals(AppTarget.OpenFavorite(42), AppTarget.from(intent))
    }

    @Test
    fun `deux favoris donnent deux intents distincts (PendingIntent jamais confondus)`() {
        val a = WidgetIntents.openFavorite(context, 1)
        val b = WidgetIntents.openFavorite(context, 2)
        assertFalse(a.filterEquals(b))
        assertTrue(a.filterEquals(WidgetIntents.openFavorite(context, 1)))
    }

    @Test
    fun `lecture de l'intent - lancement normal ou intent invalide n'ouvre rien`() {
        assertNull(WidgetIntents.favoriteIdOf(null))
        assertNull(AppTarget.from(Intent(Intent.ACTION_MAIN)))
        assertNull(WidgetIntents.favoriteIdOf(Intent(WidgetIntents.ACTION_OPEN_FAVORITE)))
        assertNull(WidgetIntents.favoriteIdOf(Intent(WidgetIntents.ACTION_OPEN_FAVORITE).putExtra(WidgetIntents.EXTRA_FAVORITE_ID, 0L)))
        assertNull(WidgetIntents.favoriteIdOf(Intent(WidgetIntents.ACTION_OPEN_FAVORITE).putExtra(WidgetIntents.EXTRA_FAVORITE_ID, -5L)))
        // Un extra sans l'action attendue (intent extérieur) est ignoré.
        assertNull(WidgetIntents.favoriteIdOf(Intent(Intent.ACTION_VIEW).putExtra(WidgetIntents.EXTRA_FAVORITE_ID, 3L)))
    }

    @Test
    fun `intent de configuration - widget cible, contrat du lanceur`() {
        val intent = WidgetIntents.configure(context, 12)
        assertEquals(dev.karmakat.tbmieux.widget.WidgetConfigActivity::class.java.name, intent.component!!.className)
        assertEquals(AppWidgetManager.ACTION_APPWIDGET_CONFIGURE, intent.action)
        assertEquals(12, intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, -1))
        assertFalse(intent.filterEquals(WidgetIntents.configure(context, 13)))
    }

    @Test
    fun `l'ajout de favori depuis la configuration ouvre E2`() {
        assertEquals(AppTarget.AddFavorite, AppTarget.from(WidgetIntents.addFavorite(context)))
    }

    // --- Cycle de vie du récepteur ----------------------------------------------------------------------------------------

    private fun workActive(name: String) =
        WorkManager.getInstance(context).getWorkInfosForUniqueWork(name).get().count { !it.state.isFinished }

    @Test
    fun `premier widget - la periodique est planifiee une seule fois`() {
        val receiver = TbmieuxWidgetReceiver()
        receiver.onEnabled(context)
        receiver.onEnabled(context)
        assertEquals(1, workActive(WidgetScheduler.PERIODIC_NAME))
    }

    @Test
    fun `dernier widget retire - tout est annule et l'indicateur efface`() {
        val receiver = TbmieuxWidgetReceiver()
        receiver.onEnabled(context)
        scheduler.refreshSoon()
        deps.widgetRefreshState.started = clock.instant()
        deps.live = emptySet()
        receiver.onDisabled(context)
        runBlocking { TbmieuxWidgetReceiver.lastJob!!.join() }
        assertEquals(0, workActive(WidgetScheduler.PERIODIC_NAME))
        assertEquals(0, workActive(WidgetScheduler.AUTO_NAME))
        assertNull(deps.widgetRefreshState.started)
    }

    @Test
    fun `onDisabled alors qu'un widget a ete repose entre-temps - rien n'est annule`() {
        val receiver = TbmieuxWidgetReceiver()
        receiver.onEnabled(context)
        deps.widgetRefreshState.started = clock.instant()
        deps.live = setOf(5) // reposé avant le traitement asynchrone
        receiver.onDisabled(context)
        runBlocking { TbmieuxWidgetReceiver.lastJob!!.join() }
        assertEquals(1, workActive(WidgetScheduler.PERIODIC_NAME))
        assertEquals(clock.instant(), deps.widgetRefreshState.started)
    }

    @Test
    fun `annulation pendant le lancement du bouton - l'indicateur est quand meme efface et l'annulation relancee`() = runBlocking {
        val cancelling = object : dev.karmakat.tbmieux.work.WidgetWorkScheduler by dev.karmakat.tbmieux.testutil.RecordingWidgetScheduler() {
            lateinit var job: kotlinx.coroutines.Job
            override fun refreshNow() {
                job.cancel()
                throw kotlinx.coroutines.CancellationException("annulé")
            }
        }
        val local = TestWidgetDependencies(clock = clock, widgetScheduler = cancelling)
        var thrown: Throwable? = null
        // Course corrigée : la coroutine ne démarre qu'une fois `cancelling.job` renseigné (sinon, sur Default, elle pouvait lire la
        // propriété lateinit avant son affectation et lever UninitializedPropertyAccessException au lieu d'être annulée).
        val job = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.Default).launch(start = kotlinx.coroutines.CoroutineStart.LAZY) {
            try {
                WidgetActions.requestRefresh(local)
            } catch (e: kotlinx.coroutines.CancellationException) {
                thrown = e
                throw e
            }
        }
        cancelling.job = job
        job.start()
        job.join()
        assertTrue("l'annulation n'est pas avalée", thrown is kotlinx.coroutines.CancellationException)
        assertNull("indicateur effacé malgré l'annulation", local.widgetRefreshState.started)
    }

    @Test
    fun `widget supprime - sa configuration disparait, celle des autres reste`() {
        deps.widgetConfig.put(2, listOf(1))
        TbmieuxWidgetReceiver().onDeleted(context, intArrayOf(1))
        runBlocking { TbmieuxWidgetReceiver.lastJob!!.join() }
        assertEquals(mapOf(2 to listOf(1L)), deps.widgetConfig.current)
    }

    @Test
    fun `onUpdate - periodique assuree et actualisation automatique demandee`() {
        val receiver = TbmieuxWidgetReceiver()
        receiver.onUpdate(context, AppWidgetManager.getInstance(context), intArrayOf(1))
        runBlocking { TbmieuxWidgetReceiver.lastJob!!.join() }
        assertEquals(1, workActive(WidgetScheduler.PERIODIC_NAME))
        assertEquals("actualisation en attente du réseau", 1, workActive(WidgetScheduler.AUTO_NAME))
        assertTrue("redessin depuis le cache par redraw()", deps.widgetUpdater.count >= 1)
        receiver.onUpdate(context, AppWidgetManager.getInstance(context), intArrayOf(1))
        runBlocking { TbmieuxWidgetReceiver.lastJob!!.join() }
        assertEquals("jamais empilées", 1, workActive(WidgetScheduler.AUTO_NAME))
        assertEquals(1, workActive(WidgetScheduler.PERIODIC_NAME))
    }

    @Test
    fun `le recepteur est declare dans le manifeste avec le fournisseur de widget`() {
        val info = context.packageManager.getReceiverInfo(
            android.content.ComponentName(context, TbmieuxWidgetReceiver::class.java),
            android.content.pm.PackageManager.GET_META_DATA,
        )
        assertFalse("le récepteur n'est pas joignable par les autres applications", info.exported)
        assertNotNull(info.metaData?.get("android.appwidget.provider"))
    }
}
