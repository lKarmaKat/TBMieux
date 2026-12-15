package dev.karmakat.tbmieux.widget

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.PowerManager
import android.provider.Settings
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/** Exemption d'optimisation de batterie accordée à l'application (fournisseur substituable en test). */
fun interface BatteryOptimizationStatus {
    fun isIgnoringBatteryOptimizations(): Boolean
}

/**
 * Xiaomi/HyperOS (specs/03 « Particularité Xiaomi ») : détecte l'absence d'exemption et ouvre les réglages. L'application
 * ne demande **pas** la permission `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS` (refusée par le Play Store pour ce cas d'usage) :
 * elle ouvre seulement l'écran des réglages, où l'utilisateur décide.
 */
class BatteryOptimizationHelper(private val context: Context) : BatteryOptimizationStatus {

    /** Sans service d'alimentation (cas théorique) : on considère l'exemption accordée, donc aucun bandeau inutile. */
    override fun isIgnoringBatteryOptimizations(): Boolean =
        context.getSystemService(PowerManager::class.java)?.isIgnoringBatteryOptimizations(context.packageName) ?: true

    /** Liste des applications exemptées (aucune permission nécessaire). */
    fun settingsIntent(): Intent = Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    /** Repli : fiche de l'application dans les réglages (où se trouvent « Économie de batterie » et « Démarrage automatique » sur Xiaomi). */
    fun appDetailsIntent(): Intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}"))
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    /** Ouvre les réglages de batterie, sinon la fiche de l'application ; renvoie faux si rien ne s'ouvre. */
    fun openSettings(): Boolean {
        for (intent in listOf(settingsIntent(), appDetailsIntent())) {
            try {
                context.startActivity(intent)
                return true
            } catch (_: android.content.ActivityNotFoundException) {
                // Variante absente sur cette surcouche : on essaie la suivante.
            } catch (_: SecurityException) {
            }
        }
        return false
    }
}

/** Le bandeau d'aide a-t-il été écarté par l'utilisateur ? Mémorisé, pour ne pas revenir à chaque ouverture. */
interface BatteryBannerPreferences {
    val dismissed: Flow<Boolean>
    suspend fun setDismissed()

    /** Révoque le masquage (réglages E5) : le bandeau de E1 peut de nouveau s'afficher. */
    suspend fun clearDismissed()
}

class DataStoreBatteryBannerPreferences(private val dataStore: DataStore<Preferences>) : BatteryBannerPreferences {
    override val dismissed: Flow<Boolean> = dataStore.data.map { it[KEY] ?: false }

    override suspend fun setDismissed() {
        dataStore.edit { it[KEY] = true }
    }

    override suspend fun clearDismissed() {
        dataStore.edit { it.remove(KEY) }
    }

    private companion object {
        val KEY = booleanPreferencesKey("battery_banner_dismissed")
    }
}

/** Règle du bandeau : visible seulement si au moins un widget est configuré, que l'exemption n'est pas accordée et qu'il n'a pas été écarté. */
fun shouldShowBatteryBanner(configuredWidgetCount: Int, exempt: Boolean, dismissed: Boolean): Boolean =
    configuredWidgetCount > 0 && !exempt && !dismissed
