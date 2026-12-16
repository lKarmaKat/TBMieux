package dev.karmakat.tbmieux.ui.map

import org.junit.Test
import org.junit.Assert.assertEquals

class MapBootstrapTest {
    @Test
    fun `la bibliotheque est initialisee avant la configuration HTTP`() {
        val calls = mutableListOf<String>()
        MapBootstrap.start(initLibrary = { calls += "init" }, configureHttp = { calls += "http" })
        assertEquals(listOf("init", "http"), calls)
    }
}
