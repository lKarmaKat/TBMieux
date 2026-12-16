package dev.karmakat.tbmieux.ui.trips

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import dev.karmakat.tbmieux.testutil.at
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class TripResultTextsTest {
    private val texts = TripResultTexts(ApplicationProvider.getApplicationContext<Context>().resources)

    @Test
    fun `duree calculee sur les heures affichees tronquees a la minute`() {
        // 09:10:50 -> 09:10 et 09:25:10 -> 09:25 : 15 min comme l'ecart des heures affichees (l'arrondi brut donnait 14).
        val from = at("08:10", seconds = "50")
        val to = at("08:25", seconds = "10")
        assertEquals("09:10", texts.clock(from))
        assertEquals("09:25", texts.clock(to))
        assertEquals(15, texts.wholeMinutes(from, to))
    }

    @Test
    fun `duree - secondes dans l'autre sens, memes minutes et ordre inverse`() {
        assertEquals(43, texts.wholeMinutes(at("08:14", seconds = "05"), at("08:57", seconds = "59")))
        assertEquals(43, texts.wholeMinutes(at("08:14", seconds = "59"), at("08:57", seconds = "00")))
        assertEquals(0, texts.wholeMinutes(at("08:14", seconds = "01"), at("08:14", seconds = "59")))
        assertEquals(0, texts.wholeMinutes(at("08:20"), at("08:10")))
    }
}
