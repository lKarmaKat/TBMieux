package dev.karmakat.tbmieux.data.repository

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import dev.karmakat.tbmieux.domain.FavoriteConversionState
import kotlinx.coroutines.flow.first

/** Drapeau « favoris convertis en trajets » (S9b), dans les préférences. */
class DataStoreFavoriteConversionState(private val dataStore: DataStore<Preferences>) : FavoriteConversionState {
    override suspend fun isDone(): Boolean = dataStore.data.first()[KEY] ?: false

    override suspend fun markDone() {
        dataStore.edit { it[KEY] = true }
    }

    private companion object {
        val KEY = booleanPreferencesKey("favorites_converted_to_trips")
    }
}
