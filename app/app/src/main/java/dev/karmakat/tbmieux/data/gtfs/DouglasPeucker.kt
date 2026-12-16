package dev.karmakat.tbmieux.data.gtfs

import dev.karmakat.tbmieux.domain.GeoPoint
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot

/** Simplification de polyligne (Douglas-Peucker itératif, sans récursion : un tracé peut compter des milliers de points). */
object DouglasPeucker {

    /** Garde le premier et le dernier point ; écarte les points à moins de [toleranceMeters] du segment qui les encadre. */
    fun simplify(points: List<GeoPoint>, toleranceMeters: Double): List<GeoPoint> {
        if (points.size <= 2 || toleranceMeters <= 0) return points
        val refLat = points.sumOf { it.latitude } / points.size
        val mPerDegLat = 111_320.0
        val mPerDegLon = 111_320.0 * cos(refLat * PI / 180)
        val xs = DoubleArray(points.size) { points[it].longitude * mPerDegLon }
        val ys = DoubleArray(points.size) { points[it].latitude * mPerDegLat }
        val keep = BooleanArray(points.size)
        keep[0] = true
        keep[points.lastIndex] = true
        val stack = ArrayDeque<IntArray>()
        stack.addLast(intArrayOf(0, points.lastIndex))
        while (stack.isNotEmpty()) {
            val (from, to) = stack.removeLast()
            if (to - from < 2) continue
            var worst = -1.0
            var worstIndex = -1
            for (i in from + 1 until to) {
                val d = segmentDistance(xs[i], ys[i], xs[from], ys[from], xs[to], ys[to])
                if (d > worst) {
                    worst = d
                    worstIndex = i
                }
            }
            if (worst > toleranceMeters && worstIndex >= 0) {
                keep[worstIndex] = true
                stack.addLast(intArrayOf(from, worstIndex))
                stack.addLast(intArrayOf(worstIndex, to))
            }
        }
        return points.filterIndexed { index, _ -> keep[index] }
    }

    private fun segmentDistance(px: Double, py: Double, ax: Double, ay: Double, bx: Double, by: Double): Double {
        val dx = bx - ax
        val dy = by - ay
        val len2 = dx * dx + dy * dy
        if (len2 == 0.0) return hypot(px - ax, py - ay)
        val t = (((px - ax) * dx + (py - ay) * dy) / len2).coerceIn(0.0, 1.0)
        return hypot(px - (ax + t * dx), py - (ay + t * dy))
    }
}
