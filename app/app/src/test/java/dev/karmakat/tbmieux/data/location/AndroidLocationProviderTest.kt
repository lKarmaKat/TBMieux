package dev.karmakat.tbmieux.data.location

import android.Manifest
import android.app.Application
import android.content.Context
import android.location.Location
import android.location.LocationManager
import androidx.test.core.app.ApplicationProvider
import dev.karmakat.tbmieux.domain.LocationResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf

/** Fournisseur de position réel (`LocationManager` simulé par Robolectric : aucun capteur, aucun réseau). */
@RunWith(RobolectricTestRunner::class)
class AndroidLocationProviderTest {
    private val context: Context get() = ApplicationProvider.getApplicationContext()
    private val manager get() = context.getSystemService(LocationManager::class.java)
    private val shadow get() = shadowOf(manager)
    private val application get() = context as Application

    private fun provider(timeoutMillis: Long = 300) = AndroidLocationProvider(context, timeoutMillis, Dispatchers.Unconfined)

    private fun location(provider: String, lat: Double, lon: Double, accuracy: Float? = 20f) = Location(provider).apply {
        latitude = lat
        longitude = lon
        if (accuracy != null) this.accuracy = accuracy
        time = System.currentTimeMillis()
        elapsedRealtimeNanos = android.os.SystemClock.elapsedRealtimeNanos()
    }

    @Before
    fun setUp() {
        shadow.setLocationEnabled(true)
    }

    @Test
    fun `permission absente - PermissionDenied, aucune position lue`() = runBlocking {
        shadowOf(application).denyPermissions(Manifest.permission.ACCESS_COARSE_LOCATION, Manifest.permission.ACCESS_FINE_LOCATION)
        shadow.setProviderEnabled(LocationManager.NETWORK_PROVIDER, true)
        assertEquals(LocationResult.PermissionDenied, provider().currentLocation())
    }

    @Test
    fun `localisation desactivee dans les reglages - Disabled`() = runBlocking {
        shadowOf(application).grantPermissions(Manifest.permission.ACCESS_COARSE_LOCATION)
        shadow.setLocationEnabled(false)
        assertEquals(LocationResult.Disabled, provider().currentLocation())
    }

    @Test
    fun `position approximative - le fournisseur reseau repond, precision relayee`() = runBlocking {
        shadowOf(application).grantPermissions(Manifest.permission.ACCESS_COARSE_LOCATION)
        shadow.setProviderEnabled(LocationManager.NETWORK_PROVIDER, true)
        shadow.setLastKnownLocation(LocationManager.NETWORK_PROVIDER, location(LocationManager.NETWORK_PROVIDER, 44.8401, -0.6402, 35f))
        val result = provider().currentLocation()
        assertTrue("obtenu : $result", result is LocationResult.Found)
        val fix = (result as LocationResult.Found).fix
        assertEquals(44.8401, fix.point.latitude, 1e-6)
        assertEquals(-0.6402, fix.point.longitude, 1e-6)
        assertEquals(35f, fix.accuracyMeters)
    }

    @Test
    fun `sans precision connue - accuracyMeters est nul`() = runBlocking {
        shadowOf(application).grantPermissions(Manifest.permission.ACCESS_COARSE_LOCATION)
        shadow.setProviderEnabled(LocationManager.NETWORK_PROVIDER, true)
        shadow.setLastKnownLocation(LocationManager.NETWORK_PROVIDER, location(LocationManager.NETWORK_PROVIDER, 44.84, -0.64, accuracy = null))
        val result = provider().currentLocation()
        assertNull((result as LocationResult.Found).fix.accuracyMeters)
    }

    @Test
    fun `aucun fournisseur actif - Unavailable`() = runBlocking {
        shadowOf(application).grantPermissions(Manifest.permission.ACCESS_COARSE_LOCATION)
        shadow.setProviderEnabled(LocationManager.NETWORK_PROVIDER, false)
        shadow.setProviderEnabled(LocationManager.GPS_PROVIDER, false)
        assertEquals(LocationResult.Unavailable, provider().currentLocation())
    }

    private fun TestScope.testProvider(timeoutMillis: Long) =
        AndroidLocationProvider(context, timeoutMillis, StandardTestDispatcher(testScheduler))

