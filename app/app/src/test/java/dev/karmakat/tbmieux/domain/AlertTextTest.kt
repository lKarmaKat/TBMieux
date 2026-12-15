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
        assertEquals("Pourquoi\u00A0? Parce que\u00A0!", clean("Pourquoi\u00A0? Parce que\u00A0!"))
    }

    @Test
    fun `null et texte vide ou blanc donnent null`() {
        assertNull(clean(null))
        assertNull(clean(""))
        assertNull(clean("  \n\t \u00A0 \n"))
        assertNull(clean("\u200B\u0000\u202E"))
    }

    @Test
    fun `retours a la ligne normalises, une seule ligne vide entre paragraphes`() {
        assertEquals("a\nb\n\nc", clean("a\r\nb\r\n\r\n\r\n\r\nc"))
        assertEquals("a\n\nb", clean("a\n\n\n\n\nb"))
        assertEquals("a\nb", clean("a\rb"))
        assertEquals("a\nb\nc", clean("a\u2028b\u0085c"))
        assertEquals("a", clean("\n\n a \n\n"))
    }

    @Test
    fun `tabulations et suites d'espaces normalisees, lignes rognees`() {
        assertEquals("Arrêt Méca reporté\nArrêt Seiglière", clean("\tArrêt   Méca \t reporté  \n\t Arrêt Seiglière \u00A0"))
        assertEquals("- Faure - Brunet", clean("-  Faure - Brunet"))
    }

    @Test
    fun `caracteres de controle et de format retires, retours a la ligne gardes`() {
        assertEquals("ab\nc", clean("a\u0000b\u0007\nc\u001F"))
        assertEquals("abc", clean("a\u200Bb\uFEFFc")) // zéro-largeur et BOM
        assertEquals("abc", clean("a\u202Eb\u2066c")) // marques bidirectionnelles (usurpation d'affichage)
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
        assertEquals("a\u00A0b", clean("a&nbsp;b"))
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

    @Test
    fun `seules les balises HTML connues sont retirees`() {
        assertEquals("Arret <Quinconces> ferme", clean("Arret <Quinconces> ferme"))
        assertEquals("si x<y et z>w alors", clean("si x<y et z>w alors"))
        assertEquals("a <Terminus> b", clean("a <Terminus> b"))
        assertEquals("a b", clean("a <em>b</em>"))
        assertEquals("a b", clean("a <span class=\"x\">b</span>"))
        assertEquals("1\n2 3", clean("<ul><li>1</li></ul> 2 <strong>3</strong>"))
        assertEquals("<abbr>x</abbr>", clean("<abbr>x</abbr>")) // abbr n'est pas dans la liste
    }

    @Test
    fun `entree demesuree - cout borne, 240 Ko de script sans fermeture en moins d'une seconde`() {
        val hostile = "<script".repeat(240_000 / 7)
        val start = System.nanoTime()
        val result = clean(hostile, max = 4_000)
        val ms = (System.nanoTime() - start) / 1_000_000
        assertTrue("trop lent : $ms ms", ms < 1_000)
        assertTrue(result == null || result.length <= 4_000)
        // Même chose avec des commentaires, des balises ouvertes et des entités.
        for (unit in listOf("<!--", "<a href=\"", "&#", "<b", "x ")) {
            val begin = System.nanoTime()
            clean(unit.repeat(240_000 / unit.length), max = 4_000)
            assertTrue("$unit : trop lent", (System.nanoTime() - begin) / 1_000_000 < 1_000)
        }
    }

    @Test
    fun `normalisation NFC avant troncature`() {
        // « e » + accent combinant devient « é » (un seul caractère).
        assertEquals("caf\u00E9", clean("cafe\u0301"))
        val cut = clean("e\u0301".repeat(60), max = 10)!!
        assertEquals(10, cut.length) // 9 « é » composés + « … » : la normalisation précède la mesure
    }

    @Test
    fun `la troncature ne coupe pas avant une marque combinante, un ZWJ ni un selecteur de variante`() {
        // Marque sans forme précomposée : « q » + accent combinant ne doit pas être séparé.
        val combining = "a".repeat(8) + "q\u0301" + "b".repeat(20)
        val cutCombining = clean(combining, max = 10)!!
        assertTrue(cutCombining.endsWith("…"))
        assertEquals(false, cutCombining.contains('q'))
        // Séquence emoji avec ZWJ : coupée en entier ou pas du tout.
        val family = "a".repeat(5) + "\uD83D\uDC68\u200D\uD83D\uDC69\u200D\uD83D\uDC67" + "b".repeat(20)
        for (max in 6..14) {
            val cut = clean(family, max)!!
            assertEquals(false, cut.dropLast(1).endsWith("\u200D"))
            assertEquals(false, cut.dropLast(1).lastOrNull()?.let { Character.isHighSurrogate(it) })
        }
        // Sélecteur de variante.
        val variation = "a".repeat(8) + "\u2764\uFE0F" + "b".repeat(20)
        val cutVariation = clean(variation, max = 10)!!
        assertEquals(false, cutVariation.contains('\u2764'))
    }

    @Test
    fun `les caracteres non attribues ne sont plus retires`() {
        assertEquals("a\u0378b", clean("a\u0378b")) // U+0378 : non attribué en Unicode courant
    }

    @Test
    fun `espaces insecables et separateurs de ligne ecrits en sequences d'echappement`() {
        assertEquals("a\nb", clean("a\u2028b"))
        assertEquals("a\nb", clean("a\u2029b"))
        assertEquals("a\u00A0b", clean("a\u00A0b"))
        assertEquals("a\u202Fb", clean("a\u202Fb"))
        assertEquals("a", clean("\u00A0\u202Fa\u202F\u00A0"))
    }
}
