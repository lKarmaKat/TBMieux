package dev.karmakat.tbmieux.data.repository

import dev.karmakat.tbmieux.TestResources
import dev.karmakat.tbmieux.data.api.TbmApi
import dev.karmakat.tbmieux.data.api.TbmApiException
import dev.karmakat.tbmieux.data.api.TbmApiFactory
import dev.karmakat.tbmieux.data.api.TbmJson
import dev.karmakat.tbmieux.data.api.dto.EstimatedTimetableResponse
import dev.karmakat.tbmieux.data.api.dto.GeneralMessageResponse
import dev.karmakat.tbmieux.data.api.dto.LinesDiscoveryResponse
import dev.karmakat.tbmieux.data.api.dto.StopMonitoringResponse
import dev.karmakat.tbmieux.domain.RefreshFailure
import dev.karmakat.tbmieux.domain.TimetableFetchException
import dev.karmakat.tbmieux.testutil.TestClock
import java.io.IOException
import java.time.Duration
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.decodeFromString
import okhttp3.ResponseBody
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class EstimatedTimetableRepositoryTest {

    private val line = "bordeaux:Line:01:LOC"
    private val realResponse: EstimatedTimetableResponse by lazy {
        TbmJson.decodeFromString(TestResources.example("estimated-timetable.json"))
    }
    private val brokenResponse: EstimatedTimetableResponse by lazy { TbmJson.decodeFromString("{}") }

    /** API de test : chaque appel est réglé par [handler] (éventuellement suspendu). */
    private class FakeApi(var handler: suspend (String, String) -> EstimatedTimetableResponse) : TbmApi {
        val calls = mutableListOf<Pair<String, String>>()
        override suspend fun estimatedTimetable(lineRef: String, directionRef: String): EstimatedTimetableResponse {
            calls += lineRef to directionRef
            return handler(lineRef, directionRef)
        }
        override suspend fun linesDiscovery(): LinesDiscoveryResponse = error("hors sujet")
        override suspend fun stopPointsDiscovery(): ResponseBody = error("hors sujet")
        override suspend fun stopMonitoring(monitoringRef: String, lineRef: String?): StopMonitoringResponse = error("hors sujet")
        override suspend fun generalMessage(): GeneralMessageResponse = error("hors sujet")
    }

    private fun TestScope.repo(api: FakeApi, clock: TestClock = TestClock()) =
        EstimatedTimetableRepository(api, clock, dispatcher = StandardTestDispatcher(testScheduler))

    @Test
    fun `rien n'est charge a la construction`() = runTest {
        val api = FakeApi { _, _ -> realResponse }
        repo(api)
        advanceUntilIdle()
        assertTrue(api.calls.isEmpty())
    }

    @Test
    fun `cache de 60 s par couple ligne et sens`() = runTest {
        val api = FakeApi { _, _ -> realResponse }
        val clock = TestClock()
        val repo = repo(api, clock)
        val first = repo.fetch(line, "0")
        assertEquals(2, first.journeys.size)
        clock.advance(Duration.ofSeconds(60))
        assertSame(first, repo.fetch(line, "0"))
        assertEquals(1, api.calls.size)
        // Autre sens : autre clé.
        repo.fetch(line, "1")
        assertEquals(2, api.calls.size)
        // Après le TTL : nouvelle requête.
        clock.advance(Duration.ofSeconds(1))
        repo.fetch(line, "0")
        assertEquals(3, api.calls.size)
        assertEquals(3, repo.requestCount)
    }

    @Test
    fun `appelants simultanes - une seule requete`() = runTest {
        val gate = CompletableDeferred<Unit>()
        val api = FakeApi { _, _ -> gate.await(); realResponse }
        val repo = repo(api)
        val callers = List(5) { async { repo.fetch(line, "0") } }
        runCurrent()
        assertEquals(1, api.calls.size)
        gate.complete(Unit)
        val results = callers.awaitAll()
        assertEquals(1, api.calls.size)
        assertTrue(results.all { it === results[0] })
    }

    @Test
    fun `un appelant annule ne fait pas echouer les autres`() = runTest {
        val gate = CompletableDeferred<Unit>()
        val api = FakeApi { _, _ -> gate.await(); realResponse }
        val repo = repo(api)
        val a = async { repo.fetch(line, "0") }
        val b = async { repo.fetch(line, "0") }
        runCurrent()
        a.cancel()
        runCurrent()
        gate.complete(Unit)
        assertEquals(2, b.await().journeys.size)
        assertEquals(1, api.calls.size)
        assertTrue(a.isCancelled)
    }

    @Test
    fun `tous les appelants annules - la requete est annulee et la suivante repart`() = runTest {
        val started = CompletableDeferred<Unit>()
        var cancelledInside = false
        val api = FakeApi { _, _ ->
            try {
                started.complete(Unit)
                CompletableDeferred<Unit>().await()
                realResponse
            } catch (e: CancellationException) {
                cancelledInside = true
                throw e
            }
        }
        val repo = repo(api)
        val a = async { repo.fetch(line, "0") }
        runCurrent()
        a.cancel()
        runCurrent()
        assertTrue(cancelledInside)
        // L'annulation n'est pas un échec : pas de délai d'attente, nouvelle requête immédiate.
        api.handler = { _, _ -> realResponse }
        assertEquals(2, repo.fetch(line, "0").journeys.size)
        assertEquals(2, api.calls.size)
    }

    @Test
    fun `annulation propagee a l'appelant`() = runTest {
        val api = FakeApi { _, _ -> CompletableDeferred<Unit>().await(); realResponse }
        val repo = repo(api)
        val job = async { runCatching { repo.fetch(line, "0") } }
        runCurrent()
        job.cancel()
        runCurrent()
        assertTrue(job.isCancelled)
    }

    @Test
    fun `reponse invalide - exception et cache precedent conserve`() = runTest {
        val api = FakeApi { _, _ -> realResponse }
        val clock = TestClock()
        val repo = repo(api, clock)
        val good = repo.fetch(line, "0")
        clock.advance(Duration.ofSeconds(120)) // cache périmé
        api.handler = { _, _ -> brokenResponse }
        assertTrue(runCatching { repo.fetch(line, "0") }.exceptionOrNull() is TbmApiException)
        // Le cache périmé n'est pas vidé : une fois l'API rétablie, une requête rend une réponse valide, et pas avant le délai.
        clock.advance(Duration.ofSeconds(16))
        api.handler = { _, _ -> realResponse }
        val again = repo.fetch(line, "0")
        assertEquals(good.journeys.size, again.journeys.size)
        // Une réponse invalide ne remplace jamais une réponse fraîche déjà en cache.
        api.handler = { _, _ -> brokenResponse }
        assertSame(again, repo.fetch(line, "0"))
    }

    @Test
    fun `apres un echec - pas de nouvelle requete avant 15 s`() = runTest {
        val api = FakeApi { _, _ -> throw IOException("hors ligne") }
        val clock = TestClock()
        val repo = repo(api, clock)
        val first = runCatching { repo.fetch(line, "0") }.exceptionOrNull()
        assertTrue(first is TbmApiException && first.isNetworkError)
        repeat(10) { assertEquals(first!!.message, runCatching { repo.fetch(line, "0") }.exceptionOrNull()!!.message) }
        assertEquals(1, api.calls.size)
        clock.advance(Duration.ofSeconds(15))
        api.handler = { _, _ -> realResponse }
        assertEquals(2, repo.fetch(line, "0").journeys.size)
        assertEquals(2, api.calls.size)
    }

    @Test
    fun `source classee - reseau et serveur`() = runTest {
        val api = FakeApi { _, _ -> throw TbmApiException("réseau", IOException("x")) }
        val repo = repo(api)
        val network = runCatching { repo.timetable(line, "0") }.exceptionOrNull() as TimetableFetchException
        assertEquals(RefreshFailure.Network, network.failure)
        val api2 = FakeApi { _, _ -> brokenResponse }
        val server = runCatching { repo(api2).timetable(line, "0") }.exceptionOrNull() as TimetableFetchException
        assertEquals(RefreshFailure.Server, server.failure)
    }

    @Test
    fun `requete reelle simulee - parametres LineRef et DirectionRef obligatoires et Status false accepte`() {
        val server = MockWebServer().also { it.start() }
        try {
            server.enqueue(MockResponse().setBody(TestResources.example("estimated-timetable.json")).setHeader("Content-Type", "application/json"))
            val client = TbmApiFactory.createOkHttpClient("TBMieux/test", sleeper = {})
            val api = TbmApiFactory.createApi(client, server.url("/utw/ws/siri/2.0/bordeaux/"))
            val repo = EstimatedTimetableRepository(api, TestClock(), dispatcher = kotlinx.coroutines.Dispatchers.IO)
            val timetable = kotlinx.coroutines.runBlocking { repo.fetch(line, "0") }
            assertEquals(2, timetable.journeys.size)
            val request = server.takeRequest()
            assertEquals("/utw/ws/siri/2.0/bordeaux/estimated-timetable.json", request.requestUrl!!.encodedPath)
            assertEquals(line, request.requestUrl!!.queryParameter("LineRef"))
            assertEquals("0", request.requestUrl!!.queryParameter("DirectionRef"))
            assertFalse(request.requestUrl!!.queryParameterNames.contains("MonitoringRef"))
        } finally {
            server.shutdown()
        }
    }
}
