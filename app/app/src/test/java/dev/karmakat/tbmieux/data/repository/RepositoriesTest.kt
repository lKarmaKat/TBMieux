package dev.karmakat.tbmieux.data.repository

import android.content.Context
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.edit
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import app.cash.turbine.test
import dev.karmakat.tbmieux.TestResources
import dev.karmakat.tbmieux.data.api.TbmApi
import dev.karmakat.tbmieux.data.api.TbmApiException
import dev.karmakat.tbmieux.data.api.TbmApiFactory
import dev.karmakat.tbmieux.data.db.TbmDatabase
import java.io.File
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.SocketPolicy
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.SQLiteMode

@RunWith(RobolectricTestRunner::class)
@SQLiteMode(SQLiteMode.Mode.LEGACY)
class RepositoriesTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private lateinit var server: MockWebServer
    private lateinit var api: TbmApi
    private lateinit var db: TbmDatabase
    private lateinit var scope: CoroutineScope
    private val sleeps = mutableListOf<Long>()
    private val fixedClock = Clock.fixed(Instant.parse("2026-12-15T12:00:00Z"), ZoneOffset.UTC)

    @Before
    fun setUp() {
        server = MockWebServer().also { it.start() }
        val client = TbmApiFactory.createOkHttpClient("TBMieux/test", retryDelayMillis = 123, sleeper = { sleeps += it })
        api = TbmApiFactory.createApi(client, server.url("/utw/ws/siri/2.0/bordeaux/"))
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext<Context>(), TbmDatabase::class.java)
            .allowMainThreadQueries().build()
        scope = CoroutineScope(Dispatchers.IO)
    }

    @After
    fun tearDown() {
        scope.cancel()
        db.close()
        server.shutdown()
    }

    private fun json(body: String) = MockResponse().setHeader("Content-Type", "application/json").setBody(body)

    private val dataStore by lazy {
        PreferenceDataStoreFactory.create(scope = scope, produceFile = { File(tmp.root, "ds.preferences_pb") })
    }

    private fun referentielRepo(clock: Clock = fixedClock) = ReferentielRepository(api, db.referentielDao(), dataStore, clock)

    private suspend fun enqueueReferentiels() {
        server.enqueue(json(TestResources.example("lines-discovery.json")))
        server.enqueue(json(TestResources.example("stoppoints-discovery.json")))
    }

    // --- En-têtes, paramètres, retry -------------------------------------------------------

    @Test
    fun `fetchDepartures - en-tetes et parametres`() = runBlocking {
        server.enqueue(json(TestResources.example("stop-monitoring.json")))
        val batch = DepartureRepository(api).fetchDepartures("bordeaux:StopPoint:BP:279:LOC", "bordeaux:Line:01:LOC")
        assertEquals(4, batch.departures.size)
        val request = server.takeRequest()
        assertEquals("/utw/ws/siri/2.0/bordeaux/stop-monitoring.json", request.requestUrl!!.encodedPath)
        assertEquals("bordeaux:StopPoint:BP:279:LOC", request.requestUrl!!.queryParameter("MonitoringRef"))
        assertEquals("bordeaux:Line:01:LOC", request.requestUrl!!.queryParameter("LineRef"))
        assertEquals("opendata-bordeaux-metropole-flux-gtfs-rt", request.requestUrl!!.queryParameter("AccountKey"))
        assertEquals("application/json", request.getHeader("Accept"))
        assertEquals("TBMieux/test", request.getHeader("User-Agent"))
    }

    @Test
    fun `fetchDepartures - LineRef absent quand non fourni`() = runBlocking {
        server.enqueue(json(TestResources.example("stop-monitoring.json")))
        DepartureRepository(api).fetchDepartures("s")
        val url = server.takeRequest().requestUrl!!
        assertNull(url.queryParameter("LineRef"))
        assertEquals("s", url.queryParameter("MonitoringRef"))
    }

    @Test
    fun `source de rafraichissement - 200 casse classe serveur, jamais aucun passage`() {
        server.enqueue(json("{}"))
        val e = assertThrows(dev.karmakat.tbmieux.domain.DepartureFetchException::class.java) {
            runBlocking { DepartureRepository(api).asRefreshSource().fetch("s", null) }
        }
        assertEquals(dev.karmakat.tbmieux.domain.RefreshFailure.Server, e.failure)
    }

    @Test
    fun `source de rafraichissement - coupure reseau classee reseau`() {
        repeat(4) { server.enqueue(MockResponse().setSocketPolicy(SocketPolicy.DISCONNECT_AT_START)) }
        val n = assertThrows(dev.karmakat.tbmieux.domain.DepartureFetchException::class.java) {
            runBlocking { DepartureRepository(api).asRefreshSource().fetch("s", null) }
        }
        assertEquals(dev.karmakat.tbmieux.domain.RefreshFailure.Network, n.failure)
    }

    @Test
    fun `retry unique apres erreur reseau`() = runBlocking {
        server.enqueue(MockResponse().setSocketPolicy(SocketPolicy.DISCONNECT_AT_START))
        server.enqueue(json(TestResources.example("general-message.json")))
        val alerts = AlertRepository(api).fetchAlerts().alerts
        assertEquals(3, alerts.size)
        assertEquals(2, server.requestCount)
        assertEquals(listOf(123L), sleeps)
    }

    @Test
    fun `retry unique apres reponse 503`() = runBlocking {
        server.enqueue(MockResponse().setResponseCode(503))
        server.enqueue(json(TestResources.example("general-message.json")))
        assertEquals(3, AlertRepository(api).fetchAlerts().alerts.size)
        assertEquals(2, server.requestCount)
    }

    @Test
    fun `une seule nouvelle tentative puis exception controlee`() {
        repeat(3) { server.enqueue(MockResponse().setSocketPolicy(SocketPolicy.DISCONNECT_AT_START)) }
        val e = assertThrows(TbmApiException::class.java) {
            runBlocking { DepartureRepository(api).fetchDepartures("s") }
        }
        assertEquals(2, server.requestCount)
        assertTrue(e.message!!.contains("réseau"))
    }

    @Test
    fun `erreur HTTP 404 sans nouvelle tentative`() {
        server.enqueue(MockResponse().setResponseCode(404))
        val e = assertThrows(TbmApiException::class.java) {
            runBlocking { DepartureRepository(api).fetchDepartures("s") }
        }
        assertEquals(1, server.requestCount)
        assertTrue(e.message!!.contains("404"))
    }

    @Test
    fun `reponse illisible - exception controlee`() {
        server.enqueue(json("<html>pas du json</html>"))
        assertThrows(TbmApiException::class.java) { runBlocking { AlertRepository(api).fetchAlerts() } }
    }

    @Test
    fun `delai de lecture depasse - exception controlee`() {
        val client = TbmApiFactory.createOkHttpClient("TBMieux/test", sleeper = {})
            .newBuilder().readTimeout(200, java.util.concurrent.TimeUnit.MILLISECONDS).build()
        val slowApi = TbmApiFactory.createApi(client, server.url("/"))
        repeat(2) { server.enqueue(json("{}").setSocketPolicy(SocketPolicy.NO_RESPONSE)) }
        assertThrows(TbmApiException::class.java) { runBlocking { DepartureRepository(slowApi).fetchDepartures("s") } }
        assertEquals(2, server.requestCount)
    }

    @Test
    fun `fetchAlerts garde aussi les messages echus (le filtre actif releve de l'affichage)`() = runBlocking {
        val body = """{"Siri":{"ServiceDelivery":{"GeneralMessageDelivery":[{"ResponseTimestamp":"2026-12-15T12:00:00Z","GeneralMessage":[
          {"InfoMessageIdentifier":{"value":"expire"},"InfoChannelRef":{"value":"Perturbation"},"ValidUntilTime":"2026-12-15T11:59:59Z","Content":{"LineRef":[{"value":"L1"}]}},
          {"InfoMessageIdentifier":{"value":"sans-fin"},"InfoChannelRef":{"value":"Information"},"Content":{"LineRef":[{"value":"L1"}]}}
        ]}]}}}"""
        server.enqueue(json(body))
        assertEquals(listOf("expire", "sans-fin"), AlertRepository(api).fetchAlerts().alerts.map { it.id })
    }

    // --- Référentiels ----------------------------------------------------------------------

    @Test
    fun `refresh remplit la base et enregistre la date`() = runBlocking {
        val repo = referentielRepo()
        assertTrue(repo.isEmpty())
        repo.lastUpdated.test { assertNull(awaitItem()); cancelAndIgnoreRemainingEvents() }

        server.enqueue(json(TestResources.example("lines-discovery.json")))
        server.enqueue(json(TestResources.example("stoppoints-discovery.json")))
        repo.refresh()

        assertFalse(repo.isEmpty())
        assertEquals("/utw/ws/siri/2.0/bordeaux/lines-discovery.json", server.takeRequest().requestUrl!!.encodedPath)
        assertEquals("/utw/ws/siri/2.0/bordeaux/stoppoints-discovery.json", server.takeRequest().requestUrl!!.encodedPath)
        repo.lineCount.test { assertEquals(2, awaitItem()); cancelAndIgnoreRemainingEvents() }
        repo.stopPointCount.test { assertEquals(3, awaitItem()); cancelAndIgnoreRemainingEvents() }
        repo.lastUpdated.test { assertEquals(fixedClock.instant(), awaitItem()); cancelAndIgnoreRemainingEvents() }
        assertEquals(listOf("bordeaux:StopPoint:BP:BEPIS66:LOC"), db.referentielDao().searchAreas("EPIS").map { it.areaRef })
    }

    @Test
    fun `refresh en echec laisse la base et la date inchangees`() = runBlocking {
        val repo = referentielRepo()
        server.enqueue(json(TestResources.example("lines-discovery.json")))
        server.enqueue(json(TestResources.example("stoppoints-discovery.json")))
        repo.refresh()

        // Lignes OK mais arrêts en erreur réseau (deux tentatives) : rien ne change.
        server.enqueue(json(TestResources.example("lines-discovery.json")))
        repeat(2) { server.enqueue(MockResponse().setSocketPolicy(SocketPolicy.DISCONNECT_AT_START)) }
        assertThrows(TbmApiException::class.java) { runBlocking { repo.refresh() } }
        assertEquals(3, db.referentielDao().countStopPoints())

        // Réponse vide : refusée, le cache n'est pas vidé.
        server.enqueue(json("""{"Siri":{"LinesDelivery":{"AnnotatedLineRef":[]}}}"""))
        server.enqueue(json("""{"Siri":{"StopPointsDelivery":{"AnnotatedStopPointRef":[]}}}"""))
        assertThrows(TbmApiException::class.java) { runBlocking { repo.refresh() } }
        assertEquals(2, db.referentielDao().countLines())
        assertEquals(3, db.referentielDao().countStopPoints())
    }

    private fun linesJson(count: Int): String {
        val items = (1..count).joinToString(",") { n ->
            """{"LineRef":{"value":"bordeaux:Line:$n:LOC"},"LineName":[{"value":"Ligne $n","lang":"fr"}],"Destinations":[],"LineCode":{"value":"$n","lang":"fr"}}"""
        }
        return """{"Siri":{"LinesDelivery":{"ResponseTimestamp":"2026-12-15T12:04:43Z","Version":"2.0","Status":true,"AnnotatedLineRef":[$items]}}}"""
    }

    @Test
    fun `refresh tronque - moins de 50 pour cent des lignes - refuse, cache et date conserves`() = runBlocking {
        val repo = referentielRepo()
        server.enqueue(json(linesJson(8)))
        server.enqueue(json(TestResources.example("stoppoints-discovery.json")))
        repo.refresh()
        assertEquals(8, db.referentielDao().countLines())

        server.enqueue(json(linesJson(3)))
        server.enqueue(json(TestResources.example("stoppoints-discovery.json")))
        assertThrows(TbmApiException::class.java) { runBlocking { repo.refresh() } }
        assertEquals("cache non vidé", 8, db.referentielDao().countLines())
        assertEquals(3, db.referentielDao().countStopPoints())

        // Exactement 50 % : accepté.
        server.enqueue(json(linesJson(4)))
        server.enqueue(json(TestResources.example("stoppoints-discovery.json")))
        repo.refresh()
        assertEquals(4, db.referentielDao().countLines())
    }

    @Test
    fun `seuil de plausibilite`() {
        assertTrue("cache vide : tout est accepté", ReferentielRepository.isPlausibleUpdate(0, 1))
        assertTrue(ReferentielRepository.isPlausibleUpdate(200, 100))
        assertFalse(ReferentielRepository.isPlausibleUpdate(200, 99))
        assertTrue(ReferentielRepository.isPlausibleUpdate(5_200, 6_000))
        assertFalse(ReferentielRepository.isPlausibleUpdate(5_200, 10))
    }

    @Test
    fun `needsRefresh - base vide puis a jour puis trop vieux`() = runBlocking {
        assertTrue(referentielRepo().needsRefresh())            // base vide
        enqueueReferentiels()
        referentielRepo().refresh()
        assertFalse(referentielRepo().needsRefresh())           // à jour
        val sixDays = Clock.fixed(fixedClock.instant().plusSeconds(6 * 86_400L), ZoneOffset.UTC)
        val eightDays = Clock.fixed(fixedClock.instant().plusSeconds(8 * 86_400L), ZoneOffset.UTC)
        assertFalse(referentielRepo(sixDays).needsRefresh())
        assertTrue(referentielRepo(eightDays).needsRefresh())   // plus de 7 jours
    }

    @Test
    fun `needsRefresh - version de normalisation differente ou date absente`() = runBlocking {
        enqueueReferentiels()
        referentielRepo().refresh()
        val versionKey = androidx.datastore.preferences.core.intPreferencesKey("referentiel_normalization_version")
        val dateKey = androidx.datastore.preferences.core.longPreferencesKey("referentiel_last_updated_epoch_ms")
        dataStore.edit { it[versionKey] = 1 }
        assertTrue(referentielRepo().needsRefresh())
        // Un nouveau refresh réenregistre la version courante.
        enqueueReferentiels()
        referentielRepo().refresh()
        assertFalse(referentielRepo().needsRefresh())
        dataStore.edit { it.remove(dateKey) }
        assertTrue(referentielRepo().needsRefresh())
    }

    // --- Données réelles complètes (optionnel) -----------------------------------------------

    @Test
    fun `donnees reelles completes`() = runBlocking {
        val lines = TestResources.realData("/tmp/lines.json")
        val stops = TestResources.realData("/tmp/stops.json")
        val msg = TestResources.realData("/tmp/msg.json")
        val mon = TestResources.realData("/tmp/mon.json")
        org.junit.Assume.assumeTrue("copies réelles absentes", lines != null && stops != null && msg != null && mon != null)

        server.enqueue(json(lines!!.readText()))
        server.enqueue(MockResponse().setHeader("Content-Type", "application/json").setBody(okio.Buffer().write(stops!!.readBytes())))
        val repo = referentielRepo()
        val t0 = System.nanoTime()
        repo.refresh()
        val ms = (System.nanoTime() - t0) / 1_000_000
        val dao = db.referentielDao()
        val nbLines = dao.countLines()
        val nbStops = dao.countStopPoints()
        val nbAreas = dao.countAreas()
        val noDirections = dao.allLines().count { dao.directionsOfLine(it.lineRef).isEmpty() }
        println("DONNEES REELLES : lignes=$nbLines arrêts=$nbStops zones=$nbAreas lignes-sans-direction=$noDirections refresh=${ms} ms")
        assertEquals(202, nbLines)
        assertEquals(5239, nbStops)
        assertTrue("zones=$nbAreas", nbAreas in 2160..2200)
        assertEquals(74, noDirections)

        server.enqueue(json(msg!!.readText()))
        val alerts = AlertRepository(api).fetchAlerts().alerts
        println("DONNEES REELLES : lignes (message, ligne)=${alerts.size}, messages=${alerts.map { it.id }.distinct().size}")
        assertEquals(77, alerts.map { it.id }.distinct().size)

        server.enqueue(json(mon!!.readText()))
        val batch = DepartureRepository(api).fetchDepartures("bordeaux:StopPoint:BP:279:LOC")
        println("DONNEES REELLES : passages=${batch.departures.size} (sans temps réel=${batch.departures.count { it.expectedAt == null }})")
        assertEquals(11, batch.departures.size)
    }
}
