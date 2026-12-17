package dev.karmakat.tbmieux.data.api

import dev.karmakat.tbmieux.TestResources
import java.io.IOException
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import okhttp3.OkHttpClient
import okhttp3.Request
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class DemoApiInterceptorTest {
    private val now = Instant.parse("2027-03-04T08:30:00Z")
    private val clock = Clock.fixed(now, ZoneOffset.UTC)

    private fun client(enabled: Boolean, assets: (String) -> ByteArray? = { TestResources.example(it.substringAfter("demo/")).toByteArray() }) =
        OkHttpClient.Builder()
            .addInterceptor(DemoApiInterceptor({ enabled }, assets, clock))
            // Aucun accès réseau possible : si le mode démo laisse passer, la requête échoue ici.
            .addInterceptor { throw IOException("réseau interdit") }
            .build()

    private fun get(client: OkHttpClient, url: String) = client.newCall(Request.Builder().url(url).build()).execute()

    @Test fun `décale les horodatages sur maintenant`() {
        val body = get(client(true), "https://demo.invalid/siri/general-message.json").use { it.body!!.string() }
        assertTrue(body.contains("\"ResponseTimestamp\": \"2027-03-04T08:30:00Z\""))
        assertFalse(body.contains("2026-12-15"))
    }

    @Test fun `un arrêt demandé remplace l'arrêt de l'exemple`() {
        val body = get(client(true), "https://demo.invalid/siri/stop-monitoring.json?MonitoringRef=bordeaux:StopPoint:BP:9829:LOC").use { it.body!!.string() }
        assertFalse(body.contains("BP:279:LOC"))
        assertTrue(body.contains("BP:9829:LOC"))
    }

    @Test fun `inactif laisse passer vers le réseau`() {
        try {
            get(client(false), "https://demo.invalid/siri/lines-discovery.json")
            fail("la requête devait atteindre le réseau")
        } catch (e: IOException) {
            assertEquals("réseau interdit", e.message)
        }
    }

    @Test fun `le GTFS statique est refusé en mode démo`() {
        val response = get(client(true), "https://demo.invalid/gtfsfeed/static/bordeaux?apiKey=x")
        assertEquals(404, response.code)
    }

    @Test fun `décalage conserve les écarts entre horodatages`() {
        val out = DemoApiInterceptor.shiftTimestamps("""{"a":"2026-12-15T10:00:00Z","b":"2026-12-15T10:05:30Z"}""", now)
        assertEquals("""{"a":"2027-03-04T08:30:00Z","b":"2027-03-04T08:35:30Z"}""", out)
    }
}
