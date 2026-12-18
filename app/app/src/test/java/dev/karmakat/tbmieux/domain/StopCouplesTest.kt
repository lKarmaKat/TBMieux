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
    private val headsigns = mapOf(("L1" to "0") to "Pessac")

    private fun build(lines: List<LineSummary>, constraint: PickConstraint? = null) = runBlocking {
        buildStopCouples(lines, constraint, { options[it].orEmpty() }, { l, d -> headsigns[l to d] })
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
}
