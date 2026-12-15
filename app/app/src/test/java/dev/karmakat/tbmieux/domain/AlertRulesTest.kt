package dev.karmakat.tbmieux.domain

import java.time.Duration
import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AlertRulesTest {
    private val now = Instant.parse("2026-12-15T12:00:00Z")

    private fun alert(
        id: String = "m",
        line: String = "L1",
        channel: AlertChannel = AlertChannel.Perturbation,
        validUntil: Instant? = null,
        short: String? = "Court",
        long: String? = "Long",
    ) = Alert(id, 1, channel, line, short, long, validUntil)

    // --- Règle « active » -----------------------------------------------------------------------------

    @Test
    fun `actif seulement strictement avant la fin de validite`() {
        assertFalse(alert(validUntil = now.minusSeconds(1)).isActive(now))
        assertFalse("validUntil == now : plus actif", alert(validUntil = now).isActive(now))
        assertTrue(alert(validUntil = now.plusMillis(1)).isActive(now))
        assertTrue(alert(validUntil = now.plusSeconds(1)).isActive(now))
    }

    @Test
    fun `sans fin de validite le message reste actif`() {
        assertTrue(alert(validUntil = null).isActive(now))
        assertTrue(alert(validUntil = null).isActive(now.plusSeconds(10L * 365 * 86_400)))
    }

    @Test
    fun `filtrage des messages actifs`() {
        val list = listOf(alert("a", validUntil = now), alert("b", validUntil = now.plusSeconds(1)), alert("c"))
        assertEquals(listOf("b", "c"), list.active(now).map { it.id })
    }

    // --- Tri ---------------------------------------------------------------------------------------------

    @Test
    fun `tri - Perturbation avant Information, puis ligne en tri naturel, puis identifiant`() {
        val codes = mapOf("L1" to "1", "L2" to "2", "L10" to "10", "LA" to "A")
        val alerts = listOf(
            alert("z", "L10", AlertChannel.Information),
            alert("b", "L2", AlertChannel.Perturbation),
            alert("a", "L10", AlertChannel.Perturbation),
            alert("c", "L1", AlertChannel.Information),
            alert("d", "LA", AlertChannel.Perturbation),
            alert("a", "L2", AlertChannel.Perturbation),
            alert("y", "L1", AlertChannel.Information),
        )
        val sorted = alerts.sortedWith(alertComparator { codes.getValue(it) })
        assertEquals(
            listOf("a/L2", "b/L2", "a/L10", "d/LA", "c/L1", "y/L1", "z/L10"),
            sorted.map { "${it.id}/${it.lineRef}" },
        )
    }

    @Test
    fun `tri - ligne 2 avant ligne 10 (pas d'ordre lexicographique)`() {
        val codes = mapOf("L2" to "2", "L10" to "10")
        val sorted = listOf(alert("x", "L10"), alert("x", "L2")).sortedWith(alertComparator { codes.getValue(it) })
        assertEquals(listOf("L2", "L10"), sorted.map { it.lineRef })
    }

    // --- Gravité par ligne, compteur ---------------------------------------------------------------------

    @Test
    fun `gravite par ligne - la perturbation l'emporte sur l'information`() {
        val levels = listOf(
            alert("a", "L1", AlertChannel.Information),
            alert("b", "L1", AlertChannel.Perturbation),
            alert("c", "L2", AlertChannel.Information),
        ).levelByLine()
        assertEquals(AlertLevel.Perturbation, levels["L1"])
        assertEquals(AlertLevel.Information, levels["L2"])
        assertNull(levels["L3"])
    }

    @Test
    fun `compteur - messages distincts sur les lignes demandees, perturbations seulement`() {
        val alerts = listOf(
            alert("a", "L1"), alert("a", "L2"), // un même message sur deux lignes de favoris : compté une fois
            alert("b", "L2"),
            alert("c", "L3"), // hors favoris
            alert("d", "L1", AlertChannel.Information),
        )
        assertEquals(2, alerts.perturbationCount(setOf("L1", "L2")))
        assertEquals(0, alerts.perturbationCount(emptySet()))
        assertEquals(3, alerts.perturbationCount(setOf("L1", "L2", "L3")))
    }

    // --- Titre / détail -----------------------------------------------------------------------------------

    @Test
    fun `titre - court, sinon premiere ligne du long, sinon rien`() {
        assertEquals("Court", alert(short = "Court", long = "Long").title)
        assertEquals("Première", alert(short = null, long = "\nPremière\nSuite").title)
        assertNull(alert(short = null, long = null).title)
    }

    @Test
    fun `detail - seulement si le texte long apporte quelque chose`() {
        assertEquals("Long", alert(short = "Court", long = "Long").details)
        assertNull(alert(short = "Même texte", long = "Même texte").details)
        assertNull(alert(short = "Court", long = null).details)
        assertNull("sans court, le long sert de titre", alert(short = null, long = "Un seul mot").details)
        assertEquals("Première\nSuite", alert(short = null, long = "Première\nSuite").details)
    }

    // --- Données anciennes : messages sans fin de validité ---------------------------------------------

    @Test
    fun `displayable - sans fin de validite ecarte seulement si le cache a plus de 24 h (strictement)`() {
        val open = alert("ouvert", validUntil = null)
        val dated = alert("date", validUntil = now.plusSeconds(60))
        val all = listOf(open, dated)
        assertEquals(listOf("ouvert", "date"), all.displayable(now, now.minus(Duration.ofHours(24))).map { it.id }) // exactement 24 h
        assertEquals(listOf("date"), all.displayable(now, now.minus(Duration.ofHours(24)).minusMillis(1)).map { it.id })
        assertEquals(listOf("ouvert", "date"), all.displayable(now, now.minus(Duration.ofHours(23))).map { it.id })
        assertEquals(listOf("ouvert", "date"), all.displayable(now, null).map { it.id })
        assertEquals("cache daté du futur (horloge reculée)", listOf("ouvert", "date"), all.displayable(now, now.plus(Duration.ofDays(3))).map { it.id })
    }

    @Test
    fun `displayable - un message echu reste ecarte dans tous les cas`() {
        assertEquals(emptyList<Alert>(), listOf(alert(validUntil = now)).displayable(now, now))
    }
}
