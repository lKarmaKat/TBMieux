package dev.karmakat.tbmieux.widget

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import dev.karmakat.tbmieux.ui.settings.DataStoreLiveRefreshPreferences
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test

class LiveRefreshPreferencesTest {
    private fun withStore(block: suspend (androidx.datastore.core.DataStore<androidx.datastore.preferences.core.Preferences>) -> Unit) = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        try {
            val file = File.createTempFile("live", ".preferences_pb").also { it.delete(); it.deleteOnExit() }
            block(PreferenceDataStoreFactory.create(scope = scope, produceFile = { file }))
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun `valeur absente - 30 secondes`() = withStore { store ->
        assertEquals(30, DataStoreLiveRefreshPreferences(store).seconds.first())
    }

    @Test
    fun `ecriture puis relecture, y compris 0 (desactivee)`() = withStore { store ->
        val prefs = DataStoreLiveRefreshPreferences(store)
        prefs.setSeconds(60)
        assertEquals(60, prefs.seconds.first())
        assertEquals(60, DataStoreLiveRefreshPreferences(store).seconds.first())
        prefs.setSeconds(0)
        assertEquals(0, DataStoreLiveRefreshPreferences(store).seconds.first())
    }
}
