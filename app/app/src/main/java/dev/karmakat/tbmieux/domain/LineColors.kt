package dev.karmakat.tbmieux.domain

import java.util.Locale
import kotlin.math.pow

/** Couleurs d'une pastille de ligne, en ARGB opaque (0xFFRRGGBB). */
data class LineColorPair(val background: Int, val text: Int)

/** Pastille d'une ligne dans les deux thèmes. */
data class LineBadgeColors(val light: LineColorPair, val dark: LineColorPair) {
    fun forTheme(dark: Boolean): LineColorPair = if (dark) this.dark else this.light
}

/** Catégories de lignes du réseau TBM qui ont chacune une couleur. */
enum class LineCategory {
    TramA, TramB, TramC, TramD, TramE, TramF,
    Lianes, Principale, Locale, Directe, Scodi, Express, BusG, Navette, Boat, Night,
    Default,
}

/**
 * TABLE UNIQUE DES COULEURS DE LIGNES (à corriger ici et nulle part ailleurs).
 *
 * Valeurs OFFICIELLES relevées dans `routes.txt` du GTFS statique TBM (colonne `route_color`, vérifiées le 16/12) : tram A 831F82,
 * B E50040, C D35098, D 9262A3, E 967651, F F08700 ; Lianes 00B1EB, Principale 00A98B, Locale 76B82A, Directe 4A4A49,
 * SCODI 164194, lignes LE 006BB5, bus G/H 006685. Le flux SIRI-Lite ne fournit aucune couleur : cette table sert de repli là où
 * le GTFS n'est pas consulté (widgets, listes), avec le code seul. Comme l'application TBM (spec 13, Q1) : couleur officielle telle
 * quelle, texte blanc, identiques en thèmes clair et sombre.
 */
private val BASE_COLORS: Map<LineCategory, Int> = mapOf(
    LineCategory.TramA to 0x831F82,
    LineCategory.TramB to 0xE50040,
    LineCategory.TramC to 0xD35098,
    LineCategory.TramD to 0x9262A3,
    LineCategory.TramE to 0x967651,
    LineCategory.TramF to 0xF08700,
    LineCategory.Lianes to 0x00B1EB,
    LineCategory.Principale to 0x00A98B,
    LineCategory.Locale to 0x76B82A,
    LineCategory.Directe to 0x4A4A49,
    LineCategory.Scodi to 0x164194,
    LineCategory.Express to 0x006BB5,
    LineCategory.BusG to 0x006685,
    LineCategory.Navette to 0x6D6E71,
    LineCategory.Boat to 0x0096D6,
    LineCategory.Night to 0x24195D,
    LineCategory.Default to 0x5F6368,
)

/** Couleurs officielles propres à chaque ligne de nuit (TBNight), par code. */
private val NIGHT_COLORS: Map<String, Int> = mapOf(
    "N1" to 0x00567A, "N2" to 0x6E6700, "N3" to 0x1A5031, "N4" to 0x670034,
    "N5" to 0x24195D, "N6" to 0x50145C, "N7" to 0x500800, "N8" to 0x693000,
)

private val LIANES_CODES = setOf(1, 2, 4, 5, 7, 8, 9, 15, 16, 31, 35, 39)
private val DIRECTE_CODES = setOf(51, 53, 54, 55, 57)

private const val TEXT_LIGHT = 0xFFFFFF

/**
 * Catégorie d'une ligne d'après son code et son nom (le nom prime pour les bus : « Lianes 1 », « Corol 32 » ; le code seul
 * sert de repli : « A » à « D » = tram, numéros par tranche, `N` + chiffres = bus de nuit). Inconnu : [LineCategory.Default].
 */
