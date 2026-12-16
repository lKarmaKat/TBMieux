package dev.karmakat.tbmieux.ui.map

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** Geste de la poignée : tirer au-delà du seuil change de cran, un petit mouvement ne fait rien. */
@RunWith(RobolectricTestRunner::class)
class DetentDragTest {
    @get:Rule
    val compose = createComposeRule()

    private var ups = 0
    private var downs = 0
    private var taps = 0

    private fun setContent() = compose.setContent {
        // Comme la fiche : la poignée est dans une colonne qui défile, sous une surface de hauteur bornée.
        androidx.compose.material3.Surface(Modifier.fillMaxWidth().heightIn(max = 200.dp)) {
            androidx.compose.foundation.layout.Column(Modifier.verticalScroll(rememberScrollState())) {
                Box(Modifier.fillMaxWidth().height(64.dp).testTag("zone").detentDrag(onUp = { ups++ }, onDown = { downs++ }).clickable { taps++ })
                Box(Modifier.fillMaxWidth().height(400.dp))
            }
        }
    }

    private fun drag(fromY: Float, toY: Float) {
        compose.onNodeWithTag("zone").performTouchInput { swipe(Offset(centerX, fromY), Offset(centerX, toY), 200) }
        compose.waitForIdle()
    }

    @Test
    fun `tirer vers le haut appelle onUp, vers le bas onDown`() {
        setContent()
        drag(60f, -100f)
        assertEquals(1 to 0, ups to downs)
        drag(2f, 300f)
        assertEquals(1 to 1, ups to downs)
    }

    @Test
    fun `un simple toucher declenche le clic et pas un cran`() {
        setContent()
        compose.onNodeWithTag("zone").performClick()
        compose.waitForIdle()
        assertEquals(1, taps)
        assertEquals(0 to 0, ups to downs)
    }

    @Test
    fun `un mouvement sous le seuil n'appelle rien`() {
        setContent()
        drag(40f, 35f)
        assertEquals(0 to 0, ups to downs)
    }

    @Test
    fun `une recomposition pendant le geste ne le coupe pas et le dernier rappel est utilise`() {
        var generation by androidx.compose.runtime.mutableStateOf(0)
        val calls = mutableListOf<String>()
        compose.setContent {
            // Nouveaux lambdas à chaque génération, comme à chaque recomposition de la fiche (tick, état).
            val gen = generation
            Box(
                Modifier.fillMaxWidth().height(200.dp).testTag("zone")
                    .detentDrag(onUp = { calls += "up$gen" }, onDown = { calls += "down$gen" }),
            )
        }
        compose.onNodeWithTag("zone").performTouchInput {
            down(Offset(centerX, 150f))
            moveBy(Offset(0f, -40f))
        }
        generation = 1
        compose.waitForIdle()
        compose.onNodeWithTag("zone").performTouchInput {
            moveBy(Offset(0f, -80f))
            up()
        }
        compose.waitForIdle()
        assertEquals(listOf("up1"), calls)
    }
}
