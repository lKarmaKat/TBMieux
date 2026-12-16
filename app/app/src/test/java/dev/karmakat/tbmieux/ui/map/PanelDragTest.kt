package dev.karmakat.tbmieux.ui.map

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.compose.ui.unit.dp
import dev.karmakat.tbmieux.domain.SheetDetent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * Glisser du volet (comme `DetentDragTest`) : la hauteur suit le doigt, puis accroche au cran le plus proche. Le panneau est un simple
 * `Box` piloté par le vrai [rememberPanelController] et [panelDrag] (le geste tactile n'atteint pas le panneau de l'écran complet sous
 * Robolectric, cause non élucidée ; le câblage de l'écran est vérifié par les actions sémantiques).
 */
@RunWith(RobolectricTestRunner::class)
class PanelDragTest {
    @get:Rule
    val compose = createComposeRule()

    private val heights = PanelHeights.of(containerDp = 470f, topInsetDp = 0f)
    private var detent by mutableStateOf(SheetDetent.Collapsed)
    private val reported = mutableListOf<SheetDetent>()
    private var shown = 0f

    private fun setContent(start: SheetDetent = SheetDetent.Collapsed) {
        detent = start
        compose.setContent {
            val controller = rememberPanelController(heights, detent) { detent = it; reported += it }
            shown = controller.state.height
            Box(Modifier.fillMaxWidth().height(controller.state.height.dp).testTag("panel")) {
                Box(Modifier.fillMaxWidth().height(48.dp).testTag("handle").panelDrag(controller.onDrag, controller.onEnd, controller.onCancel))
            }
        }
        compose.waitForIdle()
    }

    private fun panelHeight() = compose.onNode(hasTestTag("panel")).fetchSemanticsNode().size.height.toFloat()

    @Test
    fun `lacher pres de mi-hauteur accroche a mi-hauteur`() {
        setContent()
        compose.onNode(hasTestTag("handle")).performTouchInput {
            down(Offset(centerX, 10f))
            moveBy(Offset(0f, -(heights.half - heights.collapsed) + 15f))
            moveBy(Offset(0f, -1f))
            up()
        }
        compose.waitForIdle()
        assertEquals(listOf(SheetDetent.Half), reported)
        assertEquals(heights.half, panelHeight(), 1f)
    }

    @Test
    fun `la hauteur suit le doigt pendant le geste`() {
        setContent()
        compose.onNode(hasTestTag("handle")).performTouchInput {
            down(Offset(centerX, 10f))
            moveBy(Offset(0f, -100f))
        }
        compose.waitForIdle()
        assertTrue("hauteur ${panelHeight()}", panelHeight() > heights.collapsed + 60f)
        assertTrue(reported.isEmpty())
        compose.onNode(hasTestTag("handle")).performTouchInput { up() }
        compose.waitForIdle()
        assertEquals(1, reported.size)
    }

    @Test
    fun `un petit glisser revient au cran de depart`() {
        setContent(SheetDetent.Half)
        compose.onNode(hasTestTag("handle")).performTouchInput {
            down(Offset(centerX, 10f))
            moveBy(Offset(0f, 14f))
            moveBy(Offset(0f, 1f))
            up()
        }
        compose.waitForIdle()
        assertEquals(SheetDetent.Half, detent)
        assertEquals(heights.half, panelHeight(), 1f)
    }

    @Test
    fun `un grand glisser vers le bas redescend au cran reduit, jamais en dessous`() {
        setContent(SheetDetent.Full)
        compose.onNode(hasTestTag("handle")).performTouchInput {
            down(Offset(centerX, 10f))
            moveBy(Offset(0f, 2000f))
            moveBy(Offset(0f, 1f))
            up()
        }
        compose.waitForIdle()
        assertEquals(SheetDetent.Collapsed, detent)
        assertEquals(heights.collapsed, panelHeight(), 1f)
    }

    @Test
    fun `un grand glisser vers le haut s'arrete au plein ecran`() {
        setContent()
        compose.onNode(hasTestTag("handle")).performTouchInput {
            down(Offset(centerX, 10f))
            moveBy(Offset(0f, -2000f))
            moveBy(Offset(0f, -1f))
            up()
        }
        compose.waitForIdle()
        assertEquals(SheetDetent.Full, detent)
        assertEquals(heights.full, panelHeight(), 1f)
    }

    @Test
    fun `un glissement vif vers le haut depuis le cran reduit vise le cran suivant`() {
        setContent()
        compose.onNode(hasTestTag("handle")).performTouchInput { swipe(Offset(centerX, 40f), Offset(centerX, -40f), 100) }
        compose.waitForIdle()
        assertEquals(SheetDetent.Half, detent)
        assertEquals(heights.half, panelHeight(), 1f)
    }

    @Test
    fun `un changement de cran venu d'ailleurs (bouton) anime la hauteur`() {
        setContent()
        detent = SheetDetent.Full
        compose.waitForIdle()
        assertEquals(heights.full, panelHeight(), 1f)
        detent = SheetDetent.Collapsed
        compose.waitForIdle()
        assertEquals(heights.collapsed, panelHeight(), 1f)
        assertTrue("aucun cran rapporté par le bouton", reported.isEmpty())
    }
}
