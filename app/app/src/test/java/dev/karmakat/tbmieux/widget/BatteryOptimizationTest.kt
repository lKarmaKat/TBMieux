package dev.karmakat.tbmieux.widget

import android.content.Context
import android.content.pm.PackageManager
import android.os.PowerManager
import android.provider.Settings
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.test.core.app.ApplicationProvider
import java.io.File
import java.time.Instant
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf

@RunWith(RobolectricTestRunner::class)
class BatteryOptimizationTest {

    private val context: Context get() = ApplicationProvider.getApplicationContext()

    @Test
    fun `detecte l'exemption d'optimisation de batterie`() {
        val helper = BatteryOptimizationHelper(context)
        assertFalse(helper.isIgnoringBatteryOptimizations())
        shadowOf(context.getSystemService(PowerManager::class.java)).setIgnoringBatteryOptimizations(context.packageName, true)
        assertTrue(helper.isIgnoringBatteryOptimizations())
    }

    @Test
    fun `l'intent ouvre la liste des exemptions sans demander la permission dediee`() {
        val helper = BatteryOptimizationHelper(context)
        assertEquals(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS, helper.settingsIntent().action)
        assertEquals(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, helper.appDetailsIntent().action)
        assertEquals("package:${context.packageName}", helper.appDetailsIntent().data.toString())
        val permissions = context.packageManager.getPackageInfo(context.packageName, PackageManager.GET_PERMISSIONS).requestedPermissions.orEmpty()
        assertFalse("REQUEST_IGNORE_BATTERY_OPTIMIZATIONS ne doit pas être demandée", "android.permission.REQUEST_IGNORE_BATTERY_OPTIMIZATIONS" in permissions)
        assertTrue("android.permission.INTERNET" in permissions)
    }

    @Test
    fun `openSettings lance l'ecran des reglages de batterie`() {
        assertTrue(BatteryOptimizationHelper(context).openSettings())
        assertEquals(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS, shadowOf(context as android.app.Application).nextStartedActivity.action)
    }

    @Test
    fun `regle du bandeau - widget configure, pas d'exemption, pas ecarte`() {
        assertTrue(shouldShowBatteryBanner(configuredWidgetCount = 1, exempt = false, dismissed = false))
        assertTrue(shouldShowBatteryBanner(3, exempt = false, dismissed = false))
        assertFalse("aucun widget", shouldShowBatteryBanner(0, exempt = false, dismissed = false))
        assertFalse("exemption accordée", shouldShowBatteryBanner(1, exempt = true, dismissed = false))
        assertFalse("écarté", shouldShowBatteryBanner(1, exempt = false, dismissed = true))
    }

    @Test
    fun `le bandeau ecarte est memorise dans les preferences`() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        try {
            val file = File.createTempFile("prefs", ".preferences_pb").also { it.delete(); it.deleteOnExit() }
            val store = PreferenceDataStoreFactory.create(scope = scope, produceFile = { file })
            val prefs = DataStoreBatteryBannerPreferences(store)
            assertFalse(prefs.dismissed.first())
            prefs.setDismissed()
            assertTrue(prefs.dismissed.first())
            // Une nouvelle instance relit la même valeur (survit à un redémarrage de l'application).
            assertTrue(DataStoreBatteryBannerPreferences(store).dismissed.first())
            // Révocation (réglages E5) : le bandeau peut de nouveau s'afficher, et cela aussi survit au redémarrage.
            prefs.clearDismissed()
            assertFalse(prefs.dismissed.first())
            assertFalse(DataStoreBatteryBannerPreferences(store).dismissed.first())
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun `le dernier appui du bouton est memorise avec son sort`() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        try {
            val file = File.createTempFile("click", ".preferences_pb").also { it.delete(); it.deleteOnExit() }
            val state = DataStoreWidgetRefreshState(PreferenceDataStoreFactory.create(scope = scope, produceFile = { file }))
            assertNull(state.lastClick())
            val at = Instant.parse("2026-12-16T17:51:00Z")
            state.recordClick(WidgetClickInfo(at, WidgetClickOutcome.RECEIVED))
            assertEquals(WidgetClickInfo(at, WidgetClickOutcome.RECEIVED), state.lastClick())
            state.recordClick(WidgetClickInfo(at, WidgetClickOutcome.IGNORED_BUSY))
            assertEquals(WidgetClickOutcome.IGNORED_BUSY, state.lastClick()!!.outcome)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun `l'indicateur d'actualisation est memorise puis efface`() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        try {
            val file = File.createTempFile("refresh", ".preferences_pb").also { it.delete(); it.deleteOnExit() }
            val state = DataStoreWidgetRefreshState(PreferenceDataStoreFactory.create(scope = scope, produceFile = { file }))
            assertNull(state.startedAt())
            val at = Instant.parse("2026-12-15T12:00:00Z")
            state.markStarted(at)
            assertEquals(at, state.startedAt())
            state.clear()
            assertNull(state.startedAt())
        } finally {
            scope.cancel()
        }
    }
}
