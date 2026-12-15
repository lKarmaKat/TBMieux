package dev.karmakat.tbmieux.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AlertTextTest {
    private fun clean(raw: String?, max: Int = 4_000, single: Boolean = false) = cleanAlertText(raw, max, single)

    @Test
    fun `texte simple inchange, espaces insecables francais conserves`() {
        assertEquals("Dimanche matin : Marché de Bassens", clean("Dimanche matin : Marché de Bassens"))
        assertEquals("Pourquoi ? Parce que !", clean("Pourquoi ? Parce que !"))
    }

    @Test
    fun `null et texte vide ou blanc donnent null`() {
        assertNull(clean(null))
        assertNull(clean(""))
        assertNull(clean("  \n\t   \n"))
        assertNull(clean("​\u0000‮"))
    }

    @Test
    fun `retours a la ligne normalises, une seule ligne vide entre paragraphes`() {
        assertEquals("a\nb\n\nc", clean("a\r\nb\r\n\r\n\r\n\r\nc"))
        assertEquals("a\n\nb", clean("a\n\n\n\n\nb"))
        assertEquals("a\nb", clean("a\rb"))
        assertEquals("a\nb\nc", clean("a b\u0085c"))
        assertEquals("a", clean("\n\n a \n\n"))
    }

    @Test
    fun `tabulations et suites d'espaces normalisees, lignes rognees`() {
        assertEquals("Arrêt Méca reporté\nArrêt Seiglière", clean("\tArrêt   Méca \t reporté  \n\t Arrêt Seiglière  "))
        assertEquals("- Faure - Brunet", clean("-  Faure - Brunet"))
    }

    @Test
    fun `caracteres de controle et de format retires, retours a la ligne gardes`() {
        assertEquals("ab\nc", clean("a\u0000b\u0007\nc\u001F"))
        assertEquals("abc", clean("a​b﻿c")) // zéro-largeur et BOM
        assertEquals("abc", clean("a‮b⁦c")) // marques bidirectionnelles (usurpation d'affichage)
        assertEquals("a🚀b", clean("a🚀b")) // emoji (paire de substituts) conservé
        assertEquals("ab", clean("a\uD800b")) // substitut isolé retiré
    }

    @Test
    fun `les balises HTML sont retirees sans rendu, br et paragraphes donnent des retours a la ligne`() {
        assertEquals("Gras et lien", clean("<b>Gras</b> et <a href=\"https://exemple.test\">lien</a>"))
        assertEquals("ligne 1\nligne 2", clean("ligne 1<br/>ligne 2"))
        assertEquals("ligne 1\nligne 2", clean("ligne 1<BR>ligne 2"))
        assertEquals("p1\n\np2", clean("<p>p1</p><p>p2</p>"))
        assertEquals("avant après", clean("avant <!-- commentaire -->après"))
        assertEquals("avant après", clean("avant <script>alert(1)</script>après"))
        assertEquals("avant après", clean("avant <style>x{}</style>après"))
    }

    @Test
    fun `un signe inferieur isole n'est pas une balise`() {
        assertEquals("durée < 5 min et 3 > 2", clean("durée < 5 min et 3 > 2"))
        assertEquals("a <3 b", clean("a <3 b"))
    }

    @Test
    fun `entites courantes decodees, jamais reinterpretees en balises`() {
        assertEquals("Tom & Jerry \"x\" 'y' <b>", clean("Tom &amp; Jerry &quot;x&quot; &apos;y&apos; &lt;b&gt;"))
        assertEquals("é€", clean("&#233;&#x20AC;"))
        assertEquals("a b", clean("a&nbsp;b"))
        assertEquals("ab", clean("a&#0;b")) // contrôle décodé puis retiré
        assertEquals("a&inconnu;b", clean("a&inconnu;b"))
    }

    @Test
    fun `les URL restent du texte brut`() {
        assertEquals("Détails sur https://www.infotbm.com/fr", clean("Détails sur https://www.infotbm.com/fr"))
    }

    @Test
    fun `titre sur une seule ligne`() {
        assertEquals("Ligne 1 déviée", clean("Ligne 1\ndéviée", single = true))
        assertEquals("a b", clean("a\n\n\nb", single = true))
    }

    @Test
    fun `texte demesure tronque avec points de suspension, sans couper une paire de substituts`() {
        val long = "x".repeat(10_000)
        val cut = clean(long, max = 100)!!
        assertEquals(100, cut.length)
        assertTrue(cut.endsWith("…"))
        // La coupure tombe au milieu d'un emoji : il est écarté en entier.
        val emoji = "a".repeat(98) + "🚀" + "b".repeat(50)
        val cutEmoji = clean(emoji, max = 100)!!
        assertTrue(cutEmoji.length <= 100)
        assertTrue(cutEmoji.endsWith("…"))
        assertEquals(false, cutEmoji.any { it == '\uD83D' })
        // Texte pile à la limite : inchangé.
        assertEquals("y".repeat(100), clean("y".repeat(100), max = 100))
    }

    @Test
    fun `fallbackLineCode deduit le code de l'identifiant`() {
        assertEquals("460", fallbackLineCode("bordeaux:Line:460:LOC"))
        assertEquals("1", fallbackLineCode("bordeaux:Line:01:LOC"))
        assertEquals("0", fallbackLineCode("bordeaux:Line:00:LOC"))
        assertNull(fallbackLineCode("n'importe quoi"))
        assertNull(fallbackLineCode("bordeaux:Line::LOC"))
    }
}
