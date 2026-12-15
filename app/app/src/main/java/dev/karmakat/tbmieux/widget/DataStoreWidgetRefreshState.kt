package dev.karmakat.tbmieux.widget

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import java.time.Instant
import kotlinx.coroutines.flow.first

/** Indicateur « actualisation en cours » stocké dans les préférences (un seul instant de départ pour tous les widgets). */
class DataStoreWidgetRefreshState(private val dataStore: DataStore<Preferences>) : WidgetRefreshState {
    override suspend fun startedAt(): Instant? = dataStore.data.first()[KEY]?.let(Instant::ofEpochMilli)

    override suspend fun markStarted(at: Instant) {
        dataStore.edit { it[KEY] = at.toEpochMilli() }
    }

    override suspend fun clear() {
        dataStore.edit { it.remove(KEY) }
    }

    override suspend fun lastRefreshFailed(): Boolean = dataStore.data.first()[FAILED_KEY] ?: false

    override suspend fun markRefreshFailed(failed: Boolean) {
        dataStore.edit { it[FAILED_KEY] = failed }
    }

    private companion object {
        val KEY = longPreferencesKey("widget_refresh_started_at")
        val FAILED_KEY = booleanPreferencesKey("widget_refresh_failed")
    }
}
