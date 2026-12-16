package dev.karmakat.tbmieux.domain

import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Test

class ServiceCalendarTest {

    private val weekday = GtfsService("semaine", 0b0011111, 20261201, 20261231)
    private val weekend = GtfsService("weekend", 0b1100000, 20261201, 20261231)
    private val onlyDates = GtfsService("ajouts", 0, 0, 0)
    private val services = listOf(weekday, weekend, onlyDates)

    private fun active(date: String, exceptions: List<GtfsServiceDate> = emptyList()) =
        activeServiceNums(services, exceptions, LocalDate.parse(date))

    @Test
    fun `jours de la semaine et bornes de validite incluses`() {
        assertEquals(setOf(0), active("2026-12-16"))
        assertEquals(setOf(1), active("2026-12-19"))
        assertEquals(setOf(0), active("2026-12-01"))
        assertEquals(setOf(0), active("2026-12-31"))
        assertEquals(emptySet<Int>(), active("2026-11-30"))
        assertEquals(emptySet<Int>(), active("2027-01-01"))
    }

    @Test
    fun `une exception retire un service regulier, une autre en ajoute un`() {
        assertEquals(emptySet<Int>(), active("2026-12-25", listOf(GtfsServiceDate(0, 20261225, false))))
        // Noël un vendredi : service du dimanche ajouté, celui de la semaine retiré.
        assertEquals(setOf(1), active("2026-12-25", listOf(GtfsServiceDate(0, 20261225, false), GtfsServiceDate(1, 20261225, true))))
    }

    @Test
    fun `un service defini par calendar_dates seul n'est actif que les jours ajoutes, meme hors de toute validite`() {
        assertEquals(emptySet<Int>(), active("2026-12-16").intersect(setOf(2)))
        assertEquals(setOf(0, 2), active("2026-12-16", listOf(GtfsServiceDate(2, 20261216, true))))
    }

    @Test
    fun `la date GTFS est un entier yyyyMMdd`() {
        assertEquals(20261216, LocalDate.of(2026, 12, 16).toGtfsDate())
        assertEquals(0b0000100, weekdayBits(listOf(false, false, true, false, false, false, false)))
    }
}
