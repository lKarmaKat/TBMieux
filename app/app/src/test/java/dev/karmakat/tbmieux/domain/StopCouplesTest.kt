package dev.karmakat.tbmieux.domain

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class StopCouplesTest {
    private val l1 = LineSummary("L1", "1")
    private val l2 = LineSummary("L2", "2")
    private val options = mapOf(
        "L1" to listOf(DirectionOption("0", "Aller", "Aller"), DirectionOption("1", "Retour", "Retour")),
        "L2" to listOf(DirectionOption("0", "Gare"), DirectionOption("1", "Centre")),
    )
    private val headsigns = mapOf(("L1" to "0") to "Pessac", ("L2" to "0") to "Terminus L2")

    private val headsignCalls = mutableListOf<Pair<String, String>>()

    private fun build(lines: List<LineSummary>, constraint: PickConstraint? = null) = runBlocking {
        buildStopCouples(lines, constraint, { options[it].orEmpty() }, { l, d -> headsignCalls += l to d; headsigns[l to d] })
    }

    @Test
    fun `deux lignes - ordre des lignes puis des sens, terminus a la place du libelle generique`() {
        val couples = build(listOf(l1, l2))
        assertEquals(listOf("L1" to "0", "L1" to "1", "L2" to "0", "L2" to "1"), couples.map { it.key.lineRef to it.key.directionRef })
        assertEquals("Pessac", couples[0].label)
        assertNull(couples[0].spokenLabel)
        assertEquals("Retour", couples[1].label)
        assertEquals("Retour", couples[1].spokenLabel)
        assertEquals("Gare", couples[2].label)
        assertNull(couples[2].spokenLabel)
        assertEquals(l1, couples[0].line)
        // Le terminus n'est cherché que pour un libellé générique (L1) ; L2 garde son libellé sans appel.
        assertEquals(listOf("L1" to "0", "L1" to "1"), headsignCalls)
    }

    @Test
    fun `contrainte - seule la ligne puis le sens sont gardes`() {
        val c = build(listOf(l1, l2), PickConstraint("L2", "1", "2"))
        assertEquals(listOf("L2" to "1"), c.map { it.key.lineRef to it.key.directionRef })
    }

    @Test
    fun `contrainte dont le sens est absent - la liste de la ligne est conservee`() {
        val c = build(listOf(l1, l2), PickConstraint("L2", "9", "2"))
        assertEquals(listOf("L2" to "0", "L2" to "1"), c.map { it.key.lineRef to it.key.directionRef })
    }

    @Test
    fun `une annulation de la source remonte`() {
        try {
            runBlocking { buildStopCouples(listOf(l1), null, { options[it].orEmpty() }, { _, _ -> throw kotlinx.coroutines.CancellationException("stop") }) }
            org.junit.Assert.fail("l'annulation aurait du remonter")
        } catch (e: kotlinx.coroutines.CancellationException) {
            assertEquals("stop", e.message)
        }
    }

    @Test
    fun `echantillon GTFS - Avenue du Chut, ligne 34 avec ses deux sens et leur terminus`() {
        val data = dev.karmakat.tbmieux.data.gtfs.GtfsParser().parse(dev.karmakat.tbmieux.testutil.GtfsSample.files())
        val route = data.routes.single { it.shortName == "34" }
        val shapes = data.shapes.filter { it.lineRef == route.lineRef }
        val couples = runBlocking {
            buildStopCouples(
                lines = listOf(LineSummary(route.lineRef, route.shortName)),
                constraint = null,
                optionsForLine = { ref -> data.shapes.filter { it.lineRef == ref }.map { DirectionOption(it.directionRef, "Aller", "Aller") }.sortedBy { it.directionRef } },
                headsign = { ref, dir -> shapes.firstOrNull { it.lineRef == ref && it.directionRef == dir }?.headsign },
            )
        }
        assertEquals(listOf("0", "1"), couples.map { it.key.directionRef })
        assertEquals(listOf("MERIGNAC LES PINS", "TALENCE PEIXOTTO"), couples.map { it.label })
        assertEquals(listOf(null, null), couples.map { it.spokenLabel })
    }

    private val k0 = CoupleKey("L1", "0")
    private val k1 = CoupleKey("L1", "1")
    private val both by lazy { build(listOf(l1)) }
    private val sequences = mapOf(k0 to listOf(listOf("a", "q0", "z")), k1 to listOf(listOf("z", "q1", "a")))

    @Test
    fun `quais de la zone - chaque couple sur le quai qui le dessert, seul celui du quai touche en part`() {
        val zone = assignQuays(both, "q1", listOf("q0"), sequences)
        assertEquals(mapOf(k0 to "q0", k1 to "q1"), zone.quays)
        assertEquals(setOf(k1), zone.departing)
    }

    @Test
    fun `terminus au quai touche - un quai d ou il part passe devant, sinon il reste`() {
        val ends = mapOf(k0 to listOf(listOf("a", "q1")), k1 to listOf(listOf("q0", "z")))
        assertEquals("q1", assignQuays(both, "q1", listOf("q0"), ends).quays[k0])
        val elsewhere = ends + (k0 to listOf(listOf("a", "q1"), listOf("q0", "z")))
        assertEquals("q0", assignQuays(both, "q1", listOf("q0"), elsewhere).quays[k0])
        assertEquals("q1", assignQuays(both, "q1", listOf("q0"), elsewhere, pinned = k0).quays[k0])
    }

    @Test
    fun `couple desservi par aucun quai ecarte, sans sequence garde, quais inconnus rien n est resolu`() {
        assertEquals(listOf(k1), assignQuays(both, "q1", emptyList(), sequences).couples.map { it.key })
        assertEquals(mapOf(k0 to "q1", k1 to "q1"), assignQuays(both, "q1", emptyList(), sequences - k0).quays)
        val unknown = assignQuays(both, "x", listOf("y"), sequences)
        assertEquals(both, unknown.couples)
        assertEquals(emptyMap<CoupleKey, String>(), unknown.quays)
    }

    @Test
    fun `favori - garde le sens sur son quai s il le dessert, ignore sinon, quai touche inconnu rien n est resolu`() {
        val two = mapOf(k0 to listOf(listOf("q0", "z"), listOf("q1", "z")), k1 to listOf(listOf("z", "q1", "a")))
        assertEquals("q0", assignQuays(both, "q1", listOf("q0"), two, favoriteQuays = mapOf(k0 to setOf("q0"))).quays[k0])
        assertEquals("q0", assignQuays(both, "q1", listOf("q0"), sequences, favoriteQuays = mapOf(k0 to setOf("q1"))).quays[k0])
        assertEquals(emptyMap<CoupleKey, String>(), assignQuays(both, "x", listOf("q0", "q1"), sequences).quays)
    }
}
