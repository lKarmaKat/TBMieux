package dev.karmakat.tbmieux.domain

import java.time.Instant
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SheetTimetableTest {

    private val day = LocalDate.of(2026, 12, 16)

    private fun passage(id: Long, h: Int, m: Int) = ScheduledPassage(id, 1, h * 3600 + m * 60, "Fin")

    /** Instant correspondant à [h]:[m] à Paris le [day] (hiver : UTC+1). */
    private fun at(h: Int, m: Int, s: Int = 0): Instant = day.atTime(h, m, s).atZone(ParisZone).toInstant()

    private fun departure(aimed: Instant?, expected: Instant? = aimed, journey: String = "j") =
        Departure("bordeaux:Line:01:LOC", "0", null, journey, expected, aimed)

    @Test
    fun `les passages se regroupent par heure et le passage connait son heure et sa minute`() {
        val p = passage(1, 10, 25)
        assertEquals(10, p.hour)
        assertEquals(25, p.minute)
        val table = DayTimetable(day, loading = false, passages = listOf(passage(1, 9, 5), passage(2, 10, 25), passage(3, 10, 55)), hour = 10)
        assertEquals(listOf(9, 10), table.hours)
        assertEquals(listOf(2L, 3L), table.hourPassages.map { it.tripId })
    }

    @Test
    fun `heure par defaut - la premiere a venir aujourd'hui, la derniere tard le soir, la premiere un autre jour`() {
        val passages = listOf(passage(1, 6, 0), passage(2, 12, 0), passage(3, 18, 0))
        assertEquals(12, defaultHour(passages, day, at(11, 30).plusSeconds(0)))
        assertEquals(12, defaultHour(passages, day, at(12, 59)))
        assertEquals(18, defaultHour(passages, day, at(21, 0)))
        assertEquals(6, defaultHour(passages, day, at(12, 0).plusSeconds(86_400)))
        assertNull(defaultHour(emptyList(), day, at(12, 0)))
    }

    @Test
    fun `un passage temps reel est rapproche du passage theorique le plus proche a moins de 3 minutes, une seule fois`() {
        val passages = listOf(passage(1, 10, 0), passage(2, 10, 30))
        val matches = matchRealtime(
            passages,
            listOf(departure(at(10, 1), at(10, 6), "a"), departure(at(10, 29), at(10, 29), "b"), departure(at(10, 2), at(10, 2), "c")),
            day,
        )
        // « a » (10:01) prend 10:00 ; « c » (10:02) n'a plus de passage libre à moins de 3 min ; « b » prend 10:30.
        assertEquals(mapOf(1L to "a", 2L to "b"), matches.associate { it.passage.tripId to it.departure.journeyRef })
    }

    @Test
    fun `pas de rapprochement hors tolerance, sans heure, ou un autre jour`() {
        val passages = listOf(passage(1, 10, 0))
        assertTrue(matchRealtime(passages, listOf(departure(at(10, 4))), day).isEmpty())
        assertTrue(matchRealtime(passages, listOf(departure(null, null)), day).isEmpty())
        assertTrue(matchRealtime(passages, listOf(departure(at(10, 0).plusSeconds(86_400))), day).isEmpty())
        assertEquals(1, matchRealtime(passages, listOf(departure(null, at(10, 2))), day).size)
        assertTrue(matchRealtime(emptyList(), listOf(departure(at(10, 0))), day).isEmpty())
    }

    @Test
    fun `les crans montent et descendent dans l'ordre bandeau, mi-hauteur, plein ecran`() {
        assertEquals(SheetDetent.Half, SheetDetent.Collapsed.up())
        assertEquals(SheetDetent.Full, SheetDetent.Half.up())
        assertEquals(SheetDetent.Full, SheetDetent.Full.up())
        assertEquals(SheetDetent.Collapsed, SheetDetent.Half.down())
        assertEquals(SheetDetent.Collapsed, SheetDetent.Collapsed.down())
    }

    @Test
    fun `bornes du selecteur de date - aujourd'hui a 30 jours`() {
        assertEquals(false, TimetableDates.canGoPrevious(day, day))
        assertEquals(true, TimetableDates.canGoPrevious(day.plusDays(1), day))
        assertEquals(true, TimetableDates.canGoNext(day.plusDays(29), day))
        assertEquals(false, TimetableDates.canGoNext(day.plusDays(30), day))
        assertEquals(31, TimetableDates.choices(day).size)
        assertEquals(day, TimetableDates.choices(day).first())
    }

    @Test
    fun `l'heure de service au dela de 24 h s'affiche modulo 24`() {
        assertEquals("01:10", (25 * 3600 + 10 * 60).serviceClock())
        assertEquals("10:05", (10 * 3600 + 5 * 60).serviceClock())
    }
}
