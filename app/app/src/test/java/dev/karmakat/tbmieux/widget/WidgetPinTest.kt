package dev.karmakat.tbmieux.widget

import android.appwidget.AppWidgetManager
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import dev.karmakat.tbmieux.testutil.TestClock
import java.time.Duration
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf

/** Épinglage depuis l'application : demande système (ombre d'`AppWidgetManager`) et favori d'origine à présélectionner. */
@RunWith(RobolectricTestRunner::class)
class WidgetPinTest {
    private val context: Context get() = ApplicationProvider.getApplicationContext()
    private val clock = TestClock()
    private val pending = InMemoryPendingWidgetPin()

    @Test
    fun `lanceur compatible - la demande est faite, le favori d'origine est memorise`() {
        shadowOf(AppWidgetManager.getInstance(context)).setRequestPinAppWidgetSupported(true)
        val result = runBlocking { SystemWidgetPinner(context, pending, clock).requestPin(5) }
        assertEquals(PinResult.Requested, result)
        assertEquals(5L, pending.consume(clock.instant()))
    }

    @Test
    fun `lanceur incompatible - aucune demande, rien n'est memorise`() {
        shadowOf(AppWidgetManager.getInstance(context)).setRequestPinAppWidgetSupported(false)
        val result = runBlocking { SystemWidgetPinner(context, pending, clock).requestPin(5) }
        assertEquals(PinResult.Unsupported, result)
        assertNull(pending.consume(clock.instant()))
    }

    @Test
    fun `le favori d'origine n'est consomme qu'une fois`() {
        pending.set(3, clock.instant())
        assertEquals(3L, pending.consume(clock.instant()))
        assertNull(pending.consume(clock.instant()))
    }

    @Test
    fun `le favori d'origine expire au bout de 10 minutes`() {
        pending.set(3, clock.instant())
        assertNull(pending.consume(clock.instant().plus(Duration.ofMinutes(10)).plusSeconds(1)))
        pending.set(3, clock.instant())
        assertEquals(3L, pending.consume(clock.instant().plus(Duration.ofMinutes(10))))
    }

    @Test
    fun `une nouvelle demande remplace la precedente`() {
        pending.set(3, clock.instant())
        pending.set(4, clock.instant())
        assertEquals(4L, pending.consume(clock.instant()))
    }

    @Test
    fun `l'ouverture de l'application depuis l'en-tete cible E1`() {
        val intent = WidgetIntents.openApp(context)
        assertEquals(WidgetIntents.ACTION_OPEN_APP, intent.action)
        assertEquals(dev.karmakat.tbmieux.ui.navigation.AppTarget.Home, dev.karmakat.tbmieux.ui.navigation.AppTarget.from(intent))
    }
}
