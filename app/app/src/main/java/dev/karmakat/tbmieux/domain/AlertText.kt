package dev.karmakat.tbmieux.domain

/** Longueurs maximales conservées (le texte réel le plus long observé fait 1 806 caractères). */
const val ALERT_SHORT_TEXT_MAX = 300
const val ALERT_LONG_TEXT_MAX = 4_000

private val CommentRegex = Regex("<!--.*?-->", RegexOption.DOT_MATCHES_ALL)
private val ScriptStyleRegex = Regex("<(script|style)\\b[^>]*>.*?</\\1\\s*>", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
private val ParagraphEndRegex = Regex("<\\s*/p\\b[^>]*>", RegexOption.IGNORE_CASE)
private val LineBreakTagRegex = Regex("<\\s*(br|/div|/li|/tr|/h[1-6])\\b[^>]*>", RegexOption.IGNORE_CASE)
private val TagRegex = Regex("</?[A-Za-z][^>]*>")
private val EntityRegex = Regex("&(#[0-9]{1,7}|#[xX][0-9A-Fa-f]{1,6}|amp|lt|gt|quot|apos|nbsp);")
private val SpaceRunRegex = Regex("[ \\t\\u000B\\u000C\\u1680\\u2000-\\u200A\\u205F\\u3000]+")
private val BlankLinesRegex = Regex("\\n{3,}")

/**
 * Nettoie un texte de message du réseau pour un affichage en texte brut (jamais de rendu HTML) :
 * - retire proprement les balises HTML éventuelles (`<br>`, `</p>` deviennent des retours à la ligne) et décode les
 *   entités courantes ; aucun lien, aucune mise en forme n'est interprété ;
 * - retire les caractères de contrôle et de format invisibles (dont les marques bidirectionnelles), garde les retours à la ligne ;
 * - normalise `\r\n`, `\r` en `\n`, remplace tabulations et suites d'espaces par une espace, rogne chaque ligne, ne garde
 *   qu'une ligne vide entre deux paragraphes ; conserve les espaces insécables (typographie française : « ? », « : ») ;
 * - tronque un texte démesuré à [maxLength] caractères avec « … » ;
 * - [singleLine] : un seul paragraphe (les retours à la ligne deviennent des espaces), pour un titre.
 * Renvoie `null` si rien d'affichable ne reste.
 */
fun cleanAlertText(raw: String?, maxLength: Int, singleLine: Boolean = false): String? {
    if (raw == null) return null
    var text = raw
    if ('<' in text) {
        text = text.replace(CommentRegex, "").replace(ScriptStyleRegex, "")
            .replace(ParagraphEndRegex, "\n\n").replace(LineBreakTagRegex, "\n").replace(TagRegex, "")
    }
    if ('&' in text) text = text.replace(EntityRegex) { decodeEntity(it.groupValues[1]) }
    text = text.replace("\r\n", "\n").replace('\r', '\n').replace('\u0085', '\n').replace(' ', '\n').replace(' ', '\n')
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
        .split('\n').joinToString("\n") { line -> line.trim { it == ' ' || it == ' ' || it == ' ' } }
        .replace(BlankLinesRegex, "\n\n")
        .trim('\n')
    if (singleLine) text = text.replace(Regex("\\n+"), " ")
    if (text.length > maxLength) text = truncate(text, maxLength)
    return text.ifBlank { null }
}

private fun isInvisible(codePoint: Int): Boolean = when (Character.getType(codePoint).toByte()) {
    Character.CONTROL -> true
    // Zéro-largeur, marques bidirectionnelles, BOM, trait d'union conditionnel... ; ZWJ/ZWNJ gardés (emoji, écritures).
    Character.FORMAT -> codePoint != 0x200C && codePoint != 0x200D
    Character.SURROGATE, Character.UNASSIGNED, Character.PRIVATE_USE -> true
    else -> false
}

private fun decodeEntity(name: String): String = when {
    name == "amp" -> "&"
    name == "lt" -> "<"
    name == "gt" -> ">"
    name == "quot" -> "\""
    name == "apos" -> "'"
    name == "nbsp" -> " "
    name.startsWith("#x") || name.startsWith("#X") -> numeric(name.drop(2).toIntOrNull(16))
    else -> numeric(name.drop(1).toIntOrNull())
}

private fun numeric(codePoint: Int?): String =
    if (codePoint != null && Character.isValidCodePoint(codePoint)) String(Character.toChars(codePoint)) else ""

private fun truncate(text: String, maxLength: Int): String {
    var end = maxLength - 1
    if (end > 0 && Character.isHighSurrogate(text[end - 1])) end--
    return text.substring(0, end).trimEnd() + "…"
}
