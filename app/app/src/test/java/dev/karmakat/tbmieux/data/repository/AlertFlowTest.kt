package dev.karmakat.tbmieux.data.repository

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import dev.karmakat.tbmieux.TestResources
import dev.karmakat.tbmieux.data.api.TbmApi
import dev.karmakat.tbmieux.data.api.TbmApiFactory
import dev.karmakat.tbmieux.data.db.TbmDatabase
import dev.karmakat.tbmieux.domain.AlertRefreshResult
import dev.karmakat.tbmieux.domain.RefreshAlerts
import dev.karmakat.tbmieux.domain.RefreshFailure
import dev.karmakat.tbmieux.testutil.TestClock
import java.time.Duration
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.SQLiteMode

/**
 * De bout en bout (serveur simulé, Room réel) : une réponse HTTP 200 invalide, vide ou en erreur ne vide JAMAIS le cache ;
 * un jeu valide sans message le remplace. Aucun appel à l'API TBM réelle.
 */
@RunWith(RobolectricTestRunner::class)
@SQLiteMode(SQLiteMode.Mode.LEGACY)
class AlertFlowTest {
    private lateinit var server: MockWebServer
    private lateinit var api: TbmApi
    private lateinit var db: TbmDatabase
    private lateinit var cache: RoomAlertCache
    private val clock = TestClock()
    private lateinit var refresh: RefreshAlerts

