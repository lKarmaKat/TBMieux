package dev.karmakat.tbmieux.domain

import dev.karmakat.tbmieux.testutil.FakeDepartureCache
import dev.karmakat.tbmieux.testutil.FakeDepartureSource
import dev.karmakat.tbmieux.testutil.FakeFavoriteRepository
import dev.karmakat.tbmieux.testutil.TestClock
import java.io.IOException
import java.time.Duration
import java.time.Instant
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class RefreshDeparturesTest {
    private val clock = TestClock()
    private val now: Instant get() = clock.now
    private val source = FakeDepartureSource()
    private val cache = FakeDepartureCache()
    private val favorites = FakeFavoriteRepository()

    private fun useCase(maxParallel: Int = 3) = RefreshDepartures(source, cache, favorites, clock, maxParallel)

    private suspend fun fav(stop: String, line: String = "L1", direction: String = "0") =
        favorites.add(NewFavorite(stop, line, direction, "Arrêt $stop", line.removePrefix("L"), "Dir $direction"))

    private fun dep(line: String, direction: String, secondsFromNow: Long, journey: String = "$line-$direction-$secondsFromNow") =
        Departure(line, direction, "Dir $direction", journey, now.plusSeconds(secondsFromNow), now.plusSeconds(secondsFromNow))

    private fun batch(stop: String, vararg deps: Departure) = DepartureBatch(stop, now.minusSeconds(3), deps.toList())

    @Test
    fun `cinq favoris sur deux arrets font deux requetes`() = runTest {
        fav("S1", "L1", "0"); fav("S1", "L1", "1"); fav("S1", "L2", "0"); fav("S2", "L1", "0"); fav("S2", "L1", "1")
        val result = useCase()()
        assertEquals(2, source.calls.size)
        assertEquals(setOf("S1", "S2"), source.calls.map { it.stopPointRef }.toSet())
        assertEquals(setOf("S1", "S2"), result.succeeded)
        assertTrue(result.failed.isEmpty())
    }

    @Test
    fun `un favori obsolete n'est jamais interroge`() = runTest {
        fav("S1", "L1", "0"); fav("S2", "L1", "0")
        favorites.setObsolete(favorites.current.first { it.stopPointRef == "S2" }.id)
        val result = useCase()()
        assertEquals(listOf("S1"), source.calls.map { it.stopPointRef })
        assertEquals(setOf("S1"), result.succeeded)
        // Aucune donnée n'est gardée pour l'arrêt du favori obsolète.
        assertEquals(setOf("S1"), cache.current.keys)
    }

    @Test
    fun `un quai n'est jamais ecrit partiellement - requete sans LineRef, meme avec une seule ligne favorite`() = runTest {
        // C7 : le cache est partage avec le volet des arrets proches ; l'ancien envoi de LineRef (une seule ligne favorite) est supprime.
        fav("S1", "L1", "0"); fav("S1", "L1", "1") // une seule ligne, deux directions
        fav("S2", "L1", "0"); fav("S2", "L2", "0") // deux lignes
        useCase()()
        val byStop = source.calls.associate { it.stopPointRef to it.lineRef }
        assertEquals(1, source.calls.count { it.stopPointRef == "S1" })
        assertEquals(1, source.calls.count { it.stopPointRef == "S2" })
        assertTrue(byStop.containsKey("S1"))
        assertNull(byStop["S1"])
        assertNull(byStop["S2"])
    }

    @Test
    fun `toutes les lignes et directions du quai sont gardees, seuls les passages echus depuis longtemps sont ecartes`() = runTest {
        fav("S1", "L1", "0")
        source.batches["S1"] = batch(
            "S1",
            dep("L1", "0", 60), dep("L1", "1", 120), dep("L9", "0", 180), // L9 : ligne non favorite
            dep("L1", "0", -600, "trop-ancien"), // échu depuis plus de 2 min : non écrit
            dep("L1", "0", -60, "recemment-echu"), // dans la marge de 2 min : conservé
        )
        useCase()()
        val stop = cache.current.getValue("S1")
        assertEquals(setOf("L1-0-60", "L1-1-120", "L9-0-180", "recemment-echu"), stop.departures.map { it.journeyRef }.toSet())
        assertEquals(now, stop.fetchedAt)
        assertEquals(now.minusSeconds(3), stop.responseAt)
    }

    @Test
    fun `filtrage par direction a l'affichage, l'autre direction reste pour le controle du sens`() = runTest {
        fav("S1", "L1", "0")
        source.batches["S1"] = batch("S1", dep("L1", "1", 60), dep("L1", "1", 600))
        useCase()()
        val favorite = favorites.current.single()
        val shown = DeparturePresenter().presentFavorite(favorite, cache.current["S1"], now, 3)
        assertTrue(shown.departures.isEmpty())
        assertTrue(shown.directionSuspect)
    }

    @Test
    fun `un arret sans passage est quand meme enregistre comme actualise`() = runTest {
        fav("S1")
        source.batches["S1"] = batch("S1")
        useCase()()
        assertTrue(cache.current.getValue("S1").departures.isEmpty())
    }

    @Test
    fun `un arret en echec conserve son cache et n'empeche pas les autres`() = runTest {
        fav("S1"); fav("S2"); fav("S3")
        val previous = StopDepartures("S2", now.minusSeconds(600), now.minusSeconds(600), listOf(dep("L1", "0", 30, "ancien")))
        cache.put(previous)
        source.batches["S1"] = batch("S1", dep("L1", "0", 100))
        source.batches["S3"] = batch("S3", dep("L1", "0", 200))
        source.errors["S2"] = IOException("hors ligne")

        val result = useCase()()

        assertEquals(setOf("S1", "S3"), result.succeeded)
        assertEquals(mapOf("S2" to RefreshFailure.Network), result.failed)
        assertEquals(previous, cache.current["S2"])
        assertEquals(1, cache.current.getValue("S1").departures.size)
        assertTrue(result.hasFailures)
        assertFalse(result.allFailed)
        assertEquals(RefreshFailure.Network, result.dominantFailure)
    }

    @Test
    fun `classification des echecs reseau serveur et stockage`() = runTest {
        fav("S1"); fav("S2"); fav("S3"); fav("S4")
        source.errors["S1"] = IOException("délai")
        source.errors["S2"] = DepartureFetchException(RefreshFailure.Server, "HTTP 500")
        source.errors["S3"] = IllegalStateException("inattendu")
        source.batches["S4"] = batch("S4", dep("L1", "0", 60))
        cache.writeError = RuntimeException("disque plein")

        val result = useCase()()

        assertEquals(RefreshFailure.Network, result.failed["S1"])
        assertEquals(RefreshFailure.Server, result.failed["S2"])
        assertEquals(RefreshFailure.Server, result.failed["S3"])
        assertEquals(RefreshFailure.Storage, result.failed["S4"])
        assertTrue(result.allFailed)
    }

    @Test
    fun `dominantFailure prefere le reseau`() {
        val result = RefreshResult(emptySet(), mapOf("A" to RefreshFailure.Server, "B" to RefreshFailure.Network))
        assertEquals(RefreshFailure.Network, result.dominantFailure)
        assertNull(RefreshResult(setOf("A"), emptyMap()).dominantFailure)
    }

    @Test
    fun `sans favori rien n'est demande et le cache est vide`() = runTest {
        cache.put(StopDepartures("S9", now, now, emptyList()))
        val result = useCase()()
        assertTrue(result.isEmpty)
        assertTrue(source.calls.isEmpty())
        assertTrue(cache.current.isEmpty())
    }

    @Test
    fun `les arrets qui ne sont plus favoris sont supprimes du cache`() = runTest {
        fav("S1")
        cache.put(StopDepartures("S1", now, now, emptyList()))
        cache.put(StopDepartures("OLD", now, now, listOf(dep("L1", "0", 60))))
        useCase()()
        assertEquals(setOf("S1"), cache.current.keys)
    }

    @Test
    fun `purge des passages echus au dela de deux minutes`() = runTest {
        fav("S1")
        cache.put(StopDepartures("S1", now, now, listOf(dep("L1", "0", -121, "vieux"), dep("L1", "0", 60, "futur"))))
        source.errors["S1"] = IOException("hors ligne") // même sans réponse, la purge a lieu
        useCase()()
        assertEquals(now.minus(Duration.ofMinutes(2)), cache.purgedBefore)
        assertEquals(listOf("futur"), cache.current.getValue("S1").departures.map { it.journeyRef })
    }

    @Test
    fun `restriction a certains arrets`() = runTest {
        fav("S1"); fav("S2")
        val result = useCase()(only = setOf("S2"))
        assertEquals(listOf("S2"), source.calls.map { it.stopPointRef })
        assertEquals(setOf("S2"), result.succeeded)
        assertEquals(setOf("S2"), cache.current.keys) // S1 n'a pas été actualisé
    }

    @Test
    fun `parallelisme borne`() = runTest {
        (1..7).forEach { fav("S$it") }
        var running = 0
        var peak = 0
        source.beforeAnswer = {
            running++
            peak = maxOf(peak, running)
            try { delay(100) } finally { running-- }
        }
        val result = useCase(maxParallel = 3)()
        assertEquals(3, peak)
        assertEquals(7, result.succeeded.size)
        assertEquals(300L, testScheduler.currentTime) // 7 arrêts, 3 à la fois : 3 vagues de 100 ms
    }

    @Test
    fun `annulation arrete les requetes en cours, n'ecrit rien et se propage`() = runTest {
        fav("S1"); fav("S2"); fav("S3")
        val started = CompletableDeferred<Unit>()
        val cancelledStops = mutableListOf<String>()
        source.beforeAnswer = { stop ->
            started.complete(Unit)
            try { awaitCancellation() } catch (e: Exception) { cancelledStops += stop; throw e }
        }
        val job = launch(start = CoroutineStart.UNDISPATCHED) { useCase()() }
        started.await()
        runCurrent()
        job.cancelAndJoin()

        assertTrue(job.isCancelled)
        assertEquals(setOf("S1", "S2", "S3"), cancelledStops.toSet())
        assertTrue(cache.writes.isEmpty())
        assertTrue(cache.current.isEmpty())
    }

    @Test
    fun `annulation en cours de route conserve les arrets deja ecrits`() = runTest {
        fav("S1"); fav("S2")
        source.batches["S1"] = batch("S1", dep("L1", "0", 60))
        source.beforeAnswer = { stop -> if (stop == "S2") awaitCancellation() }
        val useCase = useCase()
        val job = launch { useCase() }
        runCurrent()
        job.cancelAndJoin()
        assertEquals(setOf("S1"), cache.current.keys)
        // Le verrou est libéré : un nouvel appel s'exécute (S1, écrit à l'instant, est ignoré par le plafond de 15 s).
        source.beforeAnswer = {}
        val next = useCase.invoke()
        assertEquals(setOf("S2"), next.succeeded)
        assertEquals(setOf("S1"), next.skipped)
    }

    @Test
    fun `deux appels simultanes ne demandent pas deux fois le meme arret, meme avec force`() = runTest {
        fav("S1")
        val useCase = useCase()
        source.beforeAnswer = { delay(50) }
        val a = async { useCase() } // par exemple l'actualisation de E1
        val b = async { useCase(only = setOf("S1"), force = true) } // E3 : tirer pour rafraîchir pendant celle de E1
        val first = a.await()
        val second = b.await()
        assertEquals(1, source.calls.size)
        assertEquals(setOf("S1"), first.succeeded)
        assertEquals(setOf("S1"), second.skipped)
        assertTrue(second.succeeded.isEmpty())
        assertFalse(second.hasFailures)
    }

    @Test
    fun `plafond de charge 15 secondes sauf force`() = runTest {
        fav("S1")
        val useCase = useCase()
        useCase()
        assertEquals(1, source.calls.size)

        clock.advance(Duration.ofSeconds(14))
        assertEquals(setOf("S1"), useCase().skipped)
        assertEquals(1, source.calls.size)

        val forced = useCase(force = true)
        assertEquals(setOf("S1"), forced.succeeded)
        assertEquals(2, source.calls.size)

        clock.advance(Duration.ofSeconds(15)) // pile 15 s depuis la dernière réussite
        assertEquals(setOf("S1"), useCase().succeeded)
        assertEquals(3, source.calls.size)
    }

    @Test
    fun `un echec n'est pas plafonne, il est retente au prochain appel`() = runTest {
        fav("S1")
        val useCase = useCase()
        source.errors["S1"] = IOException("hors ligne")
        assertEquals(RefreshFailure.Network, useCase().failed["S1"])
        source.errors.clear()
        assertEquals(setOf("S1"), useCase().succeeded)
        assertEquals(2, source.calls.size)
    }

    @Test
    fun `nouveau favori sur un arret deja actualise recupere sa ligne malgre le plafond`() = runTest {
        fav("S1", "L1")
        val useCase = useCase()
        source.batches["S1"] = batch("S1", dep("L1", "0", 60))
        useCase()
        assertEquals(mapOf("S1" to setOf("L1")), useCase.coverage.value)

        fav("S1", "L2") // autre ligne, même arrêt, quelques secondes plus tard
        source.batches["S1"] = batch("S1", dep("L1", "0", 60), dep("L2", "0", 120))
        val result = useCase()
        assertEquals(setOf("S1"), result.succeeded)
        assertEquals(2, source.calls.size)
        assertNull(source.calls.last().lineRef) // deux lignes : requête sans LineRef
        assertEquals(mapOf("S1" to setOf("L1", "L2")), useCase.coverage.value)
        assertEquals(setOf("L1", "L2"), cache.current.getValue("S1").departures.map { it.lineRef }.toSet())
    }

    @Test
    fun `la couverture oublie les arrets qui ne sont plus favoris`() = runTest {
        fav("S1"); fav("S2")
        val useCase = useCase()
        useCase()
        assertEquals(setOf("S1", "S2"), useCase.coverage.value.keys)
        favorites.remove(favorites.current[1].id)
        useCase(force = true)
        assertEquals(setOf("S1"), useCase.coverage.value.keys)
    }

    @Test
    fun `echec de la purge signale sans perdre les ecritures reussies`() = runTest {
        fav("S1"); fav("S2")
        cache.retainError = RuntimeException("disque")
        cache.purgeError = RuntimeException("disque")
        source.batches["S1"] = batch("S1", dep("L1", "0", 60))
        source.errors["S2"] = IOException("coupé")

        val result = useCase()()

        assertTrue(result.storageFailure)
        assertEquals(setOf("S1"), result.succeeded)
        assertEquals(mapOf("S2" to RefreshFailure.Network), result.failed)
        assertEquals(1, cache.current.getValue("S1").departures.size)
        assertTrue(result.hasFailures)
    }

    @Test
    fun `panne de purge seule, erreur de stockage dominante`() = runTest {
        fav("S1")
        cache.purgeError = IllegalStateException("verrouillée")
        val result = useCase()()
        assertEquals(setOf("S1"), result.succeeded)
        assertTrue(result.storageFailure)
        assertEquals(RefreshFailure.Storage, result.dominantFailure)
        assertFalse(result.isEmpty)
    }

    // --- refreshQuays (C7) ---

    @Test
    fun `refreshQuays - ni purge des quais non favoris, ni touche a la couverture des favoris`() = runTest {
        fav("S1", "L1")
        val useCase = useCase()
        source.batches["S1"] = batch("S1", dep("L1", "0", 60))
        useCase()
        val coverage = useCase.coverage.value
        cache.retainError = IllegalStateException("retainStops ne doit pas etre appele")
        source.batches["Q"] = batch("Q", dep("L5", "0", 60), dep("L6", "1", 90))
        val result = useCase.refreshQuays(setOf("Q"))
        assertEquals(setOf("Q"), result.succeeded)
        assertFalse(result.storageFailure)
        assertEquals(coverage, useCase.coverage.value)
        assertEquals(setOf("L5", "L6"), cache.current.getValue("Q").departures.map { it.lineRef }.toSet())
        assertTrue(cache.current.containsKey("S1"))
    }

    @Test
    fun `refreshQuays - plafond de 15 s, force le leve, un quai purge n'est pas ignore`() = runTest {
        val useCase = useCase()
        useCase.refreshQuays(setOf("Q"))
        useCase.refreshQuays(setOf("Q"))
        assertEquals(1, source.calls.size)
        useCase.refreshQuays(setOf("Q"), force = true)
        assertEquals(2, source.calls.size)
        // Quai disparu du cache (purge) : redemande tout de suite.
        cache.retainStops(emptySet())
        val result = useCase.refreshQuays(setOf("Q"))
        assertEquals(setOf("Q"), result.succeeded)
        assertEquals(3, source.calls.size)
        clock.advance(Duration.ofSeconds(16))
        useCase.refreshQuays(setOf("Q"))
        assertEquals(4, source.calls.size)
    }

    @Test
    fun `refreshQuays et invoke sur des quais distincts ne se bloquent pas`() = runTest {
        fav("S1")
        val useCase = useCase()
        val started = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        source.beforeAnswer = { stop -> if (stop == "S1") { started.complete(Unit); release.await() } }
        val invoking = async { useCase() }
        started.await()
        // invoke attend toujours la réponse de S1 : le chemin des quais passe quand même (quais distincts seulement).
        val quays = async { useCase.refreshQuays(setOf("Q")) }
        runCurrent()
        assertTrue(quays.isCompleted)
        assertEquals(setOf("Q"), quays.await().succeeded)
        assertFalse(invoking.isCompleted)
        release.complete(Unit)
        assertEquals(setOf("S1"), invoking.await().succeeded)
        assertEquals(setOf("S1", "Q"), cache.current.keys)
    }

    // --- Fusion des retards (favoris) ---

    private class ScopedSource(val inner: FakeDepartureSource) : DelayScopedDepartureSource {
        val scopes = mutableListOf<Pair<String, Set<String>>>()
        override suspend fun fetch(stopPointRef: String, lineRef: String?) = inner.fetch(stopPointRef, lineRef)
        override suspend fun fetchDelayScoped(stopPointRef: String, delayLines: Set<String>): DepartureBatch {
            scopes += stopPointRef to delayLines
            return inner.fetch(stopPointRef, null)
        }
    }

    private fun theoretical(line: String, journey: String, secondsFromNow: Long) =
        Departure(line, "0", "Dir", journey, null, now.plusSeconds(secondsFromNow))

    private fun delayed(line: String, journey: String, aimedSeconds: Long, lateSeconds: Long) =
        Departure(line, "0", "Dir", journey, now.plusSeconds(aimedSeconds + lateSeconds), now.plusSeconds(aimedSeconds))

    @Test
    fun `actualisation de favori - retards demandes pour les seules lignes favorites du quai`() = runTest {
        fav("S1", "L1", "0")
        val scoped = ScopedSource(source)
        source.batches["S1"] = batch("S1", dep("L1", "0", 60), dep("L2", "0", 90))
        RefreshDepartures(scoped, cache, favorites, clock)()
        assertEquals(listOf("S1" to setOf("L1")), scoped.scopes)
        assertEquals(setOf("L1", "L2"), cache.current.getValue("S1").departures.map { it.lineRef }.toSet())
    }

    @Test
    fun `refreshQuays - temps reel de toutes les lignes, pas de portee limitee`() = runTest {
        val scoped = ScopedSource(source)
        RefreshDepartures(scoped, cache, favorites, clock).refreshQuays(setOf("S1"))
        assertTrue(scoped.scopes.isEmpty())
    }

    private val minutes15 = Duration.ofMinutes(15)

    /** Un quai S1 (favori L1) dont la ligne L2 a été mesurée en retard par la carte (refreshQuays) à l'instant courant. */
    private suspend fun measuredByMap(useCase: RefreshDepartures, journey: String = "J2", aimed: Long = 3600, late: Long = 240) {
        source.batches["S1"] = batch("S1", delayed("L2", journey, aimed, late))
        useCase.refreshQuays(setOf("S1"))
    }

    private suspend fun favoriteWith(useCase: RefreshDepartures, vararg fresh: Departure): List<Departure> {
        source.batches["S1"] = batch("S1", *fresh)
        useCase(force = true)
        return cache.current.getValue("S1").departures
    }

    @Test
    fun `fusion - une course non favorite garde le retard mesure par la carte`() = runTest {
        fav("S1", "L1", "0")
        val useCase = RefreshDepartures(ScopedSource(source), cache, favorites, clock)
        measuredByMap(useCase)
        clock.advance(Duration.ofMinutes(5))
        val result = favoriteWith(useCase, dep("L1", "0", 3000), theoretical("L2", "J2", 3300))
        assertEquals(now.minus(Duration.ofMinutes(5)).plusSeconds(3600 + 240), result.single { it.journeyRef == "J2" }.expectedAt)
    }

    @Test
    fun `fusion - un retard ne vit pas plus de 15 minutes apres sa mesure, meme si le quai est reecrit entre-temps`() = runTest {
        fav("S1", "L1", "0")
        val useCase = RefreshDepartures(ScopedSource(source), cache, favorites, clock)
        measuredByMap(useCase, aimed = 7200)
        val measuredAt = now
        val expected = measuredAt.plusSeconds(7200 + 240)
        clock.advance(Duration.ofMinutes(10))
        assertEquals(expected, favoriteWith(useCase, theoretical("L2", "J2", 7200 - 600)).single { it.journeyRef == "J2" }.expectedAt)
        clock.advance(Duration.ofMinutes(5)) // 15 min pile : repris
        assertEquals(expected, favoriteWith(useCase, theoretical("L2", "J2", 7200 - 900)).single { it.journeyRef == "J2" }.expectedAt)
        clock.advance(Duration.ofSeconds(1)) // 15 min 1 s apres la mesure, bien que reecrit il y a 1 s : plus repris
        assertNull(favoriteWith(useCase, theoretical("L2", "J2", 7200 - 901)).single { it.journeyRef == "J2" }.expectedAt)
        // Une fois perdu, il ne revient pas.
        clock.advance(Duration.ofMinutes(1))
        assertNull(favoriteWith(useCase, theoretical("L2", "J2", 7200 - 961)).single { it.journeyRef == "J2" }.expectedAt)
    }

    @Test
    fun `fusion - une course absente des nouveaux stop-monitoring disparait, pas de passage fantome`() = runTest {
        fav("S1", "L1", "0")
        val useCase = RefreshDepartures(ScopedSource(source), cache, favorites, clock)
        measuredByMap(useCase, "FANTOME")
        clock.advance(Duration.ofMinutes(1))
        assertEquals(listOf("L1-0-60"), favoriteWith(useCase, dep("L1", "0", 60)).map { it.journeyRef })
    }

    @Test
    fun `fusion - apres redemarrage (table vide) ou course inconnue, la course reste theorique`() = runTest {
        fav("S1", "L1", "0")
        cache.put(StopDepartures("S1", now, now, listOf(delayed("L2", "J2", 600, 240))))
        val fresh = RefreshDepartures(ScopedSource(source), cache, favorites, clock)
        assertNull(favoriteWith(fresh, theoretical("L2", "J2", 600)).single { it.journeyRef == "J2" }.expectedAt)
        val useCase = RefreshDepartures(ScopedSource(source), cache, favorites, clock)
        measuredByMap(useCase, "AUTRE")
        clock.advance(Duration.ofSeconds(20))
        assertNull(favoriteWith(useCase, theoretical("L2", "J2", 600)).single { it.journeyRef == "J2" }.expectedAt)
    }

    @Test
    fun `fusion - un temps reel frais gagne sur le cache precedent`() = runTest {
        fav("S1", "L1", "0")
        val useCase = RefreshDepartures(ScopedSource(source), cache, favorites, clock)
        measuredByMap(useCase, late = 600)
        clock.advance(Duration.ofMinutes(2))
        val result = favoriteWith(useCase, delayed("L2", "J2", 3600 - 120, 60))
        assertEquals(now.plusSeconds(3600 - 120 + 60), result.single { it.journeyRef == "J2" }.expectedAt)
    }

    @Test
    fun `fusion - la ligne favorite et un meme journeyRef de ligne ou sens different ne sont pas fusionnes`() = runTest {
        fav("S1", "L1", "0")
        val useCase = RefreshDepartures(ScopedSource(source), cache, favorites, clock)
        source.batches["S1"] = batch("S1", delayed("L1", "J1", 3600, 240), delayed("L2", "J2", 3600, 240))
        useCase.refreshQuays(setOf("S1"))
        clock.advance(Duration.ofMinutes(1))
        val result = favoriteWith(
            useCase,
            theoretical("L1", "J1", 3540), // ligne favorite : jamais reprise
            Departure("L2", "1", "Dir", "J2", null, now.plusSeconds(3540)), // meme journeyRef, autre sens
        )
        assertNull(result.single { it.journeyRef == "J1" }.expectedAt)
        assertNull(result.single { it.journeyRef == "J2" }.expectedAt)
    }

    @Test
    fun `refreshQuays n'applique aucune fusion, il ecrit ce qu'il lit`() = runTest {
        fav("S1", "L1", "0")
        val useCase = RefreshDepartures(ScopedSource(source), cache, favorites, clock)
        measuredByMap(useCase)
        clock.advance(Duration.ofMinutes(1))
        source.batches["S1"] = batch("S1", theoretical("L2", "J2", 3500))
        useCase.refreshQuays(setOf("S1"), force = true)
        assertNull(cache.current.getValue("S1").departures.single().expectedAt)
    }

    @Test
    fun `cache precedent illisible - ecriture sans fusion, l'actualisation n'echoue pas`() = runTest {
        fav("S1", "L1", "0")
        val useCase = RefreshDepartures(ScopedSource(source), cache, favorites, clock)
        measuredByMap(useCase)
        clock.advance(Duration.ofMinutes(1))
        cache.readError = IllegalStateException("lecture impossible")
        source.batches["S1"] = batch("S1", theoretical("L2", "J2", 3500))
        val result = useCase(force = true)
        assertEquals(setOf("S1"), result.succeeded)
        assertTrue(result.failed.isEmpty())
        cache.readError = null
        assertNull(cache.current.getValue("S1").departures.single().expectedAt)
    }

    @Test
    fun `quai de la carte - une purge des favoris l'epargne 15 minutes puis l'efface`() = runTest {
        fav("S1")
        val useCase = useCase()
        useCase.refreshQuays(setOf("Q"))
        useCase()
        assertTrue(cache.current.containsKey("Q"))
        clock.advance(Duration.ofMinutes(16))
        useCase(force = true)
        assertFalse(cache.current.containsKey("Q"))
    }

    // Le faux cache n'est pas transactionnel : ce test prouve l'exclusion des deux chemins sur un meme quai (verrou par quai), pas la transaction Room.
    @Test
    fun `meme quai par les deux chemins - une seule requete, le second appelant saute`() = runTest {
        fav("S1")
        val useCase = useCase()
        val started = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        source.beforeAnswer = { started.complete(Unit); release.await() }
        val invoking = async { useCase() }
        started.await()
        val quays = async { useCase.refreshQuays(setOf("S1")) }
        runCurrent()
        assertFalse(quays.isCompleted) // attend le verrou du quai
        release.complete(Unit)
        assertEquals(setOf("S1"), invoking.await().succeeded)
        val second = quays.await()
        assertEquals(setOf("S1"), second.skipped)
        assertEquals(1, source.calls.size)
    }

    @Test
    fun `invoke pendant que refreshQuays tient le quai - rend sans requete, sans echec, sans attente`() = runTest {
        fav("S1")
        val useCase = useCase()
        val started = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        source.beforeAnswer = { started.complete(Unit); release.await() }
        val quays = async { useCase.refreshQuays(setOf("S1")) }
        started.await()
        val result = useCase()
        assertEquals(setOf("S1"), result.skipped)
        assertEquals(setOf("S1"), result.refreshedByMap)
        assertTrue(result.failed.isEmpty())
        assertTrue(result.succeeded.isEmpty())
        assertFalse(result.allFailed)
        assertNull(result.dominantFailure)
        assertEquals(1, source.calls.size)
        release.complete(Unit)
        assertEquals(setOf("S1"), quays.await().succeeded)
    }

    @Test
    fun `fusion - une mesure fraiche a 10 minutes renouvelle la date, le retard est repris a 20 minutes`() = runTest {
        fav("S1", "L1", "0")
        val useCase = RefreshDepartures(ScopedSource(source), cache, favorites, clock)
        measuredByMap(useCase, aimed = 7200)
        clock.advance(Duration.ofMinutes(10))
        source.batches["S1"] = batch("S1", delayed("L2", "J2", 7200 - 600, 300))
        useCase.refreshQuays(setOf("S1"), force = true) // nouvelle mesure fraiche
        val expected = now.plusSeconds(7200 - 600 + 300)
        clock.advance(Duration.ofMinutes(10)) // 20 min apres la premiere mesure, 10 apres la seconde
        assertEquals(expected, favoriteWith(useCase, theoretical("L2", "J2", 7200 - 1200)).single { it.journeyRef == "J2" }.expectedAt)
    }

    @Test
    fun `fusion - meme journeyRef et meme sens mais autre ligne n'est pas fusionne`() = runTest {
        fav("S1", "L1", "0")
        val useCase = RefreshDepartures(ScopedSource(source), cache, favorites, clock)
        measuredByMap(useCase)
        clock.advance(Duration.ofMinutes(1))
        val result = favoriteWith(useCase, Departure("L3", "0", "Dir", "J2", null, now.plusSeconds(3540)))
        assertNull(result.single { it.journeyRef == "J2" }.expectedAt)
    }

    @Test
    fun `purge - 15 minutes pile epargne, 15 minutes et 1 seconde efface`() = runTest {
        fav("S1")
        val useCase = useCase()
        useCase.refreshQuays(setOf("Q"))
        clock.advance(Duration.ofMinutes(15))
        useCase(force = true)
        assertTrue(cache.current.containsKey("Q"))
        clock.advance(Duration.ofSeconds(1))
        useCase(force = true)
        assertFalse(cache.current.containsKey("Q"))
    }

    @Test
    fun `resultat mixte - un quai en echec et un quai tenu par la carte, pas un echec complet`() = runTest {
        fav("S1"); fav("S2")
        val useCase = useCase()
        val started = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        source.errors["S2"] = IOException("hors ligne")
        source.beforeAnswer = { stop -> if (stop == "S1") { started.complete(Unit); release.await() } }
        val quays = async { useCase.refreshQuays(setOf("S1")) }
        started.await()
        val result = useCase()
        assertEquals(setOf("S1"), result.refreshedByMap)
        assertEquals(mapOf("S2" to RefreshFailure.Network), result.failed)
        assertEquals(RefreshFailure.Network, result.dominantFailure)
        assertFalse(result.allFailed) // S1 est sauté : le widget ne réessaie pas à cause de lui
        release.complete(Unit)
        quays.await()
    }
}
