package dev.karmakat.tbmieux.data.repository

import dev.karmakat.tbmieux.data.api.DemoApiInterceptor
import dev.karmakat.tbmieux.data.api.TbmApiFactory
import dev.karmakat.tbmieux.testutil.TestClock
import java.time.Instant
import java.io.File
import java.time.Duration
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.SocketPolicy
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class VehiclePositionRepositoryTest {

    private val sample = File(System.getProperty("tbmieux.examples.dir") ?: "../../specs/exemples", "vehicle-positions.pb").readBytes()
    private val server = MockWebServer()
    private val clock = TestClock()
    private lateinit var repository: VehiclePositionRepository

    private val http = TbmApiFactory.createOkHttpClient(userAgent = "test", sleeper = {})

    @Before
    fun setUp() {
        server.start()
        repository = VehiclePositionRepository(
            TbmApiFactory.createVehiclePositionsApi(http, server.url("/utw/ws/siri/2.0/bordeaux/")),
            clock,
        )
    }

    @After
    fun tearDown() = server.shutdown()

    private fun ok(bytes: ByteArray = sample) = MockResponse().setBody(Buffer().write(bytes))

    private fun expireCache() = clock.advance(Duration.ofSeconds(15))

    @Test
    fun `appelle le flux temps reel avec sa cle et sans les parametres SIRI`() = runBlocking {
        server.enqueue(ok())

        val feed = repository.current()

        val request = server.takeRequest()
        assertEquals("/utw/ws/gtfsfeed/vehicles/bordeaux", request.requestUrl!!.encodedPath)
        assertEquals(setOf("apiKey"), request.requestUrl!!.queryParameterNames)
        assertEquals("test", request.getHeader("User-Agent"))
        assertFalse(request.getHeader("Accept").orEmpty().contains("json"))
        assertTrue(feed.positions.isNotEmpty())
        assertEquals(clock.instant(), feed.fetchedAt)
        assertFalse(feed.lastFailed)
    }

    @Test
    fun `le cache de 15 secondes est partage`() = runBlocking {
        server.enqueue(ok())
        server.enqueue(ok())

        List(3) { async(Dispatchers.Default) { repository.current() } }.awaitAll()
        clock.advance(Duration.ofSeconds(14))
        repository.current()
        assertEquals(1, server.requestCount)

        clock.advance(Duration.ofSeconds(1))
        repository.current()
        assertEquals(2, server.requestCount)
    }

    @Test
    fun `une reponse invalide garde les positions et signale l'echec`() = runBlocking {
        server.enqueue(ok())
        server.enqueue(ok(sample.copyOf(sample.size / 2)))
        val first = repository.current()
        expireCache()

        val second = repository.current()

        assertEquals(first.positions, second.positions)
        assertEquals(first.fetchedAt, second.fetchedAt)
        assertTrue(second.lastFailed)
        assertFalse(second.isUnavailable(Instant.EPOCH))
    }

    @Test
    fun `un echec sans donnee est indisponible et n'est retente qu'apres 15 secondes`() = runBlocking {
        server.enqueue(MockResponse().setResponseCode(404))
        server.enqueue(ok())

        val failed = repository.current()
        repository.current()

        assertTrue(failed.isUnavailable(Instant.EPOCH))
        assertNull(failed.fetchedAt)
        assertEquals(1, server.requestCount)
        expireCache()
        assertFalse(repository.current().lastFailed)
    }

    @Test
    fun `l'annulation est propagee et ne compte pas comme une tentative`() = runBlocking {
        server.enqueue(MockResponse().setSocketPolicy(SocketPolicy.NO_RESPONSE))
        server.enqueue(ok())
        var cancelled = false
        val job = launch(Dispatchers.Default) {
            try {
                repository.current()
            } catch (e: CancellationException) {
                cancelled = true
                throw e
            }
        }
        server.takeRequest(5, TimeUnit.SECONDS)

        job.cancel()
        job.join()

        assertTrue(cancelled)
        val next = repository.current()
        assertFalse(next.lastFailed)
        assertTrue(next.positions.isNotEmpty())
    }

    @Test
    fun `le mode demo ne part pas sur le reseau`() = runBlocking {
        val demo = http.newBuilder().addInterceptor(DemoApiInterceptor({ true }, { null }, clock)).build()
        val demoRepository = VehiclePositionRepository(
            TbmApiFactory.createVehiclePositionsApi(demo, server.url("/utw/ws/siri/2.0/bordeaux/")),
            clock,
        )

        assertTrue(demoRepository.current().isUnavailable(Instant.EPOCH))
        assertEquals(0, server.requestCount)
    }
}
