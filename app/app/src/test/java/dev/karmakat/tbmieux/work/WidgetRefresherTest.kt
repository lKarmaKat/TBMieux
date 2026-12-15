package dev.karmakat.tbmieux.work

import dev.karmakat.tbmieux.data.api.TbmApiException
import dev.karmakat.tbmieux.domain.Alert
import dev.karmakat.tbmieux.domain.AlertBatch
import dev.karmakat.tbmieux.domain.AlertChannel
import dev.karmakat.tbmieux.domain.AlertFetchException
import dev.karmakat.tbmieux.domain.AlertRefreshResult
import dev.karmakat.tbmieux.domain.Departure
import dev.karmakat.tbmieux.domain.DepartureBatch
import dev.karmakat.tbmieux.domain.DepartureFetchException
import dev.karmakat.tbmieux.domain.NewFavorite
import dev.karmakat.tbmieux.domain.RefreshFailure
import dev.karmakat.tbmieux.testutil.TestClock
import dev.karmakat.tbmieux.testutil.TestWidgetDependencies
import java.io.IOException
import java.time.Duration
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** Actualisation des widgets : sources indépendantes, cache conservé, mise à jour toujours demandée, plafonds. */
class WidgetRefresherTest {

    private val clock = TestClock()
    private lateinit var deps: TestWidgetDependencies

    private fun newFavorite(stop: String, line: String) = NewFavorite(stop, line, "0", "Arrêt $stop", line.removePrefix("L"), "Direction")

    @Before
    fun setUp() = runBlocking {
        deps = TestWidgetDependencies(clock = clock)
        deps.favoriteRepository.add(newFavorite("S1", "L1")) // id 1 : affiché par le widget 1
        deps.favoriteRepository.add(newFavorite("S2", "L2")) // id 2 : dans aucun widget
        deps.widgetConfig.put(1, listOf(1))
        deps.departureSource.batches["S1"] = batch("S1", "L1", inMinutes = 10)
        deps.departureSource.batches["S2"] = batch("S2", "L2", inMinutes = 7)
        deps.widgetRefreshState.markStarted(clock.instant())
    }

    private fun batch(stop: String, line: String, inMinutes: Long) = DepartureBatch(
        stop, clock.instant(),
        listOf(Departure(line, "0", null, "J$stop", clock.instant().plus(Duration.ofMinutes(inMinutes)), clock.instant().plus(Duration.ofMinutes(inMinutes)))),
    )

    private fun alert() = Alert("m1", 1, AlertChannel.Perturbation, "L1", "court", "long", null)

    @Test
    fun `n'interroge que les arrets des favoris des widgets, puis redessine et efface l'indicateur`() = runBlocking {
        deps.alertSource.batch = AlertBatch(clock.instant(), listOf(alert()))
        val outcome = deps.widgetRefresher.refresh(force = false)

        assertEquals(listOf("S1"), deps.departureSource.calls.map { it.stopPointRef })
        assertEquals(setOf("S1"), outcome.departures!!.succeeded)
        assertEquals(1, deps.alertSource.calls)
        assertTrue(outcome.alerts is AlertRefreshResult.Refreshed)
        assertFalse(outcome.shouldRetry)
        assertEquals(1, deps.widgetUpdater.count)
        assertNull(deps.widgetRefreshState.started)
        // Le cache est écrit pour l'arrêt du widget.
        assertEquals(listOf("S1"), deps.departureCache.writes)
    }

    @Test
    fun `plusieurs widgets sur le meme arret - une seule requete`() = runBlocking {
        deps.widgetConfig.put(2, listOf(1))
        deps.live = setOf(1, 2)
        deps.widgetRefresher.refresh(force = false)
        assertEquals(1, deps.departureSource.calls.size)
    }

    @Test
    fun `echec des passages - les messages sont quand meme recuperes et le widget redessine`() = runBlocking {
        deps.departureSource.errors["S1"] = IOException("hors ligne")
        deps.alertSource.batch = AlertBatch(clock.instant(), listOf(alert()))
        val outcome = deps.widgetRefresher.refresh(force = false)

        assertTrue(outcome.shouldRetry)
        assertEquals(mapOf("S1" to RefreshFailure.Network), outcome.departures!!.failed)
        assertTrue(outcome.alerts is AlertRefreshResult.Refreshed)
        assertEquals(1, deps.alertCache.current.alerts.size)
        assertEquals(1, deps.widgetUpdater.count)
        assertNull(deps.widgetRefreshState.started)
    }

    @Test
    fun `echec complet des passages - un widget sans cache passe a Donnees indisponibles, un succes l'efface`() = runBlocking {
        deps.departureSource.errors["S1"] = IOException("hors ligne")
        deps.widgetRefresher.refresh(force = false)
        assertTrue(deps.widgetRefreshState.failed)
        val unavailable = dev.karmakat.tbmieux.widget.WidgetStateLoader(deps).loadCompact(1)
        assertTrue(unavailable is dev.karmakat.tbmieux.domain.WidgetState.Unavailable)

        deps.departureSource.errors.clear()
        clock.advance(Duration.ofSeconds(30))
        deps.widgetRefresher.refresh(force = false)
        assertFalse(deps.widgetRefreshState.failed)
        val ok = dev.karmakat.tbmieux.widget.WidgetStateLoader(deps).loadCompact(1)
        assertTrue(ok is dev.karmakat.tbmieux.domain.WidgetState.Data)
    }