fun lineCategory(code: String, name: String? = null): LineCategory {
    val c = code.trim().uppercase(Locale.ROOT)
    val n = (name ?: "").trim().lowercase(Locale.ROOT)
    val firstWord = n.substringBefore(' ').trimEnd('+')
    return when {
        firstWord == "tram" || firstWord == "tramway" -> tramCategory(n.substringAfter(' ', "").trim().take(1).uppercase(Locale.ROOT).ifEmpty { c })
        firstWord == "lianes" -> LineCategory.Lianes
        firstWord == "principale" -> LineCategory.Principale
        firstWord == "locale" -> LineCategory.Locale
        firstWord == "directe" -> LineCategory.Directe
        firstWord == "scodi" -> LineCategory.Scodi
        firstWord == "bat3" || firstWord == "bat" || firstWord == "bateau" || firstWord.startsWith("batcub") -> LineCategory.Boat
        firstWord == "navette" -> LineCategory.Navette
        firstWord == "tbnight" || firstWord == "noctambus" || firstWord == "nuit" -> LineCategory.Night
        c.length == 1 && c[0] in 'A'..'F' -> tramCategory(c)
        c == "G" || c == "H1" || c == "H2" -> LineCategory.BusG
        c.startsWith("BAT") -> LineCategory.Boat
        c.length >= 2 && c[0] == 'N' && c.drop(1).all(Char::isDigit) -> LineCategory.Night
        c.startsWith("S") && c.drop(1).all(Char::isDigit) && c.length >= 2 -> LineCategory.Scodi
        c.all(Char::isDigit) && c.isNotEmpty() -> when (c.toInt()) {
            in LIANES_CODES -> LineCategory.Lianes
            in DIRECTE_CODES -> LineCategory.Directe
            in 20..29 -> LineCategory.Principale
            in 30..89 -> LineCategory.Locale
            in 951..953 -> LineCategory.Express
            else -> LineCategory.Default
        }
        else -> LineCategory.Default
    }
}

private fun tramCategory(letter: String): LineCategory = when (letter) {
    "A" -> LineCategory.TramA
    "B" -> LineCategory.TramB
    "C" -> LineCategory.TramC
    "D" -> LineCategory.TramD
    "E" -> LineCategory.TramE
    "F" -> LineCategory.TramF
    else -> LineCategory.Default
}

/** Couleurs (fond, texte) de la pastille de la ligne [code] / [name], dans les thèmes clair et sombre. */
fun lineBadgeColors(code: String, name: String? = null): LineBadgeColors {
    val category = lineCategory(code, name)
    val night = if (category == LineCategory.Night) NIGHT_COLORS[code.trim().uppercase(Locale.ROOT)] else null
    return if (night != null) badgeFromBase(night) else lineBadgeColors(category)
}

fun lineBadgeColors(category: LineCategory): LineBadgeColors = badgeFromBase(checkNotNull(BASE_COLORS[category]))

private fun badgeFromBase(base: Int): LineBadgeColors {
    val pair = LineColorPair(opaque(base), opaque(TEXT_LIGHT))
    return LineBadgeColors(light = pair, dark = pair)
}

/**
 * Couleurs de pastille d'une ligne à partir de la couleur officielle du GTFS (`routes.txt`, RRGGBB), texte blanc.
 * Sans couleur officielle exploitable : repli sur [lineBadgeColors] (catégorie de la ligne).
 */
fun lineBadgeColors(official: RouteColors?, code: String, name: String? = null): LineBadgeColors {
    val base = official?.backgroundHex?.toIntOrNull(16)
    return if (base == null) lineBadgeColors(code, name) else badgeFromBase(base)
}

private fun opaque(rgb: Int): Int = 0xFF000000.toInt() or (rgb and 0xFFFFFF)

private fun linear(channel: Int): Double {
    val s = channel / 255.0
    return if (s <= 0.03928) s / 12.92 else ((s + 0.055) / 1.055).pow(2.4)
}

/** Luminance relative WCAG d'une couleur RGB (l'alpha est ignoré). */
fun relativeLuminance(rgb: Int): Double =
    0.2126 * linear((rgb shr 16) and 0xFF) + 0.7152 * linear((rgb shr 8) and 0xFF) + 0.0722 * linear(rgb and 0xFF)

/** Rapport de contraste WCAG entre deux couleurs (1 à 21). */
fun contrastRatio(a: Int, b: Int): Double {
    val la = relativeLuminance(a)
    val lb = relativeLuminance(b)
    return (maxOf(la, lb) + 0.05) / (minOf(la, lb) + 0.05)
}
