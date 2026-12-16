package dev.karmakat.tbmieux.testutil

import dev.karmakat.tbmieux.data.gtfs.GtfsFiles
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** Extrait de GTFS réel (`specs/exemples/gtfs`) : lignes 1, 34 et tram A, avec un extrait de `stop_times`. Jamais le réseau. */
object GtfsSample {
    private val dir: File
        get() = File(System.getProperty("tbmieux.examples.dir") ?: "../../specs/exemples", "gtfs")

    fun text(name: String): String = File(dir, name).also { check(it.isFile) { "Exemple introuvable : ${it.absolutePath}" } }.readText()

    /** Fichiers de l'extrait ; [overrides] remplace (ou ajoute) des fichiers, une valeur `null` en retire un. */
    fun files(overrides: Map<String, String?> = emptyMap()): GtfsFiles = GtfsFiles { name ->
        val content = if (name in overrides) overrides[name] else text(name)
        content?.let { ByteArrayInputStream(it.toByteArray()) }
    }

    /** Zip de l'extrait, dans l'ordre du vrai flux TBM (calendriers, tracés, courses, puis `stop_times.txt`) ; [extra] est ajouté APRÈS. */
    fun zip(
        overrides: Map<String, String?> = emptyMap(),
        extra: List<Pair<String, ByteArray>> = emptyList(),
        stored: Set<String> = emptySet(),
    ): ByteArray {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zip ->
            for (name in ORDER) {
                val content = if (name in overrides) overrides[name] else text(name)
                if (content != null) put(zip, name, content.toByteArray(), name in stored)
            }
            extra.forEach { (name, bytes) -> put(zip, name, bytes, name in stored) }
        }
        return out.toByteArray()
    }

    private val ORDER = listOf("stops.txt", "routes.txt", "calendar.txt", "calendar_dates.txt", "shapes.txt", "trips.txt", "stop_times.txt")

    private fun put(zip: ZipOutputStream, name: String, bytes: ByteArray, stored: Boolean) {
        val entry = ZipEntry(name)
        if (stored) {
            entry.method = ZipEntry.STORED
            entry.size = bytes.size.toLong()
            entry.compressedSize = bytes.size.toLong()
            entry.crc = java.util.zip.CRC32().also { it.update(bytes) }.value
        }
        zip.putNextEntry(entry)
        zip.write(bytes)
        zip.closeEntry()
    }
}