    @Test
    fun `un favori obsolete d'un widget n'est jamais interroge et s'affiche Obsolete`() = runBlocking {
        deps.favoriteRepository.setObsolete(1)
        val outcome = deps.widgetRefresher.refresh(force = false)
        assertTrue(deps.departureSource.calls.isEmpty())
        assertTrue(outcome.departures == null || outcome.departures!!.isEmpty)
        val state = dev.karmakat.tbmieux.widget.WidgetStateLoader(deps).loadCompact(1)
        assertTrue(state is dev.karmakat.tbmieux.domain.WidgetState.Obsolete)
    }

    @Test
    fun `echec des messages - les passages sont ecrits et aucun nouvel essai n'est demande`() = runBlocking {
        deps.alertSource.error = AlertFetchException(RefreshFailure.Server, "500")
        val outcome = deps.widgetRefresher.refresh(force = false)

        assertTrue(outcome.alerts is AlertRefreshResult.Failed)
        assertFalse(outcome.shouldRetry)
        assertEquals(listOf("S1"), deps.departureCache.writes)
        assertEquals(1, deps.widgetUpdater.count)
    }

    @Test
    fun `un cache existant survit a un echec complet`() = runBlocking {
        deps.widgetRefresher.refresh(force = false)
        val before = deps.departureCache.current.getValue("S1")
        clock.advance(Duration.ofMinutes(20))
        deps.departureSource.errors["S1"] = DepartureFetchException(RefreshFailure.Server, "invalide")
        deps.alertSource.error = IOException("hors ligne")
        val outcome = deps.widgetRefresher.refresh(force = false)
        assertTrue(outcome.shouldRetry)
        // Les dates d'actualisation de l'arrêt ne bougent pas (les passages échus seuls sont purgés, comme dans l'application).
        val after = deps.departureCache.current.getValue("S1")
        assertEquals(before.fetchedAt, after.fetchedAt)
        assertEquals(before.responseAt, after.responseAt)
        assertTrue(deps.alertCache.current.alerts.isEmpty())
        assertEquals(2, deps.widgetUpdater.count)
    }

    @Test
    fun `aucun widget pose - planification annulee, aucun appel reseau`() = runBlocking {
        deps.live = emptySet()
        val outcome = deps.widgetRefresher.refresh(force = true)
        assertTrue(outcome.noWidgets)
        assertTrue(deps.departureSource.calls.isEmpty())
        assertEquals(0, deps.alertSource.calls)
        assertEquals(1, deps.scheduler.count("cancelAll"))
        // La configuration n'est pas purgée sur une liste de widgets vide (peut être transitoire).
        assertTrue(deps.widgetConfig.purges.isEmpty())
        assertEquals(mapOf(1 to listOf(1L)), deps.widgetConfig.current)
    }

    @Test
    fun `le nettoyage paresseux retire les widgets disparus et les favoris supprimes`() = runBlocking {
        deps.widgetConfig.put(9, listOf(1)) // widget 9 retiré du système
        deps.widgetConfig.put(1, listOf(1, 77)) // favori 77 supprimé pour de bon
        deps.widgetRefresher.refresh(force = false)
        assertEquals(mapOf(1 to listOf(1L)), deps.widgetConfig.current)
        assertEquals(listOf(setOf(1)), deps.widgetConfig.purges.map { it.toSet() })
    }

    @Test
    fun `un widget sans favori configure ne declenche aucune requete de passages mais les messages sont actualises`() = runBlocking {
        deps.widgetConfig.put(1, emptyList())
        val outcome = deps.widgetRefresher.refresh(force = false)
        assertNull(outcome.departures)
        assertTrue(deps.departureSource.calls.isEmpty())
        assertEquals(1, deps.alertSource.calls)
    }

    @Test
    fun `force leve la limite de 15 s mais deux forces sont separes d'au moins 10 s`() = runBlocking {
        deps.widgetRefresher.refresh(force = true)
        assertEquals(1, deps.departureSource.calls.size)

        clock.advance(Duration.ofSeconds(5))
        deps.widgetRefresher.refresh(force = true) // 5 s : le plancher retombe sur la limite de 15 s
        assertEquals(1, deps.departureSource.calls.size)

        clock.advance(Duration.ofSeconds(6)) // 11 s depuis la première
        deps.widgetRefresher.refresh(force = true) // plancher franchi : force pleinement honoré (sous les 15 s)
        assertEquals(2, deps.departureSource.calls.size)
    }

