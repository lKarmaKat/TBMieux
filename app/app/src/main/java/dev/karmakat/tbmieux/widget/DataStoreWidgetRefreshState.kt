package dev.karmakat.tbmieux.widget

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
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

    override suspend fun recordRun(run: WidgetRunInfo) {
        dataStore.edit {
            it[RUN_AT_KEY] = run.at.toEpochMilli()
            it[RUN_FORCED_KEY] = run.forced
            it[RUN_OK_KEY] = run.succeeded
        }
    }

    override suspend fun lastRun(): WidgetRunInfo? {
        val prefs = dataStore.data.first()
        val at = prefs[RUN_AT_KEY] ?: return null
        return WidgetRunInfo(Instant.ofEpochMilli(at), prefs[RUN_FORCED_KEY] ?: false, prefs[RUN_OK_KEY] ?: false)
    }

    override suspend fun recordClick(click: WidgetClickInfo) {
        dataStore.edit {
            it[CLICK_AT_KEY] = click.at.toEpochMilli()
            it[CLICK_OUTCOME_KEY] = click.outcome.name
        }
    }

    override suspend fun lastClick(): WidgetClickInfo? {
        val prefs = dataStore.data.first()
        val at = prefs[CLICK_AT_KEY] ?: return null
        val outcome = prefs[CLICK_OUTCOME_KEY]?.let { name -> WidgetClickOutcome.entries.firstOrNull { it.name == name } }
            ?: WidgetClickOutcome.RECEIVED
        return WidgetClickInfo(Instant.ofEpochMilli(at), outcome)
    }

    private companion object {
        val CLICK_AT_KEY = longPreferencesKey("widget_last_click_at")
        val CLICK_OUTCOME_KEY = stringPreferencesKey("widget_last_click_outcome")
        val RUN_AT_KEY = longPreferencesKey("widget_last_run_at")
        val RUN_FORCED_KEY = booleanPreferencesKey("widget_last_run_forced")
        val RUN_OK_KEY = booleanPreferencesKey("widget_last_run_ok")
        val KEY = longPreferencesKey("widget_refresh_started_at")
        val FAILED_KEY = booleanPreferencesKey("widget_refresh_failed")
    }
}
