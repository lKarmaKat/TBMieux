package dev.karmakat.tbmieux.domain

import java.text.Normalizer
import java.util.Locale

/**
 * Version de l'algorithme de [normalizeForSearch]. À incrémenter à chaque changement : les noms
 * normalisés stockés en base sont alors recalculés par un nouveau téléchargement des référentiels.
 */
const val SEARCH_NORMALIZATION_VERSION = 2

private val diacritics = Regex("\\p{M}+")
private val separators = Regex("[\\s'\u2019\u2018`\u00B4\\-\u2010\u2011\u2012\u2013\u2014.]+")

/**
 * Forme de recherche : minuscules, sans accents, `œ`/`æ` développés, et tous les séparateurs
 * (espaces, apostrophes, tirets, points) ramenés à une seule espace.
 */
fun normalizeForSearch(text: String): String =
    Normalizer.normalize(text.lowercase(Locale.ROOT), Normalizer.Form.NFD)
        .replace(diacritics, "")
        .replace("\u0153", "oe")
        .replace("\u00E6", "ae")
        .replace(separators, " ")
        .trim()