    private fun requests(provider: String) = shadow.getLocationRequests(provider).size

    @Test
    fun `fournisseur muet - l'attente dure exactement le delai (temps virtuel), puis Unavailable`() = runTest {
        shadowOf(application).grantPermissions(Manifest.permission.ACCESS_COARSE_LOCATION)
        shadow.setProviderEnabled(LocationManager.NETWORK_PROVIDER, true)
        val job = async { testProvider(20_000).currentLocation() }
        runCurrent()
        assertEquals("la demande est posée", 1, requests(LocationManager.NETWORK_PROVIDER))
        advanceTimeBy(19_999)
        runCurrent()
        assertTrue("toujours en attente à 19,999 s", job.isActive)
        advanceTimeBy(1)
        runCurrent()
        assertEquals(LocationResult.Unavailable, job.await())
        assertEquals(20_000L, testScheduler.currentTime)
        assertEquals("la demande expirée est annulée", 0, requests(LocationManager.NETWORK_PROVIDER))
    }

    @Test
    fun `annulation propagee - le CancellationSignal de la demande en cours est annule, rien n'est avale`() = runTest {
        shadowOf(application).grantPermissions(Manifest.permission.ACCESS_COARSE_LOCATION)
        shadow.setProviderEnabled(LocationManager.NETWORK_PROVIDER, true)
        val job = async { testProvider(60_000).currentLocation() }
        runCurrent()
        assertEquals("demande en cours", 1, requests(LocationManager.NETWORK_PROVIDER))
        job.cancel()
        runCurrent()
        assertTrue(job.isCancelled)
        assertEquals("le signal a retiré la demande du système", 0, requests(LocationManager.NETWORK_PROVIDER))
    }

    @Test
    fun `repli fusionne puis reseau puis GPS, chacun avec sa part du delai, la premiere reponse gagne`() = runTest {
        shadowOf(application).grantPermissions(Manifest.permission.ACCESS_COARSE_LOCATION, Manifest.permission.ACCESS_FINE_LOCATION)
        val fused = LocationManager.FUSED_PROVIDER
        val network = LocationManager.NETWORK_PROVIDER
        val gps = LocationManager.GPS_PROVIDER
        listOf(fused, network, gps).forEach { shadow.setProviderEnabled(it, true) }
        val job = async { testProvider(3_000).currentLocation() }
        runCurrent()
        assertEquals(listOf(1, 0, 0), listOf(fused, network, gps).map(::requests))
        advanceTimeBy(1_001)
        runCurrent()
        assertEquals("fusionné abandonné, réseau essayé", listOf(0, 1, 0), listOf(fused, network, gps).map(::requests))
        advanceTimeBy(1_000)
        runCurrent()
        assertEquals("réseau abandonné, GPS essayé", listOf(0, 0, 1), listOf(fused, network, gps).map(::requests))
        shadow.simulateLocation(gps, location(gps, 44.83, -0.57, 8f))
        runCurrent()
        val result = job.await()
        assertTrue("obtenu : $result", result is LocationResult.Found)
        assertEquals(44.83, (result as LocationResult.Found).fix.point.latitude, 1e-6)
        assertEquals(8f, result.fix.accuracyMeters)
        assertEquals(0, requests(gps))
    }

    @Test
    fun `permission approximative seule - le GPS est exclu des fournisseurs essayes`() = runTest {
        shadowOf(application).grantPermissions(Manifest.permission.ACCESS_COARSE_LOCATION)
        shadowOf(application).denyPermissions(Manifest.permission.ACCESS_FINE_LOCATION)
        val network = LocationManager.NETWORK_PROVIDER
        val gps = LocationManager.GPS_PROVIDER
        shadow.setProviderEnabled(network, true)
        shadow.setProviderEnabled(gps, true)
        val job = async { testProvider(2_000).currentLocation() }
        runCurrent()
        assertEquals(1, requests(network))
        assertEquals(0, requests(gps))
        advanceTimeBy(2_000)
        runCurrent()
        assertEquals("seul le réseau a été essayé : tout le délai lui revient", LocationResult.Unavailable, job.await())
        assertEquals(0, requests(gps))
        assertEquals(2_000L, testScheduler.currentTime)
    }
}
