package dev.karmakat.tbmieux.app

import androidx.test.core.app.ApplicationProvider
import dev.karmakat.tbmieux.TbmieuxApplication
import dev.karmakat.tbmieux.testutil.HermeticApplication
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** Garde-fou : le conteneur des tests Robolectric ne peut pas joindre l'API TBM (échec local avant toute connexion). */
@RunWith(RobolectricTestRunner::class)
class HermeticContainerTest {
    @Test
    fun `l'application de test est hermetique et l'API echoue localement`() {
        val app = ApplicationProvider.getApplicationContext<TbmieuxApplication>()
        assertTrue(app is HermeticApplication)
        val before = HermeticApplication.blockedRequests.get()
        try {
            runBlocking { app.container.tbmApi.linesDiscovery() }
            fail("aucun appel réseau ne doit aboutir")
        } catch (e: java.io.IOException) {
            assertTrue(e.message.orEmpty().contains("Hors ligne"))
        }
        assertTrue(HermeticApplication.blockedRequests.get() > before)
    }
}
