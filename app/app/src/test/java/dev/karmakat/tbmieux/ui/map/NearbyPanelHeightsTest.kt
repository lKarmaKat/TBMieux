package dev.karmakat.tbmieux.ui.map

import dev.karmakat.tbmieux.domain.SheetDetent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Hauteurs et accroche des trois crans du volet (fonctions pures). */
class NearbyPanelHeightsTest {
    private val heights = PanelHeights.of(containerDp = 800f, topInsetDp = 24f)

    @Test
    fun `reduit 88 dp, mi-hauteur 45 pour cent, plein ecran sous la recherche et le bouton flottant`() {
        assertEquals(88f, heights.collapsed, 0f)
        assertEquals(360f, heights.half, 0.01f)
        assertEquals(800f - 24f - 72f - 84f, heights.full, 0.01f)
        assertTrue(heights.collapsed < heights.half && heights.half < heights.full)
    }

    @Test
    fun `petit ecran - les crans restent croissants`() {
        val small = PanelHeights.of(containerDp = 300f, topInsetDp = 24f)
        assertTrue(small.collapsed < small.half && small.half < small.full)
    }

    @Test
    fun `accroche au cran le plus proche, sans elan`() {
        assertEquals(SheetDetent.Collapsed, heights.snap(100f, 0f))
        assertEquals(SheetDetent.Half, heights.snap(heights.half + 20f, 0f))
        assertEquals(SheetDetent.Full, heights.snap(heights.full - 30f, 0f))
        assertEquals(SheetDetent.Half, heights.snap((heights.collapsed + heights.half) / 2 + 1f, 0f))
    }

    @Test
    fun `un geste vif vers le haut vise le cran suivant, vers le bas le precedent`() {
        // Lâché un peu au-dessus du cran réduit, élan vers le haut (delta négatif) : mi-hauteur.
        assertEquals(SheetDetent.Half, heights.snap(heights.collapsed + 40f, -40f))
        assertEquals(SheetDetent.Half, heights.snap(heights.half + 30f, 5f))
        assertEquals(SheetDetent.Collapsed, heights.snap(heights.half - 10f, 60f))
    }

    @Test
    fun `la hauteur tenue reste entre le cran reduit et le plein ecran`() {
        assertEquals(heights.collapsed, heights.clamp(10f), 0f)
        assertEquals(heights.full, heights.clamp(5000f), 0f)
    }

    @Test
    fun `la barre de navigation est soustraite du plein ecran (le bouton flottant ne mord pas sur la recherche)`() {
        val withNav = PanelHeights.of(containerDp = 800f, topInsetDp = 24f, navBottomDp = 48f)
        assertEquals(heights.full - 48f, withNav.full, 0.01f)
        assertEquals(heights.half, withNav.half, 0.01f)
    }

    @Test
    fun `le cran reduit suit le contenu mesure quand il depasse 88 dp, jamais en dessous`() {
        assertEquals(88f, PanelHeights.of(800f, 24f, 0f, 60f).collapsed, 0f)
        val big = PanelHeights.of(800f, 24f, 0f, 140f)
        assertEquals(140f, big.collapsed, 0f)
        assertTrue(big.collapsed < big.half && big.half < big.full)
    }
}
