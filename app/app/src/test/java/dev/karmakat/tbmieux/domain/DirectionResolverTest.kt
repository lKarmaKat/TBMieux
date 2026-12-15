package dev.karmakat.tbmieux.domain

import dev.karmakat.tbmieux.testutil.FakeStopCatalog
import java.io.IOException
import java.time.Instant
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DirectionResolverTest {
    private fun visit(line: String, direction: String, name: String?) = Departure(
        lineRef = line,
        directionRef = direction,
        directionName = name,
        journeyRef = null,
        expectedAt = Instant.EPOCH,
        aimedAt = Instant.EPOCH,
    )

    private val generic: (String) -> String = { ref -> when (ref) { "0" -> "Aller"; "1" -> "Retour"; else -> "Sens $ref" } }
    private val genericSpoken: (String) -> String = { ref -> "Sens ${generic(ref).lowercase()}, destination inconnue" }
    private fun aller() = DirectionOption("0", "Aller", "Sens aller, destination inconnue")
    private fun retour() = DirectionOption("1", "Retour", "Sens retour, destination inconnue")
    private val known = listOf(
        LineDirection("L1", "0", "MERIGNAC BEAUDESERT"),
        LineDirection("L1", "1", "ARTIGUES BLANCHERIE"),
    )

    @Test
    fun `le DirectionName du stop-monitoring prime sur lines-discovery`() {
        val label = resolveDirectionLabel("L1", "1", listOf(visit("L1", "1", "Artigues Blancherie (visite)")), known, generic)
        assertEquals("Artigues Blancherie (visite)", label)
    }

    @Test
    fun `une visite d'une autre ligne ou direction ou sans nom est ignoree`() {
        val visits = listOf(visit("L2", "1", "AUTRE"), visit("L1", "0", "OPPOSE"), visit("L1", "1", " "))
        assertEquals("ARTIGUES BLANCHERIE", resolveDirectionLabel("L1", "1", visits, known, generic))
    }

    @Test
    fun `repli sur les destinations puis sur Aller Retour puis Sens N`() {
        assertEquals("MERIGNAC BEAUDESERT", resolveDirectionLabel("L1", "0", emptyList(), known, generic))
        assertEquals("Retour", resolveDirectionLabel("L9", "1", emptyList(), emptyList(), generic))
        assertEquals("Aller", resolveDirectionLabel("L9", "0", emptyList(), emptyList(), generic))
        assertEquals("Retour", resolveDirectionLabel("L1", "1", emptyList(), listOf(LineDirection("L1", "1", " ")), generic))
        assertEquals("Sens 2", resolveDirectionLabel("L9", "2", emptyList(), emptyList(), generic))
        // Un DirectionName observé reste prioritaire sur Aller / Retour.
        assertEquals("GARE", resolveDirectionLabel("L9", "1", listOf(visit("L9", "1", "GARE")), emptyList(), generic))
    }

    private fun resolver(
        catalog: FakeStopCatalog = FakeStopCatalog(directions = mapOf("L1" to known)),
        timeout: Long = 8_000,
        source: suspend (String, String?) -> DepartureBatch,
    ) = DirectionResolver({ s, l -> source(s, l) }, catalog, generic, timeout, genericSpoken)

    private fun batch(vararg visits: Departure) = DepartureBatch("S1", null, visits.toList())

    @Test
    fun `directions observees distinctes avec libelles des visites`() = runTest {
        val r = resolver {  _, _ ->
            batch(visit("L1", "1", "ARTIGUES"), visit("L1", "1", "ARTIGUES"), visit("L1", "0", null), visit("L2", "0", "AUTRE LIGNE"))
        }
        val proposal = r.propose("S1", "L1")
        assertTrue(proposal.confirmed)
        assertEquals(listOf(DirectionOption("0", "MERIGNAC BEAUDESERT"), DirectionOption("1", "ARTIGUES")), proposal.options)
    }

    @Test
    fun `terminus a un seul sens observe`() = runTest {
        val proposal = resolver { _, _ -> batch(visit("L1", "1", "ARTIGUES")) }.propose("S1", "L1")
        assertTrue(proposal.confirmed)
        assertEquals(listOf("1"), proposal.options.map { it.directionRef })
    }

    @Test
    fun `voie par ligne - destinations lisibles de lines-discovery, jamais les codes seuls`() = runTest {
        val options = resolver { _, _ -> batch() }.optionsForLine("L1")
        assertEquals(listOf(DirectionOption("0", "MERIGNAC BEAUDESERT"), DirectionOption("1", "ARTIGUES BLANCHERIE")), options)
    }

    @Test
    fun `voie par ligne - une seule destination connue, l'autre sens est generique`() = runTest {
        val catalog = FakeStopCatalog(directions = mapOf("L7" to listOf(LineDirection("L7", "1", "GARE"))))
        val options = resolver(catalog) { _, _ -> batch() }.optionsForLine("L7")
        assertEquals(listOf(aller(), DirectionOption("1", "GARE")), options)
    }

    @Test
    fun `voie par ligne - aucune destination, deux sens generiques Aller et Retour, erreur du catalogue sans plantage`() = runTest {
        val none = resolver(FakeStopCatalog()) { _, _ -> batch() }.optionsForLine("L9")
        assertEquals(listOf(aller(), retour()), none)
        val broken = FakeStopCatalog().also { it.directionsError = IOException("disque") }
        assertEquals(2, resolver(broken) { _, _ -> batch() }.optionsForLine("L1").size)
    }

    @Test
    fun `aucun passage - directions connues non confirmees`() = runTest {
        val proposal = resolver { _, _ -> batch() }.propose("S1", "L1")
        assertFalse(proposal.confirmed)
        assertEquals(known.map { DirectionOption(it.directionRef, it.label) }, proposal.options)
    }

    @Test
    fun `erreur reseau - repli silencieux`() = runTest {
        val proposal = resolver { _, _ -> throw IOException("hors ligne") }.propose("S1", "L1")
        assertFalse(proposal.confirmed)
        assertEquals(2, proposal.options.size)
    }

    @Test
    fun `delai depasse - repli silencieux`() = runTest {
        val proposal = resolver(timeout = 1_000) { _, _ -> delay(60_000); batch() }.propose("S1", "L1")
        assertFalse(proposal.confirmed)
        assertEquals("ARTIGUES BLANCHERIE", proposal.options.last().label)
    }

    @Test
    fun `ligne sans destination - Aller et Retour avec libelle d'accessibilite`() = runTest {
        val proposal = resolver(FakeStopCatalog()) { _, _ -> batch() }.propose("S1", "L9")
        assertFalse(proposal.confirmed)
        assertEquals(listOf(aller(), retour()), proposal.options)
    }

    @Test
    fun `ligne avec une seule destination connue - seule celle-ci est proposee, non confirmee`() = runTest {
        val catalog = FakeStopCatalog(directions = mapOf("L5" to listOf(LineDirection("L5", "1", "TERMINUS"))))
        val proposal = resolver(catalog) { _, _ -> batch() }.propose("S1", "L5")
        assertFalse(proposal.confirmed)
        assertEquals(listOf(DirectionOption("1", "TERMINUS")), proposal.options)
    }

    @Test
    fun `une exception du catalogue ne plante pas et donne un repli non confirme`() = runTest {
        val catalog = FakeStopCatalog().apply { directionsError = IllegalStateException("base fermee") }
        val proposal = resolver(catalog) { _, _ -> batch(visit("L1", "1", "ARTIGUES")) }.propose("S1", "L1")
        // Les passages observés restent utilisables ; sans eux, le repli est « Aller / Retour ».
        assertTrue(proposal.confirmed)
        val fallback = resolver(catalog) { _, _ -> batch() }.propose("S1", "L1")
        assertFalse(fallback.confirmed)
        assertEquals(listOf(aller(), retour()), fallback.options)
    }
}
