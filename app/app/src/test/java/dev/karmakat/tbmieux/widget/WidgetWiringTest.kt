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
    fun `l'appui sur le bouton actualise directement les arrets du widget, redessine et efface l'indicateur`() = runBlocking {
        WidgetActions.onRefreshTapped(deps)

        assertEquals("l'arrêt du widget est interrogé, sans passer par WorkManager", listOf("S1"), deps.departureSource.calls.map { it.stopPointRef })
        assertEquals("une fois pour l'indicateur, une fois à la fin", 2, deps.widgetUpdater.count)
        assertNull("indicateur effacé", deps.widgetRefreshState.started)
        assertTrue(deps.widgetRefreshState.run!!.forced)
        assertTrue(deps.widgetRefreshState.run!!.succeeded)
        assertEquals("aucun travail WorkManager pour le bouton", 0, WorkManager.getInstance(context).getWorkInfosForUniqueWork(WidgetScheduler.MANUAL_NAME).get().size)
    }

    @Test
    fun `l'appui est consigne dans le diagnostic - recu puis lance, ou ignore si une actualisation est deja signalee`() = runBlocking {
        deps.widgetRefreshState.beforeClickOutcome = { assertEquals(WidgetClickOutcome.RECEIVED, deps.widgetRefreshState.click!!.outcome) }
        WidgetActions.onRefreshTapped(deps)
        assertEquals(WidgetClickInfo(clock.instant(), WidgetClickOutcome.STARTED), deps.widgetRefreshState.click)

        deps.widgetRefreshState.started = clock.instant()
        WidgetActions.onRefreshTapped(deps)
        assertEquals(WidgetClickOutcome.IGNORED_BUSY, deps.widgetRefreshState.click!!.outcome)
    }

    @Test
    fun `le bouton lance l'activite relais qui actualise (cablage clic vers effet)`() {
        val intent = WidgetActions.refresh(context)
        assertEquals(WidgetRefreshActivity::class.java.name, intent.component!!.className)
        val activity = org.robolectric.Robolectric.buildActivity(WidgetRefreshActivity::class.java, intent).create()
        runBlocking { activity.get().job!!.join() }
        assertEquals(listOf("S1"), deps.departureSource.calls.map { it.stopPointRef })
        assertEquals(WidgetClickOutcome.STARTED, deps.widgetRefreshState.click!!.outcome)
        assertTrue("l'activité relais se ferme", activity.get().isFinishing)
        val info = context.packageManager.getActivityInfo(intent.component!!, 0)
        assertFalse("non exportée", info.exported)
    }

    @Test
    fun `appui pendant une actualisation signalee - renvoie faux, aucune requete, rien relance`() = runBlocking {
        deps.widgetRefreshState.started = clock.instant()
        assertFalse(WidgetActions.onRefreshTapped(deps))
        assertTrue("aucune requête", deps.departureSource.calls.isEmpty())
        assertEquals("aucun redessin", 0, deps.widgetUpdater.count)
        assertEquals("l'indicateur reste tel quel", clock.instant(), deps.widgetRefreshState.started)
    }

    @Test
    fun `appui sans actualisation en cours - renvoie vrai`() = runBlocking {
        assertTrue(WidgetActions.onRefreshTapped(deps))
    }

    @Test
    fun `le toucher pendant une actualisation en cours affiche le toast, et pas quand elle est lancee`() {
        val intent = WidgetActions.refresh(context)
        val launched = org.robolectric.Robolectric.buildActivity(WidgetRefreshActivity::class.java, intent).create()
        runBlocking { launched.get().job!!.join() }
        assertNull("aucun toast quand l'actualisation est lancée", org.robolectric.shadows.ShadowToast.getLatestToast())

        deps.widgetRefreshState.started = clock.instant()
        deps.departureSource.calls.clear()
        val ignored = org.robolectric.Robolectric.buildActivity(WidgetRefreshActivity::class.java, intent).create()
        runBlocking { ignored.get().job!!.join() }
        assertEquals("Actualisation déjà en cours", org.robolectric.shadows.ShadowToast.getTextOfLatestToast())
        assertTrue("aucune requête", deps.departureSource.calls.isEmpty())
        assertTrue(ignored.get().isFinishing)
    }

    @Test
    fun `le bouton n'interroge que les arrets affiches par les widgets, pas tous les favoris`() = runBlocking {
        deps.favoriteRepository.add(NewFavorite("S2", "L2", "0", "Autre", "2", "Direction"))
        WidgetActions.onRefreshTapped(deps)
        assertEquals(listOf("S1"), deps.departureSource.calls.map { it.stopPointRef })
    }

    @Test
    fun `l'indicateur est pose avant le travail (un travail rapide ne le laisse pas bloque)`() = runBlocking {
        var startedWhenFetching: java.time.Instant? = null
        deps.departureSource.beforeAnswer = { startedWhenFetching = deps.widgetRefreshState.started }
        WidgetActions.requestRefresh(deps)
        assertEquals(clock.instant(), startedWhenFetching)
        assertNull(deps.widgetRefreshState.started)
    }

    @Test
    fun `un serveur muet ne fait pas tourner l'indicateur - delai depasse, indicateur efface, echec affiche`() = runBlocking {
        val slow = TestWidgetDependencies(clock = clock, widgetScheduler = scheduler, forcedBudget = Duration.ofMillis(300))
        slow.favoriteRepository.add(NewFavorite("S1", "L1", "0", "Manège", "1", "Direction"))
        slow.widgetConfig.put(1, listOf(1))
        slow.departureSource.beforeAnswer = { kotlinx.coroutines.awaitCancellation() }
        app.deps = slow
        val t0 = System.nanoTime()
        WidgetActions.requestRefresh(slow)
        assertTrue("rend la main au délai, pas au timeout réseau", (System.nanoTime() - t0) < 5_000_000_000L)
        assertNull("indicateur effacé", slow.widgetRefreshState.started)
        val run = slow.widgetRefreshState.run!!
        assertTrue(run.forced)
        assertFalse("échec enregistré", run.succeeded)
        assertTrue("échec visible sur le widget", lastForcedRefreshFailed(slow))
        assertTrue("redessiné à la fin", slow.widgetUpdater.count >= 2)
    }

    @Test
    fun `l'echec du bouton est affiche dans la zone maj puis disparait`() = runBlocking {
        deps.widgetRefreshState.run = WidgetRunInfo(clock.instant(), forced = true, succeeded = false)
        assertTrue(lastForcedRefreshFailed(deps))
        clock.advance(Duration.ofMinutes(3))
        assertFalse(lastForcedRefreshFailed(deps))
        deps.widgetRefreshState.run = WidgetRunInfo(clock.instant(), forced = false, succeeded = false)
        assertFalse("un échec automatique n'est pas signalé", lastForcedRefreshFailed(deps))

        val factory = WidgetUiModelFactory(context.resources)
        val states = listOf(WidgetTestData.data(ageSeconds = 30))
        val failed = factory.createModels(1, states, refreshing = false, refreshFailed = true)
        assertEquals(context.getString(dev.karmakat.tbmieux.R.string.widget_refresh_failed), failed.compact.updatedText)
        assertEquals(context.getString(dev.karmakat.tbmieux.R.string.widget_refresh_failed), failed.list.updatedText)
        assertTrue(failed.compact.updatedRequired)
        val spinning = factory.createModels(1, states, refreshing = true, refreshFailed = true)
        assertFalse("pendant une actualisation, pas de message d'échec", spinning.compact.updatedText == failed.compact.updatedText)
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
        deps.widgetRefreshState.started = clock.instant().minus(Duration.ofSeconds(21))
        WidgetActions.requestRefresh(deps)
        assertEquals(1, deps.departureSource.calls.size)
        assertNull(deps.widgetRefreshState.started)
    }

    @Test
    fun `l'indicateur n'est affiche que 20 s au plus`() {
        val now = clock.instant()
        assertFalse(isRefreshIndicatorShown(null, now))
        assertTrue(isRefreshIndicatorShown(now, now))
        assertTrue(isRefreshIndicatorShown(now.minusSeconds(19), now))
        assertFalse(isRefreshIndicatorShown(now.minusSeconds(20), now))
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
    fun `annulation pendant l'actualisation du bouton - l'indicateur est quand meme efface et l'annulation relancee`() = runBlocking {
        val inFetch = kotlinx.coroutines.CompletableDeferred<Unit>()
        deps.departureSource.beforeAnswer = {
            inFetch.complete(Unit)
            kotlinx.coroutines.awaitCancellation()
        }
        var thrown: Throwable? = null
        val job = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.Default).launch {
            try {
                WidgetActions.requestRefresh(deps)
            } catch (e: kotlinx.coroutines.CancellationException) {
                thrown = e
                throw e
            }
        }
        inFetch.await()
        assertNotNull("indicateur posé pendant la requête", deps.widgetRefreshState.started)
        job.cancel()
        job.join()
        assertTrue("l'annulation n'est pas avalée", thrown is kotlinx.coroutines.CancellationException)
        assertNull("indicateur effacé malgré l'annulation", deps.widgetRefreshState.started)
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
