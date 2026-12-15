package dev.karmakat.tbmieux

import java.io.File

object TestResources {
    /** Lit un fichier de `specs/exemples/` (répertoire fourni par Gradle via la propriété `tbmieux.examples.dir`). */
    fun example(name: String): String {
        val dir = System.getProperty("tbmieux.examples.dir") ?: "../../specs/exemples"
        return File(dir, name).also { check(it.isFile) { "Exemple introuvable : ${it.absolutePath}" } }.readText()
    }

    /** Copie complète d'une réponse réelle (hors dépôt) ; `null` si absente. */
    fun realData(path: String): File? = File(path).takeIf { it.isFile }
}
