package dev.karmakat.tbmieux.domain

import java.time.Instant
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SuspectDirectionTrackerTest {
    private val favorite = Favorite(1, "S1", "L1", "0", "Manège", "1", "Artigues", 0, Instant.EPOCH)
    private val other = favorite.copy(id = 2, directionRef = "1")
    private fun stop(fetchedAtSeconds: Long) = StopDepartures("S1", null, Instant.ofEpochSecond(fetchedAtSeconds), emptyList())

    @Test
    fun `confirme a la deuxieme actualisation distincte`() {
        val tracker = SuspectDirectionTracker()
        assertFalse(tracker.confirm(favorite, stop(100), true))
        assertFalse(tracker.confirm(favorite, stop(100), true)) // même actualisation relue
        assertTrue(tracker.confirm(favorite, stop(200), true))
        assertTrue(tracker.confirm(favorite, stop(300), true))
    }

    @Test
    fun `remis a zero quand l'anomalie disparait ou sans donnee, favoris independants`() {
        val tracker = SuspectDirectionTracker()
        tracker.confirm(favorite, stop(100), true)
        assertFalse(tracker.confirm(favorite, stop(200), false))
        assertFalse(tracker.confirm(favorite, stop(300), true)) // repart de 1
        assertFalse(tracker.confirm(other, stop(300), true)) // autre direction : compteur propre
        assertFalse(tracker.confirm(favorite, null, true))
        assertFalse(tracker.confirm(favorite, stop(400), true)) // null a remis à zéro
    }

    @Test
    fun `seuil configurable`() {
        val tracker = SuspectDirectionTracker(requiredRefreshes = 3)
        assertFalse(tracker.confirm(favorite, stop(1), true))
        assertFalse(tracker.confirm(favorite, stop(2), true))
        assertTrue(tracker.confirm(favorite, stop(3), true))
    }
}
