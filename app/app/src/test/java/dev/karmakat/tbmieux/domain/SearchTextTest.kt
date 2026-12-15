package dev.karmakat.tbmieux.domain

import org.junit.Assert.assertEquals
import org.junit.Test

class SearchTextTest {
    @Test
    fun `minuscules sans accents ni espaces superflus`() {
        assertEquals("manege", normalizeForSearch("Manège"))
        assertEquals("gare saint jean", normalizeForSearch("  Gare   SAINT-Jean "))
        assertEquals("coll alienor aq", normalizeForSearch("Coll Aliénor Aq"))
        assertEquals("", normalizeForSearch("   "))
    }

    @Test
    fun `ligatures separateurs et apostrophes`() {
        assertEquals("coeur", normalizeForSearch("Cœur"))
        assertEquals("aerodrome", normalizeForSearch("Ærodrome"))
        assertEquals("cimetiere d eysines", normalizeForSearch("Cimetière d’Eysines"))
        assertEquals("cimetiere d eysines", normalizeForSearch("cimetiere d'eysines"))
        assertEquals("st jean", normalizeForSearch("St. Jean"))
        assertEquals("a b c d", normalizeForSearch("a\u2013b\u2014c\u2010d"))
        assertEquals("", normalizeForSearch(" - ' . "))
    }
}
