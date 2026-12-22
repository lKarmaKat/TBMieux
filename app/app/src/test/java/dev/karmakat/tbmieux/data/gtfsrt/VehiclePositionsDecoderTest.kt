package dev.karmakat.tbmieux.data.gtfsrt

import dev.karmakat.tbmieux.domain.visibleFor
import java.io.ByteArrayOutputStream
import java.io.File
import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/** Décodeur sur l'extrait réel `specs/exemples/vehicle-positions.pb`. */
class VehiclePositionsDecoderTest {

    private val sample = File(System.getProperty("tbmieux.examples.dir") ?: "../../specs/exemples", "vehicle-positions.pb").readBytes()
    private val headerTime = Instant.ofEpochSecond(1_797_955_341)

    private fun varint(value: Long): ByteArray {
        val out = ByteArrayOutputStream()
        var v = value
        while (v and 0x7F.inv().toLong() != 0L) {
            out.write(((v and 0x7F) or 0x80).toInt())
            v = v ushr 7
        }
        out.write(v.toInt())
        return out.toByteArray()
    }

    private fun message(field: Int, content: ByteArray) = varint((field shl 3 or 2).toLong()) + varint(content.size.toLong()) + content

    @Test
    fun `lit les vehicules de l'echantillon`() {
        val vehicles = VehiclePositionsDecoder.decode(sample)

        val bus = vehicles.first { it.id == "ineo-bus:2458" }
        assertEquals("bordeaux:Line:01:LOC", bus.lineRef)
        assertEquals("0", bus.directionRef)
        assertEquals("b_268435626_22", bus.tripId)
        assertEquals(44.827415, bus.point.latitude, 1e-5)
        assertEquals(-0.557319, bus.point.longitude, 1e-5)
        assertEquals(202f, bus.bearingDegrees)
        assertEquals(Instant.ofEpochSecond(1_797_955_321), bus.timestamp)
        assertTrue(vehicles.any { it.lineRef == "bordeaux:Line:34:LOC" && it.directionRef == "1" })
        assertTrue(vehicles.any { it.lineRef == "bordeaux:Line:59:LOC" })
    }

    @Test
    fun `le filtre ne garde que la ligne et le sens demandes`() {
        val vehicles = VehiclePositionsDecoder.decode(sample)

        val visible = vehicles.visibleFor("bordeaux:Line:01:LOC", "0", headerTime)

        assertNotNull(visible.firstOrNull())
        assertTrue(visible.all { it.lineRef == "bordeaux:Line:01:LOC" && it.directionRef == "0" })
    }

    @Test
    fun `les champs inconnus sont ignores`() {
        val unknown = varint((99 shl 3 or 0).toLong()) + varint(5) + message(98, byteArrayOf(1, 2)) +
            varint((97 shl 3 or 1).toLong()) + ByteArray(8) + varint((96 shl 3 or 5).toLong()) + ByteArray(4)

        assertEquals(VehiclePositionsDecoder.decode(sample), VehiclePositionsDecoder.decode(sample + unknown))
    }

    @Test
    fun `des octets tronques sont refuses`() {
        for (size in listOf(sample.size - 1, sample.size / 2, 3)) {
            assertThrows(InvalidFeedException::class.java) { VehiclePositionsDecoder.decode(sample.copyOf(size)) }
        }
    }

    @Test
    fun `une reponse vide ou d'un autre format est refusee`() {
        assertThrows(InvalidFeedException::class.java) { VehiclePositionsDecoder.decode(ByteArray(0)) }
        assertThrows(InvalidFeedException::class.java) { VehiclePositionsDecoder.decode("<html>erreur</html>".toByteArray()) }
    }

    @Test
    fun `un vehicule incomplet est ecarte`() {
        val feed = message(1, ByteArray(0)) + message(2, message(1, "a".toByteArray()) + message(4, ByteArray(0)))

        assertEquals(emptyList<Any>(), VehiclePositionsDecoder.decode(feed))
    }
}
