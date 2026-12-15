package dev.karmakat.tbmieux.domain

import java.text.Normalizer
import java.util.Locale

private val diacritics = Regex("\\p{M}+")

/** Minuscules, sans accents, espaces fusionnés : forme utilisée pour la recherche de zones. */
fun normalizeForSearch(text: String): String =
    Normalizer.normalize(text.trim(), Normalizer.Form.NFD)
        .replace(diacritics, "")
        .lowercase(Locale.ROOT)
        .replace(Regex("\\s+"), " ")
