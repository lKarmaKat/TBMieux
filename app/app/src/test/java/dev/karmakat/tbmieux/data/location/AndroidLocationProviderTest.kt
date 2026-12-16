package dev.karmakat.tbmieux.data.location

import android.Manifest
import android.app.Application
import android.content.Context
import android.location.Location
import android.location.LocationManager
import androidx.test.core.app.ApplicationProvider
import dev.karmakat.tbmieux.domain.LocationResult
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.runBlocking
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

    @Test
    fun `fournisseur actif mais muet - le delai borne l'attente, Unavailable`() = runBlocking {
        shadowOf(application).grantPermissions(Manifest.permission.ACCESS_COARSE_LOCATION)
        shadow.setProviderEnabled(LocationManager.NETWORK_PROVIDER, true)
        val started = System.nanoTime()
        val result = provider(timeoutMillis = 200).currentLocation()
        assertEquals(LocationResult.Unavailable, result)
        assertTrue("l'attente est bornée", (System.nanoTime() - started) / 1_000_000 < 5_000)
    }

    @Test
    fun `annulation propagee - la demande en cours est annulee, jamais avalee`() = runBlocking {
        shadowOf(application).grantPermissions(Manifest.permission.ACCESS_COARSE_LOCATION)
        shadow.setProviderEnabled(LocationManager.NETWORK_PROVIDER, true)
        val job = async(Dispatchers.Default, start = CoroutineStart.DEFAULT) { provider(timeoutMillis = 60_000).currentLocation() }
        kotlinx.coroutines.delay(100)
        job.cancelAndJoin()
        assertTrue(job.isCancelled)
    }
}
