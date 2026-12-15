package dev.karmakat.tbmieux.domain

import dev.karmakat.tbmieux.testutil.FakeAlertCache
import dev.karmakat.tbmieux.testutil.FakeAlertSource
import dev.karmakat.tbmieux.testutil.TestClock
import java.io.IOException
import java.time.Duration
import java.time.Instant
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class RefreshAlertsTest {
    private val clock = TestClock()
    private val cache = FakeAlertCache()
    private val source = FakeAlertSource()
    private val refresh = RefreshAlerts(source, cache, clock)

    private fun alert(id: String, validUntil: Instant? = null) = Alert(id, 1, AlertChannel.Perturbation, "L1", "court", "long", validUntil)

    private fun serve(vararg alerts: Alert) {
        source.batch = AlertBatch(responseAt = clock.now, alerts = alerts.toList())
    }

    @Test
    fun `une requete, remplacement du cache et date de recuperation`() = runTest {
        serve(alert("a"), alert("b"))
        val result = refresh()
        assertEquals(AlertRefreshResult.Refreshed(2), result)
        assertEquals(1, source.calls)
        assertEquals(listOf("a", "b"), cache.current.alerts.map { it.id })
        assertEquals(clock.now, cache.current.fetchedAt)
        assertEquals(clock.now, cache.current.responseAt)
    }

    @Test
    fun `plafond - pas de nouvelle requete avant 5 minutes, bornes exactes`() = runTest {
        serve(alert("a"))
        refresh()
        clock.advance(Duration.ofMinutes(5).minusMillis(1))
        assertEquals(AlertRefreshResult.Skipped, refresh())
        assertEquals(1, source.calls)

        clock.advance(Duration.ofMillis(1)) // exactement 5 min
        assertTrue(refresh() is AlertRefreshResult.Refreshed)
        assertEquals(2, source.calls)
    }

    @Test
    fun `force ignore le plafond`() = runTest {
        serve(alert("a"))
        refresh()
        clock.advance(Duration.ofSeconds(10))
        assertTrue(refresh(force = true) is AlertRefreshResult.Refreshed)
        assertEquals(2, source.calls)
    }

    @Test
    fun `le plafond vaut apres redemarrage (date lue en base) et ne bloque pas une date du futur`() = runTest {
        cache.put(listOf(alert("a")), fetchedAt = clock.now.minusSeconds(60))
        assertEquals(AlertRefreshResult.Skipped, refresh()) // nouvelle instance, mais récupération récente en base
        assertEquals(0, source.calls)

        cache.put(listOf(alert("a")), fetchedAt = clock.now.plus(Duration.ofHours(1))) // horloge reculée
        assertTrue(refresh() is AlertRefreshResult.Refreshed)
    }

    @Test
    fun `echec reseau - cache conserve, resultat structure`() = runTest {
        serve(alert("a"))
        refresh()
        clock.advance(Duration.ofMinutes(10))
        source.error = IOException("hors ligne")
        assertEquals(AlertRefreshResult.Failed(RefreshFailure.Network), refresh())
        assertEquals(listOf("a"), cache.current.alerts.map { it.id })
        assertEquals(clock.now.minus(Duration.ofMinutes(10)), cache.current.fetchedAt) // l'âge n'est pas rafraîchi
    }

    @Test
    fun `echecs classes - exception de source classee, autre exception serveur, stockage`() = runTest {
        source.error = AlertFetchException(RefreshFailure.Network, "réseau")
        assertEquals(AlertRefreshResult.Failed(RefreshFailure.Network), refresh(force = true))
        clock.advance(Duration.ofSeconds(6))
        source.error = AlertFetchException(RefreshFailure.Server, "500")
        assertEquals(AlertRefreshResult.Failed(RefreshFailure.Server), refresh(force = true))
        clock.advance(Duration.ofSeconds(6))
        source.error = IllegalStateException("réponse invalide")
        assertEquals(AlertRefreshResult.Failed(RefreshFailure.Server), refresh(force = true))

        clock.advance(Duration.ofSeconds(6))
        source.error = null
        serve(alert("a"))
        cache.writeError = IllegalStateException("disque plein")
        assertEquals(AlertRefreshResult.Failed(RefreshFailure.Storage), refresh(force = true))
        assertTrue(cache.current.alerts.isEmpty())
    }

    @Test
    fun `apres un echec, pas de nouvelle tentative automatique avant 30 s, force toujours possible`() = runTest {
        source.error = IOException("coupure")
        refresh()
        clock.advance(Duration.ofSeconds(29))
        assertEquals(AlertRefreshResult.Skipped, refresh())
        assertEquals(1, source.calls)
        assertEquals(AlertRefreshResult.Failed(RefreshFailure.Network), refresh(force = true))
        assertEquals(2, source.calls)

        source.error = null
        serve(alert("a"))
        clock.advance(Duration.ofSeconds(30))
        assertTrue(refresh() is AlertRefreshResult.Refreshed)
    }

    @Test
    fun `jeu valide sans message remplace l'ancien cache`() = runTest {
        serve(alert("a"))
        refresh()
        clock.advance(Duration.ofMinutes(6))
        serve()
        assertEquals(AlertRefreshResult.Refreshed(0), refresh())
        assertTrue(cache.current.alerts.isEmpty())
        assertEquals(clock.now, cache.current.fetchedAt)
    }

    @Test
    fun `purge des messages echus apres ecriture, une panne de purge n'est pas un echec`() = runTest {
        serve(alert("echu", validUntil = clock.now), alert("actif", validUntil = clock.now.plusSeconds(1)), alert("sans-fin"))
        refresh()
        assertEquals(listOf("actif", "sans-fin"), cache.current.alerts.map { it.id })

        clock.advance(Duration.ofMinutes(6))
        cache.purgeError = IllegalStateException("panne")
        serve(alert("a"))
        assertEquals(AlertRefreshResult.Refreshed(1), refresh())
    }

    @Test
    fun `annulation propagee, jamais avalee, et le cache reste intact`() = runTest {
        serve(alert("a"))
        refresh()
        clock.advance(Duration.ofMinutes(10))
        val started = CompletableDeferred<Unit>()
        source.beforeAnswer = {
            started.complete(Unit)
            kotlinx.coroutines.awaitCancellation()
        }
        val job = launch { refresh() }
        runCurrent()
        started.await()
        job.cancel()
        advanceUntilIdle()
        assertTrue(job.isCancelled)
        assertEquals(listOf("a"), cache.current.alerts.map { it.id })

        // Le verrou est libéré : un appel suivant fonctionne (et l'échec d'annulation ne compte pas comme un échec).
        source.beforeAnswer = {}
        assertTrue(refresh() is AlertRefreshResult.Refreshed)
    }

    @Test
    fun `annulation pendant l'ecriture n'est pas convertie en echec de stockage`() = runTest {
        serve(alert("a"))
        cache.writeError = CancellationException("annulé")
        var thrown: Throwable? = null
        try {
            refresh()
        } catch (e: CancellationException) {
            thrown = e
        }
        assertTrue(thrown is CancellationException)
    }

    @Test
    fun `appels simultanes - le second, arrive pendant la requete du premier, ne redemande rien`() = runTest {
        serve(alert("a"))
        val release = CompletableDeferred<Unit>()
        source.beforeAnswer = { release.await() }
        val first = async { refresh() }
        val second = async { refresh(force = true) }
        runCurrent()
        release.complete(Unit)
        advanceUntilIdle()
        assertTrue(first.await() is AlertRefreshResult.Refreshed)
        assertEquals(AlertRefreshResult.Skipped, second.await())
        assertEquals(1, source.calls)
    }

    @Test
    fun `lecture de la date impossible - la recuperation est tentee quand meme`() = runTest {
        cache.readError = IllegalStateException("lecture impossible")
        serve(alert("a"))
        assertTrue(refresh() is AlertRefreshResult.Refreshed)
    }

    @Test
    fun `plancher de 5 s entre deux requetes, meme avec force, borne exacte`() = runTest {
        serve(alert("a"))
        refresh()
        clock.advance(Duration.ofSeconds(5).minusMillis(1))
        assertEquals(AlertRefreshResult.Skipped, refresh(force = true))
        assertEquals(1, source.calls)
        clock.advance(Duration.ofMillis(1))
        assertTrue(refresh(force = true) is AlertRefreshResult.Refreshed)
        assertEquals(2, source.calls)
    }

    @Test
    fun `le plancher s'applique aussi apres un echec`() = runTest {
        source.error = IOException("coupure")
        refresh()
        clock.advance(Duration.ofSeconds(3))
        assertEquals(AlertRefreshResult.Skipped, refresh(force = true))
        assertEquals(1, source.calls)
    }

    @Test
    fun `le delai de 30 s apres echec part de la fin de la requete`() = runTest {
        // Une requête qui échoue après 40 s : le délai de 30 s court depuis la fin, pas depuis le début.
        source.beforeAnswer = { clock.advance(Duration.ofSeconds(40)) }
        source.error = IOException("délai dépassé")
        refresh()
        source.beforeAnswer = {}
        clock.advance(Duration.ofSeconds(29))
        assertEquals(AlertRefreshResult.Skipped, refresh())
        assertEquals(1, source.calls)
        clock.advance(Duration.ofSeconds(1))
        assertEquals(AlertRefreshResult.Failed(RefreshFailure.Network), refresh())
        assertEquals(2, source.calls)
    }
}
