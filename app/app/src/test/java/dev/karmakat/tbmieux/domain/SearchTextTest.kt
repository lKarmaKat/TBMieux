package dev.karmakat.tbmieux.domain

import org.junit.Assert.assertEquals
import org.junit.Test

class SearchTextTest {
    @Test
    fun `minuscules sans accents ni espaces superflus`() {
        assertEquals("manege", normalizeForSearch("Manège"))
        assertEquals("gare saint-jean", normalizeForSearch("  Gare   SAINT-Jean "))
        assertEquals("coll alienor aq", normalizeForSearch("Coll Aliénor Aq"))
        assertEquals("", normalizeForSearch("   "))
    }
}
