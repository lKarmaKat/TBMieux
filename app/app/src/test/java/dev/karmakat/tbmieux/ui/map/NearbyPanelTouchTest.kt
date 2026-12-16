package dev.karmakat.tbmieux.ui.map

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.performClick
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
 * Gestes tactiles sur le vrai [NearbyPanelBody] hébergé seul (la `Surface` Material bloque le toucher sous Robolectric, cf. [PanelDragTest]) : toucher la barre de poignée cycle les crans, toucher la pastille ouvre à mi-hauteur, le glisser reste intact.
 */
@RunWith(RobolectricTestRunner::class)
class NearbyPanelTouchTest {
    @get:Rule
    val compose = createComposeRule()

    private val heights = PanelHeights.of(containerDp = 470f, topInsetDp = 0f)
    private var detent by mutableStateOf(SheetDetent.Collapsed)
    private val measured = mutableListOf<Int>()

    private fun setContent(fontScale: Float = 1f, widthDp: Int = 320) {
        compose.setContent {
          val base = LocalDensity.current
          CompositionLocalProvider(LocalDensity provides Density(base.density, fontScale)) {
            val actions = NearbyActions(onSetDetent = { detent = it }, onToggle = { detent = detent.cycle() })
            val controller = rememberPanelController(heights, detent) { detent = it }
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.BottomCenter) {
                Box(Modifier.width(widthDp.dp).height(controller.state.height.dp)) {
                    NearbyPanelBody(
                        detent = detent,
                        nearbyCount = 3,
                        located = false,
                        title = "Arrêts proches",
                        actions = actions,
                        onCollapsedContentMeasured = { measured += it },
                        onDragDelta = controller.onDrag,
                        onDragEnd = controller.onEnd,
                        onDragCancel = controller.onCancel,
                    ) {}
                }
            }
          }
        }
        compose.waitForIdle()
    }

    @Test
    fun `toucher la barre de poignee sans glisser passe au cran suivant, puis au suivant`() {
        setContent()
        compose.onNode(hasTestTag(MAP_PANEL_GRIP_TAG)).performTouchInput { click() }
        compose.waitForIdle()
        assertEquals(SheetDetent.Half, detent)
        compose.onNode(hasTestTag(MAP_PANEL_GRIP_TAG)).performTouchInput { click() }
        compose.waitForIdle()
        assertEquals(SheetDetent.Full, detent)
    }

    @Test
    fun `toucher la pastille ouvre le volet a mi-hauteur`() {
        setContent()
        compose.onNode(hasTestTag(MAP_PANEL_PILL_TAG)).performClick()
        compose.waitForIdle()
        assertEquals(SheetDetent.Half, detent)
    }

    @Test
    fun `glisser la poignee ne la fait pas compter comme un toucher`() {
        setContent()
        compose.onNode(hasTestTag(MAP_PANEL_GRIP_TAG)).performTouchInput { swipe(Offset(centerX, 20f), Offset(centerX, -60f), 100) }
        compose.waitForIdle()
        // Un glisser vers le haut vise un cran plus haut (jamais le cran réduit), sans repasser par le cycle du toucher (réduit -> mi -> plein).
        assertEquals(SheetDetent.Half, detent)
    }

    @Test
    fun `police agrandie - l'en-tete reduit mesure plus de 88 dp et le cran reduit s'y adapte`() {
        // Police très agrandie, largeur étroite : la pastille grandit (ligne plus haute, passage à la ligne), l'en-tête dépasse 88 dp.
        setContent(fontScale = 4f, widthDp = 200)
        val density = 1f
        val needed = measured.last() / density
        assertTrue("en-tête mesuré $needed dp", needed > 88f)
        val grown = PanelHeights.of(containerDp = 470f, topInsetDp = 0f, collapsedContentDp = needed)
        assertEquals(needed, grown.collapsed, 0.01f)
        assertTrue(grown.collapsed < grown.half && grown.half < grown.full)
    }
}
