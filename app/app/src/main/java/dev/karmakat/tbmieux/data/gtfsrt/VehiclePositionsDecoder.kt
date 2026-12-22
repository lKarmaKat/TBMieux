package dev.karmakat.tbmieux.data.gtfsrt

import dev.karmakat.tbmieux.domain.GeoPoint
import dev.karmakat.tbmieux.domain.VehiclePosition
import dev.karmakat.tbmieux.domain.gtfsLineRef
import java.io.IOException
import java.time.Instant

/** Flux protobuf illisible : octets tronqués, encodage impossible ou en-tête absent. */
class InvalidFeedException(message: String) : IOException(message)

/**
 * Décodeur minimal du GTFS-Realtime `VehiclePositions` (specs/12 §1) : seuls les champs utiles sont lus, les autres
 * sont ignorés (de même qu'un champ connu reçu avec un autre type). Un véhicule sans ligne, sens, position plausible
 * ou horodatage est écarté : on ne saurait ni le rattacher à un tracé ni juger son âge.
 */
object VehiclePositionsDecoder {

    /** @throws InvalidFeedException si le document est tronqué ou n'est pas un `FeedMessage`. */
    fun decode(bytes: ByteArray): List<VehiclePosition> {
        var hasHeader = false
        val vehicles = mutableListOf<VehiclePosition>()
        ProtoReader(bytes, 0, bytes.size).forEachField { field, value ->
            if (value !is ProtoReader) return@forEachField
            when (field) {
                1 -> {
                    value.forEachField { _, _ -> }
                    hasHeader = true
                }
                2 -> entity(value)?.let(vehicles::add)
            }
        }
        if (!hasHeader) throw InvalidFeedException("En-tête du flux absent")
        return vehicles
    }

    private fun entity(reader: ProtoReader): VehiclePosition? {
        var entityId: String? = null
        var vehicle: ProtoReader? = null
        reader.forEachField { field, value ->
            if (value !is ProtoReader) return@forEachField
            when (field) {
                1 -> entityId = value.text()
                4 -> vehicle = value
            }
        }
        return vehicle?.let { vehiclePosition(it, entityId) }
    }

    private fun vehiclePosition(reader: ProtoReader, entityId: String?): VehiclePosition? {
        var tripId: String? = null
        var routeId: String? = null
        var direction: Long? = null
        var latitude: Float? = null
        var longitude: Float? = null
        var bearing: Float? = null
        var seconds: Long? = null
        var vehicleId: String? = null
        reader.forEachField { field, value ->
            when {
                field == 1 && value is ProtoReader -> value.forEachField { f, v ->
                    when {
                        f == 1 && v is ProtoReader -> tripId = v.text()
                        f == 5 && v is ProtoReader -> routeId = v.text()
                        f == 6 && v is Long -> direction = v
                    }
                }
                field == 2 && value is ProtoReader -> value.forEachField { f, v ->
                    if (v is Float) {
                        when (f) {
                            1 -> latitude = v
                            2 -> longitude = v
                            3 -> bearing = v
                        }
                    }
                }
                field == 5 && value is Long -> seconds = value
                field == 8 && value is ProtoReader -> value.forEachField { f, v ->
                    if (f == 1 && v is ProtoReader) vehicleId = v.text()
                }
            }
        }
        val route = routeId?.takeIf { it.isNotEmpty() } ?: return null
        val sense = direction?.takeIf { it == 0L || it == 1L } ?: return null
        val lat = latitude?.takeIf { it in -90f..90f } ?: return null
        val lon = longitude?.takeIf { it in -180f..180f } ?: return null
        val time = seconds?.takeIf { it in 1..MAX_EPOCH_SECONDS } ?: return null
        val id = vehicleId?.takeIf { it.isNotEmpty() } ?: entityId ?: return null
        return VehiclePosition(
            id = id,
            lineRef = gtfsLineRef(route),
            directionRef = sense.toString(),
            point = GeoPoint(lat.toDouble(), lon.toDouble()),
            bearingDegrees = bearing?.takeIf { it.isFinite() },
            timestamp = Instant.ofEpochSecond(time),
            tripId = tripId,
        )
    }

    /** 31/12/9999 : au-delà, la valeur n'est pas une date plausible. */
    private const val MAX_EPOCH_SECONDS = 253_402_300_799L
}

/** Lecture d'un message protobuf contenu dans `bytes[position, end[`. */
private class ProtoReader(private val bytes: ByteArray, private var position: Int, private val end: Int) {
    private val start = position

    fun text(): String = String(bytes, start, end - start, Charsets.UTF_8)

    /**
     * Parcourt les champs. La valeur est un [Long] (varint), un [Float] (32 bits), un [ProtoReader] (longueur préfixée)
     * ou `null` (64 bits, ignoré).
     */
    fun forEachField(action: (field: Int, value: Any?) -> Unit) {
        position = start
        while (position < end) {
            val key = varint()
            val field = key ushr 3
            if (field <= 0 || field > Int.MAX_VALUE) throw InvalidFeedException("Numéro de champ invalide")
            val value: Any? = when ((key and 7).toInt()) {
                0 -> varint()
                1 -> {
                    skip(8)
                    null
                }
                2 -> {
                    val length = varint()
                    val from = position
                    skip(length)
                    ProtoReader(bytes, from, position)
                }
                5 -> fixed32()
                else -> throw InvalidFeedException("Type de champ non pris en charge")
            }
            action(field.toInt(), value)
        }
    }

    private fun varint(): Long {
        var result = 0L
        var shift = 0
        while (shift < 64) {
            if (position >= end) throw InvalidFeedException("Flux tronqué")
            val byte = bytes[position++].toInt()
            result = result or ((byte and 0x7F).toLong() shl shift)
            if (byte and 0x80 == 0) return result
            shift += 7
        }
        throw InvalidFeedException("Entier trop long")
    }

    private fun skip(count: Long) {
        if (count < 0 || count > end - position) throw InvalidFeedException("Flux tronqué")
        position += count.toInt()
    }

    private fun fixed32(): Float {
        val from = position
        skip(4)
        var bits = 0
        for (i in 3 downTo 0) bits = (bits shl 8) or (bytes[from + i].toInt() and 0xFF)
        return Float.fromBits(bits)
    }
}
