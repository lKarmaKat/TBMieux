package dev.karmakat.tbmieux.data.gtfs

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TimeProfileCodecTest {

    @Test
    fun `aller-retour exact des decalages, ecarts courts et longs`() {
        val offsets = intArrayOf(0, 45, 45, 120, 300, 300 + 127, 300 + 128, 300 + 128 + 20_000, 90_000)
        assertArrayEquals(offsets, TimeProfileCodec.decode(TimeProfileCodec.encode(offsets), offsets.size))
    }

    @Test
    fun `un ecart court tient sur un octet`() {
        assertEquals(3, TimeProfileCodec.encode(intArrayOf(0, 60, 127, 127)).size)
        assertEquals(2, TimeProfileCodec.encode(intArrayOf(0, 128)).size)
        assertEquals(0, TimeProfileCodec.encode(intArrayOf(0)).size)
    }

    @Test
    fun `un decalage decroissant est ramene a zero et un blob trop court ne plante pas`() {
        assertArrayEquals(intArrayOf(0, 100, 100), TimeProfileCodec.decode(TimeProfileCodec.encode(intArrayOf(0, 100, 90)), 3))
        val decoded = TimeProfileCodec.decode(byteArrayOf(10), 4)
        assertArrayEquals(intArrayOf(0, 10, 10, 10), decoded)
        assertTrue(TimeProfileCodec.decode(ByteArray(0), 0).isEmpty())
    }
}
