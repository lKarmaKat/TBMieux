package dev.karmakat.tbmieux.widget

import android.content.Context
import android.content.Intent
import androidx.test.core.app.ApplicationProvider
import dev.karmakat.tbmieux.TbmieuxApplication
import dev.karmakat.tbmieux.testutil.TestWidgetDependencies
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** Pure logique (JVM) du déverrouillage. */
class UnlockRefreshTest {
    private val deps = TestWidgetDependencies()

    @Test
    fun `widget pose - actualisation non forcee et redessin`() = runTest {
        assertTrue(UnlockRefresh(deps).onUnlock())
        assertEquals(1, deps.scheduler.count("refreshSoon"))
        assertEquals("jamais le bouton forcé", 0, deps.scheduler.count("refreshNow"))
        assertEquals(1, deps.widgetUpdater.count)
    }

    @Test
    fun `aucun widget - rien du tout`() = runTest {
        deps.live = emptySet()
        assertFalse(UnlockRefresh(deps).onUnlock())
        assertTrue("aucune planification", deps.scheduler.calls.isEmpty())
        assertEquals(0, deps.widgetUpdater.count)
    }
}

/** Câblage : la diffusion USER_PRESENT déclenche bien l'actualisation ; les autres actions sont ignorées. */
@RunWith(RobolectricTestRunner::class)
class UnlockReceiverTest {
    private val context: Context = ApplicationProvider.getApplicationContext()

    @Test
    fun `USER_PRESENT declenche l'actualisation des widgets`() {
        val deps = TestWidgetDependencies()
        val receiver = UnlockReceiver(deps, Dispatchers.Unconfined)
        receiver.onReceive(context, Intent(Intent.ACTION_USER_PRESENT))
        runBlocking { receiver.lastJob?.join() }
        assertEquals(1, deps.scheduler.count("refreshSoon"))
    }

    @Test
    fun `autre action - ignoree`() {
        val deps = TestWidgetDependencies()
        val receiver = UnlockReceiver(deps, Dispatchers.Unconfined)
        receiver.onReceive(context, Intent(Intent.ACTION_SCREEN_ON))
        assertTrue(deps.scheduler.calls.isEmpty())
    }

    @Test
    fun `sans widget - aucune actualisation au deverrouillage`() {
        val deps = TestWidgetDependencies().apply { live = emptySet() }
        val receiver = UnlockReceiver(deps, Dispatchers.Unconfined)
        receiver.onReceive(context, Intent(Intent.ACTION_USER_PRESENT))
        runBlocking { receiver.lastJob?.join() }
        assertTrue(deps.scheduler.calls.isEmpty())
    }

    @Test
    fun `l'application enregistre le recepteur dynamiquement, sans permission`() {
        val app = context as TbmieuxApplication
        // La liste blanche des permissions (ManifestTest) garantit qu'aucune n'a été ajoutée pour cela.
        assertNotNull(app.unlockReceiver)
    }
}
