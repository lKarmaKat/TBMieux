package dev.karmakat.tbmieux.data.gtfs

import java.io.BufferedReader
import java.io.InputStream
import java.io.InputStreamReader

/**
 * Lecteur CSV en flux (RFC 4180 suffisant pour le GTFS) : guillemets et `""`, virgules entre guillemets, retours à la ligne dans
 * un champ entre guillemets, BOM UTF-8, lignes vides ignorées. Les colonnes sont lues par NOM d'en-tête : une colonne absente ou
 * un ordre différent ne casse pas l'import.
 */
class CsvTable private constructor(private val reader: BufferedReader, private val header: Map<String, Int>) {

    val columns: Set<String> get() = header.keys

    fun hasColumn(name: String): Boolean = name in header

    /** Appelle [action] pour chaque ligne ; [Row.get] renvoie `null` pour une colonne absente ou un champ vide. */
    inline fun forEachRow(action: (Row) -> Unit) {
        while (true) {
            val fields = nextFields() ?: break
            action(Row(fields, indexes()))
        }
    }

    fun indexes(): Map<String, Int> = header

    fun nextFields(): List<String>? {
        while (true) {
            val line = reader.readLine() ?: return null
            if (line.isBlank()) continue
            return parseLine(line, reader)
        }
    }

    class Row(private val fields: List<String>, private val index: Map<String, Int>) {
        operator fun get(column: String): String? {
            val i = index[column] ?: return null
            return fields.getOrNull(i)?.trim()?.takeIf { it.isNotEmpty() }
        }
    }

    companion object {
        /** `null` si le flux est vide ou sans en-tête. L'appelant ferme le flux. */
        fun open(stream: InputStream): CsvTable? {
            val reader = BufferedReader(InputStreamReader(stream, Charsets.UTF_8), 64 * 1024)
            var headerLine: String? = reader.readLine()
            while (headerLine != null && headerLine.isBlank()) headerLine = reader.readLine()
            if (headerLine == null) return null
            val names = parseLine(headerLine.removePrefix("\uFEFF"), reader).map { it.trim() }
            return CsvTable(reader, names.withIndex().associate { (i, n) -> n to i })
        }

        internal fun parseLine(first: String, reader: BufferedReader): List<String> {
            val fields = ArrayList<String>(16)
            val sb = StringBuilder()
            var line = first
            var i = 0
            var inQuotes = false
            while (true) {
                while (i < line.length) {
                    val c = line[i]
                    when {
                        inQuotes && c == '"' ->
                            if (i + 1 < line.length && line[i + 1] == '"') {
                                sb.append('"')
                                i++
                            } else {
                                inQuotes = false
                            }
                        inQuotes -> sb.append(c)
                        c == '"' -> inQuotes = true
                        c == ',' -> {
                            fields += sb.toString()
                            sb.setLength(0)
                        }
                        else -> sb.append(c)
                    }
                    i++
                }
                if (!inQuotes) break
                // Champ entre guillemets qui continue à la ligne suivante.
                val more = reader.readLine() ?: break
                sb.append('\n')
                line = more
                i = 0
            }
            fields += sb.toString()
            return fields
        }
    }
}
