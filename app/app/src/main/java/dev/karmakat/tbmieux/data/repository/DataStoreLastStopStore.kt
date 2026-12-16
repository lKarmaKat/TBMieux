package dev.karmakat.tbmieux.data.repository

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import dev.karmakat.tbmieux.domain.LastStopStore
import kotlinx.coroutines.flow.first

class DataStoreLastStopStore(private val dataStore: DataStore<Preferences>) : LastStopStore {
    override suspend fun get(): String? = dataStore.data.first()[KEY]

    override suspend fun set(stopPointRef: String) {
        dataStore.edit { it[KEY] = stopPointRef }
    }

    private companion object {
        val KEY = stringPreferencesKey("map_last_stop_ref")
    }
}
