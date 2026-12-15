package dev.karmakat.tbmieux.domain

import java.text.Normalizer

/** Longueurs maximales conservées (le texte réel le plus long observé fait 1 806 caractères). */
const val ALERT_SHORT_TEXT_MAX = 300
const val ALERT_LONG_TEXT_MAX = 4_000

private val CommentRegex = Regex("<!--.{0,2000}?-->", RegexOption.DOT_MATCHES_ALL)
private val ScriptStyleRegex = Regex("<(script|style)\\b[^>]{0,300}>.{0,4000}?</\\1\\s*>", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
private val ParagraphEndRegex = Regex("<\\s*/p\\b[^>]{0,300}>", RegexOption.IGNORE_CASE)
private val LineBreakTagRegex = Regex("<\\s*(br|/div|/li)\\b[^>]{0,300}>", RegexOption.IGNORE_CASE)
// Seules les balises HTML connues sont retirées : « <Quinconces> » ou « x<y et z>w » restent du texte.
private const val KNOWN_TAGS = "b|i|u|br|p|a|div|span|ul|li|strong|em"
private val TagRegex = Regex("</?($KNOWN_TAGS)\\b[^>]{0,300}>", RegexOption.IGNORE_CASE)
private val EntityRegex = Regex("&(#[0-9]{1,7}|#[xX][0-9A-Fa-f]{1,6}|amp|lt|gt|quot|apos|nbsp);")
private val SpaceRunRegex = Regex("[ \\t\\u000B\\u000C\\u1680\\u2000-\\u200A\\u205F\\u3000]+")
private val BlankLinesRegex = Regex("\\n{3,}")

/** Facteur de bornage de l'entrée avant toute expression régulière (un texte démesuré ne coûte pas plus cher qu'un texte long). */
private const val INPUT_BOUND_FACTOR = 4

/**
 * Nettoie un texte de message du réseau pour un affichage en texte brut (jamais de rendu HTML) :
 * - borne d'abord l'entrée à `maxLength * 4` caractères (coût linéaire et borné, même pour 240 Ko de `<script` sans fermeture) ;
 * - retire les balises HTML connues (`b i u br p a div span ul li strong em`, `<br>` et `</p>` deviennent des retours à la
 *   ligne), pas les autres chevrons, et décode les entités courantes ; aucun lien, aucune mise en forme n'est interprété ;
 * - retire les caractères de contrôle et de format invisibles (dont les marques bidirectionnelles), garde les retours à la ligne ;
 * - normalise `\r\n`, `\r` en `\n`, remplace tabulations et suites d'espaces par une espace, rogne chaque ligne, ne garde
 *   qu'une ligne vide entre deux paragraphes ; conserve les espaces insécables (typographie française : « ? », « : ») ;
 * - normalise en NFC puis tronque un texte démesuré à [maxLength] caractères avec « … », sans couper une paire de
 *   substituts, ni avant une marque combinante, un ZWJ ou un sélecteur de variante ;
 * - [singleLine] : un seul paragraphe (les retours à la ligne deviennent des espaces), pour un titre.
 * Renvoie `null` si rien d'affichable ne reste.
 */
fun cleanAlertText(raw: String?, maxLength: Int, singleLine: Boolean = false): String? {
    if (raw == null) return null
    var text = if (raw.length > maxLength * INPUT_BOUND_FACTOR) raw.take(maxLength * INPUT_BOUND_FACTOR) else raw
    if ('<' in text) {
        text = text.replace(CommentRegex, "").replace(ScriptStyleRegex, "")
            .replace(ParagraphEndRegex, "\n\n").replace(LineBreakTagRegex, "\n").replace(TagRegex, "")
    }
    if ('&' in text) text = text.replace(EntityRegex) { decodeEntity(it.groupValues[1]) }
    text = text.replace("\r\n", "\n").replace('\r', '\n').replace('\u0085', '\n').replace('\u2028', '\n').replace('\u2029', '\n')
    text = buildString(text.length) {
        var index = 0
        while (index < text.length) {
            val codePoint = text.codePointAt(index)
            index += Character.charCount(codePoint)
            when {
                codePoint == '\n'.code || codePoint == '\t'.code -> append(codePoint.toChar())
                isInvisible(codePoint) -> Unit
                else -> appendCodePoint(codePoint)
            }
        }
    }
    text = text.replace(SpaceRunRegex, " ")
        .split('\n').joinToString("\n") { line -> line.trim { it == ' ' || it == '\u00A0' || it == '\u202F' } }
        .replace(BlankLinesRegex, "\n\n")
        .trim('\n')
    if (singleLine) text = text.replace(Regex("\\n+"), " ")
    text = Normalizer.normalize(text, Normalizer.Form.NFC)
    if (text.length > maxLength) text = truncate(text, maxLength)
    return text.ifBlank { null }
}

private fun isInvisible(codePoint: Int): Boolean = when (Character.getType(codePoint).toByte()) {
    Character.CONTROL -> true
    // Zéro-largeur, marques bidirectionnelles, BOM, trait d'union conditionnel... ; ZWJ/ZWNJ gardés (emoji, écritures).
    Character.FORMAT -> codePoint != 0x200C && codePoint != 0x200D
    // Substituts isolés et usage privé retirés ; les points « non attribués » restent (dépend de la version d'Unicode).
    Character.SURROGATE, Character.PRIVATE_USE -> true
    else -> false
}

private fun decodeEntity(name: String): String = when {
    name == "amp" -> "&"
    name == "lt" -> "<"
    name == "gt" -> ">"
    name == "quot" -> "\""
    name == "apos" -> "'"
    name == "nbsp" -> "\u00A0"
    name.startsWith("#x") || name.startsWith("#X") -> numeric(name.drop(2).toIntOrNull(16))
    else -> numeric(name.drop(1).toIntOrNull())
}

private fun numeric(codePoint: Int?): String =
    if (codePoint != null && Character.isValidCodePoint(codePoint)) String(Character.toChars(codePoint)) else ""

private fun truncate(text: String, maxLength: Int): String {
    var end = maxLength - 1
    // Ne jamais séparer un caractère de ce qui le prolonge (substituts, marques combinantes, ZWJ, sélecteurs de variante).
    while (end > 0 && (extendsPrevious(text, end) || text[end - 1] == '\u200D')) end--
    return text.substring(0, end).trimEnd() + "…"
}

/** Vrai si le point de code à [index] prolonge le caractère précédent (ou en est la moitié d'une paire de substituts). */
private fun extendsPrevious(text: String, index: Int): Boolean {
    if (Character.isLowSurrogate(text[index]) && Character.isHighSurrogate(text[index - 1])) return true
    val codePoint = text.codePointAt(index)
    return when (Character.getType(codePoint).toByte()) {
        Character.NON_SPACING_MARK, Character.COMBINING_SPACING_MARK, Character.ENCLOSING_MARK -> true
        else -> codePoint == 0x200D || codePoint == 0x200C
    }
}
