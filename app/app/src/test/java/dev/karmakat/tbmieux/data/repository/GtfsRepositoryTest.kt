package dev.karmakat.tbmieux.data.repository

import android.content.Context
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import dev.karmakat.tbmieux.data.api.TbmApiFactory
import dev.karmakat.tbmieux.data.db.GtfsLineShapeEntity
import dev.karmakat.tbmieux.data.db.GtfsRouteEntity
import dev.karmakat.tbmieux.data.db.GtfsStopEntity
import dev.karmakat.tbmieux.data.db.TbmDatabase
import dev.karmakat.tbmieux.data.gtfs.GtfsFormatException
import dev.karmakat.tbmieux.domain.GeoPoint
import dev.karmakat.tbmieux.domain.Wheelchair
import dev.karmakat.tbmieux.testutil.GtfsSample
import dev.karmakat.tbmieux.testutil.TestClock
import java.io.File
import java.io.IOException
import java.time.Duration
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okio.Buffer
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

/** Téléchargement, validation et remplacement du GTFS : serveur local uniquement, jamais le réseau réel. */
@RunWith(RobolectricTestRunner::class)
@SQLiteMode(SQLiteMode.Mode.LEGACY)
class GtfsRepositoryTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private lateinit var server: MockWebServer
    private lateinit var db: TbmDatabase
    private lateinit var scope: CoroutineScope
    private lateinit var repo: GtfsRepository
    private val clock = TestClock()

    @Before
    fun setUp() {
        server = MockWebServer().also { it.start() }
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext<Context>(), TbmDatabase::class.java)
            .allowMainThreadQueries().build()
        scope = CoroutineScope(Dispatchers.IO)
        repo = newRepo()
    }

    private fun newRepo(embedded: Boolean = true) = GtfsRepository(
        client = TbmApiFactory.createGtfsOkHttpClient("TBMieux/test"),
        dao = db.gtfsDao(),
        dataStore = PreferenceDataStoreFactory.create(scope = scope, produceFile = { File(tmp.root, "gtfs-${System.nanoTime()}.preferences_pb") }),
        clock = clock,
        cacheDir = tmp.newFolder(),
        url = server.url("/gtfs.zip").toString(),
        embedded = if (embedded) ({ GtfsSample.files() }) else null,
    )

    @After
    fun tearDown() {
        scope.cancel()
        db.close()
        server.shutdown()
    }

    private fun zipResponse(zip: ByteArray = GtfsSample.zip(), etag: String? = "\"v1\"") =
        MockResponse().setBody(Buffer().write(zip)).also { r -> etag?.let { r.setHeader("ETag", it) }; r.setHeader("Last-Modified", "Mon, 14 Dec 2026 03:51:00 GMT") }

    private fun counts() = runBlocking { Triple(db.gtfsDao().countRoutes(), db.gtfsDao().countQuays(), db.gtfsDao().countTracedShapes()) }

    @Test
    fun `premier telechargement - donnees stockees, User-Agent propre et couleurs lisibles`() = runBlocking {
        server.enqueue(zipResponse())
        assertEquals(GtfsRefreshOutcome.Updated, repo.refresh())
        val (routes, quays, shapes) = counts()
        assertEquals(3, routes)
        assertTrue(quays > 100)
        assertEquals(6, shapes)
        val request = server.takeRequest()
        assertEquals("TBMieux/test", request.getHeader("User-Agent"))
        assertNull("pas de requete conditionnelle quand la base est vide", request.getHeader("If-None-Match"))
        assertEquals("00B1EB", repo.routeColors().getValue("bordeaux:Line:01:LOC").backgroundHex)
        assertTrue(repo.shape("bordeaux:Line:34:LOC", "0").size >= 2)
        assertEquals("MERIGNAC BEAUDESERT", repo.headsign("bordeaux:Line:01:LOC", "0"))
        assertEquals(GtfsRepository.SOURCE_NETWORK, repo.source())
        assertFalse(repo.needsRefresh())
    }

    @Test
    fun `une verification par jour au plus - la seconde est ignoree sans requete`() = runBlocking {
        server.enqueue(zipResponse())
        repo.refresh()
        clock.advance(Duration.ofHours(23))
        assertEquals(GtfsRefreshOutcome.Skipped, repo.refresh())
        assertEquals(1, server.requestCount)
        clock.advance(Duration.ofHours(2))
        assertTrue(repo.needsRefresh())
    }

    @Test
    fun `apres un jour la requete est conditionnelle et un 304 conserve les donnees`() = runBlocking {
        server.enqueue(zipResponse())
        repo.refresh()
        server.takeRequest()
        clock.advance(Duration.ofDays(1))
        server.enqueue(MockResponse().setResponseCode(304))
        assertEquals(GtfsRefreshOutcome.NotModified, repo.refresh())
        val conditional = server.takeRequest()
        assertEquals("\"v1\"", conditional.getHeader("If-None-Match"))
        assertEquals("Mon, 14 Dec 2026 03:51:00 GMT", conditional.getHeader("If-Modified-Since"))
        assertEquals(6, counts().third)
        // La date de vérification est mise à jour : pas de nouvelle requête avant un jour.
        assertEquals(GtfsRefreshOutcome.Skipped, repo.refresh())
        assertEquals(2, server.requestCount)
    }

    @Test
    fun `force ignore le plafond quotidien`() = runBlocking {
        server.enqueue(zipResponse())
        repo.refresh()
        server.enqueue(zipResponse())
        assertEquals(GtfsRefreshOutcome.Updated, repo.refresh(force = true))
        assertEquals(2, server.requestCount)
    }

    private fun assertCacheIntact(before: Triple<Int, Int, Int>) {
        assertEquals("le cache ne doit jamais être vidé ni modifié", before, counts())
    }

    @Test
    fun `reponse HTML au lieu d'un zip - le cache est conserve`() = runBlocking {
        server.enqueue(zipResponse())
        repo.refresh()
        val before = counts()
        clock.advance(Duration.ofDays(2))
        server.enqueue(MockResponse().setBody("<html>Maintenance</html>"))
        assertThrows(GtfsFormatException::class.java) { runBlocking { repo.refresh() } }
        assertCacheIntact(before)
        assertFalse("l'echec est une tentative : pas de nouvelle requete avant 24 h", repo.needsRefresh())
        assertEquals(GtfsRefreshOutcome.Skipped, repo.refresh())
        assertEquals(2, server.requestCount)
        clock.advance(Duration.ofHours(25))
        assertTrue(repo.needsRefresh())
    }

    @Test
    fun `une tentative en echec HTTP ou coupure compte aussi pour le plafond quotidien`() = runBlocking {
        server.enqueue(zipResponse())
        repo.refresh()
        clock.advance(Duration.ofDays(2))
        server.enqueue(MockResponse().setResponseCode(503))
        assertThrows(IOException::class.java) { runBlocking { repo.refresh() } }
        assertFalse(repo.needsRefresh())
        assertEquals(GtfsRefreshOutcome.Skipped, repo.refresh())
        clock.advance(Duration.ofHours(25))
        server.enqueue(zipResponse().apply { socketPolicy = okhttp3.mockwebserver.SocketPolicy.DISCONNECT_DURING_RESPONSE_BODY })
        assertThrows(IOException::class.java) { runBlocking { repo.refresh() } }
        assertFalse(repo.needsRefresh())
        assertEquals(GtfsRefreshOutcome.Skipped, repo.refresh())
        assertEquals(3, server.requestCount)
    }

    @Test
    fun `un echec garde l'ETag - la requete suivante reste conditionnelle`() = runBlocking {
        server.enqueue(zipResponse())
        repo.refresh()
        server.takeRequest()
        clock.advance(Duration.ofDays(2))
        server.enqueue(MockResponse().setResponseCode(500))
        assertThrows(IOException::class.java) { runBlocking { repo.refresh() } }
        server.takeRequest()
        clock.advance(Duration.ofDays(2))
        server.enqueue(MockResponse().setResponseCode(304))
        repo.refresh()
        assertEquals("\"v1\"", server.takeRequest().getHeader("If-None-Match"))
    }

    @Test
    fun `sans aucune donnee - reessai possible mais plafonne par jour`() = runBlocking {
        assertTrue(repo.needsRefresh())
        repeat(GtfsRepository.MAX_EMPTY_ATTEMPTS_PER_DAY) {
            server.enqueue(MockResponse().setResponseCode(500))
            assertTrue(repo.needsRefresh())
            assertThrows(IOException::class.java) { runBlocking { repo.refresh() } }
            clock.advance(Duration.ofMinutes(10))
        }
        assertFalse("plafond atteint", repo.needsRefresh())
        assertEquals(GtfsRefreshOutcome.Skipped, repo.refresh())
        assertEquals(GtfsRepository.MAX_EMPTY_ATTEMPTS_PER_DAY, server.requestCount)
        clock.advance(Duration.ofHours(25))
        assertTrue("nouvelle fenetre de 24 h", repo.needsRefresh())
        server.enqueue(zipResponse())
        assertEquals(GtfsRefreshOutcome.Updated, repo.refresh())
    }

    @Test
    fun `l'extrait embarque puis un echec reseau - une tentative par jour`() = runBlocking {
        repo.loadEmbeddedIfEmpty()
        assertTrue(repo.needsRefresh())
        server.enqueue(MockResponse().setResponseCode(500))
        assertThrows(IOException::class.java) { runBlocking { repo.refresh() } }
        assertFalse(repo.needsRefresh())
    }

    @Test
    fun `zip sans trips ou sans trace - le cache est conserve`() = runBlocking {
        server.enqueue(zipResponse())
        repo.refresh()
        val before = counts()
        clock.advance(Duration.ofDays(2))
        server.enqueue(zipResponse(GtfsSample.zip(mapOf("trips.txt" to null))))
        assertThrows(GtfsFormatException::class.java) { runBlocking { repo.refresh() } }
        clock.advance(Duration.ofDays(1))
        server.enqueue(zipResponse(GtfsSample.zip(mapOf("shapes.txt" to "shape_id,shape_pt_lat,shape_pt_lon\n"))))
        assertThrows(GtfsFormatException::class.java) { runBlocking { repo.refresh() } }
        clock.advance(Duration.ofDays(1))
        server.enqueue(zipResponse(GtfsSample.zip(mapOf("routes.txt" to "route_id,route_short_name\n"))))
        assertThrows(GtfsFormatException::class.java) { runBlocking { repo.refresh() } }
        assertCacheIntact(before)
    }

    @Test
    fun `erreur HTTP 500 ou 404 - IOException et cache conserve`() = runBlocking {
        server.enqueue(zipResponse())
        repo.refresh()
        val before = counts()
        clock.advance(Duration.ofDays(2))
        server.enqueue(MockResponse().setResponseCode(500))
        assertThrows(IOException::class.java) { runBlocking { repo.refresh() } }
        clock.advance(Duration.ofDays(1))
        server.enqueue(MockResponse().setResponseCode(404).setBody("introuvable"))
        assertThrows(IOException::class.java) { runBlocking { repo.refresh() } }
        assertCacheIntact(before)
    }

    @Test
    fun `archive tronquee mais valide - refusee, le cache sain est conserve`() = runBlocking {
        server.enqueue(zipResponse())
        repo.refresh()
        val before = counts()
        clock.advance(Duration.ofDays(2))
        // Un quai seulement sur ~390 : syntaxiquement valide mais invraisemblable.
        val tiny = GtfsSample.zip(
            mapOf(
                "stops.txt" to "stop_id,stop_name,stop_lat,stop_lon,location_type,parent_station\nZ,Zone,44.8,-0.6,1,\nQ,Quai,44.8,-0.6,0,Z\n",
            ),
        )
        server.enqueue(zipResponse(tiny))
        val e = assertThrows(GtfsFormatException::class.java) { runBlocking { repo.refresh() } }
        assertTrue(e.message!!.contains("tronqué"))
        assertCacheIntact(before)
    }

    @Test
    fun `connexion coupee en cours de telechargement - cache conserve`() = runBlocking {
        server.enqueue(zipResponse())
        repo.refresh()
        val before = counts()
        clock.advance(Duration.ofDays(2))
        server.enqueue(zipResponse().apply { socketPolicy = okhttp3.mockwebserver.SocketPolicy.DISCONNECT_DURING_RESPONSE_BODY })
        assertThrows(IOException::class.java) { runBlocking { repo.refresh() } }
        assertCacheIntact(before)
    }

    @Test
    fun `un nouveau GTFS valide remplace l'ancien`() = runBlocking {
        server.enqueue(zipResponse())
        repo.refresh()
        clock.advance(Duration.ofDays(2))
        val onlyLine34 = GtfsSample.text("routes.txt").lines().filter { it.isBlank() || it.startsWith("route_id") || it.startsWith("34,") }.joinToString("\n")
        server.enqueue(zipResponse(GtfsSample.zip(mapOf("routes.txt" to onlyLine34)), etag = "\"v2\""))
        // Trois lignes -> une : sous le seuil de 50 % sur les lignes, refusé (plausibilité).
        assertThrows(GtfsFormatException::class.java) { runBlocking { repo.refresh() } }
        clock.advance(Duration.ofDays(1))
        val twoLines = GtfsSample.text("routes.txt").lines().filter { !it.startsWith("59,") }.joinToString("\n")
        server.enqueue(zipResponse(GtfsSample.zip(mapOf("routes.txt" to twoLines)), etag = "\"v2\""))
        assertEquals(GtfsRefreshOutcome.Updated, repo.refresh())
        assertEquals(2, counts().first)
    }

    @Test
    fun `repli embarque - importe quand la base est vide, jamais par-dessus des donnees existantes`() = runBlocking {
        assertTrue(repo.isEmpty())
        assertTrue(repo.loadEmbeddedIfEmpty())
        assertEquals(GtfsRepository.SOURCE_EMBEDDED, repo.source())
        assertEquals(3, counts().first)
        assertTrue("l'extrait embarqué ne dispense pas du téléchargement", repo.needsRefresh())
        assertFalse(repo.loadEmbeddedIfEmpty())
        assertFalse(newRepo(embedded = false).loadEmbeddedIfEmpty())
    }

    @Test
    fun `le telechargement remplace l'extrait embarque meme tres different`() = runBlocking {
        repo.loadEmbeddedIfEmpty()
        val twoLines = GtfsSample.text("routes.txt").lines().filter { !it.startsWith("59,") }.joinToString("\n")
        server.enqueue(zipResponse(GtfsSample.zip(mapOf("routes.txt" to twoLines))))
        assertEquals(GtfsRefreshOutcome.Updated, repo.refresh())
        assertEquals(GtfsRepository.SOURCE_NETWORK, repo.source())
        assertNull("pas de requete conditionnelle sur l'extrait embarque", server.takeRequest().getHeader("If-None-Match"))
    }

    @Test
    fun `l'accessibilite et les traces inconnus donnent des valeurs neutres`() = runBlocking {
        assertEquals(Wheelchair.Unknown, repo.wheelchair("bordeaux:StopPoint:BP:nope:LOC"))
        assertEquals(emptyList<GeoPoint>(), repo.shape("bordeaux:Line:999:LOC", "0"))
        assertNull(repo.headsign("bordeaux:Line:999:LOC", "0"))
        assertTrue(repo.routeColors().isEmpty())
    }

    @Test
    fun `le remplacement est transactionnel - une erreur au milieu laisse l'ancien contenu`() = runBlocking {
        val dao = db.gtfsDao()
        val route = GtfsRouteEntity("bordeaux:Line:01:LOC", "01", "1", "00B1EB", "FFFFFF", 3)
        val stop = GtfsStopEntity("bordeaux:StopPoint:BP:1:LOC", "z", "Un", 44.8, -0.6, 0, 1)
        val shape = GtfsLineShapeEntity("bordeaux:Line:01:LOC", "0", "T", 2, byteArrayOf(1, 2))
        dao.replaceAll(listOf(route), listOf(stop), listOf(shape))
        // Deux tracés de même clé : l'insertion échoue après la suppression de l'ancien contenu.
        assertThrows(Exception::class.java) {
            runBlocking { dao.replaceAll(listOf(route.copy(shortName = "X")), listOf(stop), listOf(shape, shape)) }
        }
        assertEquals("1", dao.allRoutes().single().shortName)
        assertEquals(1, dao.countQuays())
        assertEquals(1, dao.countTracedShapes())
    }
}
