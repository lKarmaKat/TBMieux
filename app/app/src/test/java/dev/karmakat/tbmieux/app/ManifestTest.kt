package dev.karmakat.tbmieux.app

import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import androidx.test.core.app.ApplicationProvider
import dev.karmakat.tbmieux.MainActivity
import dev.karmakat.tbmieux.widget.TbmieuxWidgetReceiver
import dev.karmakat.tbmieux.widget.WidgetConfigActivity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** Manifeste fusionné (celui de l'APK) : sauvegarde, exports, filtres et permissions. */
@RunWith(RobolectricTestRunner::class)
class ManifestTest {

    private val context: Context get() = ApplicationProvider.getApplicationContext()
    private val pm: PackageManager get() = context.packageManager

    @Test
    fun `allowBackup est desactive (la base et la configuration ne partent pas dans une sauvegarde)`() {
        assertEquals(0, context.applicationInfo.flags and ApplicationInfo.FLAG_ALLOW_BACKUP)
    }

    @Test
    fun `le filtre APPWIDGET_CONFIGURE vise l'activite de configuration, exportee`() {
        val probe = Intent(AppWidgetManager.ACTION_APPWIDGET_CONFIGURE).setPackage(context.packageName)
        val matches = pm.queryIntentActivities(probe, 0)
        assertEquals(listOf(WidgetConfigActivity::class.java.name), matches.map { it.activityInfo.name })
        assertTrue("le lanceur doit pouvoir la démarrer", matches.single().activityInfo.exported)
    }

    @Test
    fun `le recepteur du widget n'est pas exporte et declare le fournisseur`() {
        val info = pm.getReceiverInfo(ComponentName(context, TbmieuxWidgetReceiver::class.java), PackageManager.GET_META_DATA)
        assertFalse(info.exported)
        assertTrue(info.metaData.containsKey(AppWidgetManager.META_DATA_APPWIDGET_PROVIDER))
    }

    @Test
    fun `le recepteur du widget des trajets n'est pas exporte et declare son fournisseur`() {
        val info = pm.getReceiverInfo(ComponentName(context, dev.karmakat.tbmieux.widget.TripsWidgetReceiver::class.java), PackageManager.GET_META_DATA)
        assertFalse(info.exported)
        assertTrue(info.metaData.containsKey(AppWidgetManager.META_DATA_APPWIDGET_PROVIDER))
    }

    @Test
    fun `MainActivity est la seule activite de lancement, en singleTop`() {
        val info = pm.getActivityInfo(ComponentName(context, MainActivity::class.java), 0)
        assertTrue(info.exported)
        assertEquals(android.content.pm.ActivityInfo.LAUNCH_SINGLE_TOP, info.launchMode)
        val launcher = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER).setPackage(context.packageName)
        assertEquals(listOf(MainActivity::class.java.name), pm.queryIntentActivities(launcher, 0).map { it.activityInfo.name })
    }

    /**
     * Toute nouvelle permission doit être décidée à la main : elle apparaît ici en échec. La liste couvre ce que l'application
     * déclare (INTERNET ; depuis C3 la position approximative et précise, demandées à l'exécution seulement au toucher de « Ma
     * position ») et ce que ses bibliothèques fusionnent (WorkManager : réseau, démarrage, premier plan ; Compose / AndroidX :
     * permission interne de réception dynamique).
     */
    @Test
    fun `permissions du manifeste fusionne - liste blanche`() {
        val allowed = setOf(
            "android.permission.INTERNET",
            "android.permission.ACCESS_COARSE_LOCATION",
            "android.permission.ACCESS_FINE_LOCATION",
            "android.permission.WAKE_LOCK",
            "android.permission.ACCESS_NETWORK_STATE",
            "android.permission.RECEIVE_BOOT_COMPLETED",
            "android.permission.FOREGROUND_SERVICE",
            "${context.packageName}.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION",
        )
        val requested = pm.getPackageInfo(context.packageName, PackageManager.GET_PERMISSIONS).requestedPermissions.orEmpty().toSet()
        assertTrue("INTERNET est indispensable", "android.permission.INTERNET" in requested)
        // C3 : la position est déclarée (demandée à l'exécution), jamais en arrière-plan, jamais l'état du Wi-Fi.
        assertTrue("la position approximative est déclarée", "android.permission.ACCESS_COARSE_LOCATION" in requested)
        assertTrue("la position précise est déclarée", "android.permission.ACCESS_FINE_LOCATION" in requested)
        assertFalse("jamais de position en arrière-plan", "android.permission.ACCESS_BACKGROUND_LOCATION" in requested)
        assertFalse("l'état du Wi-Fi n'est jamais lu", "android.permission.ACCESS_WIFI_STATE" in requested)
        val unexpected = requested - allowed
        assertTrue("permissions non prévues : $unexpected", unexpected.isEmpty())
    }

    /** MapLibre fusionne `vulkan.version` en `required=true` : l'application doit rester installable sans Vulkan. */
    @Test
    fun `aucune uses-feature obligatoire n'est fusionnee (Vulkan neutralise)`() {
        val features = pm.getPackageInfo(context.packageName, PackageManager.GET_CONFIGURATIONS).reqFeatures.orEmpty()
        val required = features.filter { it.flags and android.content.pm.FeatureInfo.FLAG_REQUIRED != 0 && it.name != null }.map { it.name }
        assertTrue("uses-feature obligatoires non prévues : $required", required.isEmpty())
        val vulkan = features.filter { it.name == "android.hardware.vulkan.version" }
        assertTrue("Vulkan ne doit jamais être exigé", vulkan.none { it.flags and android.content.pm.FeatureInfo.FLAG_REQUIRED != 0 })
    }

    /** Aucun service de premier plan de type position (la position n'est lue qu'au toucher, application ouverte). */
    @Test
    fun `aucun service de premier plan de type position`() {
        val info = pm.getPackageInfo(context.packageName, PackageManager.GET_SERVICES)
        val withLocation = info.services.orEmpty().filter { it.foregroundServiceType and android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION != 0 }
        assertTrue("service de position : ${withLocation.map { it.name }}", withLocation.isEmpty())
    }

    /** Aucun composant (service, récepteur, fournisseur) dédié à la position : rien ne peut la lire hors de l'écran de la carte. */
    @Test
    fun `aucun service, recepteur ni fournisseur de contenu de localisation`() {
        val info = pm.getPackageInfo(
            context.packageName,
            PackageManager.GET_SERVICES or PackageManager.GET_RECEIVERS or PackageManager.GET_PROVIDERS,
        )
        val names = info.services.orEmpty().map { it.name } + info.receivers.orEmpty().map { it.name } + info.providers.orEmpty().map { it.name }
        val location = names.filter { it.contains("location", ignoreCase = true) || it.contains("geofence", ignoreCase = true) }
        assertTrue("composants de localisation : $location", location.isEmpty())
    }

    /** `uses-feature` de position : jamais obligatoires (l'application s'installe sur tout appareil, la carte marche sans). */
    @Test
    fun `le materiel de localisation n'est jamais exige`() {
        val features = pm.getPackageInfo(context.packageName, PackageManager.GET_CONFIGURATIONS).reqFeatures.orEmpty()
        val location = features.filter { it.name?.startsWith("android.hardware.location") == true }
        assertTrue("jamais exigé : ${location.map { it.name }}", location.none { it.flags and android.content.pm.FeatureInfo.FLAG_REQUIRED != 0 })
    }
}
