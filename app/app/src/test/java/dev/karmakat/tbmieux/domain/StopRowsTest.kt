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

    private fun rows(
        couples: List<Couple>,
        stops: List<StopDepartures>,
        alerts: List<Alert> = emptyList(),
        alertsFetchedAt: Instant? = null,
        expected: List<String> = stops.map { it.stopPointRef }.ifEmpty { listOf("Q") },
        at: Instant = now,
    ) = buildStopRows(couples, expected, stops, alerts, alertsFetchedAt, at)

    @Test
    fun `une ligne par couple dans l'ordre des couples, passages filtres par ligne et sens, trois au plus`() {
        val stop = cache(0, dep("34", "1", 3), dep("34", "0", 9), dep("34", "0", 2), dep("34", "0", 20), dep("34", "0", 5), dep("1", "0", 4))
        val rows = rows(listOf(c34b, c34a, c1), listOf(stop), emptyList())
        assertEquals(listOf(c34b, c34a, c1), rows.map { it.couple })
        assertEquals(listOf(3), rows[0].departures.map { it.display.minutesAway })
        assertEquals(listOf(2, 5, 9), rows[1].departures.map { it.display.minutesAway })
        assertEquals(listOf(4), rows[2].departures.map { it.display.minutesAway })
        assertFalse(rows.any { it.emptyReason != null || it.unavailable || it.dimmed || it.perturbation })
        assertNull(rows[0].updatedAt)
    }

    @Test
    fun `aucun passage - donnee lue mais rien d'annonce pour le sens`() {
        val rows = rows(listOf(c34a, c34b), listOf(cache(0, dep("34", "0", 5))), emptyList())
        assertNull(rows[0].emptyReason)
        assertEquals(EmptyReason.NoDeparture, rows[1].emptyReason)
        assertFalse(rows[1].unavailable)
    }

    @Test
    fun `aucune donnee lue - indisponible, pas aucun passage`() {
        val row = rows(listOf(c34a), emptyList()).single()
        assertTrue(row.unavailable)
        assertNull(row.emptyReason)
        assertFalse(row.dimmed)
    }

    @Test
    fun `un passage echu n'est pas montre, meme sur donnee fraiche - etat perime comme en S3`() {
        val row = rows(listOf(c34a), listOf(cache(0, dep("34", "0", -2))), emptyList()).single()
        assertEquals(EmptyReason.OutOfDate, row.emptyReason)
    }

    @Test
    fun `retard - horloge rouge pour un passage en temps reel en retard seulement`() {
        val row = rows(listOf(c34a), listOf(cache(0, dep("34", "0", 4, lateMinutes = 3), dep("34", "0", 8), dep("34", "0", 12, lateMinutes = 3, realTime = false))), emptyList()).single()
        assertEquals(listOf(true, false, false), row.departures.map { it.late })
    }

    @Test
    fun `perturbation - point rouge pour la ligne touchee, pas pour une information ni un message expire`() {
        val rows = rows(
            listOf(c34a, c1),
            listOf(cache(0, dep("34", "0", 4), dep("1", "0", 4))),
            listOf(alert("34"), alert("1", AlertChannel.Information)),
        )
        assertTrue(rows[0].perturbation)
        assertFalse(rows[1].perturbation)
        val expired = rows(listOf(c34a), listOf(cache(0, dep("34", "0", 4))), listOf(alert("34", until = now.minusSeconds(1))))
        assertFalse(expired.single().perturbation)
    }

    @Test
    fun `donnees de plus de cinq minutes - heures de passage et mise a jour, pas encore grise`() {
        val row = rows(listOf(c34a), listOf(cache(7, dep("34", "0", 12))), emptyList()).single()
        assertTrue(row.departures.single().display.label is TimeLabel.Clock)
        assertFalse(row.dimmed)
        assertEquals(LocalTime.of(10, 53), row.updatedAt) // 10:00 UTC - 7 min = 10:53 en hiver a Paris (UTC+1)
    }

    @Test
    fun `donnees de plus de quinze minutes - ligne grisee, l'ancienneté retenue est celle du quai le plus vieux`() {
        val fresh = cache(0, dep("34", "0", 5))
        val old = cache(20, dep("34", "0", 7))
        val row = rows(listOf(c34a), listOf(fresh, old), emptyList()).single()
        assertTrue(row.dimmed)
        assertEquals(LocalTime.of(10, 40), row.updatedAt)
        assertEquals(listOf(5, 7), row.departures.map { it.display.minutesAway })
    }

    @Test
    fun `donnee perimee dont tous les passages sont echus - jamais Aucun passage prevu`() {
        val row = rows(listOf(c34a), listOf(cache(10, dep("34", "0", -3)))).single()
        assertEquals(EmptyReason.OutOfDate, row.emptyReason)
        assertFalse(row.unavailable)
    }

    @Test
    fun `donnee fraiche mais quai manquant - pas de Aucun passage prevu et etat quai manquant`() {
        val row = rows(listOf(c34b), listOf(cache(0, dep("34", "0", 4))), expected = listOf("Q", "Q2")).single()
        assertTrue(row.missingQuays)
        assertEquals(EmptyReason.OutOfDate, row.emptyReason)
        assertFalse(row.unavailable)
        assertFalse(rows(listOf(c34a), listOf(cache(0, dep("34", "0", 4)))).single().missingQuays)
    }

    @Test
    fun `alertes - un message sans fin dans un cache de plus de 24 h n'allume pas le point rouge`() {
        val stops = listOf(cache(0, dep("34", "0", 4)))
        assertTrue(rows(listOf(c34a), stops, listOf(alert("34")), now.minus(Duration.ofHours(2))).single().perturbation)
        assertFalse(rows(listOf(c34a), stops, listOf(alert("34")), now.minus(Duration.ofHours(25))).single().perturbation)
        assertTrue(rows(listOf(c34a), stops, listOf(alert("34", until = now.plusSeconds(60))), now.minus(Duration.ofHours(25))).single().perturbation)
    }

    @Test
    fun `l'age retenu ne depend pas de l'ordre des quais`() {
        val fresh = StopDepartures("Q1", now, now, listOf(dep("34", "0", 5)))
        val old = StopDepartures("Q2", now.minus(Duration.ofMinutes(20)), now.minus(Duration.ofMinutes(20)), listOf(dep("34", "0", 7)))
        val a = rows(listOf(c34a), listOf(fresh, old)).single()
        val b = rows(listOf(c34a), listOf(old, fresh)).single()
        assertEquals(a, b)
        assertTrue(a.dimmed)
        assertEquals(LocalTime.of(10, 40), a.updatedAt)
    }

    @Test
    fun `fraicheur forcee par derive d'horloge prime sur un age plus grand mais frais`() {
        // Derive : reponse a 10:00, reception a 9:58 (ecart > 60 s) : age 2 min mais Stale.
        val skewed = StopDepartures("Q1", now, now.minus(Duration.ofMinutes(2)), listOf(dep("34", "0", 5)))
        val plain = StopDepartures("Q2", now.minus(Duration.ofMinutes(4)), now.minus(Duration.ofMinutes(4)), listOf(dep("34", "0", 7)))
        val a = rows(listOf(c34a), listOf(skewed, plain)).single()
        val b = rows(listOf(c34a), listOf(plain, skewed)).single()
        assertEquals(a, b)
        assertTrue(a.departures.all { it.display.label is TimeLabel.Clock })
        assertEquals(LocalTime.of(11, 0), a.updatedAt)
    }

    @Test
    fun `bornes - 4 min 59 s fraiche, 5 min et 15 min ni grisees, 15 min 1 s grisee`() {
        fun row(seconds: Long) = rows(listOf(c34a), listOf(StopDepartures("Q", now.minusSeconds(seconds), now.minusSeconds(seconds), listOf(dep("34", "0", 30))))).single()
        assertNull(row(299).updatedAt)
        assertFalse(row(299).dimmed)
        assertEquals(LocalTime.of(10, 55), row(300).updatedAt)
        assertFalse(row(300).dimmed)
        assertEquals(LocalTime.of(10, 45), row(900).updatedAt)
        assertFalse(row(900).dimmed)
        assertTrue(row(901).dimmed)
    }

    @Test
    fun `retard - seuil d'une minute, temps reel seulement (le formatter de l'interface delegue a cette regle)`() {
        fun late(minutes: Long, realTime: Boolean = true) = DeparturePresenter().present(dep("34", "0", 5, lateMinutes = minutes, realTime = realTime), now)!!.isLate()
        assertFalse(late(0))
        assertTrue(late(1))
        assertFalse(late(-2))
        assertFalse(late(3, realTime = false))
    }

    @Test
    fun `echantillon stop-monitoring - passages de l'exemple par direction`() {
        val batch = TbmJson.decodeFromString<StopMonitoringResponse>(TestResources.example("stop-monitoring.json")).toDomain("bordeaux:StopPoint:BP:279:LOC")
        val couples = batch.departures.map { it.lineRef to it.directionRef }.distinct()
            .map { (l, d) -> Couple(CoupleKey(l, d), LineSummary(l, l), "x") }
        val at = batch.departures.mapNotNull { it.expectedAt ?: it.aimedAt }.min().minusSeconds(60)
        val stop = StopDepartures(batch.stopPointRef, at, at, batch.departures)
        val result = rows(couples, listOf(stop), at = at)
        assertEquals(couples, result.map { it.couple })
        assertEquals(1, result.size)
        // Quatre passages annoncés, trois montrés, dans l'ordre de l'heure prévue.
        assertEquals(
            listOf("bordeaux:ServiceJourney:b_268435588_15", "bordeaux:ServiceJourney:b_268435463_15", "bordeaux:ServiceJourney:b_268435626_15"),
            result.single().departures.map { it.display.journeyRef },
        )
    }
}
