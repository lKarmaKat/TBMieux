package dev.karmakat.tbmieux.domain

import java.util.Locale
import kotlin.math.pow
import kotlin.math.roundToInt

/** Couleurs d'une pastille de ligne, en ARGB opaque (0xFFRRGGBB). */
data class LineColorPair(val background: Int, val text: Int)

/** Pastille d'une ligne dans les deux thèmes. */
data class LineBadgeColors(val light: LineColorPair, val dark: LineColorPair) {
    fun forTheme(dark: Boolean): LineColorPair = if (dark) this.dark else this.light
}

/** Catégories de lignes du réseau TBM qui ont chacune une couleur. */
enum class LineCategory {
    TramA, TramB, TramC, TramD, TramOther,
    Lianes, Corol, Citeis, Flexo, Navette, Boat, Night,
    Default,
}

/**
 * TABLE UNIQUE DES COULEURS DE LIGNES (à corriger ici et nulle part ailleurs).
 *
 * ATTENTION : ces valeurs sont des APPROXIMATIONS posées de mémoire (le flux SIRI-Lite ne fournit aucune couleur, cf.
 * specs/04). KarmaKat vérifiera les teintes officielles ; il suffit de remplacer les valeurs RGB ci-dessous.
 * Le contraste texte/fond (>= 4,5, calculé par [contrastRatio]) est garanti quelle que soit la valeur choisie : [lineBadgeColors]
 * choisit le texte (blanc ou quasi noir) et, si besoin, éclaircit ou assombrit légèrement le fond.
 */
private val BASE_COLORS: Map<LineCategory, Int> = mapOf(
    LineCategory.TramA to 0xB0006D,
    LineCategory.TramB to 0x6A2C91,
    LineCategory.TramC to 0xC8102E,
    LineCategory.TramD to 0x00875A,
    LineCategory.TramOther to 0x8C1D40,
    LineCategory.Lianes to 0x0072BC,
    LineCategory.Corol to 0x2E8B57,
    LineCategory.Citeis to 0xE07B00,
    LineCategory.Flexo to 0x00929F,
    LineCategory.Navette to 0x6D6E71,
    LineCategory.Boat to 0x0096D6,
    LineCategory.Night to 0x1F2A6B,
    LineCategory.Default to 0x5F6368,
)

private const val MIN_CONTRAST = 4.5
private const val TEXT_LIGHT = 0xFFFFFF
private const val TEXT_DARK = 0x121212

/**
 * Catégorie d'une ligne d'après son code et son nom (le nom prime pour les bus : « Lianes 1 », « Corol 32 » ; le code seul
 * sert de repli : « A » à « D » = tram, numéros par tranche, `N` + chiffres = bus de nuit). Inconnu : [LineCategory.Default].
 */
fun lineCategory(code: String, name: String? = null): LineCategory {
    val c = code.trim().uppercase(Locale.ROOT)
    val n = (name ?: "").trim().lowercase(Locale.ROOT)
    val firstWord = n.substringBefore(' ').trimEnd('+')
    return when {
        firstWord == "tram" || firstWord == "tramway" -> when (n.substringAfter(' ', "").trim().take(1).uppercase(Locale.ROOT).ifEmpty { c }) {
            "A" -> LineCategory.TramA
            "B" -> LineCategory.TramB
            "C" -> LineCategory.TramC
            "D" -> LineCategory.TramD
            else -> LineCategory.TramOther
        }
        firstWord == "lianes" -> LineCategory.Lianes
        firstWord == "corol" -> LineCategory.Corol
        firstWord == "citéis" || firstWord == "citeis" -> LineCategory.Citeis
        firstWord == "flexo" -> LineCategory.Flexo
        firstWord == "bat3" || firstWord == "bat" || firstWord == "bateau" || firstWord.startsWith("batcub") -> LineCategory.Boat
        firstWord == "navette" -> LineCategory.Navette
        firstWord == "noctambus" || firstWord == "nuit" -> LineCategory.Night
        c == "A" -> LineCategory.TramA
        c == "B" -> LineCategory.TramB
        c == "C" -> LineCategory.TramC
        c == "D" -> LineCategory.TramD
        c.startsWith("BAT") -> LineCategory.Boat
        c.length >= 2 && c[0] == 'N' && c.drop(1).all(Char::isDigit) -> LineCategory.Night
        c.all(Char::isDigit) && c.isNotEmpty() -> when (c.toInt()) {
            in 1..16 -> LineCategory.Lianes
            in 30..39 -> LineCategory.Corol
            in 40..49 -> LineCategory.Citeis
            in 50..59 -> LineCategory.Flexo
            else -> LineCategory.Default
        }
        else -> LineCategory.Default
    }
}

/** Couleurs (fond, texte) de la pastille de la ligne [code] / [name], dans les thèmes clair et sombre. */
fun lineBadgeColors(code: String, name: String? = null): LineBadgeColors =
    lineBadgeColors(lineCategory(code, name))

fun lineBadgeColors(category: LineCategory): LineBadgeColors {
    val base = checkNotNull(BASE_COLORS[category])
    return LineBadgeColors(
        light = readable(base),
        // Thème sombre : fond éclairci (moins éblouissant sur fond noir), texte recalculé.
        dark = readable(mix(base, 0xFFFFFF, 0.30)),
    )
}

/**
 * Couleurs de pastille d'une ligne à partir de la couleur officielle du GTFS (`routes.txt`, RRGGBB), avec le même traitement de
 * contraste que la table approximative : texte blanc ou quasi noir, fond ajusté jusqu'à 4,5 ; variante sombre éclaircie de 30 %.
 * Sans couleur officielle exploitable : repli sur [lineBadgeColors] (catégorie de la ligne).
 */
fun lineBadgeColors(official: RouteColors?, code: String, name: String? = null): LineBadgeColors {
    val base = official?.backgroundHex?.toIntOrNull(16)
    if (base == null) return lineBadgeColors(code, name)
    return LineBadgeColors(light = readable(base), dark = readable(mix(base, 0xFFFFFF, 0.30)))
}

/** Choisit le meilleur texte et ajuste le fond jusqu'à atteindre [MIN_CONTRAST]. */
private fun readable(background: Int): LineColorPair {
    var bg = background
    repeat(40) {
        val text = if (contrastRatio(bg, TEXT_LIGHT) >= contrastRatio(bg, TEXT_DARK)) TEXT_LIGHT else TEXT_DARK
        if (contrastRatio(bg, text) >= MIN_CONTRAST) return LineColorPair(opaque(bg), opaque(text))
        // Fond trop moyen : on l'éloigne du texte retenu par petits pas.
        bg = mix(bg, if (text == TEXT_LIGHT) 0x000000 else 0xFFFFFF, 0.08)
    }
    return LineColorPair(opaque(0x000000), opaque(TEXT_LIGHT))
}

private fun opaque(rgb: Int): Int = 0xFF000000.toInt() or (rgb and 0xFFFFFF)

private fun mix(a: Int, b: Int, ratio: Double): Int {
    fun channel(shift: Int): Int {
        val ca = (a shr shift) and 0xFF
        val cb = (b shr shift) and 0xFF
        return (ca + (cb - ca) * ratio).roundToInt().coerceIn(0, 255)
    }
    return (channel(16) shl 16) or (channel(8) shl 8) or channel(0)
}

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
