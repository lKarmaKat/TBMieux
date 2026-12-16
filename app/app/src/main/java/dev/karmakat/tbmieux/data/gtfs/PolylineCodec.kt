package dev.karmakat.tbmieux.data.gtfs

import dev.karmakat.tbmieux.domain.GeoPoint
import java.io.ByteArrayOutputStream
import kotlin.math.roundToLong

/**
 * Stockage compact d'une polyligne : algorithme « encoded polyline » de Google (différences successives, 5 décimales ~ 1 m,
 * entiers à longueur variable), écrit en octets ASCII. Un tracé simplifié de 400 points tient dans ~1 Ko.
 */
object PolylineCodec {
    private const val SCALE = 1e5

    fun encode(points: List<GeoPoint>): ByteArray {
        val out = ByteArrayOutputStream(points.size * 4)
        var lastLat = 0L
        var lastLon = 0L
        for (p in points) {
            val lat = (p.latitude * SCALE).roundToLong()
            val lon = (p.longitude * SCALE).roundToLong()
            write(lat - lastLat, out)
            write(lon - lastLon, out)
            lastLat = lat
            lastLon = lon
        }
        return out.toByteArray()
    }

    /** Décode ; un blob tronqué ou corrompu rend les points lisibles jusque-là (jamais d'exception). */
    fun decode(bytes: ByteArray): List<GeoPoint> {
        val result = ArrayList<GeoPoint>(bytes.size / 4)
        var index = 0
        var lat = 0L
        var lon = 0L
        fun next(): Long? {
            var shift = 0
            var value = 0L
            while (true) {
                if (index >= bytes.size || shift > 60) return null
                val b = bytes[index++].toInt() - 63
                if (b < 0) return null
                value = value or ((b and 0x1f).toLong() shl shift)
                shift += 5
                if (b < 0x20) break
            }
            return if (value and 1L != 0L) (value shr 1).inv() else value shr 1
        }
        while (index < bytes.size) {
            val dLat = next() ?: break
            val dLon = next() ?: break
            lat += dLat
            lon += dLon
            result += GeoPoint(lat / SCALE, lon / SCALE)
        }
        return result
    }

    private fun write(delta: Long, out: ByteArrayOutputStream) {
        var v = if (delta < 0) (delta shl 1).inv() else delta shl 1
        while (v >= 0x20) {
            out.write(((0x20L or (v and 0x1f)) + 63).toInt())
            v = v shr 5
        }
        out.write((v + 63).toInt())
    }
}
