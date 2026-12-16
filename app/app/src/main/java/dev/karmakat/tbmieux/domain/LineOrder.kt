package dev.karmakat.tbmieux.domain

/**
 * Tri naturel des codes de ligne : les suites de chiffres se comparent numériquement et passent
 * avant les lettres (1, 2, 10, 100, 39, « 39 Est », A, Arena, B, H1, H2, S1, S2, S10...).
 */
object LineCodeComparator : Comparator<String> {
    override fun compare(a: String, b: String): Int {
        var i = 0
        var j = 0
        while (i < a.length && j < b.length) {
            val ca = a[i]
            val cb = b[j]
            if (ca.isDigit() && cb.isDigit()) {
                val endA = a.digitRunEnd(i)
                val endB = b.digitRunEnd(j)
                val numA = a.substring(i, endA).trimStart('0')
                val numB = b.substring(j, endB).trimStart('0')
                val byLength = numA.length.compareTo(numB.length)
                if (byLength != 0) return byLength
                val byValue = numA.compareTo(numB)
                if (byValue != 0) return byValue
                i = endA
                j = endB
            } else if (ca.isDigit() != cb.isDigit()) {
                return if (ca.isDigit()) -1 else 1
            } else {
                val byChar = ca.lowercaseChar().compareTo(cb.lowercaseChar())
                if (byChar != 0) return byChar
                i++
                j++
            }
        }
        val byRemaining = (a.length - i).compareTo(b.length - j)
        return if (byRemaining != 0) byRemaining else a.compareTo(b)
    }

    private fun String.digitRunEnd(start: Int): Int {
        var end = start
        while (end < length && this[end].isDigit()) end++
        return end
    }
}

/** Ligne telle que présentée dans les listes de choix. */
data class LineSummary(val lineRef: String, val code: String, val name: String? = null)

/** Trie par code (tri naturel), puis par identifiant pour un ordre stable. */
fun List<LineSummary>.sortedNaturally(): List<LineSummary> =
    sortedWith(compareBy(LineCodeComparator) { it: LineSummary -> it.code }.thenBy { it.lineRef })
