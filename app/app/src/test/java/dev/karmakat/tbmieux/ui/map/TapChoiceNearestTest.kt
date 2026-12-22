package dev.karmakat.tbmieux.ui.map

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TapChoiceNearestTest {
    @Test
    fun `le plus proche du point touche, pas le premier dessine`() = assertEquals(1, nearestIndex(listOf(40f, 3f, 20f)))

    @Test
    fun `egalite, distance inconnue et liste vide`() {
        assertEquals(0, nearestIndex(listOf(5f, 5f)))
        assertEquals(1, nearestIndex(listOf(null, 12f)))
        assertNull(nearestIndex(emptyList()))
    }
}
