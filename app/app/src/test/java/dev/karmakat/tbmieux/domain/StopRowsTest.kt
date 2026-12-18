package dev.karmakat.tbmieux.domain

import dev.karmakat.tbmieux.TestResources
import dev.karmakat.tbmieux.data.api.TbmJson
import dev.karmakat.tbmieux.data.api.dto.StopMonitoringResponse
import dev.karmakat.tbmieux.data.mapper.toDomain
import java.time.Duration
import java.time.Instant
import java.time.LocalTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StopRowsTest {
    private val now = Instant.parse("2026-12-18T10:00:00Z")
    private val l34 = LineSummary("34", "34")
    private val l1 = LineSummary("1", "1")
    private val c34a = Couple(CoupleKey("34", "0"), l34, "MERIGNAC LES PINS")
    private val c34b = Couple(CoupleKey("34", "1"), l34, "TALENCE PEIXOTTO")
    private val c1 = Couple(CoupleKey("1", "0"), l1, "Aller", "Aller")

    private fun dep(line: String, dir: String, minutes: Long, lateMinutes: Long = 0, realTime: Boolean = true): Departure {
        val aimed = now.plus(Duration.ofMinutes(minutes))
        return Departure(line, dir, null, "J$minutes$line$dir", if (realTime) aimed.plus(Duration.ofMinutes(lateMinutes)) else null, aimed)
    }

    private fun cache(ageMinutes: Long, vararg d: Departure) =
        StopDepartures("Q", now.minus(Duration.ofMinutes(ageMinutes)), now.minus(Duration.ofMinutes(ageMinutes)), d.toList())

    private fun alert(line: String, channel: AlertChannel = AlertChannel.Perturbation, until: Instant? = null) =
        Alert("a$line$channel", 1, channel, line, "t", null, until)

    @Test
    fun `une ligne par couple dans l'ordre des couples, passages filtres par ligne et sens, trois au plus`() {
        val stop = cache(0, dep("34", "1", 3), dep("34", "0", 9), dep("34", "0", 2), dep("34", "0", 20), dep("34", "0", 5), dep("1", "0", 4))
        val rows = buildStopRows(listOf(c34b, c34a, c1), listOf(stop), emptyList(), now)
        assertEquals(listOf(c34b, c34a, c1), rows.map { it.couple })
        assertEquals(listOf(3), rows[0].departures.map { it.display.minutesAway })
        assertEquals(listOf(2, 5, 9), rows[1].departures.map { it.display.minutesAway })
        assertEquals(listOf(4), rows[2].departures.map { it.display.minutesAway })
        assertFalse(rows.any { it.noDeparture || it.unavailable || it.dimmed || it.perturbation })
        assertNull(rows[0].updatedAt)
    }

    @Test
    fun `aucun passage - donnee lue mais rien d'annonce pour le sens`() {
        val rows = buildStopRows(listOf(c34a, c34b), listOf(cache(0, dep("34", "0", 5))), emptyList(), now)
        assertFalse(rows[0].noDeparture)
        assertTrue(rows[1].noDeparture)
        assertFalse(rows[1].unavailable)
    }

    @Test
    fun `aucune donnee lue - indisponible, pas aucun passage`() {
        val row = buildStopRows(listOf(c34a), emptyList(), emptyList(), now).single()
        assertTrue(row.unavailable)
        assertFalse(row.noDeparture)
        assertFalse(row.dimmed)
    }

    @Test
    fun `un passage echu n'est pas montre`() {
        val row = buildStopRows(listOf(c34a), listOf(cache(0, dep("34", "0", -2))), emptyList(), now).single()
        assertTrue(row.noDeparture)
    }

    @Test
    fun `retard - horloge rouge pour un passage en temps reel en retard seulement`() {
        val row = buildStopRows(listOf(c34a), listOf(cache(0, dep("34", "0", 4, lateMinutes = 3), dep("34", "0", 8), dep("34", "0", 12, lateMinutes = 3, realTime = false))), emptyList(), now).single()
        assertEquals(listOf(true, false, false), row.departures.map { it.late })
    }

    @Test
    fun `perturbation - point rouge pour la ligne touchee, pas pour une information ni un message expire`() {
        val rows = buildStopRows(
            listOf(c34a, c1),
            listOf(cache(0, dep("34", "0", 4), dep("1", "0", 4))),
            listOf(alert("34"), alert("1", AlertChannel.Information)),
            now,
        )
        assertTrue(rows[0].perturbation)
        assertFalse(rows[1].perturbation)
        val expired = buildStopRows(listOf(c34a), listOf(cache(0, dep("34", "0", 4))), listOf(alert("34", until = now.minusSeconds(1))), now)
        assertFalse(expired.single().perturbation)
    }

    @Test
    fun `donnees de plus de cinq minutes - heures de passage et mise a jour, pas encore grise`() {
        val row = buildStopRows(listOf(c34a), listOf(cache(7, dep("34", "0", 12))), emptyList(), now).single()
        assertTrue(row.departures.single().display.label is TimeLabel.Clock)
        assertFalse(row.dimmed)
        assertEquals(LocalTime.of(10, 53), row.updatedAt) // 10:00 UTC - 7 min = 10:53 en hiver a Paris (UTC+1)
    }

    @Test
    fun `donnees de plus de quinze minutes - ligne grisee, l'ancienneté retenue est celle du quai le plus vieux`() {
        val fresh = cache(0, dep("34", "0", 5))
        val old = cache(20, dep("34", "0", 7))
        val row = buildStopRows(listOf(c34a), listOf(fresh, old), emptyList(), now).single()
        assertTrue(row.dimmed)
        assertEquals(LocalTime.of(10, 40), row.updatedAt)
        assertEquals(listOf(5, 7), row.departures.map { it.display.minutesAway })
    }

    @Test
    fun `exactement cinq minutes - donnee ancienne, quatre minutes cinquante-neuf - fraiche`() {
        assertEquals(LocalTime.of(10, 55), buildStopRows(listOf(c34a), listOf(cache(5, dep("34", "0", 9))), emptyList(), now).single().updatedAt)
        val fresh = StopDepartures("Q", now.minusSeconds(299), now.minusSeconds(299), listOf(dep("34", "0", 9)))
        assertNull(buildStopRows(listOf(c34a), listOf(fresh), emptyList(), now).single().updatedAt)
    }

    @Test
    fun `echantillon stop-monitoring - passages de l'exemple regroupes par couple`() {
        val batch = TbmJson.decodeFromString<StopMonitoringResponse>(TestResources.example("stop-monitoring.json")).toDomain("bordeaux:StopPoint:BP:279:LOC")
        val first = batch.departures.first()
        val couple = Couple(CoupleKey(first.lineRef, first.directionRef), LineSummary(first.lineRef, first.lineRef), "x")
        val at = batch.departures.mapNotNull { it.expectedAt ?: it.aimedAt }.min().minusSeconds(60)
        val stop = StopDepartures(batch.stopPointRef, at, at, batch.departures)
        val row = buildStopRows(listOf(couple), listOf(stop), emptyList(), at).single()
        assertTrue(row.departures.isNotEmpty())
        assertTrue(row.departures.size <= 3)
    }
}
