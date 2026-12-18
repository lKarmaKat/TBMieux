package dev.karmakat.tbmieux.ui.settings

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map

/** Délais proposés (secondes) pour l'actualisation à l'écran ; 0 = désactivée. */
val LIVE_REFRESH_CHOICES: List<Int> = listOf(0, 15, 30, 60, 120, 300)

/** Délai par défaut (valeur absente des préférences). */
const val DEFAULT_LIVE_REFRESH_SECONDS = 30

/** Délai entre deux actualisations automatiques tant que l'écran est visible (specs/02, v0.20). */
interface LiveRefreshPreferences {
    /** Secondes entre deux actualisations ; 0 ou moins : désactivée. */
    val seconds: Flow<Int>
    suspend fun setSeconds(seconds: Int)
}

class DataStoreLiveRefreshPreferences(private val dataStore: DataStore<Preferences>) : LiveRefreshPreferences {
    override val seconds: Flow<Int> = dataStore.data.map { it[KEY] ?: DEFAULT_LIVE_REFRESH_SECONDS }

    override suspend fun setSeconds(seconds: Int) {
        dataStore.edit { it[KEY] = seconds }
    }

    private companion object {
        val KEY = intPreferencesKey("live_refresh_seconds")
    }
}

/** Actualisation à l'écran désactivée, sans stockage (valeur par défaut des constructeurs, tests). */
object NoLiveRefreshPreferences : LiveRefreshPreferences {
    override val seconds: Flow<Int> = flowOf(0)
    override suspend fun setSeconds(seconds: Int) = Unit
}