    @Before
    fun setUp() {
        server = MockWebServer().also { it.start() }
        val client = TbmApiFactory.createOkHttpClient("TBMieux/test", retryDelayMillis = 1, sleeper = {})
        api = TbmApiFactory.createApi(client, server.url("/utw/ws/siri/2.0/bordeaux/"))
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext<Context>(), TbmDatabase::class.java)
            .allowMainThreadQueries().build()
        cache = RoomAlertCache(db)
        refresh = RefreshAlerts(AlertRepository(api).asRefreshSource(), cache, clock)
    }

    @After
    fun tearDown() {
        db.close()
        server.shutdown()
    }

    private fun json(body: String) = MockResponse().setHeader("Content-Type", "application/json").setBody(body)

    private var loadedAt = clock.now

    /** Geste explicite : respecte le plancher de 5 s entre deux requêtes. */
    private suspend fun forceRefresh() = run {
        clock.advance(Duration.ofSeconds(6))
        refresh(force = true)
    }

    private suspend fun loadSample() {
        server.enqueue(json(TestResources.example("general-message.json")))
        assertEquals(AlertRefreshResult.Refreshed(3), refresh(force = true))
        loadedAt = clock.now
    }

    private suspend fun ids() = cache.observe().first().alerts.map { "${it.id}/${it.lineRef}" }

    private suspend fun assertCacheIntact() {
        val state = cache.observe().first()
        assertEquals(3, state.alerts.size)
        assertEquals(loadedAt, state.fetchedAt)
    }

    @Test
    fun `l'echantillon reel alimente le cache, un message sur deux lignes donne deux lignes`() = runBlocking {
        loadSample()
        assertEquals(
            listOf(
                "bordeaux:InfoMessage:19916:LOC/bordeaux:Line:07:LOC",
                "bordeaux:InfoMessage:19916:LOC/bordeaux:Line:460:LOC",
                "bordeaux:InfoMessage:19918:LOC/bordeaux:Line:05:LOC",
            ),
            ids(),
        )
    }

    @Test
    fun `reponse 200 sans contenu utile - cache conserve, echec serveur`() = runBlocking {
        loadSample()
        clock.advance(Duration.ofMinutes(10))
        for (body in listOf("{}", """{"Siri":{}}""", """{"Siri":{"ServiceDelivery":{"GeneralMessageDelivery":[]}}}""")) {
            server.enqueue(json(body))
            assertEquals(body, AlertRefreshResult.Failed(RefreshFailure.Server), forceRefresh())
            assertCacheIntact()
        }
    }

    @Test
    fun `reponse 200 corps illisible ou vide - cache conserve`() = runBlocking {
        loadSample()
        clock.advance(Duration.ofMinutes(10))
        server.enqueue(json("<html>maintenance</html>"))
        assertEquals(AlertRefreshResult.Failed(RefreshFailure.Server), forceRefresh())
        server.enqueue(json(""))
        assertEquals(AlertRefreshResult.Failed(RefreshFailure.Server), forceRefresh())
        assertCacheIntact()
    }

    private val emptyFalse = """{"Siri":{"ServiceDelivery":{"GeneralMessageDelivery":[{"ResponseTimestamp":"2026-12-15T12:10:00Z","Status":false,"GeneralMessage":[]}]}}}"""

    @Test
    fun `reponse 200 Status false sans message - refusee une fois (cache conserve), acceptee a la deuxieme consecutive`() = runBlocking {
        loadSample()
        clock.advance(Duration.ofMinutes(10))
        server.enqueue(json(emptyFalse))
        assertEquals(AlertRefreshResult.Failed(RefreshFailure.Server), forceRefresh())
        assertCacheIntact()
        server.enqueue(json(emptyFalse))
        assertEquals(AlertRefreshResult.Refreshed(0), forceRefresh())
        assertTrue(cache.observe().first().alerts.isEmpty())
    }

    @Test
    fun `le compteur de reponses vides est remis a zero par une reponse non vide`() = runBlocking {
        loadSample()
        clock.advance(Duration.ofMinutes(10))
        server.enqueue(json(emptyFalse))
        assertEquals(AlertRefreshResult.Failed(RefreshFailure.Server), forceRefresh())
        server.enqueue(json(TestResources.example("general-message.json"))) // réponse non vide : remise à zéro
        assertEquals(AlertRefreshResult.Refreshed(3), forceRefresh())
        clock.advance(Duration.ofMinutes(10))
        server.enqueue(json(emptyFalse)) // de nouveau la première : refusée
        assertEquals(AlertRefreshResult.Failed(RefreshFailure.Server), forceRefresh())
        assertEquals(3, cache.observe().first().alerts.size)
    }

    @Test
    fun `reponse 200 avec ErrorCondition - cache conserve, jamais acceptee meme repetee`() = runBlocking {
        loadSample()
        clock.advance(Duration.ofMinutes(10))
        val error = """{"Siri":{"ServiceDelivery":{"GeneralMessageDelivery":[{"ResponseTimestamp":"2026-12-15T12:10:00Z","Status":false,"ErrorCondition":{"OtherError":{}},"GeneralMessage":[]}]}}}"""
        repeat(3) {
            server.enqueue(json(error))
            assertEquals(AlertRefreshResult.Failed(RefreshFailure.Server), forceRefresh())
        }
        assertCacheIntact()
    }

    @Test
    fun `le mapping s'execute sur le repartiteur injecte, pas sur l'appelant`() = runBlocking {
        var dispatched = 0
        val counting = object : kotlinx.coroutines.CoroutineDispatcher() {
            override fun dispatch(context: kotlin.coroutines.CoroutineContext, block: Runnable) {
                dispatched++
                kotlinx.coroutines.Dispatchers.Default.dispatch(context, block)
            }
        }
        server.enqueue(json(TestResources.example("general-message.json")))
        assertEquals(3, AlertRepository(api, counting).fetchAlerts().alerts.size)
        assertTrue(dispatched >= 1)
    }

    @Test
    fun `ValidUntilTime illisible journalise via Log`() = runBlocking {
        org.robolectric.shadows.ShadowLog.clear()
        server.enqueue(
            json(
                """{"Siri":{"ServiceDelivery":{"GeneralMessageDelivery":[{"ResponseTimestamp":"2026-12-15T12:10:00Z","GeneralMessage":[
                {"InfoMessageIdentifier":{"value":"casse"},"InfoChannelRef":{"value":"Perturbation"},"ValidUntilTime":"demain","Content":{"LineRef":[{"value":"L1"}]}}
                ]}]}}}""",
            ),
        )
        AlertRepository(api).fetchAlerts()
        val logs = org.robolectric.shadows.ShadowLog.getLogsForTag("AlertRepository")
        assertEquals(1, logs.size)
        assertEquals(android.util.Log.WARN, logs.single().type)
    }

    @Test
    fun `erreur HTTP 500 et coupure reseau - cache conserve, classes serveur et reseau`() = runBlocking {
        loadSample()
        clock.advance(Duration.ofMinutes(10))
        repeat(2) { server.enqueue(MockResponse().setResponseCode(500)) }
        assertEquals(AlertRefreshResult.Failed(RefreshFailure.Server), forceRefresh())
        server.shutdown() // plus personne ne répond : connexion refusée
        assertEquals(AlertRefreshResult.Failed(RefreshFailure.Network), forceRefresh())
        assertCacheIntact()
    }

    @Test
    fun `jeu valide sans aucun message remplace le cache`() = runBlocking {
        loadSample()
        clock.advance(Duration.ofMinutes(10))
        server.enqueue(json("""{"Siri":{"ServiceDelivery":{"GeneralMessageDelivery":[{"ResponseTimestamp":"2026-12-15T12:10:00Z","Status":true,"GeneralMessage":[]}]}}}"""))
        assertEquals(AlertRefreshResult.Refreshed(0), refresh())
        val state = cache.observe().first()
        assertTrue(state.alerts.isEmpty())
        assertEquals(clock.now, state.fetchedAt)
    }

    @Test
    fun `jeu dont tous les messages sont echus - remplace le cache puis purge`() = runBlocking {
        loadSample()
        clock.advance(Duration.ofMinutes(10))
        server.enqueue(
            json(
                """{"Siri":{"ServiceDelivery":{"GeneralMessageDelivery":[{"ResponseTimestamp":"2026-12-15T12:10:00Z","GeneralMessage":[
                {"InfoMessageIdentifier":{"value":"vieux"},"InfoChannelRef":{"value":"Perturbation"},"ValidUntilTime":"2026-12-01T00:00:00Z","Content":{"LineRef":[{"value":"L1"}]}}
                ]}]}}}""",
            ),
        )
        assertEquals(AlertRefreshResult.Refreshed(1), refresh())
        assertTrue(cache.observe().first().alerts.isEmpty()) // purgé juste après l'écriture
    }
}
