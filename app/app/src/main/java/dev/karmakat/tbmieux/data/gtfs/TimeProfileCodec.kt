package dev.karmakat.tbmieux.data.gtfs

import java.io.ByteArrayOutputStream

/**
 * Codage compact des décalages de temps d'une séquence d'arrêts : le premier arrêt vaut 0, puis l'écart en secondes entre deux
 * arrêts consécutifs, en entier non signé de longueur variable (7 bits par octet, bit de poids fort = suite). Les écarts d'un
 * trajet de bus tiennent presque toujours sur 1 octet (< 128 s) ou 2 octets.
 */
object TimeProfileCodec {

    /** @param offsets secondes depuis le premier arrêt, croissantes (un écart négatif est ramené à 0), `offsets[0]` ignoré. */
    fun encode(offsets: IntArray): ByteArray {
        val out = ByteArrayOutputStream(offsets.size + 8)
        for (i in 1 until offsets.size) {
            var delta = maxOf(0, offsets[i] - offsets[i - 1])
            while (delta >= 0x80) {
                out.write((delta and 0x7F) or 0x80)
                delta = delta ushr 7
            }
            out.write(delta)
        }
        return out.toByteArray()
    }

    /** @param stopCount nombre d'arrêts de la séquence ; un blob trop court laisse les arrêts restants au dernier décalage. */
    fun decode(blob: ByteArray, stopCount: Int): IntArray {
        val offsets = IntArray(stopCount)
        var pos = 0
        for (i in 1 until stopCount) {
            var delta = 0
            var shift = 0
            while (pos < blob.size) {
                val b = blob[pos++].toInt() and 0xFF
                delta = delta or ((b and 0x7F) shl shift)
                if (b and 0x80 == 0) break
                shift += 7
            }
            offsets[i] = offsets[i - 1] + delta
        }
        return offsets
    }
}
