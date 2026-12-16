package dev.karmakat.tbmieux.ui.map

import java.io.IOException
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.SocketPolicy
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** Téléchargement du style de carte et relevé des échecs (aucun réseau réel : serveur local). */
class MapHttpTest {
    private val server = MockWebServer()

    @Before
    fun setUp() {
        server.start()
        MapDiagnostics.clear()
    }

    @After
    fun tearDown() {
        server.shutdown()
        MapDiagnostics.clear()
    }

    private val client get() = MapHttp.newClient(userAgent = "TBMieux/test (Android)")

    @Test
    fun `le style est telecharge avec le User-Agent de l'application`() {
        server.enqueue(MockResponse().setBody("""{"version":8,"layers":[]}"""))
        val json = MapHttp.fetchText(client, server.url("/styles/liberty").toString())
        assertEquals("""{"version":8,"layers":[]}""", json)
        assertEquals("TBMieux/test (Android)", server.takeRequest().getHeader("User-Agent"))
        assertNull(MapDiagnostics.lastIssue)
    }

    @Test
    fun `un HTTP en erreur leve une exception et la cause est relevee`() {
        server.enqueue(MockResponse().setResponseCode(429))
        val error = runCatching { MapHttp.fetchText(client, server.url("/styles/liberty").toString()) }.exceptionOrNull()
        assertTrue(error is IOException)
        assertEquals("HTTP 429", error?.message)
        assertEquals("${server.hostName} : HTTP 429", MapDiagnostics.lastIssue)
    }

    @Test
    fun `une tuile absente (404) n'est pas un probleme`() {
        server.enqueue(MockResponse().setResponseCode(404))
        runCatching { MapHttp.fetchText(client, server.url("/tuile").toString()) }
        assertNull(MapDiagnostics.lastIssue)
    }

    @Test
    fun `une coupure reseau est relevee avec sa nature`() {
        server.enqueue(MockResponse().setSocketPolicy(SocketPolicy.DISCONNECT_AT_START))
        val error = runCatching { MapHttp.fetchText(client, server.url("/styles/liberty").toString()) }.exceptionOrNull()
        assertNotNull(error)
        assertTrue(MapDiagnostics.lastIssue!!.startsWith("${server.hostName} : "))
    }

    @Test
    fun `une reponse vide est refusee`() {
        server.enqueue(MockResponse().setBody(" "))
        val error = runCatching { MapHttp.fetchText(client, server.url("/styles/liberty").toString()) }.exceptionOrNull()
        assertEquals("réponse vide", error?.message)
    }
}