    @Test
    fun `sans force, la limite de 15 s par arret s'applique`() = runBlocking {
        deps.widgetRefresher.refresh(force = false)
        clock.advance(Duration.ofSeconds(14))
        deps.widgetRefresher.refresh(force = false)
        assertEquals(1, deps.departureSource.calls.size)
    }

    @Test
    fun `l'annulation se propage mais le widget est quand meme redessine et l'indicateur efface`() = runBlocking {
        deps.departureSource.beforeAnswer = { awaitCancellation() }
        val job = launch(start = CoroutineStart.UNDISPATCHED) { deps.widgetRefresher.refresh(force = true) }
        yield()
        job.cancelAndJoin()
        assertTrue(job.isCancelled)
        assertEquals(1, deps.widgetUpdater.count)
        assertNull(deps.widgetRefreshState.started)
    }

    @Test
    fun `l'echec du redessin ne fait pas echouer l'actualisation`() = runBlocking {
        deps.widgetUpdater.error = IllegalStateException("glance")
        val outcome = deps.widgetRefresher.refresh(force = false)
        assertEquals(setOf("S1"), outcome.departures!!.succeeded)
        assertNull(deps.widgetRefreshState.started)
    }

    @Test
    fun `une exception inattendue des passages est un echec, pas un plantage`() = runBlocking {
        deps.favoriteRepository.addError = null
        deps.departureCache.writeError = IllegalStateException("disque plein")
        val outcome = deps.widgetRefresher.refresh(force = false)
        assertEquals(mapOf("S1" to RefreshFailure.Storage), outcome.departures!!.failed)
        assertTrue(outcome.shouldRetry)
    }

    @Test
    fun `la bascule minutes vers heures est programmee 5 min apres la donnee`() = runBlocking {
        deps.widgetRefresher.refresh(force = false)
        assertEquals(Duration.ofMinutes(5), deps.scheduler.redrawDelay)
        assertEquals(1, deps.scheduler.count("scheduleRedraw"))
    }

    @Test
    fun `redraw - redessine sans reseau et reprogramme la bascule suivante`() = runBlocking {
        deps.widgetRefresher.refresh(force = false)
        val calls = deps.departureSource.calls.size
        clock.advance(Duration.ofMinutes(5))
        deps.widgetRefresher.redraw()
        assertEquals(calls, deps.departureSource.calls.size)
        assertEquals(2, deps.widgetUpdater.count)
        // Donnée de 5 min : le passage (dans 5 min) arrive avant le grisage (10 min + 1 s).
        assertEquals(Duration.ofMinutes(5), deps.scheduler.redrawDelay)
        clock.advance(Duration.ofMinutes(11))
        deps.widgetRefresher.redraw()
        assertEquals(1, deps.scheduler.count("cancelRedraw")) // passage échu et donnée périmée : plus rien à programmer
        assertNull(deps.scheduler.redrawDelay)
    }

    @Test
    fun `exception de type API inattendue des messages - echec isole`() = runBlocking {
        deps.alertSource.error = TbmApiException("réponse invalide")
        val outcome = deps.widgetRefresher.refresh(force = false)
        assertEquals(AlertRefreshResult.Failed(RefreshFailure.Server), outcome.alerts)
        assertEquals(setOf("S1"), outcome.departures!!.succeeded)
    }

    @Test
    fun `lecture de la configuration impossible - echec a reessayer, journal sans donnee, widget redessine`() = runBlocking {
        deps.widgetConfig.allError = IllegalStateException("base corrompue : Manège")
        val outcome = deps.widgetRefresher.refresh(force = false)
        assertTrue(outcome.departuresCrashed)
        assertTrue(outcome.shouldRetry)
        assertTrue("les messages sont quand même demandés", outcome.alerts != null)
        assertEquals(1, deps.logs.size)
        assertFalse("aucune donnée de l'utilisateur dans le journal", deps.logs.single().contains("Manège"))
        assertEquals("redessin quand même", 1, deps.widgetUpdater.count)
        assertNull(deps.widgetRefreshState.started)
    }

    @Test
    fun `lecture des favoris impossible - meme traitement`() = runBlocking {
        deps.favoriteRepository.favoritesError = java.io.IOException("disque")
        val outcome = deps.widgetRefresher.refresh(force = false)
        assertTrue(outcome.departuresCrashed)
        assertTrue(outcome.shouldRetry)
        assertEquals(listOf("Lecture de la configuration des widgets impossible (IOException)"), deps.logs)
        assertTrue(deps.departureSource.calls.isEmpty())
    }

    @Test
    fun `l'annulation pendant la lecture de la configuration n'est pas avalee`() {
        deps.widgetConfig.allError = kotlinx.coroutines.CancellationException("annulé")
        var thrown: Throwable? = null
        try {
            runBlocking { deps.widgetRefresher.refresh(force = false) }
        } catch (e: kotlinx.coroutines.CancellationException) {
            thrown = e
        }
        assertTrue(thrown is kotlinx.coroutines.CancellationException)
        assertEquals("redessin et indicateur traités malgré tout", 1, deps.widgetUpdater.count)
        assertNull(deps.widgetRefreshState.started)
    }
}
